package dev.ccnc.charge;

/** The green light's on and off, and the car's reports (the one from the owner's car); run by charge-test.sh. */
public final class GlowTest {
    private static int bad;
    private static void is(Object got, Object want) {
        if (!String.valueOf(want).equals(String.valueOf(got))) { System.out.println("FAIL GlowTest: got " + got + ", want " + want); bad++; }
    }
    public static void main(String[] a) {
        for (int own = Glow.MIN; own <= Glow.MAX; own++) {
            int last = Glow.level(0, own), n = 0;
            is(last, own);
            for (int ms = 0; ms < 60000; ms += 100) { int v = Glow.level(ms, own); is(v == own || v == Glow.OFF, true); if (v != last) { n++; last = v; } }
            is(n, 29); is(Glow.level(1900, own), own); is(Glow.level(2000, own), Glow.OFF); is(Glow.level(3900, own), Glow.OFF); is(Glow.level(4000, own), own);
        }
        String log = "D/SystemService( 1119): SYS_SML_STATUS_M_RESP: 0x01 0xe9 0x01 0x3e 0x01 0x3e 0x0b 0x01 0x01 \n";
        is(java.util.Arrays.toString(Glow.logged("Ran through nemesis (exit 0)\n" + log.replace("0x0b", "0x02") + log)), "[489, 318, 318, 11]");
        is(Glow.logged("No NEMESIS root"), null); is(Glow.logged("SYS_SML_STATUS_M_RESP: 0x01 x"), null); is(Glow.logged(null), null); is(Glow.status(new byte[3]), null);
        long[] sent = new long[12]; sent[5] = 10000;
        is(Glow.foreign(5, sent, 12000), false); is(Glow.foreign(5, sent, 14000), true); is(Glow.foreign(7, sent, 12000), true); is(Glow.foreign(99, sent, 12000), false); is(Glow.foreign(Glow.OFF, sent, 12000), false);
        if (bad > 0) System.exit(1);
        System.out.println("GlowTest: passed");
    }
}
