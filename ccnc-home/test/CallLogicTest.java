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

    /** Not before it's known / while it lasts, but it doesn't cost the call. */
    static void waits(String what, CallLogic.Call c, CallLogic.Env e) {
        CallLogic l = new CallLogic();
        eq(what + ": waits", CallLogic.NONE, l.update(c, e, 0));
        eq(what + ": then shown", CallLogic.INCOMING, l.update(ring(), env(), 600));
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
        e = env(); e.handsFree = false; latches("hands-free gone", ring(), e); waits("hands-free gone", ring(), e);
        e = env(); e.projection = true; latches("CarPlay", ring(), e);
        e = env(); e.projectionKnown = false; latches("projection unknown", ring(), e); waits("projection unknown", ring(), e);
        e = env(); e.camera = true; waits("camera", ring(), e);
        l = new CallLogic(); l.update(ring(), env(), 0); l.update(ring(), env(), 600);
        eq("reversing while it rings", CallLogic.NONE, l.update(ring(), e, 700));
        eq("back after reversing", CallLogic.INCOMING, l.update(ring(), env(), 9000));
        l.update(ring(), e, 9100);
        eq("ends while reversing", CallLogic.NONE, l.update(null, null, 9200));
        e = env(); e.cameraKnown = false; latches("camera unknown", ring(), e); waits("camera unknown", ring(), e);
        CallLogic.Call c = ring(); c.count = 2; latches("second call", c, env());
        c = ring(); c.tmu = 1; latches("SOS", c, env());
        for (int s : new int[]{-1, 1, 5, 6, 7, 99}) latches("state " + s, call(s, 1, NUM), env());
        latches("911", call(3, 0, "911"), env());
        latches("112", call(2, 0, "112"), env());
        latches("outgoing without a number", call(3, 0, ""), env());
        waits("outgoing, number not there yet", call(3, 0, ""), env());

        // with the callpopup patch: at once
        e = env(); e.popupUnder = true;
        l = new CallLogic(); eq("patched: at once", CallLogic.INCOMING, l.update(ring(), e, 0));
        // answered: stays up while the stock screen opens, then only over it
        CallLogic.Env shut = env(); shut.popupUnder = true; shut.stockInCallFront = false;
        l = new CallLogic(); l.update(ring(), shut, 0);
        eq("answered, stock screen opening", CallLogic.ACTIVE, l.update(call(2, 1, NUM), shut, 1000));
        eq("still opening", CallLogic.ACTIVE, l.update(call(2, 1, NUM), shut, 3900));
        eq("open", CallLogic.ACTIVE, l.update(call(2, 1, NUM), e, 3950));
        eq("left it", CallLogic.NONE, l.update(call(2, 1, NUM), shut, 4000));
        eq("ended elsewhere: nothing", CallLogic.NONE, l.update(null, shut, 5000));
        l = new CallLogic(); l.update(ring(), shut, 0); l.update(call(2, 1, NUM), shut, 1000);
        eq("the stock screen never opened", CallLogic.NONE, l.update(call(2, 1, NUM), shut, 4000));
        eq("opened later", CallLogic.ACTIVE, l.update(call(2, 1, NUM), e, 9000));
        l = new CallLogic(); eq("dialled: at once", CallLogic.DIALING, l.update(call(3, 0, NUM), shut, 0));
        eq("answered there", CallLogic.ACTIVE, l.update(call(2, 0, NUM), shut, 2000));
        l = new CallLogic(); eq("phone came with a call, other screen", CallLogic.NONE, l.update(call(2, 1, NUM), shut, 0));
        // the end
        l = new CallLogic(); l.update(ring(), shut, 0);
        eq("declined", CallLogic.ENDED, l.update(null, shut, 1000));
        eq("stock popup closing", CallLogic.ENDED, l.update(null, shut, 2400));
        eq("gone", CallLogic.NONE, l.update(null, shut, 2500));
        eq("stays gone", false, l.showing());
        l.update(ring(), shut, 3000);
        eq("listed without a state: not the end yet", CallLogic.INCOMING, l.update(call(0, 1, NUM), shut, 3050));
        eq("off the list: the end", CallLogic.ENDED, l.update(null, shut, 3100));
        eq("rings again meanwhile", CallLogic.INCOMING, l.update(ring(), shut, 3200));
        l.update(call(2, 1, NUM), e, 5000);
        eq("hung up", CallLogic.ENDED, l.update(null, e, 6000));
        eq("stock screen still there", CallLogic.ENDED, l.update(null, e, 9900));
        eq("not for ever", CallLogic.NONE, l.update(null, e, 10000));
        l.update(ring(), shut, 20000); l.handOver("closed by the driver"); l.update(ring(), shut, 20100);
        eq("stock had it: no end screen", CallLogic.NONE, l.update(null, shut, 20200));
        l.update(ring(), shut, 30000); l.update(null, shut, 30100); l.handOver("drawing");
        eq("end screen failed", CallLogic.NONE, l.update(null, shut, 30200));
        eq("next call is clean", CallLogic.INCOMING, l.update(ring(), shut, 40000));

        eq("same", true, CallLogic.sameNumber("+1 613-555-0100", "6135550100"));
        eq("other area code", false, CallLogic.sameNumber("4165550100", "6135550100"));
        eq("local form", true, CallLogic.sameNumber("555-0100", "6135550100"));
        eq("short", false, CallLogic.sameNumber("0100", "6135550100"));
        eq("empty", false, CallLogic.sameNumber("", ""));
        l = new CallLogic(); l.update(ring(), env(), 0); l.update(ring(), env(), 600); l.update(call(2, 1, NUM), env(), 700);
        eq("between two states", CallLogic.ACTIVE, l.update(call(0, 1, NUM), env(), 800));
        eq("and on", CallLogic.ACTIVE, l.update(call(2, 1, NUM), env(), 900));
        l.update(call(0, 0, ""), env(), 950);
        eq("between, with nothing else filled in", CallLogic.ACTIVE, l.update(call(2, 1, NUM), env(), 980));
        l.handOver("closed"); l.update(call(0, 1, NUM), env(), 1000);
        eq("closed by the driver: stays closed", CallLogic.NONE, l.update(call(2, 1, NUM), env(), 1100));
        CallLogic.Env sos = env(); sos.sos = true;
        latches("SOS", ring(), sos);
        l = new CallLogic(); l.update(ring(), env(), 0); l.update(ring(), env(), 600);
        eq("no Call Ended over SOS", CallLogic.NONE, l.update(null, sos, 700));
        eq("initials", "AE", CallLogic.initials("Alex van Example"));
        eq("one name", "M", CallLogic.initials("mom"));
        eq("Korean", "우", CallLogic.initials("우리집"));
        eq("a number", "", CallLogic.initials("555-0100"));
        eq("no name", "", CallLogic.initials(""));
        eq("symbol first", "B", CallLogic.initials("* Bob"));
        eq("clock", "01:05", CallLogic.clock(65000));
        eq("clock h", "1:00:01", CallLogic.clock(3601000));
        System.out.println("call logic: " + (n - bad) + " passed, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }
}
