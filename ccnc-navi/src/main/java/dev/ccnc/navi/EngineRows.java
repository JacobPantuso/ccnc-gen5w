package dev.ccnc.navi;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The stock navigation's table rows as places. Plain Java, tested off the car (ccnc-navi/test). */
final class EngineRows {
    private EngineRows() {}

    /** Info_ListType of RegistPnt_Special_Table, as the stock voice app reads it. */
    static final int HOME = 1, WORK = 2;

    static Place place(Map<String, String> r) {
        Place p = new Place(r.get("Info_Name"), r.get("Info_Address"), num(r.get("Info_Latitude"), 90), num(r.get("Info_Longitude"), 180));
        p.phone = Place.nz(r.get("Info_Tel"));
        return p;
    }

    /** Degrees; the engine's own unit is 1/360000 degree. */
    private static double num(String s, double limit) {
        try {
            double v = Double.parseDouble(s);
            return Math.abs(v) > limit ? v / 360000.0 : v;
        } catch (Exception e) { return Double.NaN; }
    }

    static int type(Map<String, String> r) {
        try { return Integer.parseInt(r.get("Info_ListType")); } catch (Exception e) { return -1; }
    }

    static List<Place> places(List<Map<String, String>> rows) {
        List<Place> out = new ArrayList<Place>();
        for (Map<String, String> r : rows) add(out, place(r));
        return out;
    }

    /** Previous destinations: the list types the stock voice app asks for (1 to 3). */
    static List<Place> recents(List<Map<String, String>> rows) {
        List<Place> out = new ArrayList<Place>();
        for (Map<String, String> r : rows) { int t = type(r); if (t >= 1 && t <= 3) add(out, place(r)); }
        return out;
    }

    static Place special(List<Map<String, String>> rows, int type) {
        for (Map<String, String> r : rows) if (type(r) == type) { Place p = place(r); if (p.valid()) return p; }
        return null;
    }

    /** ccNC's own places first, then the engine's that aren't among them. */
    static List<Place> merge(List<Place> own, List<Place> engine) {
        List<Place> out = new ArrayList<Place>(own);
        for (Place p : engine) add(out, p);
        return out;
    }

    /** Two different places can share a spot (a mall): only the same spot with the same or no name counts as a double. */
    private static void add(List<Place> l, Place p) {
        if (!p.valid()) return;
        for (Place o : l) if (same(o, p)) return;
        l.add(p);
    }

    static boolean same(Place o, Place p) {
        return o.near(p) && (p.name.isEmpty() || o.name.isEmpty() || o.name.equalsIgnoreCase(p.name));
    }

    /** Tells one search's results from another's. */
    static String print(List<Map<String, String>> rows) {
        StringBuilder b = new StringBuilder().append(rows.size());
        for (Map<String, String> r : rows) b.append('|').append(r.get("_ID")).append(r.get("Info_Name")).append(r.get("Info_Longitude")).append(r.get("Info_Latitude"));
        return b.toString();
    }
}
