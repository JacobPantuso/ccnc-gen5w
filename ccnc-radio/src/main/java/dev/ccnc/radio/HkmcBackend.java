package dev.ccnc.radio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.hkmc.media.HDRadioListener;
import com.hkmc.media.HDRadioManager;
import com.hkmc.media.MicomRadioListener;
import com.hkmc.media.MicomRadioManager;
import com.hkmc.media.MicomRadioStatus;

/**
 * The unit's tuner, through the same framework class the stock radio app uses
 * ({@code com.hkmc.media.MicomRadioManager}, in the bootclasspath: the classes here are
 * compile-time stubs and aren't packaged). Only loaded when that class exists.
 *
 * Favourites don't go through the tuner: its preset slots are dead on this unit (see {@link Favorites}).
 */
final class HkmcBackend implements Radio.Backend {
    static final String TAG = "ccncRadio";

    private final Context ctx;
    private final StationArt art;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Radio.State state = new Radio.State();
    private MicomRadioManager mgr;
    private HDRadioManager hd;
    private Radio.Listener out;

    private final MicomRadioListener listener = new MicomRadioListener() {
        @Override public void onMicomRadioStatusChanged(MicomRadioStatus s) {
            // Both bands' status is asked for at start. On some firmwares (a Korean Grandeur IG, 260902) the band
            // not playing answers too (band 0, 531 kHz: the bottom of the AM dial) and, arriving last, replaced the
            // FM station on screen with "53.1" (#16). Once the car's own feed says which band plays, the other
            // band's status is ignored.
            boolean am = statusAm(s.mBand, s.mFrequency);
            // The band the car just switched to (the driver's key, ccNC's own band change, the mode service) wins over
            // the feed for a moment: the feed and the other band's status lag behind it (a 2023 EV6 kept AM 530 on
            // screen, then FM couldn't be picked, because a stale FM feed hid every AM status).
            Boolean want = wanted();
            if (want != null && am != want) {
                Log.i(TAG, "status band=" + s.mBand + " freq=" + s.mFrequency + " ignored: " + (want ? "AM" : "FM") + " was picked");
                return;
            }
            if (want == null && feedAm != null && am != feedAm) {
                Log.i(TAG, "status band=" + s.mBand + " freq=" + s.mFrequency + " ignored: " + (feedAm ? "AM" : "FM") + " is playing");
                return;
            }
            if (!Radio.isAm(s.mBand) && am) s.mBand = Radio.AM1;   // an AM status with a band id this code didn't know
            tunerAm = am;
            if (s.mFrequency > 0) { if (am) lastAm = s.mFrequency; else lastFm = s.mFrequency; }
            boolean moved = s.mFrequency != state.frequency || s.mBand != state.band;
            state.live = true;
            state.band = s.mBand;
            state.frequency = s.mFrequency;
            state.preset = s.mPresetNumber;
            state.signal = s.mSignalStrength;
            if (s.mSignalStrength > 0) state.signalSeen = true;
            state.stereo = s.mIsStereo;
            state.af = s.mIsAFOn;
            state.step50 = s.mIsFMStep50KHz;
            if (moved) { state.albumArt = null; state.station = ""; state.text = ""; }
            Log.i(TAG, "status band=" + s.mBand + " freq=" + s.mFrequency + " preset=" + s.mPresetNumber + " sig=" + s.mSignalStrength);
            emit();
        }

        @Override public void onMicomRadioPSChanged(int a, String ps) {
            state.station = ps == null ? "" : ps.trim();
            emit();
        }

        @Override public void onMicomRadioTextChanged(int a, String rt) {
            state.text = rt == null ? "" : rt.trim();
            emit();
        }
    };

