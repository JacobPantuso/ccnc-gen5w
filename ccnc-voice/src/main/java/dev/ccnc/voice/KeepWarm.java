package dev.ccnc.voice;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

/**
 * Keeps Voice's process, and so its loaded speech models (Vosk and the voice: seconds to load on the unit), alive after
 * its screen closes, so the next open listens at once. Without it, a closed Voice is an empty process, the first one
 * Android 4.4 ends. Not restarted if the system ends it (the models load again on the next open).
 *
 * Started by the unit starting up too (Boot): then, once the unit has settled (Home, CarPlay, the media), it loads the
 * models itself at background priority, so even the first press after starting the car listens at once.
 */
public final class KeepWarm extends Service {
    static final String WARM = "dev.ccnc.voice.WARM";
    /** Opens Voice's window (or, from the wheel button while it's open, closes it): ccNC Home's VoiceKey, VoiceActivity. */
    static final String OPEN = "dev.ccnc.voice.OPEN";
    private static final long AFTER_BOOT_MS = 45000;
    private static boolean warmed;   // once per process

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && OPEN.equals(i.getAction())) VoiceOverlay.open(this, i);
        else if (i != null && WARM.equals(i.getAction()) && !warmed) {
            warmed = true;
            main.postDelayed(new Runnable() { @Override public void run() { warm(); } }, AFTER_BOOT_MS);
        }
        return START_NOT_STICKY;
    }

    private void warm() {
        final long t0 = android.os.SystemClock.uptimeMillis();
        Log.i(Brain.TAG, "getting ready in the background");
        try {
            String lang = VoiceFiles.lang(this);   // the unit's language, when its pack is installed
            if (Brain.get(this, lang) == null) lang = VoiceFiles.EN;
            MediaControl.start(this);   // the now-playing feed, so "pause" knows whether it's playing
            Windows.watch(this);        // the windows' positions, for "are my windows closed?"
            final Speaker speaker = new Speaker(this, lang);   // the reply bank loads on the voice's own thread
            Hearing h = new Hearing(this);
            h.lang = lang;
            h.prepare(new Runnable() { @Override public void run() {
                // as on screen: the voice's model only after recognition, on its own low-priority thread
                speaker.warm();
                Log.i(Brain.TAG, "speech recognition ready in the background after " + (android.os.SystemClock.uptimeMillis() - t0) + " ms");
            } });
        } catch (Throwable t) {
            Log.w(Brain.TAG, "getting ready in the background failed", t);
        }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    /** The unit has started: Voice gets ready in the background. */
    public static final class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
            try { c.startService(new Intent(c, KeepWarm.class).setAction(WARM)); } catch (Throwable t) { Log.w(Brain.TAG, "keep warm", t); }
        }
    }
}
