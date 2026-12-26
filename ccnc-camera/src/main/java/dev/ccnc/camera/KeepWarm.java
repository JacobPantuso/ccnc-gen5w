package dev.ccnc.camera;

import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.IBinder;
import android.util.Log;

/**
 * Keeps ccNC Camera's process running and loaded. ccNC Home binds to it (CamLaunch) while the camview step is applied
 * or the camera window is on,
 * so Android ranks this process with Home's and doesn't kill it in the background. Without it, the first R after the
 * process had been killed started it cold (about 0.9 s on the car, against 0.3 s warm), and the screen was black until
 * ccNC Camera came up (2023 Forte GT log 2026-12-17: the first R starts dev.ccnc.camera, later ones reuse it).
 * It also registers {@link CamView} for stock's camera broadcasts at run time: the manifest receiver waits in Android's
 * serial background broadcast queue, which made the camera button in P slow to open ccNC Camera, while a receiver
 * registered by a running process gets an unordered broadcast at once. While it runs, the manifest copy ignores them.
 * On rear-camera-only cars it also starts keeping the parking sensors' values ({@link Pdw}).
 * Where the camview step isn't applied it also hosts the camera screen's window ({@link CamWindow}).
 */
public final class KeepWarm extends Service {
    private final IBinder binder = new Binder();
    private CamView receiver;
    /** True while this service runs, so the manifest CamView leaves the broadcasts to the run-time one. */
    static volatile boolean live;

    @Override public void onCreate() {
        super.onCreate();
        Log.i(Svm.TAG, "kept warm by ccNC Home");
        Warm.preload(getApplicationContext(), null);
        IntentFilter f = new IntentFilter("com.hkmc.intent.action.CAMERA_APP_START");
        f.addAction("com.hkmc.intent.action.REVERSE_ON");
        receiver = new CamView(true);
        registerReceiver(receiver, f);
        live = true;
        // the parking sensors' values: the car sends only changes, so they are kept from now on (rear-camera-only cars)
        main.post(sensors);
        // camview not applied: the camera screen is a window over stock's, shown from here (CamWindow)
        if (CamWindow.installed(this)) CamWindow.start(this);
        else Log.i(Svm.TAG, "window: off (camview " + dev.ccnc.common.SystemChanges.record("camview") + ")");
    }

    /** Started by Warm at start-up too (before ccNC Home binds): kept running. */
    @Override public int onStartCommand(Intent i, int flags, int id) { return START_STICKY; }

    private final android.os.Handler main = new android.os.Handler();
    private int tries;
    private Svm svm;
    /** Once the car says which camera it has (stock retries it after start-up too): every 2 s, for up to 2 minutes. */
    private final Runnable sensors = new Runnable() {
        @Override public void run() {
            if (svm == null) svm = new Svm(KeepWarm.this);
            int v = svm.variant();
            if (v >= 0 && v <= 2) Pdw.listen(KeepWarm.this);
            else if (v < 0 && ++tries < 60) main.postDelayed(this, 2000);
        }
    };

    @Override public void onDestroy() {
        main.removeCallbacks(sensors);
        CamWindow.end();
        live = false;
        try { unregisterReceiver(receiver); } catch (IllegalArgumentException ignored) { }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return binder; }
}
