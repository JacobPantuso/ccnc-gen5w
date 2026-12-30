package dev.ccnc.charge;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;

import dev.ccnc.common.Charge;
import dev.ccnc.common.StartupScreen;

/**
 * The charging screen on the head unit while the car is off and charging: DC, and AC if switched on. A screen only:
 * bin/chargescreen.sh (started by {@link Wake}) decides when it shows, keeps the display on and gives it back. The script says so in STATUS
 * every 2 seconds; when it says anything but "show", or nothing any more, this closes.
 *
 * Debug builds: "am start -n dev.ccnc.charge/.MainActivity --es demo '76 80 18 272 mi 168'" shows it without a car
 * (battery, limit, minutes, range, unit, kW; -1 = not known).
 */
public final class MainActivity extends Activity {
    static final String SCRIPT = "/data/nemesis/apps/ccnc.gen5w/bin/chargescreen.sh", STATUS = "/data/ccnc/charge/status";
    /** Silent for this long, the script is gone. */
    private static final int STALE_S = 20;

    private final Handler ui = new Handler();
    private ChargeView view;
    /** Over the start-up profile screen while that waits for the car, above every app. */
    private Cover cover;
    private Car car;
    private String boot, demo;
    private boolean shown, closing;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) demo = getIntent().getStringExtra("demo");
        boot = line("/proc/sys/kernel/random/boot_id");
        car = new Car(this);
        view = new ChargeView(this);
        setContentView(view);
        cover = new Cover(this, new Runnable() { @Override public void run() { hide(); } });
    }

    @Override protected void onNewIntent(android.content.Intent i) { super.onNewIntent(i); if (demo != null) demo = i.getStringExtra("demo"); }

    @Override protected void onResume() { super.onResume(); shown = true; view.run(true); ui.removeCallbacks(tick); tick.run(); }
    @Override protected void onPause() { shown = false; view.run(false); cover.hide("not in front"); ui.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { cover.end(); super.onDestroy(); }

    private final Runnable tick = new Runnable() { @Override public void run() {
        new Thread(new Runnable() { @Override public void run() {
            final int say = demo != null ? SHOW : status();
            final Charge c = demo != null ? demo() : say == SHOW ? car.read() : null;
            final boolean waiting = say == SHOW && StartupScreen.pending();
            ui.post(new Runnable() { @Override public void run() {
                if (!shown || closing) return;
                if (say != SHOW) { close(say == GONE); return; }
                if (c != null) view.set(c);
                if (!waiting) cover.hide("the profile screen is gone"); else if (c != null) cover.show(c);
                view.run(!cover.shown());   // one of the two moves
                ui.removeCallbacks(tick);   // one from before a short pause may still be coming
                ui.postDelayed(tick, 2000);
            } });
        } }, "ccnc-charge").start();
    } };

    private static final int SHOW = 0, OVER = 1, GONE = 2;

    private int status() {
        String l = line(STATUS);
        String[] f = l == null ? new String[0] : l.split(" ");
        if (f.length < 3 || !f[0].equals(boot)) return OVER;
        if (!f[2].equals("show")) return OVER;
        try { return SystemClock.elapsedRealtime() / 1000 - Long.parseLong(f[1]) > STALE_S ? GONE : SHOW; }
        catch (NumberFormatException e) { return OVER; }
    }

    /** gone: the script was killed while the screen was on. "release" gives the car its display back in its place. */
    private void close(boolean gone) {
        closing = true;
        cover.hide("over");
        if (gone) Wake.script("release", null);
        finish();
    }

    /** A tap turns the screen off until the next charge, for whoever stays in the car. */
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) hide();
        return true;
    }

    @Override public void onBackPressed() { hide(); }

    private void hide() {
        if (demo != null) { finish(); return; }
        try {
            File t = new File(getFilesDir(), "cmd.tmp");
            FileWriter w = new FileWriter(t);
            w.write("hide\n");
            w.close();
            t.renameTo(new File(getFilesDir(), "cmd"));
        } catch (java.io.IOException ignored) { }
    }

    private Charge demo() {
        Charge c = new Charge();
        String[] f = demo.split(" ");
        c.soc = Integer.parseInt(f[0]); c.limit = Integer.parseInt(f[1]); c.minutes = Integer.parseInt(f[2]);
        c.range = Integer.parseInt(f[3]); c.miles = f[4].equals("mi"); c.kw = Float.parseFloat(f[5]);
        return c;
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
}
