package dev.ccnc.charge;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;

import dev.ccnc.common.ChargeLight;
import dev.ccnc.common.DevMenu;
import dev.ccnc.common.Gear;

/**
 * While the car is on and charging (AC or DC), the ambient light turns green and goes on and off every two seconds; then the owner's own
 * light comes back. Runs while the car is on (Wake starts it).
 *
 *   Colour      chosen through the stock settings app, as ccNC's Ambient Light widget does (SCONTROL_SET_REQ / GET_REQ).
 *   Brightness  VehicleInfoManager.setSMLConfiguration(5, step), as that app sends it; only when the step changes.
 *   Reading     requestSMLStatus() is answered with the broadcast SML_STATUS_CHANGED. Should that not reach an ordinary
 *               app, the car's log has the same values.
 *
 * The owner's colour and brightness are stored before anything is changed, and forgotten only once the car reports them
 * again, so a stop halfway is put right at the next start. Some cars (an Ioniq 6) have two zones: the reports and setSMLRGB
 * are the upper one, the lower one is in USMManager. The stock app can put back only the lower one: after a restart it
 * no longer knows a custom dual colour and sends black, which the light drops. The upper zone then stays green under
 * another colour's key, so the key alone doesn't say that the owner's light is back ({@link #stuck}). Nothing starts when they can't be read, or with the light
 * switched off. A change the owner makes meanwhile wins: theirs stays, and the green doesn't return in this charge.
 */
public final class GlowService extends Service implements Runnable {
    private static final String TAG = "ccncCharge", ON = "on",
            GET_REQ = "com.mobis.intent.action.SCONTROL_GET_REQ", GET_RES = "com.mobis.intent.action.SCONTROL_GET_RES",
            SET_REQ = "com.mobis.intent.action.SCONTROL_SET_REQ", SET_RES = "com.mobis.intent.action.SCONTROL_SET_RES",
            STATUS = "com.mobis.intent.action.SML_STATUS_CHANGED", EXTRA = "com.mobis.intent.extra.SML_STATUS";
    private static final int BRIGHTNESS = 5, FAST = 0x28, STD = 0x1c, SOC = 0x19, CUSTOM = 761, CUSTOM_HMC = 772, CUSTOM_DUAL = 779;
    private static final int GIVE_UP_MS = 60000;   // with the car off
    private static final int RETRY_MS = 10000, RETRY_SLOW_MS = 60000, RENEW_MS = 15000;

    /** on: TRUE switched on, FALSE switched off, null not known (the head unit just started). */
    static void start(Context c, Boolean on) {
        Intent i = new Intent(c, GlowService.class);
        if (on != null) i.putExtra(ON, on.booleanValue());
        try { c.startService(i); } catch (Throwable t) { Log.w(TAG, "light: " + t); }
    }

    private Thread thread, recording;
    private volatile boolean quit;
    private volatile Boolean on;
    private volatile long offAt;
    private volatile int startId;
    /** From the car: the selected colour (-1 none yet), the light's last report, and whether reports reach us at all. */
    private volatile int colour = -1;
    private volatile int[] status;
    private volatile boolean heard;
    private final long[] sentAt = new long[Glow.MAX + 1];
    /** Set while breathing: a brightness we didn't send. */
    private volatile boolean breathing;
    private volatile int ownersBrightness;

