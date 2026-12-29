package dev.ccnc.storage;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;
import dev.ccnc.common.menu.Look;

/**
 * The painted parts of ccNC Storage, from the theme's colours (read at draw time, so a theme change applies):
 * a list row with a title, a value at the right, a bar and an optional line under it, and the ring picture for the
 * guide area.
 */
final class Bars {
    private Bars() {}

    /** Low on space: the bar turns this colour. */
    static final int LOW = 0xFFE5534B;

    /**
     * Internal Storage (/data) with less than 10 % or 300 MB free. Only /data: System is full by design (a
     * read-only image) and the Cache area isn't what installs run out of.
     */
    static boolean low(Scan.Area a) {
        return a.path.equals("/data") && (a.free < a.total / 10 || a.free < 300L * 1024 * 1024);
    }

    /** One list row: title and value on top, the bar, then sub (may be null). Height: {@link #height}. */
    static final class Row extends View {
        private final String title, value, sub;
        private final float fraction;
        private final boolean warn;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Row(Context c, String title, String value, float fraction, String sub, boolean warn) {
            super(c);
            this.title = dev.ccnc.common.Lang.part(title); this.value = dev.ccnc.common.Lang.part(value); this.sub = dev.ccnc.common.Lang.part(sub); this.warn = warn;
            this.fraction = Math.max(0f, Math.min(1f, fraction));
        }

        static int height(boolean sub) { return sub ? 168 : 124; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), left = 44, right = w - 50;
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(Look.TITLE_PX);
            p.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
            p.setColor(Look.fg());
            p.setTextAlign(Paint.Align.LEFT);
            c.drawText(title, left, 52, p);
            p.setTypeface(Fonts.get(getContext(), Fonts.NUMERIC_SEMIBOLD));
            p.setTextAlign(Paint.Align.RIGHT);
            p.setColor(warn ? LOW : Look.fg());
            c.drawText(value, right, 52, p);

            r.set(left, 74, right, 86);
            p.setColor(Popup.softFill());
            c.drawRoundRect(r, 6, 6, p);
            if (fraction > 0) {
                r.right = left + Math.max(12, (right - left) * fraction);
                p.setColor(warn ? LOW : Palette.ACCENT);
                c.drawRoundRect(r, 6, 6, p);
            }

            if (sub != null) {
                p.setTextAlign(Paint.Align.LEFT);
                p.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
                p.setTextSize(Look.SUB_PX);
                p.setColor(Look.sub());
                c.drawText(sub, left, 132, p);
            }
            p.setColor(Look.line());
            c.drawRect(0, getHeight() - 1, w, getHeight(), p);
        }
    }

    /** The guide-area picture (452 x 508): a ring of how full the area is, with the free space in the middle. */
    static Bitmap ring(Context ctx, Scan.Area a) {
        Bitmap b = Bitmap.createBitmap(452, 508, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = 226, cy = 230, rad = 170, stroke = 30;
        RectF o = new RectF(cx - rad, cy - rad, cx + rad, cy + rad);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(Popup.softFill());
        c.drawArc(o, 0, 360, false, p);
        float used = a.total > 0 ? (float) a.used() / a.total : 0;
        if (used > 0) {
            p.setColor(low(a) ? LOW : Palette.ACCENT);
            c.drawArc(o, -90, Math.max(2, 360 * used), false, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Fonts.get(ctx, Fonts.NUMERIC_SEMIBOLD));
        p.setTextSize(64);
        p.setColor(low(a) ? LOW : Look.fg());
        c.drawText(Scan.size(a.free), cx, cy + 10, p);
        p.setTypeface(Fonts.get(ctx, Fonts.REGULAR));
        p.setTextSize(Look.SUB_PX + 4);
        p.setColor(Look.sub());
        c.drawText(dev.ccnc.common.Lang.part("Free"), cx, cy + 60, p);
        p.setTextSize(Look.SUB_PX);
        c.drawText(dev.ccnc.common.Lang.part(a.label), cx, cy + rad + 70, p);
        return b;
    }
}
