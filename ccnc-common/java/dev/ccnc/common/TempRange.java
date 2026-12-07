package dev.ccnc.common;

/**
 * The temperature setpoints the car accepts, with LO below and HI above, chosen the way the stock climate app chooses
 * them (HKMC_Climate.odex ClimateInfoView.updateLowHighTemperature(), the same table as ClimateManager's OSD and the
 * framework's DATCService.checkVCRMTypeTemp()):
 * <ul>
 * <li>DATC {@code isNewTempRange()} true: 17-27 C, 62-82 F. On an EV the stock screen never shows LO or HI: O(I)
 * shows the end value itself (17.0 / 27.0, 62 / 82) for anything at or past an end, so the range simply stops there.
 * The owner's Ioniq 6 is this case (isNewTempRange true, isEV true).</li>
 * <li>Else an EV (feature com.hkmc.hardware.ev / ev2): the stock app sets no range and shows the car's value.</li>
 * <li>Else Europe (BuildInfo.REGION 3 or 10, or a "pdenpe" product in region 5): 15.5-29.5 C, 59-86 F.</li>
 * <li>Else: 17.5-31.5 C, 63-89 F.</li>
 * </ul>
 * The stock screen shows LO for a reading below the lowest setpoint and HI above the highest. Steps are 0.5 C or 1 F.
 *
 * <p>An EV off the new range keeps ccNC's earlier Celsius range (16-28.5 C) and uses 62-82 F. When the car's answers
 * are missing the range is 17.5-27 C / 63-82 F, inside every range above: on the "other" cars 17 C / 62 F is LO. The car clamps its own up/down requests, so a range narrower than the car's only
 * hides an end value; it never offers a bad one.
 *
 * <p>Values here are in the display unit: Celsius in 0.5 steps, Fahrenheit in whole degrees. The models keep Celsius.
 * Used by ccNC Climate and Home's Quick Control. Plain Java (Android only through reflection) so it can be tested
 * off the car: ccnc-climate/test/temp-range-test.sh. The car's answer to isNewTempRange is read by {@link DatcRange}.
 */
public final class TempRange {

    public final String name;
    public final float minC, maxC;
    public final int minF, maxF;
    /** LO and HI one step past the ends (false: the range stops at its ends, which show as numbers). */
    public final boolean loHi;

    private TempRange(String name, float minC, float maxC, int minF, int maxF) { this(name, minC, maxC, minF, maxF, true); }

    private TempRange(String name, float minC, float maxC, int minF, int maxF, boolean loHi) {
        this.name = name; this.minC = minC; this.maxC = maxC; this.minF = minF; this.maxF = maxF; this.loHi = loHi;
    }

    public static final TempRange NEW = new TempRange("new", 17f, 27f, 62, 82);
    /** The new range on an EV: no LO or HI, the ends show as numbers. */
    public static final TempRange NEW_EV = new TempRange("new-ev", 17f, 27f, 62, 82, false);
    public static final TempRange EU = new TempRange("eu", 15.5f, 29.5f, 59, 86);
    public static final TempRange OTHER = new TempRange("other", 17.5f, 31.5f, 63, 89);
    public static final TempRange EV = new TempRange("ev", 16f, 28.5f, 62, 82);
    /** Nothing answered yet (or the demo): inside every range above. */
    public static final TempRange SAFE = new TempRange("safe", 17.5f, 27f, 63, 82);

    /**
     * Stock order: new range, then EV, then region. Each argument is 1 yes, 0 no, anything else = not answered.
     * EV and region only count once the car has said it isn't on the new range.
     */
    public static TempRange pick(int newRange, int ev, int eu) {
        if (newRange == 1) return ev == 1 ? NEW_EV : NEW;
        if (newRange != 0) return SAFE;
        if (ev == 1) return EV;
        if (ev != 0) return SAFE;
        if (eu == 1) return EU;
        if (eu == 0) return OTHER;
        return SAFE;
    }

