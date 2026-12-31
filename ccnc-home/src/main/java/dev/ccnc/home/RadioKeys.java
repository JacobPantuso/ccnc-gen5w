package dev.ccnc.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

/**
 * The steering wheel's up / down button while the radio plays: a short press goes to ccNC Radio (WheelStep), which picks
 * the next ccNC favourite where the car itself does nothing.
 *
 * The car (automotive-service, ModeKeyDispatcher) sends KEYCODE_CHANNEL_UP / _DOWN to the key listeners of the source
 * playing, so ccNC registers one for the radio's sources, under its own name, next to the stock radio's, which keeps
 * getting them. On this car's radio the down button is "next" and the up button "previous" (HKMC_RadioNA), so here too. A
 * hold is the car's own seek. The binder calls are {@link VoiceKey}'s. Log tag ccncRadioKeys.
 */
final class RadioKeys {
    static final String TAG = "ccncRadioKeys";
    private static final String MM = "com.hkmc.mode.IModeManager", KL = "com.hkmc.mode.IModeKeyListener";
    private static final int REGISTER = 0x4c, UP = 166, DOWN = 167;
    /** FM, FM2, AM, SiriusXM. */
    private static final int[] MODES = {2, 3, 4, 0xd};
    private static final ComponentName STEP = new ComponentName("dev.ccnc.radio", "dev.ccnc.radio.WheelStep");
    private static final long SHORT_MS = 450, RETRY_MS = 15000, TWICE_MS = 80;
    /** KeyEvent flags: cancelled, long press, cancelled by a long press, tainted. */
    private static final int NOT_SHORT = 0x20 | 0x80 | 0x100 | 0x80000000;

    private static RadioKeys instance;

    /** Main thread, once per process. Never throws. */
    static void install(Context c) {
        if (instance != null) return;
        try { instance = new RadioKeys(c.getApplicationContext()); } catch (Throwable t) { Log.w(TAG, "off", t); }
    }

    private final Context ctx;
    private final Handler work;
    private final Listener listener = new Listener();
    // binder threads (one-way calls to one binder come in order)
    private int down;
    private long downAt, lastAt;

    private RadioKeys(Context c) {
        ctx = c;
        HandlerThread t = new HandlerThread(TAG);
        t.start();
        work = new Handler(t.getLooper());
        work.post(register);
    }

    private final Runnable register = new Runnable() { @Override public void run() {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            String name = (String) Class.forName("com.hkmc.Service").getField("MODE_SERVICE").get(null);
            IBinder mm = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
            if (mm == null) { work.postDelayed(this, RETRY_MS); return; }
            d.writeInterfaceToken(MM);
            d.writeStrongBinder(listener);
            d.writeIntArray(MODES);
            d.writeString(RadioKeys.class.getName());
            d.writeString(ctx.getPackageName());
            mm.transact(REGISTER, d, r, 0);
            r.readException();
            Log.i(TAG, "listening");
        } catch (ClassNotFoundException e) { Log.i(TAG, "not a head unit");
        } catch (SecurityException e) { Log.w(TAG, "refused", e);
        } catch (Throwable t) { Log.w(TAG, "register", t); work.postDelayed(this, RETRY_MS);
        } finally { d.recycle(); r.recycle(); }
    } };

    private synchronized void key(int action, int flags, int keyCode, int repeat) {
        if (keyCode != UP && keyCode != DOWN) return;
        long now = SystemClock.uptimeMillis();
        if (action == 0) {
            if (repeat == 0 && (flags & NOT_SHORT) == 0) { if (down != keyCode) { down = keyCode; downAt = now; } }
            else down = 0;                                                       // held: the car seeks
        } else if (action == 1) {
            boolean press = down == keyCode && (flags & NOT_SHORT) == 0 && now - downAt < SHORT_MS && now - lastAt > TWICE_MS;
            down = 0;
            if (!press) return;
            lastAt = now;
            final boolean next = keyCode == DOWN;
            work.post(new Runnable() { @Override public void run() {
                try {
                    Log.i(TAG, next ? "next" : "previous");
                    if (ctx.startService(new Intent().setComponent(STEP).putExtra("next", next)) == null) Log.w(TAG, "no ccNC Radio");
                } catch (Throwable t) { Log.w(TAG, "step", t); }
            } });
        }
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
                    int action = data.readInt(), fl = data.readInt();
                    data.readInt();                                    // device
                    int keyCode = data.readInt();
                    data.readInt(); data.readInt();                    // scanCode, metaState
                    key(action, fl, keyCode, data.readInt());
                }
            } catch (Throwable t) { Log.w(TAG, "key event " + code, t); }
            if (reply != null) reply.writeNoException();
            return true;
        }
    }
}
