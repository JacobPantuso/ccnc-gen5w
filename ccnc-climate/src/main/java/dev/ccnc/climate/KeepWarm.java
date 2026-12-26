package dev.ccnc.climate;

import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.util.Log;

/**
 * Keeps ccNC Climate's process running and loaded, as ccNC Camera's KeepWarm does. ccNC Home binds to it (ClimateWarm)
 * while the climate step is applied, so Android ranks this process with Home's and doesn't kill it in the background.
 * Without it, the first climate or seat button after the car started (or after the process was killed) started it cold:
 * 1.2-1.6 s to the climate screen on an Ioniq 6, against 0.2 s warm (logs 2026-12-06 and 2026-12-17).
 *
 * <p>Ahead of the first press it loads the theme, the climate pictures and fonts, makes the seat popup, and reads the car
 * once so the popup's first frame has this car's seats. It also registers {@link SeatKeyReceiver} at run time: a
 * receiver registered by a running process gets the seat button's broadcast at once, before the manifest receivers are
 * served one after another. While it runs, the manifest copy leaves the broadcast to it.
 */
public final class KeepWarm extends Service {
    private static final String TAG = "ccncClimate";
    private static final String SEAT_KEY = "com.hkmc.telematics.service.apps.climate.activities.SeatHeatVentPopup";

    /** True while this service runs, so the manifest SeatKeyReceiver leaves the seat button to the run-time one. */
    static volatile boolean live;

    private final IBinder binder = new Binder();
    private final Handler ui = new Handler();
    private SeatKeyReceiver receiver;
    private DatcSource reader;

    private final Runnable stopReader = new Runnable() {
        @Override public void run() {
            ui.removeCallbacks(this);
            DatcSource r = reader;
            reader = null;
            if (r != null) r.stop();
            if (Climate.last == null && live) ui.postDelayed(retryRead, readTries < 6 ? 20000 : 120000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        Log.i(TAG, "kept warm by ccNC Home");
        android.content.Context app = getApplicationContext();
        try {
            dev.ccnc.common.Themes.apply(app);
            ClimateView.warm(app);       // pictures and fonts, in the background
            SeatOverlay.prepare(app);    // the seat popup's view, ready to add
            SeatOverlay.prime(app);      // its first frame drawn once, out of sight
        } catch (Throwable t) {
            Log.w(TAG, "warm-up", t);
        }
        receiver = new SeatKeyReceiver(true);
        registerReceiver(receiver, new IntentFilter(SEAT_KEY));
        live = true;
        readOnce();
    }

    /** Read-ahead tries so far: right after start-up the car's climate service may not be there yet. */
    private int readTries;
    private final Runnable retryRead = new Runnable() { @Override public void run() { readOnce(); } };

    /**
     * One reading of the car (seats, equipment, climate) for the first frame of the popup and the climate screen. Tried
     * again until one came (every 20 s, then every 2 minutes after six tries), unless a screen of this app read the car.
     */
    private void readOnce() {
        if (Climate.last != null || reader != null) return;
        readTries++;
        try {
            final DatcSource r = new DatcSource();
            reader = r;
            r.start(new Climate.Source.Listener() {
                @Override public void onClimate(Climate.State s) {
                    if (reader != r || !s.complete) return;
                    if (Climate.last == null) Climate.last = s.copy();
                    Log.i(TAG, "car read ahead of the first press");
                    stopReader.run();
                }
            });
            if (!r.isVehicle()) stopReader.run();          // no climate service (yet, or bench / emulator)
            else ui.postDelayed(stopReader, 10000);         // never left registered with the car
        } catch (Throwable t) {
            Log.w(TAG, "read ahead", t);
            stopReader.run();
        }
    }

    @Override public void onDestroy() {
        live = false;
        ui.removeCallbacks(retryRead);
        stopReader.run();
        try { unregisterReceiver(receiver); } catch (IllegalArgumentException ignored) { }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return binder; }
}
