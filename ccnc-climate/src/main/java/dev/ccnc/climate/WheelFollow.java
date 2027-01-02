package dev.ccnc.climate;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

/**
 * The steering wheel heater as the car reports it, for cars whose USM doesn't (a Kia EV6): the wheel's own button
 * changes it without ccNC. The body controller passes it to its listeners,
 * IBCMListener.onRemoteTeleHeatingStatusChanged(C_StrgWhlHeatedState, C_DefoggerRly): the current value on
 * registering, then every wheel or defogger message (the stock voice app follows it the same way, HKMC_VoiceHandler V016).
 *
 * Not yet seen by us on an EV6 with the heater on. So a 0 means "off" only once the car has said 1: on a car that always
 * says 0, the wheel keeps showing ccNC's own last press, as before.
 */
final class WheelFollow {
    private static final String TAG = "ccncUsm";
    private static final String SERVICE = "com.hkmc.bcm.IBCMService", LISTENER = "com.hkmc.bcm.IBCMListener";
    private static final int L_HEAT = 0x14, L_DIGITAL_KEY = 0x25, L_MODEM_INFO = 0x27, L_LAST = 0x37;

    private WheelFollow() { }

    /** The wheel as last known in this app: the car's word where it gives one, else ccNC's own last press. */
    private static volatile boolean on;
    private static int last = -1;
    /** The car has said 1 at least once: from then on its 0 is believed too. */
    private static boolean reports;
    private static long pressedAt;
    /** How long after a press the car may still repeat the old value. */
    private static final long SETTLE_MS = 3000;

    static boolean on() { return on; }

    /** The car or a press has said something, so {@link #on} isn't just its starting value. */
    static synchronized boolean heardAny() { return reports || pressedAt != 0; }

    /** ccNC turned the wheel on or off. {@code ms}: uptime, as in {@link #heard}. */
    static synchronized void pressed(boolean now, long ms) { on = now; pressedAt = ms; }

    /**
     * A value from the car: 1 on, 0 off, anything else says nothing. The rear defogger shares the message, so the old
     * value can be repeated right after a press, before the car has followed: that repeat is passed over.
     */
    static synchronized void heard(int v, long ms) {
        if (v != 0 && v != 1) return;
        boolean repeat = v == last;
        last = v;
        if (v == 1) reports = true;
        if (!reports || repeat && pressedAt != 0 && ms - pressedAt < SETTLE_MS) return;
        on = v == 1;
    }

    private static int carSaid = -1;

    /** The wheel's value from the car; kept until the wheel is followed, which can be decided after the first message. */
    private static synchronized void last(int v) {
        carSaid = v;
        if (wheel) heard(v, android.os.SystemClock.uptimeMillis());
    }

    private static Binder listener;
    private static IBinder registeredWith;
    private static Boolean known;
    private static volatile boolean failed;
    /** The wheel is followed too: only on cars whose USM doesn't report it. The rear defogger always is. */
    private static volatile boolean wheel;
    private static final Object REGISTER = new Object();   // never held by the car's own calls into the listener

    static synchronized void followWheel() {
        if (wheel) return;
        wheel = true;
        if (carSaid >= 0) heard(carSaid, android.os.SystemClock.uptimeMillis());
    }

    /** Starts listening (once; again if the car's service restarted). Called on the worker thread. */
    static void start(IBinder bcm) {
        try { synchronized (REGISTER) { register(bcm); } } catch (Throwable t) {
            if (!failed) Log.w(TAG, "wheel: can't follow the car", t);   // once: it is tried again at every poll
            failed = true;
        }
    }

    /**
     * Whether this firmware numbers the listener's calls as the ones decoded: 250818 has 54 calls, 260903
     * adds a 55th at the end. Two of them
     * must be answered with an array: a wrong answer throws inside system_server and restarts the unit, so on any
     * other numbering ccNC doesn't listen.
     */
    private static boolean known() {
        if (known != null) return known;
        boolean ok = false;
        int count = 0, max = 0;
        try {
            Class<?> stub = Class.forName(LISTENER + "$Stub");
            for (java.lang.reflect.Field f : stub.getDeclaredFields()) {
                if (!f.getName().startsWith("TRANSACTION_")) continue;
                f.setAccessible(true);
                count++;
                max = Math.max(max, f.getInt(null));
            }
            ok = count == max && (max == L_LAST || max == L_LAST - 1) && code(stub, "onRemoteTeleHeatingStatusChanged") == L_HEAT
                    && code(stub, "onDigitalKeyDataChanged") == L_DIGITAL_KEY && code(stub, "onModemInfoChanged") == L_MODEM_INFO;
        } catch (Throwable t) {
            Log.w(TAG, "wheel: listener not readable", t);
        }
        if (!ok) Log.i(TAG, "wheel: not following the car, its listener is numbered differently (" + count + " calls, last " + max + ")");
        return known = ok;
    }

    private static int code(Class<?> stub, String name) throws Exception {
        java.lang.reflect.Field f = stub.getDeclaredField("TRANSACTION_" + name);
        f.setAccessible(true);
        return f.getInt(null);
    }

    private static void register(IBinder b) throws Exception {
        if (b == null || b == registeredWith && b.isBinderAlive() || !known()) return;
        if (listener == null) listener = new Binder() {
            // Every call is answered the way the stock Stub does: a plain writeNoException, except the two whose byte[]
            // is an out parameter, which must carry an array of the length sent (see ccNC Voice's Windows: without it
            // the unit reboots). Nothing here may throw back into system_server.
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                if (code == INTERFACE_TRANSACTION) {
                    if (reply != null) reply.writeString(LISTENER);
                    return true;
                }
                if (code < FIRST_CALL_TRANSACTION || code > L_LAST) return false;
                boolean array = code == L_DIGITAL_KEY || code == L_MODEM_INFO;
                byte[] back = null;
                try {
                    data.enforceInterface(LISTENER);
                    if (array) {
                        int n = data.readInt();
                        back = n < 0 ? null : new byte[n];
                    } else if (code == L_HEAT) {
                        int v = data.readInt(), defogger = data.readInt();
                        RearDefog.heard(defogger);
                        last(v);
                        Log.i(TAG, "wheel: car says " + v + " (defogger " + defogger + "), shown " + (on ? "on" : "off"));
                    }
                } catch (Throwable t) {
                    // a call we can't read: answer it all the same
                }
                if (reply != null && (flags & FLAG_ONEWAY) == 0) {
                    reply.writeNoException();
                    if (array) reply.writeByteArray(back);
                }
                return true;
            }
        };
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SERVICE);
            data.writeStrongBinder(listener);
            data.writeStrongBinder(new Binder());
            b.transact(0x1, data, reply, 0);   // registerBCMListener
            reply.readException();
            registeredWith = b;
        } finally { data.recycle(); reply.recycle(); }
        Log.i(TAG, "wheel: following the car");
    }
}
