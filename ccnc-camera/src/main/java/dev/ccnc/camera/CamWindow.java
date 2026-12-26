package dev.ccnc.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import com.hkmc.micom.SystemListener;
import com.hkmc.pgs.AvmStatusListener;
import com.hkmc.pgs.PgsStatusListener;

import dev.ccnc.common.SystemChanges;

/**
 * ccNC Camera's screen ({@link CamScreen}) as a system window over stock's own camera window, the way the stock camera
 * app shows its own: from a service that runs all the time ({@link KeepWarm}), on the parking service's signals. No
 * activity is started or paused, so CarPlay and Android Auto see exactly what they see with stock (their screen is
 * borrowed for the camera and given back after it), and no app can cover the camera.
 *
 * Stock's camera app runs untouched underneath (no camview LivePatch step): its window (TYPE_REAR_CAMERA 2035, layer
 * 20 on this car) shows and hides as stock. This window is TYPE_SYSTEM_ERROR (2010, layer 22, the volume OSD's type),
 * just above it; the picture (a video layer under all windows) shows through this window's see-through picture area as
 * it does through stock's. Not focusable: the keys stay with stock's window, as on stock. When this window isn't
 * there (hidden, crashed, the process gone) stock's own screen is what the driver sees.
 *
 * Shown only in states it knows, otherwise hidden so stock shows:
 * - surround view (camera variant 3): the module's view modes this screen draws (AvmStatusListener.onAvmStatus, the
 *   signal stock's AvmMode shows its window on): the rear and front views, 3D, and parking assist (25..27; this screen
 *   hands those to stock when it can't load their screens). View-ready (30) keeps whatever is up.
 * - rear camera only (variants 0 and 1, stock's RearMode): "rear view on" (PgsStatusListener.onRearViewStatusChanged,
 *   stock's signal) out of P, while the rear-view mode is the R one (onRVMViewStatusChanged 1) or not reported yet.
 *   Driving rear view, trailer and the P views (the vehicle-settings camera) stay stock's.
 * - anything else (LVS, a variant or view that can't be read, ccNC Camera switched off): hidden.
 * Hidden on every off signal; while shown, every 250 ms the state is read again and two reads that say no hide it.
 */
final class CamWindow implements CamScreen.Host {
    private static final String TAG = Svm.TAG;
    private static final long CHECK_MS = 250;
    /** The module's view modes this screen draws (Svm.REAR_MODES, FRONT_MODES, MODE_3D, parking assist 25..27). */
    private static final int[] KNOWN = {2, 16, 20, 3, 17, 21, 19, 25, 26, 27};
    private static final int VIEW_READY = 30, VM_OFF = 1, RVM_R = 1;
    private static final String TEST = "dev.ccnc.camera.WINDOW_TEST";

    private static CamWindow on;

    private final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Svm svm;
    private final boolean car;
    private Object pgs, avm, pgsL, avmL, sys, sysL;

    /**
     * The car's own reverse gear (the micom system service's SystemListener.onReverseStatus, stock AvmMode's isGearR):
     * 1 in R, 0 out of R, -1 not known (no listener, or no event yet and not seen in P). Not the parking service's
     * "rear view on", which the camera button turns on in P and D too.
     */
    private static volatile int gearR = -1;

    static int gearR() { return gearR; }

    /** add/removeListener on the public ISystemService interface (the proxy class itself isn't public). */
    private static java.lang.reflect.Method sysMethod(String name) throws Exception {
        return Class.forName("com.hkmc.micom.ISystemService").getMethod(name, Class.forName("com.hkmc.micom.ISystemListener"));
    }
    private CamScreen screen;
    private View root;
    private boolean shown;
    /**
     * The driver closed it (Back, Settings) or the screen handed the view to stock (parking assist or sensors it can't
     * draw): not shown again while the car's state stays as it was then (key).
     */
    private boolean dismissed;
    private String dismissedAt = "";
    /** Built ahead (start), not yet shown: the first show only adds the window. */
    private boolean fresh;
    private int variant = -1, rvm = -1, noCount;
    /** Emulator test (debuggable builds off the car): the state the car would report. */
    private int testVm = VM_OFF;
    private boolean testRear;

    /** KeepWarm's start: once per process. */
    static void start(Context c) {
        if (on != null) return;
        on = new CamWindow(c.getApplicationContext());
        on.build();
        on.listen();
    }

    /** KeepWarm's end: everything off and the window gone. */
    static void end() {
        if (on == null) return;
        on.hide("service ended");
        on.unlisten();
        on = null;
    }

    /**
     * The window replaces the activity: the package recorded it (no camview patch) and ccNC Camera isn't switched off.
     * Emulator test: debuggable builds off the car, with files/window_test (run-as dev.ccnc.camera touch files/window_test).
     */
    static boolean enabled(Context c) {
        return SystemChanges.cameraWindow() || testing(c);
    }

