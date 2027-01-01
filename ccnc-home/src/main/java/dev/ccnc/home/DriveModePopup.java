package dev.ccnc.home;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import dev.ccnc.common.Art;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Lang;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Screen;
import dev.ccnc.common.SystemChanges;
import dev.ccnc.common.Themes;

/**
 * ccNC's drive mode popup, in place of the one the stock right-hand screen draws.
 *
 * Stock still decides when: the vehicle settings app sends the new mode only when its popup should show (not in
 * emergencies, screen off, and in North America reverse; {@link #camera} keeps it off the rear camera everywhere). The
 * LivePatch step "drivemode" makes it do so on every screen (with the side popups hidden it otherwise only did over CarPlay
 * and Android Auto) and whatever the car's own "Drive Mode Change Alert" says: ccNC Setup's switch decides
 * ({@link SystemChanges#driveAlertOn}). (Cars without the wide screen, or below specification 25, use stock's own
 * popup activity, which ccNC doesn't replace.) The step "sideosd" turns that popup into a broadcast with the picture's name,
 * which also says the car's body ({@link DriveBody}), and the mode's name in the car's language (DexPatch.driveMode).
 * With that step off, or on a firmware it doesn't fit, no broadcast comes and the stock popup shows.
 *
 * A panel over the right side of whatever is on screen, CarPlay included: stock's size, sliding in and out from the right
 * edge as stock's does. It takes no touches and closes after 5 s, or at once for the rear camera, an SOS call, Valet Mode or when the screen goes off.
 * {@link DriveScene} draws the picture on its own thread.
 *
 * Emulator test (debuggable builds only), img as in {@link DriveKind#of}:
 *   adb shell am broadcast -n 'dev.ccnc.home/.DriveModePopup$Receiver' -a SplitScreenViewDriveMode --es mDriveModeImg split_bg_mode_eco_sedan_ev --es mModeType ECO
 */
