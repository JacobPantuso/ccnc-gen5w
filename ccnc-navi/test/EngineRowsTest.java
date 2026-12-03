package dev.ccnc.navi;

import java.util.*;

/** Off-car test of EngineRows (engine-rows-test.sh). Invented places only. */
public final class EngineRowsTest {
    static int ok, bad;
    static void is(String w, Object got, Object want) { if (String.valueOf(got).equals(String.valueOf(want))) ok++; else { bad++; System.out.println("FAIL " + w + ": " + got); } }
    static Map<String, String> row(String n, String lat, String lon, String type) {
        Map<String, String> m = new HashMap<String, String>();
        m.put("Info_Name", n); m.put("Info_Latitude", lat); m.put("Info_Longitude", lon); m.put("Info_ListType", type);
        return m;
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] a) {
        Map<String, String> deg = row("A", "10.5", "-20.25", "1"), units = row("A", "3780000", "-7290000", "2");
        is("degrees", EngineRows.place(deg).lat, 10.5);
        is("engine units", EngineRows.place(units).lat + "," + EngineRows.place(units).lon, "10.5,-20.25");
        is("no position", EngineRows.place(row("A", null, "x", "1")).valid(), false);
        is("no name", EngineRows.place(row(null, "1", "1", "1")).name, "");
        List<Map<String, String>> l = Arrays.asList(deg, units, row("B", "10.5", "-20.25", "3"), row("C", "11", "-20", "6"), row("D", "0", "0", "1"));
        is("recents", EngineRows.recents(l).size(), 2);
        is("home", EngineRows.special(l, EngineRows.HOME).lat, 10.5);
        is("work", EngineRows.special(l, EngineRows.WORK).name, "A");
        is("none", EngineRows.special(new ArrayList<Map<String, String>>(), EngineRows.HOME), null);
        is("merge", EngineRows.merge(Arrays.asList(EngineRows.place(deg)), EngineRows.places(l)).size(), 3);
        is("same results", EngineRows.print(l).equals(EngineRows.print(new ArrayList<Map<String, String>>(l))), true);
        is("other results", EngineRows.print(l).equals(EngineRows.print(l.subList(0, 2))), false);
        System.out.println("engine rows: " + ok + " passed, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
