package dev.ccnc.common;

import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

/**
 * The outside temperature from the car's own sensor, so it works with no data connection. The climate service
 * ({@code com.hkmc.micom.datc}) sends it to its listeners in onTemperatureInformation: eight (temperature, state)
 * pairs, driver C/F, passenger C/F, outside C/F, rear C/F (named drTempC ... amTempC, amStateC ... in the
 * framework's DATCTemperatureListener). The outside one is the 5th pair; an Ioniq 6 log had 5.0 there while the
 * sensor read 5 °C and the weather 3 °C. -40 is the "no reading" value: that Celsius car left the Fahrenheit pair
 * at -40, so a Fahrenheit car is expected to send only the 6th pair (°F), which is then turned into °C here. Kept
 * in °C either way; WeatherFeed.Report shows it in the unit the car uses.
 * Read-only: register and unregister a listener, as ccNC Climate and Home's QuickClimate already do.
 */
public final class CarTemp {

    public interface Listener { void onCarTemp(double c); }

    private static final String TAG = "ccncCarTemp";
    private static final String SERVICE = "com.hkmc.micom.datc", IFACE = "com.hkmc.datc.IDATCService";
    private static final String LISTENER_IFACE = "com.hkmc.datc.IDATCListener";
    private static final int T_REGISTER = 0x1, T_UNREGISTER = 0x2, L_TEMP_INFO = 0x1;
    /** a reading older than this isn't used */
    private static final long FRESH_MS = 30 * 60000L;

    private static volatile double lastC = Double.NaN;
    private static volatile long lastAt;

    /** The car's last outside reading in °C if it is recent, else NaN. */
    public static double now() {
        long at = lastAt;
        return at != 0 && SystemClock.elapsedRealtime() - at < FRESH_MS ? lastC : Double.NaN;
    }

    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** at a cold boot the climate service may come up after the app: tried again this often, for 5 minutes */
    private static final long RETRY_MS = 15000;
    private static final int RETRIES = 20;
    private int retries;
    private final Runnable retry = new Runnable() { @Override public void run() { register(); } };
    private IBinder service;
    private boolean registered;

    private final Binder binder = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code != L_TEMP_INFO) {
                try { return super.onTransact(code, data, reply, flags); } catch (Throwable t) { return false; }
            }
            try {
                data.enforceInterface(LISTENER_IFACE);
                float c = Float.NaN, f = Float.NaN;
                for (int i = 0; i < 6 && data.dataAvail() >= 8; i++) {
                    float v = data.readFloat();
                    data.readInt();
                    if (i == 4) c = v;
                    else if (i == 5) f = v;
                }
                if (c > -39.5f && c < 70f) got(c);                                     // a Celsius car
                else if (f > -39.5f && f < 158f) got((f - 32f) * 5f / 9f);              // a Fahrenheit car
            } catch (Throwable t) {
                Log.w(TAG, "temperature parse failed", t);
            }
            return true;
        }
    };

    public CarTemp(Listener listener) { this.listener = listener; }

    private void got(final double c) {
        boolean changed = Double.isNaN(now()) || Math.abs(c - lastC) >= 0.5;
        lastC = c;
        lastAt = SystemClock.elapsedRealtime();
        if (!changed) return;
        Log.i(TAG, "outside " + c + "C");
        main.post(new Runnable() { @Override public void run() { if (registered && listener != null) listener.onCarTemp(c); } });
    }

    /** Listens to the climate service; nothing happens off the car (no service). */
    public void start() {
        main.removeCallbacks(retry);
        retries = 0;
        register();
    }

    private void register() {
        if (registered) return;
        if (retries++ < RETRIES) main.postDelayed(retry, RETRY_MS);
        try {
            if (service == null) {
                Class<?> sm = Class.forName("android.os.ServiceManager");
                service = (IBinder) sm.getMethod("getService", String.class).invoke(null, SERVICE);
            }
            if (service == null) return;
            transact(T_REGISTER);
            registered = true;
            main.removeCallbacks(retry);
        } catch (Throwable t) {
            service = null;
            Log.w(TAG, "register failed", t);
        }
    }

    public void stop() {
        main.removeCallbacks(retry);
        if (!registered) return;
        registered = false;
        try { transact(T_UNREGISTER); } catch (Throwable t) { Log.w(TAG, "unregister failed", t); }
    }

    private void transact(int code) throws Exception {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeStrongBinder(binder);
            d.writeStrongBinder(binder);
            service.transact(code, d, r, 0);
            r.readException();
        } finally {
            d.recycle();
            r.recycle();
        }
    }
}
