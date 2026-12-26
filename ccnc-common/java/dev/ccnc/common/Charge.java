package dev.ccnc.common;

import java.util.Locale;

/** One reading of a DC charge, and how {@link ChargePage} writes it. No Android here: ccnc-charge/test/ChargeTest.java runs it. */
public final class Charge {
    public static final int NONE = -1;

    /** Percent, limit in percent, minutes left, range in the car's unit; NONE = not known, and then not shown. */
    public int soc = NONE, limit = NONE, minutes = NONE, range = NONE;
    public boolean miles;
    /** Charging power in kW, or 0 while it isn't known. */
    public float kw;

    /** Battery level and limit come in half percents; the half is dropped as in the cluster. Above 200 = not reported. */
    public static int percent(int raw) { return raw >= 0 && raw <= 200 ? raw / 2 : NONE; }

    /** 0 is what the car keeps while it doesn't report a limit; at 100 there's nothing to mark. */
    public static int limit(int raw) { int p = percent(raw); return p > 0 && p < 100 ? p : NONE; }

    /** 0 and 0xffff aren't times, and over 100 hours isn't one either. */
    public static int minutes(int raw) { return raw > 0 && raw <= 6000 ? raw : NONE; }

    /** The service sets the range to 0 at switch-off and takes no new one until IGN1 or IG3 is on. */
    public static int range(int electric, int total) { return electric > 0 && electric <= 1022 ? electric : total > 0 && total <= 1022 ? total : NONE; }

    public static String time(int m, boolean ko) {
        int h = m / 60; m %= 60;
        String hs = h + (ko ? "시간" : "h"), ms = m + (ko ? "분" : h > 0 ? "m" : " min");
        return h == 0 ? ms : m == 0 ? h + (ko ? "시간" : " h") : hs + " " + ms;
    }

    public static String power(float kw) { return String.format(Locale.US, kw < 10 ? "%.1f kW" : "%.0f kW", kw); }

    /**
     * Charging power from how fast the battery level climbs, as ccNC EV's Charging Now works it out: no power reading
     * of the car's is known. Known after two whole half-percent steps over a minute or more; gone when the steps stop.
     */
    public static final class Power {
        private static final long WINDOW = 5 * 60000L, STALE = 3 * 60000L;
        private final long[] at = new long[64];
        private final int[] level = new int[64];
        private int n, last = NONE;

        public float add(long now, int raw, int capacityWh) {
            if (raw < 0 || raw > 200) return 0;
            if (last != NONE && raw < last) n = 0;
            else if (last != NONE && raw > last) {   // the first reading is no step: when it began isn't known
                if (n == at.length) drop(1);
                at[n] = now; level[n++] = raw;
            }
            last = raw;
            int old = 0;
            while (old < n - 3 && now - at[old] > WINDOW) old++;
            if (old > 0) drop(old);
            if (n < 3 || capacityWh <= 0) return 0;
            long dt = at[n - 1] - at[0];
            if (dt < 60000 || now - at[n - 1] > Math.max(STALE, dt / (n - 1) * 5 / 2)) return 0;
            float kw = (level[n - 1] - level[0]) / 200f * capacityWh * 3600f / dt;
            return kw >= 1 && kw < 400 ? kw : 0;
        }

        private void drop(int k) {
            System.arraycopy(at, k, at, 0, n - k);
            System.arraycopy(level, k, level, 0, n - k);
            n -= k;
        }
    }
}
