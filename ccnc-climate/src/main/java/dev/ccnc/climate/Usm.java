package dev.ccnc.climate;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Seat heat/vent and steering-wheel heat through the HKMC USM service ("com.hkmc.usm", AIDL
 * com.hkmc.usm.IUSMService), exactly as the stock climate app does (deodexed automotive.odex and
 * HKMC_Climate.odex). Seat state values (SEAT_STATES): 2 off, 3/4/5 vent low/mid/high, 6/7/8 heat low/mid/high.
 * Writes: setFrontSeatHeatDrvStep/AstStep, setRearSeatHeatLeftStep/RightStep take that state value; the
 * wheel warmer is pressed with 1 then released with 0 (setSWRC_SteeringwheelWarmerSet). Log tag: ccncUsm.
 */
final class Usm {
    static final String TAG = "ccncUsm";
    private static final String IFACE = "com.hkmc.usm.IUSMService";
    private static final String LIFACE = "com.hkmc.usm.IUSMListener";

    static final int T_ADD_LISTENER = 0x1;
    static final int G_DRV_OPT = 0x243, G_AST_OPT = 0x244, G_DRV = 0x245, G_AST = 0x246,
            G_RL_OPT = 0x211, G_RR_OPT = 0x212, G_RL = 0x213, G_RR = 0x214,
            G_SW_OPT = 0x23f, G_SW_INF = 0x240, G_SW_STEP1 = 0x241, G_SW_STEP2 = 0x242;
    static final int S_DRV = 0xd4, S_AST = 0xd5, S_RL = 0xba, S_RR = 0xbb, S_SW = 0xd3;
    static final int L_REAR = 0x18, L_SWRC = 0x20, L_FRONT = 0x21;

    interface Events { void onSeatEvent(String what); }

    private IBinder svc;
    Events events;
    long lastWrite;

    // raw readings
    int drvOpt = -1, astOpt = -1, rlOpt = -1, rrOpt = -1, drv = -1, ast = -1, rl = -1, rr = -1,
            swOpt = -1, swInf = -1, swStep1 = -1, swStep2 = -1;

