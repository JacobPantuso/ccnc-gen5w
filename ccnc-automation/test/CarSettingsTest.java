package dev.ccnc.automation;

import java.util.*;

/** Off-car: the "time" condition's span and how the car's settings list is kept (CarSettings). */
public class CarSettingsTest {
    static int ok, bad;
    static void is(String what, Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) ok++; else { bad++; System.out.println("FAIL " + what + ": " + got + ", want " + want); }
    }
    static CarSettings.Item item(String id, String label, int kind) {
        CarSettings.Item x = new CarSettings.Item(); x.id = id; x.group = "g"; x.label = label; x.kind = kind; return x;
    }
    static String ids(List<CarSettings.Item> l) { StringBuilder b = new StringBuilder(); for (CarSettings.Item x : l) b.append(x.id).append(' '); return b.toString().trim(); }

    public static void main(String[] a) {
        int night = Model.between(22 * 60, 7 * 60), work = Model.between(9 * 60, 17 * 60);
        is("22:00 in 22 to 7", Model.within(night, 22 * 60), true);
        is("00:00 in 22 to 7", Model.within(night, 0), true);
        is("06:59 in 22 to 7", Model.within(night, 7 * 60 - 1), true);
        is("07:00 in 22 to 7", Model.within(night, 7 * 60), false);
        is("12:00 in 22 to 7", Model.within(night, 12 * 60), false);
        is("09:00 in 9 to 17", Model.within(work, 9 * 60), true);
        is("17:00 in 9 to 17", Model.within(work, 17 * 60), false);
        is("08:59 in 9 to 17", Model.within(work, 9 * 60 - 1), false);
        is("23:55 to 0:00", Model.within(Model.between(1435, 0), 1439), true);
        is("same time: all day", Model.within(Model.between(60, 60), 5), true);

        CarSettings.Item hud = item("hud:brightness", "HUD Brightness", CarSettings.LEVEL), old = item("usm:1", "Old", CarSettings.SWITCH),
                a1 = item("usm:10502", "Cluster Theme", CarSettings.OPTIONS), a2 = item("theme:cluster", "Cluster Theme", CarSettings.OPTIONS);
        is("a missing one stays", ids(CarSettings.merge(Arrays.asList(hud), Arrays.asList(old, hud))), "hud:brightness usm:1");
        is("the same setting under another id: once", ids(CarSettings.merge(Arrays.asList(a2), Arrays.asList(a1))), "theme:cluster");

        hud.min = 10; hud.max = 100; hud.step = 5; hud.unit = "%";
        hud.now = 63; is("on the picker's steps", hud.start(), 65);
        hud.now = 100; is("top", hud.start(), 100);
        hud.now = Integer.MIN_VALUE; is("not known", hud.start(), 10);
        is("level text", hud.value(65), "65%");
        a2.values = new int[]{25011, 25012}; a2.names = new String[]{"Theme A", "Theme B"};
        is("option text", a2.value(25012), "Theme B");
        is("unknown option", a2.value(1), "");

        Model.Step s = new Model.Step("set", 0, "theme:cluster");
        CarSettings.fill(s, a2, 25012);
        is("step", CarSettings.label(s) + "|" + CarSettings.value(s) + "|" + s.a, "Cluster Theme|Theme B|25012");
        System.out.println("car settings: " + ok + " ok, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }
}
