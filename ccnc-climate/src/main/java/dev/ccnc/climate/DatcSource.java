package dev.ccnc.climate;

import static dev.ccnc.common.VoiceVehicle.HMG_API;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.lang.reflect.Method;

import dev.ccnc.common.DatcRange;
import dev.ccnc.common.TempRange;

/**
 * Vehicle bridge to the HKMC climate service. The framework service lives in
 * ServiceManager as "com.hkmc.micom.datc" and speaks the AIDL interface
 * com.hkmc.datc.IDATCService (transaction IDs recovered from the KVT49L smali dump).
 *
 * Everything goes through raw Binder transactions + reflection so the app needs
 * no HKMC classes on its compile classpath. On a unit without the service this
 * simply never connects and the demo source takes over.
 */
final class DatcSource implements Climate.Source {

    private static final String TAG = "ccncClimate";
    private static final String SERVICE = "com.hkmc.micom.datc";
    static final String IFACE = "com.hkmc.datc.IDATCService";

    // IDATCService transaction codes.
    static final int T_REGISTER = 0x1;
    static final int T_UNREGISTER = 0x2;
    static final int T_GET_CLIMATE_TYPE = 0x1f;
    static final int T_GET_CLIMATE_INFO = 0x26;
    static final int T_IS_UNIT_CELSIUS = 0x6;
    static final int T_SUPPORT_FRONT_CONTROL = 0x40;
    static final int T_IS_FRONT_MTC = 0x24;
    /** getClimateInfo flags (DATCFlag$DATCConstants; not the control ids below). */
    static final int F_CLIMATE_MODE_TYPE = 0x18, F_CLIMATE_CAN_SUPPORT = 0xe0;
    static final int T_SET_FRONT_CONTROL = 0x41;

    // DATCFlag$DATCControl ids (KVT49L smali) for setFrontClimateControl(id, value). (getClimateInfo takes the other
    // namespace, DATCConstants: there 6 is DRV_HEAT_CHECK, not the blower mode.)
    static final int C_BLOWER_UP_DN = 0x4, C_BLOWER_LEVEL = 0x5, C_BLOWER_MODE = 0x6, C_AUTO = 0x8, C_AC = 0x9,
            C_FRONT_DEFOG = 0xa, C_INTAKE = 0xb, C_SYNC = 0x16, C_DRV_ONLY = 0x18, C_HEAT = 0x30, C_TEMP_PS_UPDN = 0x31, C_TEMP_DR_UPDN = 0x32, C_OFF_REQ = 0x33;

    // IDATCListener transaction codes.
    static final int L_TEMP_INFO = 0x1;
    static final int L_DATC_STATUS = 0x3;

