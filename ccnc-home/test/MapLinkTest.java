package dev.ccnc.home;

public final class MapLinkTest {
    static int n, bad;
    static void ok(String what, boolean v) { n++; if (!v) { bad++; System.out.println("FAIL " + what); } }

    public static void main(String[] a) {
        MapLink l = new MapLink();
        Object one = new Object(), two = new Object();
        ok("nobody yet", !l.usable() && l.sink() == null);
        ok("another version isn't taken", !l.offer(2, one) && !l.usable());
        ok("no renderer isn't taken", !l.offer(1, null));
        ok("offer", l.offer(1, one) && l.usable() && !l.visible());
        ok("nothing out: no state counts", !l.state(0, MapLink.VISIBLE) && !l.visible());
        int g1 = l.attach();
        ok("attached isn't visible", !l.visible());
        ok("waiting", l.state(g1, MapLink.WAITING) && !l.visible());
        ok("visible", l.state(g1, MapLink.VISIBLE) && l.visible());
        ok("hidden", l.state(g1, MapLink.HIDDEN) && !l.visible() && l.usable());
        l.detach();
        int g2 = l.attach();
        ok("newer generation", g2 > g1);
        ok("a late visible for the old surface", !l.state(g1, MapLink.VISIBLE) && !l.visible());
        ok("a late refusal for the old surface", !l.state(g1, MapLink.DENIED) && l.usable());
        ok("unknown result", !l.state(g2, 9) && !l.state(g2, -1));
        ok("visible again", l.state(g2, MapLink.VISIBLE) && l.visible());
        l.detach();
        ok("taken back: not visible", !l.visible() && !l.state(g2, MapLink.VISIBLE) && !l.visible());
        int g3 = l.attach();
        l.state(g3, MapLink.VISIBLE);
        ok("a new renderer ends the old one's picture", l.offer(1, two) && !l.visible() && !l.state(g3, MapLink.VISIBLE));
        ok("the old one's death doesn't touch the new one", !l.lost(one) && l.sink() == two);
        for (int r : new int[]{MapLink.BUSY, MapLink.DENIED, MapLink.FAILED}) {
            l.offer(1, two);
            ok("turned down " + r, l.state(l.attach(), r) && !l.usable() && !l.visible());
        }
        ok("usable after a new offer", l.offer(1, two) && l.usable());
        ok("gone", l.lost(two) && !l.usable() && l.sink() == null);
        ok("system caller", MapLink.trusted(1000, false) && !MapLink.trusted(10050, false) && !MapLink.trusted(0, false) && !MapLink.trusted(2000, false));
        System.out.println(bad == 0 ? "PASS " + n + " map link checks" : bad + " of " + n + " failed");
        if (bad > 0) System.exit(1);
    }
}
