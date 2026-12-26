package dev.ccnc.automation;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The car settings a "set" step can change, as ccNC Settings offers them for this car (its AutoSettings, "auto.list").
 * The last answer is kept, so the step page opens at once; it is asked for again whenever a routine is opened. A
 * setting that is missing from a newer answer stays: with the car off, some stock apps answer for less.
 */
final class CarSettings {
    private CarSettings() {}

    static final int SWITCH = 0, OPTIONS = 1, LEVEL = 2, ACTION = 3;
    private static final String KEY = "car_settings";

    static final class Item {
        String id = "", group = "", label = "", unit = "";
        int kind, min, max, step = 1, now = Integer.MIN_VALUE;
        int[] values = {};
        String[] names = {};

        /** What a value is called: "On", "Ocean Blue", "60%"; "" for a setting without one. */
        String value(int v) {
            if (kind == ACTION) return "";
            if (kind == SWITCH) return Text.onOff(v);
            if (kind == LEVEL) return v + unit;
            for (int i = 0; i < values.length; i++) if (values[i] == v) return names[i];
            return "";
        }

        /** The value a new step starts with: what the car has now, on the picker's own steps. */
        int start() {
            if (kind != LEVEL) return now;
            int v = Math.max(min, Math.min(max, now));
            return Math.max(min, Math.min(max, min + Math.round((v - min) / (float) step) * step));
        }

        static Item of(Bundle b) {
            Item x = new Item();
            x.id = str(b.getString("id")); x.group = str(b.getString("group")); x.label = str(b.getString("label")); x.unit = str(b.getString("unit"));
            x.kind = b.getInt("kind"); x.min = b.getInt("min"); x.max = b.getInt("max"); x.step = Math.max(1, b.getInt("step", 1));
            x.now = b.getInt("now", Integer.MIN_VALUE);
            if (b.getIntArray("values") != null) x.values = b.getIntArray("values");
            if (b.getStringArray("names") != null) x.names = b.getStringArray("names");
            return x;
        }

        JSONObject json() throws JSONException {
            JSONArray v = new JSONArray(), n = new JSONArray();
            for (int i = 0; i < values.length; i++) { v.put(values[i]); n.put(names[i]); }
            return new JSONObject().put("id", id).put("group", group).put("label", label).put("unit", unit).put("kind", kind)
                    .put("min", min).put("max", max).put("step", step).put("now", now).put("values", v).put("names", n);
        }

        static Item of(JSONObject o) {
            Item x = new Item();
            x.id = o.optString("id"); x.group = o.optString("group"); x.label = o.optString("label"); x.unit = o.optString("unit");
            x.kind = o.optInt("kind"); x.min = o.optInt("min"); x.max = o.optInt("max"); x.step = Math.max(1, o.optInt("step", 1));
            x.now = o.optInt("now", Integer.MIN_VALUE);
            JSONArray v = o.optJSONArray("values"), n = o.optJSONArray("names");
            int c = v == null || n == null ? 0 : Math.min(v.length(), n.length());
            x.values = new int[c]; x.names = new String[c];
            for (int i = 0; i < c; i++) { x.values[i] = v.optInt(i); x.names[i] = n.optString(i); }
            return x;
        }

        /** Another app's action, with the same kinds of value. */
        static Item of(dev.ccnc.common.Extensions.Item e) {
            Item x = new Item();
            x.id = e.key(); x.label = e.label; x.unit = e.unit; x.min = e.min; x.max = e.max; x.step = e.step; x.now = e.start;
            x.values = e.values; x.names = e.names;
            x.kind = e.kind == dev.ccnc.common.Extensions.SWITCH ? SWITCH : e.kind == dev.ccnc.common.Extensions.OPTIONS ? OPTIONS
                    : e.kind == dev.ccnc.common.Extensions.LEVEL ? LEVEL : ACTION;
            return x;
        }

        private static String str(String s) { return s == null ? "" : s; }

        boolean good() { return !id.isEmpty() && !label.isEmpty() && values.length == names.length; }
    }

    private static String readFrom;
    private static List<Item> read;

    /** The settings as last answered; empty until the first answer. Read once per answer: lists ask for every row. */
    static synchronized List<Item> all(Context c) {
        String json = Store.misc(c).getString(KEY, "[]");
        if (!json.equals(readFrom)) { read = parse(json); readFrom = json; }
        return new ArrayList<Item>(read);
    }

    private static List<Item> parse(String json) {
        List<Item> l = new ArrayList<Item>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) { Item x = Item.of(a.getJSONObject(i)); if (x.good()) l.add(x); }
        } catch (Throwable t) { Log.w(Store.TAG, "car settings", t); }
        return l;
    }

    static Item find(Context c, String id) {
        for (Item x : all(c)) if (x.id.equals(id)) return x;
        return null;
    }

    /** The newer answer first, then what only the older one had. */
    static List<Item> merge(List<Item> now, List<Item> before) {
        List<Item> l = new ArrayList<Item>(now);
        for (Item b : before) {
            boolean have = false;
            for (Item n : now) if (n.id.equals(b.id) || n.group.equals(b.group) && n.label.equals(b.label)) { have = true; break; }
            if (!have) l.add(b);
        }
        return l;
    }

    /** Asks ccNC Settings which settings this car has, and keeps the answer. Takes a few seconds: not on the UI thread. */
    static void refresh(Context c) {
        Actions.Result r = Actions.ask(c, "auto.list", null, 15);
        ArrayList<Bundle> got = r.ok && r.extras != null ? r.extras.<Bundle>getParcelableArrayList("items") : null;
        if (got == null) return;
        List<Item> l = new ArrayList<Item>();
        for (Bundle b : got) { Item x = Item.of(b); if (x.good()) l.add(x); }
        if (l.isEmpty()) return;
        JSONArray a = new JSONArray();
        try { for (Item x : merge(l, all(c))) a.put(x.json()); } catch (JSONException e) { return; }
        Store.misc(c).edit().putString(KEY, a.toString()).apply();
    }

    // ---- a step keeps the names it was made with, so it reads right without the list ----

    static void fill(Model.Step s, Item x, int v) { s.a = v; s.t = x.label + "\n" + x.value(v); }

    static String label(Model.Step s) { int i = s.t.indexOf('\n'); return i < 0 ? s.t : s.t.substring(0, i); }

    static String value(Model.Step s) { int i = s.t.indexOf('\n'); return i < 0 ? "" : s.t.substring(i + 1); }
}
