package dev.ccnc.common;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextUtils;
import android.view.View;

/**
 * The profile chip at the top left of every ccNC top bar, like stock Gen5W and ccNC: the active profile's photo
 * and name. Tap: ccNC Profile (switch profile, photos, default profile). Follows profile changes made anywhere.
 * The photo is this app's copy (ProfileCache); ccNC Profile, whose process may have to start, is asked only when that
 * isn't current.
 */
public final class ProfileChip extends View {
    private final Activity a;
    private final float dp;
    private final Paint name = new Paint(Paint.ANTI_ALIAS_FLAG), img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG),
            ring = new Paint(Paint.ANTI_ALIAS_FLAG), hi = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean shown;     // its window can be seen
    private String label = "";
    private Bitmap photo;
    private volatile int loadSeq;
    /** One thread for the car's profile and the copy, one for ccNC Profile (it may be slow to answer); both end when idle. */
    private static final java.util.concurrent.Executor reads = worker("ccncProfileChip"), asks = worker("ccncProfilePhoto");
    /** One watch for the process, from the first chip shown on: a change behind another app must not be missed. */
    private static Object watch;
    /** Every chip attached in this process: redrawn from fresh photos once ProfileCache's copy is brought up to date. */
    private static final java.util.List<ProfileChip> live = new java.util.concurrent.CopyOnWriteArrayList<ProfileChip>();
    private final Runnable chipShown = new Runnable() { @Override public void run() { invalidate(); } };

    /** Main thread: every chip that can be seen reads the profile again (ProfileCache.refresh() has just finished). */
    public static void reloadAll() { for (ProfileChip c : live) if (c.shown) c.read(); }

    private static java.util.concurrent.Executor worker(final String name) {
        java.util.concurrent.ThreadPoolExecutor e = new java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<Runnable>(),
                new java.util.concurrent.ThreadFactory() { @Override public Thread newThread(Runnable r) { return new Thread(r, name); } });
        e.allowCoreThreadTimeOut(true);
        return e;
    }

    public ProfileChip(Activity activity) {
        super(activity);
        a = activity;
        dp = a.getResources().getDisplayMetrics().density;
        name.setTypeface(Fonts.get(a, Fonts.SEMIBOLD));
        name.setTextSize(17 * dp);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(1.5f * dp);
        setClickable(true);
        setSoundEffectsEnabled(false);
        setContentDescription("Profile");
        setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); open(a); } });
    }

    /** Opens ccNC Profile (or the stock profile screen if ccNC Profile isn't installed). */
    public static void open(Activity a) {
        try {
            Intent i = new Intent().setComponent(ComponentName.unflattenFromString(Profiles.PROFILE_ACTIVITY))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (a.getPackageManager().resolveActivity(i, 0) == null)
                i = new Intent("com.mobis.systemui.avnstatusbar.PROFILE_CLICKED");
            if (i.getComponent() != null) a.startActivity(i); else a.sendBroadcast(i);
        } catch (Throwable ignored) { }
    }

    /** Width it wants: photo + gap + name, capped. */
    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = (int) (40 * dp + 10 * dp + Math.min(160 * dp, name.measureText(label.isEmpty() ? "Driver 1" : label)) + 16 * dp);
        setMeasuredDimension(resolveSize(w, wSpec), resolveSize((int) (48 * dp), hSpec));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        live.add(this);
        StartupChooser.watchChip(chipShown);
    }

    /** Follows the profiles only while its window can be seen, and reads them again each time it is shown. */
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        boolean on = visibility == VISIBLE;
        if (on == shown) return;
        shown = on;
        if (!on) return;
        if (watch == null) watch = Profiles.watch(a.getApplicationContext(), new Profiles.Listener() {
            @Override public void onProfilesChanged() { ProfileCache.changed(); reloadAll(); }
        });
        read();
    }

    @Override protected void onDetachedFromWindow() {
        shown = false;
        live.remove(this);
        StartupChooser.unwatchChip(chipShown);
        super.onDetachedFromWindow();
    }

    /**
     * Re-reads off the UI thread (binder + provider calls), then redraws: with the copy of the photo at once, and again
     * if ccNC Profile had to be asked for a newer one.
     */
    private void read() {
        final Context app = a.getApplicationContext();
        final int seq = ++loadSeq;
        final boolean held = StartupHold.holding();   // at start-up: this app's copy (ProfileCache), ccNC Profile isn't woken
        reads.execute(new Runnable() { @Override public void run() {
            if (seq != loadSeq) return;   // several changes at once: only the last is read
            final int act = Profiles.active(app);
            final String n = act >= 0 ? Profiles.name(app, act) : "";
            Bitmap p = ProfileCache.copy(app, act);
            boolean ask = act >= 0 && (held ? p == null : !ProfileCache.current(act));
            if (p != null || !ask) show(seq, act, n, p);
            if (ask) asks.execute(new Runnable() { @Override public void run() {
                if (seq != loadSeq) return;
                if (!ProfileCache.current(act)) ProfileCache.photo(app, act, true);   // else another chip just asked
                show(seq, act, n, ProfileCache.copy(app, act));
            } });
        } });
    }

    private void show(final int seq, final int act, final String n, final Bitmap p) {
        post(new Runnable() { @Override public void run() {
            if (seq != loadSeq) return;
            label = n;
            photo = p;
            setVisibility(act >= 0 ? VISIBLE : GONE);
            requestLayout();
            invalidate();
        } });
    }

    @Override public void setPressed(boolean p) { super.setPressed(p); invalidate(); }

    @Override protected void onDraw(Canvas c) {
        if (StartupChooser.chipHeld()) return;   // the start-up chooser's profile is on its way here
        float h = getHeight(), cy = h / 2f, d = Math.min(36 * dp, h - 4 * dp), cx = 4 * dp + d / 2f;
        name.setTextSize(h < 40 * dp ? 14 * dp : 17 * dp);   // the slim status strip (Climate) is 32 dp tall
        if (isPressed()) {
            hi.setColor(Palette.PRESS);
            float ph = Math.min(22 * dp, h / 2f);
            r.set(0, cy - ph, getWidth(), cy + ph);
            c.drawRoundRect(r, ph, ph, hi);
        }
        if (photo != null) {
            BitmapShader s = new BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            float k = d / Math.min(photo.getWidth(), photo.getHeight());
            m.setScale(k, k);
            m.postTranslate(cx - photo.getWidth() * k / 2f, cy - photo.getHeight() * k / 2f);
            s.setLocalMatrix(m);
            img.setShader(s);
            c.drawCircle(cx, cy, d / 2f, img);
        } else {
            fill.setColor(Palette.alpha(Palette.TEXT, 0x33));
            c.drawCircle(cx, cy, d / 2f, fill);
            if (!label.isEmpty()) {
                name.setTextAlign(Paint.Align.CENTER);
                name.setColor(Palette.TEXT);
                c.drawText(label.substring(0, 1).toUpperCase(java.util.Locale.getDefault()), cx, cy + 6 * dp, name);
            }
        }
        ring.setColor(Palette.alpha(Palette.TEXT, 0x59));
        c.drawCircle(cx, cy, d / 2f, ring);
        name.setTextAlign(Paint.Align.LEFT);
        name.setColor(Palette.TEXT);
        float x = cx + d / 2f + 10 * dp, avail = getWidth() - x - 8 * dp;
        c.drawText(TextUtils.ellipsize(label, new android.text.TextPaint(name), avail, TextUtils.TruncateAt.END).toString(), x, cy + 6 * dp, name);
    }
}
