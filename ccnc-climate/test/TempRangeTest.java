package dev.ccnc.climate;

import dev.ccnc.common.TempRange;

/** Off-car test of TempRange. See temp-range-test.sh. */
public final class TempRangeTest {
    static int n, bad;
    static void eq(String what, Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) { bad++; System.out.println("FAIL " + what + ": want " + want + ", got " + got); }
    }
    static float f(int fahrenheit) { return (fahrenheit - 32f) * 5f / 9f; }
    static final boolean C = true, F = false;

    /** Steps down from `start` until it stops moving; the texts shown on the way. */
    static String walk(TempRange r, float startC, boolean c, int dir) {
        StringBuilder sb = new StringBuilder(r.text(startC, c));
        float v = startC;
        for (int i = 0; i < 100; i++) {
            float nv = r.next(v, c, dir);
            if (r.same(nv, v, c)) break;
            v = nv;
            sb.append(' ').append(r.text(v, c));
        }
        return sb.toString();
    }

    public static void main(String[] a) {
        // Which range: the stock order (new range, EV, region), SAFE when an answer it needs is missing (a new-range car with no EV answer gets NEW).
        eq("new range", TempRange.NEW, TempRange.pick(1, 0, 0));
        eq("new range on an EV", TempRange.NEW_EV, TempRange.pick(1, 1, 1));
        eq("new range, EV not answered", TempRange.NEW, TempRange.pick(1, -1, 0));
        TempRange ev = TempRange.NEW_EV;
        // The owner's Ioniq 6: stock shows the ends as numbers, never LO or HI.
        eq("EV new range C down stops at 17", "18.0 17.5 17.0", walk(ev, 18f, C, -1));
        eq("EV new range C up stops at 27", "26.0 26.5 27.0", walk(ev, 26f, C, 1));
        eq("EV new range F down stops at 62", "64 63 62", walk(ev, f(64), F, -1));
        eq("EV new range F up stops at 82", "80 81 82", walk(ev, f(80), F, 1));
        eq("EV reading past the end shows the end", "17.0", ev.text(16.5f, C));
        eq("EV reading past the top shows the end", "82", ev.text(f(83), F));
        eq("EV", TempRange.EV, TempRange.pick(0, 1, 0));
        eq("EU", TempRange.EU, TempRange.pick(0, 0, 1));
        eq("other", TempRange.OTHER, TempRange.pick(0, 0, 0));
        eq("range not answered", TempRange.SAFE, TempRange.pick(-1, 0, 0));
        eq("EV not answered", TempRange.SAFE, TempRange.pick(0, -1, 0));
        eq("region not answered", TempRange.SAFE, TempRange.pick(0, 0, -1));

        TempRange r = TempRange.NEW;
        // The report: 62 F is the lowest, one step down is LO, never 61 or 60.
        eq("F down to LO", "64 63 62 LO", walk(r, f(64), F, -1));
        eq("F up to HI", "80 81 82 HI", walk(r, f(80), F, 1));
        eq("F up from LO", "62", r.text(r.next(f(61), F, 1), F));
        eq("F LO stays LO", "LO", r.text(r.next(r.next(f(62), F, -1), F, -1), F));
        eq("C down to LO", "18.0 17.5 17.0 LO", walk(r, 18f, C, -1));
        eq("C up to HI", "26.0 26.5 27.0 HI", walk(r, 26f, C, 1));
        eq("C up from LO", "17.0", r.text(r.next(16.5f, C, 1), C));

        // Readings: whatever number the car uses below the range is LO (stock isLowTemperature: below the minimum).
        eq("61 F reading", "LO", r.text(f(61), F));
        eq("60 F reading", "LO", r.text(f(60), F));
        eq("0 F reading", "LO", r.text(f(0), F));
        eq("83 F reading", "HI", r.text(f(83), F));
        eq("62 F reading", "62", r.text(f(62), F));
        eq("16.5 C reading", "LO", r.text(16.5f, C));
        eq("27.5 C reading", "HI", r.text(27.5f, C));
        eq("21.5 C reading", "21.5", r.text(21.5f, C));
        eq("float noise", "70", r.text(f(70) + 0.001f, F));

        // Requests: counted between LO and HI, so a far-off LO number is one step from the lowest setpoint.
        eq("LO(0 F) to 62", 1, r.steps(f(0), f(62), F));
        eq("62 to LO", -1, r.steps(f(62), r.next(f(62), F, -1), F));
        eq("LO to LO", 0, r.steps(f(0), f(61), F));
        eq("70 to 68", -2, r.steps(f(70), f(68), F));
        eq("C 21 to 22", 2, r.steps(21f, 22f, C));
        eq("C HI(32) to 27", -1, r.steps(32f, 27f, C));
        eq("moved 70 F down 2", "68", r.text(r.moved(f(70), -2, F), F));
        eq("moved past LO", "LO", r.text(r.moved(f(63), -5, F), F));

        // The echo of a tap to LO confirms it, whatever number the car used.
        eq("LO echo is the same", true, r.same(r.next(f(62), F, -1), f(0), F));
        eq("62 is not LO", false, r.same(f(62), f(61), F));

        // Other ranges keep the stock ends.
        eq("EU F", "60 59 LO", walk(TempRange.EU, f(60), F, -1));
        eq("EU C", "16.0 15.5 LO", walk(TempRange.EU, 16f, C, -1));
        eq("other F top", "88 89 HI", walk(TempRange.OTHER, f(88), F, 1));
        eq("EV C (ccNC's earlier range)", "16.5 16.0 LO", walk(TempRange.EV, 16.5f, C, -1));
        eq("EV F", "63 62 LO", walk(TempRange.EV, f(63), F, -1));
        // Unanswered: inside every range, so on an "other" car (63-89 F, 17.5-31.5 C) 62 F / 17 C is LO, never offered.
        eq("safe F", "64 63 LO", walk(TempRange.SAFE, f(64), F, -1));
        eq("safe C", "18.0 17.5 LO", walk(TempRange.SAFE, 18f, C, -1));
        eq("safe F top", "81 82 HI", walk(TempRange.SAFE, f(81), F, 1));
        for (TempRange x : new TempRange[] {TempRange.NEW, TempRange.NEW_EV, TempRange.EU, TempRange.OTHER, TempRange.EV}) {
            eq("safe inside " + x.name + " C", true, TempRange.SAFE.minC >= x.minC && TempRange.SAFE.maxC <= x.maxC);
            eq("safe inside " + x.name + " F", true, TempRange.SAFE.minF >= x.minF && TempRange.SAFE.maxF <= x.maxF);
        }
        // Off the car (no HKMC classes) the EV and region checks say "can't tell".
        eq("isEv off car", -1, TempRange.isEv());
        eq("isEu off car", -1, TempRange.isEu());

        System.out.println(bad == 0 ? "PASS " + n + " checks" : bad + " of " + n + " checks failed");
        if (bad != 0) System.exit(1);
    }
}
