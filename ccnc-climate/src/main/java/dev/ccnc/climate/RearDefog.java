package dev.ccnc.climate;

/**
 * The rear window defogger, on or off. It is set through the voice command's call (IVRService.set_RrDefogger_Cmd_AVN,
 * 1 on / 0 off, {@link Usm#setRear}) and the car says what it is in the message {@link WheelFollow} listens to
 * (BCMService's mDefoggerState: -1 until the car has said, then 1 or 0). What the car says counts; a press only until
 * the car had time to follow, so one it ignores (not in READY) goes back. On a car that never says, the last press
 * stands, an "on" for as long as a defogger runs before the car ends it. No Android here (test/rear-defog-test.sh).
 */
final class RearDefog {
    private RearDefog() { }

    /** How long after a press the car may still have the old value. */
    static final long SETTLE_MS = 3000;
    /** About when cars turn the defogger off by themselves: after this a press nobody confirmed isn't shown as on. */
    static final long RUNS_MS = 20 * 60000;

    private static int car = -1;
    private static boolean pressed;
    private static long pressedAt = -1;

    /** A value from the car; anything but 1 or 0 says nothing. */
    static synchronized void heard(int v) {
        if (v != 0 && v != 1) return;
        car = v;
        if (pressedAt >= 0 && pressed == (v == 1)) pressedAt = -1;   // the car has it: follow the car again
    }

    /** ccNC turned it on or off. {@code ms}: uptime, as below. */
    static synchronized void pressed(boolean on, long ms) { pressed = on; pressedAt = ms; }

    static synchronized boolean on(long ms) {
        if (pressedAt >= 0 && ms - pressedAt < (car >= 0 ? SETTLE_MS : RUNS_MS)) return pressed;
        return car == 1;
    }

    /** What the car itself says: 1, 0, or -1 for a car that hasn't said. */
    static synchronized int car() { return car; }

    /** Whether {@link #on} is something the car or a press said. */
    static synchronized boolean known() { return car >= 0 || pressedAt >= 0; }
}
