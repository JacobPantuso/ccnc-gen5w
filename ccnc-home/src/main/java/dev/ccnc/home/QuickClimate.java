package dev.ccnc.home;

import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.util.Log;

import java.util.Locale;

/**
 * The climate readout for Quick Control's Climate widget: driver and passenger temperatures, on/off, AUTO and the
 * fan, read-only. It listens to the car's DATC service (com.hkmc.micom.datc, com.hkmc.datc.IDATCService) the way
 * ccNC Climate's DatcSource does, with its own listener, only while the panel is open (the service keeps one entry
 * per listener binder; the stock climate screen and the split screen listen at the same time).
 *   IDATCService 1 registerDATCListener(listener, cb), 2 unregisterDATCListener(listener, cb), 6 isUnitCelsius(unit)
 *   IDATCListener 1 onTemperatureInformation(7 x (float, int): DrC, DrF, PsC, PsF, ...), 3 onDATCStatus(DatcStatus)
 *   DatcStatus (parcel ints, 0 = non-null flag): 4 TempUnit, 6 Auto, 7 OpStatus (1 on), 14 MainBlower (2..9 = 1..8),
 *   22 DriverOnly (1 on), 32 SyncDisp (1 = synced).
 * Without the car (emulator) it shows demo values.
 */
final class QuickClimate {
    interface Listener { void onClimate(); }

    private static final String TAG = "ccncQuick", IFACE = "com.hkmc.datc.IDATCService", LIFACE = "com.hkmc.datc.IDATCListener";

    /** Celsius set points (NaN until read). */
    volatile float driverC = Float.NaN, passengerC = Float.NaN;
    volatile boolean known, power = true, auto, driverOnly, synced, celsius = true;
    volatile int fan;
    /** The setpoints this car accepts: LO below, HI above (as ccNC Climate and the stock screen show them). */
    volatile dev.ccnc.common.TempRange range = dev.ccnc.common.TempRange.SAFE;

    private final Listener cb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler work;
    private IBinder service;
    private boolean registered;

    QuickClimate(Listener cb) { this.cb = cb; }

    private final Binder listener = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            try {
                if (code == 1) {
                    data.enforceInterface(LIFACE);
                    float[] f = new float[7];
                    for (int i = 0; i < 7; i++) { f[i] = data.readFloat(); data.readInt(); }
                    if (f[0] > -40f && f[0] < 60f) driverC = f[0];
                    if (f[2] > -40f && f[2] < 60f) passengerC = f[2];
                    if (!celsius) {   // the car keeps both; Fahrenheit cars' own numbers are exact
                        if (f[1] > 0f && f[1] < 140f) driverC = (f[1] - 32f) * 5f / 9f;
                        if (f[3] > 0f && f[3] < 140f) passengerC = (f[3] - 32f) * 5f / 9f;
                    }
                    known = true;
                    changed();
                    return true;
                }
                if (code == 3) {
                    data.enforceInterface(LIFACE);
                    int n = data.dataAvail() / 4;
                    int[] s = new int[n];
                    for (int i = 0; i < n; i++) s[i] = data.readInt();
                    if (n > 32) {
                        power = s[7] == 1;
                        auto = s[6] == 1;
                        driverOnly = s[22] == 1;
                        synced = s[32] == 1;
                        fan = s[14] >= 2 && s[14] <= 9 ? s[14] - 1 : 0;
                        final int unit = s[4];
                        if (work != null) work.post(new Runnable() { @Override public void run() { celsius = isCelsius(unit); readRange(); changed(); } });
                    }
                    changed();
                    return true;
                }
                return super.onTransact(code, data, reply, flags);
            } catch (Throwable t) {
                Log.w(TAG, "climate readout: " + t);
                return true;
            }
        }
    };

    private void changed() { ui.post(new Runnable() { @Override public void run() { cb.onClimate(); } }); }

    void start() {
        if (thread != null) return;
        thread = new HandlerThread("ccncQuickClimate");
        thread.start();
        work = new Handler(thread.getLooper());
        work.post(new Runnable() { @Override public void run() {
            try {
                service = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                        .invoke(null, "com.hkmc.micom.datc");
            } catch (Throwable t) { service = null; }
            if (service == null) { demo(); return; }
            registered = tx(1);
            if (!registered) Log.i(TAG, "climate readout: register failed");
            readRange();
            changed();
        } });
    }

    void stop() {
        if (thread == null) return;
        final HandlerThread t = thread;
        work.post(new Runnable() { @Override public void run() {
            if (registered) tx(2);
            registered = false;
            t.quitSafely();
        } });
        thread = null;
        work = null;
    }

    private boolean tx(int code) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeStrongBinder(listener);
            d.writeStrongBinder(listener);
            service.transact(code, d, r, 0);
            r.readException();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "climate readout tx " + code + ": " + t);
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    private long rangeAt;

    /** The car's range, at most every 15 s (worker thread): the DATC variant can arrive after boot, as in Climate. */
    private void readRange() {
        long now = android.os.SystemClock.uptimeMillis();
        if (rangeAt != 0 && now - rangeAt < 15000) return;
        rangeAt = now;
        range = dev.ccnc.common.DatcRange.read(service, null);
    }

    private boolean isCelsius(int unit) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeInt(unit);
            service.transact(6, d, r, 0);
            r.readException();
            return r.readInt() != 0;
        } catch (Throwable t) {
            return unit == 0;
        } finally { d.recycle(); r.recycle(); }
    }

    private void demo() {
        driverC = 21.5f; passengerC = 22f; known = true; power = true; auto = true; fan = 3;
        celsius = !Locale.US.equals(Locale.getDefault());
        changed();
    }

    /** "72°", "21.5°", "LO", "HI", "OFF" (passenger in Driver Only), "--". */
    String text(boolean driver) {
        if (!driver && driverOnly && power) return "OFF";
        float v = driver ? driverC : (synced ? driverC : passengerC);
        if (Float.isNaN(v)) return "--";
        String t = range.text(v, celsius);
        return t.equals("LO") || t.equals("HI") ? t : t + "°";
    }
}
