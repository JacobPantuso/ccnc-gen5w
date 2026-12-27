package dev.ccnc.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

/**
 * Where the Trip card counts from: the car's last start. A cold boot (BOOT_COMPLETED) and a soft start, when the head
 * unit wakes from sleep (SYSTEM_POWERON, SHOW_CONSENT), both start a new trip (StartupProfile calls {@link #start}).
 * Kept in Home's prefs, so a restart of Home doesn't reset it. Odometer and battery are taken at the first reading
 * after the start.
 */
final class Trip {
    private Trip() {}

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("trip", Context.MODE_PRIVATE); }

    /** A new trip from now. */
    static void start(Context c) {
        p(c).edit().putLong("at", SystemClock.elapsedRealtime()).putString("boot", bootId()).putInt("odo1", -1).putInt("soc", -1).apply();
    }

    /**
     * {distance (km, or miles when {@code km} is false; -1 unknown), minutes, battery % used (-1 unknown)} for the current
     * odometer (always tenths of a km, whatever unit the car shows; kept as "odo1" so a start saved before that change
     * isn't compared) and battery.
     */
    static int[] now(Context c, int odo, int soc, boolean km) {
        SharedPreferences sp = p(c);
        long at = sp.getLong("at", -1), up = SystemClock.elapsedRealtime();
        // No start seen since this boot (the unit rebooted without our receiver running): count from the boot.
        if (at < 0 || at > up || !bootId().equals(sp.getString("boot", ""))) {
            sp.edit().putLong("at", 0).putString("boot", bootId()).putInt("odo1", -1).putInt("soc", -1).apply();
            at = 0;
        }
        SharedPreferences.Editor ed = sp.edit();
        int o0 = sp.getInt("odo1", -1), s0 = sp.getInt("soc", -1);
        if (o0 < 0 && odo >= 0) { o0 = odo; ed.putInt("odo1", odo); }
        if (s0 < 0 && soc >= 0) { s0 = soc; ed.putInt("soc", soc); }
        ed.apply();
        int dist = odo >= 0 && o0 >= 0 && odo >= o0 ? (int) ((odo - o0) / 10f * (km ? 1f : 0.6213712f)) : -1;
        int used = soc >= 0 && s0 >= 0 ? Math.max(0, s0 - soc) : -1;
        return new int[]{dist, (int) ((up - at) / 60000), used};
    }

    /** The kernel's id for this boot ("" when it can't be read). */
    private static String bootId() {
        java.io.BufferedReader r = null;
        try {
            r = new java.io.BufferedReader(new java.io.FileReader("/proc/sys/kernel/random/boot_id"));
            String l = r.readLine();
            return l == null ? "" : l.trim();
        } catch (Throwable t) { return ""; }
        finally { if (r != null) try { r.close(); } catch (Throwable ignored) { } }
    }
}
