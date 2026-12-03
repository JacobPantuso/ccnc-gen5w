package dev.ccnc.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.io.File;

import dev.ccnc.common.Notice;
import dev.ccnc.common.SystemChanges;

/**
 * Tells the owner about the navigation's ccNC look while bin/navimap.sh builds it (after an install or a map update): a
 * popup that it has started, at least 5 s after the home screen opened, and one when it's done. It only reads the service's
 * record. A finish while Home wasn't running is told at the next start. {@link #next} is tested off the car.
 */
final class NaviMigration {
    private static final String TAG = "ccncNaviM", REC = "navimap", KEY = "navi_migration";
    private static final long FIRST_MS = 5000, EVERY_MS = 5000, GIVE_UP_MS = 45 * 60 * 1000;
    private static boolean started;

    /** What was told last: "" (nothing), "started". */
    static final String NONE = "", STARTED = "started";
    static final String TEXT_START = "Navigation is migrating to ccNC. You'll be notified when it's done.";
    static final String TEXT_DONE = "Navigation is ready. Restart the head unit to finish.";
    static final String TEXT_FAILED = "Navigation couldn't be migrated. It keeps its stock look.";

    /** {text to show or null, what to remember, "stop" when there is nothing more to wait for} */
    static String[] next(String record, String told) {
        if (record.equals("building")) return told.equals(STARTED) ? new String[]{null, STARTED, null} : new String[]{TEXT_START, STARTED, null};
        if (told.equals(STARTED)) {
            if (record.equals("ready") || record.equals("late")) return new String[]{TEXT_DONE, NONE, "stop"};
            if (record.equals("error") || record.equals("unsupported") || record.equals("crashed")) return new String[]{TEXT_FAILED, NONE, "stop"};
            if (record.equals("active") || record.equals("off")) return new String[]{null, NONE, "stop"};   // restarted or switched off since
            return new String[]{null, STARTED, null};
        }
        // Not told about a build: it may start yet, unless the skin is on or off for good.
        return new String[]{null, NONE, record.equals("active") || record.equals("off") || record.equals("crashed") ? "stop" : null};
    }

    /** From the home screen, once per process. */
    static void start(Context c) {
        if (started) return;
        started = true;
        final Context app = c.getApplicationContext();
        HandlerThread t = new HandlerThread("ccncNaviM");
        t.start();
        final Handler h = new Handler(t.getLooper());
        final long end = android.os.SystemClock.elapsedRealtime() + GIVE_UP_MS;
        h.postDelayed(new Runnable() { @Override public void run() {
            try {
                SharedPreferences p = app.getSharedPreferences("navi", Context.MODE_PRIVATE);
                String told = p.getString(KEY, NONE);
                String[] n = next(SystemChanges.record(REC), told);
                if (!n[1].equals(told)) p.edit().putString(KEY, n[1]).commit();
                if (n[0] != null) { Notice.show(app, n[0], Notice.MAP); Log.i(TAG, n[0]); }
                if (n[2] != null) { h.getLooper().quit(); return; }
            } catch (Throwable e) { Log.w(TAG, "check", e); }
            if (android.os.SystemClock.elapsedRealtime() < end) h.postDelayed(this, EVERY_MS); else h.getLooper().quit();
        } }, FIRST_MS);
    }
}
