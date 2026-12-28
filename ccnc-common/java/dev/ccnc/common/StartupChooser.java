package dev.ccnc.common;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;


/**
 * ccNC's start-up chooser: the greeting, the three round profiles, a countdown ring: the start-up screen the
 * driver sees. The car's own start-up profile screen (SystemUI's ConsentScreen) still does the work behind it; with
 * ccNC's SystemUI step it is invisible, and only shows itself (under this window) after about 12 s, as a fallback for
 * when this chooser isn't there.
 *
 * The car's screen stays in charge. This is only a window above it (a system-alert window, also above the rear
 * camera: hidden while the rear view is on, see below), and it only talks to the screen with the screen's own broadcasts:
 *   - a tap, or the default profile, moves the screen's selection (CHANGE_FOCUS_CONSENT);
 *   - the end of the countdown asks the screen to continue (HIDE_CONSENT_SCREEN). With ccNC's SystemUI step that
 *     request passes the same checks as the screen's own 10 s timer (power on, ACC, no reverse, ...); the screen says
 *     no by doing nothing. The chooser then stays and asks again every few seconds, so it continues as soon as the
 *     car is ready;
 *   - a tap continues at once, as the stock screen's Done button does (CLOSE_CONSENTSCREEN_FORCE: confirm(), the
 *     same call Done makes, also without the timer's checks). Like Done, only once the screen is enabled.
 * It never switches the profile itself and never closes the car's screen. Passwords and face recognition are the
 * car's own screens, opened by the car after it continued (above this window).
 *
 * It leaves when the car's screen reports it continued, after 10 minutes, or when anything goes wrong here; then the
 * car's own screen is what is shown. Reverse gear doesn't close it, but the rear camera is drawn under this window
 * (car test 2026-12-16: R with the chooser up showed the chooser, not the camera), so while the car's rear view is on
 * both windows are see-through and let touches through (hideForRearView), and come back when it goes off. It does
 * not start at all unless the SystemUI in use is ccNC's patched file (StartupScreen.patchActive()) and the screen is
 * waiting. If this process dies its window goes with it.
 *
 * Runs in ccNC Home's process, which is already up at start-up (nothing has to start first), or in ccNC Profile's.
 *
 * Host mode (the HMG-API mod, {@link #host}): no windows of its own. The mod's SystemUI hook calls it from the stock
 * screen's init(), on SystemUI's main thread, and the chooser is drawn as the last child of the stock window's root
 * view, so it is in the stock window's first frame and covers the stock content completely; the window itself (its
 * layer, its place under the rear camera) is the car's, untouched. It reads no gear or ACC: continuing goes through the
 * hook ({@link #OP_CONTINUE}), which calls the stock screen's confirm() only when the screen's own canClose() check says
 * yes (power on, ACC, no reverse or early camera, no valet, no dialog), so a no just means "ask again in a moment".
 * Never HIDE_CONSENT_SCREEN or CLOSE_CONSENTSCREEN_FORCE. Anything that goes wrong removes the chooser: the stock
 * screen under it is then what the driver sees.
 */
public final class StartupChooser {
    private static final String TAG = "ccncStartup";
    private static final long MAX_SHOWN_MS = 600000;        // never over the car's screen longer than this
    /**
     * Just after boot the car's "playing" comes before ccNC Home starts, so only "stopped" is heard, 2 to 5 s after
     * the chooser opens: until then (at most this long) the countdown waits, as the video may still be on screen.
     */
    private static final long BOOT_VIDEO_WAIT_MS = 6000, BOOT_MS = 60000;
    private static final long SETTLE_MS = 600;              // the stock screen lays out its buttons after it is enabled
    private static final long ANSWER_MS = 4000, ANSWER_SWITCH_MS = 20000;   // the car changes profile before it continues
    private static final long RETRY_MS = 2000;              // asking again while the car says no (not ready yet)
    private static final int MIN_SECS = 3, STOCK_SECS = 10; // shown at least 3 s; the car continues at 10 s itself

    private static final int WAITING = 0, COUNTING = 1, ASKED = 2, GONE = 3;

    private final Handler ui;
    private final String[] names = {"Guest", "Driver 1", "Driver 2"};
    private final Bitmap[] photos = new Bitmap[3];
    private final boolean[] locked = new boolean[3];
    private int start = -1;            // the profile the car is on at this start
    private int def = -1, secs = MIN_SECS;
    /** Emulator preview (debuggable builds only): shows the chooser without the car's start-up screen. */
    private final boolean preview;
    private int state = WAITING;
    private int chosen = -1;           // the profile the countdown will ask for, then the one asked for
    private long shownAt, enabledAt, countFrom, askedAt;
    private View root;
    private Cards cards;
    private TextView status;

    /** Where the chooser gets ccNC Profile's photos and settings: ccNC Profile's own store, or Home's copy of them. */
    public interface Data {
        Bitmap photo(Context c, int id);
        int defaultProfile(Context c);
        /** Seconds; -1 = Off (the car's own 10 s). */
        int autoAdvance(Context c);
    }

    private static StartupChooser current;
    /** How far along the glide (eased) Home's chip comes back: a few pixels from it, under the glide, so they are never seen apart. */
    private static final float CHIP_AT = 0.995f;

    /**
     * Home's profile chip stays hidden while a chooser is up in this process: the chosen profile glides onto the
     * chip's place and only then hands over to it, so the two are never seen at once. Released once the glide has landed
     * (CHIP_AT), when the chooser closes for any reason, and in any case after the chooser's longest stay.
     */
    private static volatile boolean chipHeld;
    private static volatile long chipHeldAt;
    private static final java.util.List<Runnable> chipWatchers = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

    /** True while ProfileChip should draw nothing. */
    public static boolean chipHeld() { return chipHeld && SystemClock.uptimeMillis() - chipHeldAt < MAX_SHOWN_MS + 10000; }
    /** {@code r} runs on the main thread when chipHeld() changes. */
    public static void watchChip(Runnable r) { chipWatchers.add(r); }
    public static void unwatchChip(Runnable r) { chipWatchers.remove(r); }

    private static final Runnable chipChanged = new Runnable() { @Override public void run() { for (Runnable r : chipWatchers) r.run(); } };

    /** Under the class lock, as open() and leave() change {@code current}: a closing chooser can't release a new one's hold. */
    private static synchronized void holdChip(boolean h) {
        if (chipHeld == h) return;
        chipHeldAt = SystemClock.uptimeMillis();
        chipHeld = h;
        main.post(chipChanged);
        if (h) main.postDelayed(chipChanged, MAX_SHOWN_MS + 10050);   // chipHeld() runs out by itself then: redraw
    }

    /** Releases the hold if this chooser is the one up (or none is). */
    private void releaseChip() {
        synchronized (StartupChooser.class) { if (current == this || current == null) holdChip(false); }
    }

    /** Host mode: what {@link #host}'s callback is asked (Message.what); it answers true or false. */
    public static final int OP_PENDING = 1, OP_CONTINUE = 2, OP_CONFIRMING = 3, OP_LEFT = 4, OP_BLOCKED = 5;
    /** Host mode: the stock window's root view and the hook's callback (null in window mode). */
    private ViewGroup hostParent;
    private android.os.Handler.Callback hostOps;
    private ViewGroup.OnHierarchyChangeListener hostKeep;

