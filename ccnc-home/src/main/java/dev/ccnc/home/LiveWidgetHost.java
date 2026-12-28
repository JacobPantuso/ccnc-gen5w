package dev.ccnc.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;
import java.util.concurrent.ExecutorService;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import dev.ccnc.common.Extensions;

/** An in-window, touch-transparent texture. Nothing from the extension executes in Home's process. */
final class LiveWidgetHost extends FrameLayout implements TextureView.SurfaceTextureListener {
    // Serialize attach/detach even when a page is replaced by another host for the same widget.
    private static final Map<String, ExecutorService> WORKERS = new HashMap<String, ExecutorService>();
    private static synchronized ExecutorService worker(String pkg) {
        ExecutorService existing = WORKERS.get(pkg);
        if (existing != null) return existing;
        ThreadPoolExecutor created = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());
        created.allowCoreThreadTimeOut(true);
        WORKERS.put(pkg, created);
        return created;
    }
    private final ExecutorService ipc;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TextureView texture;
    private final String pkg, id;
    private final float radius;
    private final Path clip = new Path();
    private final int providerUid;
    private volatile Connection current;
    private boolean closed;
    private int failures;
    private final Runnable retry = new Runnable() {
        @Override public void run() {
            if (!closed && current == null && texture.isAvailable())
                attach(texture.getSurfaceTexture(), texture.getWidth(), texture.getHeight());
        }
    };

    private final class Connection extends Binder implements IBinder.DeathRecipient {
        IBinder lease;
        boolean ready, accepted;
        // Read and written only on the serial IPC worker.
        boolean sent;
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code != IBinder.FIRST_CALL_TRANSACTION || Binder.getCallingUid() != providerUid) return false;
            data.enforceInterface(Extensions.SURFACE_TOKEN);
            final boolean visible = data.readInt() != 0;
            ui.post(new Runnable() { @Override public void run() {
                if (current != Connection.this || closed) return;
                ready = visible;
                texture.setAlpha(accepted && visible ? 1f : 0f);
            } });
            return true;
        }
        @Override public void binderDied() {
            ui.post(new Runnable() { @Override public void run() {
                if (current == Connection.this) { detach(); retryLater(); }
            } });
        }
    }

    LiveWidgetHost(Context context, String key) {
        super(context);
        String[] parsed = Extensions.parse(key);
        pkg = parsed[0]; id = parsed[1];
        ipc = worker(pkg);
        int uid = -1;
        try { uid = context.getPackageManager().getApplicationInfo(pkg, 0).uid; } catch (Exception ignored) { }
        providerUid = uid;
        radius = 14f * getResources().getDisplayMetrics().density;
        texture = new TextureView(context);
        texture.setOpaque(false);
        texture.setAlpha(0f);
        texture.setSurfaceTextureListener(this);
        addView(texture, new LayoutParams(-1, -1));
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Override protected void dispatchDraw(Canvas c) {
        int save = c.save();
        clip.reset();
        clip.addRoundRect(new RectF(0, 0, getWidth(), getHeight()), radius, radius, Path.Direction.CW);
        c.clipPath(clip);
        super.dispatchDraw(c);
        c.restoreToCount(save);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { attach(s, w, h); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { attach(s, w, h); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { detach(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }

    private void attach(SurfaceTexture s, final int w, final int h) {
        detach();
        if (closed || providerUid < 0 || s == null || w <= 0 || h <= 0) return;
        final Connection c = new Connection();
        current = c;
        final Surface surface = new Surface(s);
        ipc.execute(new Runnable() { @Override public void run() {
            Bundle response = null;
            try {
                if (current == c) {
                    Bundle b = new Bundle();
                    b.putBinder("host", c);
                    b.putParcelable("surface", surface);
                    b.putInt("width", w); b.putInt("height", h);
                    c.sent = true;
                    response = Extensions.call(getContext(), pkg, Extensions.SURFACE_ATTACH, id, b, 5000);
                }
            } finally { surface.release(); }
            final Bundle answer = response;
            ui.post(new Runnable() { @Override public void run() {
                if (closed || current != c) return;
                IBinder lease = null;
                try {
                    if (answer != null && answer.getBoolean("ok")) lease = answer.getBinder("lease");
                    if (lease != null) { lease.linkToDeath(c, 0); c.lease = lease; }
                } catch (RemoteException | RuntimeException ignored) { lease = null; }
                if (lease == null) { detach(); retryLater(); return; }
                failures = 0;
                c.accepted = true;
                texture.setAlpha(c.ready ? 1f : 0f);
            } });
        } });
    }

    private void retryLater() {
        if (!closed) ui.postDelayed(retry, Math.min(30000L, 2000L << Math.min(failures++, 4)));
    }

    private void detach() {
        ui.removeCallbacks(retry);
        final Connection c = current;
        current = null;
        texture.setAlpha(0f);
        if (c == null) return;
        if (c.lease != null) try { c.lease.unlinkToDeath(c, 0); } catch (RuntimeException ignored) { }
        ipc.execute(new Runnable() { @Override public void run() {
            if (!c.sent) return;
            Bundle b = new Bundle();
            b.putBinder("host", c);
            Extensions.call(getContext(), pkg, Extensions.SURFACE_DETACH, id, b, 5000);
        } });
    }

    void close() {
        if (closed) return;
        closed = true;
        detach();
    }

    @Override protected void onDetachedFromWindow() {
        close();
        super.onDetachedFromWindow();
    }
}
