package dev.ccnc.settings.api;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.View;

import dev.ccnc.common.AmbientLight;
import dev.ccnc.common.Palette;

/**
 * Colour swatches for the ambient-light options; the name-to-colour table is shared with Quick Control
 * (dev.ccnc.common.AmbientLight).
 */
public final class AmbientColors {
    private AmbientColors() {}

    /** Swatch colours for an option label (1 = single, 2 = upper/lower, empty = custom), or null. */
    public static int[] of(String label) { return AmbientLight.of(label); }

    /** True when most labels of a radio group are colour names: then every row gets a swatch slot. */
    public static boolean isColourList(String[] labels) { return AmbientLight.isColourList(labels); }

    /** Round 40 px swatch (ring for unknown names). */
    public static View view(Context c, final int[] cols) {
        return new View(c) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF r = new RectF();
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight(), rad = Math.min(w, h) / 2f - 2f, cx = w / 2f, cy = h / 2f;
                r.set(cx - rad, cy - rad, cx + rad, cy + rad);
                p.setStyle(Paint.Style.FILL);
                p.setShader(null);
                if (cols == null) {
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2f); p.setColor(Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x66) : 0x66FFFFFF);
                    cv.drawCircle(cx, cy, rad, p);
                    return;
                }
                if (cols.length == 0) {
                    p.setShader(new SweepGradient(cx, cy, new int[]{0xFFFF3B3B, 0xFFFFD43B, 0xFF3CC864, 0xFF2FD4D0,
                            0xFF2C7BFF, 0xFF8E5CFF, 0xFFFF3B3B}, null));
                    cv.drawCircle(cx, cy, rad, p);
                } else if (cols.length == 1) {
                    p.setColor(cols[0]);
                    cv.drawCircle(cx, cy, rad, p);
                } else {
                    p.setColor(cols[0]); cv.drawArc(r, 180f, 180f, true, p);
                    p.setColor(cols[1]); cv.drawArc(r, 0f, 180f, true, p);
                }
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2f); p.setColor(Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x40) : 0x40FFFFFF);
                cv.drawCircle(cx, cy, rad, p);
            }
        };
    }
}
