package dev.ccnc.automation;

import java.util.HashMap;
import java.util.Map;

/**
 * The climate's triggers and conditions, from the readings ccNC Climate gives (ClimateRead). No Android here
 * (test/hvac-test.sh). A key is "hv_" + the reading's name:
 *   switches     hv_power, hv_auto, hv_ac, hv_recirc, hv_defrost, hv_rear_defog, hv_sync, hv_driver_only, hv_heat, hv_wheel
 *   seats        hv_seat_heat, hv_seat_vent: on at any level, for a side (SEATS)
 *   values       hv_fan (level 1..8), hv_temp (the temperature set, tenths of C, for a side), hv_flow (Text.AIRFLOW)
 * Trigger: a = 1 turned on / above, 0 turned off / below; b = the level, the temperature or the seat (index in SEATS);
 * label = the temperature's side, or a seat's level "1".."3" ("" any); hv_flow: a = the air flow. Condition: a switch's key, "!" in front for off (seats: a =
 * the seat, t = its level); hv_fan_above / _below and hv_temp_above / _below (a = the value, t = the temperature's side); hv_flow (a).
 */
final class Hvac {
    private Hvac() {}

    static final int UNKNOWN = -1;

    /** Readings, by index: ClimateRead asks for these names. */
    static final String[] NAMES = {"power", "auto", "ac", "recirc", "defrost", "sync", "driver_only", "heat", "wheel", "fan", "flow",
            "temp_driver", "temp_passenger", "seat_heat_driver", "seat_heat_passenger", "seat_heat_rear",
            "seat_vent_driver", "seat_vent_passenger", "seat_vent_rear", "rear_defog"};

    static final String[] SEATS = {"driver", "passenger", "rear"};

    static boolean is(String key) { return key != null && (key.startsWith("hv_") || key.startsWith("!hv_")); }
    static boolean seat(String key) { return key.equals("hv_seat_heat") || key.equals("hv_seat_vent"); }

    /** A seat's level from a label: 1..3, or 0 for any. */
    static int level(String label) { return label != null && label.length() == 1 && label.charAt(0) >= '1' && label.charAt(0) <= '3' ? label.charAt(0) - '0' : 0; }

    static int[] none() { int[] r = new int[NAMES.length]; java.util.Arrays.fill(r, UNKNOWN); return r; }

    static int get(int[] r, String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return r[i];
        return UNKNOWN;
    }

    /**
     * What the readings mean while the climate is off: Auto, A/C, Heat and Driver Only are off whatever the car still
     * reports for them, and there is no fan level or air flow. A fan at 0 with the climate on is Auto's, not a level.
     */
    static int[] settle(int[] r) {
        int[] x = r.clone();
        for (int i = 0; i < x.length; i++) {
            String n = NAMES[i];
            if (x[0] == 0) {
                if (x[i] >= 0 && (n.equals("auto") || n.equals("ac") || n.equals("heat") || n.equals("driver_only"))) x[i] = 0;
                if (n.equals("fan") || n.equals("flow")) x[i] = UNKNOWN;
            }
            if (n.equals("fan") && x[i] == 0) x[i] = UNKNOWN;
        }
        return x;
    }

    /** Whether the trigger's state holds in this reading; null when it can't be told. */
    static Boolean holds(int[] r, String type, int a, int b, String side) {
        if (type.equals("hv_fan") || type.equals("hv_temp")) {
            int v = type.equals("hv_fan") ? get(r, "fan") : get(r, "temp_" + ("passenger".equals(side) ? "passenger" : "driver"));
            return v < 0 ? null : a == 1 ? v > b : v < b;
        }
        if (type.equals("hv_flow")) { int v = get(r, "flow"); return v < 0 ? null : v == a; }
        int v = get(r, type.substring(3) + (seat(type) ? "_" + SEATS[Math.max(0, Math.min(SEATS.length - 1, b))] : ""));
        int level = a != 0 && seat(type) ? level(side) : 0;
        return v < 0 ? null : level > 0 ? v == level : (v > 0) == (a != 0);
    }

    /** An "if" step's condition, without its "!". */
    static Boolean check(int[] r, String key, int a, String side) {
        if (key.endsWith("_above") || key.endsWith("_below"))
            return holds(r, key.substring(0, key.length() - 6), key.endsWith("_above") ? 1 : 0, a, side);
        if (key.equals("hv_flow")) return holds(r, key, a, 0, side);
        return holds(r, key, 1, a, side);
    }

    /** Whether going from one reading to the next is the trigger: both known, and it holds only now. */
    static boolean fires(int[] was, int[] now, String type, int a, int b, String side) {
        Boolean x = holds(was, type, a, b, side), y = holds(now, type, a, b, side);
        return x != null && y != null && !x && y;
    }

    /**
     * Polled readings: each part is taken once two polls agree. Nothing counts until the car has been on for
     * {@link #START_MS}: while it starts, the climate comes back to how it was left, which nobody just did; with the
     * car off it goes off by itself.
     */
    static final class Watch {
        static final long START_MS = 10000;
        private int[] seen = none(), value = none();
        private long onAt = -1;

        /** The new accepted readings after this poll; {@link #was} has the ones before. */
        int[] was = none();

        int[] step(int[] r, boolean carOn, long now) {
            if (!carOn) onAt = -1;
            else if (onAt < 0) onAt = now;
            int[] x = onAt < 0 || now - onAt < START_MS ? none() : settle(r);
            was = value.clone();
            for (int i = 0; i < x.length; i++) if (x[i] == seen[i]) value[i] = x[i];
            seen = x;
            return value.clone();
        }

        /** No routine needs it: the next reading is where things stand, not a change. */
        void reset() { seen = none(); value = none(); was = none(); }
    }

    /** Two routines that undo each other's change would go on for ever: each starts at most MOST times in WINDOW_MS. */
    static final class Limit {
        static final int MOST = 3;
        static final long WINDOW_MS = 60000;
        private final Map<Long, long[]> at = new HashMap<Long, long[]>();

        boolean allow(long id, long now) {
            long[] t = at.get(id);
            if (t == null) { t = new long[MOST]; java.util.Arrays.fill(t, Long.MIN_VALUE); at.put(id, t); }
            int old = 0;
            for (int i = 1; i < MOST; i++) if (t[i] < t[old]) old = i;
            if (t[old] != Long.MIN_VALUE && now - t[old] < WINDOW_MS) return false;
            t[old] = now;
            return true;
        }
    }
}
