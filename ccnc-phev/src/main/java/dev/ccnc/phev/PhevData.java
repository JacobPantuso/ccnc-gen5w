package dev.ccnc.phev;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Plug-in hybrid state from the unit's HEV service, read the way the stock PHEV app
 * (com.hkmc.daudio.app.phev2, HKMC_TAppPHEV) does: {@code com.hkmc.hev.HEVManager.getHEVStatus(flag)} with the
 * HEVManager$HEVFlag ids, plus the getLast*() schedule frames. See RESEARCH.md for the smali evidence of every
 * flag and encoding used here.
 *
 * <p>Access order (as ccnc-climate's DatcSource): the framework's own HEVManager by reflection (asks by method
 * name, so a firmware that renumbers the AIDL still answers); if that class can't be built, raw binder
 * transactions to the service "com.hkmc.micom.hev" (com.hkmc.Service.HEV_SERVICE) with the IHEVService codes
 * recovered from automotive.odex.
 *
 * <p>Read-only, with one exception the stock app has a plain button for: {@link #resetFuelEconomyGraph()}
 * (HEVManager.resetFuelEconomyGraph(), stock ui/ecodrving/fueleconomy/j.aK). Nothing else writes to the car:
 * the departure / off-peak / charging-current setters the stock app uses are documented, not called.
 * -1 means the car hasn't reported that value.
 */
final class PhevData {
    static final String TAG = "ccncPhev";

    // HEVManager$HEVFlag ids (automotive.odex, HEVManager$HEVFlag static fields).
    static final int AVG_FCU = 0x1, AVG_FCI = 0x2, TERM_AVG_SYNC = 0x3, TERM_AVG_FCI = 0x4, ELECTRIC_MOTOR_USAGE = 0x5,
            HEV_SYSTEM_MODE = 0x6, CHARGE_STATE = 0x7, ELECTRIC_DTE = 0x9, GAS_DTE = 0xa, TOTAL_DTE = 0xb, TRIP_UNIT = 0xc,
            NOT_CHAR_ICCB_REM_TIME_US = 0x10, NOT_CHAR_ICCB_REM_TIME_DOM = 0x11, NOT_CHAR_ICCB_REM_TIME_EURO = 0x12,
            NOT_CHAR_EVSE_REM_TIME_PHEV = 0x14, CHARGING_INTEGRATED_REM_TIME = 0x15, AVG_FCL_DRIVE_INFO = 0x16,
            AVG_FCL_DRIVE_INFO_RESET = 0x17, DISPLAY_SOC = 0x19, HEV_RDY = 0x1a, STD_CHA_120V = 0x1b, STD_CHA = 0x1c,
            CHG_STS = 0x1d, OBC_CHG_FINISHED = 0x1e, ODOMETER = 0x1f, AVG_FCL_DIGIT = 0x2e, AVG_FCI_DIGIT = 0x2f, DRIVE_INFO_DIGIT = 0x30,
            CF_HCU_RDY = 0x37, UNIFICATION_CHARGING_CURRENT = 0x52;

    // IHEVService transaction codes (IHEVService$Stub TRANSACTION_*), for the raw-binder fallback.
    private static final String IFACE = "com.hkmc.hev.IHEVService", SERVICE = "com.hkmc.micom.hev";
    private static final int T_GET_HEV_STATUS = 0x3, T_RESET_FUEL_GRAPH = 0x7, T_GET_OBC_RDY = 0x8,
            T_LAST_OBC_CURRENT = 0xb, T_LAST_ECONOMIC = 0xf, T_LAST_DEPART = 0x11, T_REAL_SCHED = 0x2d;

    /** Energy-flow mode table, stock ui/define/b.iY (12 modes x 7 columns), see {@link Snapshot#flow}. */
    static final int[][] FLOW = {
            {1, 1, 1, 1, 0, 0, 0}, // 0 ready (all paths shown idle)
            {0, 0, 0, 0, 0, 0, 0}, // 1 idle
            {0, 3, 0, 3, 0, 2, 0}, // 2 electric: battery -> motor -> wheels
            {2, 3, 0, 3, 2, 2, 0}, // 3 hybrid: engine + motor -> wheels
            {2, 0, 0, 0, 2, 0, 0}, // 4 engine: engine -> wheels
            {0, 0, 2, 2, 2, 1, 1}, // 5 charging: engine -> motor -> battery (standing)
            {0, 2, 0, 2, 0, 1, 1}, // 6 charging: wheels -> motor -> battery (regeneration)
            {3, 0, 0, 0, 1, 0, 0}, // 7 engine braking: wheels -> engine
            {2, 0, 2, 2, 2, 1, 1}, // 8 charging: engine -> wheels, engine -> motor -> battery
            {0, 3, 2, 2, 2, 2, 1}, // 9 charging: engine -> motor -> battery, motor -> wheels
            {0, 2, 2, 2, 2, 1, 1}, // 10 charging: engine and wheels -> motor -> battery
            {3, 2, 0, 2, 1, 1, 1}, // 11 charging: wheels -> engine, wheels -> motor -> battery
    };
    /** Stock array_energy_flow_mode labels per mode. */
    static final String[] MODE_NAME = {"Idle Mode", "Idle Mode", "Electric Mode", "Hybrid Mode", "Engine Mode", "Charging",
            "Charging", "Engine Braking", "Charging", "Charging", "Charging", "Charging"};

    static final class Snapshot {
        boolean live;
        String error;
        int soc = -1, chargeBars = -1, evRange = -1, totalRange = -1, gasRangeRaw = -1, unit = -1, mode = -1;
        int hevRdy = -1, hcuRdy = -1, chgSts = -1, stdCha = -1, std120 = -1, chgFinished = -1, unified = -1;
        int remCharging = -1, remStation = -1, remPortableUs = -1, remPortableDom = -1, remPortableEu = -1;
        int avgFcu = -1, avgFciRaw = -1, fciDigit = -1, termSync = -1, termFciRaw = -1, driveDigit = -1, motorUse = -1;
        int odo = -1, driveFciRaw = -1, driveFciDigit = -1;
        /** getLastDepartTime() 20 ints, getLastEconomicChargeTime() 12, getLastOBCCurrentInfo() 2 (null when OBC not ready), getRealSchedInfo() 9. */
        int[] depart, offPeak, obc, sched;
        /** Fuel economy graph: 26 bars each (index 0 = newest), -1 = empty. */
        float[] fuelBars = PhevData.emptyBars(), motorBars = PhevData.emptyBars();
        List<Trip> history = new ArrayList<Trip>();

        /** Stock CANInformationAppService.co / ui/c/c.bx: charging = CHG_STS 1 and STD_CHA 1. */
        boolean charging() { return chgSts == 1 && stdCha == 1; }
        boolean km() { return unit != 2; } // TRIP_UNIT 1 = km, 2 = mi (stock ui/c/b.g)

        /** Electric range 1..510, total 1..2046 (stock ui/c/b.b: 0 or above the limit = "---"). */
        int ev() { return evRange > 0 && evRange <= 0x1fe ? evRange : -1; }
        int total() { return totalRange > 0 && totalRange <= 0x7fe ? totalRange : -1; }
        /** Stock ui/c/c.bh shows Gasoline = Total - Electric (not the GAS_DTE flag). */
        int gas() { int t = total(), e = ev(); return t > 0 && e >= 0 ? Math.max(0, t - e) : -1; }

        /** HEV_SYSTEM_MODE 0..11 -> FLOW column value, or 0 when unknown. */
        int flow(int col) { return mode >= 0 && mode < FLOW.length ? FLOW[mode][col] : 0; }
        String modeName() { return mode >= 0 && mode < MODE_NAME.length ? MODE_NAME[mode] : "--"; }

        /** Average fuel economy (AVG_FCI 0..999, 1023 = none), x0.1 unless AVG_FCL_DIGIT is 1 (stock ac()). */
        float avgFuel() { return avgFciRaw < 0 || avgFciRaw > 999 ? -1f : fciDigit == 1 ? avgFciRaw : avgFciRaw * 0.1f; }
        float termFuel() { return termFciRaw < 0 || termFciRaw > 999 ? -1f : driveDigit == 1 ? termFciRaw : termFciRaw * 0.1f; }
        /** AVG_FCU 0 km/L, 1 L/100km, 2 US MPG, 3 UK MPG (stock fueleconomy/j.a(FI)). */
        /** Drive average for the history (AVG_FCL_DRIVE_INFO 0..998, 999 = 99.9+), x0.1 unless AVG_FCI_DIGIT is 1 (stock ab(), PHEV_Receiver). */
        float driveFuel() { return driveFciRaw < 0 || driveFciRaw > 999 ? -1f : driveFciDigit == 1 ? driveFciRaw : driveFciRaw * 0.1f; }
        String fuelUnit() { return avgFcu == 1 ? "L/100km" : avgFcu == 2 || avgFcu == 3 ? "MPG" : "km/L"; }
        float fuelScale() { return avgFcu == 2 || avgFcu == 3 ? 75f : 30f; }

        /** Departure i (0/1), stock b/b.bA: [i*10] hour, [+1] minute/10, [+2..+8] Sun..Sat flags, [+9] set. */
        boolean departKnown() { return depart != null && depart.length >= 20; }
        boolean departSet(int i) { return departKnown() && depart[i * 10 + 9] == 1; }
        int departHour(int i) { return depart[i * 10]; }
        int departMin(int i) { return depart[i * 10 + 1] * 10; }
        int departDays(int i) { int d = 0; for (int b = 0; b < 7; b++) if (depart[i * 10 + 2 + b] > 0) d |= 1 << b; return d; }
        boolean scheduled() { return departSet(0) || departSet(1); }

        /** Off-peak (stock b/e.dk, b/c): [0] start h, [1] start min/10, [2] end h, [3] end min/10, [8] mode; 31:7 = not set. */
        boolean offPeakKnown() { return offPeak != null && offPeak.length >= 9; }
        boolean offPeakSet() { return offPeakKnown() && !(offPeak[0] == 31 && offPeak[1] == 7) && offPeak[0] < 24 && offPeak[2] < 24; }
        /** 2 = Prioritize Off-peak Charging, 3 = Charge ONLY during Off-peak (stock ui/a/a.J; 0/1 = "Disable" in the engineering screen). */
        int offPeakMode() { return offPeakKnown() ? offPeak[8] : -1; }

        /** Charging current (stock ck(): [0] AC 120 V / portable, [1] AC 240 V / station), 0 Maximum, 1 Reduced, 2 Minimum. */
        int currentPortable() { return obc != null && obc.length >= 2 && obc[0] >= 0 && obc[0] < 3 ? obc[0] : -1; }
        int currentStation() { return obc != null && obc.length >= 2 && obc[1] >= 0 && obc[1] < 3 ? obc[1] : -1; }

        /**
         * Scheduled charging window (getRealSchedInfo, stock co(): [0] start day, [1] start h, [5] start min,
         * [3] end day, [4] end h, [2] end min; days index Sun..Sat as stock expected_charging_time_day, 7 = none).
         */
        boolean schedKnown() { return sched != null && sched.length >= 6 && sched[0] >= 0 && sched[0] < 7 && sched[1] < 24 && sched[4] < 24; }
    }

    /** One drive in ccNC's own history (the stock app's History.db is private to it). */
    static final class Trip {
        final long when; final float distance; final float fuel;
        Trip(long when, float distance, float fuel) { this.when = when; this.distance = distance; this.fuel = fuel; }
    }

    static float[] emptyBars() { float[] f = new float[26]; Arrays.fill(f, -1f); return f; }

    /** Expected charging time on a portable (ICCB) charger for this unit's region, as the stock ui/c/c.ad. */
    static int portable(Snapshot s) {
        String r = region();
        return "na".equals(r) ? s.remPortableUs : "eu".equals(r) ? s.remPortableEu : s.remPortableDom;
    }

    /** Stock utils/i: region from the Build.PRODUCT suffix (_us / _ca = North America, _eu = Europe, else domestic). */
    static String region() {
        String p = String.valueOf(android.os.Build.PRODUCT).toLowerCase(java.util.Locale.US);
        if (p.contains("_us") || p.contains("_ca")) return "na";
        if (p.contains("_eu")) return "eu";
        return "dom";
    }

    private Object mgr;
    private Class<?> mgrClass;
    private Method get;
    private IBinder raw;
    private String error;
    private final SharedPreferences prefs;

    PhevData(Context ctx) {
        prefs = ctx.getSharedPreferences("phev", Context.MODE_PRIVATE);
        try {
            mgrClass = Class.forName("com.hkmc.hev.HEVManager");
            mgr = mgrClass.getConstructor(Context.class).newInstance(ctx);
            get = mgrClass.getMethod("getHEVStatus", int.class);
            Log.i(TAG, "HEV service by HEVManager");
        } catch (Throwable t) {
            mgr = null;
            raw = rawService();
            if (raw != null) Log.i(TAG, "HEV service by raw binder: " + t);
            else { Log.i(TAG, "no HEV service: " + t); error = "unavailable"; }
        }
    }

    /** The unit's own constant (com.hkmc.Service.HEV_SERVICE), falling back to the recovered literal. */
    private static IBinder rawService() {
        String name = SERVICE;
        try {
            Object v = Class.forName("com.hkmc.Service").getField("HEV_SERVICE").get(null);
            if (v instanceof String && ((String) v).length() > 0) name = (String) v;
        } catch (Throwable ignored) { }
        try {
            return (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
        } catch (Throwable t) {
            return null;
        }
    }

    boolean available() { return mgr != null || raw != null; }

    private int read(int flag) {
        if (mgr != null) {
            try { return ((Number) get.invoke(mgr, flag)).intValue(); } catch (Throwable t) { return -1; }
        }
        if (raw == null) return -1;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            d.writeInt(flag);
            raw.transact(T_GET_HEV_STATUS, d, r, 0);
            r.readException();
            return r.readInt();
        } catch (Throwable t) {
            return -1;
        } finally { d.recycle(); r.recycle(); }
    }

    /** An int[] getter (getLastDepartTime ...) by name, or by its transaction code on the raw binder. */
    private int[] arr(String name, int code) {
        if (mgr != null) {
            try { Object o = mgrClass.getMethod(name).invoke(mgr); return o instanceof int[] ? (int[]) o : null; }
            catch (Throwable t) { return null; }
        }
        if (raw == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            raw.transact(code, d, r, 0);
            r.readException();
            return r.createIntArray();
        } catch (Throwable t) {
            return null;
        } finally { d.recycle(); r.recycle(); }
    }

    private boolean obcReady() {
        if (mgr != null) {
            try { return Boolean.TRUE.equals(mgrClass.getMethod("getOBCRdyStatus").invoke(mgr)); } catch (Throwable t) { return false; }
        }
        if (raw == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            raw.transact(T_GET_OBC_RDY, d, r, 0);
            r.readException();
            return r.readInt() != 0;
        } catch (Throwable t) {
            return false;
        } finally { d.recycle(); r.recycle(); }
    }

    /**
     * The one write: HEVManager.resetFuelEconomyGraph(), exactly what the stock Reset button (after "Reset the
     * Fuel Economy Graph?") calls, then the local graph is cleared as stock CANInformationAppService.cn does.
     */
    void resetFuelEconomyGraph() {
        Log.i(TAG, "resetFuelEconomyGraph (user Reset)");
        if (mgr != null) {
            try { mgrClass.getMethod("resetFuelEconomyGraph").invoke(mgr); } catch (Throwable t) { Log.w(TAG, "reset failed", t); }
        } else if (raw != null) {
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            try {
                d.writeInterfaceToken(IFACE);
                raw.transact(T_RESET_FUEL_GRAPH, d, r, 0);
                r.readException();
            } catch (Throwable t) {
                Log.w(TAG, "reset failed", t);
            } finally { d.recycle(); r.recycle(); }
        }
        clearGraph();
    }

    // ---- fuel economy graph (stock service/e, CANInformationAppService) ----
    private float[] fuel, motor;
    private int lastSync = Integer.MIN_VALUE;
    private float motorSum;
    private int motorCnt;

    private void loadGraph() {
        if (fuel != null) return;
        fuel = parse(prefs.getString("fuel", null));
        motor = parse(prefs.getString("motor", null));
    }

    private static float[] parse(String s) {
        float[] f = emptyBars();
        if (s == null) return f;
        String[] p = s.split(",");
        for (int i = 0; i < Math.min(26, p.length); i++) try { f[i] = Float.parseFloat(p[i]); } catch (Throwable ignored) { }
        return f;
    }

    private static String join(float[] f) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < f.length; i++) b.append(i > 0 ? "," : "").append(f[i]);
        return b.toString();
    }

    void clearGraph() {
        fuel = emptyBars();
        motor = emptyBars();
        motorSum = 0; motorCnt = 0;
        prefs.edit().putString("fuel", join(fuel)).putString("motor", join(motor)).apply();
    }

    /**
     * Stock service/e (every second): while the car is ready (HEV_RDY 1), ELECTRIC_MOTOR_USAGE (0..35) is summed;
     * when TERM_AVG_SYNC (0..3) changes, the 26 bars shift by one and bar 0 gets TERM_AVG_FCI and the motor-use
     * average for that term. Here it runs while ccNC PHEV is open, kept in preferences between runs.
     */
    private void sample(Snapshot s) {
        loadGraph();
        if (s.termSync >= 0 && s.termSync <= 3 && s.motorUse >= 0 && s.motorUse <= 35) { motorSum += s.motorUse; motorCnt++; }
        if (s.termSync < 0 || s.termSync > 3) return;
        if (lastSync == Integer.MIN_VALUE) { lastSync = s.termSync; return; }
        if (s.termSync == lastSync) return;
        lastSync = s.termSync;
        float term = s.termFuel();
        if (s.hevRdy == 1 && term >= 0) {
            System.arraycopy(fuel, 0, fuel, 1, 25);
            System.arraycopy(motor, 0, motor, 1, 25);
            fuel[0] = term;
            motor[0] = motorCnt > 0 ? motorSum / motorCnt : 0f;
            prefs.edit().putString("fuel", join(fuel)).putString("motor", join(motor)).apply();
            Log.i(TAG, "graph term: fuel=" + term + " motor=" + motor[0]);
        }
        motorSum = 0; motorCnt = 0;
    }

    // ---- history (ccNC's own: date, distance, average fuel economy of each drive it sees end) ----
    private int lastRdy = -1, startOdo = -1;

    List<Trip> trips() {
        List<Trip> out = new ArrayList<Trip>();
        String s = prefs.getString("trips", "");
        for (String line : s.split(";")) {
            String[] p = line.split(",");
            if (p.length < 3) continue;
            try { out.add(new Trip(Long.parseLong(p[0]), Float.parseFloat(p[1]), Float.parseFloat(p[2]))); } catch (Throwable ignored) { }
        }
        return out;
    }

    void deleteTrips() { prefs.edit().remove("trips").apply(); }

    /**
     * A drive ends when HEV_RDY goes 1 -> 0; distance from ODOMETER (unverified on a PHEV, see RESEARCH.md), fuel
     * economy = the drive average (AVG_FCL_DRIVE_INFO) as stock PHEV_Receiver saves it. Last 30 kept, as stock.
     */
    private void history(Snapshot s) {
        if (s.hevRdy == 1 && lastRdy != 1) startOdo = s.odo;
        if (s.hevRdy == 0 && lastRdy == 1 && startOdo >= 0 && s.odo > startOdo) {
            List<Trip> t = trips();
            t.add(0, new Trip(System.currentTimeMillis(), s.odo - startOdo, s.driveFuel() >= 0 ? s.driveFuel() : s.avgFuel()));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < Math.min(30, t.size()); i++)
                b.append(i > 0 ? ";" : "").append(t.get(i).when).append(',').append(t.get(i).distance).append(',').append(t.get(i).fuel);
            prefs.edit().putString("trips", b.toString()).apply();
            Log.i(TAG, "trip saved: " + (s.odo - startOdo) + " drive=" + s.driveFciRaw + "/" + s.driveFciDigit + " avg=" + s.avgFciRaw);
        }
        if (s.hevRdy == 0 || s.hevRdy == 1) lastRdy = s.hevRdy;
    }

    private int logTick;

    Snapshot snapshot() {
        Snapshot s = new Snapshot();
        if (!available()) { s.error = error; return s; }
        int socRaw = read(DISPLAY_SOC);
        s.soc = socRaw >= 0 && socRaw / 2 <= 100 ? socRaw / 2 : -1; // 0.5 % steps (stock co(): v / 2, 255 = invalid)
        int bars = read(CHARGE_STATE);
        s.chargeBars = bars >= 0 && bars <= 8 ? bars : -1;    // energy-flow battery art 00..08 (stock ui/d/a.k)
        s.evRange = read(ELECTRIC_DTE);
        s.totalRange = read(TOTAL_DTE);
        s.gasRangeRaw = read(GAS_DTE);
        s.unit = read(TRIP_UNIT);
        int m = read(HEV_SYSTEM_MODE);
        s.mode = m >= 0 && m <= 11 ? m : -1;
        s.hevRdy = read(HEV_RDY);
        s.hcuRdy = read(CF_HCU_RDY);
        s.chgSts = read(CHG_STS);
        s.stdCha = read(STD_CHA);
        s.std120 = read(STD_CHA_120V);
        s.chgFinished = read(OBC_CHG_FINISHED);
        s.unified = read(UNIFICATION_CHARGING_CURRENT);
        s.remCharging = cap(read(CHARGING_INTEGRATED_REM_TIME));
        s.remStation = cap(read(NOT_CHAR_EVSE_REM_TIME_PHEV));
        s.remPortableUs = cap(read(NOT_CHAR_ICCB_REM_TIME_US));
        s.remPortableDom = cap(read(NOT_CHAR_ICCB_REM_TIME_DOM));
        s.remPortableEu = cap(read(NOT_CHAR_ICCB_REM_TIME_EURO));
        int fcu = read(AVG_FCU);
        s.avgFcu = fcu >= 0 && fcu <= 3 ? fcu : -1;
        s.avgFciRaw = read(AVG_FCI);
        s.fciDigit = read(AVG_FCL_DIGIT);
        s.termSync = read(TERM_AVG_SYNC);
        s.termFciRaw = read(TERM_AVG_FCI);
        s.driveDigit = read(DRIVE_INFO_DIGIT);
        s.motorUse = read(ELECTRIC_MOTOR_USAGE);
        s.odo = read(ODOMETER);
        s.driveFciRaw = read(AVG_FCL_DRIVE_INFO);
        s.driveFciDigit = read(AVG_FCI_DIGIT);
        s.depart = arr("getLastDepartTime", T_LAST_DEPART);
        s.offPeak = arr("getLastEconomicChargeTime", T_LAST_ECONOMIC);
        s.obc = obcReady() ? arr("getLastOBCCurrentInfo", T_LAST_OBC_CURRENT) : null; // stock ck(): only when the OBC is ready
        s.sched = arr("getRealSchedInfo", T_REAL_SCHED);
        sample(s);
        history(s);
        s.fuelBars = fuel.clone();
        s.motorBars = motor.clone();
        s.history = trips();
        s.live = s.soc >= 0 || s.ev() >= 0 || s.total() >= 0;
        if (logTick++ % 5 == 0) // every 5 s: the raw values a car log needs to confirm the encodings
            Log.i(TAG, "soc=" + socRaw + " bars=" + bars + " ev=" + s.evRange + " total=" + s.totalRange + " gas=" + s.gasRangeRaw
                    + " unit=" + s.unit + " mode=" + m + " rdy=" + s.hevRdy + "/" + s.hcuRdy + " chg=" + s.chgSts + "/" + s.stdCha
                    + "/" + s.std120 + " fin=" + s.chgFinished + " rem=" + s.remCharging + " evse=" + s.remStation
                    + " iccb=" + s.remPortableUs + "/" + s.remPortableDom + "/" + s.remPortableEu + " fcu=" + fcu + " fci=" + s.avgFciRaw
                    + "/" + s.fciDigit + " term=" + s.termSync + ":" + s.termFciRaw + "/" + s.driveDigit + " mot=" + s.motorUse
                    + " odo=" + s.odo + " drive=" + s.driveFciRaw + "/" + s.driveFciDigit + " uni=" + s.unified + " depart=" + Arrays.toString(s.depart)
                    + " offpeak=" + Arrays.toString(s.offPeak) + " obc=" + Arrays.toString(s.obc) + " sched=" + Arrays.toString(s.sched));
        return s;
    }

    /** Remaining / expected charging minutes: stock ui/c/d.b caps at 5999. */
    private static int cap(int v) { return v < 0 ? -1 : Math.min(v, 5999); }

    /** Made-up values for the preview mode (no car): 64 % with an evening schedule; mode -1 cycles the energy flow. */
    static Snapshot demo(boolean charging, int mode, long t) {
        Snapshot s = new Snapshot();
        s.soc = charging ? 64 : 58; s.chargeBars = charging ? 5 : 5; s.evRange = 39; s.totalRange = 612; s.unit = 1;
        int[] cycle = {2, 3, 4, 6, 7, 9};
        s.mode = charging ? 1 : mode >= 0 ? mode : cycle[(int) ((t / 4000) % cycle.length)];
        s.hevRdy = charging ? 0 : 1; s.hcuRdy = 1; s.chgSts = charging ? 1 : 0; s.stdCha = charging ? 1 : 0; s.std120 = 0;
        s.remCharging = charging ? 105 : -1; s.remStation = 140; s.remPortableUs = 430; s.remPortableDom = 430; s.remPortableEu = 430;
        s.avgFcu = 1; s.avgFciRaw = 48; s.fciDigit = 0; s.termSync = 1; s.motorUse = 12; s.odo = 18342;
        s.depart = new int[20];
        int[] d1 = {7, 3, 0, 1, 1, 1, 1, 1, 0, 1};   // 7:30, Mon..Fri, set
        int[] d2 = {9, 0, 1, 0, 0, 0, 0, 0, 1, 0};   // 9:00 weekends, off
        System.arraycopy(d1, 0, s.depart, 0, 10);
        System.arraycopy(d2, 0, s.depart, 10, 10);
        s.offPeak = new int[]{23, 0, 6, 0, 0, 0, 0, 0, 2, 0, 0, 0};
        s.obc = new int[]{1, 0};
        s.sched = new int[]{1, 23, 30, 2, 5, 0, 0, 0, 0}; // Mon 23:00 - Tue 05:30 (raw minutes, see RESEARCH.md)
        float[] f = {4.6f, 5.1f, 3.9f, 4.4f, 6.2f, 5.0f, 4.1f, 3.6f, 4.8f, 5.5f, 4.9f, 4.2f, 3.8f, 5.6f, 6.0f, 4.7f, 4.3f, 5.2f};
        float[] mo = {9, 6, 11, 8, 3, 7, 10, 12, 6, 4, 7, 9, 11, 3, 2, 6, 8, 5};
        for (int i = 0; i < f.length; i++) { s.fuelBars[i] = f[i]; s.motorBars[i] = mo[i]; }
        long day = 86400000L, now = System.currentTimeMillis();
        float[][] trips = {{23.4f, 3.9f}, {8.1f, 1.2f}, {54.0f, 5.2f}, {12.7f, 2.1f}, {31.5f, 4.6f}, {6.2f, 0.9f}, {88.9f, 5.8f}};
        for (int i = 0; i < trips.length; i++) s.history.add(new Trip(now - i * day - 3600000L * (i % 5), trips[i][0], trips[i][1]));
        s.live = true;
        return s;
    }
}
