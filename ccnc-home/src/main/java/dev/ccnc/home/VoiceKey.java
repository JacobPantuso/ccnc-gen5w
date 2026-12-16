package dev.ccnc.home;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.List;

import dev.ccnc.common.Notice;
import dev.ccnc.common.SystemChanges;

/**
 * The steering wheel voice button opens ccNC Voice, while ccNC Voice (its own NEMESIS package, ccnc.voice) is installed.
 *
 * How the car delivers the button (automotive-service, com.hkmc.micom.ModeKeyDispatcher, firmware 250818): the key is
 * KEYCODE_SHORTCUT_PTT (264). determineWhichAppToSendPttKey picks the receivers: the stock voice app's key listener
 * (the one registered with package name com.mobis.voicehandler, ActivityStateConstants.getVrListenerPackageName),
 * and/or CarPlay Siri, Android Auto, CarLife or Bluetooth Siri. A hold (500 ms) is the phone's assistant. The press is
 * dropped during a call and with the rear camera on.
 *
 * Two parts. The stock voice app doesn't take the button from that slot: handleKeyForService also sends every key to
 * every listener of mode 0x76 (metaState 3), and the voice app acts on the button only there. So ccNC Voice's package
 * has the LivePatch step voicekey (its bin/lp-voicekey: DexPatch voicekey), which takes the button out of the voice
 * app's key handler; this class only works while that patch is in the running car ({@link #liveOn}: the step's record
 * as it was at this boot, since the record changes when Voice is installed or uninstalled but the car only at the
 * restart), else the stock voice app keeps the button.
 *
 * ModeKeyDispatcher.registerModeKeyListener fills its voice-app slot with whichever listener is
 * registered with that package name, and the name is the caller's own word (IModeManager.registerModeKeyListener(
 * listener, modes, className, packageName)). So ccNC Home registers a listener of its own under that name: the presses
 * the car would give the stock voice app come here instead, and a short one opens ccNC Voice. Holds still go where
 * the car sends them (the phone's assistant), and so does every press while Siri or Google Assistant is open.
 *
 * The slot holds one listener, the last registered, and who holds it can't be read. The stock app (a persistent process)
 * registers from its service, started at boot completed, so its process being up doesn't mean it has registered. So
 * this claims at once and claims again (unregister, register) every 15 s for the first 5 minutes after boot and for
 * 90 s after the stock app's process starts again: whichever registered last, ccNC's listener ends up in the slot.
 * It registers with no modes, so it gets only the slot's presses (none of the mode-0x76 copies of every key).
 * Uninstalling ccNC Voice (NEMESIS's My Packages, or ccNC Setup's ccNC Voice switch) takes the patch out and its record
 * away; the restart puts the stock file back, and ccNC's listener stays out. Until then the stock app doesn't answer
 * the button either, so the listener stays and a press says to restart.
 *
 * Binder protocol, from the car's automotive.odex (IModeManager / IModeKeyListener stubs): service
 * com.hkmc.Service.MODE_SERVICE; register 0x4c (token, strong binder, int[] modes, String className, String package),
 * unregister 0x4d (token, strong binder). Listener calls: 1 onKey, 2 onKeyForService, 3 onAllKeyForService, each
 * (action, flags, deviceId, keyCode, scanCode, metaState, repeatCount[, isViewHandled]); 4-7 lock, stuck, swap.
 *
 * NOT TESTED ON A CAR YET. Log tag ccncVoiceKey shows every step and every PTT event it gets.
 */
final class VoiceKey {
    static final String TAG = "ccncVoiceKey";
    static final int KEYCODE_PTT = 264;
    private static final String MM = "com.hkmc.mode.IModeManager", KL = "com.hkmc.mode.IModeKeyListener";
    private static final int REGISTER = 0x4c, UNREGISTER = 0x4d;
    private static final String STOCK_PKG = "com.mobis.voicehandler";
    /** None: only the voice-app slot's presses, not mode 0x76's copy of every key (the button would come twice). */
    private static final int[] MODES = {};
    static final String VOICE_PKG = "dev.ccnc.voice";
    static final ComponentName VOICE = new ComponentName(VOICE_PKG, VOICE_PKG + ".VoiceActivity");
    /** Voice's window is opened by its service, not an activity: CarPlay (or whatever is in front) is never paused. */
    static final ComponentName VOICE_SERVICE = new ComponentName(VOICE_PKG, VOICE_PKG + ".KeepWarm");
    static final String VOICE_OPEN = "dev.ccnc.voice.OPEN";
    /** Extra on the intent that opens ccNC Voice: it was the button (VoiceActivity ignores it during a call or reversing). */
    static final String EXTRA_KEY = "ccnc.key";
    private static final long CHECK_MS = 15000, RECLAIM_AFTER_BOOT_MS = 5 * 60000, RECLAIM_AFTER_RESTART_MS = 90000;
    /** A press held this long is a hold (the car's own long press is at 500 ms), whatever flags arrive. */
    private static final long SHORT_MS = 450;
    private static final int FLAG_CANCELED = 0x20, FLAG_LONG_PRESS = 0x80, FLAG_CANCELED_LONG_PRESS = 0x100,
            FLAG_TAINTED = 0x80000000;

