package dev.ccnc.automation;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import dev.ccnc.common.Art;
import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;
import dev.ccnc.common.Profiles;
import dev.ccnc.common.Themes;
import dev.ccnc.common.menu.Look;

/**
 * The routine list: one card per routine of the active profile (what starts it, its first steps, when it last ran,
 * an on / off switch), then New Routine. Tap a card to edit it; hold it for Run Now, Duplicate and Delete. In the
 * emulator the bottom row has Demo, which fakes the triggers only a car can give.
 */
public final class MainActivity extends Activity {
    private static final int CARD_W = 420, CARD_H = 430, GAP = 24;
    private static final List<WeakReference<MainActivity>> open = new ArrayList<WeakReference<MainActivity>>();

    private LinearLayout row;
    private int profile;
    private Object watch;

    /** A routine ran: redraw the lists that are open (their "Ran" line). Main thread. */
    static void refreshAll() {
        for (WeakReference<MainActivity> w : new ArrayList<WeakReference<MainActivity>>(open)) {
            MainActivity m = w.get();
            if (m != null && !m.isFinishing()) m.fill();
        }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        App.init(this);
        Themes.apply(this);
        Runner.start(this);
        dev.ccnc.common.Extensions.refresh(this, true, null);   // so a new app's triggers and steps are there when a routine is edited
        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout bar = Chrome.topBar(this, "Automation");
        col.addView(bar);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -1);
        blp.leftMargin = 14;
        bar.addView(new Beta(this), blp);
        if (!Signals.onCar(this)) bar.addView(demoButton(), new LinearLayout.LayoutParams(-2, -1));   // emulator only
        HorizontalScrollView sc = new HorizontalScrollView(this);
        sc.setHorizontalScrollBarEnabled(false);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        row = new LinearLayout(this);
        // the first card starts just in from the screen's edge (the back / home pill under it is flush); the row
        // scrolls under both edges and the fifth card peeks in at the right
        row.setPadding(GAP, 34, 64 - GAP / 2, 0);
        sc.addView(row);
        col.addView(sc, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        open.add(new WeakReference<MainActivity>(this));
        watch = Profiles.watch(this, new Profiles.Listener() { @Override public void onProfilesChanged() { fill(); } });
        Chrome.action(this, this, "New Routine", false, new Runnable() { @Override public void run() { edit(0); } });
    }

    @Override protected void onResume() {
        super.onResume();
        Themes.apply(this);
        App.unit();   // back from Setup: the unit may have changed
        fill();
    }

    @Override protected void onDestroy() {
        Chrome.clearAction(this, this);
        if (watch != null) Profiles.unwatch(this, watch);
        for (int i = open.size() - 1; i >= 0; i--) if (open.get(i).get() == null || open.get(i).get() == this) open.remove(i);
        super.onDestroy();
    }

    void fill() {
        profile = Store.profile(this);
        row.removeAllViews();
        for (final Model.Routine r : Store.visible(this, profile)) row.addView(new Card(this, r), lp(row.getChildCount() == 0));
        if (row.getChildCount() == 0) row.addView(new NewCard(this), lp(true));   // the empty list; otherwise New Routine is the bottom button
    }

    private static LinearLayout.LayoutParams lp(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(CARD_W, CARD_H);
        lp.leftMargin = first ? 0 : GAP / 2;
        lp.rightMargin = GAP / 2;
        return lp;
    }

