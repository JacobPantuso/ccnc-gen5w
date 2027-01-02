package dev.ccnc.ev;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/** ccNC-style EV overview: battery, range, charging and trip data from the unit's HEV service, and the charging schedules. */
public final class MainActivity extends Activity implements EvView.Actions {

    private static final String STOCK = "com.hkmc.daudio.app.ev3/.MainActivity";

    private EvData data;
    private ChargeSession session;
    private boolean front;
    private EvView view;
    private final Handler handler = new Handler();
    private boolean demo;
    private EvData.Snapshot last = new EvData.Snapshot();
    /** Schedules sent to the car and shown at once, until the car's own answer has been read back (demo: kept). */
    private int[] wantDepart, wantOffPeak;
    /** The latest change to the departures (0) and to the off-peak hours (1): an older one's check stands down. */
    private final int[] sent = new int[2];
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            EvData.Snapshot s;
            if (demo) s = EvData.demo(getIntent().getBooleanExtra("charging", false), getIntent().getBooleanExtra("dc", false));
            else {
                s = data.snapshot();
                session.update(s);
                if (s.fast > 0) {
                    log();
                    // Measured all along by ccnc-charge, also while another app was open.
                    if (log != null && logKw > 0) s.chargeKw = logKw;
                } else log = null;
            }
            if (wantDepart != null) s.depart = wantDepart;
            if (wantOffPeak != null) s.offPeak = wantOffPeak;
            last = s;
            view.setSnapshot(s, demo && s.fast > 0 ? EvData.demoLog() : log);
            handler.postDelayed(this, 3000);
        }
    };

    /** The DC charge as ccnc-charge recorded it, null while there's none. Asked for off the UI thread: its app may have to start. */
    private dev.ccnc.common.ChargeLog log;
    private float logKw;
    private boolean asking;

    private void log() {
        if (asking) return;
        asking = true;
        new Thread(new Runnable() { @Override public void run() {
            Bundle b = null;
            try { b = getContentResolver().call(android.net.Uri.parse("content://" + dev.ccnc.common.ChargeLog.AUTHORITY), dev.ccnc.common.ChargeLog.CALL, null, null); }
            catch (Throwable t) { android.util.Log.w(EvData.TAG, "charge log: " + t); }
            final dev.ccnc.common.ChargeLog l = b == null ? null : dev.ccnc.common.ChargeLog.read(b.getString("log"));
            final float kw = b == null ? 0 : b.getFloat("kw");
            handler.post(new Runnable() { @Override public void run() { asking = false; log = l; logKw = kw; } });
        } }, "ccnc-ev-log").start();
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        dev.ccnc.common.Themes.apply(this); // shared ccNC theme
        data = new EvData(this);
        session = new ChargeSession(this);
        // Preview without a car (emulator, screenshots): am start ... --ez demo true [--ez charging true [--ez dc true]].
        // Never on a car with the HEV service.
        demo = !data.available() && getIntent().getBooleanExtra("demo", false);

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        content.addView(topBar());
        view = new EvView(this, this);
        content.addView(view, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    /** Opened again from the launcher (singleTask): start over on Charging Now while charging. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (!data.available()) demo = i.getBooleanExtra("demo", false);
        view.reopened();
    }

    @Override protected void onResume() { super.onResume(); front = true; view.resumed(); handler.post(poll); }

    @Override protected void onPause() { front = false; handler.removeCallbacks(poll); super.onPause(); }

    @Override public void editSchedule(final int row) {
        final boolean off = row == 3;
        int[] now = off ? last.offPeak : last.depart;
        if (now == null) return;
        if (!ready()) return;   // before the driver sets everything, not only when it's sent
        ScheduleEditor.Save save = new ScheduleEditor.Save() { @Override public void save(int[] v) { send(off, v); } };
        if (off) ScheduleEditor.offPeak(this, now, save); else if (row == 2) ScheduleEditor.climate(this, now, save); else ScheduleEditor.departure(this, now, row, save);
    }

    /**
     * Shown at once, then checked: the car is asked for the schedules again, and what it reports is what it kept.
     */
    private void send(final boolean off, final int[] v) {
        if (!demo) {
            if (!ready()) return;
            if (!(off ? data.writeOffPeak(v) : data.writeDepart(v))) { dev.ccnc.common.Notice.warn(this, "Couldn't change the schedule."); return; }
        }
        if (off) wantOffPeak = v; else wantDepart = v;
        refresh();
        if (demo) return;
        final int which = off ? 1 : 0, n = ++sent[which];
        handler.postDelayed(new Runnable() { @Override public void run() { if (n == sent[which]) data.requestSchedule(); } }, 1500);
        handler.postDelayed(new Runnable() { @Override public void run() {
            if (n != sent[which]) return;
            if (off) wantOffPeak = null; else wantDepart = null;
            EvData.Snapshot s = data.snapshot();
            boolean kept = off ? sameOffPeak(v, s.offPeak) : sameDepart(v, s.depart);
            android.util.Log.i(EvData.TAG, "schedule " + (off ? "off-peak " : "departures ") + (kept ? "kept by the car" : "not kept"));
            if (!kept) dev.ccnc.common.Notice.warn(MainActivity.this, "The car didn't accept the new schedule.");
            if (front) refresh();
        } }, 4500);
    }

    private boolean ready() {
        if (Boolean.FALSE.equals(dev.ccnc.common.Gear.inP(this))) { dev.ccnc.common.Notice.warn(this, "Shift to P to change schedules."); return false; }
        if (demo || data.takesSchedule()) return true;
        dev.ccnc.common.Notice.warn(this, "The car isn't ready. Turn it on and try again.");
        return false;
    }

    private void refresh() { handler.removeCallbacks(poll); handler.post(poll); }

    /** Equal where it counts: a departure or climate that's off may come back with other values in it. */
    static boolean sameDepart(int[] a, int[] b) {
        if (b == null || b.length != 28) return false;
        for (int i = 0; i < 2; i++) {
            int o = i * 10;
            boolean set = a[o + 9] == 1;
            if (set != (b[o + 9] == 1)) return false;
            if (!set) continue;
            for (int j = 0; j < 9; j++) if (a[o + j] != b[o + j]) return false;
        }
        int c = EvData.CLIMATE;
        if ((a[c] == 1) != (b[c] == 1)) return false;
        if (a[c] == 1) for (int j = 1; j < 4; j++) if (a[c + j] != b[c + j]) return false;
        return true;
    }

    static boolean sameOffPeak(int[] a, int[] b) {
        if (b == null || b.length < 9 || a[8] != b[8]) return false;
        if (a[8] != EvData.OFF_NONE) for (int j = 0; j < 4; j++) if (a[j] != b[j]) return false;
        return true;
    }

    @Override public void openStock() {
        // The Setting tab opens ccNC Setup's EV category; the stock EV app only if ccNC Setup isn't there.
        try {
            startActivity(new Intent().setComponent(new ComponentName("dev.ccnc.settings", "dev.ccnc.settings.MainActivity"))
                    .putExtra("open", "com.android.settings.ev")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            return;
        } catch (Throwable ignored) { }
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).setComponent(ComponentName.unflattenFromString(STOCK))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            dev.ccnc.common.Notice.warn(this, "The stock EV app isn't available");
        }
    }

    private View topBar() {
        LinearLayout bar = dev.ccnc.common.Chrome.topBar(this, "Electric Vehicle");
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1, Palette.px(this, 56)));
        return bar;
    }

    private TextView text(String t, float size, int color, int face) {
        TextView v = new TextView(this);
        v.setText(dev.ccnc.common.Lang.part(t));
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Fonts.get(this, face));
        return v;
    }
}
