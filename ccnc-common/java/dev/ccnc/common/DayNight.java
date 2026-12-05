package dev.ccnc.common;

import android.content.Context;

import java.util.Calendar;

/**
 * Day or night for the Auto theme, as the car's own screens decide it: com.hkmc.setup.VideoSetupManager (by
 * reflection), the rule the stock CarPlay app uses for its night mode. Display mode Day (getDim 1) or Night (2) is
 * that; Automatic (0 or 3) follows the illumination status, which turns off with the headlights (night). Without
 * the service (emulator, a unit without it) the clock decides: day from 07:00 to 19:00.
 */
public final class DayNight {
    private DayNight() {}

    private static Context app;
    private static Object mgr;
    private static boolean tried;
    private static long readAt;
    private static boolean night;

    /** Gives the class a context for the car's service (any ccNC app calls this through Themes.apply). */
    public static void init(Context c) {
        if (app == null && c != null) app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
    }

    /** True at night. Read from the car at most every 2 s (a binder call), so it's cheap to ask on every redraw. */
    public static synchronized boolean night() {
        long now = android.os.SystemClock.uptimeMillis();
        if (readAt != 0 && now - readAt < 2000) return night;
        readAt = now;
        Boolean car = fromCar();
        if (car != null) night = car;
        else {
            int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            night = h < 7 || h >= 19;
        }
        return night;
    }

    /** The car's answer, or null when there's no display service. */
    private static Boolean fromCar() {
        try {
            if (mgr == null) {
                if (tried || app == null) return null;
                tried = true;
                mgr = Class.forName("com.hkmc.setup.VideoSetupManager").getConstructor(Context.class).newInstance(app);
            }
            int dim = ((Number) mgr.getClass().getMethod("getDim").invoke(mgr)).intValue();
            if (dim == 1) return false;
            if (dim == 2) return true;
            boolean illuminate = (Boolean) mgr.getClass().getMethod("getIlluminateStatus").invoke(mgr);
            return !illuminate;
        } catch (Throwable t) {
            return null;
        }
    }
}
