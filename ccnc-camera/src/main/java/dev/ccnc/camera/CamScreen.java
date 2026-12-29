package dev.ccnc.camera;

import android.content.ContextWrapper;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.DayNight;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.NinePatchArt;
import dev.ccnc.common.Notice;
import dev.ccnc.common.Palette;

/**
 * ccNC Camera: the surround-view picture in ccNC's own camera layout, while parked. Laid out like ccNC's camera
 * screen (its extcamera QML) with ccNC's own camera art: a black 140 px column of 128 px button cells at the left
 * (the rear and front views, each with an arrow that opens the other views beside it, then Settings, and Back at the
 * bottom), the picture beside it, and a 640 px settings panel at the right. The picture itself (its car, its guide
 * lines) comes from the camera module; ccNC only adds layers over it.
 *
 * Reverse is never ours: the stock camera app keeps reverse, its warnings and its timing. So this screen:
 * - opens the camera only when the car says P and not reversing, and checks again right before the picture starts;
 * - checks every 50 ms while open, and on any other gear (or a gear it can't read) lets the camera go and closes,
 *   within 50 ms plus however long a camera call already running takes;
 * - lets the camera go and closes when a stock camera screen shows (com.hkmc.intent.action.CAMERA_APP_START, which
 *   the stock AvmMode and RearMode send each time their screen comes up) or the stock surround view turns on
 *   (com.hkmc.intent.action.AVM_ON), on a camera error, and whenever it leaves the screen; pauses the picture after
 *   3 minutes; never runs in the background (closed, it waits in the back, stopped, for the next open).
 * The view picked last time is shown on the buttons but not re-sent on opening: from here that command may wake the
 * stock surround view (car test pending), so it is sent only when a view is tapped.
 * Known gap: for reverse the stock app retries a busy camera every 500 ms, so shifting to R at the very moment this
 * screen holds the camera can bring the stock picture up to about half a second late; the stock surround view
 * started in P (its button, parking assist) retries only in reverse, so if it starts before this screen notices, it
 * can stay blank until the button is pressed again.
 *
 * Off the car (no camera service) it shows {@link DemoFeed} in place of the picture, so it can be judged on the
 * emulator. Art: ./build-assets.sh copies it from a ccNC firmware dump.
 */
final class CamScreen extends ContextWrapper {
    /**
     * Where this screen is shown: {@link CameraActivity} (the activity, opened by the camview LivePatch step) or
     * {@link CamWindow} (a system window over stock's own camera window, shown on the parking service's own signals).
     */
    interface Host {
        /** True for the activity: the task moves and covers (reclaim, back task) apply only there. */
        boolean activity();
        Intent intent();
        void setContent(View root);
        /** The window's alpha 0 and not touchable (the early wait), or back. */
        void seeThrough(boolean on);
        void setVisible(boolean on);
        int format();
        boolean finishing();
        int taskId();
        /** Activity: to the back (false if it couldn't). Window: hidden. */
        boolean toBack();
        void finish();
        /** Window: the driver closed it (Back, Settings): not shown again for this view. */
        void dismissed();
    }

    private final Host host;

    CamScreen(Context base, Host host) {
        super(base);
        this.host = host;
    }
    private static final String TAG = Svm.TAG;
    private static final long WATCH_MS = 50, MAX_ON_MS = 3 * 60 * 1000, SURFACE_WAIT_MS = 3000,
            MENU_MS = 8000;
    // ccNC's camera layout (px; ccNC draws 1:1 on its 1920 x 720 screen, as this one is)
    private static final int RAIL = 140, CELL = 128, GAP = 12, TOP = 12, PANEL = 640;
    private static final int TEXT = 0xFFFFFFFF, LABEL = 0xFFD1D1D1;

