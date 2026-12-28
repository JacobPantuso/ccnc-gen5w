package dev.ccnc.automation;

/** Retain labels for older routines. No HMG-API window command is available. */
final class Windows {
    private Windows() {}

    static final int QUARTER = 3, HALF = 4, DOWN = 5, UP = 6;
    static int cmd(int a) { return a == QUARTER || a == HALF || a == DOWN ? a : UP; }

    static void move(boolean driver, boolean passenger, int cmd) {
        throw new UnsupportedOperationException("Window control unavailable");
    }
}