    private static final java.util.concurrent.ExecutorService IMAGES = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** HD Radio images (the stock radio's station logos), see {@link StationArt}. Arrive on the main thread. */
    private final HDRadioListener hdListener = new HDRadioListener() {
        @Override public void onHDRadioID3AlbumArtReceived(final byte[] image, final String logoFileName) {
            if (image == null || image.length == 0) return;
            final int band = state.band, freq = state.frequency;   // the station it came with
            IMAGES.execute(new Runnable() { @Override public void run() { hdImage(image, logoFileName, band, freq); } });
        }

        /** On the worker, one after the other: decoding and keeping the file would hold up the screen. */
        private void hdImage(byte[] image, String logoFileName, int band, int freq) {
            final Bitmap b;
            Bitmap d;
            try { d = BitmapFactory.decodeByteArray(image, 0, image.length); } catch (Throwable t) { d = null; }
            b = d;
            Log.i(TAG, "hd image " + image.length + " bytes, logo=" + logoFileName + (b == null ? " (not decodable)" : ""));
            if (b == null) return;
            int kind = Radio.isAm(band) ? Radio.KIND_AM : Radio.KIND_FM;
            if (logoFileName != null && !logoFileName.isEmpty()) {
                int[] kv = StationArt.parseHdName(logoFileName);
                art.put(kv != null ? kv[0] : kind, kv != null ? kv[1] : Radio.units(band, freq), b, image);
                emit();
            } else {
                final int units = Radio.units(band, freq);
                ui.post(new Runnable() { @Override public void run() {
                    if (units != Radio.units(state.band, state.frequency)) return;   // another station by now
                    state.albumArt = b;
                    state.albumArtUnits = units;
                    emit();
                } });
            }
        }
    };

    HkmcBackend(Context ctx, StationArt art) { this.ctx = ctx; this.art = art; }

    /** AM or FM as the car's own now-playing feed last said; null until it has (and again after stop). */
    private volatile Boolean feedAm;
    /** The band {@link #follow} was told plays, until {@link #wantUntil} (uptime). */
    private volatile boolean wantAm;
    private volatile long wantUntil;
    /** The last frequency each band reported, shown at once on a switch until the tuner's status arrives. */
    private volatile int lastAm, lastFm;
    /** The band of the last tuner status accepted: the band the tuner is on, for a preset's band change. */
    private volatile boolean tunerAm;

    private Boolean wanted() { return android.os.SystemClock.uptimeMillis() < wantUntil ? Boolean.valueOf(wantAm) : null; }

    @Override public void follow(final boolean am, long holdMs) {
        long until = android.os.SystemClock.uptimeMillis() + Math.max(0, holdMs);
        boolean longer = am != wantAm || until > wantUntil;        // a shorter hold doesn't cut a key's hold short
        wantAm = am;
        if (longer) wantUntil = until;
        ui.post(new Runnable() { @Override public void run() {
            if (out != null) feedAm = am;   // after stop(), the next start waits for a fresh feed
            if (statusAm(state.band, state.frequency) != am) {
                state.band = am ? Radio.AM1 : Radio.FM1;
                int f = am ? lastAm : lastFm;
                state.frequency = f;
                state.preset = 0; state.signal = 0; state.signalSeen = false;
                state.albumArt = null; state.station = ""; state.text = "";
                Log.i(TAG, "follow " + (am ? "AM" : "FM") + (f > 0 ? " " + f : ""));
                emit();
            }
            if (mgr != null) try { mgr.requestRadioStatus(am ? Radio.AM1 : Radio.FM1, true); } catch (Throwable ignored) { }
        } });
    }

    /**
     * Whether a status is the AM tuner's: by its band id where that's one of the known ones, else by the frequency
     * (FM is reported in 0.1 / 0.01 / 0.001 MHz, so 7000 and up is FM; an unknown band id with 520..1710 is AM).
     */
    static boolean statusAm(int band, int freq) {
        if (Radio.isAm(band)) return true;
        if (band == Radio.FM1 || band == Radio.FM2 || band == Radio.KIND_FM) return false;
        return freq >= 520 && freq <= 1710;
    }

    /** The car's own now-playing feed: the station name when the tuner sends no RDS name (this unit often doesn't). */
    private final android.content.BroadcastReceiver feed = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, android.content.Intent i) {
            String name = i.getStringExtra("broad_name"), mode = i.getStringExtra("radio_mode");
            // frq_total: a String on some builds, an int (RadioAppService.updateLauncherWidget) on others.
            Object f = i.getExtras() == null ? null : i.getExtras().get("frq_total");
            if (name == null || f == null) return;
            try {
                float v = Float.parseFloat(String.valueOf(f).trim());
                boolean am = mode != null && mode.toUpperCase(java.util.Locale.US).startsWith("AM");
                Boolean want = wanted();
                if (mode != null && want != null && am != want) return;   // the band before the switch: stale
                // A feed of the other band than the mode service plays is stale too (it can keep coming after a switch).
                if (mode != null && (feedAm == null || am != feedAm)) {
                    int m = dev.ccnc.common.CarMedia.currentMode(ctx);
                    if (dev.ccnc.common.CarMedia.isRadioMode(m) && (m == dev.ccnc.common.CarMedia.MODE_AM) != am) return;
                }
                state.feedFreq = am || v > 2000 ? Math.round(v) : Math.round(v * 100);
                state.feedName = name.trim();
                if (mode != null) {
                    Boolean was = feedAm;
                    feedAm = am;
                    // The screen still shows the other band's status: ask for the one playing.
                    if (mgr != null && state.live && statusAm(state.band, state.frequency) != am) {
                        try { mgr.requestRadioStatus(am ? Radio.AM1 : Radio.FM1, true); } catch (Throwable ignored) { }
                    }
                    if (was == null || was != am) Log.i(TAG, "feed: " + (am ? "AM" : "FM") + " is playing");
                }
                emit();
            } catch (NumberFormatException ignored) { }
        }
    };

    @Override public void start(Radio.Listener l) {
        out = l;
        try {
            mgr = new MicomRadioManager(ctx);
            mgr.addListener(listener);
            try { ctx.registerReceiver(feed, new android.content.IntentFilter("com.hkmc.radio.widgetupdate")); } catch (Throwable ignored) { }
            // AM first: where both bands answer, FM (what most people listen to) is the last word until the feed
            // says which band is playing.
            mgr.requestRadioStatus(Radio.AM1, true);
            mgr.requestRadioStatus(Radio.FM1, true);
        } catch (Throwable t) {
            Log.w(TAG, "tuner service unavailable", t);
            state.error = "The radio service didn't accept this app. Use the stock Radio.";
            mgr = null;
        }
        try {
            hd = new HDRadioManager(ctx);
            hd.addListener(hdListener);
            hd.requestHDAlbumArt();
        } catch (Throwable t) { Log.i(TAG, "no HD Radio images: " + t); hd = null; }
        emit();
    }

    @Override public void stop() {
        feedAm = null;      // the car may play another band by the next start: wait for a fresh feed
        if (mgr != null) {
            try { mgr.removeListener(listener); } catch (Throwable ignored) {}
            try { ctx.unregisterReceiver(feed); } catch (Throwable ignored) {}
            mgr = null;
        }
        if (hd != null) {
            try { hd.removeListener(hdListener); } catch (Throwable ignored) {}
            hd = null;
        }
        out = null;
    }

    @Override public void seek(boolean up) {
        if (mgr == null) return;
        try { if (up) mgr.seekUp(); else mgr.seekDown(); } catch (Throwable t) { Log.w(TAG, "seek failed", t); }
    }

    @Override public void band(int band) {
        if (mgr == null) return;
        try { mgr.userChangeBand(band); mgr.requestRadioStatus(band, true); } catch (Throwable t) { Log.w(TAG, "band failed", t); }
    }

    @Override public void selectPreset(Radio.Preset p) {
        if (mgr == null || p == null || p.isSxm()) return;
        try {
            // The tuner's own band (the last status taken), not the band just asked for: a mode change alone may
            // leave the tuner on the other band.
            boolean nowAm = state.live ? tunerAm : Radio.isAm(state.band);
            if (p.isAm() != nowAm || wanted() != null) mgr.userChangeBand(p.isAm() ? Radio.AM1 : Radio.FM1);
            // The FM unit as the tuner last reported FM (an AM status on screen says nothing about it).
            int sample = p.isAm() ? 0 : lastFm > 0 ? lastFm : nowAm ? 0 : state.frequency;
            mgr.directTune(Radio.raw(p.isAm(), p.value, sample), false);
        } catch (Throwable t) { Log.w(TAG, "preset failed", t); }
    }

    @Override public void tune(int raw) {
        if (mgr == null) return;
        try { mgr.directTune(raw, state.step50); } catch (Throwable t) { Log.w(TAG, "tune failed", t); }
    }

    @Override public boolean isDemo() { return false; }

    private void emit() {
        ui.post(new Runnable() { @Override public void run() { if (out != null) out.onRadio(state); } });
    }
}
