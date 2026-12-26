package dev.ccnc.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import dev.ccnc.common.SystemChanges;

/**
 * The camview LivePatch step hands the stock surround-view screen (HKMC_RearCamera's AvmMode) to ccNC Camera: in P it
 * stays hidden; in R and D it is hidden only while ccNC Camera is the top activity with no warning, and stock shows it
 * again by itself otherwise. Stock still runs the camera and the module. Stock announces its screen with
 * com.hkmc.intent.action.CAMERA_APP_START (out of P, every 200 ms while its own screen shows instead of ccNC Camera's),
 * and the camera button in P sends REVERSE_ON: with the step applied, this opens ccNC Camera in draw-only mode, which
 * draws over the picture stock keeps running and leaves the picture area see-through. Repeats are dropped.
 * A REVERSE_ON opens ccNC Camera only once the module shows a view (within 1 s): right after start-up the car
 * delivered the R shift's REVERSE_ON 18 s late, when the car was back in P with the module off, and ccNC Camera
 * flashed open and closed (car log 2026-12-16).
 */
public class CamView extends BroadcastReceiver {
    /** When this process last opened ccNC Camera: stock asks every 200 ms until it is in front. */
    private static long lastStart;
    /** Registered at run time by {@link KeepWarm}, against the manifest copy. */
    private final boolean live;

    public CamView() { this(false); }
    CamView(boolean live) { this.live = live; }

    @Override public void onReceive(Context c, Intent i) {
        // Only stock's two camera actions open ccNC Camera; anything else (the package's wake broadcast, which takes the
        // app out of Android's "stopped" state after pm install so these broadcasts reach it) does nothing.
        String a = i.getAction();
        if (!"com.hkmc.intent.action.CAMERA_APP_START".equals(a) && !"com.hkmc.intent.action.REVERSE_ON".equals(a)) return;
        if (!"applied".equals(SystemChanges.record("camview"))) return;
        // While KeepWarm runs, its copy has had this broadcast at once; the manifest copy can come seconds later from
        // the serial background queue, past the 2 s guard, and reopen ccNC Camera after the owner left it.
        if (!live && KeepWarm.live) return;
        long now = SystemClock.uptimeMillis();
        if (CamScreen.showing || (lastStart != 0 && now - lastStart < 2000)) return;
        final Svm svm = new Svm(c);
        final String gear = svm.gear() == Svm.PARKED ? "P" : "not P";
        if ("com.hkmc.intent.action.REVERSE_ON".equals(a) && svm.viewMode() == MODULE_OFF) {
            // The module is off: wait for it to show a view, or drop a late signal. Not with goAsync: that would hold
            // every later broadcast on the queue, the backlog that made the signal late. Out of P, stock's
            // CAMERA_APP_START (every 200 ms while its screen shows) still opens ccNC Camera in the meantime.
            final Context app = c.getApplicationContext();
            final Handler h = new Handler(Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                int left = WAIT_MS / STEP_MS;
                @Override public void run() {
                    int vm = svm.viewMode();
                    if (vm == MODULE_OFF && --left > 0) { h.postDelayed(this, STEP_MS); return; }
                    if (vm == MODULE_OFF) Log.i(Svm.TAG, "REVERSE_ON (" + gear + "), module off: ignored (a late signal)");
                    else open(app, "REVERSE_ON (" + gear + ")");
                }
            }, STEP_MS);
            return;
        }
        if (svm.rearOnly() && Pdw.cantDraw(c)) {
            Log.i(Svm.TAG, a + ": rear camera only, parking-sensor view not drawable here: stock's screen stays");
            return;
        }
        open(c, a + " (" + gear + ")");
    }

    /** Svm.viewMode() while the module shows no view. */
    private static final int MODULE_OFF = 1, WAIT_MS = 1000, STEP_MS = 100;

    private static void open(Context c, String why) {
        long now = SystemClock.uptimeMillis();
        if (CamScreen.showing || (lastStart != 0 && now - lastStart < 2000)) return;
        lastStart = now;
        Log.i(Svm.TAG, why + ": opening ccNC Camera");
        c.startActivity(new Intent(c, com.hkmc.intent.action.CAMERA_APP_START.class).putExtra("draw_only", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }
}
