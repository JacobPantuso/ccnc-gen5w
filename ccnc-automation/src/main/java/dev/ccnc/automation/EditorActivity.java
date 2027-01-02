package dev.ccnc.automation;

import android.app.Activity;
import android.content.Intent;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Extensions;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Lang;
import dev.ccnc.common.Notice;
import dev.ccnc.common.Palette;
import dev.ccnc.common.StarKey;
import dev.ccnc.common.Themes;
import dev.ccnc.common.menu.Look;

/**
 * One routine: its name in the header (tap to rename; Delete beside Run Now), When (the trigger, its details, a delay, conditions) on the left, Do (the steps in order,
 * Add Step) on the right. Every change is saved at once. A new routine is saved once it has a step; leaving one
 * without steps drops it. Run Now in the bottom row runs it as it is.
 */
public final class EditorActivity extends Activity {
    private Model.Routine r;
    private int profile;
    private boolean saved;
    private LinearLayout when, steps;
    private Title title;
    private View delete;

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
        // the header is the routine's name (its trigger until it has one): tap it to rename
        LinearLayout bar = Chrome.topBar(this, "");
        title = new Title(this);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -1);
        tl.leftMargin = -title.pad;   // the text lines up where the bar's own title would be
        bar.addView(title, tl);
        col.addView(bar);
        LinearLayout cols = new LinearLayout(this);
        cols.setPadding(24, 30, 24, 120);   // 24 from both edges; the routine list starts 24 in too
        when = column(cols, "When", 0.42f, 0);
        steps = column(cols, "Do", 0.58f, 24);
        col.addView(cols, new LinearLayout.LayoutParams(-1, -1));
        delete = new DeletePill(this);
        // right of the centred Run Now pill (260 wide at 1920), clear of now playing on the right (or back / home there
        // in RHD): 1114 to 1374 at 1920; on the 8" unit it narrows to what is left before the pill (Chrome.bottomGap)
        int sw = dev.ccnc.common.Screen.width(this);
        float k = dev.ccnc.common.Screen.k(this), tk = dev.ccnc.common.Screen.textK(k);
        int dx = Math.round(sw / 2f + 130 * tk + 24 * k);
        int dw = Math.min(Math.round(DeletePill.W * tk), Chrome.bottomGap(sw)[1] - Math.round(24 * k) - dx);
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(dw, 90, Gravity.BOTTOM | Gravity.LEFT);
        dl.leftMargin = dx;
        root.addView(delete, dl);
        setContentView(root);
        Chrome.action(this, this, "Run Now", false, new Runnable() { @Override public void run() {
            if (r.steps.isEmpty()) { Notice.show(EditorActivity.this, "Add a step first."); return; }
            save();
            Runner.runNow(EditorActivity.this, r.id);
            Notice.show(EditorActivity.this, Lang.f("Running “{}”.", Lang.asIs(r.title())));
        } });
        fill();
        readSettings();
        readClimate();
        Extensions.refresh(this, true, null);
    }

    /** Which climate controls this car has, so the pages leave the others out: known a moment after the first question. */
    private void readClimate() {
        final android.content.Context c = getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            for (int i = 0; i < 6 && ClimateRead.lacks == ClimateRead.NOT_SAID; i++) {
                if (i > 0) android.os.SystemClock.sleep(800);
                ClimateRead.now(c);
            }
        } }, "ccncAutoClimate").start();
    }

    /** This car's settings for the step page, read again in the background; {@code waiting}: Add Step was tapped before the first answer. */
    private void readSettings() {
        final Context c = getApplicationContext();
        reading = true;
        new Thread(new Runnable() { @Override public void run() {
            CarSettings.refresh(c);
            runOnUiThread(new Runnable() { @Override public void run() {
                reading = false;
                int at = waiting;
                waiting = -1;
                if (at >= 0 && !isFinishing()) addStep(Math.min(at, r.steps.size()));
            } });
        } }, "ccncAutoSettings").start();
    }

    private boolean reading;
    private int waiting = -1;

    /** Left before the settings came: the step page doesn't open by itself later. */
    @Override protected void onPause() { waiting = -1; super.onPause(); }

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

    private void rename() {
        Pick.text(this, "Name", r.name, 30, new Pick.Str() { @Override public void set(String s) { r.name = s; changed(); } });
    }

    private void askDelete() {
        new dev.ccnc.common.Popup(this, Lang.f("Delete “{}”?", Lang.asIs(r.title())), null).buttons(new String[]{"Cancel", "Delete"},
                new dev.ccnc.common.Popup.Pick() { @Override public void onPick(int k) {
                    if (k == 1) { Store.remove(EditorActivity.this, Store.listOf(r, profile), r.id); finish(); }
                } }).show();
    }

    /** The header title: the routine's title and a pencil; tap to rename. */
    private final class Title extends View {
        final int pad;
        private final float dp, max;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), ic = new Paint(Paint.ANTI_ALIAS_FLAG), hi = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path pen = new Path();
        private final RectF rr = new RectF();

        Title(Context c) {
            super(c);
            dp = c.getResources().getDisplayMetrics().density;
            pad = (int) (10 * dp);
            max = c.getResources().getDisplayMetrics().widthPixels * 0.2f;   // with the pencil, clear of the date in the middle
            p.setTypeface(Fonts.get(c, Fonts.SEMIBOLD));
            p.setTextSize(22 * c.getResources().getDisplayMetrics().scaledDensity);
            ic.setStyle(Paint.Style.STROKE);
            ic.setStrokeWidth(1.8f * dp);
            ic.setStrokeJoin(Paint.Join.ROUND);
            ic.setStrokeCap(Paint.Cap.ROUND);
            setClickable(true);
            setSoundEffectsEnabled(false);   // Chrome.beep is the sound
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { Chrome.beep(EditorActivity.this); rename(); } });
        }

        private String text() { return Views.fit(p, r.title(), max); }

        @Override protected void onMeasure(int ws, int hs) {
            setMeasuredDimension((int) (pad + p.measureText(text()) + 12 * dp + 18 * dp + pad), MeasureSpec.getSize(hs));
        }

        @Override public void setPressed(boolean pressed) { super.setPressed(pressed); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (isPressed()) { hi.setColor(Palette.PRESS); rr.set(0, h * 0.14f, w, h * 0.86f); c.drawRoundRect(rr, 12 * dp, 12 * dp, hi); }
            String s = text();
            p.setColor(Palette.TEXT);
            Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText(s, pad, h / 2 - (fm.ascent + fm.descent) / 2, p);
            float x = pad + p.measureText(s) + 12 * dp, sz = 18 * dp, y = h / 2 - sz / 2;
            pen.reset();   // a pencil, tip at the lower left
            pen.moveTo(x + 0.08f * sz, y + 0.92f * sz);
            pen.lineTo(x + 0.18f * sz, y + 0.62f * sz);
            pen.lineTo(x + 0.68f * sz, y + 0.12f * sz);
            pen.lineTo(x + 0.88f * sz, y + 0.32f * sz);
            pen.lineTo(x + 0.38f * sz, y + 0.82f * sz);
            pen.close();
            pen.moveTo(x + 0.56f * sz, y + 0.24f * sz);
            pen.lineTo(x + 0.76f * sz, y + 0.44f * sz);
            ic.setColor(Look.sub());
            c.drawPath(pen, ic);
        }
    }

    /** Delete, a glass pill like ccNC's bottom row, next to Run Now; only for a saved routine. */
    private final class DeletePill extends View {
        static final int W = 260;
        private final Paint f = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rr = new RectF();

        DeletePill(Context c) {
            super(c);
            t.setTypeface(Fonts.get(c, Fonts.SEMIBOLD));
            t.setTextSize(30 * dev.ccnc.common.Screen.textK(dev.ccnc.common.Screen.k(c)));
            t.setTextAlign(Paint.Align.CENTER);
            setClickable(true);
            setSoundEffectsEnabled(false);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { Chrome.beep(EditorActivity.this); askDelete(); } });
        }

        @Override public void setPressed(boolean pressed) { super.setPressed(pressed); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            rr.set(0, 1, w, h - 1);
            f.setStyle(Paint.Style.FILL);
            f.setColor(0x1F85BAFF);
            c.drawRoundRect(rr, 20, 20, f);
            if (isPressed()) { f.setColor(Palette.PRESS); c.drawRoundRect(rr, 20, 20, f); }
            f.setStyle(Paint.Style.STROKE);
            f.setStrokeWidth(1);
            f.setColor(0x3185BAFF);
            c.drawRoundRect(rr, 20, 20, f);
            t.setColor(0xFFFF6B5E);
            Paint.FontMetrics fm = t.getFontMetrics();
            c.drawText(Lang.part("Delete"), w / 2, h / 2 - (fm.ascent + fm.descent) / 2, t);
        }
    }

    /** Saves a routine that has steps (or was saved before). */
    private void save() {
        if (!saved && r.steps.isEmpty()) return;
        Store.put(this, Store.listOf(r, profile), r);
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
        row(when, Text.icon(t), Text.triggerName(t), null, new View.OnClickListener() { @Override public void onClick(View v) { pickTrigger(); } });
        if (t.type.equals("time")) {
            row(when, null, "Time", Text.clock(t.a), new View.OnClickListener() { @Override public void onClick(View v) {
                Pick.time(EditorActivity.this, t.a, new Pick.Int() { @Override public void set(int m) { t.a = m; changed(); } });
            } });
            row(when, null, "Days", Text.days(t.b), new View.OnClickListener() { @Override public void onClick(View v) {
                Pick.days(EditorActivity.this, t.b, new Pick.Int() { @Override public void set(int m) { t.b = m; changed(); } });
            } });
        } else if (t.type.equals("outside")) {
            row(when, null, "Temperature", Text.degrees(t.b * 10), new View.OnClickListener() { @Override public void onClick(View v) { pickOutside(); } });
            row(when, null, "Temperature From", Text.TEMP_FROM[Text.tempFrom(t.label)], new View.OnClickListener() { @Override public void onClick(View v) {
                Pick.options(EditorActivity.this, "Temperature From", Text.TEMP_FROM, Text.tempFrom(t.label), new Pick.Int() { @Override public void set(int i) {
                    t.label = Text.TEMP_FROM_KEYS[i]; changed();
                } });
            } });
        } else if (Hvac.is(t.type)) {
            row(when, null, "Changes To", Text.climateValue(t), new View.OnClickListener() { @Override public void onClick(View v) { pickValue(); } });
        } else if (t.type.equals("place")) {
            row(when, null, "Place", Text.place(t), new View.OnClickListener() { @Override public void onClick(View v) { pickPlace(); } });
        } else if (t.type.equals("soc")) {
            row(when, null, "Battery Level", t.b + "%", new View.OnClickListener() { @Override public void onClick(View v) { pickValue(); } });
        } else if (t.type.equals("range")) {
            row(when, null, "Range", t.b + " " + Text.rangeUnit(), new View.OnClickListener() { @Override public void onClick(View v) { pickValue(); } });
        } else if (t.type.equals("source")) {
            row(when, null, "Source", Text.sourceName(t.a), new View.OnClickListener() { @Override public void onClick(View v) { pickValue(); } });
        } else if (t.type.equals("charge") && t.a == 1) {
            row(when, null, "Charging", Text.CHARGE_KINDS[Math.max(0, Math.min(2, t.b))], new View.OnClickListener() { @Override public void onClick(View v) { pickValue(); } });
        } else if (Text.device(t.type) != null) {
            row(when, null, Text.device(t.type), Text.deviceValue(t), new View.OnClickListener() { @Override public void onClick(View v) { pickValue(); } });
        } else if (t.type.equals("profile") && r.all) {
            row(when, null, "Profile", t.b <= 0 || t.label.trim().isEmpty() ? "Any Profile" : Lang.driver(t.label.trim()), new View.OnClickListener() { @Override public void onClick(View v) { pickValue(); } });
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
        final Views.Row all = row(when, null, "All Profiles", null, new View.OnClickListener() { @Override public void onClick(View v) {
            Store.setAll(EditorActivity.this, profile, r, !r.all);
            if (!r.all && r.when.type.equals("profile")) { r.when.b = 0; r.when.label = ""; }   // one profile's own: that profile
            changed();
        } });
        all.toggle = r.all;
        final String[] light = {"Any Time", "Only by Day", "Only at Night"};
        row(when, null, "Day or Night", light[Math.max(0, Math.min(2, r.light))], new View.OnClickListener() { @Override public void onClick(View v) {
            Pick.options(EditorActivity.this, "Day or Night", light, r.light, new Pick.Int() { @Override public void set(int i) { r.light = i; changed(); } });
        } });
        title.requestLayout();
        title.invalidate();
        delete.setVisibility(saved ? View.VISIBLE : View.GONE);

        int n = 0;
        for (int i = 0; i < r.steps.size(); i++) {
            final int idx = i;
            final Model.Step s = r.steps.get(i);
            boolean mark = s.type.equals("else") || s.type.equals("end");
            Views.Row row = row(steps, Text.icon(s), (mark ? "" : ++n + ".  ") + Text.step(s), null, new View.OnClickListener() { @Override public void onClick(View v) { stepMenu(idx); } });
            row.indent = Model.depth(r.steps, i);
        }
        Views.Row add = row(steps, null, "Add Step", null, new View.OnClickListener() { @Override public void onClick(View v) { addStep(r.steps.size()); } });
        add.divider = false;
    }

    // ---- When ----

    private static final int REQ_TRIGGER = 1, REQ_STEP = 2;
    /** The triggers on the page now (this car's), and where a step from the page goes. */
    private final List<Object[]> shownTriggers = new ArrayList<Object[]>();
    private final List<Object[]> shownSteps = new ArrayList<Object[]>();
    private int stepAt = -1;

    private void pickTrigger() {
        shownTriggers.clear();
        boolean car = Signals.onCar(this), ev = !car || Signals.ready(this) != Signals.UNKNOWN;
        for (Object[] x : Text.TRIGGERS) {
            if (ClimateRead.lacking((String) x[1], "")) continue;
            if (!ev && ((Integer) x[0] == Text.TRIGGER_BATTERY || x[1].equals("car_off"))) continue;   // battery and READY come from the EV system
            shownTriggers.add(x);
        }
        // other apps' triggers: a group per app after ccNC's own
        List<String> groups = new ArrayList<String>(java.util.Arrays.asList(Text.TRIGGER_GROUPS)), pkgs = new ArrayList<String>();
        for (Extensions.Item x : Extensions.items(this, Extensions.T_TRIGGER))
            shownTriggers.add(new Object[]{appGroup(x, groups, pkgs, Text.TRIGGER_GROUPS.length), "ext", 1, x.label, Text.APP_ICON, x.key()});
        int n = shownTriggers.size(), sel = -1;
        String[] labels = new String[n], icons = new String[n];
        int[] groupOf = new int[n];
        for (int i = 0; i < n; i++) {
            Object[] x = shownTriggers.get(i);
            groupOf[i] = (Integer) x[0]; labels[i] = (String) x[3]; icons[i] = (String) x[4];
            if (Text.is(x, r.when)) sel = i;
        }
        ChooseActivity.open(this, REQ_TRIGGER, "When", groups.toArray(new String[0]), icons(Text.TRIGGER_GROUP_ICONS, groups.size()), labels, icons, groupOf, sel);
    }

    /** The group of {@code x}'s app on the choice page, added at the end when it's new. */
    private static int appGroup(Extensions.Item x, List<String> groups, List<String> pkgs, int own) {
        int i = pkgs.indexOf(x.pkg);
        if (i < 0) { i = pkgs.size(); pkgs.add(x.pkg); groups.add(x.app); }
        return own + i;
    }

    /** The groups' icons, the apps' groups included. */
    private static String[] icons(String[] own, int n) {
        String[] out = java.util.Arrays.copyOf(own, n);
        for (int i = own.length; i < n; i++) out[i] = Text.APP_ICON;
        return out;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        int i = data.getIntExtra(ChooseActivity.INDEX, -1);
        if (req == REQ_TRIGGER && i >= 0 && i < shownTriggers.size()) setTrigger(shownTriggers.get(i));
        else if (req == REQ_STEP && i >= 0 && i < shownSteps.size()) {
            Object[] x = shownSteps.get(i);
            Model.Step s = new Model.Step((String) x[0], (Integer) x[1], (String) x[2]);
            if (x.length > 4) s.t = (String) x[4];
            edit(s, stepAt);
        }
    }

    /** The page's choice {group, type, a, label, icon}: sets the trigger, then asks for its value if it has one. */
    private void setTrigger(Object[] x) {
        Model.Trigger t = r.when;
        String type = (String) x[1];
        boolean same = t.type.equals(type) && Text.is(x, t);
        if (same) { if (hasValue(t)) pickValue(); return; }
        String from = type.equals("outside") && t.type.equals(type) ? t.label : "";   // Above to Below: the same source
        t.type = type;
        t.a = (Integer) x[2];
        t.b = 0; t.lat = t.lon = Double.NaN; t.label = from; t.key = "";
        if (type.equals("ext")) { t.label = (String) x[3]; t.key = (String) x[5]; }
        if (type.equals("time")) { t.a = 8 * 60; t.b = 0x3e; }
        else if (type.equals("outside")) t.b = t.a == 1 ? 25 : 5;
        else if (type.equals("soc")) t.b = t.a == 1 ? 80 : 20;
        else if (type.equals("range")) t.b = 50;
        else if (type.equals("hv_fan")) t.b = 4;
        else if (type.equals("hv_temp")) t.b = 220;
        changed();
        if (type.equals("star")) checkStar(t.a == 1);
        else if (type.equals("outside")) pickOutside();
        else if (type.equals("place")) pickPlace();
        else if (hasValue(t)) pickValue();
    }

    private boolean hasValue(Model.Trigger t) {
        if (t.type.equals("profile")) return r.all;
        String y = t.type;
        return Hvac.is(y) || y.equals("soc") || y.equals("range") || y.equals("source") || Text.device(y) != null || y.equals("charge") && t.a == 1;
    }

    /** The value of a battery, range, source, charging or phone trigger. */
    private void pickValue() {
        final Model.Trigger t = r.when;
        String y = t.type;
        Pick.Int setB = new Pick.Int() { @Override public void set(int v) { t.b = v; changed(); } };
        if (Hvac.is(y)) pickClimate(y, t.a, t.b, t.label, new Climate() { @Override public void set(int a, int b, String side) {
            t.a = a; t.b = b; t.label = side; changed();
        } });
        else if (y.equals("soc")) Pick.number(this, Text.triggerName(t), 5, 100, 5, t.b, new Views.Stepper.Show() {
            @Override public String text(int v) { return v + "%"; }
        }, setB);
        else if (y.equals("range")) Pick.number(this, Text.triggerName(t), 10, 500, 10, t.b, new Views.Stepper.Show() {
            @Override public String text(int v) { return v + " " + Text.rangeUnit(); }
        }, setB);
        else if (y.equals("charge")) Pick.options(this, "Charging Started", Text.CHARGE_KINDS, t.b, setB);
        else if (y.equals("source")) {
            final int[] modes = {0x2, 0x4, 0xd, 0x36, 0x73, 0x74};
            String[] names = new String[modes.length];
            int sel = -1;
            for (int i = 0; i < modes.length; i++) { names[i] = Text.sourceName(modes[i]); if (modes[i] == t.a) sel = i; }
            Pick.options(this, "Audio Source Changes to", names, sel, new Pick.Int() { @Override public void set(int i) { t.a = modes[i]; changed(); } });
        } else if (y.equals("profile")) {
            final String[] names = new String[dev.ccnc.common.Profiles.COUNT + 1];
            names[0] = "Any Profile";
            for (int p = 0; p < dev.ccnc.common.Profiles.COUNT; p++) {
                String n = null;
                try { n = dev.ccnc.common.Profiles.name(this, p); } catch (Throwable e) { /* the default name */ }
                names[p + 1] = n == null || n.trim().isEmpty() ? (p == 0 ? "Guest" : "Driver " + p) : n.trim();
            }
            String[] shown = new String[names.length];
            for (int p = 0; p < names.length; p++) shown[p] = p == 0 ? names[0] : Lang.driver(names[p]);
            Pick.options(this, "Profile Chosen", shown, Math.max(0, Math.min(names.length - 1, t.b)), new Pick.Int() { @Override public void set(int i) {
                t.b = i; t.label = i == 0 ? "" : names[i]; changed();
            } });
        } else if (Text.device(y) != null) {
            final List<String> names = new ArrayList<String>();
            String any = "Any " + Text.device(y);
            names.add(any);
            if (y.equals("wifi")) {
                try {
                    android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                    if (wm.getConnectionInfo() != null) add(names, Text.ssid(wm.getConnectionInfo().getSSID()));
                    List<android.net.wifi.WifiConfiguration> saved = wm.getConfiguredNetworks();
                    if (saved != null) for (android.net.wifi.WifiConfiguration w : saved) add(names, Text.ssid(w.SSID));
                } catch (Throwable e) { android.util.Log.w(Store.TAG, "networks", e); }
            } else {
                try {
                    android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
                    if (ad != null) for (android.bluetooth.BluetoothDevice d : ad.getBondedDevices()) add(names, d.getName());
                } catch (Throwable e) { android.util.Log.w(Store.TAG, "paired phones", e); }
            }
            String cur = t.label == null ? "" : t.label.trim();
            add(names, cur);
            if (names.size() == 1) Notice.show(this, y.equals("wifi") ? "No saved networks yet." : "No paired phones yet.");
            int sel = cur.isEmpty() ? 0 : names.indexOf(cur);
            final String[] shown = names.toArray(new String[0]);
            for (int i = 1; i < shown.length; i++) shown[i] = Lang.asIs(shown[i]);   // the driver's own networks and phones
            Pick.options(this, Text.device(y), shown, sel, new Pick.Int() { @Override public void set(int i) {
                t.label = i == 0 ? "" : names.get(i); changed();
            } });
        }
    }

    private static void add(List<String> names, String n) {
        if (n == null) return;
        n = n.trim();
        if (!n.isEmpty() && !names.contains(n)) names.add(n);
    }

    private interface Climate { void set(int a, int b, String side); }

    /** The value of a climate trigger or condition, in a trigger's terms (Hvac): on or off, above or below, which seat. */
    private void pickClimate(final String key, final int a, final int b, final String side, final Climate done) {
        final String name = Text.climateName(key);
        if (key.equals("hv_flow")) {
            Pick.options(this, name, java.util.Arrays.copyOfRange(Text.AIRFLOW, 1, Text.AIRFLOW.length), Math.max(0, a - 1), new Pick.Int() { @Override public void set(int i) { done.set(i + 1, 0, ""); } });
        } else if (key.equals("hv_fan")) {
            final Views.Segments way = ways(a == 1);
            final Views.Slider level = new Views.Slider(this, 1, 8, 1, b, false, plain());
            Pick.sheet(this, name, new Runnable() { @Override public void run() {
                // above 8 or below 1 never happens
                done.set(way.value == 0 ? 1 : 0, way.value == 0 ? Math.min(7, level.value) : Math.max(2, level.value), "");
            } }, way, level);
        } else if (key.equals("hv_temp")) {
            final Views.Segments who = new Views.Segments(this, new String[]{"Driver", "Passenger"}, side.equals("passenger") ? 1 : 0), way = ways(a == 1);
            final Views.Slider degrees = degrees(b);
            Pick.sheet(this, name, new Runnable() { @Override public void run() {
                done.set(way.value == 0 ? 1 : 0, tenths(degrees.value), who.value == 0 ? "driver" : "passenger");
            } }, who, way, degrees);
        } else if (Hvac.seat(key)) {
            final Views.Segments seat = new Views.Segments(this, Text.SEAT_NAMES, b),
                    level = new Views.Segments(this, new String[]{"Off", "Any Level", Text.LEVELS[1], Text.LEVELS[2], Text.LEVELS[3]}, a == 0 ? 0 : 1 + Hvac.level(side));
            Pick.sheet(this, name, new Runnable() { @Override public void run() {
                done.set(level.value == 0 ? 0 : 1, seat.value, level.value < 2 ? "" : String.valueOf(level.value - 1));
            } }, seat, level);
        } else Pick.options(this, name, new String[]{"On", "Off"}, a == 1 ? 0 : 1, new Pick.Int() { @Override public void set(int i) { done.set(i == 0 ? 1 : 0, 0, ""); } });
    }

    private Views.Segments ways(boolean above) { return new Views.Segments(this, new String[]{"Above", "Below"}, above ? 0 : 1); }

    /** A set temperature (tenths of C). Fahrenheit: whole degrees F; Celsius: half degrees. {@link #tenths} gives it back. */
    private Views.Slider degrees(int tenths) {
        final boolean f = Text.fahrenheit;
        return new Views.Slider(this, f ? 60 : 32, f ? 90 : 64, 1, f ? Math.round(tenths / 10f * 1.8f + 32) : Math.round(tenths / 5f), true, new Views.Stepper.Show() {
            @Override public String text(int x) { return f ? x + "°" : Model.tenths(x * 5) + "°"; }
        });
    }

    private static int tenths(int shown) { return Text.fahrenheit ? Math.round((shown - 32) / 1.8f * 10) : shown * 5; }

    private void pickOutside() {
        final Model.Trigger t = r.when;
        final Views.Slider degrees = outside(t.b);
        Pick.sheet(this, t.a == 1 ? "Outside Above" : "Outside Below", new Runnable() { @Override public void run() { t.b = degrees.value; changed(); } }, degrees);
    }

    /** An outside temperature, in whole degrees C. */
    private Views.Slider outside(int c) {
        return new Views.Slider(this, -30, 45, 1, c, true, new Views.Stepper.Show() {
            @Override public String text(int c) { return Text.degrees(c * 10); }
        });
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
            if (hw[which] == null) Notice.warn(EditorActivity.this, Lang.f("{} isn't set in ccNC Navigation.", which == 0 ? "Home" : "Work"));
        } }, "ccncAutoPlace").start();
    }

    // ---- Do ----

    /**
     * A step's menu. Moving a step past an If / Otherwise / End If line moves it into or out of that block; the lines
     * themselves stay in order, so a block can't break.
     */
    private void stepMenu(final int i) {
        final Model.Step s = r.steps.get(i);
        final String y = s.type;
        List<String> o = new ArrayList<String>();
        if (y.equals("if")) {
            o.add("Change");
            o.add("Add Step Inside");
            int[] b = Model.block(r.steps, i);
            if (b[0] < 0 && b[1] >= 0) o.add("Add Otherwise");
            o.add("Remove If");
        } else if (y.equals("else")) {
            o.add("Add Step Here");
            o.add("Remove Otherwise");
        } else if (y.equals("end")) {
            o.add("Add Step After");
        } else {
            o.add("Change");
            o.add("Add Step Below");
            if (i > 0) o.add("Move Up");
            if (i < r.steps.size() - 1) o.add("Move Down");
            o.add("Remove");
        }
        final String[] labels = o.toArray(new String[0]);
        Pick.options(this, Text.step(s), labels, -1, new Pick.Int() { @Override public void set(int k) {
            String what = labels[k];
            if (what.equals("Change")) edit(s, -1);
            else if (what.startsWith("Add Step")) addStep(i + 1);
            else if (what.equals("Add Otherwise")) { int end = Model.block(r.steps, i)[1]; if (end > 0) { r.steps.add(end, new Model.Step("else", 0, "")); changed(); } }
            else if (what.equals("Move Up")) { Collections.swap(r.steps, i, i - 1); changed(); }
            else if (what.equals("Move Down")) { Collections.swap(r.steps, i, i + 1); changed(); }
            else if (what.equals("Remove If")) removeBlock(i);
            else if (what.equals("Remove Otherwise")) removeOtherwise(i);
            else { r.steps.remove(i); changed(); }
        } });
    }

    /** Removes the If block at {@code i} with the steps in it (asks first when it has any). */
    private void removeBlock(final int i) {
        int end = Model.block(r.steps, i)[1];
        final int last = end < 0 ? r.steps.size() - 1 : end;
        Runnable go = new Runnable() { @Override public void run() { r.steps.subList(i, last + 1).clear(); changed(); } };
        confirm(i, last, "Remove the If and its steps?", go);
    }

    /** Removes the Otherwise at {@code i} with the steps after it, up to End If. */
    private void removeOtherwise(final int i) {
        int open = Model.opener(r.steps, i);
        int end = open < 0 ? -1 : Model.block(r.steps, open)[1];
        final int last = end < 0 ? r.steps.size() - 1 : end - 1;   // no End If: its steps run to the end of the list
        Runnable go = new Runnable() { @Override public void run() { r.steps.subList(i, last + 1).clear(); changed(); } };
        confirm(i, last, "Remove Otherwise and its steps?", go);
    }

    /** Runs {@code go} at once when lines {@code from}..{@code to} are only If / Otherwise / End If, else after a question. */
    private void confirm(int from, int to, String q, final Runnable go) {
        boolean steps = false;
        for (int k = from; k <= to; k++) if (!Model.marker(r.steps.get(k))) steps = true;
        if (!steps) { go.run(); return; }
        new dev.ccnc.common.Popup(this, q, null).buttons(new String[]{"Cancel", "Remove"}, new dev.ccnc.common.Popup.Pick() {
            @Override public void onPick(int k) { if (k == 1) go.run(); }
        }).show();
    }

    /** Adds a step at {@code at} (the end: r.steps.size()), chosen on the step page. */
    private void addStep(final int at) {
        List<CarSettings.Item> car = CarSettings.all(this);
        if (car.isEmpty() && reading) {
            waiting = at;
            Notice.show(this, "Reading this car's settings…");
            return;
        }
        stepAt = at;
        shownSteps.clear();
        List<Integer> groupOf = new ArrayList<Integer>();
        List<String> labels = new ArrayList<String>(), icons = new ArrayList<String>();
        boolean ev = !Signals.onCar(this) || Signals.ready(this) != Signals.UNKNOWN;
        for (int g = 0; g < Text.GROUPS.length; g++) {
            if (g == Text.BATTERY && !ev) continue;   // battery conditioning: EVs only
            for (Object[] x : Text.STEPS[g]) {
                String k = (String) x[2];
                if (ClimateRead.lacking((String) x[0], k)) continue;
                if (!ev && x[0].equals("if") && (k.equals("charging") || k.startsWith("soc") || k.startsWith("range"))) continue;
                shownSteps.add(x);
                groupOf.add(g);
                labels.add((String) x[3]);
                icons.add(Text.icon(new Model.Step((String) x[0], (Integer) x[1], k)));
            }
            for (CarSettings.Item x : car) {
                if (!Text.GROUP_KEYS[g].equals(x.group)) continue;
                shownSteps.add(new Object[]{"set", 0, x.id, x.label});
                groupOf.add(g);
                labels.add(x.label);
                icons.add(Text.settingIcon(x.id, x.group));
            }
        }
        // other apps' actions: a group per app; their conditions with ccNC's own
        List<String> groups = new ArrayList<String>(java.util.Arrays.asList(Text.GROUPS)), pkgs = new ArrayList<String>();
        for (Extensions.Item x : Extensions.items(this, Extensions.T_ACTION)) {
            shownSteps.add(new Object[]{"ext", 0, x.key(), x.label});
            groupOf.add(appGroup(x, groups, pkgs, Text.GROUPS.length));
            labels.add(x.label);
            icons.add(Text.APP_ICON);
        }
        for (Extensions.Item x : Extensions.items(this, Extensions.T_CONDITION)) {
            shownSteps.add(new Object[]{"if", 0, x.key(), x.label, x.label + "\n" + x.not});
            groupOf.add(Text.GROUPS.length - 1);
            labels.add(x.label);
            icons.add(Text.APP_ICON);
        }
        int[] go = new int[groupOf.size()];
        for (int i = 0; i < go.length; i++) go[i] = groupOf.get(i);
        ChooseActivity.open(this, REQ_STEP, "Add Step", groups.toArray(new String[0]), icons(Text.GROUP_ICONS, groups.size()), labels.toArray(new String[0]), icons.toArray(new String[0]), go, -1);
    }

    /** Asks for the step's values, then adds it at {@code at} (a new one; an If comes with Otherwise and End If) or saves it (-1). */
    private void edit(final Model.Step s, final int at) {
        final Runnable done = new Runnable() { @Override public void run() {
            if (at >= 0) {
                int p = Math.min(at, r.steps.size());
                r.steps.add(p, s);
                if (s.type.equals("if")) { r.steps.add(p + 1, new Model.Step("else", 0, "")); r.steps.add(p + 2, new Model.Step("end", 0, "")); }
            }
            changed();
        } };
        final String y = s.type;
        final String[] onOff = {"On", "Off"};
        if (y.equals("climate")) Pick.options(this, "Climate", new String[]{"On (Auto)", "Off"}, s.a != 0 ? 0 : 1, set(s, done, 1, 0));
        else if (y.equals("auto") || y.equals("heat_mode") || y.equals("recirc") || y.equals("ac") || y.equals("defrost") || y.equals("rear_defog") || y.equals("sync") || y.equals("driver_only") || y.equals("wheel"))
            Pick.options(this, Text.stepName(y), onOff, s.a != 0 ? 0 : 1, set(s, done, 1, 0));
        else if (y.equals("temp")) {
            final String[] keys = {"driver", "passenger", "both"};
            final Views.Segments who = new Views.Segments(this, new String[]{"Driver", "Passenger", "Both Sides"}, s.s.equals("passenger") ? 1 : s.s.equals("both") ? 2 : 0);
            final Views.Slider degrees = degrees(s.a);
            Pick.sheet(this, "Temperature", new Runnable() { @Override public void run() {
                s.s = keys[who.value]; s.a = tenths(degrees.value); done.run();
            } }, who, degrees);
        } else if (y.equals("fan")) Pick.number(this, "Fan Speed", 1, 8, 1, s.a, plain(), set(s, done));
        else if (y.equals("airflow")) {
            String[] l = {Text.AIRFLOW[1], Text.AIRFLOW[2], Text.AIRFLOW[3], Text.AIRFLOW[4]};
            Pick.options(this, "Air Flow", l, Math.max(0, s.a - 1), new Pick.Int() { @Override public void set(int i) { s.a = i + 1; done.run(); } });
        } else if (y.equals("seat_heat") || y.equals("seat_vent")) {
            final Views.Segments who = new Views.Segments(this, Text.SIDE_NAMES, java.util.Arrays.asList(Text.SIDES).indexOf(s.s));
            final Views.Slider level = new Views.Slider(this, 0, 3, 1, s.a, false, new Views.Stepper.Show() {
                @Override public String text(int v) { return Text.LEVELS[v]; }
            });
            Pick.sheet(this, y.equals("seat_heat") ? "Seat Heat" : "Seat Ventilation", new Runnable() { @Override public void run() {
                s.s = Text.SIDES[who.value]; s.a = level.value; done.run();
            } }, who, level);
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
        else if (y.equals("app")) pickApp("Open an App", s.s, new Pick.Chosen() { @Override public void set(Apps.App x) { s.s = x.key; s.t = x.label; done.run(); } });
        else if (y.equals("set") || y.equals("ext")) pickSetting(s, at, done);
        else if (y.equals("window")) {
            final int was = Windows.cmd(s.a);
            int sel = java.util.Arrays.asList(Text.WINDOW_SIDES).indexOf(s.s);
            Pick.options(this, at < 0 ? "Windows" : was == Windows.UP ? "Close Windows" : "Open Windows", Text.WINDOW_NAMES, sel < 0 ? 2 : sel, new Pick.Int() { @Override public void set(int i) {
                final String side = Text.WINDOW_SIDES[i];
                if (at >= 0 && was == Windows.UP) { s.s = side; s.a = Windows.UP; done.run(); return; }
                // a new Open step: how far; changing a step: close or how far
                final int[] how = at < 0 ? new int[]{Windows.UP, Windows.QUARTER, Windows.HALF, Windows.DOWN} : new int[]{Windows.QUARTER, Windows.HALF, Windows.DOWN};
                String[] names = at < 0 ? new String[]{"Close", "Open a Little", "Open Halfway", "Open All the Way"} : new String[]{"A Little", "Halfway", "All the Way"};
                int cur = 0;
                for (int k = 0; k < how.length; k++) if (how[k] == was) cur = k;
                Pick.options(EditorActivity.this, at < 0 ? Text.WINDOW_NAMES[i] : "How Far", names, cur, new Pick.Int() {
                    @Override public void set(int k) { s.s = side; s.a = how[k]; done.run(); }
                });
            } });
        }
        else if (y.equals("if") && !(s.s.equals("night") || s.s.equals("day") || s.s.equals("above") || s.s.equals("below"))) {
            final String k = s.s.startsWith("!") ? s.s.substring(1) : s.s;
            if (Hvac.is(k)) {
                final boolean value = k.endsWith("_above") || k.endsWith("_below");
                final String key = value ? k.substring(0, k.length() - 6) : k;
                boolean flow = k.equals("hv_flow");
                pickClimate(key, flow ? s.a : value ? (k.endsWith("_above") ? 1 : 0) : s.s.startsWith("!") ? 0 : 1, s.a, s.t, new Climate() { @Override public void set(int a, int b, String side) {
                    if (value) { s.s = key + (a == 1 ? "_above" : "_below"); s.a = b; s.t = side; }
                    else if (key.equals("hv_flow")) s.a = a;
                    else { s.s = (a == 1 ? "" : "!") + key; s.a = b; if (Hvac.seat(key)) s.t = side; }
                    done.run();
                } });
            }
            else if (k.startsWith(Model.FRONT)) pickApp("App on Screen", k.substring(Model.FRONT.length()), new Pick.Chosen() { @Override public void set(Apps.App x) {
                s.s = Model.FRONT + x.key; s.t = x.label; done.run();
            } });
            else if (k.startsWith("soc")) {
                final Views.Segments way = ways(!k.equals("soc_below"));
                final Views.Slider level = new Views.Slider(this, 5, 100, 5, s.a, false, new Views.Stepper.Show() {
                    @Override public String text(int v) { return v + "%"; }
                });
                Pick.sheet(this, "Battery Level", new Runnable() { @Override public void run() { s.s = way.value == 0 ? "soc_above" : "soc_below"; s.a = level.value; done.run(); } }, way, level);
            }
            else if (k.startsWith("range")) {
                final Views.Segments way = ways(!k.equals("range_below"));
                final Views.Slider level = new Views.Slider(this, 10, 500, 10, s.a, false, new Views.Stepper.Show() {
                    @Override public String text(int v) { return v + " " + Text.rangeUnit(); }
                });
                Pick.sheet(this, "Range", new Runnable() { @Override public void run() { s.s = way.value == 0 ? "range_above" : "range_below"; s.a = level.value; done.run(); } }, way, level);
            }
            else if (k.equals("time")) Pick.time(this, "From", s.a / 1440, new Pick.Int() { @Override public void set(final int from) {
                Pick.time(EditorActivity.this, "To", s.a % 1440, new Pick.Int() { @Override public void set(int to) {
                    if (from == to) { Notice.show(EditorActivity.this, "Choose two different times."); return; }
                    s.a = Model.between(from, to); done.run();
                } });
            } });
            else if (k.equals("days")) Pick.days(this, s.a, set(s, done));
            else if (Extensions.is(k)) Pick.options(this, CarSettings.label(s), new String[]{CarSettings.label(s), CarSettings.value(s)}, s.s.startsWith("!") ? 1 : 0,
                    new Pick.Int() { @Override public void set(int i) { s.s = i == 0 ? k : "!" + k; done.run(); } });
            else Pick.options(this, Text.conditionTitle(k), Text.conditionChoices(k), s.s.startsWith("!") ? 1 : 0,
                    new Pick.Int() { @Override public void set(int i) { s.s = i == 0 ? k : "!" + k; done.run(); } });
        }
        else if (y.equals("if")) {
            if (s.s.equals("night") || s.s.equals("day"))
                Pick.options(this, "Day or Night", new String[]{"If It's Night", "If It's Day"}, s.s.equals("day") ? 1 : 0, new Pick.Int() { @Override public void set(int i) {
                    s.s = i == 0 ? "night" : "day"; done.run();
                } });
            else {
                final Views.Segments way = ways(!s.s.equals("below")), from = new Views.Segments(this, Text.TEMP_FROM, Text.tempFrom(s.t));
                final Views.Slider degrees = outside(Math.round(s.a / 10f));
                Pick.sheet(this, "Outside Temperature", new Runnable() { @Override public void run() {
                    s.s = way.value == 0 ? "above" : "below"; s.a = degrees.value * 10; s.t = Text.TEMP_FROM_KEYS[from.value]; done.run();
                } }, from, way, degrees);
            }
        }
    }

    private static Views.Stepper.Show plain() { return new Views.Stepper.Show() { @Override public String text(int v) { return String.valueOf(v); } }; }

    private static Pick.Int set(final Model.Step s, final Runnable done) {
        return new Pick.Int() { @Override public void set(int v) { s.a = v; done.run(); } };
    }

    /** For a two-choice list: index 0 = {@code first}, 1 = {@code second}. */
    private static Pick.Int set(final Model.Step s, final Runnable done, final int first, final int second) {
        return new Pick.Int() { @Override public void set(int i) { s.a = i == 0 ? first : second; done.run(); } };
    }

    /** A car setting's or another app's action's value: a switch, a choice, a level, or nothing to ask. A new step starts at what the car has now. */
    private void pickSetting(final Model.Step s, int at, final Runnable done) {
        final CarSettings.Item x;
        if (s.type.equals("ext")) {
            Extensions.Item e = Extensions.find(this, Extensions.T_ACTION, s.s);
            if (e == null) { Notice.warn(this, Extensions.installed(this, s.s) ? "The app no longer offers that." : "That app isn't installed."); return; }
            x = CarSettings.Item.of(e);
        } else {
            x = CarSettings.find(this, s.s);
            if (x == null) { Notice.warn(this, "This car doesn't have that setting."); return; }
        }
        int v = at >= 0 ? x.start() : s.a;
        if (x.kind == CarSettings.ACTION) { CarSettings.fill(s, x, 0); done.run(); return; }
        if (x.kind == CarSettings.LEVEL) {
            Pick.number(this, x.label, x.min, x.max, x.step, v, new Views.Stepper.Show() {
                @Override public String text(int n) { return x.value(n); }
            }, new Pick.Int() { @Override public void set(int n) { CarSettings.fill(s, x, n); done.run(); } });
            return;
        }
        final int[] values = x.kind == CarSettings.SWITCH ? new int[]{1, 0} : x.values;
        String[] names = x.kind == CarSettings.SWITCH ? new String[]{"On", "Off"} : x.names;
        int sel = -1;
        for (int i = 0; i < values.length; i++) if (values[i] == v) sel = i;
        Pick.options(this, x.label, names, sel, new Pick.Int() { @Override public void set(int i) { CarSettings.fill(s, x, values[i]); done.run(); } });
    }

    private void pickApp(String title, String cur, final Pick.Chosen done) {
        final List<Apps.App> apps = Apps.list(this);
        String[] labels = new String[apps.size()];
        int sel = -1;
        for (int i = 0; i < labels.length; i++) {
            Apps.App x = apps.get(i);
            labels[i] = Lang.asIs(Lang.t(x.label));   // the step keeps the English name, so it follows the unit's language
            // a step saved before this list kept only the package
            if (x.key.equals(cur) || (sel < 0 && x.pkg().equals(cur))) sel = i;
        }
        if (labels.length == 0) { Notice.warn(this, "No apps found."); return; }
        Pick.options(this, title, labels, sel, new Pick.Int() { @Override public void set(int i) { done.set(apps.get(i)); } });
    }

    /** A star button starts routines only when it is set to Run Automations: offers to set it. */
    private void checkStar(final boolean wheel) {
        final String run = wheel ? StarKey.RUN_WHEEL : StarKey.RUN_HEAD;
        if (!Signals.onCar(this) || run.equals(StarKey.current(wheel))) return;
        new dev.ccnc.common.Popup(this, "Use This Button for Automations?", "It will stop doing what it does now.").buttons(new String[]{"Not Now", "Use Button"}, new dev.ccnc.common.Popup.Pick() {
            @Override public void onPick(int k) {
                if (k == 1 && !StarKey.set(EditorActivity.this, wheel, run)) Notice.warn(EditorActivity.this, "The button couldn't be changed.");
            }
        }).show();
    }
}
