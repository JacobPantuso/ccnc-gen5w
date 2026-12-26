package dev.ccnc.charge;

/** The arithmetic of the green light: on or off, and whose change a report is. */
final class Glow {
    private Glow() {}

    /** The car's brightness: 1 is off, 2 to 11 are the menu's levels 1 to 10. */
    static final int OFF = 1, MIN = 2, MAX = 11;
    /**
     * Two seconds on, two off. On and off is all that shows: on the owner's Ioniq 6 the levels in between look the
     * same, and the car ignores any colour that isn't one of its own.
     */
    static final int HALF_MS = 2000;
    /** A report of a brightness sent longer ago than this isn't the answer to ours. */
    static final int ECHO_MS = 3000;

    /** The step at a time since the start: the owner's own level, or off. It starts on. */
    static int level(long ms, int own) { return ms / HALF_MS % 2 == 0 ? own : OFF; }

    /** {red, green, blue, brightness} of the car's report (R, G, B as two bytes each, high first), or null. */
    static int[] status(byte[] b) {
        if (b == null || b.length < 7) return null;
        return new int[]{two(b, 0), two(b, 2), two(b, 4), b[6] & 0xff};
    }

    private static int two(byte[] b, int i) { return (b[i] & 0xff) << 8 | b[i + 1] & 0xff; }

    /** The last report in the car's log ("SYS_SML_STATUS_M_RESP: 0x00 0xff ..."), or null. */
    static int[] logged(String log) {
        String mark = "SYS_SML_STATUS_M_RESP: ";
        int at = log == null ? -1 : log.lastIndexOf(mark);
        if (at < 0) return null;
        int end = log.indexOf('\n', at);
        String[] v = log.substring(at + mark.length(), end < 0 ? log.length() : end).trim().split("\\s+");
        byte[] b = new byte[v.length];
        try { for (int i = 0; i < v.length; i++) b[i] = (byte) Integer.decode(v[i]).intValue(); } catch (NumberFormatException e) { return null; }
        return status(b);
    }

    /**
     * sentAt: when each brightness was last sent (0 = never). True: someone else set this one. Never for off: that's
     * ours, and taking it for the owner's would leave their light off.
     */
    static boolean foreign(int brightness, long[] sentAt, long now) {
        if (brightness <= OFF || brightness >= sentAt.length) return false;
        return sentAt[brightness] == 0 || now - sentAt[brightness] > ECHO_MS;
    }
}
