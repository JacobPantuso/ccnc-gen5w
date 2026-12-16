package dev.ccnc.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Off the car only: a stand-in for the surround-view picture, so the screen can be judged on the emulator. Roughly the
 * module's layout (the camera view at the left, top view at the right, guide lines), not a real frame.
 */
final class DemoFeed extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int layout = 1;   // 0 wide, 1 top + camera, 2 corners

    DemoFeed(Context c) { super(c); }

    void show(int layout) { this.layout = layout; invalidate(); }

    /** Where the camera view ends and the top view starts: the car's split views put the camera at x 140..1280. */
    static final float SPLIT = (1280f - Svm.X) / Svm.W;

    /** Where the demo's top-view car is, in this view's coordinates (the colour overlay's starting place). */
    static RectF car(float w, float h) {
        float cx = w * (1 + SPLIT) / 2, cy = h / 2, cw = h * 0.17f, ch = h * 0.40f;
        return new RectF(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (layout == 0) { camera(c, 0, w, h); return; }
        float split = w * SPLIT, tw = w - split;
        // top view at the right: tarmac, bay lines, the module's white car
        p.setShader(new LinearGradient(0, 0, 0, h, 0xFF4A4D50, 0xFF3A3D40, Shader.TileMode.CLAMP));
        c.drawRect(split, 0, w, h, p);
        p.setShader(null);
        p.setColor(0xCCE8E8E0);
        p.setStrokeWidth(5);
        c.drawLine(split + tw * 0.12f, 0, split + tw * 0.12f, h, p);
        c.drawLine(split + tw * 0.88f, 0, split + tw * 0.88f, h, p);
        RectF car = car(w, h);
        p.setColor(0x55000000);
        c.drawRoundRect(new RectF(car.left - 10, car.top - 6, car.right + 10, car.bottom + 10), 34, 34, p);
        p.setColor(0xFFF4F5F6);
        c.drawRoundRect(car, car.width() * 0.4f, car.width() * 0.4f, p);
        p.setColor(0xFF2A3038);
        c.drawRoundRect(new RectF(car.left + car.width() * 0.14f, car.top + car.height() * 0.26f,
                car.right - car.width() * 0.14f, car.top + car.height() * 0.42f), 8, 8, p);
        c.drawRoundRect(new RectF(car.left + car.width() * 0.16f, car.top + car.height() * 0.68f,
                car.right - car.width() * 0.16f, car.top + car.height() * 0.80f), 8, 8, p);
        if (layout == 2) {   // corners: two camera views stacked at the left
            camera(c, 0, split, h / 2);
            c.save(); c.translate(0, h / 2); camera(c, 0, split, h / 2); c.restore();
            p.setColor(0xFF000000);
            c.drawRect(0, h / 2 - 2, split, h / 2 + 2, p);
        } else {
            camera(c, 0, split, h);
        }
        p.setColor(0xFF000000);
        c.drawRect(split - 2, 0, split + 2, h, p);
    }

    /** A camera view: sky, ground and the coloured guide lines. */
    private void camera(Canvas c, float x0, float x1, float h) {
        float hz = h * 0.38f;
        p.setShader(new LinearGradient(0, 0, 0, hz, 0xFF6E8296, 0xFFAEB8C0, Shader.TileMode.CLAMP));
        c.drawRect(x0, 0, x1, hz, p);
        p.setShader(new LinearGradient(0, hz, 0, h, 0xFF5E6062, 0xFF3C3E40, Shader.TileMode.CLAMP));
        c.drawRect(x0, hz, x1, h, p);
        p.setShader(null);
        float cx = (x0 + x1) / 2, span = (x1 - x0) * 0.34f;
        int[] cols = {0xFFE0393E, 0xFFF2C94C, 0xFF2FD06F};
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(6);
        for (int i = 0; i < 3; i++) {
            float y = h - (h - hz) * (0.22f + i * 0.22f), k = 1 - i * 0.22f;
            p.setColor(cols[i]);
            c.drawLine(cx - span * k, y, cx - span * k + 60 * k, y, p);
            c.drawLine(cx + span * k - 60 * k, y, cx + span * k, y, p);
        }
        Path side = new Path();
        p.setColor(0xFFF2C94C);
        side.moveTo(cx - span * 1.15f, h); side.lineTo(cx - span * 0.6f, hz + (h - hz) * 0.2f);
        side.moveTo(cx + span * 1.15f, h); side.lineTo(cx + span * 0.6f, hz + (h - hz) * 0.2f);
        c.drawPath(side, p);
        p.setStyle(Paint.Style.FILL);
    }
}
