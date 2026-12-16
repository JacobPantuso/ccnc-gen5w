package dev.ccnc.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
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
 */
public class CamView extends BroadcastReceiver {
    /** When this process last opened ccNC Camera: stock asks every 200 ms until it is in front. */
    private static long lastStart;

    @Override public void onReceive(Context c, Intent i) {
        if (!"applied".equals(SystemChanges.record("camview"))) return;
        long now = SystemClock.uptimeMillis();
        if (CameraActivity.showing || (lastStart != 0 && now - lastStart < 2000)) return;
        lastStart = now;
        Log.i(Svm.TAG, i.getAction() + " (" + (new Svm(c).gear() == Svm.PARKED ? "P" : "not P") + "): opening ccNC Camera");
        c.startActivity(new Intent(c, com.hkmc.intent.action.CAMERA_APP_START.class).putExtra("draw_only", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }
}
