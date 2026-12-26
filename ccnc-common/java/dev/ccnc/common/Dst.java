package dev.ccnc.common;

/**
 * Daylight saving rules for Setup's Automatic Daylight Saving Time (applied by ccNC Automation's AutoDst). Plain
 * arithmetic, no Calendar or TimeZone: the unit's zone files are from 2016, and while the switch is on every one of
 * its zones is an hour ahead, "UTC" included.
 *
 * The car's zones are fixed offsets and the switch adds one hour. So a place that keeps one time all year is stored
 * as that offset, and the switch is on where the car's zone is an hour behind it (British Columbia is UTC-7: on with
 * Pacific, off with Mountain). Places that change are stored with their winter offset and used only when the car is
 * set to it: a Phoenix car in Los Angeles stays on Phoenix time. Checked against tz database 2026f.
 */
public final class Dst {
    private Dst() {}

    /** Settings.System: the driver's choice (Setup writes it), and what Automation makes of the place (it writes this). */
    public static final String AUTO = "ccnc_dst_auto", STATE = "ccnc_dst_state";
    public static final int NO_PLACE = 0, READY = 1, OTHER_ZONE = 2;

    /** Rules. A fixed one is FIXED + the offset in minutes. */
    public static final int NONE = 0, US = 1, EU = 2, AU = 3, NZ = 4, FIXED = 10000;
    /** {@link #place}: too close to where the rule changes to say, or a place the car's time zone isn't used in. */
    public static final int BORDER = -1, AWAY = -2;

    private static final long HOUR = 3600000L, DAY = 24 * HOUR;
    /** 2026-01-01: an earlier clock hasn't been set yet. */
    private static final long EARLIEST = 20454 * DAY;

    /** The rule at a position for a car set to {@code zone} (minutes from UTC, without daylight saving). */
    public static int place(double lat, double lon, int zone) {
        int r = at(lat, lon, zone);
        double dy = 0.02, dx = dy / Math.max(0.2, Math.cos(Math.toRadians(lat)));   // about 2 km
        if (at(lat + dy, lon, zone) != r || at(lat - dy, lon, zone) != r || at(lat, lon + dx, zone) != r || at(lat, lon - dx, zone) != r)
            return BORDER;
        return r;
    }

    /** Whether the switch can show this rule's time with the car set to {@code zone}. */
    public static boolean fits(int rule, int zone) {
        int ahead = rule - FIXED - zone;
        return rule > NONE && rule < 100 || rule > 100 && (ahead == 0 || ahead == 60);
    }

    /** 1 the switch belongs on now, 0 off, -1 can't tell (no rule, another zone, or the clock isn't set). */
    public static int wanted(int rule, int zone, long utc) {
        if (!fits(rule, zone) || utc < EARLIEST) return -1;
        if (rule > 100) return rule - FIXED - zone == 60 ? 1 : 0;
        long t = rule == EU ? utc : utc + zone * 60000L;   // standard time: changes back at 02:00 are at 01:00 in it
        int y = year(t);
        switch (rule) {
            case US: return t >= sunday(y, 3, 8) + 2 * HOUR && t < sunday(y, 11, 1) + HOUR ? 1 : 0;
            case EU: return t >= sunday(y, 3, 25) + HOUR && t < sunday(y, 10, 25) + HOUR ? 1 : 0;
            case AU: return t >= sunday(y, 10, 1) + 2 * HOUR || t < sunday(y, 4, 1) + 2 * HOUR ? 1 : 0;
            default: return t >= sunday(y, 9, 24) + 2 * HOUR || t < sunday(y, 4, 1) + 2 * HOUR ? 1 : 0;
        }
    }

    /** Midnight of the first Sunday on or after a date. */
    private static long sunday(int y, int m, int d) {
        long day = days(y, m, d);
        return (day + (10 - day % 7) % 7) * DAY;   // day 0 was a Thursday
    }

