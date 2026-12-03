package dev.ccnc.home;

/**
 * What ccNC's call screen ({@link CallOverlay}) shows, decided from the car's hands-free call list and its surroundings.
 * Plain Java (no Android), tested off the car by ccnc-home/test/CallLogicTest.java.
 *
 * The stock call screens always run underneath, so "NONE" is always safe. Anything this class wasn't written for
 * (a second call, hold, emergency and telematics calls, CarPlay / Android Auto, the rear camera, unreadable state, a command
 * that didn't work) hands the rest of that call to the stock screens: {@link #stock} stays set until the call is over.
 */
final class CallLogic {
    static final int NONE = 0, INCOMING = 1, DIALING = 2, ACTIVE = 3;

    /** MobisBTCallInfo.MOBIS_BT_CALL_STATE_* (com.broadcom.bt.hfdevice). */
    static final int ST_ACTIVE = 2, ST_OUTGOING = 3, ST_INCOMING = 4;
    /** MobisBTCallInfo.MOBIS_BT_CALL_DIR_OUTGOING. */
    static final int DIR_OUTGOING = 0;

    /** The stock popup is added on the same event, in the same window layer: ccNC's has to come after it. */
    static final long SHOW_DELAY_MS = 500;
    /** An accepted / ended call that hasn't changed by then: the stock screen takes over. */
    static final long COMMAND_MS = 4000;

    static final int CMD_NONE = 0, CMD_ANSWER = 1, CMD_END = 2;

    static final class Call {
        int count, status, direction, tmu;
        String number = "";
    }

    static final class Env {
        boolean enabled, projectionKnown, projection, cameraKnown, camera, handsFree;
        /** The stock in-call screen is the activity in front. */
        boolean stockInCallFront;
    }

    /** Why the stock screens have this call; null while ccNC may draw. */
    String stock;
    private long since = -1, cmdAt;
    private int cmd;

    /** No call any more: the next one starts clean. */
    void reset() { stock = null; since = -1; cmd = CMD_NONE; }

    /** Hands the rest of this call to the stock screens. */
    void handOver(String why) { if (stock == null) stock = why; }

    /** A command went out; the call has {@link #COMMAND_MS} to change. */
    void sent(int command, long now) { cmd = command; cmdAt = now; }

    int update(Call c, Env e, long now) {
        if (c == null || c.count <= 0) { reset(); return NONE; }
        if (since < 0) since = now;
        String no = refuse(c, e);
        if (no != null) handOver(no);
        if (cmd == CMD_ANSWER && c.status != ST_INCOMING) cmd = CMD_NONE;
        if (cmd != CMD_NONE && now - cmdAt > COMMAND_MS) handOver("command had no effect");
        if (stock != null) return NONE;
        if (now - since < SHOW_DELAY_MS) return NONE;
        if (c.status == ST_INCOMING) return INCOMING;
        // Only over the stock in-call screen: the car's own keys and screens keep working during a call.
        if (!e.stockInCallFront) return NONE;
        return c.status == ST_OUTGOING ? DIALING : ACTIVE;
    }

    private static String refuse(Call c, Env e) {
        if (!e.enabled) return "turned off";
        if (!e.handsFree) return "hands-free not connected";
        if (!e.projectionKnown) return "CarPlay / Android Auto state unknown";
        if (e.projection) return "CarPlay / Android Auto";
        if (!e.cameraKnown) return "camera state unknown";
        if (e.camera) return "rear camera";
        if (c.count != 1) return "more than one call";
        if (c.tmu != 0) return "telematics or emergency call";
        if (c.status != ST_INCOMING && c.status != ST_OUTGOING && c.status != ST_ACTIVE) return "call state " + c.status;
        String d = digits(c.number);
        if (d.length() == 0 && c.direction == DIR_OUTGOING && c.status != ST_INCOMING) return "outgoing call without a number";
        if (emergency(d)) return "emergency number";
        return null;
    }

    static String digits(String s) {
        StringBuilder b = new StringBuilder();
        if (s != null) for (int i = 0; i < s.length(); i++) if (s.charAt(i) >= '0' && s.charAt(i) <= '9') b.append(s.charAt(i));
        return b.toString();
    }

    /** Any one to three digit number: every emergency number (911, 112, 999, 000, 110, 119...) and the other short services. */
    static boolean emergency(String digits) { return digits.length() > 0 && digits.length() <= 3; }

    /** Same phone: the last 7 to 10 digits (as many as both have); short numbers must match whole. */
    static boolean sameNumber(String a, String b) {
        String x = digits(a), y = digits(b);
        if (x.length() < 7 || y.length() < 7) return x.length() > 0 && x.equals(y);
        int n = Math.min(10, Math.min(x.length(), y.length()));
        return x.substring(x.length() - n).equals(y.substring(y.length() - n));
    }

    static String clock(long ms) {
        long s = Math.max(0, ms / 1000);
        String mm = two(s / 60 % 60) + ":" + two(s % 60);
        return s >= 3600 ? (s / 3600) + ":" + mm : mm;
    }

    private static String two(long v) { return v < 10 ? "0" + v : "" + v; }
}
