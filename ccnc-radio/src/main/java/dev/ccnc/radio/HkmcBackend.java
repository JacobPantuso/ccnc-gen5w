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

    /** HD Radio images (the stock radio's station logos), see {@link StationArt}. Arrive on the main thread. */
    private final HDRadioListener hdListener = new HDRadioListener() {
        @Override public void onHDRadioID3AlbumArtReceived(byte[] image, String logoFileName) {
            if (image == null || image.length == 0) return;
            Bitmap b;
            try { b = BitmapFactory.decodeByteArray(image, 0, image.length); } catch (Throwable t) { b = null; }
            Log.i(TAG, "hd image " + image.length + " bytes, logo=" + logoFileName + (b == null ? " (not decodable)" : ""));
            if (b == null) return;
            int kind = Radio.isAm(state.band) ? Radio.KIND_AM : Radio.KIND_FM;
            if (logoFileName != null && !logoFileName.isEmpty()) {
                int[] kv = StationArt.parseHdName(logoFileName);
                art.put(kv != null ? kv[0] : kind, kv != null ? kv[1] : Radio.units(state.band, state.frequency), b, image);
            } else {
                state.albumArt = b;
                state.albumArtUnits = Radio.units(state.band, state.frequency);
            }
            emit();
        }
    };

    HkmcBackend(Context ctx, StationArt art) { this.ctx = ctx; this.art = art; }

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
                state.feedFreq = am || v > 2000 ? Math.round(v) : Math.round(v * 100);
                state.feedName = name.trim();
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
            mgr.requestRadioStatus(Radio.FM1, true);
            mgr.requestRadioStatus(Radio.AM1, true);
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
            if (p.isAm() != Radio.isAm(state.band)) mgr.userChangeBand(p.isAm() ? Radio.AM1 : Radio.FM1);
            mgr.directTune(Radio.raw(p.isAm(), p.value, state.frequency), false);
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
