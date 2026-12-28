package dev.ccnc.common;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Off-car: extension keys, the cleaning of other apps' texts, item checks and the time limit on calls. */
public class ExtensionsTest {
    static int ok, bad;
    static void is(String what, Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) ok++; else { bad++; System.out.println("FAIL " + what + ": " + got + ", want " + want); }
    }
    static Extensions.Item action(int kind) { Extensions.Item x = new Extensions.Item(); x.type = "action"; x.id = "a"; x.label = "A"; x.kind = kind; return x; }

    public static void main(String[] a) throws Exception {
        String k = Extensions.key("com.example.garage", "door");
        is("key", k, "ext/com.example.garage/door");
        is("package", Extensions.parse(k)[0], "com.example.garage");
        is("id", Extensions.parse(k)[1], "door");
        // Quick Control saves "id:rows,id|id", Home "key|key;..." : none of these may be in a key
        for (String s : new String[]{"a:1", "a,b", "a|b", "a;b", "a/b", "", "a b", "a\n", "x23456789012345678901234567890123456789012"})
            is("bad id \"" + s + "\"", Extensions.is(Extensions.key("com.x", s)), false);
        for (String s : new String[]{null, "", "ext/", "ext/com.x", "ext//a", "media", "app:ext/com.x/a", "ext/com:x/a"}) is("not a key " + s, Extensions.is(s), false);

        is("control characters", Extensions.clean(" Garage\n\tDoor\u0000 ", 34), "Garage Door");
        is("direction override", Extensions.clean("a\u202Eb\u2066c", 34), "abc");
        is("cut", Extensions.clean("abcdef", 3), "abc");
        is("no half emoji", Extensions.clean("ab\uD83D\uDE00", 3), "ab");
        is("none", Extensions.clean(null, 3), "");

        Extensions.Item l = action(Extensions.LEVEL);
        l.min = 10; l.max = 5; is("upside-down level", l.good(), false);
        l.max = Integer.MAX_VALUE; l.min = Integer.MIN_VALUE; l.step = 0; l.start = Integer.MAX_VALUE;
        is("huge level", l.good() + " " + l.min + " " + l.max + " " + l.step + " " + l.start, "true -100000 100000 1 100000");
        is("no choices", action(Extensions.OPTIONS).good(), false);
        is("unknown kind", action(9).good(), false);
        Extensions.Item c = action(0); c.type = "condition"; c.label = "Garage Is Open";
        is("condition", c.good() + " " + c.not, "true Not Garage Is Open");
        c.type = "other"; is("unknown type", c.good(), false);

        Extensions.Item ordinary = action(0); ordinary.type = Extensions.T_WIDGET;
        is("v1 widget keeps its defaults", ordinary.good() + " " + ordinary.minSpan + " " + ordinary.preferredSpan + " " + ordinary.quick,
                "true 1 1 true");
        Extensions.Item live = action(0); live.type = Extensions.T_WIDGET; live.live = true;
        live.minSpan = 2; live.preferredSpan = 3;
        is("live widget only on Home", live.good() + " " + live.minSpan + " " + live.preferredSpan + " " + live.quick,
                "true 2 3 false");
        live.minSpan = 999; live.preferredSpan = -1;
        is("span bounds", live.good() + " " + live.minSpan + " " + live.preferredSpan, "true 4 4");
        live.minSpan = -2; live.preferredSpan = 999;
        is("preferred bounds", live.good() + " " + live.minSpan + " " + live.preferredSpan, "true 1 4");

        final AtomicInteger late = new AtomicInteger();
        final CountDownLatch free = new CountDownLatch(1);
        Callable<String> stuck = new Callable<String>() { public String call() throws Exception { free.await(); return "x"; } };
        Callable<String> count = new Callable<String>() { public String call() { late.incrementAndGet(); return "y"; } };
        long t = System.nanoTime();
        is("stuck app", Extensions.limited("p", stuck, 100), null);
        is("behind it", Extensions.limited("p", count, 100), null);
        is("another app isn't held up", Extensions.limited("q", count, 2000), "y");
        is("in time", System.nanoTime() - t < 1500000000L, true);
        free.countDown();
        is("answers again", Extensions.limited("p", count, 2000), "y");
        is("the one given up wasn't done later", late.get(), 2);
        System.out.println("extensions: " + ok + " ok, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }
}
