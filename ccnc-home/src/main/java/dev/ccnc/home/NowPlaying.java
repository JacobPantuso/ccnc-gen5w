package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/**
 * Follows the unit's own now-playing feed ("com.hkmc.&lt;source&gt;.widgetupdate", the same one the stock
 * home widget reads) so the Media card can show the track and its cover. A source with nothing to
 * report sends valid_media=false and placeholder text; that is treated as "no track".
 */
final class NowPlaying {

    interface Listener { void onNowPlaying(NowPlaying n); }

    private static final String[] ACTIONS = {
            "com.hkmc.audio.usb.widgetupdate", "com.hkmc.audio.btaudio.widgetupdate", "com.hkmc.radio.widgetupdate",
            "com.hkmc.radio.dab.widgetupdate", "com.hkmc.sxmradio.widgetupdate", "com.hkmc.dipoaudio.widgetupdate",
            "com.hkmc.gpmaudio.widgetupdate", "com.hkmc.audio.mymusic.widgetupdate", "com.hkmc.audio.audiocd.widgetupdate",
            "com.hkmc.audio.mp3cd.widgetupdate", "com.hkmc.audio.ipod.widgetupdate",
            "com.hkmc.melon_music.widgetupdate", "com.hkmc.genie_music.widgetupdate"};

    String action = "", title, artist;
    Bitmap art;
    boolean valid;
    /** HD Radio channel of the station playing (1 = HD1, 2 = HD2...), 0 without an HD signal. */
    int hd;
    /** Track position and length in ms from the feed (-1 unknown). */
    long position = -1, duration = -1;
    private long advancedAt, lastPos = -1;
    private boolean secs;
    private int lastPlaystate = Integer.MIN_VALUE;

    /** Playing: the position moved in the last 2 s (every source's feed updates about twice a second while playing). */
    boolean playing() {
        if (live) return valid && !soundOff;
        return valid && android.os.SystemClock.uptimeMillis() - advancedAt < 2000;
    }
    /** Radio / SiriusXM: no position to watch; playing unless the feed says the sound is off. */
    private boolean live, soundOff;

    /** True when the track comes from the connected phone (CarPlay, Android Auto or Bluetooth audio). */
    boolean fromPhone() {
        return action.contains("dipoaudio") || action.contains("gpmaudio") || action.contains("btaudio");
    }

    /** True when the track is from the car's own Melon or Genie. */
    boolean fromStreaming() { return dev.ccnc.common.CarMedia.isStreamingFeed(action); }