    private boolean op(int what) {
        android.os.Message m = android.os.Message.obtain();
        m.what = what;
        try { return hostOps.handleMessage(m); } finally { m.recycle(); }
    }

    /**
     * Host mode: opens the chooser inside the stock start-up screen's root view {@code parent}, on its thread (SystemUI's
     * main thread), before that view's first frame. {@code sys}: the host app's context (system services, broadcasts,
     * ccNC Profile's provider); {@code pkg}: ccNC Home's package context (its code, assets and fonts). {@code ops} answers
     * {@link #OP_PENDING} (the stock screen is still up), {@link #OP_CONTINUE} (true: the screen's canClose() said yes and
     * confirm() was called; false: not ready, nothing done) and {@link #OP_CONFIRMING} (confirm() has run, by anyone).
     * Returns the chooser's root view, or null when it didn't open (then nothing was added).
     */
    public static synchronized View host(Context sys, final Context pkg, ViewGroup parent, android.os.Handler.Callback ops) {
        if (current != null || parent == null || ops == null) return null;
        Context both = new android.content.ContextWrapper(sys) {
            @Override public android.content.res.AssetManager getAssets() { return pkg.getAssets(); }
            @Override public android.content.res.Resources getResources() { return pkg.getResources(); }
            @Override public ClassLoader getClassLoader() { return pkg.getClassLoader(); }
            @Override public Context getApplicationContext() { return this; }
        };
        final StartupChooser sc = new StartupChooser(both, false, HOST_DATA, null, android.os.Looper.myLooper());
        sc.hostParent = parent;
        sc.hostOps = ops;
        current = sc;
        try {
            sc.begin();
            if (sc.root == null) sc.leave("the stock screen isn't up, or the cover couldn't be made");
        } catch (Throwable t) {
            Log.w(TAG, "host", t);
            sc.leave("couldn't open: " + t);
        }
        return sc.state == GONE ? null : sc.root;
    }

    /** Host mode's data: ccNC Profile's own provider (the host process can't read Home's private copy). */
    private static final Data HOST_DATA = new Data() {
        @Override public Bitmap photo(Context c, int id) { return Profiles.photo(c, id); }
        @Override public int defaultProfile(Context c) { return Profiles.setting(c, "default_profile", -1); }
        @Override public int autoAdvance(Context c) { return Profiles.setting(c, "auto_advance", 3); }
    };

    private boolean pending() { return hostOps != null ? op(OP_PENDING) : StartupScreen.pending(); }

    /** True while a chooser is up (or loading) in this process. */
    public static synchronized boolean running() { return current != null; }

