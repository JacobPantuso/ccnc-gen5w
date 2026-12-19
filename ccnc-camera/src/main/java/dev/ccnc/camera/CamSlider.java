package dev.ccnc.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

import dev.ccnc.common.NinePatchArt;

/**
 * ccNC's camera slider (its own track, fill and centre mark art): a value from {@code min} to {@code max}, 0 marked
 * in the middle. Tap or drag to set it; {@link Change} hears each new value.
 */
final class CamSlider extends View {
    interface Change { void onChange(int v); }

    private final int min, max;
    private final Change change;
    private final Drawable track, fill;
    private final Bitmap mark;
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int value;

    CamSlider(Context c, int min, int max, int value, Change change) {
        super(c);
        this.min = min; this.max = max; this.value = value; this.change = change;
        track = NinePatchArt.patch(c, "cam/cam_bg_slider_bg_bar_n.9");
        fill = NinePatchArt.patch(c, "cam/cam_bg_slider_bar_n.9");
        mark = NinePatchArt.bitmap(c, "cam/cam_ic_slider_divider_n");
        knob.setColor(0xFFFFFFFF);
    }

    void set(int v) { value = Math.max(min, Math.min(max, v)); invalidate(); }

    private float x(int v) { float pad = 16; return pad + (getWidth() - 2 * pad) * (v - min) / (float) (max - min); }

    @Override protected void onDraw(Canvas c) {
        int cy = getHeight() / 2, h = 10, pad = 16;
        if (track != null) { track.setBounds(pad, cy - h / 2, getWidth() - pad, cy + h / 2); track.draw(c); }
        int fx = (int) x(value);
        if (fill != null && fx > pad + 2) { fill.setBounds(pad, cy - h / 2, fx, cy + h / 2); fill.draw(c); }
        if (mark != null) c.drawBitmap(mark, x(0) - mark.getWidth() / 2f, cy - mark.getHeight() / 2f, null);
        c.drawCircle(fx, cy, 14, knob);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_UP) {
            getParent().requestDisallowInterceptTouchEvent(true);
            float pad = 16, f = (e.getX() - pad) / (getWidth() - 2 * pad);
            int v = Math.round(min + Math.max(0, Math.min(1, f)) * (max - min));
            if (v != value) { value = v; invalidate(); change.onChange(v); }
            return true;
        }
        return super.onTouchEvent(e);
    }
}
