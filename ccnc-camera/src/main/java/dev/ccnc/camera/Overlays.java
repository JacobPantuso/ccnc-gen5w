package dev.ccnc.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.hkmc.pgs.AvmStatusListener;
import com.hkmc.pgs.PgsStatusListener;

import dev.ccnc.common.Fonts;

/**
 * What the stock surround-view screen (HKMC_RearCamera, services.AvmMode) draws over the camera picture, drawn by ccNC
 * Camera instead, from the same sources and with the same rules, so stock's screen never has to come up for them:
 *
 *   rear cross-traffic alert  PgsStatusListener.onVehicleWarningStatus type 5 (left) / 6 (right), status 1 = on.
 *                             Shown only in the rear view while reversing, or view 27 (stock's setVehicleWarningStatus:
 *                             viewMode 2 with the reverse signal, or 27). Stock's 4-frame animation, 250 ms a frame.
 *   door / mirror icon        PgsStatusListener.onDoorStatus: bits 8 / 4 front doors (swapped when
 *                             persist.sys.climate.rhd == 1), 2 tailgate, 1 mirrors unfolded. Icon cam_ico_door_NN with
 *                             NN = driver 1 + passenger 2 + tailgate 4 + mirrors folded 8 (stock's aQ()); hidden while
 *                             parking assist shows a message (onRspaInfoChanged info 5, 0 < value < 255, value != 144).
 *   caption                   AvmStatusListener.onAvmStatus display message: 60..63 "Check surroundings for your
 *                             safety.", 2 the calibration mode; none in views 25..27 or under the error screen.
 *   zoom buttons              Shown by a touch on the picture (in the 3D view only right of x 1280, where stock's top
 *                             view is), hidden 3 s later or by the next touch; + / - send
 *                             PgsManager.requestAVMSelectedZoom(2 / 1); enabled by onZoomBtnState (0 both, 1 + off,
 *                             2 - off, 3 both). Shown for 3 s at the start where stock does (ro.product.opt.stepofspec
 *                             below 55).
 *   camera error screen       ERROR_SCREEN_ON with ONOFF (ERROR_TYPE 1 no signal, else signal error), as stock
 *                             receives it from other services: on / off as it says. Stock's own video-signal check only
 *                             stock can run (it holds the camera): camview revision 13 broadcasts a bare ERROR_SCREEN_ON
 *                             (no extras) every 200 ms while stock's error screen is set; that counts as on until
 *                             600 ms after the last one. As a window (CamWindow, no camview patch) there is no
 *                             relay: stock's own no-signal screen isn't shown by ccNC (car check).
 *
 * Rear-camera-only cars (rearOnly: stock's RearMode screen, camview revision 17): RCTA and the caption as stock's
 * rear_main.xml places them, RCTA whenever not in P (stock's RearMode shows it while reversing), the caption ("warning")
 * always but under the error screen, no door icon or zoom; and stock's static guide lines where RearMode draws them (dG():
 * the camera draws none, isSupportDynamicGuideLine false, and Build.PRODUCT contains _gz, _eu, _cy or _cs).
 *
 * Pictures and text are the stock app's own resources, loaded from its package at run time, so they match the car
 * (body style, screen, language). Positions are stock's avm_display.xml / rear_main.xml at density 1.5 in screen pixels.
 * Callbacks arrive on binder threads and are handled on the main thread.
 */
final class Overlays {
    private static final String TAG = Svm.TAG, STOCK = "com.hkmc.system.app.rearcamera";
    private static final String ERROR_SCREEN_ON = "com.hkmc.intent.action.ERROR_SCREEN_ON";
    private static final long FRAME_MS = 250, ZOOM_MS = 3000, RELAY_MS = 600;

    interface Host {
        boolean threeD();
        boolean parked();
        int viewMode();
        /** Parking assist is up and its screens couldn't be loaded here: leave it to stock's own screen. */
        void handOver();
    }

    private final Context c;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Resources sr;
    final FrameLayout layer;
    private final ImageView door, rctaL, rctaR, zoomIn, zoomOut, guide;
    private final TextView caption, errorText;
    private final LinearLayout error;

    // state, main thread only
    private final boolean[] doors = new boolean[3];
    private boolean mirrorsUnfolded = true, rspaMessage, started, errorOn;
    private int rctaLeft, rctaRight, vm = -1, message = -1, zoomState = -1, errorType = 1, step;
    private long relayAt;
    private int shownDoor = -1;             // the door picture set, so update() only loads a new one on change
    private boolean animating;
    private boolean rearOnly;