    private final Binder listener = new Binder() {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code == L_TEMP_INFO) {
                data.enforceInterface("com.hkmc.datc.IDATCListener");
                // onTemperatureInformation(F,I,F,I,F,I,F,I,F,I,F,I,F,I)
                final float[] f = new float[7];
                final int[] st = new int[7];
                for (int i = 0; i < 7; i++) {
                    f[i] = data.readFloat();
                    st[i] = data.readInt();
                }
                work(new Runnable() { @Override public void run() { onTemps(f, st); } });
                return true;
            }
            if (code == L_DATC_STATUS) {
                data.enforceInterface("com.hkmc.datc.IDATCListener");
                // DatcStatus parcelable: copied here (binder thread), decoded on the worker.
                final int n = data.dataAvail() / 4;
                final int[] cur = new int[n];
                for (int i = 0; i < n; i++) cur[i] = data.readInt();
                work(new Runnable() { @Override public void run() {
                    try { onStatus(cur); } catch (Throwable t) { Log.w(TAG, "datc status parse failed", t); }
                } });
                return true;
            }
            try {
                return super.onTransact(code, data, reply, flags);
            } catch (android.os.RemoteException e) {
                return false;
            }
        }
    };

    /** The unit's own constant (com.hkmc.Service.DATC_SERVICE), falling back to the recovered literal. */
    static String serviceName() {
        try {
            Object v = Class.forName("com.hkmc.Service").getField("DATC_SERVICE").get(null);
            if (v instanceof String && !((String) v).isEmpty()) return (String) v;
        } catch (Throwable ignored) {
        }
        return SERVICE;
    }

    private IBinder service;
    private volatile Listener listenerCb;
    private final Climate.State state = new Climate.State();
    private boolean connected, registered;

    /**
     * Everything that talks to the car (polling, the climate and seat services, sending changes) runs on this one
     * worker thread, never on the UI thread: a slow answer from the car must not freeze the screen. Updates go to
     * the screen on the main thread (emit).
     */
    private android.os.HandlerThread workerThread;
    private volatile android.os.Handler worker;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private int celsiusUnit = Integer.MIN_VALUE;
    private boolean celsiusCached;

    private void work(Runnable r) { android.os.Handler w = worker; if (w != null) w.post(r); }
    private final java.util.HashMap<Integer, Integer> raw = new java.util.HashMap<Integer, Integer>();
    private boolean frontControl;
    final Usm usm = new Usm();
    private static final String CAL = "ccncCal";
    private int[] lastStatus = new int[0];
    /** The car has sent its status / setpoints since start (a voice command waits for both before it acts). */
    private volatile boolean statusSeen, tempsSeen;
    /** The seats and equipment have been read since start (readState; the poll's first run is at once). */
    private volatile boolean seatsSeen;

    /** The car's climate status and setpoints have arrived since start, and the equipment (its temperature range) is read. */
    boolean heard() { return statusSeen && tempsSeen && state.equipRead; }

    /**
     * A copy of the car's climate made on the worker thread, after everything the car has sent so far is decoded
     * (the readings are decoded there, in order); null if the source isn't running or the worker doesn't answer in 1 s.
     */
    Climate.State snapshot() {
        android.os.Handler w = worker;
        if (w == null) return null;
        final Climate.State[] out = new Climate.State[1];
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        w.post(new Runnable() { @Override public void run() { out[0] = state.copy(); done.countDown(); } });
        try { return done.await(1, java.util.concurrent.TimeUnit.SECONDS) ? out[0] : null; }
        catch (InterruptedException e) { return null; }
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!connected || listenerCb == null || worker == null) return;
            readState();
            android.os.Handler w = worker;
            if (w != null) w.postDelayed(this, 1500);
        }
    };

    /** getClimateInfo(id) for the controls we show; raw values are logged when they change (to decode the encodings on the car). */
    private void readState() {
        usm.read();
        state.driverSeatHeat = Usm.heatLevel(usm.drv); state.driverSeatVent = Usm.ventLevel(usm.drv);
        state.passengerSeatHeat = Usm.heatLevel(usm.ast); state.passengerSeatVent = Usm.ventLevel(usm.ast);
        state.rearLeftHeat = Usm.heatLevel(usm.rl); state.rearLeftVent = Usm.ventLevel(usm.rl);
        state.rearRightHeat = Usm.heatLevel(usm.rr); state.rearRightVent = Usm.ventLevel(usm.rr);
        state.wheelAvail = usm.wheelAvailable(); state.wheelHeat = usm.wheelOn();
        state.drvOpt = usm.drvOpt; state.astOpt = usm.astOpt; state.rlOpt = usm.rlOpt; state.rrOpt = usm.rrOpt;
        state.swOpt = usm.swOpt; state.swInf = usm.swInf;
        state.seatProp = prop("persist.sys.showSWRCFrontSeat");
        if (equipPolls++ % 10 == 0) readEquipment(); // at once, then every 15 s: the DATC variant can arrive after boot
        state.equipRead = true;
        seatsSeen = true;
        emit();
    }

    private int equipPolls;
    private Object named;        // the unit's com.hkmc.datc.IDATCService proxy, or null
    private Class<?> namedClass;
    private boolean namedTried;

    /**
     * What the stock climate app asks the DATC service to decide which controls exist (see {@link Equipment}):
     * getClimateType(), isFrontMTCType(), getClimateInfo(CLIMATE_MODE_TYPE) and getClimateInfo(CLIMATE_CAN_SUPPORT).
     * Asked by method name through the unit's own proxy class where it is there, so a firmware that numbers the
     * transactions differently still answers the right question; the recovered codes are the fallback.
     */
    private void readEquipment() {
        if (service == null) return;
        if (!namedTried) {
            namedTried = true;
            try {
                named = Class.forName("com.hkmc.datc.IDATCService$Stub").getMethod("asInterface", IBinder.class).invoke(null, service);
                namedClass = Class.forName("com.hkmc.datc.IDATCService");
            } catch (Throwable t) {
                named = null;
            }
            Log.i(TAG, "equipment queries by " + (named != null ? "method name" : "transaction code"));
        }
        state.climateType = ask("getClimateType", T_GET_CLIMATE_TYPE, null);
        state.frontMtc = ask("isFrontMTCType", T_IS_FRONT_MTC, null);
        state.modeType = ask("getClimateInfo", T_GET_CLIMATE_INFO, F_CLIMATE_MODE_TYPE);
        state.canSupport = ask("getClimateInfo", T_GET_CLIMATE_INFO, F_CLIMATE_CAN_SUPPORT);
        // The setpoints the car accepts (stock ClimateInfoView.updateLowHighTemperature, see TempRange).
        StringBuilder why = new StringBuilder();
        TempRange r = DatcRange.read(service, why);
        if (r != state.range || !rangeLogged) Log.i(TAG, "temperature range " + r + " (" + why + ")");
        rangeLogged = true;
        state.range = r;
        decideHeat();
        if (dev.ccnc.common.Creta.is())
            state.airCleanSupported = ask("supportAirCleaningSystemSettings", 0x12, null) == 1;
    }

    /** getClimateInfo(DRV_HEAT_CHECK) on cars where the stock screen asks it (spec step 45+, EV): 1 Driver Only, 3 HEAT, 2 both; else 0. */
    private int drvHeat = 0;
    private String heatLogged;

    /**
     * Whether this car shows HEAT, as the stock screen decides it (InteriorClimateNew.eo / a()): on EVs, unless the
     * unit's spec step is 45 or more (ro.product.opt.stepofspec, ClimateManager.mt) and getClimateInfo(DRV_HEAT_CHECK)
     * reads 1, Driver Only alone (ClimateManager.lq, "BUTTON_ID_HEAT - DRV_SUPPORT - do not add HEATButton"). Asked at
     * every equipment read: the DATC can answer only once it has the car's data.
     */
    private void decideHeat() {
        int ev = TempRange.isEv();
        int step = -1;
        try { step = Integer.parseInt(prop("ro.product.opt.stepofspec")); } catch (Throwable ignored) { }
        int drv = step >= 0x2d && ev == 1 ? ask("getClimateInfo", T_GET_CLIMATE_INFO, 6) : 0;
        drvHeat = drv;
        state.heatAvail = ev == 1 && !(step >= 0x2d && drv == 1);
        if (drv == 3) state.driverOnlyAvail = false;   // HEAT only: as decodeStatus decides from now on
        String why = (state.heatAvail ? "shown" : "hidden") + " (ev=" + ev + " stepofspec=" + step + " info6=" + drv + ")";
        if (!why.equals(heatLogged)) { heatLogged = why; Log.i(TAG, "HEAT button " + why); }
    }

    private boolean rangeLogged;

    /** One int or boolean query, with an optional int argument; -1 when it can't be asked. */
    private int ask(String name, int code, Integer arg) {
        if (named != null) {
            try {
                Object v = arg == null ? namedClass.getMethod(name).invoke(named)
                        : namedClass.getMethod(name, int.class).invoke(named, arg);
                if (v instanceof Integer) return (Integer) v;
                if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
            } catch (Throwable ignored) { } // fall through to the code
        }
        if (arg != null) return txInt(code, arg);
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            service.transact(code, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Throwable t) {
            return -1;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** A system property, null when it isn't set or can't be read. */
    private static String prop(String key) {
        try {
            String v = (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, key);
            return v == null || v.trim().length() == 0 ? null : v.trim();
        } catch (Throwable t) {
            return null;
        }
    }

    /** IDATCService.isUnitCelsius(int tempUnit): the stock app passes DatcStatus.getTempUnit() (field 4). */
    private boolean isCelsius(int unit) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeInt(unit);
            service.transact(T_IS_UNIT_CELSIUS, d, r, 0);
            r.readException();
            boolean c = r.readInt() != 0;
            Log.i(CAL, "isUnitCelsius(" + unit + ")=" + c);
            return c;
        } catch (Throwable t) {
            return unit == 0;
        } finally { d.recycle(); r.recycle(); }
    }

    private boolean pos(int id) { Integer v = raw.get(id); return v != null && v > 0; }

    /** One int-in/int-out transaction (getClimateInfo style); -1 on any failure. */
    private int txInt(int code, int arg) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeInt(arg);
            service.transact(code, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Throwable t) {
            return -1;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** True when the car's DATC reports that the head unit may control the front climate. */
    boolean supportsControl() { return frontControl; }

    /**
     * Screen Control: the owner chose to send front climate changes although the car says it takes them from its own
     * buttons only. A 2022 Kona (gas) answers supportFrontClimateControl 0 yet carries out setFrontClimateControl.
     * Only read where the car says no; cars that allow control never look at it.
     */
    private volatile boolean screenControl;

    void setScreenControl(boolean on) {
        if (HMG_API || dev.ccnc.common.Creta.is()) on = false;
        if (on != screenControl) Log.i(TAG, "screen control " + (on ? "on" : "off") + " (car allows control: " + frontControl + ")");
        screenControl = on;
    }

    /** Front climate changes are sent: the car allows it, or the owner turned on Screen Control. */
    boolean frontAllowed() { return !HMG_API && (frontControl || screenControl); }

    /** setFrontClimateControl(control, value). Returns false when the service refused. */
    boolean control(int control, int value) {
        if (HMG_API) return false; // No front-panel command in upstream 2.0.
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeInt(control);
            d.writeInt(value);
            if (!service.transact(T_SET_FRONT_CONTROL, d, r, 0)) {
                Log.w(TAG, "DATC declined front control " + control);
                return false;
            }
            r.readException();
            Log.i(TAG, "SENT setFrontClimateControl(0x" + Integer.toHexString(control) + ", " + value + ")");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "setFrontClimateControl refused", t);
            sendFailed = true;
            return false;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /**
     * Sends what changed between the car's reported state and the one the UI edited, for the
     * controls with known ids (id-to-packet table confirmed in DATCService.setFrontClimateControl:
     * 0x8 AutoSet, 0x9 AcSet, 0xa FrontDefog, 0xb IntakeSet, 0x16 SyncSet, 0x5 MainBlower, 0x31/0x32 Ps/DrTempUpDn,
     * 0x33 = MainBlower 0). Toggles use 1 = on, 0 = off and the UP/DN ids 1 = up, 2 = down: the values are
     * passed through as bytes to the micom, whose signal table isn't in the firmware, so these stay assumed. Only called when the owner enabled vehicle
     * control: the encodings are unconfirmed on this car and are logged as "SENT" lines.
     */
    void sendChanges(Climate.State fromState, Climate.State toState) {
        final android.os.Handler w = worker;
        if (w == null) return;
        if (HMG_API) {
            if (!seatsChanged(fromState, toState)) return;
            final Climate.State from = fromState.copy(), to = toState.copy();
            w.post(new Runnable() { @Override public void run() {
                if (worker == w && connected && listenerCb != null) send(from, to);
            } });
            return;
        }
        final Climate.State from = fromState.copy(), to = toState.copy();
        // Ahead of any queued reads, so a tap reaches the car straight away.

        // Each post sends the oldest waiting tap, not its own: posted at the front, a second tap made while the worker
        // was busy went out before the first and the car ended on the wrong level.
        final java.util.concurrent.ConcurrentLinkedQueue<Climate.State[]> q = taps;
        if (w != null) {
            q.add(new Climate.State[] {from, to});
            w.postAtFrontOfQueue(new Runnable() { @Override public void run() {
                Climate.State[] t = q.poll();
                if (t != null) sendChecked(t[0], t[1]);
            } });
        }
        else refused();   // not connected to the car: nothing can be sent, so the screen goes back now
    }

    /** A write in the send running now failed (worker thread only). */
    private boolean sendFailed;

    /** Taps waiting for the worker, oldest first. A new one per worker (start), so nothing is left over from an earlier one. */
    private java.util.concurrent.ConcurrentLinkedQueue<Climate.State[]> taps = new java.util.concurrent.ConcurrentLinkedQueue<Climate.State[]>();

    /** Sends, and when the car's service refused any of it, tells the screen at once instead of after Climate.Hold. */
    private void sendChecked(Climate.State from, Climate.State to) {
        sendFailed = false;
        send(from, to);
        if (sendFailed) refused();
    }

    private void refused() {
        main.post(new Runnable() { @Override public void run() {
            Listener l = listenerCb;
            if (l instanceof Climate.Source.Refused) ((Climate.Source.Refused) l).onRefused();
        } });
    }

    private static boolean seatsChanged(Climate.State a, Climate.State b) {
        return a.driverSeatHeat != b.driverSeatHeat || a.driverSeatVent != b.driverSeatVent
                || a.passengerSeatHeat != b.passengerSeatHeat || a.passengerSeatVent != b.passengerSeatVent
                || a.rearLeftHeat != b.rearLeftHeat || a.rearLeftVent != b.rearLeftVent
                || a.rearRightHeat != b.rearRightHeat || a.rearRightVent != b.rearRightVent || a.wheelHeat != b.wheelHeat;
    }

    /** One extra seat read, outside the 1.5 s poll. */
    private final Runnable reread = new Runnable() {
        @Override public void run() { if (connected && listenerCb != null && worker != null) readState(); }
    };

    /**
     * Seat levels are only read by the 1.5 s poll, so the car's confirmation of a tap could reach the screen up to
     * 1.5 s after the car applied it; past Climate.Hold's 2.5 s the old level came back for a moment. The car applies a
     * seat change in 0.4-0.8 s: read again then instead of waiting for the poll.
     */
    private void rereadSeats() {
        android.os.Handler w = worker;
        if (w == null) return;
        w.removeCallbacks(reread);
        w.postDelayed(reread, 450);
        w.postDelayed(reread, 1000);
    }

    private void send(Climate.State from, Climate.State to) {
        if (from.driverSeatHeat != to.driverSeatHeat || from.driverSeatVent != to.driverSeatVent)
            if (!usm.setDriver(to.driverSeatHeat > 0 ? Usm.stateOf(true, to.driverSeatHeat) : Usm.stateOf(false, to.driverSeatVent))) sendFailed = true;
        if (from.passengerSeatHeat != to.passengerSeatHeat || from.passengerSeatVent != to.passengerSeatVent)
            if (!usm.setPassenger(to.passengerSeatHeat > 0 ? Usm.stateOf(true, to.passengerSeatHeat) : Usm.stateOf(false, to.passengerSeatVent))) sendFailed = true;
        if (from.rearLeftHeat != to.rearLeftHeat || from.rearLeftVent != to.rearLeftVent)
            if (!usm.setRearLeft(to.rearLeftHeat > 0 ? Usm.stateOf(true, to.rearLeftHeat) : Usm.stateOf(false, to.rearLeftVent))) sendFailed = true;
        if (from.rearRightHeat != to.rearRightHeat || from.rearRightVent != to.rearRightVent)
            if (!usm.setRearRight(to.rearRightHeat > 0 ? Usm.stateOf(true, to.rearRightHeat) : Usm.stateOf(false, to.rearRightVent))) sendFailed = true;
        if (from.wheelHeat != to.wheelHeat) {
            if (!usm.setWheel(to.wheelHeat)) sendFailed = true; // on the worker thread, like every write
        }
        if (seatsChanged(from, to)) rereadSeats();
        if (!frontAllowed()) return;
        // Climate off (OFF, or the fan stepped down from 1): the stock OFF button's own request (NewClimateControl
        // onClickBlowerOffButton: setFrontClimateControl(0x33, 1)) and nothing else. A fan level of 0 can't be sent
        // as a level (the stock control only takes 2..9), and a power flag left on meant nothing was sent at all.
        if (from.power && !to.power) { control(C_OFF_REQ, 1); return; }
        // AUTO: the stock button always sends 1; while AUTO is on, that moves the car to its next AUTO level
        // (low, medium, high) on cars that have levels. Cars without levels turn AUTO off with 0, as before.
        if (to.autoCycle && to.auto) control(C_AUTO, 1);   // AUTO tapped while on: the car's next AUTO level
        else if (to.auto && !from.auto) control(C_AUTO, 1);
        else if (!to.auto && from.auto) control(C_AUTO, 0);
        // Driver Only: the stock button's own request (NewClimateControl onClickDriverOnlyButton: 0x18, 1), a toggle.
        // (Driver Only ended by the passenger's temperature: the car ends it itself; a toggle here would turn it back on.)
        boolean byPassengerTemp = from.driverOnly && !to.driverOnly && Math.abs(from.passengerTemp - to.passengerTemp) > 0.01f;
        // Stock (NewClimateControl.onClickDriverOnlyButton): 1 turns Driver Only on, 0 turns it off.
        if (from.driverOnly != to.driverOnly && !byPassengerTemp) control(C_DRV_ONLY, to.driverOnly ? 1 : 0);
        if (from.ac != to.ac) control(C_AC, to.ac ? 1 : 0);
        // HEAT: the stock button's request (InteriorClimateNew.iu: 0x30, 1 when off, 0 when on).
        if (from.heat != to.heat) control(C_HEAT, to.heat ? 1 : 0);
        if (from.recirculated != to.recirculated) control(C_INTAKE, to.recirculated ? 1 : 0);
        if (from.frontDefrost != to.frontDefrost) control(C_FRONT_DEFOG, to.frontDefrost ? 1 : 0);
        // Stock onClickSyncButton (NewClimateControl.dD): 2 turns SYNC on, 1 turns it off; 0 is ignored.
        if (from.dual != to.dual) control(C_SYNC, to.dual ? 1 : 2);
        // The stock fan control only accepts 2..9 for its 8 steps (BlowerGraphView: "only able to set (2~9)").
        // Never while AUTO is on: the car sets the fan itself, and a manual level ends AUTO.
        if (!to.auto && from.blower != to.blower && to.blower >= 1) control(C_BLOWER_LEVEL, to.blower + 1);
        // Air flow. The stock popup offers a mode list chosen per climate system (NewClimateControl fF..fK): the basic
        // one is 1..4 (face, face+floor, floor, floor+windshield) with no windshield-only mode, which is the separate
        // front defrost button there (control 0xa, 1 on / 0 off). Mode 10 exists only on some lists, so ccNC's
        // windshield choice sends the defrost button, as the stock button and the K8 port do.
        if (from.ccMode != to.ccMode && to.ccMode > 0) {
            boolean wasDefrost = isDefrost(from.ccMode), defrost = isDefrost(to.ccMode);
            if (defrost) control(C_FRONT_DEFOG, 1);
            else {
                if (wasDefrost) control(C_FRONT_DEFOG, 0);
                control(C_BLOWER_MODE, to.ccMode);
            }
        }
        // Temperature: one up/down request per step of the car's own scale, 0.5 C or 1 F (a Fahrenheit car moves
        // 1 F per request; counting it in 0.5 C steps drifted the screen a degree from the car). Counted between LO
        // and HI (TempRange), so a car that reports LO as some far-off number gets one request, not eight. Counted
        // from what was last asked for while the car hasn't confirmed it yet: two quick taps are two steps.
        long now = android.os.SystemClock.uptimeMillis();
        TempRange r = to.range;
        boolean c = to.celsius;
        // (Else from this thread's own latest reading: the screen's copy can be one message behind it.)
        float drFrom = pending(drSent, drSentAt, now) ? drSent : state.driverTemp;
        int dr = clampSteps(r.steps(drFrom, to.driverTemp, c));
        for (int i = 0; i < Math.abs(dr); i++) control(C_TEMP_DR_UPDN, dr > 0 ? 1 : 2);
        if (dr != 0) { drSent = r.moved(drFrom, dr, c); drSentAt = now; }
        if (to.dual) {
            float psFrom = pending(psSent, psSentAt, now) ? psSent : state.passengerTemp;
            int ps = clampSteps(r.steps(psFrom, to.passengerTemp, c));
            for (int i = 0; i < Math.abs(ps); i++) control(C_TEMP_PS_UPDN, ps > 0 ? 1 : 2);
            if (ps != 0) { psSent = r.moved(psFrom, ps, c); psSentAt = now; }
        }
    }

    /** The last temperature asked for and when; NaN once the car has reported it. Worker thread only. */
    private float drSent = Float.NaN, psSent = Float.NaN;
    private long drSentAt, psSentAt;

    private static boolean pending(float sent, long at, long now) {
        return !Float.isNaN(sent) && now - at < Climate.Hold.HOLD_MS;
    }

    private static int clampSteps(int n) { return Math.max(-8, Math.min(8, n)); }

    /** Windshield-only air flow (status values 5 and 10; ccNC's popup uses 10). */
    static boolean isDefrost(int mode) { return mode == 5 || mode == 10; }

    boolean press(int control, int value) {
        OwnerPress.mark(control, value);   // first, so climate-creta sees the owner before the car changes
        return control(control, value);
    }

    @Override public void start(Listener l) {
        this.listenerCb = l;
        statusSeen = false; tempsSeen = false; seatsSeen = false; lastTemps = null;
        startedAt = android.os.SystemClock.uptimeMillis();
        if (workerThread == null) {
            workerThread = new android.os.HandlerThread("ccncDatc");
            workerThread.start();
            worker = new android.os.Handler(workerThread.getLooper());
            taps = new java.util.concurrent.ConcurrentLinkedQueue<Climate.State[]>();
        }
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method get = sm.getMethod("getService", String.class);
            service = (IBinder) get.invoke(null, serviceName());
            if (service == null) {
                Log.i(TAG, "no DATC service on this unit; demo mode");
                return;
            }
            // Vehicle sanity check: getClimateType must transact cleanly.
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            int type = -1;
            try {
                d.writeInterfaceToken(IFACE);
                service.transact(T_GET_CLIMATE_TYPE, d, r, 0);
                r.readException();
                type = r.readInt();
            } finally {
                d.recycle();
                r.recycle();
            }
            connected = true;
            state.fromVehicle = true;
            state.modeKnown = false; // becomes true once getClimateInfo(BLOWER_MODE) returns a valid mode number
            Log.i(TAG, "DATC connected, climateType=" + type);

            d = Parcel.obtain();
            r = Parcel.obtain();
            try {
                d.writeInterfaceToken(IFACE);
                d.writeStrongBinder(listener);
                d.writeStrongBinder(listener);
                service.transact(T_REGISTER, d, r, 0);
                r.readException();
                registered = true;
            } finally {
                d.recycle();
                r.recycle();
            }

            Parcel sd = Parcel.obtain(), sr = Parcel.obtain();
            try {
                sd.writeInterfaceToken(IFACE);
                service.transact(T_SUPPORT_FRONT_CONTROL, sd, sr, 0);
                sr.readException();
                frontControl = sr.readInt() != 0;
            } catch (Throwable t) {
                frontControl = false;
            } finally {
                sd.recycle();
                sr.recycle();
            }
            Log.i(TAG, "supportFrontClimateControl=" + frontControl + (frontControl ? "" : " screenControl=" + screenControl));
            emit();
            worker.post(poll);
        } catch (Throwable t) {
            Log.w(TAG, "DATC bridge failed; demo mode", t);
            connected = false;
            state.fromVehicle = false;
        }
    }

    /**
     * Stays registered with the car and keeps decoding what it sends, but tells no one and stops polling the seats:
     * a voice command's reading, kept current between commands (the service may report only to a new listener, so
     * registering again per command could get nothing). start() again to resume.
     */
    void idle() {
        listenerCb = null;
        android.os.Handler w = worker;
        if (w != null) w.removeCallbacks(poll);
    }

    /** Started and registered (start() and not stop()), so its readings keep arriving. */
    boolean running() { return worker != null && connected; }

    @Override public void stop() {
        listenerCb = null;
        if (worker != null) worker.removeCallbacks(poll);       // stop polling; changes already queued are still sent
        unregister();
        if (workerThread != null) workerThread.quitSafely();
        workerThread = null;
        worker = null;
    }

    /**
     * Off the car's listener list, as Home's QuickClimate does when it stops (start() registers again). On the caller's
     * thread, like the registration in start(), so a start() right after a stop() can't be undone by it.
     */
    private void unregister() {
        if (!registered || service == null) return;
        registered = false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeStrongBinder(listener);
            d.writeStrongBinder(listener);
            service.transact(T_UNREGISTER, d, r, 0);
            r.readException();
        } catch (Throwable t) {
            Log.w(TAG, "unregister failed", t);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    @Override public boolean isVehicle() { return connected; }

    @Override public void apply(Climate.State s) {
        // Deliberately read-only. On this car the front climate is physical buttons; the stock
        // app only writes rear-seat settings and voice commands (IDATCService 0x2a-0x36, 0x28,
        // 0x41, 0x43), whose control ids are in odex code that doesn't deodex. Not guessing
        // vehicle commands: the UI reverts and says so.
        Log.i(TAG, "apply: vehicle climate is view-only");
        emit();
    }

    /** The car's last setpoints, decoded again when the status says the unit (a Fahrenheit car's first setpoints can
     *  arrive before its first status, while the unit still reads as the Celsius default). */
    private float[] lastTemps;

    private void onTemps(float[] f, int[] st) {
        lastTemps = f;
        decodeTemps(f);
        Log.i(TAG, "temps=" + java.util.Arrays.toString(f));
        if (celsiusCached) tempsSeen = true;   // decoded in the car's own unit
        emit();
    }

    private void decodeTemps(float[] f) {
        // Order per IDATCListener: DrC, DrF, PsC, PsF, RearC, RearF, Ambient(F?) —
        // confirmed on bench; index 0 is the driver setpoint.
        boolean c = state.celsius;
        float dr = c ? f[0] : (f[1] - 32f) * 5f / 9f, ps = c ? f[2] : (f[3] - 32f) * 5f / 9f;
        if (dr > -40f && dr < 60f) state.driverTemp = dr;
        if (ps > -40f && ps < 60f) state.passengerTemp = ps;
        // The car has reached what was asked for: count the next tap from its reading again.
        if (!Float.isNaN(drSent) && state.range.same(drSent, state.driverTemp, c)) drSent = Float.NaN;
        if (!Float.isNaN(psSent) && state.range.same(psSent, state.passengerTemp, c)) psSent = Float.NaN;
    }

    /** Whole DatcStatus parcel: idx 0 is the non-null flag, then fields in wire order (the smali field names are not trustworthy). Logs changed indices as ccncCal STATUS. */
    private void onStatus(int[] cur) {
        int n = cur.length;
        StringBuilder sb = new StringBuilder();
        if (cur.length != lastStatus.length) sb.append(" len=").append(n);
        for (int i = 0; i < n; i++) {
            if (i >= lastStatus.length || lastStatus[i] != cur[i]) {
                sb.append(" [").append(i).append("]=");
                if (i < lastStatus.length) sb.append(lastStatus[i]).append("->");
                sb.append(cur[i]).append("(f").append(Float.intBitsToFloat(cur[i])).append(")");
            }
        }
        if (sb.length() > 0) Log.i(CAL, "STATUS" + sb);
        boolean wasCelsius = state.celsius, wasCached = celsiusCached;
        decodeStatus(cur);
        // setpoints that came before the unit was known, or in the other unit: decoded again in this one
        if (lastTemps != null && celsiusCached && (!wasCached || wasCelsius != state.celsius)) { decodeTemps(lastTemps); tempsSeen = true; }
        if (lastStatus.length == 0) {
            StringBuilder all = new StringBuilder("STATUS-FULL");
            for (int i = 0; i < n; i++) all.append(' ').append(cur[i]);
            Log.i(CAL, all.toString());
        }
        lastStatus = cur;
        statusSeen = true;
        emit();
    }

    /**
     * Wire order of the DatcStatus parcel, from the deodexed automotive.odex constructor (field n = parcel int n,
     * int 0 is the non-null flag): 1 DrMode, 3 AcOnOff, 4 TempUnit (0 C, 1 F), 5 Intake, 6 Auto, 7 OpStatus
     * (0 off, 1 normal, 2 system off), 8 Dual, 11 AutoDefogBlink, 14 MainBlowerLevel (0 off, 2..9 = levels 1..8),
     * 32 SyncDisp (1 on, 2 off), 60 HeatOnOff. Mode values are DatcModeDisp (the ccNC mode numbers).
     */
    /** The car has reported an AUTO level at least once (AutoStep 2..4): its AUTO button cycles levels. */
    private boolean autoLevelsSeen;

    private void decodeStatus(int[] s) {
        if (dev.ccnc.common.Creta.is()) FrontPanel.decode(state, s);
        if (s.length < 61) return;
        int op = s[7], blower = s[14], mode = s[1];
        state.power = op == 1;
        state.auto = s[6] == 1;
        state.ac = s[3] == 1;
        state.recirculated = s[5] == 1;
        state.frontDefrost = s[11] == 1;
        state.dual = s[32] != 1;
        // 22 DriverOnly: the stock screen leaves the button out when it reads 3, or on these hybrid/EV units.
        String prod = android.os.Build.PRODUCT == null ? "" : android.os.Build.PRODUCT;
        // And on an EV whose DATC says HEAT only (DRV_HEAT_CHECK 3), the stock screen puts HEAT where Driver Only would go.
        state.driverOnlyAvail = s[22] >= 0 && s[22] != 3 && !prod.contains("hrev") && !prod.contains("puev") && !prod.contains("cn7hev")
                && drvHeat != 3;
        state.driverOnly = s[22] == 1;
        state.heat = s[60] == 1;   // HeatOnOff (stock ClimateManager.isHeat: lit when 1)
        // 72 AutoStep (deodexed DatcStatus parcel order), lit as on the stock screen: 2 = 3 bars, 3 = 2, 4 = 1, 1 = none.
        int step = s.length > 72 ? s[72] : 0;
        if (step >= 2 && step <= 4) autoLevelsSeen = true;
        state.autoLevels = autoLevelsSeen;
        state.autoStep = step == 2 ? 3 : step == 3 ? 2 : step == 4 ? 1 : 0;
        if (!celsiusCached || celsiusUnit != s[4]) { celsiusUnit = s[4]; state.celsius = isCelsius(s[4]); celsiusCached = true; }
        state.blower = (blower >= 2 && blower <= 9) ? blower - 1 : 0;
        boolean valid = (mode >= 1 && mode <= 5) || mode == 7 || (mode >= 9 && mode <= 14);
        state.ccMode = valid ? mode : 0;
        state.modeKnown = valid || mode == 0;
        Log.i(CAL, "DECODED off=" + (op != 1) + " op=" + op + " blowerWire=" + blower + " fan=" + state.blower + " mode=" + mode
                + " auto=" + s[6] + " ac=" + s[3] + " intake=" + s[5] + " defogBlink=" + s[11] + " dual=" + s[8]
                + " sync=" + s[32] + " heat=" + s[60] + " unit=" + s[4] + " driverOnly=" + s[22]
                + " autoStep=" + (s.length > 72 ? s[72] : -1) + " autoStepPs=" + (s.length > 73 ? s[73] : -1));
    }

    /** When start() last ran: a car that never sends its setpoints still gets whole readings a little later. */
    private volatile long startedAt;

    /** Hands a copy of the state to the screen, on the main thread. */
    private void emit() {
        if (listenerCb == null) return;
        final Climate.State c = state.copy();
        // Whole once the status, setpoints and seats have come in since start() (a reading left from an earlier start
        // is not); or, with the seats read, 1.5 s after start (a car that never sends one of them).
        c.seatsFresh = seatsSeen;
        c.complete = seatsSeen && (statusSeen && tempsSeen || android.os.SystemClock.uptimeMillis() - startedAt > 1500);
        main.post(new Runnable() { @Override public void run() { Listener l = listenerCb; if (l != null) l.onClimate(c); } });
    }
}
