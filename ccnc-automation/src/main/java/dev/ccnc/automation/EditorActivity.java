package dev.ccnc.automation;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Notice;
import dev.ccnc.common.Themes;

/**
 * One routine: When (the trigger, its details, a delay, conditions, the name) on the left, Do (the steps in order,
 * Add Step) on the right. Every change is saved at once. A new routine is saved once it has a step; leaving one
 * without steps drops it. Run Now in the bottom row runs it as it is.
 */
public final class EditorActivity extends Activity {
    private Model.Routine r;
    private int profile;
    private boolean saved;
    private LinearLayout when, steps;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        App.init(this);
        Themes.apply(this);
        profile = getIntent().getIntExtra("profile", Store.profile(this));
        long id = getIntent().getLongExtra("id", 0);
        if (b != null) id = b.getLong("id", id);
        r = id == 0 ? null : Store.get(this, profile, id);
        saved = r != null;
        if (r == null) { r = new Model.Routine(); r.when.type = "car_on"; }

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        col.addView(Chrome.topBar(this, saved ? "Edit Routine" : "New Routine"));
        LinearLayout cols = new LinearLayout(this);
        cols.setPadding(64, 30, 64, 120);
        when = column(cols, "When", 0.42f, 0);
        steps = column(cols, "Do", 0.58f, 24);
        col.addView(cols, new LinearLayout.LayoutParams(-1, -1));
        setContentView(root);
        Chrome.action(this, this, "Run Now", false, new Runnable() { @Override public void run() {
            if (r.steps.isEmpty()) { Notice.show(EditorActivity.this, "Add a step first."); return; }
            save();
            Runner.runNow(EditorActivity.this, r.id);
            Notice.show(EditorActivity.this, "Running “" + r.title() + "”.");
        } });
        fill();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putLong("id", r.id); }

    @Override protected void onDestroy() { Chrome.clearAction(this, this); super.onDestroy(); }

    private LinearLayout column(LinearLayout cols, String title, float weight, int left) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundDrawable(Views.panel());
        panel.addView(Views.heading(this, title));
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, 16);
        sc.addView(list);
        panel.addView(sc, new LinearLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, weight);
        lp.leftMargin = left;
        cols.addView(panel, lp);
        return list;
    }

    /** Saves a routine that has steps (or was saved before). */
    private void save() {
        if (!saved && r.steps.isEmpty()) return;
        Store.put(this, profile, r);
        saved = true;
    }

    private void changed() { save(); fill(); }

    private Views.Row row(LinearLayout to, String icon, String label, String value, View.OnClickListener click) {
        Views.Row v = new Views.Row(this, icon, label, value);
        v.setOnClickListener(click);
        to.addView(v, new LinearLayout.LayoutParams(-1, Views.ROW_H));
        return v;
    }

    private void fill() {
        when.removeAllViews();
        steps.removeAllViews();
        final Model.Trigger t = r.when;
        row(when, Text.icon(t), triggerName(t), null, new View.OnClickListener() { @Override public void onClick(View v) { pickTrigger(); } });
        if (t.type.equals("time")) {
            row(when, null, "Time", Text.clock(t.a), new View.OnClickListener() { @Override public void onClick(View v) {
                Pick.time(EditorActivity.this, t.a, new Pick.Int() { @Override public void set(int m) { t.a = m; changed(); } });
            } });
            row(when, null, "Days", Text.days(t.b), new View.OnClickListener() { @Override public void onClick(View v) {
                Pick.days(EditorActivity.this, t.b, new Pick.Int() { @Override public void set(int m) { t.b = m; changed(); } });
            } });
        } else if (t.type.equals("outside")) {
            row(when, null, "Temperature", Text.degrees(t.b * 10), new View.OnClickListener() { @Override public void onClick(View v) { pickOutside(); } });
        } else if (t.type.equals("place")) {
            row(when, null, "Place", Text.place(t), new View.OnClickListener() { @Override public void onClick(View v) { pickPlace(); } });
        }
        row(when, null, "Start", Text.delay(t.delay), new View.OnClickListener() { @Override public void onClick(View v) {
            Pick.number(EditorActivity.this, "Start", 0, Model.MAX_DELAY, 1, t.delay, new Views.Stepper.Show() {
                @Override public String text(int m) { return m == 0 ? "Right Away" : m + " min"; }
            }, new Pick.Int() { @Override public void set(int m) { t.delay = m; changed(); } });
        } });
        final Views.Row parked = row(when, null, "Only in P", null, new View.OnClickListener() { @Override public void onClick(View v) {
            r.onlyParked = !r.onlyParked; changed();
        } });
        parked.toggle = r.onlyParked;
        final String[] light = {"Any Time", "Only by Day", "Only at Night"};
        row(when, null, "Day or Night", light[Math.max(0, Math.min(2, r.light))], new View.OnClickListener() { @Override public void onClick(View v) {
            Pick.options(EditorActivity.this, "Day or Night", light, r.light, new Pick.Int() { @Override public void set(int i) { r.light = i; changed(); } });
        } });
        row(when, null, "Name", r.name.trim().isEmpty() ? "None" : r.name.trim(), new View.OnClickListener() { @Override public void onClick(View v) {
            Pick.text(EditorActivity.this, "Name", r.name, 30, new Pick.Str() { @Override public void set(String s) { r.name = s; changed(); } });
        } });
        if (saved) {
            Views.Row del = row(when, null, "Delete Routine", null, new View.OnClickListener() { @Override public void onClick(View v) {
                new dev.ccnc.common.Popup(EditorActivity.this, "Delete “" + r.title() + "”?", null).buttons(new String[]{"Cancel", "Delete"},
                        new dev.ccnc.common.Popup.Pick() { @Override public void onPick(int k) {
                            if (k == 1) { Store.remove(EditorActivity.this, profile, r.id); finish(); }
                        } }).show();
            } });
            del.warn = true;
            del.chevron = false;
            del.divider = false;
        }

        for (int i = 0; i < r.steps.size(); i++) {
            final int idx = i;
            final Model.Step s = r.steps.get(i);
            row(steps, Text.icon(s), (i + 1) + ".  " + Text.step(s), null, new View.OnClickListener() { @Override public void onClick(View v) { stepMenu(idx); } });
        }
        Views.Row add = row(steps, null, "Add Step", null, new View.OnClickListener() { @Override public void onClick(View v) { addStep(); } });
        add.divider = false;
    }

    private static String triggerName(Model.Trigger t) {
        for (Object[] x : Text.TRIGGERS) if (x[0].equals(t.type) && ((Integer) x[1] == t.a || t.type.equals("time") || t.type.equals("car_on") || t.type.equals("profile"))) return (String) x[2];
        return Text.trigger(t);
    }

    // ---- When ----

    private void pickTrigger() {
        final List<Object[]> shown = new ArrayList<Object[]>();
        boolean car = Signals.onCar(this), ev = !car || Signals.ready(this) != Signals.UNKNOWN;
        for (Object[] x : Text.TRIGGERS) {
            if (x[0].equals("charge") && !ev) continue;   // charging is read from the EV system
            shown.add(x);
        }
        String[] labels = new String[shown.size()];
        int sel = -1;
        for (int i = 0; i < labels.length; i++) {
            Object[] x = shown.get(i);
            labels[i] = (String) x[2];
            if (x[0].equals(r.when.type) && ((Integer) x[1] == r.when.a || r.when.type.equals("time"))) sel = i;
        }
        Pick.options(this, "When", labels, sel, new Pick.Int() { @Override public void set(int i) {
            Object[] x = shown.get(i);
            Model.Trigger t = r.when;
            boolean same = t.type.equals(x[0]);
            t.type = (String) x[0];
            if (t.type.equals("time")) { if (!same) { t.a = 8 * 60; t.b = 0x3e; } }
            else {
                t.a = (Integer) x[1];
                if (t.type.equals("outside") && !same) t.b = t.a == 1 ? 25 : 5;
                if (t.type.equals("place") && !same) { t.b = 0; t.lat = t.lon = Double.NaN; t.label = ""; }
            }
            changed();
            if (t.type.equals("outside") && !same) pickOutside();
            else if (t.type.equals("place") && !same) pickPlace();
        } });
    }

    private void pickOutside() {
        final Model.Trigger t = r.when;
        Pick.number(this, t.a == 1 ? "Outside Above" : "Outside Below", -30, 45, 1, t.b, new Views.Stepper.Show() {
            @Override public String text(int c) { return Text.degrees(c * 10); }
        }, new Pick.Int() { @Override public void set(int c) { t.b = c; changed(); } });
    }

    private void pickPlace() {
        final Model.Trigger t = r.when;
        String[] labels = {"Home", "Work", "This Spot"};
        Pick.options(this, "Place", labels, t.b, new Pick.Int() { @Override public void set(final int i) {
            if (i < 2) { t.b = i; changed(); checkNavPlace(i); return; }
            double[] at = Runner.position;
            if (at == null && !Signals.onCar(EditorActivity.this)) at = new double[]{43.6532, -79.3832};   // demo position
            if (at == null) { Notice.warn(EditorActivity.this, "The car's position isn't known yet."); return; }
            final double[] spot = at;
            Pick.text(EditorActivity.this, "Name This Spot", "", 24, new Pick.Str() { @Override public void set(String s) {
                t.b = 2; t.lat = spot[0]; t.lon = spot[1]; t.label = s; changed();
            } });
        } });
    }

    /** Home or Work must be set in ccNC Navigation: says so when it isn't. */
    private void checkNavPlace(final int which) {
        new Thread(new Runnable() { @Override public void run() {
            double[][] hw = Runner.navPlaces(getApplicationContext());
            if (hw == null) return;   // Navigation didn't answer: nothing to say for sure
            if (hw[which] == null) Notice.warn(EditorActivity.this, (which == 0 ? "Home" : "Work") + " isn't set in ccNC Navigation.");
        } }, "ccncAutoPlace").start();
    }

    // ---- Do ----

    private void stepMenu(final int i) {
        List<String> o = new ArrayList<String>();
        o.add("Change");
        if (i > 0) o.add("Move Up");
        if (i < r.steps.size() - 1) o.add("Move Down");
        o.add("Remove");
        final String[] labels = o.toArray(new String[0]);
        Pick.options(this, Text.step(r.steps.get(i)), labels, -1, new Pick.Int() { @Override public void set(int k) {
            String what = labels[k];
            if (what.equals("Change")) edit(r.steps.get(i), false);
            else if (what.equals("Move Up")) { Collections.swap(r.steps, i, i - 1); changed(); }
            else if (what.equals("Move Down")) { Collections.swap(r.steps, i, i + 1); changed(); }
            else { r.steps.remove(i); changed(); }
        } });
    }

    private void addStep() {
        final List<Integer> groups = new ArrayList<Integer>();
        boolean car = Signals.onCar(this);
        for (int g = 0; g < Text.GROUPS.length; g++) {
            if (g == 3 && car && Signals.ready(this) == Signals.UNKNOWN) continue;   // battery conditioning: EVs only
            groups.add(g);
        }
        String[] labels = new String[groups.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = Text.GROUPS[groups.get(i)];
        Pick.options(this, "Add Step", labels, -1, new Pick.Int() { @Override public void set(int i) {
            final Object[][] list = Text.STEPS[groups.get(i)];
            String[] names = new String[list.length];
            for (int k = 0; k < list.length; k++) names[k] = (String) list[k][3];
            Pick.options(EditorActivity.this, Text.GROUPS[groups.get(i)], names, -1, new Pick.Int() { @Override public void set(int k) {
                Model.Step s = new Model.Step((String) list[k][0], (Integer) list[k][1], (String) list[k][2]);
                edit(s, true);
            } });
        } });
    }

    /** Asks for the step's values, then adds it (new) or saves it. */
    private void edit(final Model.Step s, final boolean add) {
        final Runnable done = new Runnable() { @Override public void run() { if (add) r.steps.add(s); changed(); } };
        final String y = s.type;
        final String[] onOff = {"On", "Off"};
        if (y.equals("climate")) Pick.options(this, "Climate", new String[]{"On (Auto)", "Off"}, s.a != 0 ? 0 : 1, set(s, done, 1, 0));
        else if (y.equals("ac") || y.equals("defrost") || y.equals("sync") || y.equals("driver_only") || y.equals("wheel"))
            Pick.options(this, Text.step(new Model.Step(y, 1, "")).replace(" On", ""), onOff, s.a != 0 ? 0 : 1, set(s, done, 1, 0));
        else if (y.equals("temp")) {
            final String[] sides = {"Driver", "Passenger", "Both Sides"};
            final String[] keys = {"driver", "passenger", "both"};
            int sel = s.s.equals("passenger") ? 1 : s.s.equals("both") ? 2 : 0;
            Pick.options(this, "Temperature", sides, sel, new Pick.Int() { @Override public void set(int i) {
                s.s = keys[i];
                boolean f = Text.fahrenheit;
                // Fahrenheit: whole degrees F, kept in tenths of C; Celsius: half degrees
                int min = f ? 60 : 32, max = f ? 90 : 64, v = f ? Math.round(s.a / 10f * 1.8f + 32) : Math.round(s.a / 5f);
                Pick.number(EditorActivity.this, "Temperature", min, max, 1, v, new Views.Stepper.Show() {
                    @Override public String text(int x) { return Text.fahrenheit ? x + "°" : Model.tenths(x * 5) + "°"; }
                }, new Pick.Int() { @Override public void set(int x) {
                    s.a = Text.fahrenheit ? Math.round((x - 32) / 1.8f * 10) : x * 5;
                    done.run();
                } });
            } });
        } else if (y.equals("fan")) Pick.number(this, "Fan Speed", 1, 8, 1, s.a, plain(), set(s, done));
        else if (y.equals("airflow")) {
            String[] l = {Text.AIRFLOW[1], Text.AIRFLOW[2], Text.AIRFLOW[3], Text.AIRFLOW[4]};
            Pick.options(this, "Air Flow", l, Math.max(0, s.a - 1), new Pick.Int() { @Override public void set(int i) { s.a = i + 1; done.run(); } });
        } else if (y.equals("seat_heat") || y.equals("seat_vent")) {
            Pick.options(this, y.equals("seat_heat") ? "Seat Heat" : "Seat Ventilation", Text.SIDE_NAMES, java.util.Arrays.asList(Text.SIDES).indexOf(s.s),
                    new Pick.Int() { @Override public void set(int i) {
                        s.s = Text.SIDES[i];
                        Pick.options(EditorActivity.this, Text.SIDE_NAMES[i], Text.LEVELS, s.a, new Pick.Int() { @Override public void set(int l) { s.a = l; done.run(); } });
                    } });
        } else if (y.equals("battery")) Pick.options(this, "Battery Conditioning", new String[]{"Start", "Stop"}, s.a != 0 ? 0 : 1, set(s, done, 1, 0));
        else if (y.equals("source")) {
            int sel = -1;
            for (int i = 0; i < Text.SOURCES.length; i++) if (Text.SOURCES[i] == s.a) sel = i;
            Pick.options(this, "Source", Text.SOURCE_NAMES, sel, new Pick.Int() { @Override public void set(int i) { s.a = Text.SOURCES[i]; done.run(); } });
        } else if (y.equals("play")) Pick.options(this, "Play or Pause", new String[]{"Play", "Pause"}, s.a != 0 ? 0 : 1, set(s, done, 1, 0));
        else if (y.equals("volume")) Pick.number(this, "Volume", 0, Model.MAX_VOLUME, 1, s.a, plain(), set(s, done));
        else if (y.equals("wait")) Pick.number(this, "Wait", 5, Model.MAX_WAIT, 5, s.a, new Views.Stepper.Show() {
            @Override public String text(int v) { return Text.duration(v); }
        }, set(s, done));
        else if (y.equals("notice")) Pick.text(this, "Notice", s.s, 80, new Pick.Str() { @Override public void set(String t) {
            if (t.isEmpty()) return;
            s.s = t; done.run();
        } });
        else if (y.equals("app")) pickApp(s, done);
    }

    private static Views.Stepper.Show plain() { return new Views.Stepper.Show() { @Override public String text(int v) { return String.valueOf(v); } }; }

    private static Pick.Int set(final Model.Step s, final Runnable done) {
        return new Pick.Int() { @Override public void set(int v) { s.a = v; done.run(); } };
    }

    /** For a two-choice list: index 0 = {@code first}, 1 = {@code second}. */
    private static Pick.Int set(final Model.Step s, final Runnable done, final int first, final int second) {
        return new Pick.Int() { @Override public void set(int i) { s.a = i == 0 ? first : second; done.run(); } };
    }

    private void pickApp(final Model.Step s, final Runnable done) {
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        final List<ResolveInfo> apps = new ArrayList<ResolveInfo>(getPackageManager().queryIntentActivities(main, 0));
        for (int i = apps.size() - 1; i >= 0; i--) if (apps.get(i).activityInfo.packageName.equals(getPackageName())) apps.remove(i);
        final android.content.pm.PackageManager pm = getPackageManager();
        Collections.sort(apps, new Comparator<ResolveInfo>() { @Override public int compare(ResolveInfo x, ResolveInfo y) {
            return String.valueOf(x.loadLabel(pm)).compareToIgnoreCase(String.valueOf(y.loadLabel(pm)));
        } });
        String[] labels = new String[apps.size()];
        int sel = -1;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = String.valueOf(apps.get(i).loadLabel(pm));
            if (apps.get(i).activityInfo.packageName.equals(s.s)) sel = i;
        }
        if (labels.length == 0) { Notice.warn(this, "No apps found."); return; }
        Pick.options(this, "Open an App", labels, sel, new Pick.Int() { @Override public void set(int i) {
            s.s = apps.get(i).activityInfo.packageName;
            s.t = String.valueOf(apps.get(i).loadLabel(pm));
            done.run();
        } });
    }
}