    /**
     * Opens the chooser in this process, from any thread. It runs on a UI thread of its own (its window belongs to
     * that thread), so the app's main thread building its own screen at start-up doesn't hold up its frames.
     * {@code preview}: emulator only (debuggable builds), without the car's start-up screen. {@code closed} runs on
     * the app's main thread once it has gone. False if one is already up.
     */
    public static synchronized boolean open(Context c, boolean preview, Data data, Runnable closed) {
        if (current != null) return false;
        Context app = c.getApplicationContext();
        boolean dbg = (app.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        android.os.HandlerThread t = new android.os.HandlerThread("ccncStartupChooser", android.os.Process.THREAD_PRIORITY_DISPLAY);
        t.start();
        final StartupChooser sc = new StartupChooser(app, preview && dbg, data, closed, t.getLooper());
        current = sc;
        holdChip(true);
        sc.ui.post(new Runnable() { @Override public void run() { sc.begin(); } });
        return true;
    }

    /** Closes it now (its process or service is going away). */
    public static synchronized void closeNow(final String why) {
        final StartupChooser sc = current;
        if (sc != null) sc.ui.post(new Runnable() { @Override public void run() { sc.leave(why); } });
    }

    private final Context ctx;
    private final Data data;
    private final Runnable closed;

    private static final Handler main = new Handler(android.os.Looper.getMainLooper());

    private StartupChooser(Context ctx, boolean preview, Data data, Runnable closed, android.os.Looper looper) {
        this.ui = new Handler(looper);
        this.ctx = ctx;
        this.preview = preview;
        this.data = data;
        this.closed = closed;
    }

    private void begin() {
        // The cover (background + greeting) goes up at once, so the car's own start-up screen isn't seen while the
        // profiles load; the profiles and the countdown follow in show().
        if (!preview && hostParent == null) rearHidden = rearViewOn();   // before the windows go up: in R they start hidden (params)
        if (preview || pending()) cover();
        if (!preview && hostParent == null) ui.post(rearWatch);
        // The car's welcome video is drawn above this window: the countdown waits for it (Home's receiver hears it
        // too; this one is for ccNC Profile's process, and costs nothing twice).
        try { ctx.registerReceiver(video, new android.content.IntentFilter(WelcomeVideo.ACTION), null, ui); } catch (Throwable ignored) { }
        new Thread(new Runnable() { @Override public void run() { prepare(); } }, "ccncStartupLoad").start();
    }

    /** Off the UI thread: the checks, then everything the view shows. */
    private void prepare() {
        String why = null;
        try {
            if (preview) { /* emulator preview: no car checks */ }
            else if (hostOps == null && !StartupScreen.pending()) why = "the car's start-up screen isn't waiting";
            else if (hostOps == null && !StartupScreen.patchActive()) why = "ccNC's SystemUI step isn't active";
            if (why == null && hostParent != null) {
                themeChanged = Themes.load(ctx);
                ctx.getSharedPreferences(HOST_PREFS, Context.MODE_PRIVATE).edit().putString("theme", Themes.lastId)
                        .putInt("accent", Themes.lastAccent).putString("font", Themes.lastFont).apply();
            }
            if (why == null) {
                start = Profiles.active(ctx);
                for (int k = 0; k < 3; k++) {
                    names[k] = Profiles.name(ctx, k);
                    photos[k] = data.photo(ctx, k);
                    preRounds[k] = makeRound(photos[k], roundSize());
                    locked[k] = Profiles.needsPassword(ctx, k);
                }
                def = data.defaultProfile(ctx);
                int auto = data.autoAdvance(ctx);
                secs = auto < 0 ? STOCK_SECS : Math.max(MIN_SECS, Math.min(STOCK_SECS, auto));
            }
        } catch (Throwable t) {
            why = "couldn't prepare: " + t;
        }
        final String stop = why;
        ui.post(new Runnable() { @Override public void run() {
            if (stop != null) leave(stop); else show();
        } });
    }

    private FrameLayout frame;
    private LinearLayout col;
    /** Host mode: the owner's theme read fresh differs from last time's copy the cover was drawn with. */
    private volatile boolean themeChanged;
    private static final String HOST_PREFS = "ccnc_startup_chooser";

    private View bgWin;
    private WindowManager.LayoutParams bgLp;
    private boolean bgFading;

    /**
     * A system-alert window: above the car's start-up screen (same layer with ccNC's SystemUI step, added later),
     * and above the rear camera too (so hidden while the rear view is on: rearWatch). Not focusable, so the car's keys still reach the car's screen. The whole screen, the
     * status bar's strip included: this window's layer (17) is above the status bar (15).
     */
    private WindowManager.LayoutParams params(int format, String title) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1, android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN, format);
        lp.setTitle(title);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.x = 0; lp.y = 0;
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        lp.width = dm.widthPixels; lp.height = Math.max(dm.heightPixels, 720);
        lp.windowAnimations = 0;
        if (rearHidden) { lp.alpha = 0f; lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE; }   // in R: see rearWatch
        return lp;
    }

    /**
     * Hand-over: the background window goes with the system's own fade (the window manager animates it; this app
     * draws nothing for it). Called when the chooser shows to set the fade, then at the hand-over to remove the window.
     */
    private void fadeBackground(boolean remove) {
        if (bgWin == null) return;
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        try {
            if (!remove) {
                if (bgFading) return;
                bgFading = true;
                bgLp.windowAnimations = android.R.style.Animation_Toast;   // fade out (about 0.5 s)
                wm.updateViewLayout(bgWin, bgLp);
            } else {
                wm.removeViewImmediate(bgWin);   // now, not on a later message: before the glide gets going
                bgWin = null;
            }
        } catch (Throwable t) {
            Log.w(TAG, "background fade", t);
        }
    }

    /** Background and greeting, in their windows above the car's start-up screen; nothing to tap yet. */
    private void cover() {
        try {
            if (hostParent == null) Themes.apply(ctx);   // shared ccNC theme
            else {
                // Host mode, on the host's main thread at start-up: the theme as read last time (no binder call to Home
                // here); prepare() reads it fresh off this thread and keeps it for next time.
                android.content.SharedPreferences sp = ctx.getSharedPreferences(HOST_PREFS, Context.MODE_PRIVATE);
                Themes.use(ctx, sp.getString("theme", null), sp.getInt("accent", 0), sp.getString("font", null));
            }
            FrameLayout f = new FrameLayout(ctx);
            bgView = new Bg(ctx);
            col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            // Centred in the space the window gets: below the car's status bar on the car (about 630 px), the whole
            // screen in the emulator preview.
            col.setGravity(Gravity.CENTER);
            col.setClipChildren(false); col.setClipToPadding(false);   // the profile glides out of its row on the way to the chip
            f.setClipChildren(false);
            TextView title = text(greeting(), 30, Palette.TEXT, Fonts.SEMIBOLD);
            this.title = title;
            col.addView(title, new LinearLayout.LayoutParams(-1, Palette.px(ctx, 50)));
            f.addView(col, new FrameLayout.LayoutParams(-1, -1));
            frame = f;
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            // Two windows. The background alone, opaque and drawn once: nothing under it has to be blended any more
            // (a see-through full-screen window over the car's screen was blended on every frame, and redrawing the
            // background's five full-screen layers with each frame of motion was most of the head unit's GPU time).
            // Above it, the greeting, profiles and status: only they redraw as they move.
            if (hostParent != null) {
                // Host mode: one view, the last child of the stock window's root, over the stock content. Clickable, so
                // no touch reaches the stock buttons under it.
                // Host has no separate opaque background window. Cache the static gradients
                // while this view is attached, including on software-rendered KitKat windows.
                bgView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                f.addView(bgView, 0, new FrameLayout.LayoutParams(-1, -1));
                f.setClickable(true);
                root = f;
                hostAttach();
                return;
            }
            bgLp = params(PixelFormat.OPAQUE, "ccNC Start-Up Background");
            // (Touchable: the chooser's window above it takes every touch anyway, and Android 12+ draws a not-touchable
            // overlay at most 80% opaque.)
            try {
                wm.addView(bgView, bgLp);
                bgWin = bgView;
            } catch (Throwable t) {
                Log.w(TAG, "background window", t);
                // Host has no separate opaque background window. Cache the static gradients
                // while this view is attached, including on software-rendered KitKat windows.
                bgView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                f.addView(bgView, 0, new FrameLayout.LayoutParams(-1, -1));   // as one window, as before
            }
            wm.addView(f, params(PixelFormat.TRANSLUCENT, "ccNC Start-Up Chooser"));
            root = f;
        } catch (Throwable t) {
            Log.w(TAG, "cover", t);
        }
    }

    /**
     * Host mode: puts the chooser on top of the stock root's children, and keeps it there: the stock screen rebuilds
     * its content on a language or layout change (removeAllViews, then its new content), so whenever a child is added
     * the chooser goes back on top, in the same pass, before a frame is drawn.
     */
    private void hostAttach() {
        final View me = root;
        hostParent.addView(me, new FrameLayout.LayoutParams(-1, -1));
        hostKeep = new ViewGroup.OnHierarchyChangeListener() {
            @Override public void onChildViewAdded(View parent, View child) {
                try {
                    if (child == me || state == GONE || root != me) return;
                    if (me.getParent() == null) hostParent.addView(me, new FrameLayout.LayoutParams(-1, -1));
                    else if (hostParent.indexOfChild(me) != hostParent.getChildCount() - 1) hostParent.bringChildToFront(me);
                } catch (Throwable t) {
                    leave("couldn't stay on top: " + t);
                }
            }
            @Override public void onChildViewRemoved(View parent, View child) { }
        };
        hostParent.setOnHierarchyChangeListener(hostKeep);
    }

    private void show() {
        if (state == GONE) return;   // left while loading (host mode: the cover couldn't be made)
        try {
            if (!preview && !pending()) { leave("the car's start-up screen continued meanwhile"); return; }
            if (root == null) cover();
            if (root == null) { leave("couldn't show the window"); return; }
            final FrameLayout f = frame;
            final LinearLayout col = this.col;
            if (themeChanged && hostParent != null) {   // drawn with last time's theme: once, before the profiles show
                if (bgView != null) bgView.invalidate();
                if (title instanceof TextView) { ((TextView) title).setTextColor(Palette.TEXT); ((TextView) title).setTypeface(Fonts.get(ctx, Fonts.SEMIBOLD)); }
            }
            // the profiles and status join the greeting, fading in together
            final LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.CENTER);
            row.setClipChildren(false); row.setClipToPadding(false);
            cards = new Cards(ctx);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, Palette.px(ctx, 300));
            cl.topMargin = Palette.px(ctx, 16);
            cl.bottomMargin = Palette.px(ctx, 8);
            row.addView(cards, cl);
            status = text("Starting…", 18, Palette.SUBTEXT, Fonts.REGULAR);
            row.addView(status, new LinearLayout.LayoutParams(-1, Palette.px(ctx, 30)));
            col.addView(row, new LinearLayout.LayoutParams(-1, -2));
            // The chosen profile's glide to the chip: its own small view over the whole window (inside the row's view it
            // would be cropped as soon as it left the row). Drawn once into a GPU layer, then only moved, scaled and
            // faded (view properties): no frame of the glide redraws the photo or the window.
            glide = new View(ctx) {
                @Override protected void onDraw(Canvas c) { if (cards != null) cards.drawGlidePhoto(c, getWidth()); }
            };
            glide.setVisibility(View.GONE);
            f.addView(glide, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
            shownAt = SystemClock.uptimeMillis();
            chosen = pick();
            for (int i = 0; i < 3; i++) { slotFrom[i] = slotTo[i] = slot(i, chosen); }
            slotsSet = true;
            unfoldAt = Long.MAX_VALUE;   // set once the car's screen is ready (tick): before that the start-up video covers it
            // The background is there from the first frame (a fade of the whole window let the car's own start-up screen
            // show through for a moment: a flicker); only the greeting, profiles and status fade in on top of it.
            row.setAlpha(0f);
            row.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            row.animate().alpha(1f).setDuration(FADE_MS).withEndAction(new Runnable() {
                @Override public void run() { row.setLayerType(View.LAYER_TYPE_NONE, null); }
            }).start();
            // The background window's way out (the system's fade) is set now, so it has reached the window manager by
            // the hand-over: a window's attributes go over on its next layout pass, too late if set as it's removed.
            fadeBackground(false);
            Log.i(TAG, "start-up chooser shown: car profile " + start + ", default " + def + ", countdown " + secs + " s");
            next();
        } catch (Throwable t) {
            leave("couldn't show: " + t);
        }
    }

    /** ccNC's default profile, unless it has a password (the car asks for that on its own screen): then the car's. */
    // ---- motion, after ccNC's own profile screen (userprofilehmi): the selected profile alone in the middle and a
    // little lower, then the row unfolds (the others grow in beside it, names fade in); taps slide the row so the
    // chosen profile is in the middle (400 ms) with a pulse of its ring; continuing shrinks it to 80% while it glides
    // towards the profile chip at the top left and everything else fades (1167 ms, ease in-out expo).
    // Shorter than ccNC's own (unfold 450, swap 400, hand-over 1167 ms): the head unit is at its busiest at start-up.
    static final long FADE_MS = 250, UNFOLD_DELAY_MS = 150, UNFOLD_MS = 300, SWAP_MS = 300, PULSE_UP_MS = 120,
            PULSE_DOWN_MS = 250, EXIT_MS = 750, EXIT_FADE_MS = 350;
    private long unfoldAt, swapAt = -1, pulseAt = -1, exitAt = -1;
    /**
     * Motion time (ms): the wall clock, except that one tick adds at most MAX_STEP_MS. When the head unit is too busy
     * to draw (the car closes its start-up screen, switches profile and brings Home up at the same moment; 62 frames
     * were skipped on the car), the motion waits and then plays in full instead of jumping to its end.
     */
    static final long MAX_STEP_MS = 40;
    private long motion, lastTick;
    private boolean unfoldStarted;

    private long motionNow() { return motion; }

    private long realExitAt;

    /**
     * Greeting and status fade first. The background window goes at the start (the window manager fades it, about
     * 0.5 s): removing a window blocks this thread for a moment, which is invisible while the glide has barely moved
     * but was a hitch in its fastest stretch (a third of the way, as before). As one window, the background fades over
     * the rest so Home shows through as the profile lands.
     */
    private void applyExitFades(long e) {
        float f = 1 - clamp01(e / (float) EXIT_FADE_MS);
        if (title != null) title.setAlpha(f);
        if (status != null) status.setAlpha(f);
        if (bgWin == null && bgView != null && bgView.getParent() == frame) bgView.setAlpha(1 - clamp01((e - EXIT_MS / 3f) / (EXIT_MS * 2 / 3f)));   // one window
    }

    /**
     * While something moves, ticks run once per display frame (Choreographer), so every frame moves by its own frame
     * time: no judder. While nothing does, a timer runs them, for the car's answers and the time-outs.
     */
    private final Choreographer.FrameCallback frameCb = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            frameMs = ns / 1000000L;
            countFrame(frameMs);
            tick.run();
        }
    };
    private long frameMs;

    private static final long REST_MS = 50;
    /** The next tick comes from the timer, not from a frame. */
    private boolean resting;

    /** Exactly one next tick: on the next frame while anything moves, else in REST_MS. */
    private void next() {
        if (moving()) {
            if (resting) { resting = false; lastTick = 0; }   // the motion clock goes on from here, without a jump
            Choreographer.getInstance().postFrameCallback(frameCb);
        } else {
            resting = true;
            frameMs = 0; lastFrameMs = 0;   // the time between two rests isn't a late frame
            ui.postDelayed(tick, REST_MS);
        }
    }

    /** What's drawn changes with every frame: the hand-over, the row unfolding or sliding, the ring's pulse or its countdown. */
    private boolean moving() {
        if (exitAt >= 0) return true;
        if (rearHidden) return false;   // the rear view is on: nothing of it is seen (rearWatch wakes it)
        long m = motionNow();
        return state == COUNTING || unfoldStarted && m < unfoldAt + UNFOLD_MS || swapAt >= 0 && m - swapAt < SWAP_MS
                || pulseAt >= 0 && m - pulseAt < PULSE_UP_MS + PULSE_DOWN_MS;
    }

    /** A tap, or the rear view went: draws it as it is now, and doesn't wait for the timer. */
    private void wake() {
        if (state == GONE || !resting) return;
        resting = false;
        lastTick = 0;
        ui.removeCallbacks(tick);
        if (cards != null) cards.invalidate();
        Choreographer.getInstance().postFrameCallback(frameCb);
    }

    // Frame timing for the log (the car's log only reports stalls of 30 frames or more).
    private long lastFrameMs;
    private int frames, slow, slowExit, framesExit;
    private long worst, worstExit;

    private void countFrame(long ms) {
        if (lastFrameMs != 0) {
            long gap = ms - lastFrameMs;
            boolean ex = exitAt >= 0;
            if (ex) framesExit++; else frames++;
            if (gap > 34) { if (ex) slowExit++; else slow++; }   // at least one frame missed
            if (ex) worstExit = Math.max(worstExit, gap); else worst = Math.max(worst, gap);
        }
        lastFrameMs = ms;
    }

    private void stepMotion() {
        long now = frameMs != 0 ? frameMs : SystemClock.uptimeMillis();
        if (lastTick != 0) motion += Math.min(MAX_STEP_MS, Math.max(0, now - lastTick));
        lastTick = now;
    }
    private final float[] slotFrom = new float[3], slotTo = new float[3];
    private boolean slotsSet;
    private View title, bgView, glide;

    /** -1 left, 0 middle, 1 right: the chosen profile is always in the middle, as on ccNC. */
    static int slot(int i, int chosen) {
        int o = ((i - chosen) % 3 + 3) % 3;
        return o == 0 ? 0 : o == 1 ? 1 : -1;
    }

    static float clamp01(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    static float inOutCubic(float t) { return t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2; }
    static float inOutExpo(float t) {
        if (t <= 0) return 0; if (t >= 1) return 1;
        return t < 0.5f ? (float) Math.pow(2, 20 * t - 10) / 2 : (2 - (float) Math.pow(2, -20 * t + 10)) / 2;
    }

    private float since(long at) { return at < 0 ? -1 : motionNow() - at; }

    /** Slides the row so profile {@code id} is in the middle. */
    private void moveTo(int id) {
        for (int i = 0; i < 3; i++) {
            float cur = slotsSet ? slotNow(i) : slot(i, id);
            slotFrom[i] = cur;
            slotTo[i] = slot(i, id);
        }
        slotsSet = true;
        swapAt = motionNow();
    }

    /** Where profile {@code i} is drawn now, in slots (-1, 0, 1). */
    private float slotNow(int i) {
        if (!slotsSet) return slot(i, chosen);
        float t = swapAt < 0 ? 1 : clamp01(since(swapAt) / SWAP_MS);
        return slotFrom[i] + (slotTo[i] - slotFrom[i]) * inOutCubic(t);
    }

    /** Round photos made in prepare() (off the UI thread), at the size the row shows the chosen profile. */
    private final Bitmap[] preRounds = new Bitmap[3];

    /** The chosen profile's diameter on this screen: 220 x the row's scale (row 300dp high, design 1920 x 400). */
    private int roundSize() {
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        float k = Math.min(dm.widthPixels / 1920f, 300 * dm.density / 400f);
        return Math.max(8, Math.round(220f * k));
    }

    static Bitmap makeRound(Bitmap b, int size) {
        if (b == null) return null;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Matrix mm = new Matrix();
        float sc = size / (float) Math.min(b.getWidth(), b.getHeight());
        mm.setScale(sc, sc);
        mm.postTranslate((size - b.getWidth() * sc) / 2f, (size - b.getHeight() * sc) / 2f);
        BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        sh.setLocalMatrix(mm);
        p.setShader(sh);
        c.drawCircle(size / 2f, size / 2f, size / 2f, p);
        return out;
    }

    private int pick() {
        return def >= 0 && def < 3 && !locked[def] ? def : start >= 0 && start < 3 ? start : 0;
    }

    private final ChooserFrames paints = new ChooserFrames();
    private int fullPaints, ringPaints, drawnFrames;
    private long drawNanos, worstDrawNanos;

    // The host can be drawing behind the factory camera long before a rear-view broadcast.
    // Its own canClose() checks both early camera and normal reverse. It also logs a full
    // status line, so sample at low frequency, with a fresh check at selection and expiry.
    private static final long HOST_CHECK_MS = 250;
    private long hostCheckAt;
    private boolean hostPaused;

    private boolean pauseHost(long now, boolean force) {
        if (hostOps == null || (!force && now < hostCheckAt)) return false;
        hostCheckAt = now + HOST_CHECK_MS;
        if (op(OP_BLOCKED)) {
            if (!hostPaused) {
                hostPaused = true;
                root.setVisibility(View.INVISIBLE); // leave the stock screen accessible
                state = WAITING;
                enabledAt = 0;
                waiting = false;
                asks = 0;
                say("");
            }
            return true;
        }
        if (hostPaused) {
            hostPaused = false;
            root.setVisibility(View.VISIBLE);
        }
        return false;
    }

    private final Runnable tick = new Runnable() { @Override public void run() {
        if (state == GONE) return;
        try {
            long now = SystemClock.uptimeMillis();
            stepMotion();
            if (!unfoldStarted && (preview || StartupScreen.enabled())) { unfoldStarted = true; unfoldAt = motionNow() + UNFOLD_DELAY_MS; }
            if (exitAt >= 0) {                                       // playing the hand-over to Home
                long e = motionNow() - exitAt;
                applyExitFades(e);
                if (inOutExpo(clamp01(e / (float) EXIT_MS)) >= CHIP_AT) releaseChip();   // landed: Home's chip shows under it (glidePlace)
                if (e >= EXIT_MS || now - realExitAt > 4000) { leave("the car continued" + (chosen >= 0 ? " (asked for profile " + chosen + ")" : "")); return; }
                if (e <= EXIT_FADE_MS + 50) cards.invalidate();   // the other profiles fading; nothing left after
                placeGlide();
                next();
                return;
            }
            if (hostOps != null && !op(OP_PENDING)) {
                // Host mode: the stock screen removes its window (and this view with it) in the same step as it hides
                // its root view, so there is no hand-over to play. (Not sys.boot.confirm_screen: after a soft start it
                // can still say true from the last start while the new screen is up.) Or the hook handed over to the
                // stock screen (canClose() said no for too long: its own Done button then continues; the profile is chosen).
                leave((op(OP_CONFIRMING) ? "the car continued" : "the stock screen takes over (the car didn't say it can continue)")
                        + (chosen >= 0 ? " (asked for profile " + chosen + ")" : ""));
                return;
            }
            if (hostOps != null && state != ASKED && op(OP_CONFIRMING)) {
                // the stock screen continued on its own (its 10 s timer, or a key): no more choosing here
                state = ASKED; waiting = false; askedAt = now;
                say("Continuing…");
                Log.i(TAG, "the car's screen continued by itself");
            }
            if ((preview ? state == ASKED && now - askedAt > 900 : hostOps == null && StartupScreen.confirmed())) {
                exitAt = motionNow();
                realExitAt = now;
                // Faded as cached layers (cheap on the head unit's GPU), driven by the motion clock in applyExitFades.
                fadeBackground(true);   // its fade was set in show(): it reached the window manager long ago
                for (View v : new View[]{title, status, bgWin == null ? bgView : null}) if (v != null) v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                startGlide();
                cards.invalidate();
                next();
                return;
            }
            if (now - shownAt > MAX_SHOWN_MS) { leave("still waiting after " + MAX_SHOWN_MS / 1000 + " s"); return; }
            if (pauseHost(now, hostPaused || (state == COUNTING && now - countFrom >= secs * 1000L))) {
                ui.postDelayed(this, HOST_CHECK_MS); // no Choreographer callbacks while blocked
                return;
            }
            if (state == WAITING) {
                if (enabledAt == 0 && (preview || StartupScreen.enabled())) enabledAt = now;
                boolean bootVideo = !preview && !WelcomeVideo.heard() && android.os.SystemClock.uptimeMillis() < BOOT_MS
                        && now - enabledAt < BOOT_VIDEO_WAIT_MS;
                if (enabledAt != 0 && now - enabledAt >= SETTLE_MS && !WelcomeVideo.playing() && !bootVideo) {
                    if (pauseHost(now, true)) { ui.postDelayed(this, HOST_CHECK_MS); return; }
                    if (chosen != start) StartupScreen.select(ctx, chosen);
                    countFrom = now;
                    state = COUNTING;
                }
            } else if (state == COUNTING) {
                // A video that starts under the countdown: starts again after it. Not on a late "stopped" (the count
                // was already showing, and going back from 2 s to 3 s looked broken).
                if (WelcomeVideo.playingNow()) countFrom = now;
                long left = secs * 1000L - (now - countFrom);
                if (left <= 0) ask(chosen, false);
                else say("Continuing as " + names[chosen] + " in " + ((left + 999) / 1000) + "s. Tap a profile to choose.");
            } else if (state == ASKED) {
                // The car said no (not ready: power, ACC, reverse, ...): stay, and ask again until it says yes.
                // A tap still continues at once, as Done does.
                if (hostOps != null) {
                    // Host mode: confirm() goes only through the stock canClose() check; until it says yes, ask again.
                    if (waiting && now - askedAt > (asks == 0 ? SELECT_MS : RETRY_MS) && !op(OP_CONFIRMING)) {
                        askedAt = now;
                        if (op(OP_CONTINUE)) {
                            waiting = false;
                            say(locked[chosen] ? "Enter " + names[chosen] + "'s password on the screen that opens" : "Continuing as " + names[chosen] + "…");
                            Log.i(TAG, "the car's screen continues as profile " + chosen);
                        } else {
                            // A refusal between probes must never leave a delayed auto-confirm armed.
                            hostCheckAt = 0;
                            if (pauseHost(now, true)) { ui.postDelayed(this, HOST_CHECK_MS); return; }
                            if (asks == 0) Log.i(TAG, "the car's screen isn't ready to continue: asking again every " + RETRY_MS / 1000 + " s");
                            say("Continuing as " + names[chosen] + " once the car is ready…");
                        }
                        asks++;
                    }
                } else if (now - askedAt > (waiting ? RETRY_MS : chosen != start ? ANSWER_SWITCH_MS : ANSWER_MS)) {
                    if (!waiting) Log.i(TAG, "the car didn't continue yet: asking again every " + RETRY_MS / 1000 + " s");
                    waiting = true;
                    if (!preview) StartupScreen.askContinue(ctx);
                    askedAt = now;
                    say("Waiting for the car to be ready. Tap a profile to continue now.");
                }
            }
            if (hostOps == null) { if (!resting && !rearHidden) cards.invalidate(); }
            else {
                long m = motionNow();
                boolean moving = (unfoldStarted && m >= unfoldAt && m - unfoldAt < UNFOLD_MS)
                        || (swapAt >= 0 && m - swapAt < SWAP_MS)
                        || (pulseAt >= 0 && m - pulseAt < PULSE_UP_MS + PULSE_DOWN_MS);
                int dirty = paints.repaint(moving, state == COUNTING, now);
                if (dirty == ChooserFrames.FULL) { fullPaints++; cards.invalidate(); }
                else if (dirty == ChooserFrames.RING) { ringPaints++; cards.invalidateRing(); }
            }
            next();
        } catch (Throwable t) {
            leave("error: " + t);
        }
    } };

    /** Asked, the car said no at least once: asking again every RETRY_MS. Host mode: not continued yet. */
    private boolean waiting;
    /** Host mode: how many times OP_CONTINUE was asked since the last choice. */
    private int asks;
    /** Host mode: the stock screen's selection is a broadcast; confirm() waits this long after it, so it lands first. */
    private static final long SELECT_MS = 600;

    /**
     * A tap or the end of the countdown: selection first, then the request. The countdown asks the car's screen,
     * which decides by its own checks; a tap continues at once, as the stock screen's Done button does.
     */
    private void ask(int id, boolean tapped) {
        if (id < 0 || id > 2 || !(state == COUNTING || tapped && state == ASKED && waiting)) return;
        if (tapped && pauseHost(SystemClock.uptimeMillis(), true)) return;
        if (id != chosen) moveTo(id);
        chosen = id;
        pulseAt = motionNow();
        if (!preview && (tapped || id != start)) StartupScreen.select(ctx, id);
        if (preview) Profiles.switchTo(ctx, id, null);   // the emulator demo: the car would switch on confirm
        if (hostOps != null) {
            // Host mode: a tap and the countdown are the same request: the selection now, then confirm() through the
            // stock canClose() check once the selection has landed (tick, state ASKED).
            askedAt = SystemClock.uptimeMillis();
            state = ASKED;
            waiting = true;
            asks = 0;
            say("Continuing as " + names[id] + "…");
            Log.i(TAG, "continuing as profile " + id + (tapped ? " (tap)" : " (countdown)"));
            return;
        }
        if (!preview && !(tapped ? StartupScreen.continueNow(ctx) : StartupScreen.askContinue(ctx))) { leave("ccNC's SystemUI step isn't active"); return; }
        askedAt = SystemClock.uptimeMillis();
        state = ASKED;
        waiting = false;
        say(locked[id] ? "Enter " + names[id] + "'s password on the screen that opens" : "Continuing as " + names[id] + "…");
        Log.i(TAG, "asked the car to continue as profile " + id + (tapped ? " (tap)" : " (countdown)"));
    }

    private String said = "";

    private void say(String s) {
        if (s.equals(said)) return;
        said = s;
        status.setText(s);
    }

    private final android.content.BroadcastReceiver video = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, android.content.Intent i) { WelcomeVideo.note(i); }
    };

    // ------------------------------------------------------------------ rear view

    private static final long REAR_MS = 100, REAR_RETRY_MS = 1000, REAR_SLOW_MS = 20;
    private Object pgs;
    private java.lang.reflect.Method rearOn;
    private boolean rearHidden, rearRead, rearSlow;
    private long rearTriedAt = -1;

    /**
     * The car's "rear view on" (PgsManager.requestReverseStatus, what the stock start-up screen follows): on in R at
     * once, also at start-up, unlike stock's REVERSE_ON broadcast, which can then come 20 s late. False if unreadable.
     */
    private boolean rearViewOn() {
        long now = android.os.SystemClock.uptimeMillis();
        // A PgsManager made before the parking service is up only looks the service up then: made again, at most every
        // second, until a read works.
        if (rearOn == null && (rearTriedAt < 0 || now - rearTriedAt >= REAR_RETRY_MS)) {
            rearTriedAt = now;
            try {
                Class<?> pk = Class.forName("com.hkmc.pgs.PgsManager");
                pgs = pk.getConstructor(Context.class).newInstance(ctx.getApplicationContext());
                rearOn = pk.getMethod("requestReverseStatus");
            } catch (Throwable t) {
                pgs = null; rearOn = null;
                if (!rearRead) Log.w(TAG, "rear view: can't read it yet: " + t);
            }
        }
        if (rearOn == null) return false;
        try {
            boolean on = Boolean.TRUE.equals(rearOn.invoke(pgs));
            long took = android.os.SystemClock.uptimeMillis() - now;
            if (!rearRead) { rearRead = true; Log.i(TAG, "rear view readable: " + (on ? "on" : "off")); }
            if (took > REAR_SLOW_MS && !rearSlow) { rearSlow = true; Log.w(TAG, "rear view: a read took " + took + " ms"); }
            return on;
        } catch (Throwable t) {
            pgs = null; rearOn = null;   // made again on a later tick
            return false;
        }
    }

    private final Runnable rearWatch = new Runnable() {
        @Override public void run() {
            if (state == GONE) return;
            boolean on = rearViewOn();
            if (on && !camWarmed) warmCamera();
            if (on != rearHidden) {
                rearHidden = on;
                Log.i(TAG, on ? "rear view on: chooser hidden" : "rear view off: chooser shown again");
                if (!on) wake();
            }
            hideForRearView(bgWin, rearHidden);   // each time: a window added meanwhile (cover, show) gets it too
            hideForRearView(root, rearHidden);
            ui.postDelayed(this, REAR_MS);   // also while unreadable: rearViewOn() makes it again every second
        }
    };

    private boolean camWarmed;

    /**
     * In R at start-up, ccNC Camera is opened only when the car hands the early camera over, about 12 s later. Started
     * cold then, it took 1.7 s, and Home was seen over the camera picture meanwhile: its process starts now instead and
     * loads what the camera screen needs (Warm in ccNC Camera). Once per start-up; nothing is drawn.
     */
    private void warmCamera() {
        if (Creta.is() || Backend.hmgapi()) { camWarmed = true; return; }
        camWarmed = true;
        try {
            ctx.sendBroadcast(new android.content.Intent("dev.ccnc.camera.WARM").setPackage("dev.ccnc.camera")
                    .addFlags(0x20 /* FLAG_INCLUDE_STOPPED_PACKAGES */ | 0x10000000 /* FLAG_RECEIVER_FOREGROUND: not behind the boot broadcasts */));
            Log.i(TAG, "rear view on: ccNC Camera warming up");
        } catch (Throwable t) {
            Log.w(TAG, "ccNC Camera warm-up: " + t);
        }
    }

    /** See-through (window alpha 0) and not touchable, or back as it was. */
    private void hideForRearView(View w, boolean hide) {
        if (w == null || !(w.getLayoutParams() instanceof WindowManager.LayoutParams)) return;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) w.getLayoutParams();
        boolean hidden = (lp.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0 && lp.alpha == 0f;
        if (hidden == hide) return;
        lp.alpha = hide ? 0f : 1f;
        if (hide) lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else lp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try { ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).updateViewLayout(w, lp); }
        catch (Throwable t) { Log.w(TAG, "rear view: window", t); }
    }

    private void leave(String why) {
        if (state == GONE && root == null) return;   // (on the chooser's own thread, like everything here)
        state = GONE;
        ui.removeCallbacks(rearWatch);
        try { ctx.unregisterReceiver(video); } catch (Throwable ignored) { }
        Log.i(TAG, "start-up chooser closed: " + why);
        ui.removeCallbacks(tick);
        try { Choreographer.getInstance().removeFrameCallback(frameCb); } catch (Throwable ignored) { }
        Log.i(TAG, "start-up chooser frames: " + frames + " (" + slow + " late, worst " + worst + " ms); hand-over "
                + framesExit + " (" + slowExit + " late, worst " + worstExit + " ms)");
        if (hostOps != null && cards != null) Log.i(TAG, "host chooser draws=" + drawnFrames
                + " full=" + fullPaints + " ring=" + ringPaints + " canvasMs=" + drawNanos / 1000000L
                + " maxMs=" + worstDrawNanos / 1000000L + " hardware=" + cards.isHardwareAccelerated());
        if (bgWin != null) {
            try { ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).removeView(bgWin); } catch (Throwable ignored) { }
            bgWin = null;
        }
        if (hostOps != null) try { op(OP_LEFT); } catch (Throwable ignored) { }   // host mode: the hook's crash marker goes
        if (root != null && hostParent != null) {
            // Host mode: out of the stock root (the stock screen is then what's seen, if it's still up)
            try { hostParent.setOnHierarchyChangeListener(null); } catch (Throwable ignored) { }   // (the stock screen sets none)
            try { if (root.getParent() == hostParent) hostParent.removeView(root); } catch (Throwable ignored) { }
            root = null;
        }
        if (root != null) {
            try { ((WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE)).removeView(root); } catch (Throwable ignored) { }
            root = null;
        }
        synchronized (StartupChooser.class) { if (current == this) current = null; }
        releaseChip();
        if (hostParent != null) return;   // the host's main thread: nothing of ours to end
        // The thread ends once the window's last messages are through; the app hears about it on its main thread.
        ui.post(new Runnable() { @Override public void run() { ui.getLooper().quit(); } });
        if (closed != null) main.post(new Runnable() { @Override public void run() {
            try { closed.run(); } catch (Throwable t) { Log.w(TAG, "closed", t); }
        } });
    }


    /** Same wording as ccNC Home's welcome page. */
    private static String greeting() {
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        return hour < 5 ? "Good night" : hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
    }

    private TextView text(String t, float size, int color, int face) {
        TextView v = new TextView(ctx);
        v.setText(t);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Fonts.get(ctx, face));
        v.setGravity(Gravity.CENTER);
        return v;
    }

    /** The glide view at the chosen profile's full size, in a GPU layer, placed where the profile is. */
    private void startGlide() {
        if (glide == null || cards == null || chosen < 0 || chosen > 2) return;
        int size = Math.max(8, Math.round(220f * cards.k()));
        glide.setLayoutParams(new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.LEFT));
        glide.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        glide.setVisibility(View.VISIBLE);
        placeGlide();
    }

    private final float[] glidePos = new float[4];

    private void placeGlide() {
        if (glide == null || cards == null || glide.getVisibility() != View.VISIBLE) return;
        if (!cards.glidePlace(glide, glidePos)) { glide.setAlpha(0f); return; }
        int size = glide.getLayoutParams().width;
        glide.setTranslationX(glidePos[0] - size / 2f);
        glide.setTranslationY(glidePos[1] - size / 2f);
        glide.setScaleX(glidePos[2]);
        glide.setScaleY(glidePos[2]);
        glide.setAlpha(glidePos[3]);
    }

    /** Three round profiles; the one that will be asked for is large, with the countdown ring (or a turning ring once asked). */
    private final class Cards extends View {
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG),
                ring = new Paint(Paint.ANTI_ALIAS_FLAG), press = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float[] cx = {-240, 0, 240};
        private final int[] order = new int[3];
        /** Each profile photo cut round once at the largest size it is shown (220 x scale): a frame only stamps it. */
        private final Bitmap[] rounds = new Bitmap[3];
        private final Rect src = new Rect();
        private final RectF dst = new RectF();

        private Bitmap round(int i) {
            if (rounds[i] == null && preRounds[i] != null) rounds[i] = preRounds[i];
            if (rounds[i] != null || photos[i] == null) return rounds[i];
            int size = Math.max(8, Math.round(220f * k()));
            Bitmap b = photos[i];
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            Matrix mm = new Matrix();
            float sc = size / (float) Math.min(b.getWidth(), b.getHeight());
            mm.setScale(sc, sc);
            mm.postTranslate((size - b.getWidth() * sc) / 2f, (size - b.getHeight() * sc) / 2f);
            BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            sh.setLocalMatrix(mm);
            p.setShader(sh);
            c.drawCircle(size / 2f, size / 2f, size / 2f, p);
            rounds[i] = out;
            return out;
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { for (int i = 0; i < 3; i++) rounds[i] = null; }

        /** The round photo {@code i} centred at (x, y), diameter d. */
        private void photo(Canvas c, int i, float x, float y, float d, float alpha) {
            Bitmap r = round(i);
            if (r == null) {
                img.setShader(null);
                img.setColor(0x33FFFFFF);
                img.setAlpha((int) (0x33 * alpha));
                c.drawCircle(x, y, d / 2f, img);
                return;
            }
            src.set(0, 0, r.getWidth(), r.getHeight());
            dst.set(x - d / 2f, y - d / 2f, x + d / 2f, y + d / 2f);
            img.setShader(null);
            img.setAlpha((int) (255 * alpha));
            c.drawBitmap(r, src, dst, img);
        }
        private int down = -1;

        Cards(Context c) {
            super(c);
            setClickable(true);
            setSoundEffectsEnabled(false);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeCap(Paint.Cap.ROUND);
        }

        float k() { return Math.min(getWidth() / 1920f, getHeight() / 400f); }
        void invalidateRing() {
            // Outside transitions the chosen profile is centred. Include the stroke and AA.
            int radius = (int) Math.ceil(124f * k()) + 3;
            int x = getWidth() / 2, y = (int) my();
            invalidate(x - radius, y - radius, x + radius, y + radius);
        }
        private float my() { return getHeight() * 0.40f; }

        private int hit(float x, float y) {
            float k = k(), mx = getWidth() / 2f;
            for (int i = 0; i < 3; i++) if (Math.abs(x - (mx + 240f * slotNow(i) * k)) < 120 * k && Math.abs(y - my()) < 150 * k) return i;
            return -1;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: down = state == COUNTING || state == ASKED && waiting ? hit(e.getX(), e.getY()) : -1; invalidate(); return true;
                case MotionEvent.ACTION_MOVE: if (down >= 0 && hit(e.getX(), e.getY()) != down) { down = -1; invalidate(); } return true;
                case MotionEvent.ACTION_UP:
                    int i = down;
                    down = -1;
                    invalidate();
                    if (i >= 0 && hit(e.getX(), e.getY()) == i) { ask(i, true); wake(); }
                    return true;
                case MotionEvent.ACTION_CANCEL: down = -1; invalidate(); return true;
            }
            return true;
        }

        /** The chosen profile's photo filling the glide view (drawn once, into its layer). */
        void drawGlidePhoto(Canvas c, int size) {
            if (chosen >= 0 && chosen <= 2) photo(c, chosen, size / 2f, size / 2f, size, 1f);
        }

        /**
         * Where the chosen profile is on its way to the chip: centre x and y in the coordinates of {@code on}'s parent
         * (the window), scale and alpha into {@code out}. False when there's nothing to show.
         */
        boolean glidePlace(View on, float[] out) {
            if (exitAt < 0 || chosen < 0 || chosen > 2) return false;
            View parent = (View) on.getParent();
            long now = motionNow();
            float exit = inOutExpo(clamp01((now - exitAt) / (float) EXIT_MS));
            int[] a = new int[2], b = new int[2];
            getLocationInWindow(a); parent.getLocationInWindow(b);
            float k = k(), ox = a[0] - b[0], oy = a[1] - b[1];
            float x0 = ox + getWidth() / 2f + 240f * slotNow(chosen) * k, y0 = oy + my();
            // ccNC Home's profile chip, in screen pixels: left margin 20dp, photo 36dp wide starting 4dp in, in a
            // 64dp-high top bar (HomeActivity / ProfileChip). The window starts at the screen's top left.
            float dp = ctx.getResources().getDisplayMetrics().density;
            float tx = (20 + 4 + 18) * dp - b[0], ty = 32 * dp - b[1], endScale = 36 * dp / (220f * k);
            float x = x0 + (tx - x0) * exit, y = y0 + (ty - y0) * exit;
            float scale = 1f + (endScale - 1f) * exit;
            float alpha = 1f;   // lands solid on Home's chip (shown under it from CHIP_AT), then the window goes
            if (alpha <= 0.01f || scale <= 0.01f) return false;
            out[0] = x; out[1] = y; out[2] = scale; out[3] = alpha;
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            // A drawing error mustn't take the host down (host mode: SystemUI): the chooser leaves instead.
            long before = System.nanoTime();
            try {
                if (hostOps != null && drawnFrames == 0)
                    Log.i(TAG, "host chooser first draw canvasHardware=" + c.isHardwareAccelerated()
                            + " windowHardware=" + isHardwareAccelerated());
                drawCards(c);
            }
            catch (Throwable t) { ui.post(new Runnable() { @Override public void run() { leave("drawing failed"); } }); Log.w(TAG, "draw", t); }
            finally {
                long cost = System.nanoTime() - before;
                drawnFrames++;
                drawNanos += cost;
                worstDrawNanos = Math.max(worstDrawNanos, cost);
            }
        }

        private void drawCards(Canvas c) {
            float k = k(), mx = getWidth() / 2f, my = my();
            long now = SystemClock.uptimeMillis(), mnow = motionNow();   // wall clock for the countdown, motion clock for movement
            // Opening: until the row unfolds, only the chosen profile shows, 35 px lower; then the others grow in.
            float unfold = inOutCubic(clamp01((mnow - unfoldAt) / (float) UNFOLD_MS));
            // Hand-over to Home: the chosen profile shrinks to 80% and glides to the profile chip at the top left.
            float exit = exitAt < 0 ? 0 : inOutExpo(clamp01((mnow - exitAt) / (float) EXIT_MS));
            float exitFade = exitAt < 0 ? 1 : 1 - clamp01((mnow - exitAt) / (float) EXIT_FADE_MS);
            for (int i = 0, n = 0; i < 3; i++) if (i != chosen) order[n++] = i;
            order[2] = chosen >= 0 ? chosen : 2;
            for (int i : order) {
                boolean on = i == chosen;
                float slot = slotNow(i);
                float base = on ? 220f : 180f;
                float d = base * k * (i == down ? 0.94f : 1f);
                float x = mx + 240f * slot * k, y = my;
                float alpha = on ? 1f : 0.7f, scale = 1f;
                if (on) y += 35f * k * (1 - unfold);
                else { scale = unfold; alpha *= unfold; }
                if (exitAt >= 0) {
                    if (on) continue;   // drawn by the glide layer
                    alpha *= exitFade;
                }
                // tap: the ring widens and settles; asked: the photo breathes until the car continues
                if (alpha <= 0.01f || scale <= 0.01f) continue;
                d *= scale;
                photo(c, i, x, y, d, alpha);
                if (i == down) {
                    press.setColor(Palette.PRESS);
                    c.drawCircle(x, y, d / 2f, press);
                }
                if (on && exitAt < 0) {
                    float p = since(pulseAt), widen = 0;
                    if (p >= 0 && p < PULSE_UP_MS) widen = inOutCubic(p / PULSE_UP_MS);
                    else if (p >= PULSE_UP_MS && p < PULSE_UP_MS + PULSE_DOWN_MS) widen = 1 - inOutCubic((p - PULSE_UP_MS) / PULSE_DOWN_MS);
                    float f = (238f + 22f * widen) * k * scale;
                    r.set(x - f / 2, y - f / 2, x + f / 2, y + f / 2);
                    ring.setStrokeWidth(7f * k);
                    ring.setColor(Palette.alpha(Palette.TEXT, (int) (0x33 * unfold)));
                    c.drawArc(r, 0, 360, false, ring);
                    ring.setColor(Palette.ACCENT);
                    if (state == COUNTING) {          // a full ring that runs backwards to nothing
                        float left = Math.max(0f, 1f - (now - countFrom) / (secs * 1000f));
                        c.drawArc(r, -90, 360f * left, false, ring);
                    }   // asked: the ring stays empty and the photo still until the car continues (a turning ring
                        // looked like a second countdown while the head unit stalled)
                }
                float nameAlpha = (on ? 1f : 0.7f) * unfold * exitFade;
                if (nameAlpha <= 0.01f) continue;
                // Names and the Password caption keep to the text floor (Screen.textK) on the 8" unit; a name that would
                // then run into its neighbour's shrinks back toward its plain size (a slot is 240 apart).
                float tk = Screen.textK(k);
                text.setTypeface(Fonts.get(getContext(), on ? Fonts.SEMIBOLD : Fonts.REGULAR));
                text.setTextSize((on ? 38f : 30f) * tk);
                float nw = text.measureText(names[i]), room = 228f * k;
                if (tk > k && nw > room) text.setTextSize(Math.max((on ? 38f : 30f) * k, text.getTextSize() * room / nw));
                text.setColor(on ? Palette.TEXT : Palette.SUBTEXT);
                text.setAlpha((int) (255 * nameAlpha));
                text.setTextAlign(Paint.Align.CENTER);
                c.drawText(names[i], x, y + 170f * k * scale, text);
                if (locked[i]) {
                    text.setTextSize(22f * tk);
                    text.setColor(Palette.SUBTEXT);
                    text.setAlpha((int) (255 * nameAlpha));
                    c.drawText("Password", x, y + 206f * k * scale, text);
                }
            }
        }
    }
}
