package dev.ccnc.home;

import java.util.ArrayList;
import java.util.List;

/** Quick Control's pages as saved: pages split by "|", widgets by ",", a widget "id" or "id:rows". */
final class QuickPages {
    private QuickPages() { }

    /** A saved widget whose app isn't installed now. */
    static final class Gone {
        /** Its page as saved, that page's place among the pages still shown, and its own place on the page. */
        final int from, page, at;
        final String item;
        /** Nothing else on its page: the page isn't shown now. */
        boolean alone;
        Gone(int from, int page, int at, String item) { this.from = from; this.page = page; this.at = at; this.item = item; }
    }

    /** The pages with the {@code gone} widgets (in saved order) back in their places. */
    static String save(List<List<String>> pages, List<Gone> gone, int max) {
        List<List<String>> l = new ArrayList<List<String>>();
        for (List<String> p : pages) l.add(new ArrayList<String>(p));
        for (Gone g : gone) if (!g.alone && !l.isEmpty()) put(l.get(Math.min(g.page, l.size() - 1)), g);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).isEmpty()) l.remove(i);
        int added = 0, last = -1;
        List<String> own = null;
        for (Gone g : gone) {
            if (!g.alone) continue;
            if (own == null || g.from != last) {
                last = g.from;
                if (l.size() < max || l.isEmpty()) { own = new ArrayList<String>(); l.add(Math.min(g.page + added++, l.size()), own); }
                else own = l.get(l.size() - 1);
            }
            own.add(g.item);
        }
        StringBuilder b = new StringBuilder();
        for (List<String> p : l) {
            if (b.length() > 0) b.append('|');
            for (int i = 0; i < p.size(); i++) b.append(i > 0 ? "," : "").append(p.get(i));
        }
        return b.toString();
    }

    private static void put(List<String> page, Gone g) { page.add(Math.min(g.at, page.size()), g.item); }
}
