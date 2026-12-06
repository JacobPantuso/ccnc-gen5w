package dev.ccnc.common;

import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

/**
 * Whether the car's welcome (or goodbye) video is on screen. The car's video app (com.mobis.welcome, WelcomeService.e)
 * broadcasts WELCOME_GOODBYE_STATUS with "animation" (1 welcome, 2 goodbye) and "status" (1 playing, 0 stopped, also
 * on an error). It isn't sticky and there is nothing to ask, so ccNC Home's receiver and the start-up chooser pass
 * each one here. The video is drawn above ccNC's start-up chooser, whose countdown waits for it to end.
 */
public final class WelcomeVideo {
    private WelcomeVideo() {}

    public static final String ACTION = "com.mobis.action.WELCOME_GOODBYE_STATUS";
    /** A "playing" without a "stopped" is not trusted longer than this (the videos are about 5 to 10 s). */
    private static final long MAX_PLAY_MS = 25000;
    /** After it stops, the video's window still fades away. */
    private static final long AFTER_MS = 500;

    private static boolean playing;
    private static long changedAt;

    /** Takes a WELCOME_GOODBYE_STATUS broadcast. Returns a line for logs, or null for another intent. */
    public static synchronized String note(Intent i) {
        if (i == null || !ACTION.equals(i.getAction())) return null;
        boolean now = i.getIntExtra("status", 0) == 1;
        if (now == playing && changedAt != 0) return null;   // a repeat (the car repeats "playing"; two receivers here)
        playing = now;
        changedAt = SystemClock.uptimeMillis();
        String s = (i.getIntExtra("animation", 1) == 2 ? "goodbye" : "welcome") + " video " + (now ? "playing" : "stopped");
        Log.i("ccncStartup", s);
        return s;
    }

    /** True while a "playing" is in force (not the moment after a stop). */
    public static synchronized boolean playingNow() {
        return playing && SystemClock.uptimeMillis() - changedAt < MAX_PLAY_MS;
    }

    /** Whether this process has heard any status yet. At boot the car sends "playing" before ccNC Home starts. */
    public static synchronized boolean heard() { return changedAt != 0; }

    /** True while the video is on screen, and for a moment after it stopped. */
    public static synchronized boolean playing() {
        long since = SystemClock.uptimeMillis() - changedAt;
        return playing ? since < MAX_PLAY_MS : changedAt != 0 && since < AFTER_MS;
    }
}
