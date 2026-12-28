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

    Car(Context c) { app = c.getApplicationContext(); }

    /** null while the service can't be read. */
    Charge read() {
        try {
            if (get == null) {
                Class<?> k = Class.forName("com.hkmc.hev.HEVManager");
                hev = k.getConstructor(Context.class).newInstance(app);
                try { acPower = Class.forName("com.hkmc.hev.HEVManager$HEVFlag").getField("OBC_ACPWRDIS").getInt(null); }
                catch (Throwable t) { acPower = Charge.NONE; }   // not on this firmware
                get = k.getMethod("getHEVStatus", int.class);
            }
            Charge c = new Charge();
            int raw = flag(DISPLAY_SOC), cap = flag(CAPACITY);
            if (cap >= 500 && cap <= 100000) capacityWh = cap * 2;
            boolean ac = flag(FAST) != 1 && (flag(STD) == 1 || flag(STD_120V) == 1);
            c.soc = Charge.percent(raw);
            c.limit = Charge.limit(flag(ac ? TARGET_SOC_SLOW : TARGET_SOC_QUICK));
            c.minutes = Charge.minutes(flag(REM_TIME));
            c.range = Charge.range(flag(ELECTRIC_DTE), flag(TOTAL_DTE));
            c.miles = flag(TRIP_UNIT) == 2;
            c.kw = power.add(SystemClock.elapsedRealtime(), raw, capacityWh);
            float kw = ac && acPower >= 0 ? Charge.acPower(flag(acPower)) : 0;
            if (kw > 0) c.kw = kw;
            return c;
        } catch (Throwable t) {
            get = null;
            return null;
        }
    }

    private int flag(int f) throws Exception { return ((Number) get.invoke(hev, f)).intValue(); }
}
