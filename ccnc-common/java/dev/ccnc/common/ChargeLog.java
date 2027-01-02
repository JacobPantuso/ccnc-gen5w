package dev.ccnc.common;

/**
 * One DC charge, a point every ten seconds or so: battery level and power, for the graphs in ccNC EV. ccnc-charge writes
 * it (Recorder) and keeps it as text until the next charge; Export Logs takes it along. No Android here:
 * ccnc-charge/test/ChargeTest.java runs it.
 */
public final class ChargeLog {
    public static final String AUTHORITY = "dev.ccnc.charge.log", CALL = "charge";
    /** Full: every second point goes and they come half as often. */
    private static final int MAX = 600;
    /** Seconds without a point that still belong to the same charge (the head unit was off meanwhile). */
    private static final int GAP = 3600;

    /** Wall clock in ms. */
    public final long start;
    public int capacityWh;
    /** Unplugged: the next one is a new charge. */
    public boolean ended;
    public int n;
    /** Seconds since the start, battery level in half percents, power in 0.1 kW (0 = not known). */
    public final int[] at = new int[MAX], level = new int[MAX], power = new int[MAX];
    /** The car's own values that may be the power, as they came; for finding out which one is. */
    private final String[] raw = new String[MAX];
    private int every = 10;

    public ChargeLog(long start) { this.start = start; }

    public int last() { return n == 0 ? 0 : at[n - 1]; }

    /** A reading at this time and level is not this charge's any more. */
    public boolean over(int sec, int lvl) { return ended || n > 0 && (sec - last() > GAP || lvl < level[n - 1] - 1); }

    /** false: too soon after the last point. */
    public boolean add(int sec, int lvl, int kw10, String values) {
        if (n > 0 && sec - last() < every) return false;
        if (n == MAX) {
            n = 0;
            for (int i = 0; i < MAX; i += 2, n++) { at[n] = at[i]; level[n] = level[i]; power[n] = power[i]; raw[n] = raw[i]; }
            every *= 2;
        }
        at[n] = sec; level[n] = lvl; power[n] = kw10; raw[n++] = values;
        return true;
    }

    /** The highest power's index, or -1. */
    public int peak() {
        int m = -1;
        for (int i = 0; i < n; i++) if (power[i] > 0 && (m < 0 || power[i] > power[m])) m = i;
        return m;
    }

    /** Points without a break: nothing was written for a while in between. */
    public boolean joined(int i) { return i > 0 && at[i] - at[i - 1] <= Math.max(60, every * 3); }

    public String write(boolean all) {
        StringBuilder b = new StringBuilder(n * 24 + 60);
        b.append("v1,").append(start).append(',').append(capacityWh).append(',').append(ended ? 1 : 0).append(',').append(every).append('\n');
        for (int i = 0; i < n; i++) {
            b.append(at[i]).append(',').append(level[i]).append(',').append(power[i]);
            if (all && raw[i] != null) b.append(',').append(raw[i]);
            b.append('\n');
        }
        return b.toString();
    }

    /** null for anything that isn't a whole log. */
    public static ChargeLog read(String s) {
        if (s == null) return null;
        try {
            String[] l = s.split("\n"), h = l[0].split(",");
            if (!h[0].equals("v1")) return null;
            ChargeLog c = new ChargeLog(Long.parseLong(h[1]));
            c.capacityWh = Integer.parseInt(h[2]);
            c.ended = h[3].equals("1");
            c.every = Math.max(1, Integer.parseInt(h[4]));
            for (int i = 1; i < l.length && c.n < MAX; i++) {
                String[] f = l[i].split(",", 4);
                c.at[c.n] = Integer.parseInt(f[0]); c.level[c.n] = Integer.parseInt(f[1]); c.power[c.n] = Integer.parseInt(f[2]);
                c.raw[c.n++] = f.length > 3 ? f[3] : null;
            }
            return c;
        } catch (RuntimeException e) { return null; }
    }
}
