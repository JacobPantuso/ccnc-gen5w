package dev.ccnc.home;

import java.util.Random;

/** Span-aware page packing preserves the legacy layout and never crosses a page boundary. */
public final class CardLayoutTest {
    static int checks;
    static void eq(String what, int expected, int actual) {
        checks++;
        if (expected != actual) throw new AssertionError(what + ": expected " + expected + ", got " + actual);
    }
    public static void main(String[] args) {
        CardLayout empty = new CardLayout(6, new int[0]);
        eq("empty page count", 1, empty.pageCount);
        CardLayout a = new CardLayout(6, new int[]{1, 3, 2, 4, 1, 2});
        eq("three pages", 3, a.pageCount);
        eq("span left", 10 + 100, a.left(1, 640, 10, 100));
        eq("span width", 290, a.width(1, 90, 100));
        eq("right side of wide card", 1, a.at(0, 3, 6));
        eq("next wide card", 3, a.at(1, 0, 6));
        eq("gap insertion", 5, a.at(1, 5, 6));
        eq("page end", 3, a.end(0, 6));
        eq("visible subset", 2, a.end(0, 2));
        CardLayout b = new CardLayout(3, new int[]{0, 4, -2});
        eq("clamp too small", 1, b.spans[0]);
        eq("clamp too big", 3, b.spans[1]);
        eq("wide card moved to next page", 1, b.pages[1]);
        eq("following card", 2, b.pages[2]);
        Random r = new Random(4219);
        for (int cols = 3; cols <= 7; cols++) {
            int[] ones = new int[40];
            java.util.Arrays.fill(ones, 1);
            CardLayout legacy = new CardLayout(cols, ones);
            for (int i = 0; i < ones.length; i++) {
                eq("legacy page", i / cols, legacy.pages[i]);
                eq("legacy column", i % cols, legacy.starts[i]);
            }
            for (int trial = 0; trial < 200; trial++) {
                int[] spans = new int[r.nextInt(40)];
                for (int i = 0; i < spans.length; i++) spans[i] = 1 + r.nextInt(4);
                CardLayout layout = new CardLayout(cols, spans);
                int last = -1;
                for (int i = 0; i < spans.length; i++) {
                    int absolute = layout.pages[i] * cols + layout.starts[i];
                    if (absolute <= last || layout.starts[i] + layout.spans[i] > cols)
                        throw new AssertionError("overlapping or overflowing card");
                    last = absolute + layout.spans[i] - 1;
                    for (int j = layout.starts[i]; j < layout.starts[i] + layout.spans[i]; j++)
                        eq("hit test", i, layout.at(layout.pages[i], j, spans.length));
                }
            }
        }
        System.out.println("card-layout: " + checks + " checks passed");
    }
}
