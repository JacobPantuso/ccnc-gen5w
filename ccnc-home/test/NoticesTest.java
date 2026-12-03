package dev.ccnc.home;

/** Off-car test of the migration popups and the USB message (notices-test.sh). */
public final class NoticesTest {
    static int ok, bad;
    static void is(String w, Object g, Object x) { if (String.valueOf(g).equals(String.valueOf(x))) ok++; else { bad++; System.out.println("FAIL " + w + ": " + g); } }
    static String s(String rec, String told) { String[] n = NaviMigration.next(rec, told); return (n[0] == null ? "-" : n[0].substring(0, 14)) + "/" + n[1] + "/" + n[2]; }
    public static void main(String[] a) {
        is("build starts", s("building", ""), "Navigation is /started/null");
        is("still building", s("building", "started"), "-/started/null");
        is("done", NaviMigration.next("ready", "started")[0], NaviMigration.TEXT_DONE);
        is("done remembered", s("ready", "started").endsWith("//stop"), true);
        is("failed", NaviMigration.next("error", "started")[0], NaviMigration.TEXT_FAILED);
        is("no build seen, ready", s("ready", ""), "-//null");
        is("in use", s("active", ""), "-//stop");
        is("restarted", s("active", "started"), "-//stop");
        is("no record yet", s("", ""), "-//null");
        is("off", s("off", ""), "-//stop");
        is("music", UsbKind.media("Song.MP3"), true);
        is("hidden", UsbKind.media("._Song.mp3"), false);
        is("stick", UsbKind.nemesis("NEMESIS.data"), true);
        is("nemesis only", UsbKind.message(true, false), "USB Connected");
        is("both", UsbKind.message(true, true), "null");
        is("nothing", UsbKind.message(false, false), "No Supported Files");
        StoreNews n = new StoreNews(new java.util.HashSet<String>());
        n.add("a", "1", null, false); n.add("b", "2", "1", true); n.add("c", "1", "1", false);
        is("first check", n.message(), "ccNC Theme Store: 1 new theme, 1 update.");
        StoreNews m = new StoreNews(n.seen);
        m.add("a", "1", null, false); m.add("b", "2", "1", true); m.add("c", "1", null, false);
        is("same store, one uninstalled", m.message(), "null");
        m = new StoreNews(n.seen);
        m.add("a", "1", null, false); m.add("b", "3", "1", true); m.add("d", "1", null, false); m.add("e", "1", null, false);
        is("really new", m.message(), "ccNC Theme Store: 2 new themes, 1 update.");
        System.out.println("notices: " + ok + " passed, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
