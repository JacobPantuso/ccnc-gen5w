package dev.ccnc.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;

/**
 * The live picture over the Map card: another app draws into its texture. A view of the page (it scrolls with it and
 * takes no touches: they land on the card underneath), cut to the card's outline. Until there is a picture it draws
 * nothing, so the card's own drawing shows. Calls to the other app never run on the UI thread, and the texture is kept
 * until that app has been told to stop.
 */
final class MapPane extends FrameLayout implements TextureView.SurfaceTextureListener {

    /** attach / detach run on {@link #io}, in order. */
    interface Source {
        int width();
        int height();
        void attach(Surface s);
        void detach();
        /** The source says its picture may be seen. */
        boolean showing();
        /** Frames before the picture is uncovered (a source whose first can be blank asks for more). */
        int frames();
    }

    interface Overlay { void draw(Canvas c, RectF r); }

    private static Handler io;
    static synchronized Handler io() {
        if (io == null) { HandlerThread t = new HandlerThread("ccncMap"); t.start(); io = new Handler(t.getLooper()); }
        return io;
    }

    /** At most this much of the picture is cut away to fill the card; a card further from its shape shows all of it. */
    private static final float MAX_CROP = 0.12f;

    private final float dp;
    private final Overlay overlay;
    private final Path clip = new Path();
    private final RectF box = new RectF();
    private Source source, using;
    private Surface surface;
    private TextureView map;
    private boolean active, live;
    private int frames;

    MapPane(Context c, Overlay o) {
        super(c);
        overlay = o;
        dp = getResources().getDisplayMetrics().density;
        setWillNotDraw(true);
    }

    boolean live() { return live; }

    /** The source to draw from and whether the card can be seen now. */
    void set(Source s, boolean on) {
        if (s != source) { drop(); source = s; }
        active = on;
        if (!active || source == null) drop();
        else if (map == null) {
            map = new TextureView(getContext());
            map.setSurfaceTextureListener(this);
            map.setAlpha(0.01f);   // drawn, so frames are taken in, but not seen
            addView(map);
        }
        check();
    }

    private void drop() {
        if (map == null) return;
        TextureView m = map;
        map = null;
        setLive(false);
        removeView(m);   // ends in onSurfaceTextureDestroyed when it had a texture
    }

    /** Uncovers or covers the picture. */
    private void check() { setLive(map != null && using != null && frames >= using.frames() && using.showing()); }

    private void setLive(boolean on) {
        if (map != null) map.setAlpha(on ? 1f : 0.01f);
        if (live == on) return;
        live = on;
        invalidate();
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (map == null || source == null) return;
        float w = r - l, h = b - t, sw = source.width(), sh = source.height();
        float fill = Math.max(w / sw, h / sh), fit = Math.min(w / sw, h / sh), s = 1f - fit / fill <= MAX_CROP ? fill : fit;
        int mw = Math.round(sw * s), mh = Math.round(sh * s), x = Math.round((w - mw) / 2f), y = Math.round((h - mh) / 2f);
        map.measure(MeasureSpec.makeMeasureSpec(mw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(mh, MeasureSpec.EXACTLY));
        map.layout(x, y, x + mw, y + mh);
    }

    @Override protected void dispatchDraw(Canvas c) {
        if (!live) { super.dispatchDraw(c); return; }
        box.set(0, 0, getWidth(), getHeight());
        c.save();
        CardView.box(clip, box, 14f * dp, dp);
        c.clipPath(clip);
        super.dispatchDraw(c);
        c.restore();
        overlay.draw(c, box);
    }

    // ---- TextureView.SurfaceTextureListener ----

    @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
        final Source s = source;
        if (s == null || map == null) return;
        t.setDefaultBufferSize(s.width(), s.height());   // the source's own size; the view scales it
        final Surface out = new Surface(t);
        using = s; surface = out; frames = 0;
        io().post(new Runnable() { @Override public void run() { s.attach(out); } });
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {
        if (using != null) t.setDefaultBufferSize(using.width(), using.height());
    }

    @Override public boolean onSurfaceTextureDestroyed(final SurfaceTexture t) {
        final Source s = using;
        final Surface out = surface;
        using = null; surface = null; frames = 0;
        if (s == null) return true;
        io().post(new Runnable() { @Override public void run() { s.detach(); out.release(); t.release(); } });
        return false;   // released above, once the source has let go
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {
        if (using != null && frames < using.frames()) { frames++; check(); }
    }
}
