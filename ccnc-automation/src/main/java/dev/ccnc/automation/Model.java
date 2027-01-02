package dev.ccnc.automation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A routine: one trigger (When), optional conditions, and steps (Do) run in order. Kept as JSON (Store).
 *
 * Triggers (type: a, b):
 *   car_on                       the car is switched on (unit start, power-on broadcast, EV READY)
 *   profile                      this profile is chosen (routines belong to a profile: see Store); for every
 *                                profile's routines b = 0 any, else profile + 1 (label: its name)
 *   carplay / aa / bt / call     a = 1 connected (started), 0 disconnected (ended); label: the phone, "" any
 *   wifi                         a = 1 connected, 0 disconnected; label: the network, "" any
 *   gear                         a = 0 shifted out of P, 1 into P
 *   belt_driver / belt_passenger a = 1 engaged (also when the car starts with it engaged), 0 disengaged
 *   charge                       a = 1 charging started, 0 stopped
 *   star                         a star button set to Run Automations was pressed: a = 0 head unit, 1 steering wheel
 *   valet                        a = 1 Valet Mode on, 0 off
 *   daynight                     a = 1 night begins, 0 day begins
 *   outside                      a = 1 above, 0 below; b = degrees C; label: where the reading comes from, "" the car's
 *                                sensor or else the weather, SENSOR, WEATHER
 *   place                        a = 1 arrive, 0 leave; b = 0 home, 1 work, 2 a spot (lat, lon, label)
 *   time                         a = minute of day; b = weekdays (bit 0 Sunday .. bit 6 Saturday)
 *   hv_...                       the climate, the seats and the wheel changed (Hvac has the keys and what a, b and
 *                                label are)
 *   ext                          another app says its event happened: key = "ext/package/id" (dev.ccnc.common.Extensions),
 *                                label: its name
 * Every trigger can wait {@code delay} minutes before the steps start ("N minutes after").
 *
 * Steps (type: a, s):
 *   temp (a = tenths of C, s = driver / passenger / both), fan (a = 1..8), climate / auto / ac / recirc / heat_mode /
 *   defrost / rear_defog / sync / driver_only / wheel (a = 1 on, 0 off), airflow (a = 1 face, 2 face and feet, 3 feet, 4 feet and windshield),
 *   seat_heat / seat_vent (s = driver / passenger / both / rear, a = 0..3), battery (a = 1 start, 0 stop),
 *   source (a = car mode, or SCREEN_CARPLAY / SCREEN_AA / USB_APP), play (a = 1 play, 0 pause), volume (a = 0..45),
 *   app (s = package, t = its name), notice (s = text), wait (a = seconds),
 *   set (a car setting through ccNC Settings: s = its id, a = the value, t = its name, a line break, the value's name),
 *   ext (another app's action: s = its key, a = the value, t = as "set"),
 *   window (a = Windows.UP / QUARTER / HALF / DOWN, s = driver / passenger / both: the front windows),
 *   if (s = the condition, "!" in front for its opposite; above / below: a = tenths of C outside, t = as "outside"'s label;
 *   time: a = between(from, to); days: a = weekdays as "time"'s b; range_above / _below: a in the car's unit;
 *   the climate: Hvac's keys;
 *   another app's condition: its key, t = what it's called, a line break, its opposite).
 */
final class Model {
    private Model() {}

    static final int SCREEN_CARPLAY = -1, SCREEN_AA = -2, USB_APP = -3;
    /** An "if" step's "this app is on screen": FRONT + the app as Apps keeps it, t = its name. */
    static final String FRONT = "front/";
    /** Where an outside temperature comes from, when chosen ("" is automatic). */
    static final String SENSOR = "car", WEATHER = "weather";
    static final int MAX_VOLUME = 45, MAX_WAIT = 600, MAX_DELAY = 120;

    /** Two minutes of the day in one number, for the "time" condition. */
    static int between(int from, int to) { return from * 1440 + to; }

    /** Whether {@code minute} is in the span; one that ends before it starts runs past midnight. The end is not in it. */
    static boolean within(int span, int minute) {
        int from = span / 1440, to = span % 1440;
        if (from == to) return true;   // the whole day
        return from < to ? minute >= from && minute < to : minute >= from || minute < to;
    }

    static final class Trigger {
        String type = "car_on";
        int a = 1, b;
        double lat = Double.NaN, lon = Double.NaN;
        String label = "", key = "";
        int delay;

        Trigger copy() {
            Trigger t = new Trigger();
            t.type = type; t.a = a; t.b = b; t.lat = lat; t.lon = lon; t.label = label; t.key = key; t.delay = delay;
            return t;
        }

        JSONObject json() throws JSONException {
            JSONObject o = new JSONObject().put("type", type).put("a", a).put("b", b).put("delay", delay).put("label", label);
            if (!key.isEmpty()) o.put("key", key);
            if (!Double.isNaN(lat)) o.put("lat", lat).put("lon", lon);
            return o;
        }

        static Trigger of(JSONObject o) {
            Trigger t = new Trigger();
            if (o == null) return t;
            t.type = o.optString("type", "car_on"); t.a = o.optInt("a", 1); t.b = o.optInt("b", 0);
            t.delay = Math.max(0, Math.min(MAX_DELAY, o.optInt("delay", 0)));
            t.label = o.optString("label", "");
            t.key = o.optString("key", "");
            t.lat = o.has("lat") ? o.optDouble("lat", Double.NaN) : Double.NaN;
            t.lon = o.has("lon") ? o.optDouble("lon", Double.NaN) : Double.NaN;
            return t;
        }
    }

    static final class Step {
        String type = "wait";
        int a;
        String s = "", t = "";

        Step() {}
        Step(String type, int a, String s) { this.type = type; this.a = a; this.s = s == null ? "" : s; }

        Step copy() { Step x = new Step(type, a, s); x.t = t; return x; }

        JSONObject json() throws JSONException { return new JSONObject().put("type", type).put("a", a).put("s", s).put("t", t); }

        static Step of(JSONObject o) {
            Step x = new Step(o.optString("type", "wait"), o.optInt("a", 0), o.optString("s", ""));
            x.t = o.optString("t", "");
            return x;
        }
    }

    /** If / Otherwise / End If: the markers of a condition block in the flat step list. */
    static boolean marker(Step s) { return s.type.equals("if") || s.type.equals("else") || s.type.equals("end"); }

    /** For the "if" at {@code i}: {its "else" or -1, its "end" or -1}. */
    static int[] block(List<Step> l, int i) {
        int depth = 0, otherwise = -1;
        for (int k = i + 1; k < l.size(); k++) {
            String y = l.get(k).type;
            if (y.equals("if")) depth++;
            else if (y.equals("else") && depth == 0) otherwise = k;
            else if (y.equals("end")) { if (depth == 0) return new int[]{otherwise, k}; depth--; }
        }
        return new int[]{otherwise, -1};
    }

    /** The "if" that the "else" or "end" at {@code i} belongs to, or -1. */
    static int opener(List<Step> l, int i) {
        int depth = 0;
        for (int k = i - 1; k >= 0; k--) {
            String y = l.get(k).type;
            if (y.equals("end")) depth++;
            else if (y.equals("if")) { if (depth == 0) return k; depth--; }
        }
        return -1;
    }

    /** How deep the step at {@code i} is nested (its own "else" / "end" at the level of their "if"). */
    static int depth(List<Step> l, int i) {
        int d = 0;
        for (int k = 0; k < i; k++) { String y = l.get(k).type; if (y.equals("if")) d++; else if (y.equals("end")) d = Math.max(0, d - 1); }
        String y = l.get(i).type;
        return y.equals("else") || y.equals("end") ? Math.max(0, d - 1) : d;
    }

    static final class Routine {
        long id;
        String name = "";
        boolean on = true;
        Trigger when = new Trigger();
        /** Conditions: only while parked; 0 any time, 1 only by day, 2 only at night. */
        boolean onlyParked;
        int light;
        /** Kept in every profile's list (Store.ALL): set by Store, not saved in the routine. */
        boolean all;
        final List<Step> steps = new ArrayList<Step>();

        Routine copy() {
            Routine r = new Routine();
            r.id = id; r.name = name; r.on = on; r.when = when.copy(); r.onlyParked = onlyParked; r.light = light; r.all = all;
            for (Step s : steps) r.steps.add(s.copy());
            return r;
        }

        /** The routine's name as shown: its own, or what starts it. */
        String title() { return name.trim().isEmpty() ? Text.trigger(when) : name.trim(); }

        JSONObject json() throws JSONException {
            JSONArray a = new JSONArray();
            for (Step s : steps) a.put(s.json());
            return new JSONObject().put("id", id).put("name", name).put("on", on).put("when", when.json())
                    .put("parked", onlyParked).put("light", light).put("steps", a);
        }

        static Routine of(JSONObject o) {
            Routine r = new Routine();
            r.id = o.optLong("id", 0);
            r.name = o.optString("name", "");
            r.on = o.optBoolean("on", true);
            r.when = Trigger.of(o.optJSONObject("when"));
            r.onlyParked = o.optBoolean("parked", false);
            r.light = o.optInt("light", 0);
            JSONArray a = o.optJSONArray("steps");
            if (a != null) for (int i = 0; i < a.length(); i++) { JSONObject s = a.optJSONObject(i); if (s != null) r.steps.add(Step.of(s)); }
            return r;
        }
    }

    /** "22.5" for 225 tenths, "22" for 220. */
    static String tenths(int t) {
        return t % 10 == 0 ? String.valueOf(t / 10) : String.format(Locale.US, "%.1f", t / 10f);
    }
}
