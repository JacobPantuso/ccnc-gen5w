package dev.ccnc.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

/**
 * Loads ahead what the camera screen's first open needs, so it shows at once when the car hands the early camera over
 * (sent by ccNC's start-up screen in R). The process start itself, the stock camera app's code and resources
 * (Rspa.create) and this app's own screen classes. Nothing is drawn, nothing is sent to the car, nothing is
 * constructed: stock's views and its RspaView are only made when the screen opens, as before.
 */
public final class Warm extends BroadcastReceiver {
    /** The stock camera app's context, loaded here and used by Rspa.create: held, since Android only keeps it weakly. */
    static volatile Context stock;

    /**
     * Out of P: the camera screen opens now, hidden (CamScreen.early), so it is built and in front when the car
     * hands the early camera over. In P (the surround view can show a view there too) only the loading below.
     */
    private static void openEarly(Context c) {
        try {
            if (CamScreen.showing || new Svm(c).gear() == Svm.PARKED) return;
            Log.i(Svm.TAG, "warm: opening the camera screen hidden (early camera)");
            c.startActivity(new Intent(c, com.hkmc.intent.action.CAMERA_APP_START.class).putExtra("draw_only", true)
                    .putExtra("early", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (Throwable t) {
            Log.w(Svm.TAG, "warm: camera screen not opened: " + t);
        }
    }

    @Override public void onReceive(Context c, Intent i) {
        // Every start-up's WARM, not once per process: KeepWarm keeps this process alive across drives, and openEarly
        // checks itself (screen showing, gear); preload runs once per process.
        final Context app = c.getApplicationContext();
        if (CamWindow.installed(app)) {
            // the window (CamWindow, in KeepWarm) follows the parking service from start-up, before ccNC Home binds
            try { app.startService(new Intent(app, KeepWarm.class)); } catch (Throwable t) { Log.w(Svm.TAG, "warm: " + t); }
            return;
        }
        if (!"applied".equals(dev.ccnc.common.SystemChanges.record("camview"))) return;   // as CamView
        openEarly(app);
        final PendingResult pr = goAsync();
        preload(app, new Runnable() { @Override public void run() { pr.finish(); } });
    }

    private static boolean loaded;

    /**
     * Loads what the camera screen's first open needs, once per process, on its own thread; then runs done (if any).
     * Also from {@link KeepWarm}, which keeps this process running so a later R doesn't start it cold.
     */
    static void preload(final Context app, final Runnable done) {
        synchronized (Warm.class) {
            if (loaded) { if (done != null) done.run(); return; }
            loaded = true;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                long t0 = SystemClock.uptimeMillis();
                try {
                    ClassLoader own = Warm.class.getClassLoader();
                    for (String n : new String[] { "CameraActivity", "CamScreen", "CamWindow", "Overlays", "Rspa", "RspaStyle", "Svm", "CamButton",
                            "CamSlider", "CarTint", "Swatches" }) {
                        Class.forName("dev.ccnc.camera." + n, false, own);
                    }
                    if (!Rspa.sysBool("ro.product.opt.new.cameraspec", false) && !Rspa.testing(app)) {
                        Log.i(Svm.TAG, "warm: ready in " + (SystemClock.uptimeMillis() - t0) + " ms (no parking assist)");
                        return;
                    }
                    Context sc = app.createPackageContext("com.hkmc.system.app.rearcamera",
                            Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
                    sc.getClassLoader().loadClass("com.hkmc.system.app.rearcamera.custom.G");
                    int layout = sc.getResources().getIdentifier("rspa_main", "layout", "com.hkmc.system.app.rearcamera");
                    if (layout != 0) sc.getResources().getLayout(layout).close();
                    stock = sc;
                    Log.i(Svm.TAG, "warm: ready in " + (SystemClock.uptimeMillis() - t0) + " ms");
                } catch (Throwable t) {
                    Log.w(Svm.TAG, "warm: failed: " + t);
                } finally {
                    if (done != null) done.run();
                }
            }
        }, "ccnc-camera-warm").start();
    }
}