    private final Binder listener = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            try {
                if (code == L_FRONT || code == L_REAR || code == L_SWRC) {
                    data.enforceInterface(LIFACE);
                    int a = data.readInt(), b = data.readInt(), c = data.readInt(), d = data.readInt();
                    String n = code == L_FRONT ? "front" : code == L_REAR ? "rear" : "swrc";
                    Log.i(TAG, "event " + n + " [" + a + "," + b + "," + c + "," + d + "]");
                    boolean own = System.currentTimeMillis() - lastWrite < 2500;
                    if (!own && events != null) events.onSeatEvent(n);
                    return true;
                }
            } catch (Throwable t) {
                Log.w(TAG, "listener", t);
            }
            return true;
        }
    };

    boolean connect() {
        if (svc != null) return true;
        try {
            String name = "com.hkmc.micom.usm";
            try {
                Object v = Class.forName("com.hkmc.Service").getField("USM_SERVICE").get(null);
                if (v instanceof String) name = (String) v;
            } catch (Throwable ignored) { }
            Method get = Class.forName("android.os.ServiceManager").getMethod("getService", String.class);
            svc = (IBinder) get.invoke(null, name);
            Log.i(TAG, "service " + name + " = " + (svc != null));
        } catch (Throwable t) {
            Log.w(TAG, "connect", t);
        }
        return svc != null;
    }

    boolean addListener() {
        if (!connect()) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeStrongBinder(listener);
            svc.transact(T_ADD_LISTENER, d, r, 0);
            r.readException();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "addListener", t);
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    /**
     * The unit's own com.hkmc.usm.IUSMService proxy, used by method name where the class is there, so a firmware
     * that numbers the transactions differently still answers the right question. The recovered codes are the
     * fallback (and are what was verified on the CEEV 250818 unit).
     */
    private Object named;
    private Class<?> namedClass;
    private boolean namedTried;
    private final java.util.HashMap<String, Method> methods = new java.util.HashMap<String, Method>();

    /**
     * This unit's transaction code for an IUSMService method, read from its own framework stub
     * (IUSMService$Stub.TRANSACTION_<name>). Firmwares number them differently: on the 260507 builds (2024 Ioniq 5,
     * EV6) everything from the wheel warmer on is one higher than on the CEEV 250818 unit the fallbacks come from,
     * so the fixed numbers sent the driver's seat to the wheel indicator and the passenger's to the driver's seat.
     */
    private final java.util.HashMap<String, Integer> codes = new java.util.HashMap<String, Integer>();

    private int code(String name, int fallback) {
        Integer c = codes.get(name);
        if (c != null) return c;
        int v = fallback;
        try {
            java.lang.reflect.Field f = Class.forName("com.hkmc.usm.IUSMService$Stub").getDeclaredField("TRANSACTION_" + name);
            f.setAccessible(true);
            v = f.getInt(null);
        } catch (Throwable ignored) { }
        codes.put(name, v);
        Log.i(TAG, "code " + name + " = 0x" + Integer.toHexString(v) + (v != fallback ? " (fallback was 0x" + Integer.toHexString(fallback) + ")" : ""));
        return v;
    }

    private int get(String name, int code) {
        if (!namedTried) {
            namedTried = true;
            try {
                named = Class.forName("com.hkmc.usm.IUSMService$Stub").getMethod("asInterface", IBinder.class).invoke(null, svc);
                namedClass = Class.forName("com.hkmc.usm.IUSMService");
            } catch (Throwable t) {
                named = null;
            }
            Log.i(TAG, "reads by " + (named != null ? "method name" : "transaction code"));
        }
        if (named != null) {
            try {
                Method m = methods.get(name);
                if (m == null) { m = namedClass.getMethod(name); methods.put(name, m); }
                Object v = m.invoke(named);
                if (v instanceof Integer) return (Integer) v;
            } catch (Throwable ignored) { } // fall through to the code
        }
        return get(code(name, code));
    }

    private int get(int code) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            svc.transact(code, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Throwable t) {
            return -1;
        } finally { d.recycle(); r.recycle(); }
    }

    private boolean set(int code, int v) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeInt(v);
            lastWrite = System.currentTimeMillis();
            svc.transact(code, d, r, 0);
            r.readException();
            Log.i(TAG, "SENT usm 0x" + Integer.toHexString(code) + "(" + v + ")");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "write refused", t);
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    /** Re-read everything; logs changes (grep ccncUsm). */
    void read() {
        if (rearAvailable()) WheelFollow.start(bcm());   // the rear defogger's state comes with the wheel's
        if (!connect()) return;
        int[] n = {get("getFrontSeatHeat_DrvOption", G_DRV_OPT), get("getFrontSeatHeat_AstOption", G_AST_OPT),
                get("getRearSeatHeat_LeftOption", G_RL_OPT), get("getRearSeatHeat_RightOption", G_RR_OPT),
                get("getFrontSeatHeat_DrvState", G_DRV), get("getFrontSeatHeat_AstState", G_AST),
                get("getRearSeatHeat_LeftState", G_RL), get("getRearSeatHeat_RightState", G_RR),
                get("getSWRC_SteeringwheelHeatingOpt", G_SW_OPT), get("getSWRC_SteeringwheelHeatingSWInf", G_SW_INF),
                get("getSWRC_SteeringwheelHeatIndStep1", G_SW_STEP1), get("getSWRC_SteeringwheelHeatIndStep2", G_SW_STEP2)};
        int[] o = {drvOpt, astOpt, rlOpt, rrOpt, drv, ast, rl, rr, swOpt, swInf, swStep1, swStep2};
        frontFromBcm = false;
        bcmWheelOpt = -1;
        if (!validOpt(n[0]) && !validOpt(n[1])) {
            // Some cars (a Kia EV6 on firmware 260507) answer the front seats with -1 here; the body controller
            // (BCM) has its own front-seat readings, which are tried before deciding the seats aren't there.
            int[] b = bcmFront();
            if (b != null && (validOpt(b[0]) || validOpt(b[1]))) {
                n[0] = b[0]; n[1] = b[1];
                if (n[4] < 2) n[4] = b[2];
                if (n[5] < 2) n[5] = b[3];
                frontFromBcm = true;
                bcmWheelOpt = b[4];
            }
        }
        // Compared after the BCM values are in: before, a car on the BCM fallback logged STATE on every poll.
        boolean ch = false;
        for (int i = 0; i < n.length; i++) if (n[i] != o[i]) ch = true;
        drvOpt = n[0]; astOpt = n[1]; rlOpt = n[2]; rrOpt = n[3]; drv = n[4]; ast = n[5]; rl = n[6]; rr = n[7];
        swOpt = n[8]; swInf = n[9]; swStep1 = n[10]; swStep2 = n[11];
        if (swStep2 < 0 && vrWheel()) { WheelFollow.followWheel(); WheelFollow.start(bcm()); }   // the wheel's own button (a Kia EV6)
        if (ch) Log.i(TAG, "STATE drvOpt=" + drvOpt + " astOpt=" + astOpt + " rlOpt=" + rlOpt + " rrOpt=" + rrOpt
                + " drv=" + drv + " ast=" + ast + " rl=" + rl + " rr=" + rr + " swOpt=" + swOpt + " swInf=" + swInf
                + " swStep1=" + swStep1 + " swStep2=" + swStep2);
    }

    private static boolean validOpt(int o) { return o >= 1 && o <= 6; }

    // ---- BCM (com.hkmc.micom.bcm, com.hkmc.bcm.IBCMService): getDrvSeatHeatOption 0x14, getDrvSeatHeatState 0x15,
    // getAstSeatHeatOption 0x16, getAstSeatHeatState 0x17 (the same numbers on the 250818 and 260507 builds) ----
    private IBinder bcm;
    private boolean bcmTried;
    private String lastBcm = "";

    private IBinder bcm() {
        if (!bcmTried) {
            bcmTried = true;
            try {
                String name = "com.hkmc.micom.bcm";
                try {
                    Object v = Class.forName("com.hkmc.Service").getField("BCM_SERVICE").get(null);
                    if (v instanceof String) name = (String) v;
                } catch (Throwable ignored) { }
                bcm = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
            } catch (Throwable t) { bcm = null; }
            Log.i(TAG, "bcm service = " + (bcm != null));
        }
        return bcm;
    }

    /** {drvOpt, astOpt, drvState, astState} from the BCM, or null without the service. */
    private int[] bcmFront() {
        if (bcm() == null) return null;
        // getStrgWhlHeatingOpt has no known fixed number: asked only when this firmware names it (-1 otherwise).
        int[] r = {bcmGet("getDrvSeatHeatOption", 0x14), bcmGet("getAstSeatHeatOption", 0x16),
                bcmGet("getDrvSeatHeatState", 0x15), bcmGet("getAstSeatHeatState", 0x17),
                bcmGet("getStrgWhlHeatingOpt", -1)};
        String s = "BCM front drvOpt=" + r[0] + " astOpt=" + r[1] + " drv=" + r[2] + " ast=" + r[3] + " wheelOpt=" + r[4];
        if (!s.equals(lastBcm)) { lastBcm = s; Log.i(TAG, s); }
        return r;
    }

    private int bcmGet(String name, int fallback) {
        int code = fallback;
        try {
            java.lang.reflect.Field f = Class.forName("com.hkmc.bcm.IBCMService$Stub").getDeclaredField("TRANSACTION_" + name);
            f.setAccessible(true);
            code = f.getInt(null);
        } catch (Throwable ignored) { }
        if (code < 0) return -1;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken("com.hkmc.bcm.IBCMService");
            bcm.transact(code, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Throwable t) {
            return -1;
        } finally { d.recycle(); r.recycle(); }
    }

    boolean setDriver(int state) { return connect() && set(code("setFrontSeatHeatDrvStep", S_DRV), state); }
    boolean setPassenger(int state) { return connect() && set(code("setFrontSeatHeatAstStep", S_AST), state); }
    boolean setRearLeft(int state) { return connect() && set(code("setRearSeatHeatLeftStep", S_RL), state); }
    boolean setRearRight(int state) { return connect() && set(code("setRearSeatHeatRightStep", S_RR), state); }

    /** Press (1) and release (0), like the stock wheel button. */
    boolean pressWheel() {
        if (!connect()) return false;
        int sw = code("setSWRC_SteeringwheelWarmerSet", S_SW);
        boolean target = !WheelFollow.on();   // before the press: the car can report the new state during it
        boolean a = set(sw, 1);
        try { Thread.sleep(150); } catch (InterruptedException ignored) { }
        boolean ok = set(sw, 0) && a;
        if (ok && swStep2 < 0) WheelFollow.pressed(target, android.os.SystemClock.uptimeMillis());   // no state from the car: follow our own presses
        return ok;
    }

    /**
     * Turns the wheel heater on or off. Normally the stock button's press and release ({@link #pressWheel}, a toggle).
     * On a car whose USM doesn't answer the wheel getters and whose seats come from the BCM (a Kia Sportage NQ5, #30;
     * a Kia EV6, whose USM ignores the press), the voice command's call instead: IVRService.set_StrgWhlHeated_Cmd_AVN,
     * 1 on / 0 off, exactly as the stock voice app sends it (HKMC_VoiceHandler V016: "on" sends 1, "off" sends 0,
     * no release). On the Ioniq 6 that call left the heater's signal latched and the car switched it off after ~9 s
     * (cp-climate, 2026-11-18); the Ioniq 6 answers the USM wheel getters, so it never takes this path.
     */
    boolean setWheel(boolean on) {
        if (vrWheel()) {
            if (vrWheelSet(on ? 1 : 0)) { WheelFollow.pressed(on, android.os.SystemClock.uptimeMillis()); return true; }
            if (WheelFollow.on() == on) return false;   // the press below toggles: it would do the opposite
        }
        return pressWheel();
    }

    /**
     * No wheel answer from USM, seats from the BCM, and either a Sportage (onebindir nq5..., e.g. nq5hev_us) or a BCM
     * that reports a heated wheel (getStrgWhlHeatingOpt == 1, the stock voice app's own check, e.g. the Kia EV6).
     */
    private boolean vrWheel() {
        if (swOpt != -1 || swInf != -1 || !frontFromBcm) return false;
        return bcmWheelOpt == 1 || sportage();
    }

    private static Boolean sportage;

    private static boolean sportage() {
        if (sportage != null) return sportage;
        String dir = null;
        try { dir = (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "ro.mobis.onebindir"); }
        catch (Throwable ignored) { }
        return sportage = dir != null && dir.trim().toLowerCase(java.util.Locale.US).startsWith("nq5");
    }

    private boolean vrWheelSet(int v) { return vrSet("set_StrgWhlHeated_Cmd_AVN", v); }

    private static Boolean rear;

    /** This firmware has the rear defogger's command (the stock voice app's "turn on the rear defroster"). */
    static boolean rearAvailable() {
        if (rear != null) return rear;
        boolean ok = false;
        try { ok = Class.forName("com.hkmc.vr.IVRService").getMethod("set_RrDefogger_Cmd_AVN", int.class) != null; } catch (Throwable ignored) { }
        return rear = ok;
    }

    /** Turns the rear defogger on or off, as the stock voice app does: 1 on, 0 off, no release. The car follows in READY only. */
    boolean setRear(boolean on) {
        if (!vrSet("set_RrDefogger_Cmd_AVN", on ? 1 : 0)) return false;
        RearDefog.pressed(on, android.os.SystemClock.uptimeMillis());
        return true;
    }

    private boolean vrSet(String method, int v) {
        try {
            String name = "com.hkmc.micom.vr";
            try {
                Object n = Class.forName("com.hkmc.Service").getField("VR_SERVICE").get(null);
                if (n instanceof String) name = (String) n;
            } catch (Throwable ignored) { }
            IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
            if (b == null) { Log.w(TAG, "vr service " + name + " missing: no " + method); return false; }
            Object vr = Class.forName("com.hkmc.vr.IVRService$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
            lastWrite = System.currentTimeMillis();
            vr.getClass().getMethod(method, int.class).invoke(vr, v);
            Log.i(TAG, "SENT vr " + method + "(" + v + ")");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "vr refused " + method, t);
            return false;
        }
    }

    /** The front seats came from the BCM this read, because USM answered neither front seat option. */
    private boolean frontFromBcm;
    /** BCM getStrgWhlHeatingOpt when the seats came from the BCM: 1 heated wheel, 0 none, -1 not read. */
    private int bcmWheelOpt = -1;

    /**
     * Wheel heat is available when HeatingOpt == 1 and SWInf == 1 (stock mV()). On units whose USM answers none of
     * the front seat or wheel getters (-1, e.g. a Kia Sportage Hybrid on 260507: the seats come from the BCM), -1 is
     * the service not answering, not "no wheel", so the button is shown, as the seats are when nothing is read (#30).
     * A car that answers with 0 still has no wheel button, and neither does such a -1 car whose BCM
     * getStrgWhlHeatingOpt answers 0 (not the Sportage, whose wheel works by voice).
     */
    boolean wheelAvailable() {
        if (swOpt == 1 && swInf == 1) return true;
        // A BCM that says "no heated wheel" (0) hides it, except on the Sportage, whose wheel works by voice (#30).
        return swOpt == -1 && swInf == -1 && frontFromBcm && (bcmWheelOpt != 0 || sportage());
    }

    /** On when IndStep2 == 1 (stock mU()); where USM doesn't report it, as the BCM or ccNC's last press left it. */
    boolean wheelOn() { return swStep2 >= 0 ? swStep2 == 1 : WheelFollow.on(); }

    /** Whether {@link #wheelOn} is something the car or ccNC's own press said, not a read that failed. */
    boolean wheelKnown() { return swStep2 >= 0 || vrWheel() && WheelFollow.heardAny(); }

    /** The wheel is told "on" or "off" rather than pressed, so asking for what it already is changes nothing. */
    boolean wheelByLevel() { return vrWheel(); }

    /** SEAT_STATES value to (heat level, vent level): 6..8 heat 1..3, 3..5 vent 1..3. */
    static int heatLevel(int st) { return st >= 6 && st <= 8 ? st - 5 : 0; }
    static int ventLevel(int st) { return st >= 3 && st <= 5 ? st - 2 : 0; }
    static int stateOf(boolean heat, int level) { return level <= 0 ? 2 : (heat ? 5 + level : 2 + level); }

    /** Stock cycle (SeatHeatVentPopup arrays): heat 8,7,6,2 and vent 5,4,3,2 (3 steps), 8,6,2 / 5,3,2 with 2 steps; off or other mode starts at the first. */
    static int nextState(int cur, boolean heat) { return nextState(cur, heat, 3); }

    /** {@code steps}: 3, or 2 for a seat with low / high only (odd USM option, see Equipment). */
    static int nextState(int cur, boolean heat, int steps) {
        int[] arr = heat ? (steps == 2 ? new int[]{8, 6, 2} : new int[]{8, 7, 6, 2})
                : (steps == 2 ? new int[]{5, 3, 2} : new int[]{5, 4, 3, 2});
        for (int i = 0; i < arr.length; i++) if (arr[i] == cur) return arr[(i + 1) % arr.length];
        return arr[0];
    }
}
