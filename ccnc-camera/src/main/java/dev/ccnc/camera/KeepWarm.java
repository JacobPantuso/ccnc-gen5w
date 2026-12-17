package dev.ccnc.camera;

import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.IBinder;
import android.util.Log;

/**
 * Keeps ccNC Camera's process running and loaded. ccNC Home binds to it (CamLaunch) while the camview step is applied,
 * so Android ranks this process with Home's and doesn't kill it in the background. Without it, the first R after the
 * process had been killed started it cold (about 0.9 s on the car, against 0.3 s warm), and the screen was black until
 * ccNC Camera came up (2023 Forte GT log 2026-12-17: the first R starts dev.ccnc.camera, later ones reuse it).
 * It also registers {@link CamView} for stock's camera broadcasts at run time: the manifest receiver waits in Android's
 * serial background broadcast queue, which made the camera button in P slow to open ccNC Camera, while a receiver
 * registered by a running process gets an unordered broadcast at once. Both may fire; CamView drops the repeat.
 * Nothing is drawn and nothing is sent to the car.
 */
public final class KeepWarm extends Service {
    private final IBinder binder = new Binder();
    private CamView receiver;

    @Override public void onCreate() {
        super.onCreate();
        Log.i(Svm.TAG, "kept warm by ccNC Home");
        Warm.preload(getApplicationContext(), null);
        IntentFilter f = new IntentFilter("com.hkmc.intent.action.CAMERA_APP_START");
        f.addAction("com.hkmc.intent.action.REVERSE_ON");
        receiver = new CamView();
        registerReceiver(receiver, f);
    }

    @Override public void onDestroy() {
        try { unregisterReceiver(receiver); } catch (IllegalArgumentException ignored) { }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return binder; }
}
