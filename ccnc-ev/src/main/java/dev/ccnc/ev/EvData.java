package dev.ccnc.ev;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Battery and charging state from the unit's HEV service, read the way the stock EV app does:
 * {@code com.hkmc.hev.HEVManager.getHEVStatus(flag)} with the flag ids of HEVManager$HEVFlag
 * (framework, by reflection). The only writes are the departure and off-peak schedules ({@link #writeDepart},
 * {@link #writeOffPeak}), as the stock app sends them.
 * -1 (INVALID_VALUE) means the car hasn't reported that value.
 */
final class EvData {
    static final String TAG = "ccncEv";

    // HEVManager$HEVFlag ids.
    static final int DISPLAY_SOC = 0x19, ELECTRIC_DTE = 0x9, TOTAL_DTE = 0xb, TRIP_UNIT = 0xc,
            CHARGE_STATE = 0x7, CHARGING_REM_TIME = 0x15, TARGET_SOC_SLOW = 0x22, TARGET_SOC_QUICK = 0x23,
            FAST_CHARGING = 0x28, STD_CHA = 0x1c, ODOMETER = 0x1f, ECO_LEVEL = 0x8, DTE_WARNING = 0x18;

    static final class Snapshot {
        boolean live;
        int soc = -1, dte = -1, tripUnit = -1, chargeState = -1, remMin = -1, targetSlow = -1, targetQuick = -1,
                fast = -1, std = -1, odo = -1, eco = -1;
        int dteSlow = -1, dteQuick = -1;
        /** Energy used since the trip started (Wh), as the stock EV app scales it; -1 = not reported. Drive can be negative (net of regen). */
        int whDrive = -1, whElec = -1, whClimate = -1, whBatt = -1, whRegen = -1;
        private int grossMotorWh = -1;

        // HEVManager.DrivingHistoryIndex gives MOT_POWER and GEN_POWER in Wh.
        void readMotorHistory(int[] h) {
            grossMotorWh = whDrive = whRegen = -1;
            if (h == null || h.length < 4 || h[0] < 0 || h[0] >= 0xffff
                    || h[1] < 0 || h[1] >= 0xffff) return;
            grossMotorWh = h[0];
            whRegen = h[1];
            whDrive = grossMotorWh - whRegen;
        }

        // A valid downhill reading can equal the missing-value sentinel (-1 Wh).
        boolean hasMotorHistory() { return grossMotorWh >= 0; }

        float regenShare(long total) {
            // Replace net motor consumption with gross, even on a net downhill trip.
            if (grossMotorWh >= 0) total += grossMotorWh - Math.max(0, whDrive);
            return total > 0 && whRegen >= 0 ? (float) whRegen / total : -1f;
        }

        /** Power right now (kW); NaN = not reported. Drive is negative while regenerating. */
        float kwDrive = Float.NaN, kwElec = Float.NaN, kwClimate = Float.NaN, kwBatt = Float.NaN;
        String error;
        /** Battery level as the car sends it (0.5 % steps, 0..200), -1 = not reported. */
        int socRaw = -1;
        /** Usable pack energy (Wh) from BMS_EVENERGYCAPA, -1 = not reported. */
        int capWh = -1;
        /** Charging session (ChargeSession): power (kW, NaN = unknown), energy added (Wh) and range added, -1 = unknown. */
        float chargeKw = Float.NaN;
        /** The car's own AC charging power (kW), 0 = not reported. */
        float acKw;
        int addedWh = -1, addedDist = -1;
        /** HEVManager.getLastDepartTimeNClimateSet() (28 ints) and getLastEconomicChargeTime() (12 ints), or null. */
        int[] depart, offPeak;

        /** Departure i (0/1): set, with hour, minute (car sends 10-minute steps) and Mon..Sun bits (bit 0 = Monday, bit 6 = Sunday), as the stock EV3 DepartureNClimateData. */
        boolean departSet(int i) { return depart != null && depart.length == 28 && depart[i * 10 + 9] == 1; }
        int departHour(int i) { return depart[i * 10]; }
        int departMin(int i) { return depart[i * 10 + 1] * 10; }
        int departDays(int i) { int d = 0; for (int b = 0; b < 7; b++) if (depart[i * 10 + 2 + b] == 1) d |= 1 << b; return d; }
        /**
         * Scheduled climate, one setting for both departures: on, temperature (°C or °F as the car sends it), defrost. The
         * data has a second block (24-27) that the stock app never shows or changes; ccNC leaves it as it is.
         */
        boolean climateOn() { return depart != null && depart.length == 28 && depart[CLIMATE] == 1; }
        boolean climateF() { return depart[CLIMATE + 2] == 1; }
        float climateTemp() {
            int raw = depart[CLIMATE + 1];
            if (raw < 2 || raw > 36) raw = 20;
            return climateF() ? 56 + raw : 14f + raw * 0.5f;
        }
        boolean climateDefrost() { return depart[CLIMATE + 3] == 1; }
        /** Off-peak hours: mode OFF_NONE, OFF_FIRST (prioritise) or OFF_ONLY (charge only then), as the stock EconomicData. */
        boolean offPeakKnown() { return offPeak != null && offPeak.length == 12; }
        int offStartH() { return offPeak[0]; }
        int offStartM() { return offPeak[1] * 10; }
        int offEndH() { return offPeak[2]; }
        int offEndM() { return offPeak[3] * 10; }
        int offMode() { return offPeak[8]; }
        boolean offOnly() { return offPeakKnown() && offMode() == OFF_ONLY; }

        boolean charging() { return fast > 0 || std > 0; }
        boolean km() { return tripUnit != 2; } // car reported unit=1 with 351 range (km on a metric-market car: 351 mi at 76 % is impossible)
    }

    /**
     * The car reports the battery level and charge limits in 0.5 % steps (200 = 100 %), always: 38 % is 76. (The old
     * "halve only above 100" guess showed anything under 50 % doubled.) Outside 0..200 = no valid reading (-1).
     */
    // Whole percent as the cluster shows it: the half is dropped (157 = 78.5 % shows 78 there, not 79; checked on a car).
    static int half(int v) { return v >= 0 && v <= 200 ? v / 2 : -1; }

    /** Off-peak modes (index 8 of the off-peak data, two bits), from the stock app's Off-peak page. */
    static final int OFF_NONE = 0, OFF_FIRST = 2, OFF_ONLY = 3;
    /** Where the scheduled climate starts in the departure data. */
    static final int CLIMATE = 20;
    /** VCU_RDY: 1 = the car takes schedule changes (the stock app ignores the car's answer until then). */
    private static final int VCU_RDY = 0x2d;

    private Object mgr;
    private android.content.SharedPreferences prefs;
    private Method get;
    private String error;

    EvData(Context ctx) {
        try {
            Class<?> c = Class.forName("com.hkmc.hev.HEVManager");
            mgr = c.getConstructor(Context.class).newInstance(ctx);
            prefs = ctx.getSharedPreferences("ev", Context.MODE_PRIVATE);
            get = c.getMethod("getHEVStatus", int.class);
            // Ask the car for the schedule frames once (read requests, as the stock EV app does on start).
            requestSchedule();
        } catch (Throwable t) {
            Log.i(TAG, "no HEV service: " + t);
            error = "unavailable";
        }
    }


    boolean available() { return mgr != null; }

    /** Asks the car to send the schedules again; the answer shows up in the getLast... values a moment later. */
    void requestSchedule() {
        for (String m : new String[]{"getDepartTimeNClimateSet", "getEconomicChargeTime"})
            try { mgr.getClass().getMethod(m).invoke(mgr); } catch (Throwable ignored) { }
    }

    /** When the schedules were asked for with the car ready (elapsedRealtime), 0 = not yet. */
    private long askedAt;

    /**
     * A schedule the car has sent, or null. The HEV service starts with all zeros: showing (and sending back) those before
     * the car's own data is in would wipe its schedules. Still all zeros 10 s after
     * asking a car that is ready: that is what it has.
     */
    private int[] schedule(String getter) {
        int[] v = arr(getter);
        if (v == null) return null;
        for (int x : v) if (x != 0) return v;
        long now = android.os.SystemClock.elapsedRealtime();
        if (askedAt == 0 && takesSchedule()) { askedAt = now; requestSchedule(); }
        return askedAt != 0 && now - askedAt > 10000 ? v : null;
    }

    boolean takesSchedule() { return read(VCU_RDY) == 1; }

    /** All 28 departure and climate values, in the layout they were read in. */
    boolean writeDepart(int[] v) { return v.length == 28 && write("setDepartTimeNClimateSet", v); }

    /** The first 9 of the 12 off-peak values (the service ignores any other length); 4-7 stay 0, as the stock app sends. */
    boolean writeOffPeak(int[] v) {
        return write("setEconomicChargeTime", new int[]{v[0], v[1], v[2], v[3], 0, 0, 0, 0, v[8]});
    }

    private boolean write(String method, int[] v) {
        boolean ok = false;
        try { mgr.getClass().getMethod(method, int[].class).invoke(mgr, new Object[]{v}); ok = true; }
        catch (Throwable t) { Log.w(TAG, method + ": " + t); }
        Log.i(TAG, method + " " + java.util.Arrays.toString(v) + (ok ? " sent" : " failed"));
        return ok;
    }

    /** Made-up values for the preview mode (no car): a typical evening at 76 %, charging optional. */
    static Snapshot demo(boolean charging, boolean dc) {
        Snapshot s = new Snapshot();
        s.soc = 76; s.socRaw = 152; s.capWh = 77400; s.dte = 351; s.tripUnit = 1; s.chargeState = charging ? 1 : 0; s.remMin = charging ? 95 : 0;
        s.targetSlow = 90; s.targetQuick = 80; s.fast = 0; s.std = charging ? 1 : 0; s.dteSlow = 412; s.dteQuick = 366;
        s.whDrive = 8400; s.whElec = 1300; s.whClimate = 2100; s.whBatt = 0; s.whRegen = 1700;
        s.kwDrive = -6f; s.kwClimate = 0.38f; s.kwElec = 0.62f; s.kwBatt = 0f;
        s.depart = new int[28];
        int[] d1 = {7, 3, 1, 1, 1, 1, 1, 0, 0, 1}; // 7:30, weekdays, set
        System.arraycopy(d1, 0, s.depart, 0, 10);
        s.depart[20] = 1; s.depart[21] = 12; s.depart[23] = 1; // climate 20.0 °C + defog
        s.offPeak = new int[]{23, 0, 6, 0, 0, 0, 0, 0, OFF_FIRST, 0, 0, 0};
        if (charging && dc) { s.std = 0; s.fast = 1; s.remMin = 18; }
        if (charging) { s.chargeKw = dc ? 168.4f : 7.2f; s.addedWh = dc ? 31000 : 8900; s.addedDist = dc ? 196 : 58; }
        s.live = true;
        return s;
    }

    private int[] arr(String name) {
        try { Object o = mgr.getClass().getMethod(name).invoke(mgr); return o instanceof int[] ? (int[]) o : null; }
        catch (Throwable t) { return null; }
    }

    /** Packed range the stock EV app shows (a/d.onHEVStatusChanged case 0x26 -> a/f.g): bytes [range hi, range lo, extra]. */
    static final int DTE_PACKED = 0x26;

    /** A distance reading: 0xffff (and above) or negative = not reported (-1). */
    static int dist(int v) { return v >= 0 && v < 0xffff ? v : -1; }

    /**
     * Range: ELECTRIC_DTE, else TOTAL_DTE. Older cars (first Kona EV, CAN DB generation 0) report 65535 for both;
     * the stock app shows range from 0x26 there, (byte 2 << 8) + byte 1 of the packed value.
     */
    static int range(int electric, int total, int packed) {
        int r = dist(electric);
        if (r < 0) r = dist(total);
        if (r < 0 && packed > 0 && packed != 0xffff && packed < 0xffffff) {
            int p = ((packed >> 16) & 0xff) << 8 | ((packed >> 8) & 0xff);
            r = p > 0 && p <= 0x3fe ? p : -1;   // no EV has over 1022 km of range: anything more isn't a reading
        }
        return r;
    }

    /** ODOMETER (0x1f) is in tenths of the car's unit; the stock EV app divides by 10 (a/f.aa). 0 and 0xffffff = not reported. */
    static int odo(int raw) { return raw > 0 && raw != 0xffffff ? raw / 10 : -1; }

    /** Unsigned reading, or -1 when the car hasn't reported it or it is out of range. */
    private int raw(int flag, int max) { int v = read(flag); return v < 0 || v > max ? -1 : v; }

    /** Two's complement of a {@code bits}-wide reading (the stock app's f.j), or null when not reported. */
    private Integer signed(int flag, int bits) {
        int v = raw(flag, (1 << bits) - 1);
        if (v < 0) return null;
        return v >= 1 << (bits - 1) ? v - (1 << bits) : v;
    }

    private int read(int flag) {
        try { return ((Number) get.invoke(mgr, flag)).intValue(); } catch (Throwable t) { return -1; }
    }

    /**
     * Energy use, scaled as the stock EV app does it (EV3 a/f.cu(), CAN DB generation 2+):
     * drive = signed 16-bit motor sums 0x47 + 0x48 (Wh); climate = 0x42 (Wh); electronics = LDC load 0x49 x 10 (Wh);
     * battery care = heater sum 0x44 x 100 + DATC battery sum 0x34 (Wh). Right now: drive = signed 10-bit 0x45 + 0x46 (kW),
     * climate = 0x4f x 2 / 100, electronics = 0x24 / 100, battery = (0x33 x 2 + 0x43 x 10) / 100 (kW).
     * Regeneration = motor generating sums 0x59 + 0x5a (Wh); the stock app doesn't show it.
     * Cars on CAN DB generation 0/1 use other sources: {@link #energyGen1}.
     */
    private void energy(Snapshot s) {
        int gen = generation();
        if (gen != NO_GEN && gen < 2) { energyGen1(s, gen); return; }
        Integer m1 = signed(0x47, 16), m2 = signed(0x48, 16);
        s.whDrive = m1 != null && m2 != null ? m1 + m2 : -1;
        s.whClimate = raw(0x42, 0xffff);
        int ldc = raw(0x49, 0xffff);
        s.whElec = ldc < 0 || ldc == 0xff ? -1 : ldc * 10;   // 0xff = not reported (stock ElectricPowerData)
        int heat = raw(0x44, 0xffff), datc = raw(0x34, 0xffff);
        s.whBatt = heat < 0 && datc < 0 ? -1 : Math.max(0, heat) * 100 + Math.max(0, datc);
        int g1 = raw(0x59, 0xffff), g2 = raw(0x5a, 0xffff);
        s.whRegen = g1 < 0 && g2 < 0 ? -1 : Math.max(0, g1) + Math.max(0, g2);
        Integer p1 = signed(0x45, 10), p2 = signed(0x46, 10);
        s.kwDrive = p1 != null && p2 != null ? p1 + p2 : Float.NaN;
        int cl = raw(0x4f, 0xffff), el = raw(0x24, 0xffff), b1 = raw(0x33, 0xffff), b2 = raw(0x43, 0xffff);
        s.kwClimate = cl < 0 ? Float.NaN : cl * 2 / 100f;
        s.kwElec = el < 0 ? Float.NaN : el / 100f;
        s.kwBatt = b1 < 0 && b2 < 0 ? Float.NaN : (Math.max(0, b1) * 2 + Math.max(0, b2) * 10) / 100f;
    }

    private static final int NO_GEN = Integer.MIN_VALUE;

    /**
     * HEVManager.getCanDBGenerationInfo(): the stock app's switch between the two energy layouts (below 2 = the older
     * one). NO_GEN when the framework hasn't got it: those keep the generation 2 layout, as before.
     */
    private int generation() {
        try { return ((Number) mgr.getClass().getMethod("getCanDBGenerationInfo").invoke(mgr)).intValue(); }
        catch (Throwable t) { return NO_GEN; }
    }

    /**
     * VCMS ready (0x3c = 1), latched like the stock app (its vehicle state 2, kept in its prefs once seen): it then
     * scales the generation 0/1 battery figures by 10 more.
     */
    private boolean vcmsReady() {
        if (read(0x3c) == 1 && prefs != null && !prefs.getBoolean("vcms_rdy", false)) prefs.edit().putBoolean("vcms_rdy", true).apply();
        return prefs != null && prefs.getBoolean("vcms_rdy", false);
    }

    private static int at(int[] a, int i) { return a != null && i < a.length ? a[i] : -1; }

    /**
     * Energy on CAN DB generation 0/1 cars (first Kona EV and others), as the stock EV3 app's f.cu() reads them there.
     * Since the trip started: drive = getDrivingHistory()[0] - [1] (both 0xffff = no history: nothing shown), climate
     * = [2] - DATC battery sum 0x34, electronics = [3] x 10 (0xff = not reported), battery care = getCO2Rdc()[3] x 10
     * (x 100 once VCMS is ready) + 0x34 (Wh). Right now: drive = signed 10-bit 0x25, climate = (0x2a + off-peak data
     * [10] - 0x33 x 4) / 100 (not below 0), electronics = 0x24 / 100, battery = (0x33 x 4 + getCO2Rdc()[2], x 10 once
     * VCMS is ready) / 100 (kW).
     * Show the recovered Wh separately while keeping the stock net drive reading.
     */
    private void energyGen1(Snapshot s, int gen) {
        int[] h = arr("getDrivingHistory"), co2 = arr("getCO2Rdc"), eco = arr("getLastEconomicChargeTime");
        int h0 = at(h, 0), h1 = at(h, 1), h2 = at(h, 2), h3 = at(h, 3), datc = raw(0x34, 0xffff);
        boolean vcms = vcmsReady(), noHistory = h == null || h.length < 4 || (h0 == 0xffff && h1 == 0xffff);
        int c3 = at(co2, 3);
        if (noHistory) { s.whDrive = s.whClimate = s.whElec = s.whBatt = -1; }
        else {
            s.whClimate = h2 < 0 || h2 == 0xffff ? -1 : Math.max(0, h2 - Math.max(0, datc));
            s.whElec = h3 < 0 || h3 == 0xff ? -1 : h3 * 10;
            s.whBatt = c3 < 0 && datc < 0 ? -1 : Math.max(0, c3) * (vcms ? 100 : 10) + Math.max(0, datc);
        }
        s.readMotorHistory(h);
        Integer d = signed(0x25, 10);
        s.kwDrive = d != null ? d : Float.NaN;
        int b = raw(0x33, 0xffff), cl = raw(0x2a, 0xffff), e10 = at(eco, 10), el = raw(0x24, 0xffff), c2 = at(co2, 2);
        int b4 = Math.max(0, b) * 4;
        s.kwClimate = cl < 0 ? Float.NaN : Math.max(0f, (cl + Math.max(0, e10) - b4) / 100f);
        s.kwElec = el < 0 ? Float.NaN : el / 100f;
        s.kwBatt = b < 0 && c2 < 0 ? Float.NaN : (b4 + Math.max(0, c2) * (vcms ? 10 : 1)) / 100f;
        Log.i(TAG, "gen=" + gen + " vcms=" + vcms + " history=" + java.util.Arrays.toString(h) + " co2=" + java.util.Arrays.toString(co2)
                + " 0x25=" + read(0x25) + " 0x2a=" + cl + " 0x33=" + b + " 0x34=" + datc + " eco10=" + e10);
    }

    private static final java.util.HashMap<String, Integer> FLAGS = new java.util.HashMap<String, Integer>();

    /** HEVManager$HEVFlag field value by name (looked up once), else {@code fallback}. */
    private static int flag(String name, int fallback) {
        Integer f = FLAGS.get(name);
        if (f == null) {
            try { f = Class.forName("com.hkmc.hev.HEVManager$HEVFlag").getField(name).getInt(null); }
            catch (Throwable t) { f = fallback; }
            FLAGS.put(name, f);
        }
        return f;
    }

    /** BMS_EVENERGYCAPA (EV Routing's Car: 0x35, 2 Wh a step, 38700 = 77.4 kWh); kept once read, -1 outside 1-200 kWh. */
    private int capWh = -1;

    private int capacity() {
        if (capWh > 0) return capWh;
        int v = read(flag("BMS_EVENERGYCAPA", 0x35));
        if (v >= 500 && v <= 100000) capWh = v * 2;
        return capWh;
    }

    private long probeAt;
    private String probeLast;

    /** Charging power candidates the car may send (OBC_ACPWRDIS is 0.1 kW, the others not known yet): logged while charging for a car test. */
    private static final String[] CHARGE_PROBE = {"VCMS_PWRDIS", "OBC_ACPWRDIS", "VCRM_QCKCHRGPWR_CUSTOM",
            "UNIFICATION_CHARGING_CURRENT", "XEV_BATPWRSUM_KWH", "CHARGE_STATE_SOC_PC", "CHARGING_INTEGRATED_REM_TIME",
            "VCMS_CHRGINLETTYP", "OBC_CHRGINLETTYP"};

    Snapshot snapshot() {
        Snapshot s = new Snapshot();
        if (mgr == null) { s.error = error; return s; }
        int sr = read(DISPLAY_SOC);
        s.socRaw = sr >= 0 && sr <= 200 ? sr : -1;
        s.soc = half(sr);
        s.capWh = capacity();
        int e = read(ELECTRIC_DTE), t = read(TOTAL_DTE), packed = read(DTE_PACKED);
        s.dte = range(e, t, packed);
        s.tripUnit = read(TRIP_UNIT);
        s.chargeState = read(CHARGE_STATE);
        s.remMin = read(CHARGING_REM_TIME);
        s.targetSlow = half(read(TARGET_SOC_SLOW));
        s.targetQuick = half(read(TARGET_SOC_QUICK));
        s.fast = read(FAST_CHARGING);
        s.std = read(STD_CHA);
        int ac = s.std > 0 && s.fast <= 0 ? flag("OBC_ACPWRDIS", -1) : -1;
        if (ac >= 0) s.acKw = dev.ccnc.common.Charge.acPower(read(ac));
        s.odo = odo(read(ODOMETER));
        s.eco = read(ECO_LEVEL);
        s.dteSlow = dist(read(0x20));
        s.dteQuick = dist(read(0x21));
        energy(s);
        s.depart = schedule("getLastDepartTimeNClimateSet");
        s.offPeak = schedule("getLastEconomicChargeTime");
        s.live = s.soc >= 0 || s.dte >= 0;
        // About once a minute while charging (each read is a call to the HEV service); logged when the values change.
        long now = android.os.SystemClock.elapsedRealtime();
        if (s.charging() && (probeAt == 0 || now - probeAt >= 60000)) {
            probeAt = now;
            StringBuilder b = new StringBuilder("cap=").append(s.capWh).append(" soc=").append(s.socRaw);
            for (String n : CHARGE_PROBE) {
                int f = flag(n, -1);
                b.append(' ').append(n).append('=').append(f < 0 ? "?" : String.valueOf(read(f)));
            }
            String line = b.toString();
            if (!line.equals(probeLast)) Log.i(TAG, "charging " + line);
            probeLast = line;
        }
        Log.i(TAG, "wh drive=" + s.whDrive + " climate=" + s.whClimate + " elec=" + s.whElec + " batt=" + s.whBatt + " regen=" + s.whRegen
                + " kw drive=" + s.kwDrive + " climate=" + s.kwClimate + " elec=" + s.kwElec + " batt=" + s.kwBatt);
        Log.i(TAG, "range e=" + e + " t=" + t + " 0x26=" + packed);
        Log.i(TAG, "gen=" + generation() + " soc=" + s.soc + " dte=" + s.dte + " unit=" + s.tripUnit + " chg=" + s.chargeState + " rem=" + s.remMin
                + " tgt=" + s.targetSlow + "/" + s.targetQuick + " fast=" + s.fast + " std=" + s.std + " odo=" + s.odo + " eco=" + s.eco
                + " depart=" + java.util.Arrays.toString(s.depart) + " offpeak=" + java.util.Arrays.toString(s.offPeak));
        return s;
    }
}