    private final Context ctx;
    private final Listener listener;
    private boolean on;

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { handle(i); }
    };

    NowPlaying(Context ctx, Listener l) { this.ctx = ctx.getApplicationContext(); this.listener = l; }

    void start() {
        if (on) return;
        on = true;
        IntentFilter f = new IntentFilter();
        for (String a : ACTIONS) f.addAction(a);
        try { ctx.registerReceiver(rx, f); } catch (Throwable ignored) {}
        try { ctx.sendBroadcast(new Intent("com.hkmc.request.widgetupdate")); } catch (Throwable ignored) {}
    }

    void stop() {
        if (!on) return;
        on = false;
        try { ctx.unregisterReceiver(rx); } catch (Throwable ignored) {}
    }

    private void handle(Intent i) {
        if (!dev.ccnc.common.CarMedia.isCurrentSource(ctx, i.getAction())) return;   // a source that isn't playing
        if (!i.getAction().equals(action)) { action = i.getAction(); title = null; artist = null; art = null; valid = false; logoKey = null; hd = 0; }
        live = action.contains("radio");
        if (live) { radio(i); return; }
        if (i.hasExtra("valid_media") && !i.getBooleanExtra("valid_media", true)
                || fromStreaming() && i.getIntExtra("playstate", -1) == 2) {   // a message instead of a song
            title = null; artist = null; art = null; valid = false;
        } else {
            if (i.hasExtra("valid_media")) valid = true;
            if (i.hasExtra("filename")) {
                String t = clean(i.getStringExtra("filename"));
                // A new track: its artist and cover arrive in separate updates, so drop the previous ones.
                if (t != null && !t.equals(title)) { artist = null; art = null; }
                title = t; valid = title != null;
            }
            if (i.hasExtra("artist_name")) {
                String a = i.getStringExtra("artist_name");
                // Apple appends the audio format to the artist ("Artist • Lossless").
                artist = clean(a == null ? null : a.replaceAll("\\s*[\u2022\u00B7]\\s*(Hi-Res Lossless|Lossless|Dolby Atmos|Spatial Audio)\\s*$", ""));
            }
            byte[] b = i.getByteArrayExtra("artwork_raw_image");
            if (b != null && b.length > 0) {
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    art = BitmapFactory.decodeByteArray(b, 0, b.length, o);
                } catch (Throwable ignored) {}
            }
        }
        Object pos = i.getExtras() == null ? null : i.getExtras().get("audio_current_time");
        Object tot = i.getExtras() == null ? null : i.getExtras().get("audio_total_time");
        if (tot instanceof Number) { long t = ((Number) tot).longValue(); secs = t > 0 && t < 20000; duration = secs ? t * 1000 : t; }   // some feeds send seconds
        if (pos instanceof Number) {
            long p = ((Number) pos).longValue();
            if (lastPos >= 0 && p != lastPos) advancedAt = android.os.SystemClock.uptimeMillis();
            lastPos = p; position = secs ? p * 1000 : p;
        }
        if (i.hasExtra("playstate")) {   // logged to learn the feed's values (CarPlay's are undocumented)
            int ps = i.getIntExtra("playstate", Integer.MIN_VALUE);
            if (ps != lastPlaystate) { lastPlaystate = ps; android.util.Log.i("ccncNowPlaying", action + " playstate " + ps); }
        }
        fetchArt();
        listener.onNowPlaying(this);
        // no feed arrives once paused: tell the listener again when "playing" runs out
        ui.removeCallbacks(recheck);
        ui.postDelayed(recheck, 2100);
    }

    private final Runnable recheck = new Runnable() { @Override public void run() { if (on) listener.onNowPlaying(NowPlaying.this); } };

    /**
     * Radio and SiriusXM have no track title: the station is the "title" (FM/AM: broad_name, or "FM 103.5" when the
     * station sends no name, with the frequency under it; SiriusXM: channel_name over "Channel N").
     */
    private void radio(Intent i) {
        String[] rt = dev.ccnc.common.CarMedia.radioText(i);
        String t = rt == null ? null : rt[0], a = rt == null || rt[1].isEmpty() ? null : rt[1];
        if (i.hasExtra("radio_sound_off")) soundOff = i.getBooleanExtra("radio_sound_off", false);
        if (t == null) { listener.onNowPlaying(this); return; }   // a status update with no station: keep what's shown
        if (!t.equals(title)) art = null;
        title = t; artist = a; valid = true;
        hd = i.getIntExtra("HDradio_num", 0);
        listener.onNowPlaying(this);
        ui.removeCallbacks(recheck);
        final String key = dev.ccnc.common.CarMedia.logoKey(i), shown = t;
        long nowMs = android.os.SystemClock.uptimeMillis();
        if (key != null && (!key.equals(logoKey) || (art == null && nowMs - logoTried > dev.ccnc.common.CarMedia.logoRetryMs(logoTries)))) {   // retry: ccNC Radio may get it later
            logoTries = key.equals(logoKey) ? logoTries + 1 : 1;
            logoTried = nowMs;   // the station's logo, from ccNC Radio
            logoKey = key;
            final Intent feed = new Intent(i);
            new Thread(new Runnable() { @Override public void run() {
                final Bitmap b = dev.ccnc.common.CarMedia.stationLogo(ctx, feed, 1);
                ui.post(new Runnable() { @Override public void run() {
                    if (shown.equals(title) && b != null) { art = b; listener.onNowPlaying(NowPlaying.this); }
                } });
            } }, "ccncLogo").start();
        }
    }

    private String logoKey;
    private long logoTried;
    private int logoTries;

    private String artTried;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

    /** No cover yet for this title: the one dev.ccnc.common.NowPlayingArt collected (sent while the card wasn't listening). */
    private void fetchArt() {
        if (art != null || title == null || title.equals(artTried)) return;
        artTried = title;
        final String act = action, t = title;
        new Thread(new Runnable() { @Override public void run() {
            final Bitmap b = dev.ccnc.common.NowPlayingArt.fetch(ctx, act, t, 2);
            if (b != null) ui.post(new Runnable() { @Override public void run() {
                if (art == null && t.equals(title) && act.equals(action)) { art = b; listener.onNowPlaying(NowPlaying.this); }
            } });
        } }, "ccncArt").start();
    }

    private static String clean(String s) { return s == null || s.trim().isEmpty() ? null : s.trim(); }
}
