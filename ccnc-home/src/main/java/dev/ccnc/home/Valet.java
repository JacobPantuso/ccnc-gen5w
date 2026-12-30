package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * The car's stock Valet Mode, as ccNC Home sees it. Read-only: ccNC never starts or ends valet mode and never
 * touches its PIN.
 *
 * How the stock unit does it (CEEV.CAN 250818):
 *   - HKMC_TAppVRM (com.hkmc.telematics.apps.Vrm.main) runs valet mode. Bluelink > Valet Mode
 *     (ValetModePWSettingActivityNew) sets the PIN and starts ValetModeServiceNew; Bluelink's phone app can start
 *     it remotely too. The service adds a full-screen lock view (window type 2032, layer 19, under the status bar
 *     and over every app and ccNC overlay), hides the status bar widgets and ends only on the stock PIN keypad
 *     (5 wrong tries lock it) or from the Bluelink center.
 *   - It broadcasts com.hkmc.intent.action.VALET_ON when it starts (extra VALET_IS_RESTART after a reboot) and
 *     VALET_OFF when it ends (extra VALET_MODE: 0 PIN, 1 remote screen lock, 2 digital key), then starts HOME.
 *   - The state is kept in HKMC_TAppService's provider content://com.hkmc.telematics.service.valetmode.db
 *     .ValetModeDB/valet (table ValetModeInfo): valet_mode 1 = on, screen_lock_mode 1 = remote lock,
 *     valet_digital_key 1 = digital-key valet. HKMC_GPM (Android Auto) reads it the same way (sink.d.d.cN()).
 *   - The feature flag is com.hkmc.Feature.hasFeature("com.hkmc.software.telematics.valetmode").
 *
 * The broadcasts aren't protected (any app can send them), so they only trigger a fresh read of the provider:
 * the provider is the state. The query names its three columns only: the same table holds valet_password, and
 * ccNC must never read it. On the emulator (no provider) a debuggable build takes the broadcast's word for it,
 * so the screen can be previewed:
 *   adb shell am broadcast -a com.hkmc.intent.action.VALET_ON
 *   adb shell am broadcast -a com.hkmc.intent.action.VALET_OFF
 */
final class Valet {
    static final String TAG = "ccncValet";
    static final String ON = "com.hkmc.intent.action.VALET_ON", OFF = "com.hkmc.intent.action.VALET_OFF";
    static final String DB_UPDATE = "com.hkmc.intent.action.VALET_DB_DATA_UPDATE";
    static final String FEATURE = "com.hkmc.software.telematics.valetmode";
    static final Uri URI = Uri.parse("content://com.hkmc.telematics.service.valetmode.db.ValetModeDB/valet");
    /** Never "*": the table also holds the valet PIN. */
    static final String[] COLUMNS = {"valet_mode", "screen_lock_mode", "valet_digital_key"};

    /** Off, or how the valet was started. */
    enum Mode { OFF, PIN, REMOTE, DIGITAL_KEY }

    interface Listener { void onValet(Mode mode); }

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final boolean debuggable;
    private Mode mode = Mode.OFF;
    /** Emulator preview only (debuggable, no provider): the last broadcast's claim, kept across recreate(). */
    private static Mode preview = Mode.OFF;
    private boolean registered;
    /** The last state read, for what draws over the stock lock screen. */
    private static volatile Mode now = Mode.OFF;
    static boolean on() { return now != Mode.OFF; }
    /** Bumped by every read and by stop(): a read that finishes after a newer one (or after stop) is dropped. */
    private int gen;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            Log.i(TAG, "broadcast " + a);
            refresh(ON.equals(a) ? Mode.PIN : OFF.equals(a) ? Mode.OFF : null);
        }
    };

    Valet(Context c, Listener l) {
        ctx = c.getApplicationContext();
        listener = l;
        debuggable = (ctx.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    void start() {
        if (!registered) {
            IntentFilter f = new IntentFilter(ON);
            f.addAction(OFF);
            f.addAction(DB_UPDATE);
            try { ctx.registerReceiver(receiver, f); registered = true; } catch (Throwable t) { Log.w(TAG, "register", t); }
        }
        refresh(null);
    }

    void stop() {
        gen++;
        if (registered) { registered = false; try { ctx.unregisterReceiver(receiver); } catch (Throwable ignored) { } }
    }

    /** Reads the provider off the main thread. {@code hint} is the broadcast's claim, used only without a provider. */
    void refresh(final Mode hint) {
        final int my = ++gen;
        if (debuggable && hint != null) preview = hint;
        final Mode fallback = debuggable ? preview : Mode.OFF;
        new Thread(new Runnable() {
            @Override public void run() {
                Mode m = read();
                if (m == null) m = fallback;
                final Mode r = m;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (my != gen) return;
                        now = r;
                        if (r == mode) return;
                        Log.i(TAG, "valet " + mode + " -> " + r);
                        mode = r;
                        listener.onValet(r);
                    }
                });
            }
        }, "ccncValet").start();
    }

    /** The stock state, or null when this unit has no valet provider (or it can't be read). */
    private Mode read() {
        if (!supported()) return null;
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(URI, COLUMNS, null, null, null);
            if (c == null) return null;
            int on = 0, lock = 0, dk = 0;
            // The stock readers take the last row (there is one).
            while (c.moveToNext()) {
                on = c.getInt(0);
                lock = c.getInt(1);
                dk = c.getInt(2);
            }
            if (on != 1) return Mode.OFF;
            return lock == 1 ? Mode.REMOTE : dk == 1 ? Mode.DIGITAL_KEY : Mode.PIN;
        } catch (Throwable t) {
            Log.w(TAG, "read", t);
            return null;
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) { }
        }
    }

    /** com.hkmc.Feature, the unit's feature list. Not there (an emulator): not supported. */
    private static boolean supported() {
        try {
            Object r = Class.forName("com.hkmc.Feature").getMethod("hasFeature", String.class).invoke(null, FEATURE);
            return Boolean.TRUE.equals(r);
        } catch (Throwable t) {
            return false;
        }
    }
}
