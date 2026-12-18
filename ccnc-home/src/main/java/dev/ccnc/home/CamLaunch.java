package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import dev.ccnc.common.SystemChanges;

/**
 * Opens ccNC Camera when the stock camera app asks for it (com.hkmc.intent.action.CAMERA_APP_START, sent by the
 * camview LivePatch step every 200 ms while stock's screen is hidden and ccNC Camera isn't in front yet), from ccNC
 * Home's own process, which runs from the start.
 *
 * ccNC Camera's manifest receiver (CamView) does the same, but a manifest receiver whose process isn't running waits in
 * the system's background broadcast queue, and right after the car starts that queue is backed up: on the car the
 * first R after start-up reached CamView 12.5 s late (log 2026-12-15 20:00:07, "dispatchTime : 12468 msec"), so stock's
 * 1.8 s backup showed its own screen. A receiver registered by a running process gets this (unordered) broadcast at
 * once. Both may fire: ccNC Camera's activity is singleTask, so a second start only brings it to the front.
 */
final class CamLaunch {
    private static final String TAG = "ccncCamLaunch";
    private static boolean on;
    private static long lastStart;

    private CamLaunch() { }

    static void install(Context c) {
        if (on) return;
        on = true;
        final Context app = c.getApplicationContext();
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                if (!"applied".equals(SystemChanges.record("camview"))) return;
                long now = SystemClock.uptimeMillis();
                if (lastStart != 0 && now - lastStart < 2000) return;
                lastStart = now;
                Log.i(TAG, "CAMERA_APP_START: opening ccNC Camera");
                try {
                    app.startActivity(new Intent().setComponent(new ComponentName("dev.ccnc.camera",
                            "com.hkmc.intent.action.CAMERA_APP_START")).putExtra("draw_only", true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
                } catch (Throwable t) {
                    Log.w(TAG, "ccNC Camera not started: " + t);
                }
            }
        }, new IntentFilter("com.hkmc.intent.action.CAMERA_APP_START"));
        keepWarm(app);
        // Updating or reinstalling ccNC Camera force-stops it, and a binding never comes back from that: bind again.
        IntentFilter pf = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pf.addDataScheme("package");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                if (i.getData() == null || !"dev.ccnc.camera".equals(i.getData().getSchemeSpecificPart())) return;
                Log.i(TAG, "ccNC Camera installed or updated: binding again");
                keepWarm(app);
            }
        }, pf);
    }

    private static ServiceConnection conn;

    /**
     * Binds to ccNC Camera's KeepWarm service while the camview step is applied or the camera window is on (KeepWarm
     * shows it): its process then ranks with Home's and
     * stays loaded, so R doesn't wait for a cold start (a black screen of up to a second, Forte log 2026-12-17). If the
     * camera process dies, the binding (BIND_AUTO_CREATE) brings it back; after an update or reinstall it is made again.
     */
    private static void keepWarm(Context app) {
        if (!"applied".equals(SystemChanges.record("camview")) && !SystemChanges.cameraWindowInstalled()) return;
        if (conn != null) {
            try { app.unbindService(conn); } catch (Throwable ignored) { }
            conn = null;
        }
        try {
            ServiceConnection c = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName n, IBinder b) { Log.i(TAG, "ccNC Camera kept warm"); }
                @Override public void onServiceDisconnected(ComponentName n) { Log.w(TAG, "ccNC Camera process gone"); }
            };
            boolean ok = app.bindService(new Intent().setComponent(new ComponentName("dev.ccnc.camera", "dev.ccnc.camera.KeepWarm")),
                    c, Context.BIND_AUTO_CREATE);
            if (ok) conn = c;
            else {
                try { app.unbindService(c); } catch (Throwable ignored) { }
                Log.w(TAG, "ccNC Camera's KeepWarm not found");
            }
        } catch (Throwable t) {
            Log.w(TAG, "ccNC Camera not kept warm: " + t);
        }
    }
}
