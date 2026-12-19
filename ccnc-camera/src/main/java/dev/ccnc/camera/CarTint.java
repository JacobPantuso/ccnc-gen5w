package dev.ccnc.camera;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import dev.ccnc.common.Palette;

/**
 * The car colour over the surround view's top-view car. The car in the picture is drawn by the camera module, so
 * this is a see-through layer of the chosen colour laid over it: the module's shading still shows through. Where the
 * car sits depends on the module and the layout, so its place is set by hand once per layout (adjust mode: drag it
 * to move, drag the dot to resize) and kept as fractions of the picture.
 */
final class CarTint extends View {
    private static final int ALPHA = 0xB4;
    private final SharedPreferences prefs;
    private final float dp;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private int colour;        // 0 = off
    private boolean adjust, placed;
    private float downX, downY;
    private RectF start;
    private boolean resizing;
    private RectF fallback;
    private String key = "";     // the view's saved place, by its module code

    CarTint(Context c) {
        super(c);
        prefs = c.getSharedPreferences("tint", Context.MODE_PRIVATE);
        dp = c.getResources().getDisplayMetrics().density;
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(2 * dp);
        edge.setPathEffect(new DashPathEffect(new float[]{10 * dp, 8 * dp}, 0));
    }

    /** Where to start before the owner has placed it (view coordinates). */
    void fallback(RectF r) { fallback = r; placed = false; invalidate(); }

    void setColour(int argb) { colour = argb; invalidate(); }

    /** The view changed (its module code, Svm.FRONT / REAR): its own saved place. */
    void setLayout(int view) {
        String k = view + "_";
        if (k.equals(key)) return;
        key = k; placed = false; invalidate();
    }

    boolean adjusting() { return adjust; }

    void setAdjust(boolean on) {
        adjust = on;
        setClickable(on);
        if (!on) save();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        placed = false;
    }

    private void place() {
        if (placed || getWidth() == 0) return;
        float w = getWidth(), h = getHeight();
        if (prefs.contains(key + "l")) {
            box.set(prefs.getFloat(key + "l", 0) * w, prefs.getFloat(key + "t", 0) * h,
                    prefs.getFloat(key + "r", 0) * w, prefs.getFloat(key + "b", 0) * h);
        } else if (fallback != null) {
            box.set(fallback);
        } else {
            box.set(DemoFeed.car(w, h));
        }
        placed = true;
    }

    private void save() {
        float w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        prefs.edit().putFloat(key + "l", box.left / w).putFloat(key + "t", box.top / h)
                .putFloat(key + "r", box.right / w).putFloat(key + "b", box.bottom / h).apply();
    }

    @Override protected void onDraw(Canvas c) {
        place();
        if (colour == 0 && !adjust) return;
        float r = box.width() * 0.4f;
        if (colour != 0) {
            fill.setColor(Palette.alpha(colour, ALPHA));
            c.drawRoundRect(box, r, r, fill);
        }
        if (adjust) {
            edge.setColor(Palette.ACCENT);
            c.drawRoundRect(box, r, r, edge);
            fill.setColor(Palette.ACCENT);
            c.drawCircle(box.right, box.bottom, 12 * dp, fill);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!adjust) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                start = new RectF(box);
                resizing = Math.hypot(downX - box.right, downY - box.bottom) < 40 * dp;
                if (!resizing && !box.contains(downX, downY)) { start = null; return true; }   // not on the box
                return true;
            case MotionEvent.ACTION_MOVE: {
                if (start == null) return true;
                float dx = e.getX() - downX, dy = e.getY() - downY;
                if (resizing) {
                    box.right = Math.max(start.left + 40 * dp, Math.min(getWidth(), start.right + dx));
                    box.bottom = Math.max(start.top + 60 * dp, Math.min(getHeight(), start.bottom + dy));
                } else {
                    dx = Math.max(-start.left, Math.min(getWidth() - start.right, dx));
                    dy = Math.max(-start.top, Math.min(getHeight() - start.bottom, dy));
                    box.set(start.left + dx, start.top + dy, start.right + dx, start.bottom + dy);
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (start != null) save();
                return true;
        }
        return true;
    }
}