    private Object pgs, avm, pgsListener, avmListener;
    final Rspa rspa;                        // stock's parking-assist screens, or null (no parking assist)
    private boolean rearDoorL, rearDoorR;

    Overlays(Context c, Host host) {
        this.c = c;
        this.host = host;
        sr = Stock.resources(c);
        layer = new FrameLayout(c);
        guide = image(140, 0, 1140, 720);   // under everything else, as in stock's rear_main.xml
        guide.setScaleType(ImageView.ScaleType.FIT_XY);

        caption = new TextView(c);
        caption.setTextSize(TypedValue.COMPLEX_UNIT_PX, 33);
        caption.setTextColor(0xFFFFFFFF);
        caption.setTypeface(Fonts.get(c, Fonts.REGULAR));
        caption.setShadowLayer(6, 0, 0, 0xFF000000);
        caption.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        caption.setPadding(0, 16, 0, 0);
        caption.setVisibility(View.GONE);
        layer.addView(caption, at(Svm.X, 0, Svm.W, 90));   // width follows the view mode in update()

        rctaL = image(157, 212, -2, -2);
        rctaR = image(1111, 212, -2, -2);
        rctaL.setVisibility(View.INVISIBLE);
        rctaR.setVisibility(View.INVISIBLE);
        door = image(1168, 81, 96, 129);

        zoomIn = image(1295, 81, 96, 96);
        zoomOut = image(1295, 207, 96, 96);
        zoomIn.setBackgroundDrawable(drawable("cam_btn_zoom_plus"));
        zoomOut.setBackgroundDrawable(drawable("cam_btn_zoom_minus"));
        zoomIn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { zoom(2); }
        });
        zoomOut.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { zoom(1); }
        });

        error = new LinearLayout(c);
        error.setOrientation(LinearLayout.VERTICAL);
        error.setGravity(Gravity.CENTER);
        error.setBackgroundColor(0xFF000000);
        ImageView icon = new ImageView(c);
        icon.setImageDrawable(drawable("cam_ico_error"));
        error.addView(icon, new LinearLayout.LayoutParams(-2, -2));
        errorText = new TextView(c);
        errorText.setTextSize(TypedValue.COMPLEX_UNIT_PX, 33);
        errorText.setTextColor(0xFFFFFFFF);
        errorText.setTypeface(Fonts.get(c, Fonts.REGULAR));
        errorText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.topMargin = 21;
        error.addView(errorText, tl);
        error.setVisibility(View.GONE);
        layer.addView(error, at(Svm.X, 0, Svm.W, Svm.H));
        error.setClickable(true);   // as stock's error screen: the picture below takes no touches

        rspa = Rspa.create(c, layer);
    }

    /** Stock's rear screen (RearMode) layout, for cars with only a rear camera; or back to the surround-view one. */
    void rearOnly(boolean on) {
        rearOnly = on;
        move(rctaL, on ? 19 : 157, 212);
        move(rctaR, 1111, 212);
        caption.setLayoutParams(on ? at(115, 0, 930, 90) : at(Svm.X, 0, Svm.W, 90));
        error.setLayoutParams(on ? at(0, 0, 1280, Svm.H) : at(Svm.X, 0, Svm.W, Svm.H));
        String g = on ? guideLines() : null;
        Drawable d = g != null ? drawable(g) : null;
        guide.setImageDrawable(d);
        guide.setVisibility(d != null ? View.VISIBLE : View.GONE);
        if (on) Log.i(TAG, "overlays: rear screen layout, guide lines " + (d != null ? g : "by the camera / none"));
        update();
    }

    /** The static guide-line picture stock's RearMode shows on this car (its dG()), or null. */
    private String guideLines() {
        try {
            Object p = pgs != null ? pgs : Class.forName("com.hkmc.pgs.PgsManager").getConstructor(Context.class).newInstance(c.getApplicationContext());
            if ((Boolean) p.getClass().getMethod("isSupportDynamicGuideLine").invoke(p)) return null;
        } catch (Throwable t) {
            return null;                    // can't tell: leave it to the camera, as on cars that draw their own
        }
        String prod = android.os.Build.PRODUCT;
        for (String k : new String[] {"_gz", "_eu", "_cy", "_cs"}) if (prod != null && prod.contains(k)) return "guideline" + k;
        return null;
    }

    private static void move(View v, int x, int y) {
        FrameLayout.LayoutParams l = (FrameLayout.LayoutParams) v.getLayoutParams();
        l.leftMargin = x; l.topMargin = y;
        v.setLayoutParams(l);
    }

    // ------------------------------------------------------------------ start / stop

    /** Listens to the car. Adding the module listener makes the parking service replay the current state at once. */
    void start() {
        if (started) return;
        started = true;
        // The screen is reused between opens: start from the car's events afresh, as a new screen did
        mirrorsUnfolded = true; rspaMessage = errorOn = false;
        rctaLeft = rctaRight = 0; vm = message = zoomState = -1; errorType = 1; relayAt = 0;
        doors[0] = doors[1] = doors[2] = false; rearDoorL = rearDoorR = false;
        if (rspa != null) rspa.reset();
        try {
            pgs = Class.forName("com.hkmc.pgs.PgsManager").getConstructor(Context.class).newInstance(c.getApplicationContext());
            pgsListener = new PgsL();
            pgs.getClass().getMethod("registerPgsStatusListener", PgsStatusListener.class).invoke(pgs, pgsListener);
        } catch (Throwable t) {
            Log.w(TAG, "overlays: PgsStatusListener not registered: " + t);
        }
        try {
            avm = Class.forName("com.hkmc.pgs.AvmManager").getConstructor(Context.class).newInstance(c.getApplicationContext());
            avmListener = new AvmL();
            avm.getClass().getMethod("addListener", AvmStatusListener.class).invoke(avm, avmListener);
        } catch (Throwable t) {
            Log.w(TAG, "overlays: AvmStatusListener not added: " + t);
        }
        c.registerReceiver(errors, new IntentFilter(ERROR_SCREEN_ON));
        if (rspa != null) {
            rspa.refresh();
            if (Rspa.testing(c)) c.registerReceiver(test, new IntentFilter(RSPA_TEST));
        }
        if (stepOfSpec() < 55) showZoom();
        update();
    }

    void stop() {
        if (!started) return;
        started = false;
        try { if (pgsListener != null) pgs.getClass().getMethod("unregisterPgsStatusListener", PgsStatusListener.class).invoke(pgs, pgsListener); } catch (Throwable ignored) { }
        try { if (avmListener != null) avm.getClass().getMethod("removeListener", AvmStatusListener.class).invoke(avm, avmListener); } catch (Throwable ignored) { }
        pgsListener = avmListener = null;
        try { c.unregisterReceiver(errors); } catch (IllegalArgumentException ignored) { }
        try { c.unregisterReceiver(test); } catch (IllegalArgumentException ignored) { }
        main.removeCallbacksAndMessages(null);
        animating = false;
    }

    // ------------------------------------------------------------------ car callbacks (binder threads)

    private final class PgsL extends PgsStatusListener {
        @Override public void onDoorStatus(final int status) {
            main.post(new Runnable() { @Override public void run() { doorStatus(status); } });
        }
        @Override public void onRspaInfoChanged(final int info, final int value) {
            main.post(new Runnable() { @Override public void run() { rspaInfo(info, value); } });
        }
        @Override public void onVehicleWarningStatus(final int type, final int status) {
            main.post(new Runnable() { @Override public void run() {
                if (type == 5) rctaLeft = status == 1 ? 1 : 0;
                else if (type == 6) rctaRight = status == 1 ? 1 : 0;
                else return;
                Log.i(TAG, "overlays: RCTA " + (type == 5 ? "left " : "right ") + status);
                update();
            } });
        }
    }

    private final class AvmL extends AvmStatusListener {
        @Override public void onAvmStatus(final int viewMode, final int display, int rearOpt, int frontOpt) {
            main.post(new Runnable() { @Override public void run() { avmStatus(viewMode, display); } });
        }
        @Override public void onZoomBtnState(final int state) {
            main.post(new Runnable() { @Override public void run() { zoomState = state; update(); } });
        }
    }

    private final BroadcastReceiver errors = new BroadcastReceiver() {
        @Override public void onReceive(Context x, Intent i) {
            if (!i.hasExtra("ONOFF")) {   // camview's relay of stock's own error screen
                relayAt = SystemClock.uptimeMillis();
                main.removeCallbacks(relayCheck);
                main.postDelayed(relayCheck, RELAY_MS);
            } else {
                errorOn = i.getBooleanExtra("ONOFF", true);
                errorType = i.getIntExtra("ERROR_TYPE", 1);
                Log.i(TAG, "overlays: ERROR_SCREEN_ON type " + errorType + " on " + errorOn);
            }
            update();
        }
    };

    private void rspaInfo(int info, int value) {
        if (info == 5 && value != 144) { rspaMessage = value > 0 && value < 255; update(); }
        if (rspa != null) rspa.info(info, value);
    }

    private void avmStatus(int viewMode, int display) {
        vm = viewMode;
        message = display;
        if (rearOnly) { update(); return; }   // no surround-view module: its views aren't this car's
        if (rspa != null) rspa.viewMode(viewMode);
        else if (viewMode >= 25 && viewMode <= 27) { Log.w(TAG, "rspa: view " + viewMode + " without the parking-assist view: stock shows it"); host.handOver(); }
        update();
    }

    /**
     * Emulator test only ({@link Rspa#testing}): what the car's callbacks would deliver. Extras: "vm" (view mode),
     * "info" + "value" (onRspaInfoChanged), "door" (onDoorStatus).
     */
    private static final String RSPA_TEST = "dev.ccnc.camera.RSPA_TEST";
    private final BroadcastReceiver test = new BroadcastReceiver() {
        @Override public void onReceive(Context x, Intent i) {
            Log.i(TAG, "rspa test: " + i.getExtras());
            if (i.hasExtra("door")) doorStatus(i.getIntExtra("door", 0));
            if (i.hasExtra("info")) rspaInfo(i.getIntExtra("info", 0), i.getIntExtra("value", 0));
            if (i.hasExtra("vm")) avmStatus(i.getIntExtra("vm", 1), i.getIntExtra("msg", 1));
            if (i.hasExtra("snap")) main.postDelayed(snap, 800);
        }
    };

    /** Emulator test: ccNC Camera's own window (no other app's overlay, no camera picture) to files/snap.png. */
    private final Runnable snap = new Runnable() {
        @Override public void run() {
            try {
                View d = layer.getRootView();
                android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(d.getWidth(), d.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                b.eraseColor(0xFF505A64);   // where the camera picture would be
                d.draw(new android.graphics.Canvas(b));
                java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(c.getFilesDir(), "snap.png"));
                b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o);
                o.close();
                Log.i(TAG, "rspa test: snap saved");
            } catch (Throwable t) {
                Log.w(TAG, "rspa test: snap failed: " + t);
            }
        }
    };

    private final Runnable relayCheck = new Runnable() {
        @Override public void run() { update(); }
    };

    private void doorStatus(int status) {
        int b = status < -128 || status > 127 ? -1 : (byte) status;   // stock's z.bm(int)
        boolean a = (b & 8) != 0, p = (b & 4) != 0;
        boolean rhd = sysInt("persist.sys.climate.rhd", 2) == 1;
        doors[0] = rhd ? p : a;
        doors[1] = rhd ? a : p;
        doors[2] = (b & 2) != 0;
        mirrorsUnfolded = (b & 1) != 0;
        rearDoorL = (b & 32) != 0;
        rearDoorR = (b & 16) != 0;
        if (rspa != null) rspa.doors(doors[0], doors[1], rearDoorL, rearDoorR);
        Log.i(TAG, "overlays: door status " + status);
        update();
    }

    // ------------------------------------------------------------------ drawing

    /** Redraws everything from the state. Main thread. */
    void update() {
        int v = vm > 0 ? vm : host.viewMode();
        boolean relayed = relayAt != 0 && SystemClock.uptimeMillis() - relayAt < RELAY_MS;
        boolean err = errorOn || relayed;
        if (err) {
            // stock's own check shows type 1 (t(1)): "No Camera Signal Received."
            errorText.setText(string(relayed || errorType == 1 ? "camera_no_signal" : "camera_error_signal"));
        }
        error.setVisibility(err ? View.VISIBLE : View.GONE);

        String cap = rearOnly ? string("warning") : message == 2 ? string("camera_calibration_mode")
                : message >= 60 && message <= 63 ? string("warning") : null;
        boolean showCap = cap != null && cap.length() > 0 && !err && (rearOnly || v > 1 && (v < 25 || v > 27));
        if (showCap) {
            caption.setText(cap);
            // split views (top view on the right): over the rear / front picture; every other view, and rear-only cars:
            // over the whole picture
            int w = v == 2 || v == 3 ? 1280 - Svm.X : Svm.W;
            if (!rearOnly && caption.getLayoutParams().width != w) caption.setLayoutParams(at(Svm.X, 0, w, 90));
        }
        caption.setVisibility(showCap ? View.VISIBLE : View.GONE);

        int n = (doors[0] ? 1 : 0) + (doors[1] ? 2 : 0) + (doors[2] ? 4 : 0) + (mirrorsUnfolded ? 0 : 8);
        if (rspaMessage || v <= 1 || rearOnly) n = 0;
        if (n != shownDoor) {
            shownDoor = n;
            Drawable d = n > 0 ? drawable(String.format(java.util.Locale.US, "cam_ico_door_%02d", n)) : null;
            door.setBackgroundDrawable(d);
            door.setVisibility(d != null ? View.VISIBLE : View.GONE);
        }

        boolean gate = rearOnly ? !host.parked() : v == 27 || v == 2 && !host.parked();
        boolean rcta = gate && (rctaLeft == 1 || rctaRight == 1);
        if (rcta && !animating) { animating = true; step = 0; main.post(frame); }
        if (!rcta) {
            animating = false;
            main.removeCallbacks(frame);
            rctaL.setVisibility(View.INVISIBLE);
            rctaR.setVisibility(View.INVISIBLE);
        }

        boolean rspaView = v >= 25 && v <= 27;
        if (rspa != null) rspa.reverse(!rearOnly && !host.parked() && (v == 2 || v == 16 || v == 20));
        if (zoomState < 0 || zoomState > 3 || v <= 1 || rspaView || rearOnly) hideZoom();
        zoomIn.setEnabled(zoomState != 1);
        zoomOut.setEnabled(zoomState != 2);
    }

    /** Stock's RCTA thread: every 250 ms the next of 4 frames on each side that is on; the other side hidden. */
    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!animating) return;
            rctaL.setBackgroundDrawable(drawable("cam_ico_racta_left_0" + (step + 1)));
            rctaR.setBackgroundDrawable(drawable("cam_ico_racta_right_0" + (step + 1)));
            rctaL.setVisibility(rctaLeft == 1 ? View.VISIBLE : View.INVISIBLE);
            rctaR.setVisibility(rctaRight == 1 ? View.VISIBLE : View.INVISIBLE);
            step = (step + 1) % 4;
            main.postDelayed(this, FRAME_MS);
        }
    };

    // ------------------------------------------------------------------ zoom

    /**
     * A touch going down on the picture (screen x): stock's touch listener. In the 3D view only right of 1280 (the left
     * part turns the view); elsewhere anywhere. Shows the zoom buttons, or hides them if they are up.
     */
    void touched(int x) {
        if (error.getVisibility() == View.VISIBLE) return;
        if (host.threeD() && x <= 1280) return;
        if (zoomIn.getVisibility() == View.VISIBLE) hideZoom(); else showZoom();
    }

    private void showZoom() {
        if (rearOnly) return;
        int v = vm > 0 ? vm : host.viewMode();
        if (zoomState < 0 || zoomState > 3 || v <= 1 || rspaMessage || v >= 25 && v <= 27) return;
        zoomIn.setVisibility(View.VISIBLE);
        zoomOut.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideZoom);
        main.postDelayed(hideZoom, ZOOM_MS);
    }

    private void hideZoom() {
        main.removeCallbacks(hideZoom);
        zoomIn.setVisibility(View.GONE);
        zoomOut.setVisibility(View.GONE);
    }

    private final Runnable hideZoom = new Runnable() {
        @Override public void run() { hideZoom(); }
    };

    private void zoom(int which) {
        try {
            pgs.getClass().getMethod("requestAVMSelectedZoom", int.class).invoke(pgs, which);
            Log.i(TAG, "overlays: zoom " + (which == 2 ? "in" : "out"));
        } catch (Throwable t) {
            Log.w(TAG, "overlays: requestAVMSelectedZoom failed: " + t);
        }
        showZoom();   // as stock's click: shown again for 3 s
    }

    // ------------------------------------------------------------------ helpers

    private ImageView image(int x, int y, int w, int h) {
        ImageView v = new ImageView(c);
        v.setVisibility(View.GONE);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(w, h);
        l.leftMargin = x; l.topMargin = y;
        l.gravity = Gravity.TOP | Gravity.LEFT;
        layer.addView(v, l);
        return v;
    }

    private static FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(w, h);
        l.leftMargin = x; l.topMargin = y;
        l.gravity = Gravity.TOP | Gravity.LEFT;
        return l;
    }

    private Drawable drawable(String name) {
        if (sr == null) return null;
        try {
            int id = sr.getIdentifier(name, "drawable", STOCK);
            return id == 0 ? null : sr.getDrawable(id);
        } catch (Throwable t) {
            return null;
        }
    }

    private String string(String name) {
        if (sr == null) return "";
        try {
            int id = sr.getIdentifier(name, "string", STOCK);
            return id == 0 ? "" : sr.getString(id).replace("\"", "").trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static int sysInt(String k, int def) {
        try {
            return (Integer) Class.forName("android.os.SystemProperties").getMethod("getInt", String.class, int.class)
                    .invoke(null, k, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private static int stepOfSpec() { return sysInt("ro.product.opt.stepofspec", 0); }
}
