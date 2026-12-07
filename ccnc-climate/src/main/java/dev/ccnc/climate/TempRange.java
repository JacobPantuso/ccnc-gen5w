package dev.ccnc.climate;

/**
 * The temperature setpoints the car accepts, with LO below and HI above, chosen the way the stock climate app chooses
 * them (HKMC_Climate.odex ClimateInfoView.updateLowHighTemperature(), the same table as ClimateManager's OSD and the
 * framework's DATCService.checkVCRMTypeTemp()):
 * <ul>
 * <li>DATC {@code isNewTempRange()} true: 17-27 C, 62-82 F.</li>
 * <li>Else an EV (feature com.hkmc.hardware.ev / ev2): the stock app sets no range and shows the car's value.</li>
 * <li>Else Europe (BuildInfo.REGION 3 or 10, or a "pdenpe" product in region 5): 15.5-29.5 C, 59-86 F.</li>
 * <li>Else: 17.5-31.5 C, 63-89 F.</li>
 * </ul>
 * The stock screen shows LO for a reading below the lowest setpoint and HI above the highest. Steps are 0.5 C or 1 F.
 *
 * <p>The EV case keeps ccNC's earlier Celsius range (16-28.5 C, which works on the owner's Ioniq 6) and uses
 * 62-82 F; when the car's answers are missing the range is the narrow 17-27 C / 62-82 F. The car clamps its own
 * up/down requests, so a range narrower than the car's only hides an end value; it never sends a bad one.
 *
 * <p>Values here are in the display unit: Celsius in 0.5 steps, Fahrenheit in whole degrees. The model keeps Celsius.
 * Plain Java (no Android) so it can be tested off the car: test/temp-range-test.sh.
 */
final class TempRange {

    final String name;
    final float minC, maxC;
    final int minF, maxF;

    private TempRange(String name, float minC, float maxC, int minF, int maxF) {
        this.name = name; this.minC = minC; this.maxC = maxC; this.minF = minF; this.maxF = maxF;
    }

    static final TempRange NEW = new TempRange("new", 17f, 27f, 62, 82);
    static final TempRange EU = new TempRange("eu", 15.5f, 29.5f, 59, 86);
    static final TempRange OTHER = new TempRange("other", 17.5f, 31.5f, 63, 89);
    static final TempRange EV = new TempRange("ev", 16f, 28.5f, 62, 82);
    /** Nothing answered yet (or the demo): the narrowest range any car above uses. */
    static final TempRange SAFE = new TempRange("safe", 17f, 27f, 62, 82);

    /**
     * Stock order: new range, then EV, then region. Each argument is 1 yes, 0 no, anything else = not answered.
     * EV and region only count once the car has said it isn't on the new range.
     */
    static TempRange pick(int newRange, int ev, int eu) {
        if (newRange == 1) return NEW;
        if (newRange != 0) return SAFE;
        if (ev == 1) return EV;
        if (ev != 0) return SAFE;
        if (eu == 1) return EU;
        if (eu == 0) return OTHER;
        return SAFE;
    }

    float step(boolean c) { return c ? 0.5f : 1f; }
    float min(boolean c) { return c ? minC : minF; }
    float max(boolean c) { return c ? maxC : maxF; }
    /** Where LO and HI are kept: one step past each end. */
    float lo(boolean c) { return min(c) - step(c); }
    float hi(boolean c) { return max(c) + step(c); }

    /** A Celsius model value in the display unit, on the unit's step. */
    static float unit(float celsius, boolean c) {
        return c ? Math.round(celsius * 2f) / 2f : (float) Math.round(celsius * 9f / 5f + 32f);
    }

    static float celsius(float unit, boolean c) { return c ? unit : (unit - 32f) * 5f / 9f; }

    /** Display-unit value held between LO and HI. */
    float clampUnit(float u, boolean c) { return Math.max(lo(c), Math.min(hi(c), u)); }

    /** -1 LO, 1 HI, 0 a setpoint. */
    int level(float celsius, boolean c) {
        float u = unit(celsius, c);
        return u < min(c) ? -1 : u > max(c) ? 1 : 0;
    }

    /** What the screen shows: LO, HI, or the setpoint ("21.5" / "70"). */
    String text(float celsius, boolean c) {
        int l = level(celsius, c);
        if (l < 0) return "LO";
        if (l > 0) return "HI";
        float u = unit(celsius, c);
        return c ? String.format(java.util.Locale.US, "%.1f", u) : String.valueOf(Math.round(u));
    }

    /** One step up (dir > 0) or down from this value, never past LO or HI. Celsius in, Celsius out. */
    float next(float celsius, boolean c, int dir) {
        float u = clampUnit(unit(celsius, c), c);
        float n = clampUnit(u + (dir > 0 ? step(c) : -step(c)), c);
        return celsius(n, c);
    }

    /** The car's reading held between LO and HI (any value below the range is LO, as on the stock screen). */
    float normalize(float celsius, boolean c) { return celsius(clampUnit(unit(celsius, c), c), c); }

    /** Up (+) or down (-) requests that take the car from one value to the other, counted between LO and HI. */
    int steps(float fromC, float toC, boolean c) {
        float a = clampUnit(unit(fromC, c), c), b = clampUnit(unit(toC, c), c);
        return Math.round((b - a) / step(c));
    }

    /** Where n steps from this value end up, between LO and HI. Celsius in, Celsius out. */
    float moved(float fromC, int n, boolean c) {
        return celsius(clampUnit(clampUnit(unit(fromC, c), c) + n * step(c), c), c);
    }

    /** Same setpoint on screen (two readings of LO are the same, whatever number the car used for it). */
    boolean same(float aC, float bC, boolean c) { return steps(aC, bC, c) == 0; }

    @Override public String toString() {
        return name + " " + minC + "-" + maxC + " C / " + minF + "-" + maxF + " F";
    }
}
