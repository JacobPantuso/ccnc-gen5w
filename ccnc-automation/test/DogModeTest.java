package dev.ccnc.automation;

/** Off-car test of DogMode.state: when routines must not run. */
public final class DogModeTest {
    static int n, bad;
    static void is(int want, String status, long up) {
        n++;
        int got = DogMode.state(status, "boot-a", up);
        if (got != want) { bad++; System.out.println("FAIL " + status + " at " + up + ": " + got + ", not " + want); }
    }
    public static void main(String[] a) {
        int off = DogMode.OFF, on = DogMode.ON, left = DogMode.LEFT;
        is(off, null, 100); is(off, "", 100); is(off, "boot-a 100", 100); is(off, "boot-a x run", 100);
        // before a restart of the head unit: the climate was left running
        for (String s : new String[]{"wait", "run 60 -", "check 60 40", "stopped 12:30", "ending The battery is low.", "failed x", "stuck"}) is(left, "boot-b 100 " + s, 100);
        for (String s : new String[]{"leave", "locking 3", "over back 60 0 0", "ending back 60 0 0"}) is(off, "boot-b 100 " + s, 100);
        for (String s : new String[]{"leave", "locking 3", "wait", "run 60 -", "check 60 40", "stopped 12:30"}) {
            is(on, "boot-a 100 " + s, 100); is(on, "boot-a 100 " + s, 130);
        }
        for (String s : new String[]{"wait", "run 60 -", "check 60 40", "stopped 12:30"}) is(left, "boot-a 100 " + s, 131);
        is(off, "boot-a 100 leave", 131); is(off, "boot-a 100 locking 3", 131);   // the climate wasn't on yet
        is(off, "boot-a 100 over back 60 0 0", 101); is(off, "boot-a 100 ending back 60 0 0", 101);
        is(off, "boot-a 100 ending Cancelled.", 101); is(off, "boot-a 100 ending The vehicle was switched on.", 101);
        is(on, "boot-a 100 ending The battery is low.", 101); is(left, "boot-a 100 ending The battery is low.", 200);
        is(left, "boot-a 100 failed The battery is low.", 9000); is(left, "boot-a 100 stuck", 9000);
        System.out.println(n + " checks, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }
}
