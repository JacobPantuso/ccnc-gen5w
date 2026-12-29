package dev.ccnc.common;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

/** A small outlined label beside or under a name, in the style of Automation's BETA. */
public final class Chip {
    private Chip() {}

    public static final String EXPERIMENTAL = "EXPERIMENTAL";

    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF R = new RectF();

    /** Draws it from x, centred on cy, no wider than {@code max}. UI thread only. */
    public static void draw(Canvas c, String s, float x, float cy, float size, float max, Typeface face, int color) {
        s = Lang.part(s);
        P.setTypeface(face);
        P.setTextSize(size);
        float w = P.measureText(s) + size * 1.4f;
        if (w > max) { size *= max / w; P.setTextSize(size); w = max; }
        float h = size * 1.76f, line = Math.max(1f, size * 0.088f);
        R.set(x + line / 2, cy - h / 2, x + w - line / 2, cy + h / 2);
        P.setStyle(Paint.Style.STROKE);
        P.setStrokeWidth(line);
        P.setColor(color);
        P.setAlpha(P.getAlpha() * 0xB3 / 255);
        c.drawRoundRect(R, h / 2, h / 2, P);
        P.setStyle(Paint.Style.FILL);
        P.setColor(color);
        c.drawText(s, x + (w - P.measureText(s)) / 2, cy - (P.ascent() + P.descent()) / 2, P);
    }
}