    /** KeepWarm runs the window's service whenever the package installed it, switched on or off (read at each signal). */
    static boolean installed(Context c) {
        return SystemChanges.cameraWindowInstalled() || testing(c);
    }

    private static boolean testing(Context c) {
        return (c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && !new Svm(c).onCar()
                && new java.io.File(c.getFilesDir(), "window_test").exists();
    }

    private CamWindow(Context c) {
        ctx = c;
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        svm = new Svm(c);
        car = svm.onCar();
    }

    // ------------------------------------------------------------------ the car's signals

    private void listen() {
        if (car) {
            try {
                pgs = Class.forName("com.hkmc.pgs.PgsManager").getConstructor(Context.class).newInstance(ctx);
                pgsL = new PgsStatusListener() {
                    @Override public void onRearViewStatusChanged(final boolean v) {
                        main.post(new Runnable() { @Override public void run() {
                            if (!v) { rvm = -1; check("rear view off"); return; }   // the mode comes again with the next
                            // on: a moment for the rear-view mode (driving rear view, trailer) that may come with it
                            main.postDelayed(new Runnable() { @Override public void run() { signal("rear view on"); } }, 150);
                        } });
                    }
                    @Override public void onRVMViewStatusChanged(final int m) {
                        main.post(new Runnable() { @Override public void run() { rvm = m; signal("rear view mode " + m); } });
                    }
                };
                pgs.getClass().getMethod("registerPgsStatusListener", PgsStatusListener.class).invoke(pgs, pgsL);
            } catch (Throwable t) {
                Log.w(TAG, "window: PgsStatusListener not registered: " + t);
            }
            try {
                avm = Class.forName("com.hkmc.pgs.AvmManager").getConstructor(Context.class).newInstance(ctx);
                avmL = new AvmStatusListener() {
                    @Override public void onAvmStatus(final int vm, int display, int rearOpt, int frontOpt) {
                        main.post(new Runnable() { @Override public void run() { signal("view mode " + vm); } });
                    }
                };
                avm.getClass().getMethod("addListener", AvmStatusListener.class).invoke(avm, avmL);
            } catch (Throwable t) {
                Log.w(TAG, "window: AvmStatusListener not added: " + t);
            }
            try {
                // stock AvmMode's ec(): ISystemService.Stub.asInterface(ServiceManager.getService("com.hkmc.micom.system"))
                Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                        .invoke(null, "com.hkmc.micom.system");
                if (b == null) throw new IllegalStateException("no com.hkmc.micom.system");
                sys = Class.forName("com.hkmc.micom.ISystemService$Stub").getMethod("asInterface", android.os.IBinder.class)
                        .invoke(null, b);
                sysL = new SystemListener() {
                    @Override public void onReverseStatus(boolean r) {
                        gearR = r ? 1 : 0;
                        Log.i(TAG, "window: reverse gear " + (r ? "on" : "off"));
                    }
                };
                // the service restarting drops the listener: unknown again (the fallback) rather than a stale gear
                ((android.os.IBinder) b).linkToDeath(new android.os.IBinder.DeathRecipient() {
                    @Override public void binderDied() { gearR = -1; Log.w(TAG, "window: system service died, reverse gear unknown"); }
                }, 0);
                sysMethod("addListener").invoke(sys, sysL);
                // only changes come from here: in P now means not in R until the next event
                if (gearR < 0 && svm.gear() == Svm.PARKED) gearR = 0;
            } catch (Throwable t) {
                sysL = null;
                Log.w(TAG, "window: SystemListener not added: " + t);
            }
            // rear camera only: REVERSE_OFF is stock's own "camera released", one more off signal
            ctx.registerReceiver(reverseOff, new IntentFilter("com.hkmc.intent.action.REVERSE_OFF"));
        } else if ((ctx.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            // emulator: am broadcast -a dev.ccnc.camera.WINDOW_TEST --ei vm N | --ez rear true|false | --ez reverse_off true
            ctx.registerReceiver(test, new IntentFilter(TEST));
        }
        Log.i(TAG, "window: listening (camera variant " + svm.variant() + ")");
        check("start");   // already in R at start-up: the parking service only reports changes from here
    }

    private void unlisten() {
        try { if (pgsL != null) pgs.getClass().getMethod("unregisterPgsStatusListener", PgsStatusListener.class).invoke(pgs, pgsL); } catch (Throwable ignored) { }
        try { if (avmL != null) avm.getClass().getMethod("removeListener", AvmStatusListener.class).invoke(avm, avmL); } catch (Throwable ignored) { }
        try { if (sysL != null) sysMethod("removeListener").invoke(sys, sysL); } catch (Throwable ignored) { }
        pgsL = avmL = sysL = null;
        gearR = -1;
        try { ctx.unregisterReceiver(reverseOff); } catch (IllegalArgumentException ignored) { }
        try { ctx.unregisterReceiver(test); } catch (IllegalArgumentException ignored) { }
        main.removeCallbacksAndMessages(null);
    }

    private final BroadcastReceiver reverseOff = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            reverseOffAt = android.os.SystemClock.uptimeMillis();
            if (!closing) { check("REVERSE_OFF"); return; }
            // stock let its camera go: its window goes right after (car log: about 10 ms, then a frame)
            main.removeCallbacks(offTimeout);
            main.removeCallbacks(afterStock);
            main.postDelayed(afterStock, AFTER_STOCK_MS);
        }
    };

