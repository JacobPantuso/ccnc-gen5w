package com.example.garage;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import dev.ccnc.sdk.CcncExtension;

/** What the garage app adds to ccNC: three widgets, two actions, a condition and two triggers. */
public final class GarageExtension extends CcncExtension {
    @Override protected void onList(Catalog c) {
        c.widget("door", "Garage Door")
                .widget("light", "Garage Light")
                .liveWidget("live_demo", "Live Demo", 2, 3)
                .choiceAction("door", "Garage Door", "Open", "Close")
                .levelAction("light", "Garage Light", 0, 100, 10, 40, "%")
                .condition("open", "Garage Is Open", "Garage Is Closed")
                .trigger("opened", "Garage Opened")
                .trigger("closed", "Garage Closed");
    }

    private final Object renderLock = new Object();
    private HandlerThread renderThread;
    private Handler renderHandler;

    @Override protected boolean onSurfaceAttached(final LiveSurface target) {
        if (!"live_demo".equals(target.id)) return false;
        synchronized (renderLock) {
            renderThread = new HandlerThread("LiveDemo");
            renderThread.start();
            renderHandler = new Handler(renderThread.getLooper());
            renderHandler.post(new Runnable() {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override public void run() {
                    synchronized (renderLock) {
                        if (target.isClosed() || renderHandler == null) return;
                        Canvas canvas = null;
                        try {
                            canvas = target.surface.lockCanvas(null);
                            int w = canvas.getWidth(), h = canvas.getHeight();
                            canvas.drawColor(0xFF18252D);
                            paint.setColor(0xFF6DB6FF);
                            float phase = (SystemClock.uptimeMillis() % 4000L) / 4000f;
                            canvas.drawCircle(w * (0.12f + 0.76f * phase), h / 2f, Math.min(w, h) * 0.09f, paint);
                            paint.setColor(0xFFFFFFFF);
                            paint.setTextSize(Math.min(w, h) * 0.10f);
                            canvas.drawText("Live Demo", w * 0.06f, h * 0.22f, paint);
                            target.surface.unlockCanvasAndPost(canvas);
                            canvas = null;
                            target.ready(true);
                        } catch (RuntimeException e) {
                            target.ready(false);
                            if (canvas != null) try { target.surface.unlockCanvasAndPost(canvas); } catch (RuntimeException ignored) { }
                        }
                        if (!target.isClosed() && renderHandler != null) renderHandler.postDelayed(this, 67);
                    }
                }
            });
        }
        return true;
    }

    @Override protected void onSurfaceDetached(LiveSurface target) {
        if (!"live_demo".equals(target.id)) return;
        synchronized (renderLock) {
            if (renderHandler != null) renderHandler.removeCallbacksAndMessages(null);
            if (renderThread != null) renderThread.quit();
            renderHandler = null; renderThread = null;
        }
    }

    @Override protected Widget onWidget(String id) {
        if ("live_demo".equals(id)) return new Widget().value("Waiting for Video");
        if (id.equals("door")) {
            boolean open = Garage.open(getContext());
            return new Widget().value(open ? "Open" : "Closed").on(open).onTap()
                    .button("open", "Open", open).button("close", "Close", !open);
        }
        if (id.equals("light")) {
            int light = Garage.light(getContext());
            return new Widget().value(light + "%").lines("Ceiling Light", null).progress(light);
        }
        return null;
    }

    @Override protected boolean onTap(String id, String button) {
        if (!id.equals("door")) return false;
        Garage.setOpen(getContext(), button == null ? !Garage.open(getContext()) : button.equals("open"));
        return true;
    }

    @Override protected boolean onAction(String id, int value) {
        if (id.equals("door")) Garage.setOpen(getContext(), value == 0);
        else if (id.equals("light")) Garage.setLight(getContext(), value);
        else return false;
        return true;
    }

    @Override protected Boolean onCondition(String id) { return id.equals("open") ? Garage.open(getContext()) : null; }
}
