package dev.ccnc.common;

import android.content.Context;

/**
 * Screen-size helpers for the two Gen5W panels: the 10.25" unit (1920 x 720, what every ccNC screen was drawn for) and
 * the 8" unit (assumed 1280 x 720). Layouts take their widths from the real screen; screens that scale a 1920-wide
 * design by width keep their text and touch targets from shrinking below {@link #MIN_TEXT_K} of design size.
 * On a 1920-wide screen every value here is the same as before (k = 1).
 */
public final class Screen {
    private Screen() {}

    /** The design width every ccNC screen was drawn at. */
    public static final float DESIGN_W = 1920f;
    /** Text and touch targets never scale below this share of their 1920 design size (about 16 sp for 28 px text). */
    public static final float MIN_TEXT_K = 0.85f;

    /** Width of the screen in pixels. */
    public static int width(Context c) { return c.getResources().getDisplayMetrics().widthPixels; }

    /** True on a screen narrower than the 10.25" unit's (the 8" unit). */
    public static boolean narrow(Context c) { return width(c) < 1700; }

    /** The width scale for a 1920-wide design: 1 on the 10.25" unit, about 0.67 on the 8" unit. */
    public static float k(Context c) { return width(c) / DESIGN_W; }

    /** A layout scale {@code k} raised to the text floor: use for text sizes and touch targets, not for positions. */
    public static float textK(float k) { return k >= 1f ? k : Math.max(k, MIN_TEXT_K); }
}
