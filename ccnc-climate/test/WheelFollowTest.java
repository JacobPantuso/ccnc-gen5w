package dev.ccnc.climate;

/** Off-car test of the wheel heater following the car (WheelFollow): what counts as on and off. */
public class WheelFollowTest {
    static int n;
    static long t = 10000;   // uptime; each step a tenth of a second
    static void heard(int v) { WheelFollow.heard(v, t += 100); }
    static void pressed(boolean on) { WheelFollow.pressed(on, t += 100); }
    static void is(boolean want, String what) {
        n++;
        if (WheelFollow.on() != want) { System.out.println("FAIL " + what); System.exit(1); }
    }
    public static void main(String[] a) {
        is(false, "off at start");
        // a car that always says 0: ccNC's own presses stand
        heard(0); is(false, "first 0");
        pressed(true); is(true, "own press on");
        heard(0); is(true, "a repeated 0 doesn't undo a press");
        t += 5000; heard(0); is(true, "nor a late one, from a car that never said 1");
        pressed(false); is(false, "own press off");
        // the wheel's own button
        heard(1); is(true, "button on");
        heard(0); is(false, "button off");
        // pressed in ccNC, turned off with the button
        pressed(true); heard(1); is(true, "car agrees");
        heard(0); is(false, "then button off");
        // turned off in ccNC; the defogger repeats the old value before the car has followed
        heard(1); pressed(false); heard(1); is(false, "a repeated 1 doesn't undo a press");
        heard(0); is(false, "car agrees off");
        // an unknown value says nothing, and doesn't hide the off after it
        heard(3); is(false, "unknown value");
        heard(1); heard(3); is(true, "unknown value while on"); heard(0); is(false, "off after an unknown value");
        // a press the car ignored: its old value, repeated later, wins
        pressed(true); heard(0); is(true, "repeat right after the press");
        t += 5000; heard(0); is(false, "repeat after the car had time to follow");
        // a car slow to follow: right once it does
        pressed(true); t += 4000; heard(0); heard(1); is(true, "slow car follows");
        System.out.println("PASS " + n + " checks");
    }
}