    private static long days(int y, int m, int d) {
        int a = m > 2 ? y : y - 1, n = (m + 9) % 12;
        return 365L * a + a / 4 - a / 100 + a / 400 + (153 * n + 2) / 5 + d - 1 - 719468;
    }

    private static int year(long t) {
        int y = 1970 + (int) (t / DAY / 366);
        while (days(y + 1, 1, 1) * DAY <= t) y++;
        return y;
    }

    /** The first area that has the place and can be shown in the car's zone, else BORDER (left out on purpose), AWAY or NONE. */
    private static int at(double lat, double lon, int zone) {
        for (double[] a : FIXED_AREAS) {
            if (!in(a, 1, lat, lon)) continue;
            int r = (int) a[0];
            if (r == US) break;
            return r == BORDER || fits(r, zone) ? r : AWAY;
        }
        int found = NONE;
        for (double[] a : AREAS) {
            if (!in(a, 2, lat, lon)) continue;
            if (a[1] == zone) return (int) a[0];
            found = AWAY;
        }
        return found;
    }

    /** Whether a place is inside the outline that starts at {@code from}: lat, lon, lat, lon ... */
    private static boolean in(double[] a, int from, double lat, double lon) {
        boolean in = false;
        for (int i = from, j = a.length - 2; i < a.length; j = i, i += 2)
            if (a[i] > lat != a[j] > lat && lon < (a[j + 1] - a[i + 1]) * (lat - a[i]) / (a[j] - a[i]) + a[i + 1]) in = !in;
        return in;
    }

    private static double[] box(double... a) {   // {rule, zone, south, west, north, east}
        return new double[]{a[0], a[1], a[2], a[3], a[2], a[5], a[4], a[5], a[4], a[3]};
    }

