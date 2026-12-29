package dev.ccnc.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/** One row of colour swatches with their names; the first is "Off" (an empty circle with a slash). */
final class Swatches extends View {
    interface Pick { void onPick(int i); }

    private final int[] colours;
    private final String[] names;
    private final Pick pick;
    private final float dp;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int selected;

    Swatches(Context c, int[] colours, String[] names, int selected, Pick pick) {
        super(c);
        this.colours = colours; this.names = names; this.selected = selected; this.pick = pick;
        dp = c.getResources().getDisplayMetrics().density;
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(13 * dp);
        t.setTypeface(Fonts.get(c, Fonts.REGULAR));
        setSoundEffectsEnabled(false);
    }

    @Override protected void onMeasure(int wm, int hm) {
        setMeasuredDimension(MeasureSpec.getSize(wm), (int) (96 * dp));
    }

    private float cell() { return getWidth() / (float) colours.length; }

    @Override protected void onDraw(Canvas c) {
        float cw = cell(), r = Math.min(cw * 0.36f, 26 * dp), cy = 8 * dp + r + 4 * dp;
        for (int i = 0; i < colours.length; i++) {
            float cx = cw * i + cw / 2;
            if (i == selected) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3 * dp);
                p.setColor(Palette.ACCENT);
                c.drawCircle(cx, cy, r + 5 * dp, p);
            }
            p.setStyle(Paint.Style.FILL);
            if (colours[i] == 0) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2 * dp);
                p.setColor(Palette.SUBTEXT);
                c.drawCircle(cx, cy, r, p);
                c.drawLine(cx - r * 0.6f, cy + r * 0.6f, cx + r * 0.6f, cy - r * 0.6f, p);
            } else {
                p.setColor(colours[i]);
                c.drawCircle(cx, cy, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1, dp));
                p.setColor(Palette.BORDER);
                c.drawCircle(cx, cy, r, p);
            }
            t.setColor(i == selected ? Palette.TEXT : Palette.SUBTEXT);
            c.drawText(dev.ccnc.common.Lang.part(names[i]), cx, cy + r + 24 * dp, t);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            int i = Math.max(0, Math.min(colours.length - 1, (int) (e.getX() / cell())));
            selected = i;
            invalidate();
            Chrome.beep(getContext());
            pick.onPick(i);
        }
        return true;
    }
}
