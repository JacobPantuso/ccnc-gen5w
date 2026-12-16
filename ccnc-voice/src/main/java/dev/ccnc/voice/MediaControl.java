package dev.ccnc.voice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import dev.ccnc.common.CarMedia;
import dev.ccnc.common.NowPlayingArt;

/**
 * Play, pause, next and previous on whatever the car is playing, the car's own way, as ccNC Media does
 * (dev.ccnc.common.CarMedia): next / previous are the panel's SEEK keys through the mode manager (every source, CarPlay
 * included); play / pause is CarPlay's own remote service or Bluetooth's AVRCP, a toggle, so Voice first looks whether
 * the music is playing: the car's now-playing feed ("com.hkmc.<source>.widgetupdate") moves its position about twice a
 * second while it plays and stops once paused. Other sources get Android media keys. Started with Voice's process.
 */
final class MediaControl {
    private static final int MODE_CARPLAY = 0x73;
    private static long movedAt;          // uptime the current source's position last moved
    private static long lastPos = -1;
    private static String lastAction;
    private static boolean started;
    private static Boolean atOpen;        // playing when Voice opened: its own channel may pause some sources after

    /** Follows the car's now-playing feed from now on (once per process). */
    static synchronized void start(Context c) {
        if (started) return;
        started = true;
        IntentFilter f = new IntentFilter();
        for (String a : NowPlayingArt.ACTIONS) f.addAction(a);
        try {
            c.getApplicationContext().registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) { feed(i); }
            }, f);
        } catch (Throwable t) { Log.w(Brain.TAG, "now playing feed", t); }
    }

    private static synchronized void feed(Intent i) {
        Object pos = i.getExtras() == null ? null : i.getExtras().get("audio_current_time");
        if (!(pos instanceof Number)) return;
        long p = ((Number) pos).longValue();
        if (!i.getAction().equals(lastAction)) { lastAction = i.getAction(); lastPos = -1; }
        if (lastPos >= 0 && p != lastPos) movedAt = SystemClock.uptimeMillis();
        lastPos = p;
    }

    /** Voice is opening: remembers whether the music is playing before Voice's sound changes anything. */
    static synchronized void opened() { atOpen = playing(); }

    /** True: playing; false: paused or stopped; null: can't tell (radio, or no feed seen). */
    static synchronized Boolean playing() {
        if (lastAction == null) return null;
        return SystemClock.uptimeMillis() - movedAt < 2000;
    }

    /** media.play / media.pause / media.next / media.previous. Null when done (the music answers for itself). */
    static String run(Context c, String intent) {
        boolean next = intent.equals("media.next"), previous = intent.equals("media.previous");
        if (next || previous) {
            if (CarMedia.seek(c, next)) return null;
            return key(c, next ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        }
        boolean play = intent.equals("media.play");
        Boolean now;
        synchronized (MediaControl.class) { now = atOpen != null ? atOpen : playing(); }
        int mode = CarMedia.currentMode(c);
        Log.i(Brain.TAG, "media: " + intent + ", mode 0x" + Integer.toHexString(mode) + ", playing " + now);
        boolean toggle = mode == MODE_CARPLAY || mode == CarMedia.MODE_BLUETOOTH;
        if (toggle && now != null && now == play) return null;   // already as asked: a toggle would undo it
        if (mode == MODE_CARPLAY && CarMedia.carPlayPlayPause(c)) return null;
        if (mode == CarMedia.MODE_BLUETOOTH && CarMedia.btPlayPause(c)) return null;
        return key(c, play ? KeyEvent.KEYCODE_MEDIA_PLAY : KeyEvent.KEYCODE_MEDIA_PAUSE);
    }

    private static String key(Context c, int code) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
            return null;
        } catch (Throwable t) {
            Log.w(Brain.TAG, "media key", t);
            return "That didn't work.";
        }
    }
}