    private static VoiceKey instance;

    /** Main thread, once per process. Never throws: without it the button stays the car's. */
    static void install(Context c) {
        if (instance != null) return;
        try { instance = new VoiceKey(c.getApplicationContext()); }
        catch (Throwable t) { Log.w(TAG, "voice button off", t); }
    }

    private final Context ctx;
    private final Handler work;
    private final Listener listener = new Listener();
    // ---- work thread (claimed is also read on binder threads) ----
    private volatile boolean claimed;
    private int stockPid;          // the stock voice app's process last seen (0: not running)
    private long reclaimUntil = RECLAIM_AFTER_BOOT_MS;   // elapsedRealtime: claim again on every check until then
    private boolean noService;     // not a head unit, or refused: stop trying
    private int claimLogged;
    // ---- binder threads (one-way calls to one binder come in order) ----
    private volatile boolean down, held;
    private volatile long downAt;

    private VoiceKey(Context c) {
        ctx = c;
        HandlerThread t = new HandlerThread(TAG);
        t.start();
        work = new Handler(t.getLooper());
        work.post(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            work.removeCallbacks(this);
            try { check(); } catch (Throwable t) { Log.w(TAG, "check", t); }
            if (!noService) work.postDelayed(this, CHECK_MS);
        }
    };

    private void check() {
        if (noService) return;
        boolean want = liveOn();   // with or without ccNC Voice: the patched stock app doesn't answer the button
        int pid = pidOf(STOCK_PKG);
        long now = SystemClock.elapsedRealtime();
        if (pid != 0 && pid != stockPid) {
            if (stockPid != 0) Log.i(TAG, "stock voice app restarted (pid " + stockPid + " -> " + pid + ")");
            if (stockPid != 0 || now > reclaimUntil) reclaimUntil = Math.max(reclaimUntil, now + RECLAIM_AFTER_RESTART_MS);
            stockPid = pid;
        }
        if (!want) {
            if (claimed) { release(); Log.i(TAG, "released: the stock voice app has the button"); }
            return;
        }
        if (!claimed) claim();
        else if (now < reclaimUntil && release()) claim();   // the stock app may have registered after ccNC
    }

