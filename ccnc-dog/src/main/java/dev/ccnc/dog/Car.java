package dev.ccnc.dog;

import android.content.Context;

import java.lang.reflect.Method;

import dev.ccnc.common.Gear;

/** What the Start screen needs from the car: battery, P and Ready. Read like ccNC Automation's Signals. */
final class Car {
    static final int UNKNOWN = -1, MIN_SOC = 40;   // half percents: 20 %
    private static final int DISPLAY_SOC = 0x19;

    private final Context app;
    private Object hev;
    private Method hevGet;
    private int readyFlag;
    private long tried;

    /** The stock EV app is there: Home and Automation offer Dog Mode only then. */
    boolean ev;

    Car(Context c) {
        app = c.getApplicationContext();
        try { app.getPackageManager().getPackageInfo("com.hkmc.daudio.app.ev3", 0); ev = true; } catch (Throwable t) { }
    }

    /** The manager, tried again every 5 s: the car's services can come up after the app. */
    private void init() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (hevGet != null || tried != 0 && now - tried < 5000) return;
        tried = now;
        try {
            Class<?> k = Class.forName("com.hkmc.hev.HEVManager");
            hev = k.getConstructor(Context.class).newInstance(app);
            readyFlag = Class.forName("com.hkmc.hev.HEVManager$HEVFlag").getField("EV_RDY").getInt(null);
            hevGet = k.getMethod("getHEVStatus", int.class);
        } catch (Throwable t) { hevGet = null; }
    }

    private int hev(int flag) {
        init();
        if (hevGet == null) return UNKNOWN;
        try { return (Integer) hevGet.invoke(hev, flag); } catch (Throwable t) { return UNKNOWN; }
    }

    /** Battery in half percents, or UNKNOWN (the car says 255 while it's off). */
    int soc() { int v = hev(DISPLAY_SOC); return v < 0 || v > 200 ? UNKNOWN : v; }

    boolean ready() { return hev(readyFlag) == 1; }

    /** null when the gear can't be read. */
    Boolean parked() { return Gear.inP(app); }
}
