package dev.ccnc.common;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/**
 * A theme's wallpaper made ready for one window size: centre-cropped, with the bottom shade already on it, opaque.
 * A background then draws one picture instead of a scaled picture and a see-through layer over the whole screen.
 * The wallpaper it is made from isn't kept (at 1920x720 the shade is drawn into it, so there is only ever one copy).
 */
public final class Backdrop {
    private Backdrop() {}

    /** The last one made, kept between screens; others (another window size) live as long as a view draws them. */
    private static Bitmap last;
    private static final Map<String, WeakReference<Bitmap>> made = new HashMap<String, WeakReference<Bitmap>>();

    /** w x h, or null when there's no such wallpaper or no memory for it (the caller then draws it in layers). */
    public static synchronized Bitmap get(Context c, String wallpaper, int shade, int w, int h) {
        if (wallpaper == null || w <= 0 || h <= 0) return null;
        String key = wallpaper + "|" + shade + "|" + w + "x" + h;
        WeakReference<Bitmap> r = made.get(key);
        Bitmap b = r == null ? null : r.get();
        if (b == null) {
            try {
                b = make(Art.wallpaperOnce(c, wallpaper), shade, w, h);
            } catch (Throwable t) {   // out of memory
                android.util.Log.w("ccnc", "background: " + t);
                b = null;
            }
            if (b == null) return null;
            java.util.Iterator<WeakReference<Bitmap>> it = made.values().iterator();
            while (it.hasNext()) if (it.next().get() == null) it.remove();
            made.put(key, new WeakReference<Bitmap>(b));
        }
        last = b;
        return b;
    }

    private static Bitmap make(Bitmap src, int shade, int w, int h) {
        if (src == null) return null;
        Bitmap out = src;
        Canvas c;
        if (src.getWidth() == w && src.getHeight() == h && src.isMutable()) {
            c = new Canvas(src);
        } else {
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            c = new Canvas(out);
            float k = Math.max(w / (float) src.getWidth(), h / (float) src.getHeight());
            float bw = src.getWidth() * k, bh = src.getHeight() * k;
            c.drawBitmap(src, null, new RectF((w - bw) / 2f, (h - bh) / 2f, (w + bw) / 2f, (h + bh) / 2f),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            src.recycle();   // read for this only (Art.wallpaperOnce), nothing else has it
        }
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, h * 0.55f, 0, h, shade & 0x00FFFFFF, shade, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        c.setBitmap(null);
        out.setHasAlpha(false);
        return out;
    }

    /**
     * Drops an activity's own window background once a full-screen ccNC background covers it, so the screen isn't
     * filled twice on every frame. Only an opaque one, and only while the view really covers the whole window (it is
     * put back otherwise, such as with the stock keyboard's space taken off). Overlay and dialog windows are left alone.
     * One per background view; call {@link #check} when its size changes.
     */
    public static final class Cover implements Runnable {
        private final android.view.View v;
        private android.graphics.drawable.Drawable dropped;
        private int droppedVersion;

        public Cover(android.view.View v) { this.v = v; }

        /** After this layout pass: the window's size and the view's place are known then. */
        public void check() { v.removeCallbacks(this); v.post(this); }

        @Override public void run() {
            if (!(v.getContext() instanceof android.app.Activity)) return;
            android.view.Window win = ((android.app.Activity) v.getContext()).getWindow();
            android.view.View decor = win == null ? null : win.peekDecorView();
            if (decor == null || v.getRootView() != decor) return;
            int[] at = new int[2];
            v.getLocationInWindow(at);
            boolean covers = v.isShown() && at[0] <= 0 && at[1] <= 0
                    && at[0] + v.getWidth() >= decor.getWidth() && at[1] + v.getHeight() >= decor.getHeight();
            android.graphics.drawable.Drawable now = decor.getBackground();
            if (covers && now != null && now.getOpacity() == android.graphics.PixelFormat.OPAQUE) {
                dropped = now;
                droppedVersion = Palette.VERSION;
                win.setBackgroundDrawable(null);
            } else if (!covers && now == null && dropped != null) {
                win.setBackgroundDrawable(droppedVersion == Palette.VERSION ? dropped : new android.graphics.drawable.ColorDrawable(Palette.BG[0]));
                dropped = null;
            }
        }
    }

    /** With the theme's other pictures (Art.flush): a pack installed again keeps its file names. */
    static synchronized void flush() {
        last = null;
        made.clear();
    }
}
