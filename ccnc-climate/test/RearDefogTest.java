package dev.ccnc.climate;

/** Off-car test of what the rear defogger's button shows (RearDefog). */
public class RearDefogTest {
    static int n;
    static void is(boolean want, long ms, String what) {
        n++;
        if (RearDefog.on(ms) != want) { System.out.println("FAIL " + what); System.exit(1); }
    }
    public static void main(String[] a) {
        // a car that never says: the last press stands, an "on" until the car would have ended it
        RearDefog.heard(-1); is(false, 0, "off at start");
        if (RearDefog.known()) { System.out.println("FAIL known before anything was said"); System.exit(1); }
        RearDefog.pressed(true, 1000); is(true, 60000, "own press on");
        is(false, 1000 + RearDefog.RUNS_MS, "ended by itself");
        RearDefog.pressed(false, 2000000); is(false, 2001000, "own press off");
        // a car that says: its value counts
        RearDefog.heard(0); is(false, 2002000, "car says off");
        RearDefog.heard(1); is(true, 2003000, "the car's own button");
        RearDefog.heard(0); is(false, 2004000, "ended by the car");
        RearDefog.pressed(true, 3000000); is(true, 3000100, "pressed, not confirmed yet");
        RearDefog.heard(0); is(true, 3000200, "the old value repeated right after the press");
        is(false, 3000000 + RearDefog.SETTLE_MS, "a press the car ignored goes back");
        RearDefog.pressed(true, 4000000); RearDefog.heard(1); RearDefog.heard(0); is(false, 4000500, "confirmed, then off at once");
        RearDefog.heard(1); RearDefog.heard(7); is(true, 5000000, "an unknown value says nothing");
        System.out.println("PASS " + n + " checks");
    }
}