    /**
     * Where the rule isn't simply the one below: {rule, lat, lon, lat, lon ...}, first match wins. US here means the
     * clocks do change, BORDER that it isn't worth guessing. Neighbours with the same offset are one area.
     */
    private static final double[][] FIXED_AREAS = {
        // Arizona's Hopi land inside the Navajo Nation, which changes its clocks; its edge and Moenkopi, next to Tuba City
        {FIXED - 420, 36.37, -110.6, 36.33, -110.4, 36.18, -110.55, 36.03, -110.4, 35.88, -110.1, 35.73, -110.2, 35.58, -110.4, 35.51, -110.4, 35.51, -110.8,
                35.55, -111.0, 35.88, -111.0, 36.03, -111.15, 36.18, -111.0, 36.33, -110.85, 36.38, -110.8},
        {BORDER, 36.42, -110.95, 36.42, -110.25, 36.18, -110.38, 36.03, -110.22, 35.88, -109.95, 35.55, -109.95, 35.45, -110.35, 35.45, -111.12,
                35.88, -111.13, 36.03, -111.28, 36.18, -111.13, 36.33, -110.98},
        {BORDER, 36.07, -111.26, 36.11, -111.26, 36.11, -111.15, 36.07, -111.15},
        {US, 37, -111.39, 36.96, -111.395, 36.9, -111.43, 36.85, -111.605, 36.7, -111.708, 36.4, -111.88, 36.1, -111.761, 35.9, -111.73, 35.8, -111.692,
                35.65, -111.336, 35.5, -111.245, 35.16, -111.24, 35.17, -109.9, 35.071, -109.7, 34.954, -109.5, 34.85, -109.4, 34.85, -109.045, 37, -109.045},
        // Arizona
        {FIXED - 420, 37, -109.045, 31.33, -109.045, 31.33, -111.07, 32.49, -114.815, 32.6, -114.803, 32.68, -114.744, 32.72, -114.72, 32.73, -114.615, 32.76, -114.525,
                33.0, -114.499, 33.25, -114.685, 33.4, -114.709, 33.5, -114.592, 33.6, -114.533, 33.75, -114.504, 33.9, -114.51, 34.0, -114.461, 34.1, -114.424,
                34.15, -114.307, 34.25, -114.165, 34.3, -114.139, 34.42, -114.295, 34.5, -114.379, 34.6, -114.428, 34.7, -114.467, 34.75, -114.532, 34.84, -114.592,
                34.92, -114.635, 35.1, -114.646, 35.16, -114.568, 35.25, -114.586, 35.35, -114.604, 35.5, -114.679, 35.75, -114.696, 36.0, -114.741,
                36.15, -114.5, 36.1, -114.2, 36.2, -114.046, 37, -114.05},
        // Mexico: Puerto Vallarta; the mountains between the two offsets; Sonora to Nayarit and Baja California Sur;
        // Quintana Roo and its edge; the rest; then the edge of the strip along the US border, which changes with it
        {FIXED - 360, 20.3, -105.7, 20.95, -105.7, 20.95, -105.1, 20.3, -105.1},
        {BORDER, 31.33, -109.04, 28.3, -109.0, 26.9, -108.8, 25.0, -107.1, 23.5, -106.0, 22.0, -104.85, 20.9, -104.7, 20.7, -105.6,
                20.3, -105.6, 20.4, -103.9, 22.3, -103.9, 23.5, -105.2, 25.0, -106.3, 26.9, -107.8, 28.3, -108.2, 31.33, -108.2},
        {FIXED - 420, 32.49, -114.81, 31.33, -111.07, 31.33, -109.0, 28.3, -108.7, 26.9, -108.4, 25.0, -106.7, 23.5, -105.7, 22.0, -104.4, 20.95, -104.3,
                20.7, -105.5, 20.7, -107, 22.7, -109.3, 22.7, -112, 28, -115.6, 28, -112.7, 31.3, -114.3, 31.6, -114.65, 32.0, -115.0},
        {FIXED - 300, 21.7, -87.4, 20.5, -87.4, 19.6, -88.7, 18.3, -88.85, 18.15, -88.7, 18.48, -88.25, 18.1, -87.8, 18.1, -86.5, 21.7, -86.5},
        {BORDER, 21.7, -87.4, 20.5, -87.4, 19.6, -88.7, 17.9, -88.85, 17.9, -89.35, 19.6, -89.5, 20.2, -88.6, 20.6, -88.0, 21.7, -87.7},
        {FIXED - 360, 30.98, -108.5, 30.9, -106.9, 30.5, -106.3, 29.7, -105.5, 28.8, -104.9, 28.2, -103.3, 28.7, -102.4, 28.4, -101.3, 28.0, -101.1,
                27.2, -100.3, 25.9, -99.7, 25.3, -98.4, 25.1, -97.2, 22, -97.3, 18.7, -95, 18.8, -91.8, 21.8, -90.6, 21.8, -87.5,
                17.9, -88.8, 17.9, -91, 14.4, -92.4, 15.5, -97, 18, -104, 20.3, -105.8, 20.4, -104.3, 22.3, -104, 25, -106.5, 28.3, -108.4},
        {BORDER, 31.13, -109.04, 31.13, -108.2, 31.58, -108.2, 31.58, -106.6, 31.3, -106.35, 30.45, -105.2, 29.4, -104.55, 28.8, -103.2, 29.55, -102.55,
                29.15, -101.1, 28.6, -100.7, 27.35, -99.75, 26.3, -99.3, 25.85, -98.3, 25.65, -97.4, 25.7, -97.0, 24.9, -97.0, 24.9, -98.5,
                27.0, -100.6, 27.9, -102, 27.9, -103.4, 28.5, -105.2, 30.0, -106.6, 30.8, -109.0},
        // Creighton keeps Manitoba's time; Quebec's Lower North Shore and southern Labrador are mixed
        {BORDER, 54.6, -102.2, 54.85, -102.2, 54.85, -101.8, 54.6, -101.8},
        {BORDER, 50.0, -61.9, 52.0, -61.9, 52.0, -56.9, 51.35, -56.9, 50.0, -60.0},
        // British Columbia without the East Kootenay, and Yukon
        {FIXED - 420, 49, -116.03, 49.3, -116.175, 49.55, -116.636, 49.8, -116.671, 50.05, -116.487, 50.3, -116.544, 50.55, -116.659, 50.8, -116.948,
                51.05, -117.178, 51.3, -117.743, 51.55, -117.962, 51.8, -118.181, 52.05, -118.434, 52.3, -118.492, 52.55, -118.284, 52.8, -118.423, 53.05, -118.78, 53.3, -119.344,
                53.8, -120, 60, -120, 60, -124, 62, -127, 64, -130.5, 65.5, -132.5, 67, -136.2, 69.65, -136.5, 69.65, -141, 60.3, -141,
                59.8, -139, 58.9, -137.5, 59.7, -135.5, 59, -133.8, 56.5, -131, 55.9, -130, 55, -130, 54.6, -130.6, 54.6, -133.5, 51.5, -132,
                48.5, -126, 48.48, -124.7, 48.3, -123.68, 48.25, -123.25, 48.45, -123.15, 48.69, -123.27, 48.77, -123.01, 49, -123.32},
        // Alberta, Saskatchewan, the East Kootenay and the Northwest Territories
        {FIXED - 360, 49, -116.03, 49.3, -116.175, 49.55, -116.636, 49.8, -116.671, 50.05, -116.487, 50.3, -116.544, 50.55, -116.659, 50.8, -116.948,
                51.05, -117.178, 51.3, -117.743, 51.55, -117.962, 51.8, -118.181, 52.05, -118.434, 52.3, -118.492, 52.55, -118.284, 52.8, -118.423, 53.05, -118.78, 53.3, -119.344,
                53.8, -120, 60, -120, 60, -124, 62, -127, 64, -130.5, 65.5, -132.5, 67, -136.2, 69.9, -136.5, 69.7, -121, 69, -118, 65, -110,
                64.2, -102, 60, -102, 55.8, -102, 54.78, -101.885, 53, -101.67, 52, -101.607, 51, -101.541, 50, -101.447, 49, -101.362},
        // Between Thunder Bay and Atikokan the road stays on Thunder Bay's changing clocks past 90 degrees west
        {BORDER, 48.0, -91.2, 49.25, -91.2, 49.25, -89.9, 48.0, -89.9},
        // Manitoba, and Ontario west of 90 degrees
        {FIXED - 300, 49, -101.362, 50, -101.447, 51, -101.541, 52, -101.607, 53, -101.67, 54.78, -101.885, 55.8, -102, 60, -102, 60, -94.8, 58.8, -94,
                57, -92, 56.9, -90, 48.1, -90, 48.1, -90.75, 48.07, -91.4, 48.35, -92.0, 48.62, -92.95, 48.636, -93.2, 48.606, -93.4, 48.524, -93.6, 48.632, -93.95, 48.709, -94.3,
                48.713, -94.55, 48.756, -94.65, 48.9, -94.69, 49.32, -94.83, 49.384, -95.153, 49, -95.153},
        // Puerto Rico and the Virgin Islands; Hawaii
        {FIXED - 240, 17.6, -67.4, 18.6, -67.4, 18.6, -64.5, 17.6, -64.5},
        {FIXED - 600, 18.5, -161, 22.5, -161, 22.5, -154.5, 18.5, -154.5},
        // Queensland, the Northern Territory, Western Australia
        {FIXED + 600, -29, 141, -29, 148.96, -28.675, 149.4, -28.61, 149.8, -28.57, 150.3, -28.666, 150.6, -28.739, 151.0, -29.114, 151.3, -28.929, 151.6,
                -28.921, 151.95, -28.467, 152.1, -28.34, 152.5, -28.341, 153.0, -28.256, 153.2, -28.25, 153.35, -28.162, 153.5, -28.165, 153.56,
                -24, 154.5, -10, 146, -10, 141, -16.5, 138, -26, 138, -26, 141},
        {FIXED + 570, -26, 129, -26, 138, -16.4, 138, -10.8, 137, -10.8, 129},
        {FIXED + 480, -35.5, 112.5, -35.5, 129, -13, 129, -13, 112.5},
    };