    /** BETA chip beside the title: accent outline and text, centred on the title line. In this app only. */
    static final class Beta extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private static final float H = 30f, PAD = 12f;
        Beta(Context c) {
            super(c);
            p.setTypeface(Fonts.get(c, Fonts.SEMIBOLD));
            p.setTextSize(17f);
        }
        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension((int) Math.ceil(p.measureText("BETA") + PAD * 2 + 2), getDefaultSize(0, h));
        }
        @Override protected void onDraw(Canvas c) {
            float cy = getHeight() / 2f;
            r.set(1, cy - H / 2, getWidth() - 1, cy + H / 2);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(Palette.alpha(Palette.ACCENT, 0xB3));
            c.drawRoundRect(r, H / 2, H / 2, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Palette.ACCENT);
            Paint.FontMetrics fm = p.getFontMetrics();
            c.drawText("BETA", PAD + 1, cy - (fm.ascent + fm.descent) / 2, p);
        }
    }

    /** Demo (off the car): fires a trigger by hand, next to the title, so the bottom button stays New Routine. */
    private View demoButton() {
        android.widget.TextView t = new android.widget.TextView(this);
        t.setText("Demo");
        t.setTextSize(18f);
        t.setTextColor(Look.sub());
        t.setTypeface(Fonts.get(this, Fonts.SEMIBOLD));
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
        t.setPadding(40, 0, 40, 0);
        t.setSoundEffectsEnabled(false);
        t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(MainActivity.this); demo(); } });
        return t;
    }

    void edit(long id) { startActivity(new Intent(this, EditorActivity.class).putExtra("id", id).putExtra("profile", profile)); }

    private void menu(final Model.Routine r) {
        new Popup(this, r.title(), null).options(new String[]{"Run Now", "Duplicate", "Delete"}, -1, new Popup.Pick() {
            @Override public void onPick(int i) {
                if (i == 0) { Runner.runNow(MainActivity.this, r.id); dev.ccnc.common.Notice.show(MainActivity.this, "Running “" + r.title() + "”."); }
                else if (i == 1) {
                    for (Model.Step step : r.steps) if (!AutomationPolicy.supports(step.type)) {
                        dev.ccnc.common.Notice.warn(MainActivity.this, "Remove unsupported steps before duplicating.");
                        return;
                    }
                    Model.Routine c = r.copy();
                    c.id = 0;
                    if (!c.name.trim().isEmpty()) c.name = c.name.trim() + " Copy";
                    Store.put(MainActivity.this, Store.listOf(c, profile), c);
                    fill();
                } else if (i == 2) {
                    new Popup(MainActivity.this, "Delete “" + r.title() + "”?", null).buttons(new String[]{"Cancel", "Delete"}, new Popup.Pick() {
                        @Override public void onPick(int k) { if (k == 1) { Store.remove(MainActivity.this, Store.listOf(r, profile), r.id); fill(); } }
                    }).show();
                }
            }
        }).show();
    }

    // ---- demo (emulator) ----

    private static final Object[][] DEMO = {
            {"car_on", 1, "Car Turned On"}, {"profile", 1, "Profile Chosen"},
            {"gear", 0, "Shift Out of P"}, {"gear", 1, "Shift Into P"},
            {"carplay", 1, "Connect CarPlay"}, {"carplay", 0, "Disconnect CarPlay"},
            {"aa", 1, "Connect Android Auto"}, {"bt", 1, "Connect Phone"},
            {"car_off", 0, "Turn the Car Off"}, {"reverse", 1, "Shift Into Reverse"},
            {"charge", 1, "Start AC Charging"}, {"charge", 2, "Start DC Fast Charging"}, {"charge", 0, "Stop Charging"},
            {"belt_driver", 1, "Engage Driver Seatbelt"}, {"belt_driver", 0, "Disengage Driver Seatbelt"},
            {"belt_passenger", 1, "Engage Passenger Seatbelt"}, {"belt_passenger", 0, "Disengage Passenger Seatbelt"},
            {"soc", 80, "Battery 80%"}, {"soc", 15, "Battery 15%"}, {"range", 40, "Range 40"}, {"range", 250, "Range 250"},
            {"call", 1, "Start a Call"}, {"call", 0, "End a Call"},
            {"source", 0x2, "Switch to FM"}, {"source", 0x36, "Switch to Bluetooth Audio"},
            {"navi", 1, "Start Navigation"}, {"navi", 2, "Arrive at Destination"},
            {"wifi", 1, "Connect Wi-Fi"}, {"wifi", 0, "Disconnect Wi-Fi"}, {"usb", 1, "Plug In a USB Drive"},
            {"valet", 1, "Valet Mode On"}, {"valet", 0, "Valet Mode Off"},
            {"daynight", 1, "Make It Night"}, {"daynight", 0, "Make It Day"},
            {"outside", -5, "Outside −5°C"}, {"outside", 30, "Outside 30°C"},
            {"place", 1, "Arrive at a Place"}, {"place", 0, "Leave a Place"},
            {"time", 1, "Reach a Routine's Time"},
    };

    private void demo() {
        String[] labels = new String[DEMO.length];
        for (int i = 0; i < DEMO.length; i++) labels[i] = (String) DEMO[i][2];
        new Popup(this, "Demo Trigger", null).options(labels, -1, new Popup.Pick() {
            @Override public void onPick(int i) {
                Runner.demo(MainActivity.this, (String) DEMO[i][0], (Integer) DEMO[i][1]);
                dev.ccnc.common.Notice.show(MainActivity.this, DEMO[i][2] + ".");
            }
        }).show();
    }

    // ---- cards ----

    private static void card(Canvas c, Paint p, float w, float h, boolean pressed) {
        RectF r = new RectF(1, 1, w - 1, h - 1);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Palette.CARD);
        c.drawRoundRect(r, 28, 28, p);
        if (pressed) { p.setColor(Palette.PRESS); c.drawRoundRect(r, 28, 28, p); }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(Palette.BORDER);
        c.drawRoundRect(r, 28, 28, p);
    }

    private final class Card extends View {
        private final Model.Routine r;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF sw = new RectF();
        private boolean onSwitch;

        Card(Context c, final Model.Routine r) {
            super(c);
            this.r = r;
            setClickable(true);
            setLongClickable(true);
            setSoundEffectsEnabled(false);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                Chrome.beep(getContext());
                if (onSwitch) {
                    r.on = !r.on;
                    Store.put(getContext(), Store.listOf(r, profile), r);
                    invalidate();
                } else edit(r.id);
            } });
            setOnLongClickListener(new OnLongClickListener() { @Override public boolean onLongClick(View v) { menu(r); return true; } });
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) onSwitch = sw.contains(e.getX(), e.getY());
            boolean h = super.onTouchEvent(e);
            invalidate();
            return h;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), x = 40;
            card(c, p, w, h, isPressed() && !onSwitch);
            Views.drawIcon(getContext(), c, Text.icon(r.when), new RectF(x - 6, 32, x + 78, 116), bmp, 0);
            sw.set(w - 40 - 92 - 20, 46 - 20, w - 20, 46 + 48 + 20);
            Views.drawSwitch(c, p, w - 40 - 92, 46, r.on);
            float a = r.on ? 1f : 0.5f;
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
            p.setTextSize(36);
            while (p.getTextSize() > 28 && p.measureText(r.title()) > w - 2 * x) p.setTextSize(p.getTextSize() - 1);   // long titles shrink a little first
            p.setColor(Palette.alpha(Look.fg(), (int) (255 * a)));
            c.drawText(Views.fit(p, r.title(), w - 2 * x), x, 166, p);
            p.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
            p.setTextSize(26);
            p.setColor(Palette.alpha(Palette.ACCENT, (int) (255 * a)));
            String when = Text.trigger(r.when) + (r.when.delay > 0 ? " · " + Text.delay(r.when.delay) : "");
            if (!r.name.trim().isEmpty()) c.drawText(Views.fit(p, when, w - 2 * x), x, 206, p);
            float y = r.name.trim().isEmpty() ? 220 : 262;
            p.setTextSize(28);
            int shown = 0;
            List<Model.Step> lines = new ArrayList<Model.Step>();
            for (int k = 0; k < r.steps.size(); k++) {
                Model.Step s = r.steps.get(k);
                if (s.type.equals("end")) continue;
                if (s.type.equals("else") && (k + 1 >= r.steps.size() || r.steps.get(k + 1).type.equals("end"))) continue;   // empty Otherwise
                lines.add(s);
            }
            for (Model.Step s : lines) {
                int left = lines.size() - shown;
                if (left > 1 && y + 44 > h - 76) {   // no room for the rest: say how many more
                    p.setColor(Palette.alpha(Look.sub(), (int) (255 * a)));
                    c.drawText("+" + left + " More", x, y, p);
                    break;
                }
                p.setColor(Palette.alpha(Look.sub(), (int) (255 * a)));
                c.drawCircle(x + 6, y - 9, 4, p);
                p.setColor(Palette.alpha(Look.fg(), (int) (230 * a)));
                c.drawText(Views.fit(p, Text.brief(s), w - 2 * x - 24), x + 24, y, p);
                y += 44;
                shown++;
            }
            if (r.steps.isEmpty()) { p.setColor(Look.sub()); c.drawText("No Steps Yet", x, y, p); }
            String ran = Runner.lastRun(getContext(), r.id);
            if (r.all) ran = ran == null ? "All Profiles" : "All Profiles · " + ran;
            if (ran != null) {
                p.setTextSize(24);
                p.setColor(Look.sub());
                c.drawText(Views.fit(p, ran, w - 2 * x), x, h - 34, p);
            }
        }
    }

    private final class NewCard extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        NewCard(Context c) {
            super(c);
            setClickable(true);
            setSoundEffectsEnabled(false);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { Chrome.beep(getContext()); edit(0); } });
        }

        @Override public boolean onTouchEvent(MotionEvent e) { boolean h = super.onTouchEvent(e); invalidate(); return h; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (isPressed()) { p.setStyle(Paint.Style.FILL); p.setColor(Palette.PRESS); c.drawRoundRect(new RectF(1, 1, w - 1, h - 1), 28, 28, p); }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setColor(Palette.alpha(Look.fg(), 0x66));
            p.setPathEffect(new DashPathEffect(new float[]{16, 12}, 0));
            c.drawRoundRect(new RectF(2, 2, w - 2, h - 2), 28, 28, p);
            p.setPathEffect(null);
            p.setStrokeWidth(5);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(Palette.ACCENT);
            float cx = w / 2, cy = h / 2 - 30;
            c.drawLine(cx - 34, cy, cx + 34, cy, p);
            c.drawLine(cx, cy - 34, cx, cy + 34, p);
            p.setStyle(Paint.Style.FILL);
            p.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
            p.setTextSize(34);
            p.setColor(Look.fg());
            String t = "New Routine";
            c.drawText(t, cx - p.measureText(t) / 2, cy + 100, p);
        }
    }
}
