package dev.ccnc.common;

/**
 * Creta fork: the Hyundai Creta Electric (India, firmware product SU2IEV). The few places where this car needs other
 * values than upstream's (climate encodings seen on the car, settings writes limited to confirmed items) ask this.
 * Everything else is upstream ccNC unchanged. See creta/README in this branch for the list of differences.
 */
public final class Creta {
    private Creta() {}

    private static Boolean is;

    /** True on the Creta Electric (ro.build.product starts with SU2IEV). */
    public static synchronized boolean is() {
        if (is == null) {
            String p = "";
            try {
                Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class)
                        .invoke(null, "ro.build.product", "");
                if (v != null) p = ((String) v).trim();
            } catch (Throwable ignored) { }
            is = p.toUpperCase(java.util.Locale.US).startsWith("SU2IEV");
        }
        return is;
    }

    /** HEVManager$HEVFlag ids for the Creta's range: packed range frame, and the car's "don't show the range" bit. */
    public static final int ADDED_DIST_DATC_OFF = 0x26, DISPLAY_DTE_OFF = 0x27;

    /**
     * The range the car shows, from HEVManager.getHEVStatus(ADDED_DIST_DATC_OFF) and (DISPLAY_DTE_OFF). The Creta
     * never sends ELECTRIC_DTE (0x9 reads 0, TOTAL_DTE 0xb 65535: HEVService never logs a set for either); its stock
     * EV3 app (a.f.g) takes the range from this packed frame instead: bits 8..23 = the range now, in km, bits 0..7 =
     * the extra km with the climate off. Its screen shows "---" while DISPLAY_DTE_OFF is 1 and converts km to miles
     * (x 0.6213592) when the trip unit is 2. Car logs: EV3's own "dte_cur" equals bits 8..23 (46082 -> 180, 72465 -> 283)
     * and HSCAN's ableDriveDistance(km) at the same battery level reads the same (147 at 36.5 %, 180-183 at 55 %).
     *
     * @return the range in the trip unit, or -1 when the car reports none (no frame yet, 0 at start-up, or hidden)
     */
    public static int range(int packed, int dteOff, int tripUnit) {
        if (dteOff == 1 || packed <= 0) return -1;
        int km = (packed >> 8) & 0xFFFF;
        if (km > 1000) return -1;   // not a range (no Creta goes 1000 km)
        return tripUnit == 2 ? Math.round(km * 0.6213592f) : km;
    }
}