    /** Where the clocks change: {rule, winter offset, lat, lon ...}. Neighbours overlap where time zones are mixed. */
    private static final double[][] AREAS = {
        {US, -210, 46.4, -59.6, 47.6, -59.6, 51.0, -57.9, 51.35, -57.2, 52.6, -57.2, 52.6, -55.4, 49.5, -52.4, 46.4, -52.4},
        {US, -240, 43.2, -66.5, 44.8, -67.2, 47.4, -69.1, 48.1, -67.5, 48.1, -62, 52, -64, 52, -67.4, 55, -67.4, 60.5, -64.9, 60.3, -63.5, 54.5, -56.8, 52, -55.3,
                51.5, -58.5, 47.5, -60.2, 45.5, -59.5, 43.2, -65.5},
        {US, -300, 24.3, -82.2, 24.3, -79.9, 27, -79.85, 31, -80.5, 35, -75, 40.5, -69.5, 44.3, -66.5, 45.2, -66.8, 47.4, -67.7, 47.9, -67, 47.9, -64, 50.2, -61.8, 52, -62,
                60, -64.5, 62.5, -78, 55, -82, 55, -90, 48, -90, 47, -90.6, 45.3, -88, 43, -87.2, 41.7, -87.6, 37.8, -88.2, 35, -86, 30.7, -85.6, 29.5, -85.5, 26, -82.6},
        {US, -360, 49.4, -95.2, 49.01, -95.2, 49.01, -104.1, 45.9, -104.1, 43, -103, 37, -102.1, 37, -103.1, 32, -103.1, 32, -105, 30.4, -105.3, 29.2, -104.9, 28.5, -103.3,
                27.9, -102, 25, -99.5, 25, -97, 28.5, -95.5, 28.9, -89, 29.5, -84.9, 35, -85.2, 38, -85.6, 41.8, -86, 46, -87.4, 48.3, -89, 48.1, -90, 48.8, -93, 49.4, -94.7},
        {US, -420, 49.01, -116.05, 47.9, -116.05, 46.6, -114.4, 45.6, -114.4, 45.5, -117.1, 44.4, -118.2, 42, -118.2, 42, -114.15, 31.3, -114.15, 31.3, -109.04,
                31, -109, 31, -106, 30.6, -104.9, 32, -104.85, 32, -103, 37, -103, 37, -101.5, 43, -100.8, 47.5, -100.5, 49.01, -104},
        {US, -480, 49.01, -125, 49.01, -116.05, 47.9, -116.05, 46.6, -114.4, 45.6, -114.4, 45.5, -117, 42, -117, 42, -114.04, 32.7, -114.04, 32.5, -114.7, 31.5, -114.6,
                28, -112.7, 28, -116, 32.5, -118, 34, -121, 40.4, -124.8, 48.4, -125},
        {US, -540, 54.5, -130, 56, -130, 59, -133.8, 59.8, -135.3, 59, -137.5, 60.3, -141, 70.5, -141, 71.5, -156, 68, -167, 60, -169.4, 51.5, -169.4, 54, -158,
                57, -150, 58, -139, 54.5, -134},
        // Great Britain and Ireland; Portugal; Madeira and the Canaries. Greek islands next to Turkey are left out.
        {EU, 0, 49.1, -6.6, 49.1, -1.9, 50.3, -1, 50.7, 1.2, 51.3, 1.7, 52.6, 2, 55, 0, 61, -0.5, 61, -3, 57, -9, 53, -11, 51, -10.8},
        {EU, 0, 36.7, -9.6, 36.9, -7.4, 38.2, -6.93, 39.6, -7, 41, -6.2, 41.95, -6.2, 42.15, -8.2, 41.85, -9.2, 38.7, -9.8},
        {EU, 0, 27.5, -18.3, 33.3, -18.3, 33.3, -13.35, 27.5, -13.35},
        {EU, 60, 36, -6.2, 35.98, -5.4, 36.6, -2, 38.5, 2, 38.5, 11, 37.9, 12, 37.3, 12.3, 35.7, 14, 35.7, 15.3, 39.5, 19, 39.6, 20, 40.9, 21, 41.1, 23, 42.3, 22.5,
                44.2, 22.7, 46.1, 21.2, 48, 22.9, 49, 22.6, 50.4, 24, 51.5, 23.6, 52.2, 23.2, 53.9, 23.5, 54.35, 22.7, 54.35, 19.7, 54.6, 19.3, 57.5, 19.6, 59, 20,
                60.2, 19.2, 63.5, 20.9, 65.8, 24.1, 67.5, 28.5, 69, 28.5, 69.7, 30.7, 71.3, 28, 71.3, 23, 69.5, 15.5, 67.5, 12, 62, 4, 58, 4.5, 54, 3, 51.4, 1.7, 50.7, 1.2, 50.3, -1, 48.9, -5.6,
                43.5, -9.6, 41.8, -9, 41.85, -8.2, 41.9, -6.6, 41, -6.2, 39.6, -7.4, 38.9, -7.25, 38.2, -7.1, 36.9, -7.4},
        {EU, 120, 59.6, 19, 60.3, 27.7, 61.2, 28.85, 62.9, 31.2, 64.5, 29.6, 66.8, 29, 68, 28.4, 69, 28.5, 70.1, 28, 69, 20.6, 65.8, 23.7, 63.5, 20.5},
        {EU, 120, 59.9, 23, 59.6, 28, 58.9, 27.4, 57.8, 27.3, 57.5, 27.4, 56.2, 28, 55.7, 26.6, 54.9, 25.7, 53.95, 24.5, 53.95, 23.5, 54.35, 22.7, 55.1, 22.4, 55.3, 21.3,
                55.35, 20.9, 57.5, 21, 59, 21.5},
        {EU, 120, 47.95, 23.2, 47.9, 24.8, 48.2, 26.7, 47.2, 27.75, 46.3, 28.1, 45.5, 28.15, 45.3, 28.3, 45.2, 29.7, 43.7, 28.9, 42.1, 28.1, 42, 27.3, 41.75, 26.33,
                41.62, 26.55, 41.3, 26.62, 41, 26.35, 40.75, 26, 39.9, 25.6, 37.2, 26.3, 34.7, 26.5, 34.7, 23.3, 36.2, 20.5, 39.6, 19.3, 39.8, 20.3, 40.9, 20.9,
                41.3, 22.7, 42.2, 22.3, 44.2, 22.4, 45, 21.3, 46.1, 20.2, 47.95, 22.7},
        {EU, 120, 34.5, 32.2, 35.75, 32.2, 35.75, 34.65, 34.5, 34.65},
        // New South Wales, Victoria, Tasmania and the ACT; South Australia with Broken Hill (Lord Howe is left out)
        {AU, 600, -28, 141, -38.2, 140.96, -44, 144, -44, 149, -37.6, 150.4, -34, 151.9, -32, 153.2, -28, 154},
        {AU, 570, -26, 129, -26, 141, -31, 141, -31, 142.2, -32.8, 142.2, -32.8, 141, -38.2, 140.97, -38.2, 139, -31.8, 129},
        {NZ, 720, -47.5, 166, -34, 166, -34, 179, -47.5, 179},
    };
}
