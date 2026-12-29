package dev.ccnc.home;

import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.ccnc.common.Extensions;
import dev.ccnc.common.Notice;

/**
 * The contents of other apps' widgets on Home and in Quick Control. A widget is read when it comes into view and
 * whenever its app says it changed, at most once a second, and a few times more when its app doesn't answer; nothing is read, and no app is woken, while none is in view.
 * UI thread only; the apps are asked on their own threads (Extensions).
 */
final class ExtWidgets {
    private static final long GAP_MS = 1000, READ_MS = 5000, TAP_MS = 8000;
    /** After an unanswered read, while in view (at start-up an app can take longer than READ_MS to start). */
    private static final long[] RETRY_MS = {5000, 15000, 60000};
    private static final int ICON = 144;
    private static ExtWidgets instance;

    static ExtWidgets get(Context c) {
        if (instance == null) instance = new ExtWidgets(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, One> all = new HashMap<String, One>();
    /** Per screen ("home", "quick"): what is in view, and what redraws it. */
    private final Map<String, Set<String>> shown = new HashMap<String, Set<String>>();
    private final Map<String, Runnable> redraw = new HashMap<String, Runnable>();

    private ExtWidgets(Context c) { ctx = c; }

    private final class One {
        final String key;
        Extensions.State state;
        /** The app's own icon, for a widget that brings none. */
        Bitmap app;
        boolean failed, reading, again, tapping;
        int retries;
        long readAt;
        /** A change is on its way to the UI thread: an app that announces thousands posts one message at a time. */
        final AtomicBoolean told = new AtomicBoolean();
        ContentObserver watch;
        final Runnable read = new Runnable() { @Override public void run() { read(One.this); } };
        One(String key) { this.key = key; }
    }

    /** The widgets {@code screen} shows now (empty: none, it's covered or closed). {@code changed} redraws it. */
    void show(String screen, Collection<String> keys, Runnable changed) {
        Set<String> want = new HashSet<String>();
        for (String k : keys) if (Extensions.is(k)) want.add(k);
        Set<String> before = inView();
        shown.put(screen, want);
        redraw.put(screen, changed);
        Set<String> now = inView();
        for (String k : now) if (!before.contains(k)) start(k);
        for (String k : before) if (!now.contains(k)) stop(k);
    }

    /** An app was installed, updated or removed: the widgets in view are read again. */
    void recheck() { for (String k : inView()) { stop(k); start(k); } }

    private Set<String> inView() {
        Set<String> s = new HashSet<String>();
        for (Set<String> x : shown.values()) s.addAll(x);
        return s;
    }

    private void start(final String key) {
        One o = all.get(key);
        if (o == null) all.put(key, o = new One(key));
        final One one = o;
        one.retries = 0;
        final Uri u = Extensions.widgetUri(ctx, key);
        if (u != null) try {
            one.watch = new ContentObserver(null) { @Override public void onChange(boolean self) {   // a binder thread
                if (one.told.compareAndSet(false, true)) ui.post(new Runnable() { @Override public void run() {
                    one.told.set(false);
                    if (one.watch != null) soon(one);
                } });
            } };
            ctx.getContentResolver().registerContentObserver(u, true, one.watch);
        } catch (Throwable t) { one.watch = null; Log.w(QuickControl.TAG, "watch " + key, t); }
        soon(one);
    }

    private void stop(String key) {
        One o = all.get(key);
        if (o == null) return;
        ui.removeCallbacks(o.read);
        if (o.watch != null) try { ctx.getContentResolver().unregisterContentObserver(o.watch); } catch (Throwable ignored) { }
        o.watch = null;
    }

    /** Reads it now, or a second after the last time (an app may announce changes faster than anyone can see them). */
    private void soon(One o) {
        ui.removeCallbacks(o.read);
        ui.postDelayed(o.read, o.readAt == 0 ? 0 : Math.max(0, o.readAt + GAP_MS - SystemClock.uptimeMillis()));
    }

    private void read(final One o) {
        if (o.reading) { o.again = true; return; }
        o.reading = true;
        o.readAt = SystemClock.uptimeMillis();
        new Thread(new Runnable() { @Override public void run() {
            final Extensions.State s = Extensions.widget(ctx, o.key, READ_MS);
            final Bitmap app = o.app == null && (s == null || s.icon == null) ? appIcon(o.key) : o.app;
            ui.post(new Runnable() { @Override public void run() {
                o.reading = false;
                o.app = app;
                o.failed = s == null;
                if (s != null) { o.state = s; o.retries = 0; }
                changed(o.key);
                boolean seen = inView().contains(o.key);
                if (o.again) { o.again = false; if (seen) soon(o); }
                else if (s == null && seen && o.retries < RETRY_MS.length) { ui.removeCallbacks(o.read); ui.postDelayed(o.read, RETRY_MS[o.retries++]); }
            } });
        } }, "ccncExtRead").start();
    }

    private void changed(String key) {
        for (Map.Entry<String, Set<String>> e : shown.entrySet()) {
            Runnable r = redraw.get(e.getKey());
            if (r != null && e.getValue().contains(key)) r.run();
        }
    }

    /** What it shows; null before the first answer or when the app doesn't answer. */
    Extensions.State state(String key) {
        One o = all.get(key);
        return o == null || o.failed ? null : o.state;
    }

    /** The widget's icon, else its app's; null before the first answer. */
    Bitmap icon(String key) {
        Extensions.State s = state(key);
        One o = all.get(key);
        return s != null && s.icon != null ? s.icon : o == null ? null : o.app;
    }

    private Bitmap appIcon(String key) {
        String[] k = Extensions.parse(key);
        try {
            Drawable d = k == null ? null : ctx.getPackageManager().getApplicationIcon(k[0]);
            if (d == null) return null;
            Bitmap b = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, ICON, ICON);
            d.draw(new Canvas(b));
            return b;
        } catch (Throwable t) { return null; }   // removed, or a broken picture
    }

    /** The app was asked and didn't answer. */
    boolean failed(String key) { One o = all.get(key); return o != null && o.failed; }

    /** A tap is on its way to the app. */
    boolean busy(String key) { One o = all.get(key); return o != null && o.tapping; }

    /** Whether a tap on the widget goes to the app; otherwise it opens it. */
    boolean takesTap(String key) { Extensions.State s = state(key); return s != null && s.tap; }

    /** Sends a tap on the widget, or on one of its buttons, to the app; one at a time. */
    void tap(final String key, final String button) {
        final One o = all.get(key);
        if (o == null || o.tapping) return;
        o.tapping = true;
        changed(key);
        new Thread(new Runnable() { @Override public void run() {
            final boolean ok = Extensions.tap(ctx, key, button, TAP_MS);
            ui.post(new Runnable() { @Override public void run() {
                o.tapping = false;
                if (!ok) { Extensions.Item x = item(ctx, key); Notice.warn(ctx, dev.ccnc.common.Lang.f("{} didn\u2019t respond.", x == null ? "The app" : dev.ccnc.common.Lang.asIs(x.app))); }
                changed(key);
                if (inView().contains(key)) { o.readAt = 0; soon(o); }
            } });
        } }, "ccncExtTap").start();
    }

    static Extensions.Item item(Context c, String key) { return Extensions.find(c, Extensions.T_WIDGET, key); }

    static String title(Context c, String key) { Extensions.Item x = item(c, key); return x == null ? "" : x.label; }

    /** Opens the widget's app. False: it isn't installed or has no screen. */
    static boolean open(Context c, String key) {
        String[] k = Extensions.parse(key);
        try {
            Intent i = k == null ? null : c.getPackageManager().getLaunchIntentForPackage(k[0]);
            if (i == null) return false;
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (Throwable t) { Log.w(QuickControl.TAG, "open " + key, t); return false; }
    }
}
