package dev.ccnc.settings.sections;

import java.util.*;

/** Off-car: what a routine may change (AutoSettings): nothing about driving safety, and only values on offer. */
public class AutoSettingsTest {
    static int ok, bad;
    static void is(String what, Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) ok++; else { bad++; System.out.println("FAIL " + what + ": " + got + ", want " + want); }
    }

    public static void main(String[] a) {
        // stock keys that must never be offered: warnings, drive and brake modes, locks, alarms, airbag, defog, turn signal and high beam, seat and wheel movement
        int[] never = {10007, 10028, 10035, 10045, 10055, 10064, 10070, 10075, 30084, 30085, 10252, 10256, 10275, 10284, 10292, 30302, 10360, 30359,
                10851, 10856, 30861, 30867, 30872, 30951, 30952, 30955, 30613, 30614, 30608, 30782, 10786, 30802, 30801, 10710, 30714, 30715, 30716, 30467, 30469, 30470, 30529, 30530};
        Set<Integer> usm = new HashSet<Integer>();
        Set<String> labels = new HashSet<String>();
        Set<String> groups = new HashSet<String>(Arrays.asList("climate", "seats", "sound", "display", "hud", "lights", "vehicle", "ev"));
        for (Object[] r : AutoSettings.USM) { is("once " + r[0], usm.add((Integer) r[0]), true); row(r, labels, groups); }
        for (int k : never) is("left out " + k, usm.contains(k), false);
        for (Object[] r : AutoSettings.EVS) row(r, labels, groups);
        for (Object[] r : AutoSettings.EVS) is("no regeneration " + r[0], Arrays.asList(30006, 10010, 30029, 10009).contains(r[0]), false);
        for (Object[] r : AutoSettings.VOLUMES) is("not a warning " + r[1], (Integer) r[0] == 0x4b8 || (Integer) r[0] == 0x4ba, false);

        AutoSettings.Item x = new AutoSettings.Item("x", "hud", "X", AutoSettings.LEVEL).range(1, 20, 1);
        is("level in", x.takes(1) && x.takes(20), true);
        is("level out", x.takes(0) || x.takes(21), false);
        x = new AutoSettings.Item("x", "hud", "X", AutoSettings.SWITCH);
        is("switch", x.takes(0) && x.takes(1) && !x.takes(2) && !x.takes(-1), true);
        x = new AutoSettings.Item("x", "hud", "X", AutoSettings.OPTIONS);
        x.option(20401, "A");
        is("option", x.takes(20401) && !x.takes(20402), true);
        System.out.println("auto settings: " + ok + " ok, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }

    static void row(Object[] r, Set<String> labels, Set<String> groups) {
        String l = (String) r[2];
        is("page of " + l, groups.contains(r[1]), true);
        is("short " + l, l.length() <= 34, true);
        is("one " + l, labels.add(l), true);
    }
}
