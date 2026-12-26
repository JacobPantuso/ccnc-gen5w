package dev.ccnc.home;

/**
 * What ccNC's call screen ({@link CallOverlay}) shows, decided from the car's hands-free call list and its surroundings.
 * Plain Java (no Android), tested off the car by ccnc-home/test/CallLogicTest.java.
 *
 * The stock call screens always run underneath, so "NONE" is always safe. Anything this class wasn't written for
 * (a second call, hold, emergency and telematics calls, CarPlay / Android Auto, state that can't be read any more, a command
 * that didn't work) hands the rest of that call to the stock screens: {@link #stock} stays set until the call is over.
 */
final class CallLogic {
    /** ENDED: the call is over, and the stock screens are still closing underneath. */
    static final int NONE = 0, INCOMING = 1, DIALING = 2, ACTIVE = 3, ENDED = 4;

    /** MobisBTCallInfo.MOBIS_BT_CALL_STATE_* (com.broadcom.bt.hfdevice). */
    static final int ST_NOCALL = 0, ST_ACTIVE = 2, ST_OUTGOING = 3, ST_INCOMING = 4;
    /** MobisBTCallInfo.MOBIS_BT_CALL_DIR_OUTGOING. */
    static final int DIR_OUTGOING = 0;

    /** Without the callpopup patch the stock popup is added on the same event, in the same window layer: ccNC's has to come after it. */
    static final long SHOW_DELAY_MS = 500;
    /** An accepted / ended call that hasn't changed by then: the stock screen takes over. */
    static final long COMMAND_MS = 4000;
    /** Dialled or answered: the stock in-call screen has this long to open under ccNC's. */
    static final long OPEN_MS = 3000;
    /** After the call: the stock popup goes 1.2 s after a declined call (car, 2026-12-06), and its in-call screen closes by itself. */
    static final long END_MS = 1500, END_MAX_MS = 4000;

    static final int CMD_NONE = 0, CMD_ANSWER = 1, CMD_END = 2;

    static final class Call {
        int count, status, direction, tmu;
        String number = "";
    }

    static final class Env {
        boolean enabled, projectionKnown, projection, cameraKnown, camera, handsFree;
        /** The stock in-call screen is the activity in front. */
        boolean stockInCallFront;
        /** The callpopup patch is in: the stock popup is always under ccNC's window. */
        boolean popupUnder;
        /** An SOS call is on (the car's own, not a Bluetooth one): its screens come first. */
        boolean sos;
    }

    /** Why the stock screens have this call; null while ccNC may draw. */
    String stock;
    /** Why ccNC isn't drawing right now, though it may later in this call; null when it is. */
    String waiting;
    private long since = -1, cmdAt, openAt = -1, endAt;
    private int cmd, last = NONE, lastStatus = -1;
    private boolean drawn, seen;

    /** No call any more: the next one starts clean. */
    void reset() { newCall(); last = NONE; }

    private void newCall() { stock = null; waiting = null; since = -1; openAt = -1; cmd = CMD_NONE; lastStatus = -1; drawn = false; seen = false; }

    /** Hands the rest of this call to the stock screens. */
    void handOver(String why) { if (stock == null) stock = why; }

    /** ccNC's window was asked for at the last update. */
    boolean showing() { return last != NONE; }

    /** A command went out; the call has {@link #COMMAND_MS} to change. */
    void sent(int command, long now) { cmd = command; cmdAt = now; }

    /** @param e with no call, only read while {@link #showing}; null = take the window away. */
    int update(Call c, Env e, long now) {
        last = c == null || c.count <= 0 ? over(e, now) : during(c, e, now);
        if (last != NONE) drawn = true;
        return last;
    }

    /** Stays up until the stock popup or in-call screen under it is gone, so neither shows for a moment. */
    private int over(Env e, long now) {
        if (last == NONE || stock != null || e == null || e.camera || e.projection || e.sos) { reset(); return NONE; }
        if (last != ENDED) endAt = now;
        newCall();
        long t = now - endAt;
        if (t < END_MS || e.stockInCallFront && t < END_MAX_MS) return ENDED;
        reset();
        return NONE;
    }

    private int during(Call c, Env e, long now) {
        if (since < 0) since = now;
        // Listed, but without a state: between two states. What was there stays until the car says which, or drops the call.
        boolean between = c.status == ST_NOCALL;
        int before = lastStatus;
        if (!between) lastStatus = c.status;
        waiting = null;
        String no = refuse(c, e);
        if (no != null) handOver(no);
        if (cmd == CMD_ANSWER && c.status != ST_INCOMING && !between) cmd = CMD_NONE;
        if (cmd != CMD_NONE && now - cmdAt > COMMAND_MS) handOver("command had no effect");
        if (stock != null) return NONE;
        // Can't tell yet (a call's first event can come early): stock shows meanwhile. Lost after ccNC drew: stock keeps the call.
        waiting = unsure(c, e);
        if (waiting != null) { if (drawn) handOver(waiting); return NONE; }
        // Reversing: the camera has the screen, ccNC's comes back after it.
        if (e.camera) { waiting = "rear camera"; return NONE; }
        if (between) return last == ENDED ? NONE : last;
        if (c.status == ST_INCOMING) return !e.popupUnder && now - since < SHOW_DELAY_MS ? NONE : INCOMING;
        // Only over the stock in-call screen, or while it opens: the car's own keys and screens keep working during a call.
        if (openAt < 0) openAt = c.status == ST_OUTGOING || before == ST_INCOMING ? now : now - OPEN_MS;
        if (e.stockInCallFront) seen = true;
        else if (seen || now - openAt >= OPEN_MS) { waiting = "another screen in front"; return NONE; }
        return c.status == ST_OUTGOING ? DIALING : ACTIVE;
    }

    private static String refuse(Call c, Env e) {
        if (!e.enabled) return "turned off";
        if (e.sos) return "SOS call";
        if (e.projection) return "CarPlay / Android Auto";
        if (c.count != 1) return "more than one call";
        if (c.tmu != 0) return "telematics or emergency call";
        if (c.status != ST_INCOMING && c.status != ST_OUTGOING && c.status != ST_ACTIVE && c.status != ST_NOCALL) return "call state " + c.status;
        if (emergency(digits(c.number))) return "emergency number";
        return null;
    }

    private static String unsure(Call c, Env e) {
        if (!e.handsFree) return "hands-free not connected";
        if (!e.projectionKnown) return "CarPlay / Android Auto state unknown";
        if (!e.cameraKnown) return "camera state unknown";
        if (digits(c.number).length() == 0 && c.direction == DIR_OUTGOING && c.status != ST_INCOMING && c.status != ST_NOCALL) return "outgoing call without a number";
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

    /** One or two letters for a contact's circle; "" when the name has none to offer (a number, a symbol). */
    static String initials(String name) {
        String[] w = name.trim().split("\\s+");
        String a = letter(w[0]), b = w.length > 1 ? letter(w[w.length - 1]) : "";
        return a.length() == 0 ? b : a + b;
    }

    private static String letter(String w) {
        if (w.length() == 0) return "";
        int c = w.codePointAt(0);
        return Character.isLetter(c) ? new String(Character.toChars(Character.toUpperCase(c))) : "";
    }
}
