package dev.ccnc.charge;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;

import dev.ccnc.common.Charge;

/**
 * The charging screen over the car's start-up profile screen. Plugging in can start the head unit with the car off: the
 * profile screen (and ccNC's chooser on it) then waits for the ignition, in windows above every app, so the activity
 * would run behind it. This draws the same page in a window above both. It leaves the profile screen as it is, ready
 * for the driver. Its layer is also above the rear camera, so it goes the moment the ignition or the rear view comes on,
 * without waiting for the script. The app's main thread only.
 */
final class Cover {
    private static final String TAG = "ccncCharge";
    private static final long REAR_MS = 250, RETRY_MS = 1000;

    private final Activity a;
    private final Runnable tapped;
    private final Handler ui = new Handler();
    private final WindowManager wm;
    private FrameLayout root;
    private ChargeView view;
    private boolean carOn;
    private Object pgs, bcm;
    private java.lang.reflect.Method service, rearOn, ignOn;
    private long rearTriedAt = -RETRY_MS;

    /** tapped: a tap or Back on it, as on the activity. */
    Cover(Activity a, Runnable tapped) {
        this.a = a;
        this.tapped = tapped;
        wm = (WindowManager) a.getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
        a.registerReceiver(acc, new IntentFilter(Wake.ACC));
    }

    private final BroadcastReceiver acc = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int s = i.getIntExtra(Wake.STATUS, -1);
            if (Wake.on(s)) { carOn = true; hide("the car is on"); }
            else if (Wake.off(s)) carOn = false;
        }
    };

    boolean shown() { return root != null; }

    void show(Charge c) {
        if (carOn || root == null && (rearViewOn() || ignitionOn())) return;
        if (root == null) add();
        if (view != null) view.set(c);
    }

    private void add() {
        FrameLayout f = new FrameLayout(a) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e);
                if (e.getAction() == KeyEvent.ACTION_UP) tapped.run();
                return true;
            }
            @Override public boolean onTouchEvent(MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_UP) tapped.run();
                return true;
            }
        };
        ChargeView v = new ChargeView(a);
        f.addView(v, new FrameLayout.LayoutParams(-1, -1));
        // Focusable, with the app's name first in its title: chargescreen.sh looks for that in front, else it would
        // keep opening the activity again.
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1,
                android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON, PixelFormat.OPAQUE);
        lp.setTitle("dev.ccnc.charge/Cover");
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
        lp.width = dm.widthPixels; lp.height = Math.max(dm.heightPixels, 720);
        lp.windowAnimations = 0;
        try { wm.addView(f, lp); }
        catch (Throwable t) { Log.w(TAG, "over the profile screen", t); return; }
        root = f; view = v;
        v.run(true);
        Log.i(TAG, "shown over the start-up profile screen");
        ui.postDelayed(rearWatch, REAR_MS);
    }

    void hide(String why) {
        ui.removeCallbacks(rearWatch);
        if (root == null) return;
        view.run(false);
        try { wm.removeViewImmediate(root); } catch (Throwable t) { Log.w(TAG, "over the profile screen", t); }
        root = null; view = null;
        Log.i(TAG, "no longer over the start-up profile screen: " + why);
    }

    void end() {
        hide("closed");
        try { a.unregisterReceiver(acc); } catch (Throwable ignored) { }
    }

    /** Every REAR_MS while it shows. The ignition is read too: its broadcast may have come before this listened. */
    private final Runnable rearWatch = new Runnable() { @Override public void run() {
        if (rearViewOn()) hide("the rear view is on");
        else if (ignitionOn()) hide("the ignition is on");
        else ui.postDelayed(this, REAR_MS);
    } };

    /**
     * The car's "rear view on", as the start-up chooser reads it (dev.ccnc.common.StartupChooser). PgsManager says "off"
     * when its service isn't there, and one made before the service was up never finds it (see dev.ccnc.common.Gear): the
     * service is checked first, and the manager made again, at most every second, once that is there.
     */
    private boolean rearViewOn() {
        try {
            if (rearOn == null) {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - rearTriedAt < RETRY_MS) return false;
                rearTriedAt = now;
                Class<?> pk = Class.forName("com.hkmc.pgs.PgsManager");
                service = pk.getDeclaredMethod("getService");
                service.setAccessible(true);
                if (!serviceUp()) return false;
                pgs = pk.getConstructor(Context.class).newInstance(a.getApplicationContext());
                rearOn = pk.getMethod("requestReverseStatus");
            }
            if (!serviceUp()) { pgs = null; rearOn = null; return false; }
            return Boolean.TRUE.equals(rearOn.invoke(pgs));
        } catch (Throwable t) {
            pgs = null; rearOn = null;
            return false;
        }
    }

    private boolean serviceUp() throws Exception {
        android.os.IInterface s = (android.os.IInterface) service.invoke(null);
        return s != null && s.asBinder().pingBinder();
    }

    /** False if unreadable. */
    private boolean ignitionOn() {
        try {
            if (ignOn == null) {
                Class<?> k = Class.forName("com.hkmc.bcm.BCMManager");
                bcm = k.getConstructor(Context.class).newInstance(a.getApplicationContext());
                ignOn = k.getMethod("getIGNStatus");
            }
            return Boolean.TRUE.equals(ignOn.invoke(bcm));
        } catch (Throwable t) {
            bcm = null; ignOn = null;
            return false;
        }
    }
}
