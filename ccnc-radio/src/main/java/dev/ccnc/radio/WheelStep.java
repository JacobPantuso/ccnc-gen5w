package dev.ccnc.radio;

import android.app.Service;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.ccnc.common.CarMedia;

/**
 * A short press of the steering wheel's up / down button while the radio plays (ccNC Home's RadioKeys starts this, extra
 * "next"): the next or previous ccNC favourite. The car steps through the stock radio's own favourites on that press, a
 * list ccNC can't write (see {@link Favorites}); with that list empty the button did nothing.
 *
 * Left to the car: a stock list with stations in it, and the car's setting that makes the button seek.
 * Only the favourites of the band playing: changing the source brings the stock radio's screen up. With none in the
 * band, FM and AM seek and SiriusXM goes to the next channel.
 * Presses in a row go on from the last station picked, not from what the tuner has got to. Log tag ccncWheel.
 */
public class WheelStep extends Service {
    static final String TAG = "ccncWheel", NEXT = "next";
    private static final Uri STOCK = Uri.parse("content://com.hkmc.av.app.radiona/presets");
    /** Presses closer than this go on from the last one's station; the tuner's answer is waited for this long; the end. */
    private static final long ROW_MS = 2500, WAIT_MS = 1500, IDLE_MS = 5000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    // main thread only
    private final List<Boolean> waiting = new ArrayList<Boolean>();
    private HkmcBackend tuner;
    private SxmHkmcBackend sxm;
    private Sxm.State sxmState;
    private int kind, playing, target;
    private long targetAt;
    private boolean gone;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && i.hasExtra(NEXT)) {
            final boolean next = i.getBooleanExtra(NEXT, true);
            io.execute(new Runnable() { @Override public void run() {
                final int k = kindPlaying();
                final String not = k == 0 ? "the radio isn't playing" : carSteps();
                ui.post(new Runnable() { @Override public void run() {
                    if (gone) return;
                    if (not == null) press(k, next); else Log.i(TAG, "left to the car: " + not);
                } });
            } });
        }
        ui.removeCallbacks(idle);
        ui.postDelayed(idle, IDLE_MS);
        return START_NOT_STICKY;
    }

    private final Runnable idle = new Runnable() { @Override public void run() { stopSelf(); } };

    @Override public void onDestroy() {
        gone = true;
        ui.removeCallbacksAndMessages(null);
        close();
        io.shutdown();
    }

    private int kindPlaying() {
        int m = CarMedia.currentMode(this);
        return m == CarMedia.MODE_AM ? Radio.KIND_AM : CarMedia.isRadioMode(m) ? Radio.KIND_FM : m == CarMedia.MODE_SXM ? Radio.KIND_SXM : 0;
    }

    /** Why the car itself answers this press, or null when it does nothing. */
    private String carSteps() {
        try {
            int u = Settings.System.getInt(getContentResolver(), "user_profile_driver", 0);
            if (Settings.System.getInt(getContentResolver(), "button_settings_seek" + (u == 1 ? "_dr1" : u == 2 ? "_dr2" : "_g"), 0) == 1) return "the button is set to seek";
        } catch (Throwable t) { Log.w(TAG, "button setting", t); }
        Cursor q = null;
        try {
            q = getContentResolver().query(STOCK, null, null, null, null);
            // Another region's stock radio: its favourites are kept elsewhere, and it may be stepping through them.
            if (q == null) return "no stock favourites to read";
            int f = q.getColumnIndex("frequency");
            while (q.moveToNext()) {
                try { if (Integer.parseInt(q.getString(f).trim()) > 0) return "the stock radio has favourites"; } catch (RuntimeException e) { /* an empty row */ }
            }
        } catch (Throwable t) {
            Log.w(TAG, "stock favourites unreadable", t);
            return "the stock favourites can't be read";   // two radios stepping at once would be worse
        } finally { if (q != null) q.close(); }
        return null;
    }

    private void press(int k, boolean next) {
        if (k != kind) { close(); open(k); }
        waiting.add(next);
        if (playing > 0) steps();
        else { ui.removeCallbacks(giveUp); ui.postDelayed(giveUp, WAIT_MS); }
    }

    private final Runnable giveUp = new Runnable() { @Override public void run() {
        if (waiting.isEmpty()) return;
        waiting.clear();
        Log.w(TAG, "no answer from the tuner");
    } };

    private void open(int k) {
        kind = k;
        if (k == Radio.KIND_SXM) {
            sxm = new SxmHkmcBackend(this);
            sxm.start(new Sxm.Listener() { @Override public void onSxm(Sxm.State s) {
                if (kind != Radio.KIND_SXM) return;
                sxmState = s;
                heard(s.live ? s.current : 0);
            } });
            return;
        }
        final boolean am = k == Radio.KIND_AM;
        tuner = new HkmcBackend(this, new StationArt(this));
        tuner.start(new Radio.Listener() { @Override public void onRadio(Radio.State s) {
            if (tuner != null && kind == (am ? Radio.KIND_AM : Radio.KIND_FM) && s.live && HkmcBackend.statusAm(s.band, s.frequency) == am) heard(Radio.units(s.band, s.frequency));
        } });
        tuner.follow(am, 0);   // the other band's status is not what plays
    }

    private void close() {
        if (tuner != null) tuner.stop();
        if (sxm != null) sxm.stop();
        tuner = null; sxm = null; sxmState = null;
        kind = 0; playing = 0; target = 0;
        waiting.clear();
    }

    private void heard(int station) {
        if (station <= 0) return;
        playing = station;
        steps();
    }

    private void steps() {
        while (!waiting.isEmpty()) step(waiting.remove(0));
    }

    private void step(boolean next) {
        Radio.Preset to = null;
        List<Radio.Preset> mine = new ArrayList<Radio.Preset>();
        for (Radio.Preset p : new Favorites(this).all()) if (p.kind == kind) mine.add(p);
        int[] stations = new int[mine.size()];
        for (int i = 0; i < stations.length; i++) stations[i] = mine.get(i).value;
        long now = SystemClock.uptimeMillis();
        int from = target > 0 && now - targetAt < ROW_MS ? target : playing;
        int pick = WheelPick.pick(stations, from, next);
        if (pick == 0 && kind != Radio.KIND_SXM) {
            Log.i(TAG, "no favourites in this band: seek " + (next ? "up" : "down"));
            tuner.seek(next);
            return;
        }
        if (pick == 0) {
            if (sxmState == null || (pick = Sxm.step(sxmState, next)) == 0) { Log.i(TAG, "no channel list yet"); return; }
        }
        target = pick; targetAt = now;
        if (pick == from) return;   // the only favourite plays already
        for (Radio.Preset p : mine) if (p.value == pick) to = p;
        Log.i(TAG, (next ? "next" : "previous") + ": " + from + " -> " + pick);
        if (kind == Radio.KIND_SXM) sxm.tune(pick); else tuner.selectPreset(to);
    }
}
