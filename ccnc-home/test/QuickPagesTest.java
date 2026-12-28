package dev.ccnc.home;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Quick Control keeps the place of a widget whose app is away. */
public final class QuickPagesTest {
    private static int bad, n;

    private static void is(String what, String got, String want) {
        n++;
        if (!got.equals(want)) { bad++; System.out.println("FAIL " + what + ": " + got + " instead of " + want); }
    }

    private static List<List<String>> pages(String... p) {
        List<List<String>> l = new ArrayList<List<String>>();
        for (String s : p) l.add(s.isEmpty() ? new ArrayList<String>() : new ArrayList<String>(Arrays.asList(s.split(","))));
        return l;
    }

    private static QuickPages.Gone g(int from, int page, int at, String item, boolean alone) {
        QuickPages.Gone g = new QuickPages.Gone(from, page, at, item);
        g.alone = alone;
        return g;
    }

    private static List<QuickPages.Gone> none() { return new ArrayList<QuickPages.Gone>(); }

    public static void main(String[] a) {
        is("nothing away", QuickPages.save(pages("a,b:1", "", "c"), none(), 4), "a,b:1|c");
        is("nothing at all", QuickPages.save(pages(""), none(), 4), "");
        is("middle, with its size", QuickPages.save(pages("a,b", "c"), Arrays.asList(g(0, 0, 1, "ext/p/x:1", false)), 4), "a,ext/p/x:1,b|c");
        is("two on a page", QuickPages.save(pages("a"), Arrays.asList(g(0, 0, 0, "ext/p/x", false), g(0, 0, 2, "ext/p/y", false)), 4), "ext/p/x,a,ext/p/y");
        is("others removed", QuickPages.save(pages("", "c"), Arrays.asList(g(0, 0, 3, "ext/p/x", false)), 4), "ext/p/x|c");
        is("page removed", QuickPages.save(pages("a"), Arrays.asList(g(1, 1, 0, "ext/p/x", false)), 4), "ext/p/x,a");
        is("own page", QuickPages.save(pages("a", "c"), Arrays.asList(g(1, 1, 0, "ext/p/x", true), g(1, 1, 1, "ext/p/y", true)), 4), "a|ext/p/x,ext/p/y|c");
        is("two own pages", QuickPages.save(pages("a", "c"), Arrays.asList(g(1, 1, 0, "ext/p/x", true), g(2, 1, 0, "ext/p/y", true)), 4), "a|ext/p/x|ext/p/y|c");
        is("no room for a page", QuickPages.save(pages("a", "b", "c", "d"), Arrays.asList(g(1, 1, 0, "ext/p/x", true)), 4), "a|b|c|d,ext/p/x");
        is("only one left", QuickPages.save(pages(""), Arrays.asList(g(0, 0, 0, "ext/p/x", true)), 4), "ext/p/x");
        System.out.println(bad == 0 ? "quick-pages: " + n + " ok" : "quick-pages: FAILED");
        if (bad > 0) System.exit(1);
    }
}
