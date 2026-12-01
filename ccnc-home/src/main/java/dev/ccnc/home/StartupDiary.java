package dev.ccnc.home;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * A diary of ccNC's start-up decisions, kept on the car (files/startup.log in Home's data, the last ~800 lines, so
 * several starts), because the car's own log has rolled over long before anyone can read it. Each line: wall time,
 * seconds since the head unit started, what happened, and the start-up screen's state as the car reports it
 * (sys.boot.show_screen / enabled_screen / confirm_screen: s/e/c = 1 or 0). Export Logs adds it as
 * startup-diary.txt. Also written to logcat (tag ccncStartup).
 */
final class StartupDiary {
    private StartupDiary() {}

    private static final int MAX_BYTES = 96 * 1024;
    private static final SimpleDateFormat TIME = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static File file;
    private static String lastState = "";

    static synchronized void note(Context c, String what) {
        String line = TIME.format(new Date()) + " up=" + String.format(Locale.US, "%.1f", SystemClock.elapsedRealtime() / 1000.0)
                + " [" + state() + "] " + what;
        Log.i(StartupProfile.TAG, "diary: " + what);
        try {
            if (file == null) file = new File(c.getApplicationContext().getFilesDir(), "startup.log");
            if (file.length() > MAX_BYTES) trim();
            FileWriter w = new FileWriter(file, true);
            w.write(line + "\n");
            w.close();
        } catch (Throwable t) { Log.w(StartupProfile.TAG, "diary not written", t); }
    }

    /** Notes the start-up screen's state when it changed since the last call (for the watch loops). */
    static void track(Context c, String where) {
        String s = state();
        synchronized (StartupDiary.class) {
            if (s.equals(lastState)) return;
            lastState = s;
        }
        note(c, "screen state changed (" + where + ")");
    }

    static String state() {
        return "s" + b("sys.boot.show_screen") + " e" + b("sys.boot.enabled_screen") + " c" + b("sys.boot.confirm_screen");
    }

    private static String b(String key) { return "true".equals(StartupProfile.prop(key)) ? "1" : "0"; }

    /** Keeps the newer half. */
    private static void trim() throws Exception {
        RandomAccessFile f = new RandomAccessFile(file, "r");
        long start = f.length() / 2;
        f.seek(start);
        f.readLine();   // to the next whole line
        byte[] rest = new byte[(int) (f.length() - f.getFilePointer())];
        f.readFully(rest);
        f.close();
        java.io.FileOutputStream o = new java.io.FileOutputStream(file, false);
        o.write(rest);
        o.close();
    }
}
