package dev.ccnc.dog;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;

import dev.ccnc.common.DevMenu;
import dev.ccnc.common.Notice;

/**
 * Dog Mode: the climate stays on while the car is off and locked (EVs). Screens only: Start runs bin/dogmode.sh as root,
 * which does everything and says in STATUS which screen to show.
 *
 * Debug builds: "am start -n dev.ccnc.dog/.MainActivity --es screen 'run 700 19'" shows one screen without a car.
 */
public final class MainActivity extends Activity {
    static final String SCRIPT = "/data/nemesis/apps/ccnc.gen5w/bin/dogmode.sh", STATUS = "/data/ccnc/dog/status";
    /** The script writes about once a second. Silent for this long, it's gone. */
    private static final int STALE_S = 30;

    private DogView view;
    private SharedPreferences prefs;
    private String boot;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        prefs = getSharedPreferences("dog", MODE_PRIVATE);
        boot = line("/proc/sys/kernel/random/boot_id");
        boolean debug = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        view = new DogView(this, debug ? getIntent().getStringExtra("screen") : null);
        setContentView(view);
    }

    @Override protected void onResume() { super.onResume(); view.show(true); }
    @Override protected void onPause() { view.show(false); super.onPause(); }

    @Override public void onBackPressed() { view.back(); }

    /** The script's last word: {screen, arguments}, or null when there's nothing to show but the Start screen. */
    String[] status(Car car) {
        String l = line(STATUS);
        String[] f = l == null ? new String[0] : l.split(" ", 4);
        if (f.length < 3 || !f[0].equals(boot)) return null;
        String screen = f[2], arg = f.length > 3 ? f[3] : "";
        long at;
        try { at = Long.parseLong(f[1]); } catch (NumberFormatException e) { return null; }
        if (screen.equals("over") || screen.equals("failed") || screen.equals("stuck")) {
            // "Welcome back!" is only for the moment the owner is back.
            boolean old = arg.startsWith("back") && screen.equals("over") && uptime() - at > 90;
            return old || l.equals(prefs.getString("seen", null)) ? null : new String[]{screen, arg};
        }
        if (uptime() - at <= STALE_S) return new String[]{screen, arg};
        // The script is gone. With the car on again there's nothing left to warn about.
        if (screen.equals("leave") || screen.equals("locking") || car.ready()) return null;
        return new String[]{"lost", ""};
    }

    /** The end screen was closed: the next time the app opens on Start. */
    void seen() { prefs.edit().putString("seen", line(STATUS)).commit(); }

    void begin(final int code, final Runnable failed) {
        new File(getFilesDir(), "cmd").delete();
        final String cmd = "sh " + SCRIPT + " " + code + " " + (14 + code / 2) + (code % 2 == 0 ? ".0" : ".5");
        new Thread(new Runnable() { @Override public void run() {
            // In the background with nothing attached: it goes on when this app or the NEMESIS command ends.
            final String r = DevMenu.rootOnce("[ -f " + SCRIPT + " ] || exit 1; " + cmd + " </dev/null >/dev/null 2>&1 &", 10000);
            if (!r.startsWith("No NEMESIS root")) return;
            runOnUiThread(new Runnable() { @Override public void run() { failed.run(); } });
        } }, "ccnc-dog-start").start();
    }

    void couldNotStart() { Notice.warn(this, "Dog Mode couldn’t start. Try again."); }

    void cancel() {
        try {
            File t = new File(getFilesDir(), "cmd.tmp");
            FileWriter w = new FileWriter(t);
            w.write("cancel\n");
            w.close();
            t.renameTo(new File(getFilesDir(), "cmd"));
        } catch (java.io.IOException ignored) { }
    }

    static String line(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"));
            return r.readLine();
        } catch (java.io.IOException e) {
            return null;
        } finally {
            if (r != null) try { r.close(); } catch (java.io.IOException ignored) { }
        }
    }

    static long uptime() { return android.os.SystemClock.elapsedRealtime() / 1000; }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("dog", MODE_PRIVATE); }
}