    private boolean claim() {
        IBinder mm = service();
        if (mm == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(MM);
            d.writeStrongBinder(listener);
            d.writeIntArray(MODES);
            d.writeString(VoiceKey.class.getName());
            d.writeString(STOCK_PKG);
            mm.transact(REGISTER, d, r, 0);
            r.readException();
            claimed = true;
            Log.i(TAG, "claimed the voice button" + (claimLogged++ < 3 ? "" : " (again)"));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "claim failed: the button stays the car's", t);
            noService = t instanceof SecurityException;   // refused: don't ask every 15 s
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    /** Takes ccNC's listener out of the car's lists. False when that may not have happened (then don't register again:
     *  the car would see the same binder still listed and skip the registration). */
    private boolean release() {
        IBinder mm = service();
        if (mm == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(MM);
            d.writeStrongBinder(listener);
            mm.transact(UNREGISTER, d, r, 0);
            r.readException();
            claimed = false;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "release", t);
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    private IBinder service() {
        try {
            String name = (String) Class.forName("com.hkmc.Service").getField("MODE_SERVICE").get(null);
            IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
            if (b == null) Log.w(TAG, "no " + name + " service");
            return b;
        } catch (ClassNotFoundException e) {
            noService = true;   // not a head unit
            Log.i(TAG, "not a head unit: voice button left alone");
            return null;
        } catch (Throwable t) {
            Log.w(TAG, "mode service", t);
            return null;
        }
    }

    private int pidOf(String pkg) {
        try {
            List<ActivityManager.RunningAppProcessInfo> ps =
                    ((ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE)).getRunningAppProcesses();
            if (ps != null) for (ActivityManager.RunningAppProcessInfo p : ps) if (pkg.equals(p.processName)) return p.pid;
        } catch (Throwable t) { Log.w(TAG, "processes", t); }
        return 0;
    }

    /** The voicekey patch is in the running car: its record ({@link SystemChanges#voiceKeyOn}) as at this boot's first
     *  look, kept per boot id (Home's process can restart; a rebuild changes the record, the car only at the restart). */
    private boolean liveOn() {
        String boot = bootId();
        SharedPreferences p = ctx.getSharedPreferences("voicekey", Context.MODE_PRIVATE);
        if (boot == null) return SystemChanges.voiceKeyOn();
        if (!boot.equals(p.getString("boot", null)))
            p.edit().putString("boot", boot).putBoolean("on", SystemChanges.voiceKeyOn()).commit();
        return p.getBoolean("on", false);
    }

    private static String bootId() {
        try {
            BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"));
            try { String s = r.readLine(); return s == null ? null : s.trim(); } finally { r.close(); }
        } catch (Throwable t) { return null; }
    }

    static boolean voiceInstalled(Context c) {
        try { return c.getPackageManager().getActivityInfo(VOICE, 0) != null; }
        catch (Throwable t) { return false; }
    }

    /** A PTT event the car sent to the voice-app slot (binder thread). A press let go before it became a hold opens ccNC Voice. */
    void key(int action, int flags, int keyCode, int repeat) {
        if (keyCode != KEYCODE_PTT) return;
        Log.i(TAG, "PTT action=" + action + " flags=0x" + Integer.toHexString(flags) + " repeat=" + repeat);
        boolean longish = (flags & (FLAG_LONG_PRESS | FLAG_TAINTED)) != 0 || repeat > 0;
        if (action == 0) {                       // KeyEvent.ACTION_DOWN
            if (repeat == 0 && !longish) { down = true; held = false; downAt = SystemClock.uptimeMillis(); }
            else held = true;
        } else if (action == 1) {                // KeyEvent.ACTION_UP
            boolean shortPress = down && !held && !longish && (flags & (FLAG_CANCELED | FLAG_CANCELED_LONG_PRESS)) == 0
                    && SystemClock.uptimeMillis() - downAt < SHORT_MS;
            down = false; held = false;
            if (shortPress) open();
        }
    }

    private void open() {
        if (!claimed || !liveOn()) return;
        if (!voiceInstalled(ctx)) {
            // uninstalled: its patch (the stock app doesn't answer the button) stays in until the restart
            Log.i(TAG, "voice button: ccNC Voice isn't installed; the car's button comes back at the restart");
            Notice.show(ctx, "ccNC Voice was uninstalled. Restart to use the car's voice button.");
            return;
        }
        try {
            // a press while Voice is open closes it (Voice decides)
            if (ctx.startService(new Intent(VOICE_OPEN).setComponent(VOICE_SERVICE).putExtra(EXTRA_KEY, "ptt")) == null)
                ctx.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(VOICE)   // an older Voice
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_KEY, "ptt"));
            Log.i(TAG, "voice button -> ccNC Voice");
        } catch (Throwable t) { Log.w(TAG, "open ccNC Voice", t); }
    }

    /** The car's IModeKeyListener, by hand (its stub is on the car's boot classpath only). */
    private final class Listener extends Binder {
        Listener() { attachInterface(null, KL); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == INTERFACE_TRANSACTION) { if (reply != null) reply.writeString(KL); return true; }
            if (code < 1 || code > 7) return false;
            try {
                data.enforceInterface(KL);
                if (code <= 3) {
                    int action = data.readInt(), fl = data.readInt(), device = data.readInt(), keyCode = data.readInt();
                    data.readInt(); data.readInt();                    // scanCode, metaState
                    int repeat = data.readInt();
                    key(action, fl, keyCode, repeat);
                }
                // 4 onRSELock, 5 onKeyStuck, 6 onKeyLock, 7 onKeySwap: nothing to do
            } catch (Throwable t) { Log.w(TAG, "key event " + code, t); }
            if (reply != null) reply.writeNoException();
            return true;
        }
    }
}
