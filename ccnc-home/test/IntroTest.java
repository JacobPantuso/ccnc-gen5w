package dev.ccnc.home;

/** Off-car test of Intro.decide. */
public final class IntroTest {
    static int bad;
    static void eq(Object want, Object got, String what) {
        if (want == null ? got != null : !want.equals(got)) { bad++; System.out.println("FAIL " + what + ": want " + want + ", got " + got); }
        else System.out.println("ok   " + what);
    }

    public static void main(String[] a) throws Exception {
        // decide(busy, restart, nagWaitLeft, welcomeDone, fresh, installed, seen)
        eq(Intro.RESTART, Intro.decide(false, true, 0, false, true, "2.0.9", null), "fresh install, not restarted: Restart");
        eq(Intro.NONE, Intro.decide(false, true, 5000, false, true, "2.0.9", null), "Restart waits after Later");
        eq(Intro.WELCOME, Intro.decide(false, false, 0, false, true, "2.0.9", null), "fresh install, restarted: Welcome");
        eq(Intro.NONE, Intro.decide(false, false, 0, true, true, "2.0.9", "2.0.9"), "Welcome done: nothing");
        eq(Intro.WHATS_NEW, Intro.decide(false, false, 0, false, false, "2.0.9", null), "update from a version without the screens: What's New");
        eq(Intro.WHATS_NEW, Intro.decide(false, false, 0, true, false, "2.0.10", "2.0.9"), "update: What's New");
        eq(Intro.NONE, Intro.decide(false, false, 0, true, false, "2.0.10", "2.0.10"), "What's New seen: nothing");
        eq(Intro.NONE, Intro.decide(false, false, 0, false, true, null, null), "no package version (app by hand): nothing");
        eq(Intro.RESTART, Intro.decide(false, true, 0, true, false, null, "2.0.9"), "Restart without a package version");
        eq(Intro.NONE, Intro.decide(true, true, 0, false, true, "2.0.9", null), "install running / NEMESIS will ask: nothing");
        eq(Intro.NONE, Intro.decide(true, false, 0, false, false, "2.0.8", null), "mid-update, old version: no What's New");

        // The feature cards
        eq(6, Highlights.of("2.1.2.2", true).size(), "with the drive mode popup: six cards");
        eq(6, Highlights.of("2.1.2.2", false).size(), "without it: six cards");
        eq("New Climate Screen", Highlights.of("2.1.2.2", true).get(0).title, "the climate screen first");
        boolean drive = false;
        for (Highlights h : Highlights.of("2.1.2.2", false)) drive |= h.drive;
        eq(false, drive, "without ccNC's popup: no drive mode popup");
        for (String v : new String[]{"2.1.2", "2.1.2.1", "2.1.2.20", "2.1.3", "3.0", null}) eq(0, Highlights.of(v, true).size(), "no cards for " + v);
        eq(true, dev.ccnc.common.Qr.encode(Intro.COFFEE) != null, "the coffee link fits a QR code");

        if (bad > 0) { System.out.println(bad + " failed"); System.exit(1); }
    }
}
