package dev.ccnc.automation;

/** The seatbelt triggers' rules (Belt). Run by belt-test.sh. */
public final class BeltTest {
    private static int failed, ran;

    /** Steps "v" with the car on, "v~" before it has been on long enough; expects the triggers fired, "." for none. */
    private static void check(String what, boolean on, String steps, String want) {
        Belt b = new Belt();
        b.on = on;
        StringBuilder got = new StringBuilder();
        for (String s : steps.split(" ")) {
            int a = b.step(Integer.parseInt(s.replace("~", "")), !s.endsWith("~"));
            got.append(a == Belt.NOTHING ? "." : a == 1 ? "E" : "D");
        }
        ran++;
        if (!got.toString().equals(want)) { failed++; System.out.println("FAIL " + what + ": " + got + ", not " + want); }
    }

    /** An "if" step's reading: one each half second from when the car had been on for {@code onFor} ms, "x" with it off, the last one repeated. Expects the answer and when. */
    private static void now(String what, long onFor, String readings, int want, long wantMs) {
        Belt.Now n = new Belt.Now();
        String[] v = readings.split(" ");
        int r = Belt.Now.WAIT;
        long t = 0;
        for (int i = 0; i < 200; i++, t += 500) {
            String s = v[Math.min(i, v.length - 1)];
            r = n.step(s.equals("x") ? -1 : Integer.parseInt(s), s.equals("x") ? -1 : onFor + t, 100000 + t);
            if (r != Belt.Now.WAIT) break;
        }
        ran++;
        if (r != want || t != wantMs) { failed++; System.out.println("FAIL " + what + ": " + r + " after " + t + ", not " + want + " after " + wantMs); }
    }

    public static void main(String[] args) {
        now("mid-drive, engaged", 600000, "1", 1, 0);
        now("mid-drive, not engaged", 600000, "0", 0, 0);
        now("mid-drive, one failed read", 600000, "-1 1", 1, 500);
        now("mid-drive, never read", 600000, "-1", -1, 2000);
        now("start: a 0 before the car reported", 0, "-1 -1 0 0 1", 1, 2000);
        now("start: first reading already a false 0", 0, "0 0 1", 1, 1000);
        now("start: nobody there", 0, "-1 0", 0, 2500);
        now("start: the ignition drops while cranking", 0, "0 0 -1 -1 0", 0, 4000);
        now("start: never read", 0, "-1", -1, 45000);
        now("a second condition shares the wait", 45000, "-1", -1, 2000);
        now("the car goes off during the wait", 0, "-1 -1 x", -1, 1000);
        now("the car is off", 0, "x", -1, 0);
        check("off and on, still buckled: Belt is reset by the car going off", false, "1~ 1", ".E");
        check("buckled during the drive", false, "0 0 1 1", "..E.");
        check("unbuckled", false, "0 1 0 0", ".ED.");
        check("nobody there", false, "-1 0~ 0 0", "....");
        check("buckled before the start: after Car Turned On", false, "-1 1~ 1~ 1 1", "...E.");
        check("the reading comes up as 0 first", false, "0~ 1~ 1", "..E");
        check("buckled and unbuckled before the car counts as on", false, "1~ 0~ 0", "...");
        check("switched off still buckled: not a disengage", false, "1 -1 -1", "E..");
        check("one failed read: nothing again", false, "1 -1 1", "E..");
        check("runner restarted mid-drive", true, "-2 1 1", "...");
        check("runner restarted, unbuckled meanwhile", true, "-2 0 0", ".D.");
        System.out.println(ran - failed + " of " + ran + " passed");
        if (failed > 0) System.exit(1);
    }
}
