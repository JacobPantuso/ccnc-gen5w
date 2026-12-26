package dev.ccnc.common;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * The HV battery's temperature as ccNC shows it, shared by ccNC Setup's Battery Conditioning tab and ccNC Home's
 * Quick Control widget: the status bands, their words and colours, and the battery-with-thermometer icon.
 *
 * The bands are ccNC's, from E-GMP charging behaviour: DC power is cut hard below about 5 C, still limited below 20 C
 * (Hyundai quotes its charge times at a 25 C pack), full between 20 and 40 C, and the pack starts protecting itself
 * from about 45-50 C.
 */
public final class PackTemp {
    private PackTemp() { }

    /** Status bands, in C: below COLD Cold, below COOL Cool, below WARM Normal, below HOT Warm, else Hot. */
    public static final int COLD = 5, COOL = 20, WARM = 40, HOT = 50;
    public static final String[] WORDS = {"Cold", "Cool", "Normal", "Warm", "Hot"};
    private static final int[] COLOURS = {0xFF5AA9FF, 0xFF7FD3F0, 0, 0xFFFFB547, 0xFFFF6A5C};   // 0: the accent

    /** 0 Cold .. 4 Hot. */
    public static int band(int c) { return c < COLD ? 0 : c < COOL ? 1 : c < WARM ? 2 : c < HOT ? 3 : 4; }

    /** The band's colour; {@code unknown} for band -1. */
    public static int colour(int band, int unknown) {
        if (band < 0 || band >= COLOURS.length) return unknown;
        return COLOURS[band] != 0 ? COLOURS[band] : Palette.ACCENT;
    }

    /**
     * Battery outline with a thermometer, ccNC line style, in the box (x, y, w, h): the pack fills by band (Cold 1 of
     * 5 .. Normal full .. Hot full), three accent heat lines above it while conditioning. {@code s} scales the line
     * widths (1 at ccNC's 1920 x 720 pixels).
     */
    public static void icon(Canvas cv, Paint p, float x, float y, float w, float h, float s, int band, int colour,
                            boolean running, int line) {
        RectF r = new RectF();
        float st = 3f * s;
        cv.save();
        cv.translate(x, y);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(st);
        p.setColor(line);
        r.set(st, h * 0.18f, w * 0.66f, h * 0.82f);
        cv.drawRoundRect(r, 5 * s, 5 * s, p);
        p.setStyle(Paint.Style.FILL);
        r.set(w * 0.66f + s, h * 0.38f, w * 0.66f + 6 * s, h * 0.62f);
        cv.drawRoundRect(r, 2 * s, 2 * s, p);
        if (band >= 0) {
            int[] fill = {1, 3, 5, 5, 5};
            float x0 = st + 4 * s, x1 = w * 0.66f - 4 * s, seg = (x1 - x0) / 5f;
            p.setColor(colour);
            for (int i = 0; i < fill[band]; i++) {
                r.set(x0 + i * seg + s, h * 0.18f + 6 * s, x0 + (i + 1) * seg - 2 * s, h * 0.82f - 6 * s);
                cv.drawRect(r, p);
            }
        }
        // thermometer, right of the terminal
        float tx = w * 0.88f, top = h * 0.08f, bulbY = h * 0.78f, rad = h * 0.12f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * s);
        p.setColor(line);
        r.set(tx - rad * 0.55f, top, tx + rad * 0.55f, bulbY - rad * 0.6f);
        cv.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(band >= 0 ? colour : line);
        cv.drawCircle(tx, bulbY, rad, p);
        float level = band < 0 ? 0.3f : new float[]{0.2f, 0.4f, 0.6f, 0.8f, 1f}[band];
        r.set(tx - rad * 0.25f, bulbY - (bulbY - top - rad * 0.6f) * level, tx + rad * 0.25f, bulbY);
        cv.drawRect(r, p);
        if (running) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.5f * s);
            p.setColor(Palette.ACCENT);
            for (int i = 0; i < 3; i++) {
                float cx = w * (0.14f + i * 0.18f);
                cv.drawLine(cx, 0, cx, h * 0.12f, p);
            }
        }
        cv.restore();
    }
}
