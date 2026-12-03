package dev.ccnc.home;

/** Off-car test of MapLogic (map-logic-test.sh). */
public final class MapLogicTest {
    static int ok, bad;
    static void is(String what, boolean got, boolean want) { if (got == want) ok++; else { bad++; System.out.println("FAIL " + what); } }
    static boolean twice(MapLogic m, boolean en, boolean front, Integer v, Integer r, Integer s, long t) {
        m.show(en, front, false, v, v, r, s, t); return m.show(en, front, false, v, v, r, s, t + 800);
    }
    public static void main(String[] a) {
        MapLogic m = new MapLogic();
        is("not before it settles", m.show(true, true, false, 1, 1, -1, 0, 1000), false);
        is("settling", m.show(true, true, false, 1, 1, -1, 0, 1600), false);
        is("plain map", m.show(true, true, false, 1, 1, -1, 0, 1700), true);
        is("search", m.show(true, true, false, 2, 2, -1, 0, 1800), false);
        is("settles again", m.show(true, true, false, 1, 1, -1, 0, 1900), false);
        is("off", twice(new MapLogic(), false, true, 1, -1, 0, 0), false);
        is("other app", twice(new MapLogic(), true, false, 1, -1, 0, 0), false);
        is("guiding", twice(new MapLogic(), true, true, 1, 0, 1, 0), false);
        is("guiding, old sticky", twice(new MapLogic(), true, true, 1, 0, 0, 0), false);
        is("selecting", twice(new MapLogic(), true, true, 1, -1, 3, 0), false);
        is("view unreadable", twice(new MapLogic(), true, true, null, -1, 0, 0), false);
        is("route unreadable", twice(new MapLogic(), true, true, 1, null, 0, 0), false);
        is("no guide status", twice(new MapLogic(), true, true, 1, -1, null, 0), false);
        is("unknown view", twice(new MapLogic(), true, true, 5, -1, 0, 0), false);
        m = new MapLogic(); m.searchStarted();
        is("route choice looks plain", twice(m, true, true, 1, -1, 0, 0), false);
        m.guide(3); is("select", twice(m, true, true, 1, -1, 0, 2000), false);
        m.guide(0); is("backed out", twice(m, true, true, 1, -1, 0, 4000), true);
        m.searchStarted(); twice(m, true, false, 0, 0, 1, 6000);
        is("left while guiding", twice(m, true, true, 1, -1, 0, 8000), false);
        m.show(true, false, false, 0, 0, -1, 0, 9000);
        is("left without a route", twice(m, true, true, 1, -1, 0, 9100), true);
        m = new MapLogic(); m.show(true, true, true, 1, 1, -1, 0, 0);
        is("rear camera", m.show(true, true, true, 1, 1, -1, 0, 900), false);
        m = new MapLogic(); m.show(true, true, false, 1, 2, -1, 0, 0);
        is("sources disagree", m.show(true, true, false, 1, 2, -1, 0, 900), false);
        is("no screen broadcast", m.show(true, true, false, 1, null, -1, 0, 1800), false);
        System.out.println("map logic: " + ok + " passed, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
