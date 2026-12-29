package dev.ccnc.home;

import java.util.Arrays;

public final class SlotsTest {
    static int n, bad;
    static void eq(String what, Object want, Object got) { n++; if (!want.equals(got)) { bad++; System.out.println("FAIL " + what + ": wanted " + want + ", got " + got); } }

    public static void main(String[] a) {
        Slots s = new Slots(new int[]{1, 1, 1, 1, 1, 1, 1}, 6);
        for (int i = 0; i < 7; i++) eq("plain cell " + i, i, s.cell(i));
        eq("plain pages", 2, s.pages(7)); eq("one page", 1, s.pages(6)); eq("no cards", 1, s.pages(0));
        eq("empty list", 1, new Slots(new int[0], 6).pages(0));

        s = new Slots(new int[]{2, 2, 1, 2, 1}, 6);   // 0-1, 2-3, 4, (5 empty) 6-7, 8
        eq("wide after a gap", 6, s.cell(3)); eq("its page", 1, s.page(3)); eq("its column", 0, s.column(3)); eq("after it", 8, s.cell(4));
        eq("second half of a wide card", 0, s.at(1)); eq("gap", -1, s.at(5)); eq("behind the gap", 3, s.next(5)); eq("past the end", -1, s.at(9));
        eq("nothing after the end", 5, s.next(9)); eq("pages", 2, s.pages(5)); eq("pages of the first three", 1, s.pages(3));
        eq("middle of a wide card", 3f, s.middle(1));

        eq("wider than a page", 3, new Slots(new int[]{5, 1}, 3).cell(1));
        eq("moved right", "[1, 1, 2, 3]", Arrays.toString(Slots.moved(new int[]{2, 1, 1, 3}, 0, 2)));
        eq("moved left", "[3, 2, 1, 1]", Arrays.toString(Slots.moved(new int[]{2, 1, 1, 3}, 3, 0)));
        eq("not moved", "[2, 1]", Arrays.toString(Slots.moved(new int[]{2, 1}, 1, 1)));

        // no card ever crosses a page or shares a cell, whatever the order
        java.util.Random r = new java.util.Random(1);
        for (int t = 0; t < 2000; t++) {
            int per = 3 + r.nextInt(5);
            int[] span = new int[1 + r.nextInt(20)];
            for (int i = 0; i < span.length; i++) span[i] = 1 + r.nextInt(2);
            s = new Slots(span, per);
            int end = 0;
            boolean ok = true;
            for (int i = 0; i < span.length; i++) {
                ok &= s.cell(i) >= end && s.cell(i) - end < 2 && s.column(i) + span[i] <= per && s.at(s.cell(i)) == i;
                end = s.cell(i) + span[i];
            }
            if (!ok) eq("layout of " + Arrays.toString(span) + " by " + per, true, false);
        }
        n++;
        System.out.println(bad == 0 ? "PASS " + n + " slot checks" : bad + " of " + n + " failed");
        if (bad > 0) System.exit(1);
    }
}
