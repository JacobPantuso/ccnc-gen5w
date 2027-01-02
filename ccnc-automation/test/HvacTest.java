package dev.ccnc.automation;

/** The climate triggers' and conditions' rules (Hvac). Run by hvac-test.sh. */
public final class HvacTest {
    private static int failed, ran;

    private static void ok(String what, Object got, Object want) {
        ran++;
        if (got == null ? want != null : !got.equals(want)) { failed++; System.out.println("FAIL " + what + ": " + got + ", not " + want); }
    }

    /** "power=1 auto=0 ...": the rest unknown. */
    private static int[] r(String s) {
        int[] r = Hvac.none();
        for (String kv : s.trim().split(" +")) {
            if (kv.isEmpty()) continue;
            String[] k = kv.split("=");
            for (int i = 0; i < r.length; i++) if (Hvac.NAMES[i].equals(k[0])) r[i] = Integer.parseInt(k[1]);
        }
        return r;
    }

    /** One poll every 2 s from {@code from} ms after the car came on; "off:" in front: the car is off. "F" where it fires. */
    private static String polls(long from, String type, int a, int b, String side, String... readings) {
        Hvac.Watch w = new Hvac.Watch();
        if (from > 0) w.step(Hvac.none(), true, 1000);
        StringBuilder out = new StringBuilder();
        long t = 1000 + from;
        for (String s : readings) {
            boolean off = s.startsWith("off:");
            int[] now = w.step(r(off ? s.substring(4) : s), !off, t);
            out.append(Hvac.fires(w.was, now, type, a, b, side) ? "F" : ".");
            t += 2000;
        }
        return out.toString();
    }

    public static void main(String[] args) {
        String on = "power=1 auto=1 ac=1", man = "power=1 auto=0 ac=1", off = "power=0 auto=1 ac=1";
        long L = 60000;
        ok("Auto turned off", polls(L, "hv_auto", 0, 0, "", on, on, man, man, man), "...F.");
        ok("Auto turned on", polls(L, "hv_auto", 1, 0, "", man, man, on, on), "...F");
        ok("where it stands isn't a change", polls(L, "hv_auto", 1, 0, "", on, on, on), "...");
        ok("one stray reading", polls(L, "hv_auto", 0, 0, "", on, on, man, on, on), ".....");
        ok("one failed read", polls(L, "hv_auto", 1, 0, "", on, on, "", on, on), ".....");
        ok("climate off turns A/C off", polls(L, "hv_ac", 0, 0, "", on, on, off, off), "...F");
        ok("climate off", polls(L, "hv_power", 0, 0, "", on, on, off, off), "...F");
        ok("the car starting: the climate comes back by itself", polls(0, "hv_power", 1, 0, "", off, off, on, on, on, on, on, on), "........");
        ok("after the start it counts", polls(0, "hv_power", 0, 0, "", on, on, on, on, on, on, on, off, off), "........F");
        ok("the car switched off", polls(L, "hv_power", 0, 0, "", on, on, off, "off:" + off, "off:" + off), ".....");
        ok("off and on again, other state", polls(L, "hv_auto", 0, 0, "", on, on, "off:", "off:", man, man, man, man, man, man, man, man), "............");
        ok("fan above 4", polls(L, "hv_fan", 1, 4, "", "power=1 fan=3", "power=1 fan=3", "power=1 fan=5", "power=1 fan=5", "power=1 fan=6", "power=1 fan=6"), "...F..");
        ok("fan below 3 isn't the climate going off", polls(L, "hv_fan", 0, 3, "", "power=1 fan=5", "power=1 fan=5", "power=0 fan=0", "power=0 fan=0"), "....");
        ok("temperature above, driver", polls(L, "hv_temp", 1, 222, "driver", "temp_driver=222", "temp_driver=222", "temp_driver=228", "temp_driver=228"), "...F");
        ok("temperature: the other side", polls(L, "hv_temp", 1, 222, "passenger", "temp_driver=222 temp_passenger=200", "temp_driver=222 temp_passenger=200", "temp_driver=228 temp_passenger=200", "temp_driver=228 temp_passenger=200"), "....");
        ok("air flow to feet", polls(L, "hv_flow", 3, 0, "", "power=1 flow=1", "power=1 flow=1", "power=1 flow=3", "power=1 flow=3"), "...F");
        ok("seat heat on, passenger", polls(L, "hv_seat_heat", 1, 1, "", "seat_heat_passenger=0", "seat_heat_passenger=0", "seat_heat_passenger=2", "seat_heat_passenger=2", "seat_heat_passenger=3", "seat_heat_passenger=3"), "...F..");
        ok("seat heat off", polls(L, "hv_seat_heat", 0, 0, "", "seat_heat_driver=3", "seat_heat_driver=3", "seat_heat_driver=0", "seat_heat_driver=0"), "...F");
        ok("seat heat to High", polls(L, "hv_seat_heat", 1, 0, "3", "seat_heat_driver=1", "seat_heat_driver=1", "seat_heat_driver=2", "seat_heat_driver=2", "seat_heat_driver=3", "seat_heat_driver=3"), ".....F");
        ok("if seat heat is Medium", "" + Hvac.check(r("seat_heat_driver=2"), "hv_seat_heat", 0, "2") + Hvac.check(r("seat_heat_driver=3"), "hv_seat_heat", 0, "2") + Hvac.check(r("seat_heat_driver=3"), "hv_seat_heat", 0, ""), "truefalsetrue");
        ok("if Auto", Hvac.check(r(on), "hv_auto", 0, ""), true);
        ok("if Auto, climate off", Hvac.check(Hvac.settle(r(off)), "hv_auto", 0, ""), false);
        ok("if Auto, not read", Hvac.check(r(""), "hv_auto", 0, ""), null);
        ok("if fan below 3", Hvac.check(r("power=1 fan=2"), "hv_fan_below", 3, ""), true);
        ok("if passenger temperature above", Hvac.check(r("temp_driver=200 temp_passenger=230"), "hv_temp_above", 220, "passenger"), true);
        ok("if air flow", Hvac.check(r("power=1 flow=2"), "hv_flow", 1, ""), false);
        ok("if rear seat ventilation", Hvac.check(r("seat_vent_rear=1"), "hv_seat_vent", 2, ""), true);
        ok("if rear defog on", Hvac.check(r("rear_defog=1"), "hv_rear_defog", 0, ""), true);
        ok("rear defog with the climate off", Hvac.check(Hvac.settle(r("power=0 rear_defog=1")), "hv_rear_defog", 0, ""), true);
        ok("rear defog not said", Hvac.check(r("power=1"), "hv_rear_defog", 0, ""), null);
        ok("if steering wheel heat", Hvac.check(r("wheel=0"), "hv_wheel", 0, ""), false);
        Hvac.Limit l = new Hvac.Limit();
        ok("limit", "" + l.allow(1, 0) + l.allow(1, 4000) + l.allow(1, 8000) + l.allow(1, 12000) + l.allow(2, 12000) + l.allow(1, 61000) + l.allow(1, 62000),
                "truetruetruefalsetruetruefalse");
        System.out.println(ran - failed + " of " + ran + " passed");
        if (failed > 0) System.exit(1);
    }
}
