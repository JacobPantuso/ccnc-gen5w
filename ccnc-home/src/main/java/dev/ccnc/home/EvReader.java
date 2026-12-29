package dev.ccnc.home;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/**
 * Reads the car's battery, range, charging and odometer for Home's EV, Trip and Weekly Trips cards, the way ccNC EV
 * does (HEVManager; 0.5 % steps). One thread and one read at a time for the whole process: while the car's service
 * doesn't answer, further requests start nothing, so a hang costs one waiting thread however long Home stays open.
 */
final class EvReader {
    private EvReader() {}

    static final class Reading {
        int soc = -1, range = -1, remMin = -1, limit = -1;   // -1 unknown
        boolean km = true, charging;
        int dist, mins, used;                                // Trip.now
        Week.Summary week;
    }

    interface Listener { void onReading(Reading r); }

    private static final java.util.concurrent.ExecutorService work = java.util.concurrent.Executors.newSingleThreadExecutor(
            new java.util.concurrent.ThreadFactory() { @Override public Thread newThread(Runnable r) { return new Thread(r, "ccncHomeEv"); } });
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static boolean reading;                          // main thread
    /** Who gets the answer: the last to ask, also when a read was already running (Home recreated meanwhile). Weak: a
     *  read that never ends must not keep a closed Home in memory. Main thread. */
    private static WeakReference<Listener> to;
    /** Kept between reads, made again after one that failed or brought nothing (its service may have come up since). */
    private static Object manager;                           // work thread

    /** Reads once, unless a read is still running; {@code l} (held weakly: keep it) gets the answer. Main thread. */
    static void read(Context c, Listener l) {
        to = new WeakReference<Listener>(l);
        if (reading) return;
        reading = true;
        final Context app = c.getApplicationContext();
        work.execute(new Runnable() { @Override public void run() {
            Reading r = null;
            try { r = get(app); }
            finally {
                final Reading got = r;
                ui.post(new Runnable() { @Override public void run() {
                    reading = false;
                    Listener now = to.get();
                    if (got != null && now != null) now.onReading(got);
                } });
            }
        } });
    }

    private static Reading get(Context app) {
        Reading r = new Reading();
        int odo = -1;
        try {
            Class<?> c = Class.forName("com.hkmc.hev.HEVManager");
            if (manager == null) manager = c.getConstructor(Context.class).newInstance(app);
            Method g = c.getMethod("getHEVStatus", int.class);
            int raw = status(g, 0x19);
            r.soc = raw >= 0 && raw <= 200 ? raw / 2 : -1;   // whole percent, the half dropped, as the cluster shows it
            // Range as ccNC EV reads it: ELECTRIC_DTE 0x9, else TOTAL_DTE 0xb; 0xffff = not reported. Older cars
            // (first Kona EV) report neither: range is (byte 2 << 8) + byte 1 of 0x26, as the stock EV app reads it.
            int e = status(g, 0x9), t = status(g, 0xb);
            r.range = e >= 0 && e < 0xffff ? e : t >= 0 && t < 0xffff ? t : -1;
            if (r.range < 0) {
                int p = status(g, 0x26);
                int v = p > 0 && p != 0xffff && p < 0xffffff ? ((p >> 16) & 0xff) << 8 | ((p >> 8) & 0xff) : -1;
                r.range = v > 0 && v <= 0x3fe ? v : -1;   // over 1022 isn't a reading
            }
            r.km = status(g, 0xc) != 2;
            // Charging as ccNC EV reads it: FAST_CHARGING 0x28 or STD_CHA 0x1c; time left 0x15 (min); the limit
            // for that kind of charging, TARGET_SOC_QUICK 0x23 / _SLOW 0x22 (0.5 % steps).
            int fast = status(g, 0x28), std = status(g, 0x1c);
            r.charging = fast > 0 || std > 0;
            if (r.charging) {
                r.remMin = status(g, 0x15);
                int lim = status(g, fast > 0 ? 0x23 : 0x22);
                r.limit = lim > 0 && lim <= 200 ? lim / 2 : -1;
                if (r.remMin > 6000) r.remMin = -1;
            }
            // ODOMETER in tenths of the car's unit (the stock EV app divides by 10); 0 and 0xffffff = not reported.
            // Kept in tenths: Trip divides the difference, so a short trip isn't off by up to a whole unit.
            int o = status(g, 0x1f);
            odo = o > 0 && o != 0xffffff ? o : -1;
            if (r.soc <= 0 && odo < 0) manager = null;   // no battery level and no odometer: nothing there yet
        } catch (Throwable t) { manager = null; }
        int[] trip = Trip.now(app, odo, r.soc);
        r.dist = trip[0]; r.mins = trip[1]; r.used = trip[2];
        Week.record(app, odo, r.soc, r.charging);
        r.week = Week.summary(app);
        return r;
    }

    private static int status(Method g, int flag) throws Exception { return ((Number) g.invoke(manager, flag)).intValue(); }
}
