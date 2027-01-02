package dev.ccnc.charge;

import android.content.Context;
import android.os.SystemClock;

import java.lang.reflect.Method;

import dev.ccnc.common.Charge;

/** The charge from the car's HEV service, with the flags ccNC EV reads (EvData). Off the UI thread: each value is a call. */
final class Car {
    private static final int ELECTRIC_DTE = 0x9, TOTAL_DTE = 0xb, TRIP_UNIT = 0xc, REM_TIME = 0x15, DISPLAY_SOC = 0x19,
            TARGET_SOC_SLOW = 0x22, TARGET_SOC_QUICK = 0x23, FAST = 0x28, STD = 0x1c, STD_120V = 0x1b, CAPACITY = 0x35;

    private final Context app;
    private final Charge.Power power = new Charge.Power();
    private Object hev;
    private Method get;
    private int capacityWh, acPower = Charge.NONE;
    private long renewedAt;
    /** The car's own values that may be the DC power; the log of each charge has them. */
    private static final String[] PROBE = {"VCMS_PWRDIS", "VCRM_QCKCHRGPWR_CUSTOM", "UNIFICATION_CHARGING_CURRENT", "XEV_BATPWRSUM_KWH", "OBC_ACPWRDIS"};
    private final int[] probe = new int[PROBE.length];

    Car(Context c) { app = c.getApplicationContext(); }

    /** null while the service can't be read. */
    Charge read() {
        try {
            open();
            Charge c = new Charge();
            int raw = flag(DISPLAY_SOC), cap = flag(CAPACITY);
            if (cap >= 500 && cap <= 100000) capacityWh = cap * 2;
            int fast = flag(FAST);
            boolean ac = fast != 1 && (flag(STD) == 1 || flag(STD_120V) == 1);
            c.soc = Charge.percent(raw);
            c.limit = Charge.limit(flag(ac ? TARGET_SOC_SLOW : TARGET_SOC_QUICK));
            c.minutes = Charge.minutes(flag(REM_TIME));
            c.range = Charge.range(flag(ELECTRIC_DTE), flag(TOTAL_DTE));
            c.miles = flag(TRIP_UNIT) == 2;
            if (fast == 1 && c.soc >= 0) c.kw = Recorder.get(app).add(raw, capacityWh, values());
            else if (fast != 1) c.kw = power.add(SystemClock.elapsedRealtime(), raw, capacityWh);
            float kw = ac && acPower >= 0 ? Charge.acPower(flag(acPower)) : 0;
            if (kw > 0) c.kw = kw;
            return c;
        } catch (Throwable t) {
            get = null;
            return null;
        }
    }

    /** For the recording while the car is on: notes a DC charge, and says if there is one. Two calls when there isn't. */
    boolean watch() {
        try {
            open();
            int raw = flag(DISPLAY_SOC);
            if (raw < 0 || raw > 200) {
                // A manager made before the car's service was up may never find it: a new one now and then.
                long now = SystemClock.elapsedRealtime();
                if (now - renewedAt > 15000) { renewedAt = now; get = null; }
                return false;
            }
            if (flag(FAST) != 1) { Recorder.get(app).idle(); return false; }   // 255, not reported, on a plug-in hybrid
            return read() != null;
        } catch (Throwable t) {
            get = null;
            return false;
        }
    }

    private void open() throws Exception {
        if (get != null) return;
        Class<?> k = Class.forName("com.hkmc.hev.HEVManager");
        hev = k.getConstructor(Context.class).newInstance(app);
        for (int i = 0; i < PROBE.length; i++) {
            try { probe[i] = Class.forName("com.hkmc.hev.HEVManager$HEVFlag").getField(PROBE[i]).getInt(null); }
            catch (Throwable t) { probe[i] = Charge.NONE; }   // not on this firmware
        }
        acPower = probe[PROBE.length - 1];
        get = k.getMethod("getHEVStatus", int.class);
    }

    private String values() throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < PROBE.length; i++) if (probe[i] >= 0) b.append(b.length() > 0 ? "," : "").append(PROBE[i]).append('=').append(flag(probe[i]));
        return b.toString();
    }

    private int flag(int f) throws Exception { return ((Number) get.invoke(hev, f)).intValue(); }
}
