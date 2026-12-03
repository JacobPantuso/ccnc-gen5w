package dev.ccnc.home;

/** Off-car test of CallLogic. See call-logic-test.sh. All numbers are made up (555-01xx). */
public final class CallLogicTest {
    static int n, bad;
    static void eq(String what, Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) { bad++; System.out.println("FAIL " + what + ": want " + want + ", got " + got); }
    }
    static CallLogic.Env env() {
        CallLogic.Env e = new CallLogic.Env();
        e.enabled = e.projectionKnown = e.cameraKnown = e.handsFree = e.stockInCallFront = true;
        return e;
    }
    static CallLogic.Call call(int status, int dir, String num) {
        CallLogic.Call c = new CallLogic.Call();
        c.count = 1; c.status = status; c.direction = dir; c.number = num;
        return c;
    }
    static final String NUM = "+1 613-555-0100";
    static CallLogic.Call ring() { return call(4, 1, NUM); }

    /** Shown, then refused at once, and still refused when the cause is gone; the next call is clean. */
    static void latches(String what, CallLogic.Call c, CallLogic.Env e) {
        CallLogic l = new CallLogic();
        l.update(ring(), env(), 0);
        eq(what + ": shown first", CallLogic.INCOMING, l.update(ring(), env(), 600));
        eq(what + ": removed", CallLogic.NONE, l.update(c, e, 700));
        eq(what + ": stays with stock", CallLogic.NONE, l.update(ring(), env(), 5000));
        l.update(null, env(), 6000);
        l.update(ring(), env(), 7000);
        eq(what + ": next call", CallLogic.INCOMING, l.update(ring(), env(), 7600));
    }

    public static void main(String[] a) {
        CallLogic l = new CallLogic();
        eq("no call", CallLogic.NONE, l.update(null, env(), 0));
        eq("before the stock popup", CallLogic.NONE, l.update(ring(), env(), 100));
        eq("incoming", CallLogic.INCOMING, l.update(ring(), env(), 600));
        l.sent(CallLogic.CMD_ANSWER, 700);
        eq("answering", CallLogic.INCOMING, l.update(ring(), env(), 900));
        eq("active", CallLogic.ACTIVE, l.update(call(2, 1, NUM), env(), 1500));
        eq("active much later", CallLogic.ACTIVE, l.update(call(2, 1, NUM), env(), 900000));
        CallLogic.Env away = env(); away.stockInCallFront = false;
        eq("another screen in front", CallLogic.NONE, l.update(call(2, 1, NUM), away, 900100));
        eq("back on the call", CallLogic.ACTIVE, l.update(call(2, 1, NUM), env(), 900200));
        l.sent(CallLogic.CMD_END, 900300);
        eq("ending", CallLogic.ACTIVE, l.update(call(2, 1, NUM), env(), 900400));
        eq("end had no effect", CallLogic.NONE, l.update(call(2, 1, NUM), env(), 904400));
        eq("over", CallLogic.NONE, l.update(new CallLogic.Call(), env(), 905000));
        eq("clean again", null, l.stock);

        l = new CallLogic(); l.update(ring(), env(), 0); l.sent(CallLogic.CMD_ANSWER, 600);
        eq("answer had no effect", CallLogic.NONE, l.update(ring(), env(), 4700));
        l = new CallLogic(); l.update(call(3, 0, NUM), env(), 0);
        eq("dialing", CallLogic.DIALING, l.update(call(3, 0, NUM), env(), 600));
        l = new CallLogic(); l.update(call(4, 1, ""), env(), 0);
        eq("withheld incoming", CallLogic.INCOMING, l.update(call(4, 1, ""), env(), 600));
        eq("withheld incoming, answered", CallLogic.ACTIVE, l.update(call(2, 1, ""), env(), 700));
        l = new CallLogic(); l.update(ring(), env(), 0); l.handOver("command failed");
        eq("command failed", CallLogic.NONE, l.update(ring(), env(), 600));

        CallLogic.Env e;
        e = env(); e.enabled = false; latches("turned off", ring(), e);
        e = env(); e.handsFree = false; latches("hands-free gone", ring(), e);
        e = env(); e.projection = true; latches("CarPlay", ring(), e);
        e = env(); e.projectionKnown = false; latches("projection unknown", ring(), e);
        e = env(); e.camera = true; latches("camera", ring(), e);
        e = env(); e.cameraKnown = false; latches("camera unknown", ring(), e);
        CallLogic.Call c = ring(); c.count = 2; latches("second call", c, env());
        c = ring(); c.tmu = 1; latches("SOS", c, env());
        for (int s : new int[]{-1, 0, 1, 5, 6, 7, 99}) latches("state " + s, call(s, 1, NUM), env());
        latches("911", call(3, 0, "911"), env());
        latches("112", call(2, 0, "112"), env());
        latches("outgoing without a number", call(3, 0, ""), env());

        eq("same", true, CallLogic.sameNumber("+1 613-555-0100", "6135550100"));
        eq("other area code", false, CallLogic.sameNumber("4165550100", "6135550100"));
        eq("local form", true, CallLogic.sameNumber("555-0100", "6135550100"));
        eq("short", false, CallLogic.sameNumber("0100", "6135550100"));
        eq("empty", false, CallLogic.sameNumber("", ""));
        eq("clock", "01:05", CallLogic.clock(65000));
        eq("clock h", "1:00:01", CallLogic.clock(3601000));
        System.out.println("call logic: " + (n - bad) + " passed, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }
}
