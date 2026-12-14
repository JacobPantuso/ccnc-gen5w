package dev.ccnc.home;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * The Weekly Trips card's data: distance, trips and battery used for each of the last 7 days, kept in Home's prefs
 * ("week"). Built from odometer and battery readings: Home's 30 s card refresh while it's on screen, plus one at every
 * start and ignition change (StartupProfile), so a drive made under CarPlay is still counted, on the day of the reading
 * that follows it. The distance since the last reading goes to today; battery counts only drops seen while not
 * charging. A trip is a start followed by distance.
 */
final class Week {
    private Week() {}

    static final int DAYS = 7;
    /** A jump bigger than this (tenths of the car's unit) isn't driving: a new head unit, or a bad reading. */
    private static final int MAX_STEP = 20000;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("week", Context.MODE_PRIVATE); }

    private static String day(Calendar cal) { return new SimpleDateFormat("yyyyMMdd", Locale.US).format(cal.getTime()); }

    /** A new start: the next distance seen counts as one more trip. */
    static synchronized void started(Context c) { p(c).edit().putBoolean("pending", true).apply(); }

    /**
     * A reading: odometer in tenths of the car's unit (-1 unknown), battery % (-1 unknown), and whether it's charging.
     * Called from Home's refresh thread and the start receiver's.
     */
    static synchronized void record(Context c, int odo, int soc, boolean charging) {
        SharedPreferences sp = p(c);
        SharedPreferences.Editor ed = sp.edit();
        String today = day(Calendar.getInstance());
        int lastOdo = sp.getInt("odo", -1), lastSoc = sp.getInt("soc", -1);
        // A reading lower than the last is taken as the new start only when the next one agrees (a new unit or a reset),
        // so one bad low reading can't make the next good one look like a drive.
        if (odo >= 0 && lastOdo >= 0 && odo < lastOdo) {
            int sus = sp.getInt("suspect", -1);
            if (sus >= 0 && odo >= sus && odo - sus < MAX_STEP) ed.putInt("odo", odo).remove("suspect");
            else ed.putInt("suspect", odo);
            odo = -1;
        } else if (odo >= 0) ed.remove("suspect");
        if (odo >= 0) {
            int step = lastOdo >= 0 ? odo - lastOdo : 0;
            if (step > 0 && step < MAX_STEP) {
                ed.putInt("d" + today, sp.getInt("d" + today, 0) + step);
                if (sp.getBoolean("pending", false)) {
                    ed.putInt("t" + today, sp.getInt("t" + today, 0) + 1).putBoolean("pending", false);
                }
            }
            ed.putInt("odo", odo);
        }
        if (soc >= 0) {
            if (!charging && lastSoc >= 0 && soc < lastSoc) ed.putInt("u" + today, sp.getInt("u" + today, 0) + lastSoc - soc);
            ed.putInt("soc", soc);
        }
        // Forget days older than the week (keys are "d", "t" or "u" + yyyyMMdd).
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, -(DAYS + 1));
        String oldest = day(cal);
        for (String k : sp.getAll().keySet()) {
            if (k.length() == 9 && "dtu".indexOf(k.charAt(0)) >= 0 && k.substring(1).compareTo(oldest) < 0) ed.remove(k);
        }
        ed.apply();
    }

    /** The last 7 days, oldest first: distance per day in tenths of the car's unit, then trips and battery % used in all. */
    static final class Summary {
        final int[] dist = new int[DAYS];
        int trips, used, total;
        /** An odometer reading has been seen (cars without one show "--"). */
        boolean known;
    }

    static Summary summary(Context c) {
        SharedPreferences sp = p(c);
        Summary s = new Summary();
        s.known = sp.contains("odo");
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, -(DAYS - 1));
        for (int i = 0; i < DAYS; i++) {
            String d = day(cal);
            s.dist[i] = sp.getInt("d" + d, 0);
            s.total += s.dist[i];
            s.trips += sp.getInt("t" + d, 0);
            s.used += sp.getInt("u" + d, 0);
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return s;
    }

    /** Reads the odometer, battery and charging state the way Home's cards do (HEVManager); for the start receiver. */
    static void sample(final Context c) {
        new Thread(new Runnable() { @Override public void run() {
            int odo = -1, soc = -1;
            boolean charging = false;
            try {
                Class<?> k = Class.forName("com.hkmc.hev.HEVManager");
                Object m = k.getConstructor(Context.class).newInstance(c.getApplicationContext());
                java.lang.reflect.Method g = k.getMethod("getHEVStatus", int.class);
                int raw = ((Number) g.invoke(m, 0x19)).intValue();
                soc = raw >= 0 && raw <= 200 ? raw / 2 : -1;
                charging = ((Number) g.invoke(m, 0x28)).intValue() > 0 || ((Number) g.invoke(m, 0x1c)).intValue() > 0;
                int o = ((Number) g.invoke(m, 0x1f)).intValue();
                odo = o > 0 && o != 0xffffff ? o : -1;
            } catch (Throwable ignored) { }
            record(c, odo, soc, charging);
        } }, "ccncWeek").start();
    }
}