    /**
     * The view went off: stock's window, under this one, stays up until stock has let its camera go (it then sends
     * REVERSE_OFF and its window goes). Hiding at once showed stock's screen alone for about 130 ms (car log
     * 2026-12-18 14:28:27, R to P). So this window stays (its cover black over the picture) until REVERSE_OFF, then
     * AFTER_STOCK_MS; at most OFF_WAIT_MS if REVERSE_OFF doesn't come (late broadcasts, the vehicle-settings camera).
     */
    private static final long OFF_WAIT_MS = 600, AFTER_STOCK_MS = 100;
    private boolean closing;
    private String closingWhy = "";
    /** When stock's REVERSE_OFF last came: one just before the off signal means stock's window is already going. */
    private long reverseOffAt;
    private final Runnable afterStock = new Runnable() {
        @Override public void run() { hide(closingWhy + ", after stock's REVERSE_OFF"); }
    };
    private final Runnable offTimeout = new Runnable() {
        @Override public void run() { hide(closingWhy + ", no REVERSE_OFF in " + OFF_WAIT_MS + " ms"); }
    };

    private void hideAfterStock(String why) {
        if (!shown || closing) return;
        closing = true;
        closingWhy = why;
        main.removeCallbacks(selfCheck);   // offTimeout bounds it now
        if (android.os.SystemClock.uptimeMillis() - reverseOffAt < 300) main.postDelayed(afterStock, AFTER_STOCK_MS);
        else main.postDelayed(offTimeout, OFF_WAIT_MS);
        // stopped meanwhile: no taps on a screen that is going (Back or Settings would act late)
        try {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) root.getLayoutParams();
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            wm.updateViewLayout(root, lp);
        } catch (Throwable t) { Log.w(TAG, "window: not touchable: " + t); }
        Log.i(TAG, "window: view off (" + why + "), waiting for stock's screen to go");
    }

    /** The last want() read the view as off (not merely a view this window doesn't draw, which hides at once). */
    private boolean off;

    private final BroadcastReceiver test = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (i.hasExtra("vm")) { testVm = i.getIntExtra("vm", VM_OFF); variant = 3; }
            if (i.hasExtra("rear")) { testRear = i.getBooleanExtra("rear", false); variant = 1; }
            if (i.hasExtra("reverse_off")) { reverseOff.onReceive(c, i); return; }   // stock's broadcast
            check("test " + i.getExtras());
        }
    };

    // ------------------------------------------------------------------ show / hide

    /** The car's state as the show rules see it: a dismissal holds while this stays the same. */
    private String key = "";

    /** Yes, no, or keep (-1): whether the state read now is one this window draws. Sets key. */
    private int want() {
        if (car && (variant < 0 || variant > 3)) variant = svm.variant();
        int g = car ? svm.gear() : Svm.NOT_PARKED;
        int w;
        if (variant == 3) {
            int vm = car ? svm.viewMode() : testVm;
            key = "vm " + vm + " gear " + g;
            off = vm == VM_OFF;
            if (vm == VIEW_READY) w = -1;
            else { w = 0; for (int k : KNOWN) if (k == vm) w = 1; }
        } else if (variant == 0 || variant == 1) {
            boolean r = car ? svm.rearView() == 1 && g == Svm.NOT_PARKED : testRear;
            key = "rear " + r + " gear " + g + " mode " + rvm;
            // RVM modes: 1 the R view (or none reported yet); 2 driving rear view, 3 trailer, 4..10 not R, parking
            // assist, P: stock's
            w = r && rvm <= RVM_R ? 1 : 0;
            off = !r;
        } else {
            key = "variant " + variant;
            off = false;
            w = 0;   // LVS, or the variant can't be read yet: stock
        }
        if (dismissed && !key.equals(dismissedAt)) dismissed = false;
        if (!enabled(ctx)) { off = false; return 0; }   // switched off: stock's screen at once
        return w;
    }

    /** A signal came: show or hide now. */
    private void check(String why) {
        int w = want();
        if (w == 1 && closing && !dismissed) {
            // on again before stock's window went (R, P, R quickly): the screen may have closed itself; start afresh
            hide("view back on");
            show(why);
        } else if (w == 1 && !shown && !dismissed) {
            show(why);
        } else if (w == 0 && shown) {
            if (off) hideAfterStock(why); else hide(why);
        }
    }

    /**
     * An on signal: as check, and if it didn't show, once more 300 ms later: the getters can lag the callback, and
     * nothing else looks again while hidden.
     */
    private void signal(String why) {
        check(why);
        main.removeCallbacks(again);
        if (!shown && !dismissed) { againWhy = why; main.postDelayed(again, 300); }
    }

    private String againWhy = "";
    private final Runnable again = new Runnable() {
        @Override public void run() { check(againWhy + ", read again"); }
    };

    /** Built ahead, so the first R doesn't wait for it (stock's screen would show meanwhile). */
    private void build() {
        try {
            screen = new CamScreen(new ContextThemeWrapper(ctx, android.R.style.Theme_Holo_NoActionBar_Fullscreen), this);
            screen.create();
            fresh = true;
        } catch (Throwable t) {
            Log.w(TAG, "window: screen not built", t);
            screen = null;
            root = null;
        }
    }

    /** Shown: the state again every CHECK_MS; two reads in a row that say no hide it (a lost off signal). */
    private final Runnable selfCheck = new Runnable() {
        @Override public void run() {
            if (!shown || closing) return;
            if (want() == 0) {
                if (++noCount >= 2) { hide("self-check"); return; }
            } else {
                noCount = 0;
            }
            main.postDelayed(this, CHECK_MS);
        }
    };

    private void show(String why) {
        try {
            if (screen == null) build();
            if (screen == null || root == null) { Log.w(TAG, "window: no screen (" + why + "), stock's shows"); return; }
            if (fresh) fresh = false; else screen.reopen();
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.LEFT | Gravity.TOP;
            lp.windowAnimations = 0;
            lp.setTitle("ccNC Camera");
            wm.addView(root, lp);
            shown = true;
            session++;
            driverClosed = false;
            noCount = 0;
            screen.resume();
            main.removeCallbacks(selfCheck);
            main.postDelayed(selfCheck, CHECK_MS);
            Log.i(TAG, "window: shown (" + why + ")");
        } catch (Throwable t) {
            Log.w(TAG, "window: not shown (" + why + "), stock's screen shows", t);
            hide("show failed");
        }
    }

    /** The window first (stock's screen shows at once), then the screen's own stop (camera, listeners, GL). */
    private void hide(String why) {
        main.removeCallbacks(selfCheck);
        main.removeCallbacks(offTimeout);
        main.removeCallbacks(afterStock);
        closing = false;
        driverClosed = false;
        long t0 = android.os.SystemClock.uptimeMillis();
        boolean was = shown;
        shown = false;
        if (root != null && root.getParent() != null) {
            try { wm.removeViewImmediate(root); } catch (Throwable t) { Log.w(TAG, "window: remove", t); }
        }
        long t1 = android.os.SystemClock.uptimeMillis();
        if (screen != null && was) {
            try { screen.pause(); } catch (Throwable t) { Log.w(TAG, "window: pause", t); }
        }
        if (was) Log.i(TAG, "window: hidden (" + why + ") in " + (t1 - t0) + " ms, stopped in "
                + (android.os.SystemClock.uptimeMillis() - t1) + " ms");
    }

    // ------------------------------------------------------------------ CamScreen.Host

    @Override public boolean activity() { return false; }
    @Override public Intent intent() { return new Intent().putExtra("draw_only", true); }
    @Override public void setContent(View v) { root = v; }
    @Override public void seeThrough(boolean on) { }
    @Override public void setVisible(boolean on) { }
    @Override public int format() { return PixelFormat.TRANSLUCENT; }
    @Override public boolean finishing() { return false; }
    @Override public int taskId() { return -1; }
    /** The screen closed itself (the view went off, R ended, parking assist it can't draw) or the driver did. */
    /** Counts shows: a close the screen asked for in an earlier showing is dropped. */
    private int session;

    @Override public boolean toBack() {
        final int asked = session;
        main.post(new Runnable() { @Override public void run() {
            if (!shown || asked != session) return;
            want();
            // closed with the view going off (the view off, R ended, the driver's Back or Settings turning the camera
            // off): stock's window goes too, so wait for it; handed to stock (a view it can't draw): at once
            if (off || driverClosed) hideAfterStock("closed by the screen");
            else hide("handed to stock");
            driverClosed = false;
            dismissed = true;   // not again until the car's state changes
            dismissedAt = key;
        } });
        return true;
    }
    @Override public void finish() { toBack(); }
    /** The driver's Back or Settings: the camera is being turned off, so stock's window goes too. */
    private boolean driverClosed;
    @Override public void dismissed() { driverClosed = true; Log.i(TAG, "window: closed by the driver"); }
}
