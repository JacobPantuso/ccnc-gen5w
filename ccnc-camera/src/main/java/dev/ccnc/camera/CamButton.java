package dev.ccnc.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

import dev.ccnc.common.NinePatchArt;

/**
 * A ccNC camera button: ccNC's own 100 x 100 button art (assets/ccnc/ui/cam, from the ccNC camera app) with its icon
 * on top, centred in the cell. States as in ccNC: _n normal, _p pressed, _s selected (background); icons _n / _s.
 */
final class CamButton extends View {
    private final String bg;      // e.g. "cam_btn_close_bg", or null (icon only)
    private String icon;          // e.g. "cam_ic_rear_02", with or without states
    private final boolean iconStates;
    private final int size;       // the art's size, px (ccNC draws at 1:1 on a 1920 x 720 screen)
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect r = new Rect();
    private boolean selected, pressed;

    CamButton(Context c, String bg, String icon, boolean iconStates, int size) {
        super(c);
        this.bg = bg; this.icon = icon; this.iconStates = iconStates; this.size = size;
        setClickable(true);
        setSoundEffectsEnabled(false);
    }

    void setIcon(String icon) { this.icon = icon; invalidate(); }
    void setOn(boolean on) { selected = on; invalidate(); }

    static Bitmap art(Context c, String name) { return NinePatchArt.bitmap(c, "cam/" + name); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: pressed = true; invalidate(); break;
            case MotionEvent.ACTION_MOVE:
                boolean in = e.getX() >= 0 && e.getY() >= 0 && e.getX() < getWidth() && e.getY() < getHeight();
                if (in != pressed) { pressed = in; invalidate(); }
                break;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: pressed = false; invalidate(); break;
        }
        return super.onTouchEvent(e);
    }

    @Override protected void onDraw(Canvas c) {
        int l = (getWidth() - size) / 2, t = (getHeight() - size) / 2;
        r.set(l, t, l + size, t + size);
        if (bg != null) {
            Bitmap b = art(getContext(), bg + (pressed ? "_p" : selected ? "_s" : "_n"));
            if (b != null) c.drawBitmap(b, null, r, paint);
        }
        if (icon != null) {
            Bitmap i = art(getContext(), iconStates ? icon + (selected || pressed ? "_s" : "_n") : icon);
            if (i == null && iconStates) i = art(getContext(), icon + "_n");
            if (i != null) {
                int il = (getWidth() - i.getWidth()) / 2, it = (getHeight() - i.getHeight()) / 2;
                c.drawBitmap(i, il, it, paint);
            }
        }
    }
}
