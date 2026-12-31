package dev.ccnc.home;

public final class StationSeenTest {
    static int n, bad;
    static void is(String what, boolean want, boolean got) { n++; if (want != got) { bad++; System.out.println("FAIL " + what); } }

    public static void main(String[] a) {
        StationSeen s = new StationSeen();
        is("first station", true, s.changed("FM 98.3", 0));
        for (int i = 0; i < 5; i++) is("same station, new text", false, s.changed("FM 98.3", 0));
        is("HD signal found", false, s.changed("FM 98.3", 1));
        is("HD signal lost", false, s.changed("FM 98.3", 0));
        is("HD signal back", false, s.changed("FM 98.3", 1));
        is("HD2", true, s.changed("FM 98.3", 2));
        is("HD2 signal lost", false, s.changed("FM 98.3", 0));
        is("HD2 signal back", false, s.changed("FM 98.3", 2));
        is("back to HD1", true, s.changed("FM 98.3", 1));
        is("next frequency", true, s.changed("FM 99.1", 0));
        is("its HD2 found later", false, s.changed("FM 99.1", 2));
        is("AM", true, s.changed("AM 680", 0));
        is("SiriusXM", true, s.changed("Channel 36", 0));
        is("SiriusXM, new text", false, s.changed("Channel 36", 0));
        s.changed(null, 0);
        is("same station after another source", true, s.changed("Channel 36", 0));
        System.out.println((n - bad) + " of " + n + " passed");
        if (bad > 0) System.exit(1);
    }
}