    private static final String[] PAINT_LABELS = {"Off", "Black", "Grey", "Silver", "Red", "Blue", "Teal", "Green", "Gold"};
    /** Body colours, the same as the restyled stock car pictures (ccnc-rearcam Skin.PAINTS); index 0 = off. */
    private static final int[] PAINTS = {0, 0xFF15181E, 0xFF4A4F56, 0xFF9DA2A8, 0xFF8E1418, 0xFF1D3866, 0xFF1F6468,
            0xFF2E4A3A, 0xFF8A7650};
    private static final String[] PAINT_IDS = {"stock", "black", "grey", "silver", "red", "blue", "teal", "green", "gold"};
    /** The views, in the stock buttons' order: wide, top view with the camera, corners (Svm.FRONT / Svm.REAR). */
    private static final String[] REAR_ICONS = {"cam_ic_rear_01", "cam_ic_rear_02", "cam_ic_rear_03"},
            FRONT_ICONS = {"cam_ic_front_01", "cam_ic_front_02", "cam_ic_front_03"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private Svm svm;
    private int lastVm = -2, lastGear = -2;
    private Overlays overlays;              // what stock draws over the picture: RCTA, door icon, caption, zoom, error
    private boolean car, resumed, paused, failed;
    /** Car test (--ez draw_only true): don't open the camera, only draw, with the picture area see-through. */
    private boolean drawOnly;
    private int moduleOff;
    /**
     * Draw only, no surround-view module (Svm.rearOnly, read on resume): rear-camera-only cars have no view
     * mode to close this screen, so it closes on stock's REVERSE_OFF, once the parking service's "rear view on"
     * (Svm.rearView) has been on and then reads off twice in a row, or after two reads that are P or "rear view off"
     * with P among them (there the stock screen is the vehicle-settings camera, which stays stock). The module's view
     * mode isn't used for them. A variant that can't be read yet (start-up) is read again every tick until it can.
     */
    private boolean noModule, rearSeen, variantUnknown;
    private int rearOff;
    private boolean moduleSeen;             // draw only: the module has shown a view since this screen came up
    /**
     * Draw only, opened in P: invisible and not touchable until the module shows a view. Right after start-up the car
     * delivers stock's camera broadcasts up to 20 s late (car log 2026-12-16), and such a late one in P would flash
     * this screen open and closed; now it closes after 1 s without ever having been seen.
     */
    private boolean unseen;
    /**
     * Opened hidden in R at start-up, while the car's early camera still shows (Warm): the screen is built then, and
     * shown at the handover (the module shows a view, its state can't be read, or stock's CAMERA_APP_START), so nothing
     * (Home) is seen between the early camera and this screen. Hidden as a see-through, untouchable window, not no
     * window: a focused app without one would hold the car's keys. Closes unseen if the car is back in P first, or after
     * EARLY_MAX_MS from the open (then stock's own screen takes over, as without ccNC Camera).
     */
    private boolean early;
    private long earlyAt;
    private static final long EARLY_MAX_MS = 25 * 1000;
    /**
     * The task that was in front when this screen opened (not Home, not stock's camera app), brought back when this
     * screen closes itself. Android 4.4 decides where a finishing task goes from which stack had focus last, not from
     * the app the driver was in, so finish() alone sometimes went to Home instead of that app.
     */
    private int backTask = -1;
    private String backPkg;
    /** Home was in front when this screen opened: closing shows Home again. */
    private boolean backHome;
    /** Closed (park): the task is on its way to the back; nothing more to do until the next open. */
    private boolean parked;
    /**
     * Stopped since the last open: kept in the back. Only a new open (onNewIntent) shows it again; brought back any
     * other way (Back from another app, which Android 4.4 can resume it under) it goes straight back.
     */
    private boolean kept;
    /**
     * Another app came in front of this screen in R (CarPlay or Android Auto connecting, a call, the Home key): stock's
     * camera window sits above every app, so nothing covers it there. This screen takes the front back at once
     * (reclaim, from onPause), before the other app draws, so stock's watchdog (which tolerates a short cover) never
     * shows its own screen and nothing flickers. reclaiming: asked for, until onResume (or RECLAIM_WAIT_MS: on
     * Android 4.4 moveTaskToFront does nothing for 5 s after the Home key). At most RECLAIM_MAX times in
     * RECLAIM_WINDOW_MS (an app that keeps pushing itself forward): after that this screen stops taking the front back
     * itself and stock's watchdog shows stock's own screen, which no app can cover; stock's CAMERA_APP_START (CamView,
     * ccNC Home's CamLaunch, at most every 2 s) still reopens it, so such an app makes the screens alternate at that pace.
     */
    private boolean reclaiming;
    /** Emulator (debuggable demo builds, --ez reverse true): treated as in R, to check the reclaim without a car. */
    private boolean demoReverse;
    private int reclaims;
    private long reclaimFrom;
    private static final int RECLAIM_MAX = 5;
    private static final long RECLAIM_WINDOW_MS = 10 * 1000, RECLAIM_WAIT_MS = 2000;
    private boolean stopped;
    private volatile boolean alphaReady;
    private long resumedAt;
    private SharedPreferences prefs;

    private GLSurfaceView clear;
    private DemoFeed demo;
    private FrameLayout pic;                // the picture area: 140..1920, or 0..1280 on rear-camera-only cars
    private View railView, rearSide, ampmView, clockBox;
    private Pdw pdw;                        // the parking-sensor view on the right (rear-camera-only cars)
    /** The rear-camera-only layout is up (rearLayout); demoRear: asked for on the emulator (--ez rear_only true). */
    private boolean rearLayout, demoRear;
    private View cover;                     // black over the picture area until the camera is on
    private CarTint tint;
    private CamButton rearBtn, frontBtn, setBtn;
    private ImageView rearArrow, frontArrow;
    private FrameLayout menu;              // the other views, beside the cell
    private CamButton[] menuItems;
    private boolean menuFront;
    private View panel, adjustBar;
    private CamSlider slider;
    private TextView sliderValue, brightTitle;
    private LinearLayout status;
    private ImageView statusIcon;
    private TextView statusText, statusButton;
    private String shown = "";             // the status now on screen ("" = none)

    private boolean front;
    /** The module's 3D view (requestSelectMenu 18, view_mode 19), turned by dragging on the picture. */
    /** In front (CamView drops stock's repeated asks meanwhile). */
    static volatile boolean showing;
    private boolean threeD, offSent;
    private long chosenAt;
    private CamButton backBtn;
    private long lastTouch;
    private int touchX = -1, touchY = -1;
    private int layout;                     // 0 wide, 1 top view, 2 corners

    // ------------------------------------------------------------------ lifecycle

    void create() {
        dev.ccnc.common.Themes.apply(this);
        prefs = getSharedPreferences("camera", MODE_PRIVATE);
        svm = new Svm(this);
        car = svm.onCar();
        readIntent();
        if (CamButton.art(this, "cam_btn_close_bg_n") == null) Log.w(TAG, "no ccNC camera art: run ./build-assets.sh");
        host.setContent(build());
        openFresh();
        if (!car && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            // emulator check of the status screens (debuggable demo builds only): --es status parked|failed|paused
            String k = host.intent().getStringExtra("status");
            if ("parked".equals(k) || "failed".equals(k) || "paused".equals(k)) show(k);
            if (host.intent().getBooleanExtra("panel", false)) togglePanel();
            if (host.intent().getBooleanExtra("menu", false)) toggleMenu(false);
            demoRear = host.intent().getBooleanExtra("rear_only", false);
            demoReverse = host.intent().getBooleanExtra("reverse", false);
            rearLayout(demoRear);
            // emulator check of the parking-sensor view: am broadcast -a dev.ccnc.camera.PDW_TEST --ei type T --ei status S
            registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context x, Intent i) { Pdw.test(i.getIntExtra("type", 0), i.getIntExtra("status", 0)); }
            }, new IntentFilter("dev.ccnc.camera.PDW_TEST"));
        }
    }

    /**
     * Opened again while this screen was kept in the back (park): the same views, so the camera button shows it at once
     * instead of building the screen anew each time (0.8 to 1.1 s on a 2023 EV6 log, 2026-12-17).
     */
    void newIntent(Intent i) {
        if (!kept) {
            // Already in front (ccNC Home's CamLaunch opens it on every stock CAMERA_APP_START): keep the screen as it is
            if (early && !(drawOnly && i.getBooleanExtra("early", false))) endEarly("opened again");
            return;
        }
        readIntent();
        openFresh();
    }

    /** Window: shown again (the first show runs {@link #create}). */
    void reopen() {
        readIntent();
        openFresh();
    }

    private void readIntent() {
        drawOnly = car && host.intent().getBooleanExtra("draw_only", false);
        early = drawOnly && host.intent().getBooleanExtra("early", false);
    }

    /** What every open starts from, the first one or a reused screen. */
    private void openFresh() {
        parked = false;
        kept = false;
        offSent = false;
        backTask = -1; backPkg = null; backHome = false;
        seeThrough(early);
        if (early) {
            earlyAt = SystemClock.uptimeMillis();
            Log.i(TAG, "early: opened hidden while the early camera shows, module view " + svm.viewMode());
        }
        front = false;   // follows the module (follow()): rear in P and R, front when it shows one (D)
        threeD = prefs.getBoolean("3d", false);
        layout = Math.max(0, Math.min(2, prefs.getInt("layout", 1)));
        chosenAt = 0;
        main.removeCallbacks(closeMenu);
        menu.setVisibility(View.GONE);
        if (panel.getVisibility() == View.VISIBLE) panel.setVisibility(View.GONE);
        if (car) cover.setVisibility(View.VISIBLE);
        show("");
        refresh();
        rememberBack();
    }

    void resume() {
        if (kept) {
            // Resumed without a new open: stale (its back task, gear and module state are from an earlier open)
            Log.i(TAG, "resumed without an open: back to the back");
            if (!host.toBack()) host.finish();
            return;
        }
        resumed = true;
        parked = false;
        showing = true;
        reclaiming = false;
        stopped = false;
        paused = failed = false;
        resumedAt = SystemClock.uptimeMillis();
        moduleOff = 0;
        moduleSeen = false;
        int v = drawOnly ? svm.variant() : 3;
        variantUnknown = v < 0;
        noModule = v >= 0 && v <= 2;
        rearLayout(noModule || demoRear);
        if (rearLayout) openPdw();
        rearSeen = false;
        rearOff = 0;
        setUnseen(!early && drawOnly && svm.gear() == Svm.PARKED);
        if (clear != null) clear.onResume();
        brightTitle.setText(dev.ccnc.common.Lang.part(DayNight.night() ? "Brightness: Night" : "Brightness: Daylight"));
        IntentFilter f = new IntentFilter("com.hkmc.intent.action.AVM_ON");
        f.addAction("com.hkmc.intent.action.CAMERA_APP_START");
        f.addAction("com.hkmc.intent.action.REVERSE_OFF");
        registerReceiver(avmOn, f);
        if (overlays != null) overlays.start();
        main.post(watch);
    }

    /**
     * Activity.setVisible, not the decor's visibility: after onResume the framework's makeVisible() sets the decor
     * VISIBLE again; setVisible(false) skips it, so the window isn't even added until setVisible(true).
     */
    /** The handover: the screen shows from now on, with the normal R rules. */
    private void endEarly(String why) {
        if (!early) return;
        early = false;
        seeThrough(false);
        Log.i(TAG, "early: shown at the handover (" + why + ") after "
                + (SystemClock.uptimeMillis() - earlyAt) + " ms");
    }

    /** Window alpha 0 and not touchable (the early wait), or back as it was. */
    private void seeThrough(boolean on) {
        host.seeThrough(on);
    }

    private void setUnseen(boolean u) {
        if (u == unseen || !host.activity()) return;   // the window shows only once the car shows a view
        unseen = u;
        host.setVisible(!u);
        if (u) Log.i(TAG, "draw only: opened in P, hidden until the module shows a view");
        else Log.i(TAG, "draw only: module shows a view, screen shown");
    }

    void pause() {
        // Paused while the car is in R and this screen didn't close itself: another app is coming up on top
        boolean covered = host.activity() && (car && drawOnly || demoReverse) && !parked && !host.finishing() && !kept
                && inReverse();
        resumed = false;
        showing = false;
        main.removeCallbacks(watch);
        main.removeCallbacks(closeMenu);
        stop("left the screen");
        try { unregisterReceiver(avmOn); } catch (IllegalArgumentException ignored) { }
        if (overlays != null) overlays.stop();
        if (pdw != null) pdw.close();
        alphaReady = false;
        if (clear != null) clear.onPause();
        if (tint.adjusting()) adjust(false);
        if (covered) reclaim();
    }

    /** R: the car's rear view is on and the gear isn't P (rear view alone reads on in P too with a module view). */
    private boolean inReverse() {
        if (!car) return demoReverse;
        return svm.gear() != Svm.PARKED && svm.rearView() == 1;
    }

    /** The reclaim didn't bring this screen back: covered for good, stopped as after any other cover (kept). */
    private final Runnable reclaimCheck = new Runnable() {
        @Override public void run() {
            if (!reclaiming || resumed) return;
            reclaiming = false;
            Log.w(TAG, "covered in R: didn't come back in front, stock's screen shows");
            if (stopped && !parked) { kept = true; parked = true; }
        }
    };

    /** Covered in R: back in front at once (see reclaiming). The covering app is where this screen goes back to after R. */
    private void reclaim() {
        long now = SystemClock.uptimeMillis();
        if (now - reclaimFrom > RECLAIM_WINDOW_MS) { reclaimFrom = now; reclaims = 0; }
        if (++reclaims > RECLAIM_MAX) {
            Log.w(TAG, "covered in R " + reclaims + " times in " + (now - reclaimFrom) + " ms: left covered, stock's screen shows");
            return;
        }
        reclaiming = true;
        main.post(new Runnable() {
            @Override public void run() {
                if (!reclaiming || parked || host.finishing()) return;
                if (!inReverse()) { reclaiming = false; if (stopped) { kept = true; parked = true; } return; }   // R ended meanwhile
                try {
                    // As stock after R: what came up meanwhile is in front then (its own task), not what was before.
                    int bt = backTask; String bp = backPkg; boolean bh = backHome;
                    backTask = -1; backPkg = null; backHome = false;
                    rememberBack();
                    String by = backHome ? "Home" : backPkg != null ? backPkg : "an app it can't name";
                    if (backTask < 0 && !backHome) { backTask = bt; backPkg = bp; backHome = bh; }
                    ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).moveTaskToFront(host.taskId(),
                            android.app.ActivityManager.MOVE_TASK_NO_USER_ACTION);
                    main.postDelayed(reclaimCheck, RECLAIM_WAIT_MS);
                    Log.i(TAG, "covered in R by " + by + ": back in front (" + reclaims + "); after R: "
                            + (backHome ? "Home" : backPkg != null ? backPkg : "this screen to the back"));
                } catch (Throwable t) {
                    reclaiming = false;
                    Log.w(TAG, "covered in R, can't come back: " + t);
                }
            }
        });
    }

    void onStopped() {
        stopped = true;
        if (reclaiming && !parked) return;   // covered in R, coming back (reclaim): not a close
        kept = true;
        parked = true;
        // Kept, not finished: the next open reuses this screen (onNewIntent). Its camera is already off (onPause).
    }

    // ------------------------------------------------------------------ camera

    /** A stock camera screen is coming up: hand the camera over at once. */
    private final BroadcastReceiver avmOn = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if ("com.hkmc.intent.action.REVERSE_OFF".equals(i.getAction())) {
                // Stock let its camera go (RearMode / AvmMode release it and send this). On a surround-view car the
                // module's view mode closes this screen (watch). A car without one (Svm.rearOnly: stock's RearMode,
                // variant 0 / 1, or LVS, 2) had nothing else to close it: it stayed on a black picture after R
                // (2023 Forte GT, 2026-12-17). Not when the variant can't be read: a surround-view car's P screen
                // must not close on it. Not while "rear view on" still reads on: broadcasts can arrive many seconds
                // late after start-up, and a late one from an earlier R would close this R's screen.
                if (!noModule || early || svm.rearView() == 1) return;
                Log.i(TAG, "draw only: REVERSE_OFF and no surround view (camera variant " + svm.variant() + "): closing");
                stop("REVERSE_OFF");
                finishBack();
                return;
            }
            if (early && "com.hkmc.intent.action.CAMERA_APP_START".equals(i.getAction())) { endEarly("CAMERA_APP_START"); return; }
            if (drawOnly) { Log.i(TAG, "draw only: ignored " + i.getAction()); return; }
            stop("stock screen: " + i.getAction());
            park();
        }
    };

    private final Runnable timeout = new Runnable() {
        @Override public void run() { stop("3 min"); paused = true; show("paused"); }
    };

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (!resumed || !car) return;   // demo: nothing to watch
            int g = svm.gear();
            if (drawOnly) {
                // P, R and D: stays while the module shows a view; the camera button again (or stock closing, or speed
                // in D) turns the module off. Give it 1 s to come on at the start. No module (noModule): rear view
                // off, P or stock's REVERSE_OFF close it instead.
                int vm = svm.viewMode();
                boolean r = mustStay();
                if (variantUnknown) {
                    int v = svm.variant();
                    if (v >= 0) {
                        variantUnknown = false;
                        noModule = v <= 2;
                        rearLayout(noModule);
                        Log.i(TAG, "draw only: camera variant " + v + " read" + (noModule ? ", no surround view" : ""));
                    }
                }
                if (early) {
                    // Hidden until the handover: no module-off closing meanwhile (the module is off under the early
                    // camera), only P or the time limit close it, unseen.
                    if (vm > 1 || vm < 0) {
                        endEarly(vm < 0 ? "module unreadable" : "module shows a view");
                    } else if (noModule && inReverse()) {
                        // No module view will ever come (rear camera only): stock's CAMERA_APP_START, the only other
                        // handover sign, can come many seconds late at start-up, and meanwhile both screens were hidden.
                        endEarly("rear camera only, rear view on");
                    } else if (g == Svm.PARKED || SystemClock.uptimeMillis() - earlyAt > EARLY_MAX_MS) {
                        Log.i(TAG, "early: closed unseen (" + (g == Svm.PARKED ? "back in P" : "no handover") + ")");
                        park();
                        return;
                    } else {
                        main.postDelayed(this, WATCH_MS);
                        return;
                    }
                }
                if (noModule) {
                    if (g != Svm.PARKED) setUnseen(false);   // opened in P, then R: no module view will show it
                    int rv = svm.rearView();
                    if (rv == 1) rearSeen = true;
                    rearOff = rv == 0 || g == Svm.PARKED ? rearOff + 1 : 0;
                    if ((rearSeen || g == Svm.PARKED) && rearOff >= 2) {
                        Log.i(TAG, "draw only: " + (g == Svm.PARKED ? "P" : "rear view off") + ", no surround view (camera variant "
                                + svm.variant() + "): closing");
                        stop(g == Svm.PARKED ? "P" : "rear view off");
                        finishBack();
                        return;
                    }
                }
                if (vm == 1 && !noModule) {
                    ++moduleOff;
                    // The picture has stopped: black over the picture area at once, so the screen behind doesn't show
                    // through. Off after being on (the camera button, stock closing it): close after 2 reads (100 ms).
                    // At the start, give it 1 s as before.
                    if (!r && cover.getVisibility() != View.VISIBLE) cover.setVisibility(View.VISIBLE);
                    // Never in R: there stock's watchdog keeps its own window hidden while the module is off, so
                    // closing showed the app behind (blank in R), then both screens in turn once the module came on.
                    if ((moduleSeen && !r ? moduleOff >= 2 : moduleOff * WATCH_MS >= 1000) && !inReverse()) {
                        Log.i(TAG, "draw only: module off");
                        finishBack();
                        return;
                    }
                } else {
                    moduleOff = 0;
                    if (vm > 1 && !noModule) { moduleSeen = true; setUnseen(false); follow(vm); }
                    if (overlays != null && (vm != lastVm || g != lastGear)) overlays.update();   // view or gear (RCTA's gate)
                    lastVm = vm; lastGear = g;
                }
                if (setBtn.getVisibility() != (r ? View.GONE : View.VISIBLE)) refresh();
                if ((moduleOff == 0 || r) && cover.getVisibility() != View.GONE) {
                    cover.setVisibility(View.GONE);
                    show("");
                    Log.i(TAG, "draw only: picture area see-through, rear view " + svm.rearView()
                            + ", module: " + svm.moduleState() + ", window format " + host.format());
                }
                main.postDelayed(this, WATCH_MS);
                return;
            }
            if (svm.isOpen()) {
                if (g != Svm.PARKED) { stop(g == Svm.NOT_PARKED ? "gear" : "gear unknown"); finishBack(); return; }
            } else if (g == Svm.UNKNOWN) {
                show("nogear");
            } else if (g != Svm.PARKED) {
                // out of P: a paused or failed picture starts afresh on the way back
                paused = failed = false;
                resumedAt = SystemClock.uptimeMillis();
                show("parked");
            } else if (paused) {
                show("paused");
            } else if (failed) {
                show("failed");
            } else if (alphaReady) {
                start();
            } else if (SystemClock.uptimeMillis() - resumedAt > SURFACE_WAIT_MS) {
                Log.w(TAG, "picture area never drew");
                failed = true;
                show("failed");
            }
            main.postDelayed(this, WATCH_MS);
        }
    };

    private void start() {
        long t0 = SystemClock.uptimeMillis();
        String err = svm.open(new Svm.Check() {
            @Override public boolean stillOk() { return resumed && svm.gear() == Svm.PARKED; }
        }, new Runnable() {
            @Override public void run() {
                main.post(new Runnable() { @Override public void run() {
                    stop("camera error");
                    failed = true;
                    show("failed");
                } });
            }
        });
        if (err != null) {
            if (!Svm.GEAR.equals(err)) { failed = true; show("failed"); Log.w(TAG, "open failed: " + err); }
            return;
        }
        show("");
        cover.setVisibility(View.GONE);
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, MAX_ON_MS);
        refresh();
        int[] at = new int[2];
        clear.getLocationOnScreen(at);
        Log.i(TAG, "camera on in " + (SystemClock.uptimeMillis() - t0) + " ms, video signal " + svm.videoSignal()
                + ", picture area at " + at[0] + "," + at[1] + " (overlay " + Svm.X + "," + Svm.Y + ")"
                + ", window format " + host.format() + ", surround view " + svm.surround()
                + ", rear view " + svm.rearView() + ", module: " + svm.moduleState());
    }

    private void stop(String why) {
        main.removeCallbacks(timeout);
        if (tint.adjusting()) adjust(false);
        if (cover != null && car) cover.setVisibility(View.VISIBLE);
        if (svm.isOpen()) {
            svm.close();
            Log.i(TAG, "camera off: " + why);
            refresh();
        }
    }

    // ------------------------------------------------------------------ status

    /** "" none, "parked" (not in P), "nogear" (gear unreadable), "failed", "paused". Only redrawn when it changes. */
    private void show(String what) {
        if (what.equals(shown)) return;
        shown = what;
        if (what.length() == 0) { status.setVisibility(View.GONE); refresh(); return; }
        boolean error = what.equals("failed") || what.equals("nogear");
        String text, button = null;
        if (what.equals("parked")) {
            text = "Shift to P to see the camera here. Reverse always uses the car's camera screen.";
        } else if (what.equals("nogear")) {
            text = "The camera can't open: the gear can't be read.";
        } else if (what.equals("paused")) {
            text = "Camera paused.";
            button = "Show Camera";
        } else {
            text = "The camera didn't open.";
            button = "Try Again";
        }
        statusIcon.setImageBitmap(CamButton.art(this, error ? "cam_ic_error" : "cam_bg_img_setting"));
        statusIcon.setLayoutParams(new LinearLayout.LayoutParams(error ? 105 : 226, error ? 105 : 254));
        statusText.setText(dev.ccnc.common.Lang.part(text));
        statusButton.setText(button == null ? "" : dev.ccnc.common.Lang.part(button));
        statusButton.setVisibility(button == null ? View.GONE : View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        refresh();
    }

    // ------------------------------------------------------------------ controls

    /** Puts the cells, the open menu, the panel and the colour layer in step with the state. */
    private void refresh() {
        rearBtn.setIcon((front ? FRONT_ICONS : REAR_ICONS)[layout]);
        frontBtn.setIcon("cam_ic_3d_view");
        rearBtn.setOn(!threeD);
        frontBtn.setOn(threeD);
        setBtn.setOn(panel.getVisibility() == View.VISIBLE);
        boolean open = menu.getVisibility() == View.VISIBLE;
        rearArrow.setImageBitmap(CamButton.art(this, open ? "cam_ic_arrow_02_n" : "cam_ic_arrow_01_n"));
        int leave = mustStay() ? View.GONE : View.VISIBLE;   // R: the camera stays
        setBtn.setVisibility(leave);
        backBtn.setVisibility(leave);
        frontArrow.setVisibility(View.GONE);
        for (int i = 0; i < 3; i++) {
            menuItems[i].setIcon((menuFront ? FRONT_ICONS : REAR_ICONS)[i]);
            menuItems[i].setOn(!threeD && menuFront == front && i == layout);
        }
        // the colour sits on the top view's car: not in the wide view (no car there), only over a live picture
        // Off (car 2026-12-15): the car in the picture is drawn by the module, in the video; a window can only lay a
        // translucent shape over it, never recolour it, and its outline changes with every view.
        tint.setVisibility(View.GONE);
        tint.setLayout((front ? Svm.FRONT : Svm.REAR)[layout]);
        if (demo != null) demo.show(layout);
    }

    private void toggleMenu(boolean forFront) {
        boolean close = menu.getVisibility() == View.VISIBLE && menuFront == forFront;
        menuFront = forFront;
        FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) menu.getLayoutParams();
        l.topMargin = forFront ? TOP + CELL + GAP : TOP;
        menu.setLayoutParams(l);
        menu.setVisibility(close ? View.GONE : View.VISIBLE);
        main.removeCallbacks(closeMenu);
        if (!close) main.postDelayed(closeMenu, MENU_MS);
        refresh();
    }

    private final Runnable closeMenu = new Runnable() {
        @Override public void run() { menu.setVisibility(View.GONE); refresh(); }
    };

    private void chooseView(boolean f, int i) {
        front = f;
        layout = i;
        threeD = false;
        chosenAt = SystemClock.uptimeMillis();
        prefs.edit().putInt("layout", i).putBoolean("front", f).putBoolean("3d", false).apply();
        menu.setVisibility(View.GONE);
        main.removeCallbacks(closeMenu);
        refresh();
        if (car && live() && (drawOnly || svm.gear() == Svm.PARKED)) svm.selectView((f ? Svm.FRONT : Svm.REAR)[i]);
    }

    /**
     * Closed by the driver (Back, the settings button, Home), not by the gear: in draw-only mode the stock app holds the
     * camera and the module, so the module is switched off as the camera button would (PgsManager.requestCameraOff,
     * the parking service's HU_AVM_CameraOff). Otherwise the next camera-button press only turns it off.
     */
    private void close(String why) { close(why, true); }

    /** back: bring back the app this screen opened over; false when something else is opening on top (Home, Settings). */
    private void close(String why, boolean back) {
        if (mustStay()) { Log.i(TAG, "draw only: " + why + " ignored in R"); return; }
        if (!host.activity()) host.dismissed();
        if (drawOnly && !offSent && svm.viewMode() > 1) { offSent = true; svm.cameraOff(); }
        stop(why);
        if (back) finishBack();   // else what opens on top covers this screen (onStop)
    }

    private void rememberBack() {
        if (!host.activity()) return;   // the window moves no task
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            Intent h = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(h, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            String home = ri == null || ri.activityInfo == null ? null : ri.activityInfo.packageName;
            for (android.app.ActivityManager.RunningTaskInfo t : am.getRunningTasks(6)) {
                if (t.id == host.taskId() || t.topActivity == null) continue;
                String pkg = t.topActivity.getPackageName();
                if (pkg.equals(getPackageName()) || pkg.equals("com.hkmc.system.app.rearcamera")) continue;
                if (pkg.equals(home)) { backHome = true; break; }   // Home was in front
                backTask = t.id; backPkg = pkg;
                break;
            }
        } catch (Throwable t) {
            Log.w(TAG, "back: can't read the tasks: " + t);
        }
    }

    /** Closes this screen and brings back the app it opened over (see backTask). */
    private void finishBack() { park(); }

    /**
     * Closes this screen without finishing it: the app it opened over (backTask) or Home comes to the front, and this
     * screen waits in the back, built, for the next open. Finishing only if that fails.
     */
    private void park() {
        if (parked || host.finishing()) return;
        parked = true;
        if (!host.activity()) { host.toBack(); return; }   // the window: hidden, stock's own screen (if any) shows
        try {
            if (backTask >= 0 && taskRuns(backTask)) {
                ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).moveTaskToFront(backTask, 0);
                Log.i(TAG, "back to " + backPkg);
                return;
            }
            if (backHome) {
                // moveTaskToBack can bring up another app's task instead of Home on Android 4.4: ask for Home itself
                startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
                return;
            }
            if (host.toBack()) return;
        } catch (Throwable t) {
            Log.w(TAG, "back to " + (backHome ? "Home" : backPkg) + ": " + t);
        }
        host.finish();
    }

    private boolean taskRuns(int id) {
        for (android.app.ActivityManager.RunningTaskInfo t
                : ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).getRunningTasks(20)) if (t.id == id) return true;
        return false;
    }

    void back() { close("back key"); }

    void userLeaving() {
        if (!parked && !host.finishing() && !mustStay()) close("home", false);   // another activity is starting: leave it in front
    }

    /**
     * Draw-only out of P with a rear view: R (the module shows front views in D). The camera can't be closed there, as
     * on the stock screen: Back, Settings and Home are left out, and stock's window comes back if this one goes.
     */
    private boolean mustStay() {
        return drawOnly && !front && svm.gear() != Svm.PARKED;
    }

    /** Draw-only: the rail follows the view the module shows (the gear picks front or rear; stock can change it too). */
    private void follow(int vm) {
        if (SystemClock.uptimeMillis() - chosenAt < 1500) return;   // a choice of ours is on its way to the module
        int r = indexOf(Svm.REAR_MODES, vm), f = indexOf(Svm.FRONT_MODES, vm);
        boolean n3 = vm == Svm.MODE_3D;
        // Neither front nor rear (the 3D view): the gear decides, so a 3D open in D offers the front views (car
        // 2026-12-18: 3D picked in R, then the camera button in D showed the rear views); in P keep what was shown.
        // R is the car's reverse gear as stock's AvmMode reads it; "rear view on" (inReverse) only when that's unknown,
        // as the camera button turns it on out of R too.
        int gr = CamWindow.gearR();
        boolean nf = f >= 0 || (r < 0 && (n3 && svm.gear() == Svm.NOT_PARKED ? (gr >= 0 ? gr == 0 : !inReverse()) : front));
        int nl = f >= 0 ? f : r >= 0 ? r : layout;
        if (nf == front && nl == layout && n3 == threeD) return;
        Log.i(TAG, "draw only: module shows view_mode " + vm + (nf ? " (front)" : " (rear)"));
        front = nf; layout = nl; threeD = n3;
        refresh();
    }

    private static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return -1;
    }

    private void choose3d() {
        threeD = true;
        chosenAt = SystemClock.uptimeMillis();
        prefs.edit().putBoolean("3d", true).apply();
        menu.setVisibility(View.GONE);
        main.removeCallbacks(closeMenu);
        refresh();
        if (car && live() && (drawOnly || svm.gear() == Svm.PARKED)) svm.selectView(Svm.VIEW_3D);
    }

    /**
     * Turning the 3D view: the stock screen's protocol (AvmMode's touch listener and drag thread): the touch point in
     * screen pixels, x kept within 140..1280, sent as 1 (down), 2 (moved, at most every 40 ms) and 3 (up).
     */
    private boolean turn3d(MotionEvent e) {
        if (!threeD || !car || !live()) return false;
        int x = Math.max(140, Math.min(1280, (int) e.getRawX())), y = (int) e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                svm.touch(1, x, y); touchX = x; touchY = y; lastTouch = SystemClock.uptimeMillis();
                return true;
            case MotionEvent.ACTION_MOVE:
                long now = SystemClock.uptimeMillis();
                if (now - lastTouch >= 40 && (x != touchX || y != touchY)) { svm.touch(2, x, y); touchX = x; touchY = y; lastTouch = now; }
                return true;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                svm.touch(3, x, y); touchX = touchY = -1;
                return true;
        }
        return true;
    }

    /** A live picture: the camera this screen opened, or in draw-only mode the one stock runs (module view on). */
    private boolean live() { return drawOnly ? svm.viewMode() > 1 : svm.isOpen(); }

    private void togglePanel() {
        boolean open = panel.getVisibility() == View.VISIBLE;
        panel.setVisibility(open ? View.GONE : View.VISIBLE);
        if (!open) dev.ccnc.common.Themes.apply(this);   // the kept window was built with an older theme: the slider reads the Palette as it draws
        if (!open) { int v = brightness(); slider.set(v); sliderValue.setText(signed(v)); }
        menu.setVisibility(View.GONE);
        refresh();
    }

    private String brightKey() { return DayNight.night() ? Svm.NIGHT : Svm.DAY; }
    private int brightness() { return svm.brightness(brightKey()) - Svm.BRIGHT_MID; }
    private static String signed(int v) { return v > 0 ? "+" + v : String.valueOf(v); }

    private void setBrightness(int v) {
        int want = Math.max(-Svm.BRIGHT_MID, Math.min(Svm.BRIGHT_MAX - Svm.BRIGHT_MID, v));
        svm.setBrightness(brightKey(), want + Svm.BRIGHT_MID);
        int now = brightness();
        slider.set(now);
        sliderValue.setText(signed(now));
        if (now != want) Notice.warn(this, "Brightness didn't change.");
    }

    private void adjust(boolean on) {
        tint.setAdjust(on);
        adjustBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) { panel.setVisibility(View.GONE); if (layout == 0) chooseView(front, 1); }
        refresh();
    }

    /** The chosen colour: this screen's own choice, else the one picked for the stock car pictures. */
    private int paint() {
        if (prefs.contains("paint")) return Math.max(0, Math.min(PAINTS.length - 1, prefs.getInt("paint", 0)));
        String id = readLine("/data/ccnc/rearcam/paint");
        for (int i = 1; i < PAINT_IDS.length; i++) if (PAINT_IDS[i].equals(id)) return i;
        return 0;
    }

    private void openSettings() {
        if (inReverse()) return;   // covered in R it would come straight back (reclaim)
        // The window sits over every app, and stock's camera window over ccNC Settings: the camera goes off first
        if (!host.activity()) close("settings");
        try {
            startActivity(new Intent().setClassName("dev.ccnc.settings", "dev.ccnc.settings.MainActivity")
                    .putExtra("open", "Display").putExtra("tab_title", "Camera Settings")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            Notice.warn(this, "ccNC Settings isn't installed.");
        }
    }

    // ------------------------------------------------------------------ layout

    private View build() {
        // No background: the picture area must stay see-through (the window is translucent, see onCreate). The
        // column and the panel draw their own black; the cover is black over the picture until the camera is on.
        FrameLayout root = new FrameLayout(this);

        // the picture
        pic = new FrameLayout(this);
        root.addView(pic, at(Svm.X, Svm.Y, Svm.W, Svm.H));
        if (car) {
            clear = clearSurface();
            pic.addView(clear, new FrameLayout.LayoutParams(-1, -1));
        } else {
            demo = new DemoFeed(this);
            pic.addView(demo, new FrameLayout.LayoutParams(-1, -1));
            TextView chip = text("Demo", 22, TEXT);
            chip.setPadding(18, 6, 18, 6);
            chip.setBackgroundDrawable(round(0x99000000, 18, 0));
            FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
            cl.topMargin = 20; cl.rightMargin = 24;
            pic.addView(chip, cl);
        }
        cover = new View(this);
        cover.setBackgroundColor(0xFF000000);
        cover.setVisibility(car ? View.VISIBLE : View.GONE);
        pic.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        tint = new CarTint(this);
        tint.setColour(PAINTS[paint()]);
        if (car) tint.fallback(new RectF(Svm.W * 0.13f, Svm.H * 0.30f, Svm.W * 0.21f, Svm.H * 0.70f));
        pic.addView(tint, new FrameLayout.LayoutParams(-1, -1));
        pic.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (overlays != null && e.getActionMasked() == MotionEvent.ACTION_DOWN) overlays.touched((int) e.getRawX());
                return turn3d(e) || overlays != null;
            }
        });
        pic.addView(buildStatus(), new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        al.bottomMargin = 40;
        pic.addView(buildAdjustBar(), al);

        if (car || Rspa.testing(this)) {
            overlays = new Overlays(this, new Overlays.Host() {
                @Override public boolean threeD() { return threeD; }
                @Override public boolean parked() { return svm.gear() == Svm.PARKED; }
                @Override public int viewMode() { return svm.viewMode(); }
                @Override public void handOver() { park(); }
            });
            root.addView(overlays.layer, new FrameLayout.LayoutParams(-1, -1));
        }
        root.addView(rearSide = buildRearSide(), at(1280, 0, 1920 - 1280, 720));
        root.addView(railView = buildRail(), at(0, 0, RAIL, 720));
        root.addView(buildMenu(), at(RAIL, TOP, 25 + 3 * 100 + 2 * 28 + 25, CELL));
        root.addView(buildPanel(), at(1920 - PANEL, 0, PANEL, 720));
        // stock's parking-assist screens, over everything (stock's cover its own buttons too); see-through elsewhere
        if (overlays != null && overlays.rspa != null) root.addView(overlays.rspa.root, new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    private static FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(w, h);
        l.leftMargin = x; l.topMargin = y;
        return l;
    }

    private GLSurfaceView clearSurface() {
        // As the stock camera screens: a GL surface cleared to transparent black; the picture shows through it.
        GLSurfaceView v = new GLSurfaceView(this);
        v.setEGLConfigChooser(8, 8, 8, 8, 0, 0);
        v.setPreserveEGLContextOnPause(true);   // reused between opens: keep the context, not set it up each time
        v.setRenderer(new GLSurfaceView.Renderer() {
            @Override public void onSurfaceCreated(GL10 gl, EGLConfig cfg) { alphaReady = false; }
            @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
                gl.glViewport(0, 0, w, h);
                gl.glClearColor(0f, 0f, 0f, 0f);
                gl.glClear(GL10.GL_COLOR_BUFFER_BIT);
            }
            @Override public void onDrawFrame(GL10 gl) {
                gl.glClearColor(0f, 0f, 0f, 0f);
                gl.glClear(GL10.GL_COLOR_BUFFER_BIT);
                alphaReady = true;
            }
        });
        v.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        v.getHolder().setFixedSize(1280, 720);
        v.getHolder().setFormat(2);   // PixelFormat.RGBX_8888, as stock
        v.getHolder().setType(3);     // SURFACE_TYPE_PUSH_BUFFERS, as stock
        return v;
    }

    /**
     * Rear-camera-only cars (no surround-view module: camera variant 0..2): the layout of stock's rear screen (RearMode,
     * variants 0 / 1), which this screen covers (the camview patch, or as a window over it); LVS (2) keeps its stock
     * screen over this one. The picture over 0..1280 with no column (its
     * view cells are surround-view ones, and Back / Settings are left out in R anyway), the right side black with the
     * clock, as stock's clock panel, and Overlays' rear-screen items, and the parking-sensor view (Pdw) instead of the
     * clock where the car has parking sensors. The driving rear view, trailer and parking-assist views and the error
     * screen bring stock's own screen back over this one; so does a sensor view this screen can't draw (Pdw.cantDraw).
     */
    private void rearLayout(boolean on) {
        if (on == rearLayout || pic == null) return;
        rearLayout = on;
        railView.setVisibility(on ? View.GONE : View.VISIBLE);
        rearSide.setVisibility(on ? View.VISIBLE : View.GONE);
        ampmView.setVisibility(android.text.format.DateFormat.is24HourFormat(this) ? View.GONE : View.VISIBLE);
        if (on) menu.setVisibility(View.GONE);
        pic.setLayoutParams(on ? at(0, 0, 1280, 720) : at(Svm.X, Svm.Y, Svm.W, Svm.H));
        if (overlays != null) overlays.rearOnly(on);
        if (on) openPdw(); else pdw.close();
        Log.i(TAG, on ? "rear camera only: rear screen layout" : "surround-view layout");
    }

    /** The right side: the parking-sensor view on cars with parking sensors (as stock), else the clock. */
    private void openPdw() {
        if (car && Pdw.cantDraw(this)) {
            Log.w(TAG, "rear camera only: parking-sensor view can't be drawn here, stock's screen shows");
            park();
            return;
        }
        Pdw.listen(this);
        pdw.open();
        showSide();
    }

    private void showSide() { clockBox.setVisibility(pdw.active() ? View.GONE : View.VISIBLE); }

    /**
     * The right side on rear-camera-only cars: black, with the parking-sensor view (Pdw) where the car has parking
     * sensors, else the time (the car's 12 / 24 h setting).
     */
    private View buildRearSide() {
        FrameLayout panel = new FrameLayout(this);
        panel.setBackgroundColor(0xFF000000);
        panel.setClickable(true);
        LinearLayout side = new LinearLayout(this);
        clockBox = side;
        panel.addView(side, new FrameLayout.LayoutParams(-1, -1));
        pdw = new Pdw(this);
        pdw.root.setVisibility(View.GONE);
        panel.addView(pdw.root, new FrameLayout.LayoutParams(-1, -1));
        pdw.onActive(new Runnable() { @Override public void run() { showSide(); } });
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.CENTER);
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("H:mm");
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, 120);
        time.setTextColor(TEXT);
        time.setTypeface(Fonts.get(this, Fonts.NUMERIC));
        time.setIncludeFontPadding(false);
        side.addView(time, new LinearLayout.LayoutParams(-2, -2));
        TextClock ampm = new TextClock(this);
        ampm.setFormat12Hour("a");
        ampm.setFormat24Hour("");
        ampm.setTextSize(TypedValue.COMPLEX_UNIT_PX, 36);
        ampm.setTextColor(LABEL);
        ampm.setTypeface(Fonts.get(this, Fonts.REGULAR));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-2, -2);
        al.topMargin = 8;
        side.addView(ampm, al);
        ampmView = ampm;
        panel.setVisibility(View.GONE);
        return panel;
    }

    /** ccNC's camera column: black, 128 px cells from y 12 with 12 px between, Back at the bottom. */
    private View buildRail() {
        FrameLayout rail = new FrameLayout(this);
        rail.setBackgroundColor(0xFF000000);
        rearBtn = cell(rail, 0, REAR_ICONS[1], new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); toggleMenu(front); }
        });
        rearArrow = arrow(rail, 0);
        frontBtn = cell(rail, 1, "cam_ic_3d_view", new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); choose3d(); }
        });
        frontArrow = arrow(rail, 1);
        setBtn = cell(rail, 2, "cam_ic_setting", new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); close("settings", false); openSettings(); }
        });
        CamButton back = backBtn = new CamButton(this, null, "cam_ic_back", true, 40);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); close("back"); }
        });
        rail.addView(back, at(0, 720 - 20 - 68, RAIL, 68));
        return rail;
    }

    private CamButton cell(FrameLayout rail, int row, String icon, View.OnClickListener click) {
        CamButton b = new CamButton(this, "cam_btn_close_bg", icon, true, 100);
        b.setOnClickListener(click);
        rail.addView(b, at(0, TOP + row * (CELL + GAP), RAIL, CELL));
        return b;
    }

    /** ccNC's side arrow (CamSideIcon): at x 124, beside the button. */
    private ImageView arrow(FrameLayout rail, int row) {
        ImageView a = new ImageView(this);
        a.setScaleType(ImageView.ScaleType.CENTER);
        rail.addView(a, at(124, TOP + row * (CELL + GAP) + 14, 15, 100));
        return a;
    }

    /** The other views: ccNC's open-menu pill beside the cell, 100 px buttons 28 px apart. */
    private View buildMenu() {
        menu = new FrameLayout(this);
        Drawable pill = NinePatchArt.patch(this, "cam/cam_bg_open_btn.9");
        menu.setBackgroundDrawable(pill != null ? pill : round(0xFF000000, 24, 0));
        menu.setClickable(true);
        menuItems = new CamButton[3];
        for (int i = 0; i < 3; i++) {
            final int k = i;
            menuItems[i] = new CamButton(this, "cam_btn_open_bg", REAR_ICONS[i], true, 100);
            menuItems[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { beep(); chooseView(menuFront, k); }
            });
            menu.addView(menuItems[i], at(25 + i * 128, 0, 100, CELL));
        }
        menu.setVisibility(View.GONE);
        return menu;
    }

    /** The settings panel at the right, where ccNC puts its camera settings. */
    private View buildPanel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(44, 40, 44, 40);
        p.setBackgroundColor(0xFF000000);
        p.setClickable(true);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        brightTitle = text("Brightness", 32, LABEL);
        head.addView(brightTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        sliderValue = text("0", 32, TEXT);
        head.addView(sliderValue);
        p.addView(head);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(step("cam_btn_minus", -1), new LinearLayout.LayoutParams(60, 60));
        slider = new CamSlider(this, -Svm.BRIGHT_MID, Svm.BRIGHT_MAX - Svm.BRIGHT_MID, 0, new CamSlider.Change() {
            @Override public void onChange(int v) { setBrightness(v); }
        });
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(0, 60, 1f);
        sl.leftMargin = 10; sl.rightMargin = 10;
        row.addView(slider, sl);
        row.addView(step("cam_btn_plus", 1), new LinearLayout.LayoutParams(60, 60));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.topMargin = 16;
        p.addView(row, rl);

        p.addView(divider(), divLp());

        p.addView(textButton("Camera Settings", new View.OnClickListener() {
            @Override public void onClick(View v) { openSettings(); }
        }), new LinearLayout.LayoutParams(-1, 76));

        p.setVisibility(View.GONE);
        panel = p;
        return p;
    }

    /** ccNC's round -/+ buttons (60 px, _n / _p art). */
    private View step(final String art, final int delta) {
        View b = new View(this) {
            @Override protected void onDraw(Canvas c) {
                Bitmap i = CamButton.art(getContext(), art + (isPressed() ? "_p" : "_n"));
                if (i != null) c.drawBitmap(i, (getWidth() - i.getWidth()) / 2f, (getHeight() - i.getHeight()) / 2f, null);
            }
            @Override public void setPressed(boolean p) { super.setPressed(p); invalidate(); }
        };
        b.setSoundEffectsEnabled(false);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); setBrightness(brightness() + delta); }
        });
        return b;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(0x33FFFFFF);
        return d;
    }

    private LinearLayout.LayoutParams divLp() {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, 1);
        l.topMargin = 30; l.bottomMargin = 26;
        return l;
    }

    /** ccNC's camera notice area: an icon over a line of text, centred in the picture. */
    private View buildStatus() {
        status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setGravity(Gravity.CENTER);
        status.setBackgroundColor(0xFF000000);
        status.setClickable(true);
        statusIcon = new ImageView(this);
        statusIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        status.addView(statusIcon);
        statusText = text("", 32, TEXT);
        statusText.setGravity(Gravity.CENTER);
        statusText.setMaxWidth(900);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.topMargin = 20;
        status.addView(statusText, tl);
        statusButton = textButton("", new View.OnClickListener() {
            @Override public void onClick(View v) {
                paused = failed = false;
                resumedAt = SystemClock.uptimeMillis();
                show("");
            }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(320, 76);
        bl.topMargin = 36;
        status.addView(statusButton, bl);
        status.setVisibility(View.GONE);
        return status;
    }

    private View buildAdjustBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(36, 14, 14, 14);
        bar.setBackgroundDrawable(round(0xE6000000, 46, 0x40FFFFFF));
        bar.addView(text("Drag the colour over the car. Drag the dot to resize.", 26, TEXT));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(180, 64);
        dl.leftMargin = 28;
        bar.addView(textButton("Done", new View.OnClickListener() {
            @Override public void onClick(View v) { adjust(false); }
        }), dl);
        bar.setVisibility(View.GONE);
        adjustBar = bar;
        return bar;
    }

    // ------------------------------------------------------------------ helpers

    private void beep() { Chrome.beep(this); }

    private TextView text(String s, int px, int color) {
        TextView t = new TextView(this);
        t.setText(dev.ccnc.common.Lang.part(s));
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setTypeface(Fonts.get(this, Fonts.REGULAR));
        t.setIncludeFontPadding(false);
        return t;
    }

    /** A text button in the camera buttons' look: a dark outlined box, ccNC's accent while pressed. */
    private TextView textButton(String s, final View.OnClickListener click) {
        final TextView b = text(s, 28, TEXT);
        b.setGravity(Gravity.CENTER);
        final GradientDrawable n = round(0x14FFFFFF, 16, 0x4DFFFFFF), p = round(Palette.ACCENT, 16, 0);
        b.setBackgroundDrawable(n);
        b.setSoundEffectsEnabled(false);
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) b.setBackgroundDrawable(p);
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) b.setBackgroundDrawable(n);
                return false;
            }
        });
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beep(); click.onClick(v); }
        });
        return b;
    }

    private static GradientDrawable round(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(2, stroke);
        return g;
    }

    private static String readLine(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(path));
            String s = r.readLine();
            return s == null ? "" : s.trim();
        } catch (Throwable t) {
            return "";
        } finally {
            if (r != null) try { r.close(); } catch (Throwable ignored) { }
        }
    }
}
