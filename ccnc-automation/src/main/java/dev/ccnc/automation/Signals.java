package dev.ccnc.automation;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.Method;

import dev.ccnc.common.CarMedia;
import dev.ccnc.common.DayNight;
import dev.ccnc.common.QuickCar;

/**
 * What the car reports, read the way the other ccNC apps read it (all by reflection on the unit's framework):
 *   gear P        com.hkmc.pgs.PgsManager.getGearPStatus()                    (ccNC Camera's Svm)
 *   READY         com.hkmc.hev.HEVManager.getHEVStatus(HEVFlag.EV_RDY)        (ccNC Setup's battery conditioning)
 *   charging      getHEVStatus(0x28 fast) or (0x1c standard) above 0         (ccNC EV's EvData.charging)
 *   projection    ModeManager.getAvailableMediaModes(): 0x73 CarPlay, 0x74 Android Auto (dev.ccnc.common.CarMedia)
 *   day / night   dev.ccnc.common.DayNight (the theme's)
 * Off the car (emulator) each reading is a demo value the Demo panel sets. -1 = can't be read. Off the UI thread.
 */
final class Signals {
    private Signals() {}

    static final int UNKNOWN = -1;
    private static final int FAST_CHARGING = 0x28, STD_CHARGING = 0x1c;

    /** Demo values (emulator only). */
    static volatile int demoParked = 1, demoReady = 0, demoCharging = 0, demoCarPlay = 0, demoAa = 0, demoNight = 0,
            demoSoc = 60, demoRange = 250, demoCall = 0, demoSource = 0x2;

    /** The car shows distances in miles (its TRIP_UNIT, read with the range). */
    static volatile boolean miles;

    private static final int DISPLAY_SOC = 0x19, ELECTRIC_DTE = 0x9, TOTAL_DTE = 0xb, TRIP_UNIT = 0xc;

    private static Object pgs, hev;
    private static Method gearP, hevGet;
    private static int readyFlag = Integer.MIN_VALUE;
    private static long triedAt;

    static boolean onCar(Context c) { return QuickCar.onCar(c); }

    private static synchronized void init(Context c) {
        // Tried again every 10 s while a manager is missing (the car's services can come up after the runner).
        long now = android.os.SystemClock.elapsedRealtime();
        if (triedAt != 0 && (gearP != null && hevGet != null || now - triedAt < 10000)) return;
        triedAt = now;
        if (gearP != null) { initHev(c.getApplicationContext()); return; }
        Context app = c.getApplicationContext();
        try {
            Class<?> k = Class.forName("com.hkmc.pgs.PgsManager");
            pgs = k.getConstructor(Context.class).newInstance(app);
            gearP = k.getMethod("getGearPStatus");
        } catch (Throwable t) { pgs = null; gearP = null; Log.i(Store.TAG, "gear unavailable: " + t); }
        initHev(app);
    }

    private static void initHev(Context app) {
        if (hevGet != null) return;
        try {
            Class<?> k = Class.forName("com.hkmc.hev.HEVManager");
            hev = k.getConstructor(Context.class).newInstance(app);
            hevGet = k.getMethod("getHEVStatus", int.class);
            readyFlag = Class.forName("com.hkmc.hev.HEVManager$HEVFlag").getField("EV_RDY").getInt(null);
        } catch (Throwable t) { hev = null; hevGet = null; Log.i(Store.TAG, "EV readings unavailable: " + t); }
    }

    /** 1 in P, 0 not, -1 unknown. */
    static int parked(Context c) {
        if (!onCar(c)) return demoParked;
        init(c);
        if (gearP == null) return UNKNOWN;
        try { return (Boolean) gearP.invoke(pgs) ? 1 : 0; } catch (Throwable t) { return UNKNOWN; }
    }

    private static int hev(int flag) {
        if (hevGet == null || flag == Integer.MIN_VALUE) return UNKNOWN;
        try { return ((Number) hevGet.invoke(hev, flag)).intValue(); } catch (Throwable t) { return UNKNOWN; }
    }

    /** 1 READY, 0 not, -1 unknown (not an EV, or unreadable). */
    static int ready(Context c) {
        if (!onCar(c)) return demoReady;
        init(c);
        int r = hev(readyFlag);
        return r < 0 ? UNKNOWN : r == 1 ? 1 : 0;
    }

    /** 1 charging, 0 not, -1 unknown. */
    static int charging(Context c) {
        if (!onCar(c)) return demoCharging > 0 ? 1 : 0;
        init(c);
        int f = hev(FAST_CHARGING), s = hev(STD_CHARGING);
        if (f < 0 && s < 0) return UNKNOWN;
        return f > 0 || s > 0 ? 1 : 0;
    }

    /** 0 not charging, 1 AC, 2 DC fast, -1 unknown. */
    static int chargeKind(Context c) {
        if (!onCar(c)) return demoCharging;
        init(c);
        int f = hev(FAST_CHARGING), s = hev(STD_CHARGING);
        if (f < 0 && s < 0) return UNKNOWN;
        return f > 0 ? 2 : s > 0 ? 1 : 0;
    }

    /** Battery %, as the cluster shows it (the half percent dropped), or -1 (ccNC EV's EvData reads it the same way). */
    static int soc(Context c) {
        if (!onCar(c)) return demoSoc;
        init(c);
        int raw = hev(DISPLAY_SOC);
        return raw < 0 || raw > 200 ? UNKNOWN : raw / 2;
    }

    /** Electric range in the car's unit ({@link #miles}), or -1. */
    static int range(Context c) {
        if (!onCar(c)) return demoRange;
        init(c);
        int u = hev(TRIP_UNIT);
        if (u >= 0) miles = u == 2;
        int r = hev(ELECTRIC_DTE);
        if (r < 0 || r >= 0xffff) r = hev(TOTAL_DTE);
        return r < 0 || r >= 0xffff ? UNKNOWN : r;
    }

    /** 1 on a call (Bluetooth or CarPlay: ringing or talking), 0 not. */
    static int call(Context c) {
        if (!onCar(c)) return demoCall;
        try {
            int m = ((android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE)).getMode();
            return m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION
                    || m == android.media.AudioManager.MODE_RINGTONE ? 1 : 0;
        } catch (Throwable t) { return UNKNOWN; }
    }

    /** The car's audio source (FM2 counts as FM), or -1. */
    static int source(Context c) {
        if (!onCar(c)) return demoSource;
        int m = CarMedia.currentMode(c);
        return m <= 0 ? UNKNOWN : m == 0x3 ? 0x2 : m;
    }

    /** {CarPlay, Android Auto}: 1 connected, 0 not, -1 unknown. */
    static int[] projection(Context c) {
        if (!onCar(c)) return new int[]{demoCarPlay, demoAa};
        int[] modes = CarMedia.availableModes(c);
        if (modes == null || modes.length == 0) return new int[]{UNKNOWN, UNKNOWN};   // a car always lists FM: empty = failed read
        int cp = 0, aa = 0;
        for (int m : modes) { if (m == 0x73) cp = 1; if (m == 0x74) aa = 1; }
        return new int[]{cp, aa};
    }

    /** 1 night, 0 day. */
    static int night(Context c) {
        if (!onCar(c)) return demoNight;
        DayNight.init(c);
        return DayNight.night() ? 1 : 0;
    }
}