final class DriveModePopup {
    static final String TAG = "ccncDrive", ACTION = "SplitScreenViewDriveMode", IMG = "mDriveModeImg", NAME = "mModeType";
    static final int W = 640, H = 720, SCENE_H = 500, TIMEOUT_MS = 5000, CAMERA_MS = 250, BEGIN_MS = 400, SLIDE_MS = 200;   // stock's panel and its slide_in_right / slide_out_right
    private static final int PANEL = 0xFF16212C;

    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (i == null || !ACTION.equals(i.getAction())) return;
            show(c.getApplicationContext(), i.getStringExtra(IMG), i.getStringExtra(NAME));
        }
    }

    // Main thread only.
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static DriveModePopup up;

    private final Context app;
    private final WindowManager wm;
    private final FrameLayout root;
    private final Panel panel;
    private final Scene scene;
    private Object modes;
    private boolean closing;
    private ValueAnimator slide;

    static void show(Context app, String img, String name) {
        DriveKind k = DriveKind.of(img);
        Log.i(TAG, "drive mode " + k + " (" + img + ")");
        if (!SystemChanges.driveAlertOn(app) || !ClimateNotice.canShow(app)) return;
        try {
            if (up == null) {
                DriveModePopup p = new DriveModePopup(app, body(img));
                if (p.camera() || yields()) return;
                p.set(k, img, name);
                p.open();
                up = p;
            } else { up.set(k, img, name); if (up.closing) up.reopen(); }
        } catch (Throwable t) { Log.w(TAG, "popup", t); return; }
        ui.removeCallbacks(timeout);
        ui.postDelayed(timeout, TIMEOUT_MS);
    }

    private static DriveBody body(String img) {
        int type = 0;
        try {
            type = Integer.parseInt(((String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "ro.product.opt.vehicletype")).trim());
        } catch (Throwable t) { /* not coded */ }
        DriveBody b = DriveBody.of(img, android.os.Build.PRODUCT, type);
        Log.i(TAG, "body " + b);
        return b;
    }

    private static final Runnable timeout = new Runnable() { @Override public void run() { if (up != null) up.close(); } };

    private final Runnable watch = new Runnable() { @Override public void run() {
        if (up != DriveModePopup.this) return;
        if (camera() || screenOff() || yields()) { remove(); return; }
        ui.postDelayed(this, CAMERA_MS);
    } };

    private DriveModePopup(Context app, DriveBody body) {
        this.app = app;
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        root = new FrameLayout(app);   // a window's root view doesn't take translation: the panel moves inside it
        panel = new Panel(app);
        scene = new Scene(app, body, begin);
        panel.addView(scene, new FrameLayout.LayoutParams(W, SCENE_H, Gravity.TOP));
        root.addView(panel, new FrameLayout.LayoutParams(W, H, Gravity.TOP | Gravity.LEFT));
    }

    private void set(DriveKind k, String img, String name) {
        OsdLook look = OsdLook.of(app);
        // the glow needs a dark panel: a theme's light one isn't used here
        boolean own = look.fill != 0 && Palette.lum(look.fill) < 0.4f;
        String title = DriveKind.title(name);
        int color = k.color != 0 ? k.color : accent();
        panel.logo = k.logo(title) ? Art.of(app, Fonts.brand(), "nmode") : null;
        panel.set(DriveKind.terrain(img) ? Lang.t("Terrain Mode") : Lang.t("Drive Mode"), title.length() == 0 ? Lang.t(k.label) : title, color, own ? look.fill : PANEL, own ? look.text : 0xFFFFFFFF);
        scene.set(panel.logo != null ? DriveKind.N : k, color, own ? look.fill : PANEL);   // N Custom: N's picture in Custom's colour
    }

    /** The theme's accent, read without moving the shared Palette (see OsdLook.of). */
    private int accent() {
        try {
            String id = Theme.savedId(app);
            return Themes.accentOf(Theme.AUTO.equals(id) ? Themes.resolve(id) : Themes.find(app, id), HomePrefs.get(app).getInt("accent", 0));
        } catch (Throwable t) { return Palette.ACCENT; }
    }

    private void open() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(W, H,
                android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : VolumeOsdService.VOL_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,   // TextureView needs it
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = Screen.width(app) - W;
        lp.y = 0;
        lp.windowAnimations = R.style.OsdNoAnim;
        lp.setTitle("ccNC Drive Mode");
        move(1f / W);   // one column in view: a view outside the window isn't drawn, and the picture not made
        wm.addView(root, lp);
        ui.postDelayed(begin, BEGIN_MS);   // if the picture takes longer, or GL doesn't work
        ui.postDelayed(watch, CAMERA_MS);
    }

    /** The slide waits for the picture's first frame: making it blocks drawing long enough to swallow the 200 ms. */
    private final Runnable begin = new Runnable() { @Override public void run() {
        ui.removeCallbacks(this);
        if (up == DriveModePopup.this && !closing && slide == null) DriveModePopup.this.run(1);
    } };

    private void close() {
        if (closing) return;
        closing = true;
        run(0);
        ui.postDelayed(gone, SLIDE_MS + 40);
    }

    private final Runnable gone = new Runnable() { @Override public void run() { remove(); } };

    /** A new mode while it slides out: back in from where it is. */
    private void reopen() {
        closing = false;
        ui.removeCallbacks(gone);
        run(1);
    }

    private void remove() {
        if (slide != null) slide.cancel();
        ui.removeCallbacks(watch); ui.removeCallbacks(gone); ui.removeCallbacks(begin);
        if (up == this) { up = null; ui.removeCallbacks(timeout); }
        if (root.getParent() == null) return;
        try { wm.removeViewImmediate(root); } catch (Throwable t) { Log.w(TAG, "remove", t); }
    }

    private void run(float to) {
        if (slide != null) slide.cancel();
        slide = ValueAnimator.ofFloat(at, to);
        slide.setDuration(SLIDE_MS);
        slide.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        slide.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() { @Override public void onAnimationUpdate(ValueAnimator a) { move((Float) a.getAnimatedValue()); } });
        slide.start();
    }

    private float at;   // 0 out, 1 in
    private void move(float in) { at = in; panel.setTranslationX((1 - in) * W); }

    /** The rear camera is on: it keeps the whole screen. */
    private boolean camera() {
        try {
            if (modes == null) modes = Class.forName("com.hkmc.mode.ModeManager").getConstructor(Context.class).newInstance(app);
            return (Boolean) modes.getClass().getMethod("isRearViewOn").invoke(modes);
        } catch (Throwable t) { return false; }
    }

    /** The stock Valet Mode lock and an SOS call keep the screen: this window would be over them. */
    private static boolean yields() { return Valet.on() || CallOverlay.sos(); }

    private boolean screenOff() {
        try { return modes != null && !(Boolean) modes.getClass().getMethod("isScreenOn").invoke(modes); } catch (Throwable t) { return false; }
    }

    /** The card and its words. */
    private static final class Panel extends FrameLayout {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private String title = "", label = "";
        private int color, fill, text;
        private Bitmap logo;   // the N, before the title, or null

        Panel(Context c) { super(c); setWillNotDraw(false); }

        void set(String label, String title, int color, int fill, int text) { this.label = label; this.title = title; this.color = color; this.fill = fill; this.text = text; invalidate(); }

        @Override protected void onDraw(Canvas c) {
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, 0, H, Palette.lift(fill), fill, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
            p.setShader(new RadialGradient(W / 2f, SCENE_H * 0.58f, W * 0.6f, Palette.alpha(color, 0x3C), Palette.alpha(color, 0), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, p);
            p.setShader(null);
            p.setColor(0x24FFFFFF);
            c.drawRect(0, 0, 2, H, p);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Fonts.get(getContext(), Fonts.REGULAR)); p.setTextSize(28); p.setColor(Palette.alpha(text, 0xA8));
            c.drawText(label, W / 2f, SCENE_H + 24, p);
            p.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD)); p.setTextSize(60); p.setColor(text);
            float n = logo == null ? 0 : 112, w = n + p.measureText(title), k = Math.min(1, (W - 80) / w), x = (W - w * k) / 2, y = SCENE_H + 88;
            p.setTextSize(60 * k);
            if (logo != null) c.drawBitmap(logo, null, new RectF(x - 9 * k, y - 76 * k, x + 101 * k, y + 34 * k), p);   // its clear edges hang out: the N is as tall as a capital
            c.drawText(title, (W + n * k) / 2, y, p);
            p.setColor(color);
            c.drawRoundRect(new RectF(W / 2f - 32, SCENE_H + 112, W / 2f + 32, SCENE_H + 116), 2, 2, p);
        }
    }

    /** The GL picture. Without working GL the card shows alone. */
    private static final class Scene extends TextureView implements TextureView.SurfaceTextureListener {
        private Loop loop;
        private volatile Mode mode;

        private Runnable first;   // told once, at the first frame

        private final DriveBody body;

        Scene(Context c, DriveBody body, Runnable first) { super(c); this.body = body; this.first = first; setOpaque(false); setSurfaceTextureListener(this); }

        void set(DriveKind k, int color, int panel) { mode = new Mode(k, color, panel); }

        @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { loop = new Loop(this, s, w, h); loop.start(); }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { if (first != null) { ui.post(first); first = null; } }
        /** The thread lets the surface go itself, so the main thread never waits for the GPU. */
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
            final Loop l = loop;
            if (l == null) return true;
            l.stop = true; loop = null;
            // nothing takes its frames any more: a thread waiting for a free one is let go by releasing the texture here
            ui.postDelayed(new Runnable() { @Override public void run() { if (l.isAlive()) l.tex.release(); } }, 500);
            return false;
        }
    }

    private static final class Mode {
        final DriveKind kind; final int color, panel;
        Mode(DriveKind kind, int color, int panel) { this.kind = kind; this.color = color; this.panel = panel; }
    }

    private static final class Loop extends Thread {
        private final Scene view;
        private final SurfaceTexture tex;
        private final int w, h;
        volatile boolean stop;

        Loop(Scene view, SurfaceTexture tex, int w, int h) { super("ccncDriveGL"); this.view = view; this.tex = tex; this.w = w; this.h = h; }

        @Override public void run() {
            EGLDisplay dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            EGLContext ctx = EGL14.EGL_NO_CONTEXT;
            EGLSurface out = EGL14.EGL_NO_SURFACE;
            int frames = 0;
            long t0 = SystemClock.uptimeMillis();
            try {
                int[] ver = new int[2], n = new int[1];
                EGLConfig[] cfg = new EGLConfig[1];
                if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) throw new IllegalStateException("eglInitialize");
                int[] want = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                        EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_NONE};
                if (!EGL14.eglChooseConfig(dpy, want, 0, cfg, 0, 1, n, 0) || n[0] == 0) throw new IllegalStateException("eglChooseConfig");
                ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
                out = EGL14.eglCreateWindowSurface(dpy, cfg[0], tex, new int[]{EGL14.EGL_NONE}, 0);
                if (!EGL14.eglMakeCurrent(dpy, out, out, ctx)) throw new IllegalStateException("eglMakeCurrent " + EGL14.eglGetError());
                DriveScene s = new DriveScene(view.body);
                s.create(w, h);
                Mode m = null;
                long start = SystemClock.uptimeMillis(), since = start, last = start;
                float dist = 0, speed = 0;
                int from = 0;
                while (!stop) {
                    long now = SystemClock.uptimeMillis();
                    Mode next = view.mode;
                    if (next != m) { from = m == null ? next.color : m.color; m = next; since = now; if (frames == 0) speed = m.kind.speed; }
                    float dt = Math.min(0.1f, (now - last) / 1000f);
                    last = now;
                    speed += (m.kind.speed - speed) * Math.min(1, dt * 3);   // speeds up or slows down into the new mode
                    dist += speed * dt;
                    s.draw(m.kind, (now - start) / 1000f, (now - since) / 1000f, dist, mix(from, m.color, Math.min(1, (now - since) / 400f)), m.panel);
                    if (!EGL14.eglSwapBuffers(dpy, out)) break;   // paced by the screen
                    frames++;
                    long left = 15 - (SystemClock.uptimeMillis() - now);
                    if (left > 0) Thread.sleep(left);
                }
            } catch (Throwable t) {
                Log.w(TAG, "no picture", t);
            } finally {
                Log.i(TAG, frames + " frames in " + (SystemClock.uptimeMillis() - t0) + " ms");
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (out != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, out);
                if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);   // not eglTerminate: the display is the whole app's
                EGL14.eglReleaseThread();
                while (!stop) SystemClock.sleep(100);   // the view still uses the texture until it says it is done
                tex.release();
            }
        }

        private static int mix(int a, int b, float f) {
            return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f), Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                    Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
        }
    }
}