    private Object hev, light, bcm, usm;
    private Method hevGet;
    private int idle;
    /** The owner took the light over: not again until the next charge. */
    private boolean skip;
    private boolean wanted;
    private volatile long lookedAt, retryAt;
    private long renewedAt;
    /** Tries in a row the car didn't answer. */
    private int misses;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && i.hasExtra(ON)) {
            on = i.getBooleanExtra(ON, false);
            offAt = on ? 0 : SystemClock.elapsedRealtime();
            lookedAt = 0; retryAt = 0;
        }
        startId = id;   // last: whoever sees the new start also sees what it says
        if (thread == null) {
            IntentFilter f = new IntentFilter(GET_RES);
            f.addAction(SET_RES); f.addAction(STATUS);
            registerReceiver(answers, f);
            thread = new Thread(this, "ccnc-charge-light");
            thread.start();
            recording = new Thread(record, "ccnc-charge-record");
            recording.start();
        }
        wake();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        quit = true;
        wake();
        try { unregisterReceiver(answers); } catch (Throwable ignored) { }
        super.onDestroy();
    }

    private final BroadcastReceiver answers = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (STATUS.equals(i.getAction())) {
                int[] s = Glow.status(i.getByteArrayExtra(EXTRA));
                if (s == null) return;
                heard = true;
                status = s;
                if (breathing) synchronized (sentAt) {
                    if (Glow.foreign(s[3], sentAt, SystemClock.elapsedRealtime())) ownersBrightness = s[3];
                }
            } else {
                if (i.getIntExtra("keyID", 0) != ChargeLight.GROUP) return;
                int v = i.getIntExtra("statusValue", -1);
                if (v > 0) colour = v;
            }
            wake();
        }
    };

    /** Writes down a DC charge as long as the car is on, whatever is on the screen and also with the light switched off. */
    private final Runnable record = new Runnable() { @Override public void run() {
        Car car = new Car(GlowService.this);
        while (!quit) {
            boolean dc = false;
            try { dc = !isOff() && car.watch(); } catch (Throwable t) { Log.w(TAG, "charge", t); }
            pause(dc ? 2000 : 4000);
        }
        Recorder.get(GlowService.this).flush();
    } };

    private synchronized void wake() { notifyAll(); }
    private synchronized void rest(long ms) { if (!quit) try { wait(ms); } catch (InterruptedException ignored) { } }
    /** The whole time, whatever comes in. */
    private void pause(long ms) {
        long end = SystemClock.elapsedRealtime() + ms, left;
        while (!quit && (left = end - SystemClock.elapsedRealtime()) > 0) rest(left);
    }

    // ---- the run ----

    @Override public void run() {
        while (!quit) {
            try {
                long now = SystemClock.elapsedRealtime();
                boolean go = want() && !skip;
                if (now >= retryAt) {
                    if (go) {
                        if (take()) { misses = 0; breathe(); } else retryAt = later();
                        if (saved() != null) give();
                    }
                    else if (saved() != null) give();
                }
                int last = startId;   // switched on again meanwhile: a newer start, and it goes on
                if (isOff() && (saved() == null || SystemClock.elapsedRealtime() - offAt > GIVE_UP_MS) && stopSelfResult(last)) return;
            } catch (Throwable t) { Log.w(TAG, "light", t); retryAt = SystemClock.elapsedRealtime() + 30000; }
            rest(3000);
        }
    }

    /** When to try again: the stock app may take a minute after a restart; a car that never answers is asked less often. */
    private long later() { return SystemClock.elapsedRealtime() + (isOff() ? 5000 : ++misses > 6 ? RETRY_SLOW_MS : RETRY_MS); }

    private boolean isOff() { return Boolean.FALSE.equals(on); }

    /** On, charging, not out of P, and the owner's switch is on. The car is asked once a second at most. */
    private boolean want() {
        if (isOff() || quit) return wanted = false;
        long now = SystemClock.elapsedRealtime();
        if (lookedAt != 0 && now - lookedAt < 1000) return wanted;
        lookedAt = now;
        int soc = flag(SOC);
        // A manager made before the car's service was up may never find it: a new one now and then.
        if ((soc < 0 || soc > 200) && now - renewedAt > RENEW_MS) { renewedAt = now; hevGet = null; bcm = null; light = null; usm = null; }
        boolean charging = soc >= 0 && soc <= 200 && (flag(FAST) == 1 || flag(STD) > 0);   // fast is 255, not reported, on a plug-in hybrid
        idle = charging ? 0 : idle + 1;
        if (idle >= 3) { skip = false; if (saved() == null) misses = 0; }
        boolean still = charging || wanted && idle < 3;   // one odd reading doesn't end it
        return wanted = still && ChargeLight.on(this) && (on != null || ignition()) && !Boolean.FALSE.equals(Gear.inP(this));
    }

    /** Stores the owner's light and turns it green. false: not now. */
    private boolean take() {
        int[] green = ChargeLight.find(this);
        if (green == null) return false;
        if (saved() == null) {
            int c = colour(), s[] = c <= 0 ? null : status();
            if (c <= 0 || s == null || s[3] < Glow.MIN || s[3] > Glow.MAX) {
                Log.i(TAG, "light: left alone, colour " + c + ", brightness " + (s == null ? "not read" : "" + s[3]));
                return false;
            }
            SharedPreferences.Editor e = prefs().edit().putInt("colour", c).putInt("r", s[0]).putInt("g", s[1]).putInt("b", s[2]).putInt("bright", s[3]);
            if (c == CUSTOM_DUAL) e.putInt("lr", lower("Red")).putInt("lg", lower("Green")).putInt("lb", lower("Blue"));
            if (!e.commit()) return false;
            Log.i(TAG, "light: the owner's is " + c + " at " + s[3]);
        }
        if (colour() != green[0]) {
            choose(green[0]);
            for (int i = 0; i < 4 && colour() != green[0]; i++) pause(500);
            if (colour != green[0]) {
                // No answer at all: the stock app isn't up yet (the head unit just started). Again in a moment.
                skip = colour > 0;
                Log.i(TAG, skip ? "light: the car didn't take the green" : "light: no answer about the colour yet");
                return false;
            }
        }
        // What the green looks like in the car's reports (the first may still have the owner's colour).
        for (int i = 0; i < 3 && !quit && !prefs().contains("gr"); i++) {
            int[] own = saved(), s = status();
            if (own[0] == green[0]) break;
            if (s != null && (s[0] != own[1] || s[1] != own[2] || s[2] != own[3])) prefs().edit().putInt("gr", s[0]).putInt("gg", s[1]).putInt("gb", s[2]).commit();
            else pause(500);
        }
        return true;
    }

    /** The upper zone is still our green, whatever colour the stock app says. s: the car's report, or null. */
    private boolean stuck(int[] own, int now, int[] s) {
        if (s == null || s[0] == own[1] && s[1] == own[2] && s[2] == own[3]) return false;
        SharedPreferences p = prefs();
        if (!p.contains("gr")) return own[0] == CUSTOM_DUAL && now == CUSTOM_DUAL;   // stopped before it was read
        return s[0] == p.getInt("gr", 0) && s[1] == p.getInt("gg", 0) && s[2] == p.getInt("gb", 0);
    }

    /** Until it's over, or the owner changes the light. */
    private void breathe() {
        int[] own = saved(), green = ChargeLight.green();
        int last = own[4];
        long start = SystemClock.elapsedRealtime(), asked = start;
        synchronized (sentAt) { java.util.Arrays.fill(sentAt, 0); sentAt[last] = start; }
        ownersBrightness = 0; breathing = true;
        Log.i(TAG, "light: green");
        try {
            while (want()) {
                long now = SystemClock.elapsedRealtime();
                if (ownersBrightness != 0) {
                    Log.i(TAG, "light: the owner set brightness " + ownersBrightness);
                    skip = true; return;
                }
                if (colour != green[0]) {
                    Log.i(TAG, "light: the owner chose " + colour);
                    skip = true;
                    pause(1500);   // the light's own report follows: give() must not take the old one for a light still green
                    return;
                }
                int v = Glow.level(now - start, own[4]);
                if (v != last) { bright(v); last = v; } else synchronized (sentAt) { sentAt[v] = now; }
                if (now - asked >= 5000) { asked = now; ask(); }
                pause(100);
            }
        } finally {
            breathing = false;
            if (ownersBrightness != 0) prefs().edit().putInt("bright", ownersBrightness).commit();
            // never left off, however this ends; give() then sees to the rest and checks it
            if (last == Glow.OFF && ownersBrightness == 0) bright(own[4]);
        }
    }

    /** The owner's light again. What's stored goes only once the car says so. */
    private void give() {
        int[] own = saved(), green = ChargeLight.find(this);
        if (green == null) {   // the car's colours can't be read just now: whether it's still green can't be told
            bright(own[4]);
            Log.w(TAG, "light: not given back yet, no colours to read");
            retryAt = later();
            return;
        }
        for (int n = 0; n < 3 && !quit; n++) {
            int now = colour();
            bright(own[4]);
            if (own[0] != green[0] && (now == green[0] || stuck(own, now, status()))) {
                choose(own[0]);
                if (n > 0 || own[0] == CUSTOM || own[0] == CUSTOM_HMC || own[0] == CUSTOM_DUAL) {
                    // The stock app brings back the custom colour picked there; one picked in ccNC Setup only the car knew.
                    // A second try sends any colour itself.
                    pause(150); rgb(own);
                    pause(1200); rgb(own);
                }
            }
            pause(700);
            int c = colour(), s[] = status();
            if (c > 0 && (own[0] == green[0] || c != green[0] && !stuck(own, c, s)) && s != null && s[3] == own[4]) {
                prefs().edit().clear().commit();
                misses = 0;
                Log.i(TAG, "light: given back, " + c + " at " + s[3]);
                return;
            }
        }
        Log.w(TAG, "light: not given back yet");
        retryAt = later();
    }

    // ---- what's stored: {colour, r, g, b, brightness} ----

    private SharedPreferences prefs() { return getSharedPreferences("glow", MODE_PRIVATE); }

    private int[] saved() {
        SharedPreferences p = prefs();
        return p.contains("colour") ? new int[]{p.getInt("colour", 0), p.getInt("r", 0), p.getInt("g", 0), p.getInt("b", 0), p.getInt("bright", Glow.MAX)} : null;
    }

    // ---- the car ----

    private void ask() {
        sendBroadcast(new Intent(GET_REQ).setPackage(ChargeLight.PKG).putExtra("type", type()).putExtra("keyID", ChargeLight.GROUP));
    }

    private int type() { int[] g = ChargeLight.green(); return g == null ? 678 : g[1]; }

    /** The selected colour's key, or -1 without an answer. */
    private int colour() {
        colour = -1;
        ask();
        long end = SystemClock.elapsedRealtime() + 1500;   // the stock app may have to start
        while (colour < 0 && !quit && SystemClock.elapsedRealtime() < end) rest(200);
        return colour;
    }

    private void choose(int key) {
        sendBroadcast(new Intent(SET_REQ).setPackage(ChargeLight.PKG).putExtra("type", type()).putExtra("keyID", ChargeLight.GROUP).putExtra("statusValue", key));
        Log.i(TAG, "light: colour " + key);
    }

    private Object light() {
        if (light == null) light = manager("com.hkmc.micom.VehicleInfoManager");
        return light;
    }

    /** {red, green, blue, brightness}, or null without an answer. */
    private int[] status() {
        status = null;
        call(light(), "requestSMLStatus", new Class<?>[0]);
        long end = SystemClock.elapsedRealtime() + 1500;
        while (status == null && !quit && SystemClock.elapsedRealtime() < end) rest(200);
        if (status != null || heard) return status;
        return Glow.logged(DevMenu.root("logcat -d -v time -s SystemService:D | grep 'SYS_SML_STATUS_M_RESP: '", 8000));
    }

    private void bright(int v) {
        synchronized (sentAt) { sentAt[v] = SystemClock.elapsedRealtime(); }
        call(light(), "setSMLConfiguration", new Class<?>[]{int.class, int.class}, BRIGHTNESS, v);
    }

    private void rgb(int[] own) {
        call(light(), "setSMLRGB", new Class<?>[]{byte[].class, byte[].class, byte[].class}, two(own[1]), two(own[2]), two(own[3]));
        SharedPreferences p = prefs();
        int r = p.getInt("lr", -1), g = p.getInt("lg", -1), b = p.getInt("lb", -1);
        if (own[0] == CUSTOM_DUAL && r >= 0 && g >= 0 && b >= 0)   // 2: two colours
            call(usm(), "setDualLightALL", new Class<?>[]{int.class, int.class, int.class, int.class}, 2, r, g, b);
    }

    private Object usm() {
        if (usm == null) usm = manager("com.hkmc.usm.USMManager");
        return usm;
    }

    /** The lower zone's Red, Green or Blue, or -1. */
    private int lower(String part) {
        Object v = call(usm(), "getDualLight_Bottom" + part, new Class<?>[0]);
        return v instanceof Number ? ((Number) v).intValue() : -1;
    }

    private static byte[] two(int v) { return new byte[]{(byte) (v >> 8), (byte) v}; }

    private boolean ignition() {
        if (bcm == null) bcm = manager("com.hkmc.bcm.BCMManager");
        return Boolean.TRUE.equals(call(bcm, "getIGNStatus", new Class<?>[0]));
    }

    private int flag(int f) {
        try {
            if (hevGet == null) {
                hev = manager("com.hkmc.hev.HEVManager");
                hevGet = hev.getClass().getMethod("getHEVStatus", int.class);
            }
            return ((Number) hevGet.invoke(hev, f)).intValue();
        } catch (Throwable t) { hevGet = null; return -1; }
    }

    /** Made on the main thread: the car's managers answer on the looper they're made on. */
    private Object manager(final String cls) {
        final Object[] out = new Object[1];
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() { @Override public void run() {
            try { out[0] = Class.forName(cls).getConstructor(Context.class).newInstance(getApplicationContext()); }
            catch (Throwable t) { Log.w(TAG, cls + ": " + t); }
            done.countDown();
        } });
        try { done.await(5, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        return out[0];
    }

    private static Object call(Object o, String name, Class<?>[] types, Object... args) {
        if (o == null) return null;
        try { return o.getClass().getMethod(name, types).invoke(o, args); }
        catch (Throwable t) { Log.w(TAG, name + ": " + t); return null; }
    }
}