    public float step(boolean c) { return c ? 0.5f : 1f; }
    public float min(boolean c) { return c ? minC : minF; }
    public float max(boolean c) { return c ? maxC : maxF; }
    /** Where LO and HI are kept: one step past each end (the ends themselves when there is no LO / HI). */
    public float lo(boolean c) { return loHi ? min(c) - step(c) : min(c); }
    public float hi(boolean c) { return loHi ? max(c) + step(c) : max(c); }

    /** A Celsius model value in the display unit, on the unit's step. */
    public static float unit(float celsius, boolean c) {
        return c ? Math.round(celsius * 2f) / 2f : (float) Math.round(celsius * 9f / 5f + 32f);
    }

    public static float celsius(float unit, boolean c) { return c ? unit : (unit - 32f) * 5f / 9f; }

    /** Display-unit value held between LO and HI. */
    public float clampUnit(float u, boolean c) { return Math.max(lo(c), Math.min(hi(c), u)); }

    /** -1 LO, 1 HI, 0 a setpoint. */
    public int level(float celsius, boolean c) {
        float u = unit(celsius, c);
        if (!loHi) return 0;
        return u < min(c) ? -1 : u > max(c) ? 1 : 0;
    }

    /** What the screen shows: LO, HI, or the setpoint ("21.5" / "70"). */
    public String text(float celsius, boolean c) {
        int l = level(celsius, c);
        if (l < 0) return "LO";
        if (l > 0) return "HI";
        float u = clampUnit(unit(celsius, c), c);
        return c ? String.format(java.util.Locale.US, "%.1f", u) : String.valueOf(Math.round(u));
    }

    /** One step up (dir > 0) or down from this value, never past LO or HI. Celsius in, Celsius out. */
    public float next(float celsius, boolean c, int dir) {
        float u = clampUnit(unit(celsius, c), c);
        float n = clampUnit(u + (dir > 0 ? step(c) : -step(c)), c);
        return celsius(n, c);
    }

    /** The car's reading held between LO and HI (any value below the range is LO, as on the stock screen). */
    public float normalize(float celsius, boolean c) { return celsius(clampUnit(unit(celsius, c), c), c); }

    /** Up (+) or down (-) requests that take the car from one value to the other, counted between LO and HI. */
    public int steps(float fromC, float toC, boolean c) {
        float a = clampUnit(unit(fromC, c), c), b = clampUnit(unit(toC, c), c);
        return Math.round((b - a) / step(c));
    }

    /** Where n steps from this value end up, between LO and HI. Celsius in, Celsius out. */
    public float moved(float fromC, int n, boolean c) {
        return celsius(clampUnit(clampUnit(unit(fromC, c), c) + n * step(c), c), c);
    }

    /** Same setpoint on screen (two readings of LO are the same, whatever number the car used for it). */
    public boolean same(float aC, float bC, boolean c) { return steps(aC, bC, c) == 0; }

    /** The stock app's isEV() (ClimateManager): feature com.hkmc.hardware.ev2 or ev. 1 / 0, -1 when it can't be asked. */
    public static int isEv() {
        try {
            java.lang.reflect.Method has = Class.forName("com.hkmc.Feature").getMethod("hasFeature", String.class);
            return (Boolean) has.invoke(null, "com.hkmc.hardware.ev2") || (Boolean) has.invoke(null, "com.hkmc.hardware.ev") ? 1 : 0;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** The stock app's isEU() (climate.an): BuildInfo.REGION 3 or 10, or a "pdenpe" product in region 5. -1 unknown. */
    public static int isEu() {
        try {
            int region = Class.forName("com.hkmc.BuildInfo").getField("REGION").getInt(null);
            Object p = Class.forName("android.os.Build").getField("PRODUCT").get(null);
            String prod = p == null ? "" : p.toString();
            return region == 3 || region == 10 || (prod.contains("pdenpe") && region == 5) ? 1 : 0;
        } catch (Throwable t) {
            return -1;
        }
    }

    @Override public String toString() {
        return name + " " + minC + "-" + maxC + " C / " + minF + "-" + maxF + " F";
    }
}
