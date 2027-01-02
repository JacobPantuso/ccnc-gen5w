package dev.ccnc.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/**
 * The moving ccNC gradient behind Welcome and What's New ({@link WelcomeFlow}): soft lights drifting over near-black.
 * Worked out on a {@link #W} x {@link #H} picture about 30 times a second and stretched over the screen by the GPU, so
 * a frame costs one small upload and one full-screen draw, not five blended full-screen layers.
 */
final class GlowField extends View {
    static final int W = 96, H = 36;
    private static final int FRAME_MS = 33;
    private static final float BASE_R = 5, BASE_G = 7, BASE_B = 12;
    /** r, g, b, half-width x and y, centre x and y, drift x and y, speed x and y, phase. Sizes are parts of the screen. */
    private static final float[][] LIGHTS = {
            {22, 76, 138, 0.19f, 0.42f, 0.20f, 0.22f, 0.16f, 0.24f, 0.31f, 0.23f, 0.0f},
            {58, 32, 132, 0.20f, 0.44f, 0.76f, 0.30f, 0.18f, 0.22f, 0.24f, 0.29f, 1.7f},
            {8, 80, 84, 0.16f, 0.36f, 0.46f, 0.98f, 0.26f, 0.16f, 0.27f, 0.35f, 3.1f},
            {104, 22, 78, 0.13f, 0.34f, 0.95f, 0.92f, 0.14f, 0.20f, 0.36f, 0.26f, 4.4f},
            {24, 38, 128, 0.17f, 0.40f, 0.04f, 0.90f, 0.14f, 0.22f, 0.22f, 0.33f, 5.6f},
    };

    private final int[] px = new int[W * H];
    private final float[] r = new float[W * H], g = new float[W * H], b = new float[W * H];
    private final float[] ex = new float[W], ey = new float[H];
    private final Bitmap[] pic = new Bitmap[2];   // in turn: the one last drawn may still be uploading
    private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF full = new RectF();
    private int turn;
    private long last;
    private float t, level, burst;
    private boolean running;

    GlowField(Context c) {
        super(c);
        for (int i = 0; i < pic.length; i++) {
            pic[i] = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            pic[i].setHasAlpha(false);
        }
        step(0);
    }

    /** The lights flare up and move faster for a moment. */
    void pulse() { burst = 1; }

    /** Fades with its paint: a full-screen view would otherwise get an extra layer for every frame of a fade. */
    @Override public boolean hasOverlappingRendering() { return false; }

    @Override protected void onWindowVisibilityChanged(int v) {
        super.onWindowVisibilityChanged(v);
        running = v == VISIBLE;
        last = 0;
        if (running) invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    private void step(float dt) {
        burst *= (float) Math.exp(-dt * 1.6f);
        level += (1 - level) * (1 - (float) Math.exp(-dt * 1.8f));
        t += dt * (1 + 3 * burst);
        java.util.Arrays.fill(r, BASE_R);
        java.util.Arrays.fill(g, BASE_G);
        java.util.Arrays.fill(b, BASE_B);
        float bright = level * (1 + 0.2f * burst), wide = (0.6f + 0.4f * level) * (1 + 0.18f * burst);
        for (float[] l : LIGHTS) {
            // A round light's fall-off is its x part times its y part: one exp per column and row, not per pixel.
            float cx = l[5] + l[7] * (float) Math.sin(t * l[9] * 1.6f + l[11]), cy = l[6] + l[8] * (float) Math.cos(t * l[10] * 1.6f + l[11]);
            fall(ex, cx, l[3] * wide);
            fall(ey, cy, l[4] * wide);
            for (int y = 0, i = 0; y < H; y++) {
                float k = ey[y] * bright;
                for (int x = 0; x < W; x++, i++) {
                    float v = k * ex[x];
                    r[i] += l[0] * v;
                    g[i] += l[1] * v;
                    b[i] += l[2] * v;
                }
            }
        }
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | to8(r[i]) << 16 | to8(g[i]) << 8 | to8(b[i]);
        turn ^= 1;
        pic[turn].setPixels(px, 0, W, 0, 0, W, H);
    }

    private static void fall(float[] out, float centre, float size) {
        for (int i = 0; i < out.length; i++) {
            float d = ((i + 0.5f) / out.length - centre) / size;
            out[i] = (float) Math.exp(-0.5f * d * d);
        }
    }

    private static int to8(float v) { return v >= 255 ? 255 : (int) (v + 0.5f); }

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        if (last == 0) last = now;
        if (now - last >= FRAME_MS - 4) {   // drawn more often while something above it moves: same picture
            step(Math.min(0.1f, (now - last) / 1000f));
            last = now;
        }
        full.set(0, 0, getWidth(), getHeight());
        c.drawBitmap(pic[turn], null, full, p);
        if (running) postInvalidateDelayed(FRAME_MS);
    }
}
