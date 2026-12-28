package dev.ccnc.charge;

import dev.ccnc.common.Charge;

/** What the screen shows for the car's raw values; run by charge-test.sh. */
public final class ChargeTest {
    private static int bad;

    private static void is(Object got, Object want) {
        if (!String.valueOf(want).equals(String.valueOf(got))) { System.out.println("FAIL ChargeTest: got " + got + ", want " + want); bad++; }
    }

    public static void main(String[] a) {
        is(Charge.percent(153), 76); is(Charge.percent(200), 100); is(Charge.percent(255), -1); is(Charge.percent(-1), -1);
        is(Charge.limit(160), 80); is(Charge.limit(0), -1); is(Charge.limit(200), -1); is(Charge.limit(255), -1);
        is(Charge.minutes(0), -1); is(Charge.minutes(65535), -1); is(Charge.minutes(18), 18);
        is(Charge.range(0, 0), -1); is(Charge.range(65535, 272), 272); is(Charge.range(1023, 4095), -1); is(Charge.range(272, 0), 272);
        is(Charge.time(18, false), "18 min"); is(Charge.time(60, false), "1 h"); is(Charge.time(145, false), "2h 25m"); is(Charge.time(145, true), "2시간 25분");
        is(Charge.power(168.4f), "168 kW"); is(Charge.power(7.25f).length(), 6);
        is(Charge.acPower(13), 1.3f); is(Charge.power(Charge.acPower(13)), "1.3 kW"); is(Charge.power(Charge.acPower(110)), "11 kW");
        is(Charge.acPower(0), 0.0f); is(Charge.acPower(-1), 0.0f); is(Charge.acPower(255), 0.0f); is(Charge.acPower(65535), 0.0f);
        Charge.Power p = new Charge.Power();   // 77.4 kWh at 150 kW: half a percent every 9.288 s, read every 2 s
        float kw = 0; long shownAt = 0;
        for (long t = 0; t < 600000; t += 2000) { kw = p.add(t, 60 + (int) (t / 9288), 77400); if (kw > 0 && shownAt == 0) shownAt = t; }
        is(kw > 146 && kw < 154, true); is(shownAt >= 60000 && shownAt < 90000, true);
        is(p.add(600000 + 200000, 124, 77400), 0.0f);   // the steps stopped
        is(new Charge.Power().add(0, 255, 77400), 0.0f);
        if (bad > 0) System.exit(1);
        System.out.println("ChargeTest: passed");
    }
}
