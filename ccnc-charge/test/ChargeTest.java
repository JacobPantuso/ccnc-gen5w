package dev.ccnc.charge;

import dev.ccnc.common.Charge;
import dev.ccnc.common.ChargeLog;

/** What the screen shows for the car's raw values; run by charge-test.sh. */
public final class ChargeTest {
    private static int bad;

    private static void is(Object got, Object want) {
        if (!String.valueOf(want).equals(String.valueOf(got))) { System.out.println("FAIL ChargeTest: got " + got + ", want " + want); bad++; }
    }

    private static void log() {
        ChargeLog l = new ChargeLog(1000);
        l.capacityWh = 77400;
        is(l.add(0, 24, 0, "A=1,B=32767"), true); is(l.add(4, 24, 0, null), false); is(l.add(10, 25, 1110, null), true); is(l.add(20, 26, 900, "A=3"), true);
        is(l.peak(), 1); is(l.joined(2), true);
        String s = l.write(true);
        ChargeLog r = ChargeLog.read(s);
        is(r.write(true), s); is(r.n, 3); is(r.start, 1000L); is(r.power[1], 1110); is(s.contains("0,24,0,A=1,B=32767\n"), true); is(l.write(false).contains("A="), false);
        is(r.over(30, 26), false); is(r.over(30, 25), false); is(r.over(30, 20), true); is(r.over(20 + 3601, 30), true);
        r.add(400, 40, 800, null); is(r.joined(3), false);
        r.ended = true; is(ChargeLog.read(r.write(true)).ended, true); is(r.over(410, 40), true);
        is(ChargeLog.read(null), null); is(ChargeLog.read(""), null); is(ChargeLog.read("v1,1"), null); is(ChargeLog.read(s.substring(0, s.length() - 6) + "x"), null);
        // A charge of many hours still fits, from its start to its end.
        l = new ChargeLog(0);
        for (int t = 0; t < 20 * 3600; t += 2) l.add(t, 20 + t / 500, 70, null);
        is(l.n <= 600 && l.at[0] == 0 && l.last() > 20 * 3600 - 200, true);
        for (int i = 1; i < l.n; i++) if (l.at[i] <= l.at[i - 1] || !l.joined(i)) { is("order at " + i, "ok"); break; }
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
        // 160 kW that drops to 80: the reading has followed three minutes later
        p = new Charge.Power(); kw = 0;
        double raw = 60;
        for (long t = 0; t < 480000; t += 2000) { kw = p.add(t, (int) raw, 77400); raw += (t < 300000 ? 160 : 80) * 2 / 3600.0 / 77.4 * 200; }
        is(kw > 77 && kw < 83, true);
        // not read for ten minutes: nothing until there are new steps
        is(p.add(480000 + 600000, 190, 77400), 0.0f); is(p.add(480000 + 602000, 191, 77400), 0.0f);
        log();
        if (bad > 0) System.exit(1);
        System.out.println("ChargeTest: passed");
    }
}
