package dev.ccnc.ev;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Notice;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;
import dev.ccnc.common.TempUnit;

/**
 * Popups that change one departure (time, days), the climate both share, or the off-peak hours. They edit a copy of the car's own data and
 * hand back the whole array, so everything that isn't on screen goes back as it was. Times go in 10-minute steps, as the
 * car keeps them. Layouts: {@link EvData.Snapshot}.
 */
final class ScheduleEditor {
    interface Save { void save(int[] data); }

    /** What the scheduled climate can be set to here: raw 6..26 is 17-27 \u00b0C or 62-82 \u00b0F. */
    private static final int RAW_MIN = 6, RAW_MAX = 26;

    private final Activity a;
    private final int[] d;
    private final Save done;
    private final float dp;

    private ScheduleEditor(Activity a, int[] data, Save done) {
        this.a = a;
        d = data.clone();
        this.done = done;
        dp = a.getResources().getDisplayMetrics().density;
    }

    static void departure(Activity a, int[] data, int which, Save done) {
        ScheduleEditor e = new ScheduleEditor(a, data, done);
        int o = which * 10;
        boolean set = data[o + 9] == 1;
        int days = 0;
        for (int i = 0; i < 7; i++) days += e.d[o + 2 + i] == 1 ? 1 : 0;
        if (e.d[o] > 23 || e.d[o + 1] > 5 || !set && days == 0) { e.d[o] = 7; e.d[o + 1] = 3; }   // never set: 31:70 or all zero
        if (days == 0) for (int i = 0; i < 7; i++) e.d[o + 2 + i] = i < 5 ? 1 : 0;   // the car needs a day: weekdays
        e.showDeparture(which, set);
    }

    static void climate(Activity a, int[] data, Save done) {
        ScheduleEditor e = new ScheduleEditor(a, data, done);
        int c = EvData.CLIMATE;
        // Temperatures in the unit the driver uses.
        Boolean f = null;
        try { f = TempUnit.fahrenheit(a); } catch (Throwable ignored) { }
        boolean wasF = e.d[c + 2] == 1, useF = f != null ? f : wasF;
        int raw = e.d[c + 1];
        if (raw < 2 || raw > 36) raw = useF ? 19 : 20;   // 75 \u00b0F / 24 \u00b0C, the stock default
        else if (useF != wasF) raw = useF ? Math.round((14 + raw * 0.5f) * 9 / 5 + 32) - 56 : Math.round(((56 + raw - 32) * 5 / 9f - 14) * 2);
        e.d[c + 1] = raw;
        e.d[c + 2] = useF ? 1 : 0;
        e.showClimate();
    }

    static void offPeak(Activity a, int[] data, Save done) {
        ScheduleEditor e = new ScheduleEditor(a, data, done);
        if (e.d[0] > 23 || e.d[1] > 5) { e.d[0] = 23; e.d[1] = 0; }
        if (e.d[2] > 23 || e.d[3] > 5) { e.d[2] = 6; e.d[3] = 0; }
        e.showOffPeak();
    }

    // ---- departure ---------------------------------------------------------------------------

    private void showDeparture(final int which, final boolean set) {
        final int o = which * 10;
        LinearLayout box = column();
        box.addView(row("Time", timeStepper(o)));

        LinearLayout days = line();
        final TextView[] chips = new TextView[7];
        for (int i = 0; i < 7; i++) {
            final int k = i;
            chips[i] = chip(EvView.DAY[i]);
            select(chips[i], d[o + 2 + i] == 1);
            chips[i].setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Chrome.beep(a);
                int on = 0;
                for (int j = 0; j < 7; j++) on += d[o + 2 + j] == 1 ? 1 : 0;
                if (d[o + 2 + k] == 1 && on == 1) { Notice.show(a, "Choose at least one day."); return; }
                d[o + 2 + k] = d[o + 2 + k] == 1 ? 0 : 1;
                select(chips[k], d[o + 2 + k] == 1);
            } });
            add(days, chips[i], i == 0 ? 0 : 6);
        }
        box.addView(row("Repeat", days));

        new Popup(a, dev.ccnc.common.Lang.f("Departure {}", which + 1), null).view(box).buttons(set ? new String[]{"Turn Off", "Save"} : new String[]{"Save"}, new Popup.Pick() {
            @Override public void onPick(int i) {
                boolean off = set && i == 0;
                d[o + 9] = off ? 0 : 1;
                if (!off && clash()) {
                    showDeparture(which, set);
                    Notice.warn(a, dev.ccnc.common.Lang.f("Departure {} is already set for this day and time.", 2 - which));
                    return;
                }
                done.save(d);
            }
        }).show();
    }

    // ---- climate -------------------------------------------------------------------------------

    private void showClimate() {
        final int c = EvData.CLIMATE;
        LinearLayout box = column();
        LinearLayout climate = line();
        final TextView on = chip(""), defog = chip("Front Defog"), minus = round("\u2212"), temp = big(""), plus = round("+");
        final Runnable show = new Runnable() { @Override public void run() {
            boolean is = d[c] == 1;
            on.setText(dev.ccnc.common.Lang.part(is ? "On" : "Off"));
            select(on, is);
            select(defog, d[c + 3] == 1);
            temp.setText(d[c + 2] == 1 ? (56 + d[c + 1]) + "\u00b0F" : String.format(Locale.US, "%.1f\u00b0C", 14 + d[c + 1] * 0.5f));
            for (View v : new View[]{defog, minus, temp, plus}) { v.setAlpha(is ? 1f : 0.35f); v.setEnabled(is); }
        } };
        on.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); d[c] = d[c] == 1 ? 0 : 1; show.run(); } });
        defog.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); d[c + 3] = d[c + 3] == 1 ? 0 : 1; show.run(); } });
        minus.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { step(c + 1, -1); show.run(); } });
        plus.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { step(c + 1, 1); show.run(); } });
        add(climate, minus, 0);
        climate.addView(temp, new LinearLayout.LayoutParams(px(104), -2));
        climate.addView(plus);
        show.run();
        box.addView(row("Climate Before Departure", on));
        box.addView(row("Temperature", climate));
        box.addView(row("Defog", defog));
        new Popup(a, "Scheduled Climate", null).view(box).buttons(new String[]{"Save"}, new Popup.Pick() {
            @Override public void onPick(int i) { done.save(d); }
        }).show();
    }

    private void step(int i, int by) {
        Chrome.beep(a);
        if (by < 0 ? d[i] > RAW_MIN : d[i] < RAW_MAX) d[i] += by;   // a value from outside the range only moves towards it
    }

    /** Both departures set for the same time on a shared day: the stock app refuses that. */
    private boolean clash() {
        if (d[9] != 1 || d[19] != 1 || d[0] != d[10] || d[1] != d[11]) return false;
        for (int i = 2; i < 9; i++) if (d[i] == 1 && d[10 + i] == 1) return true;
        return false;
    }

    // ---- off-peak hours ------------------------------------------------------------------------

    private void showOffPeak() {
        LinearLayout box = column();
        final int[] modes = {EvData.OFF_NONE, EvData.OFF_FIRST, EvData.OFF_ONLY};
        final TextView[] chips = {chip("Off"), chip("Prioritize"), chip("Only Off-peak")};
        LinearLayout mode = line();
        for (int i = 0; i < 3; i++) {
            final int k = i;
            select(chips[i], d[8] == modes[i]);
            chips[i].setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Chrome.beep(a);
                d[8] = modes[k];
                for (int j = 0; j < 3; j++) select(chips[j], j == k);
            } });
            add(mode, chips[i], i == 0 ? 0 : 8);
        }
        box.addView(row("Off-peak Charging", mode));
        box.addView(row("Start Time", timeStepper(0)));
        box.addView(row("End Time", timeStepper(2)));
        new Popup(a, "Off-peak Hours", null).view(box).buttons(new String[]{"Save"}, new Popup.Pick() {
            @Override public void onPick(int i) {
                if (d[8] != EvData.OFF_NONE && d[0] == d[2] && d[1] == d[3]) {
                    showOffPeak();
                    Notice.warn(a, "The start and end times can't be the same.");
                    return;
                }
                done.save(d);
            }
        }).show();
    }

    // ---- pieces ----------------------------------------------------------------------------------

    /** - hour + and - minutes +, for d[i] (hour) and d[i + 1] (tens of minutes); the minutes wrap within the hour. */
    private LinearLayout timeStepper(final int i) {
        LinearLayout l = line();
        final TextView time = big("");
        final Runnable show = new Runnable() { @Override public void run() { time.setText(EvView.time(a, d[i], d[i + 1] * 10)); } };
        TextView[] b = {round("\u2212"), round("+"), round("\u2212"), round("+")};
        for (int n = 0; n < 4; n++) {
            final int at = n < 2 ? i : i + 1, size = n < 2 ? 24 : 6, by = n % 2 == 0 ? -1 : 1;
            b[n].setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Chrome.beep(a);
                d[at] = (d[at] + by + size) % size;
                show.run();
            } });
        }
        l.addView(small("Hour"));
        add(l, b[0], 10);
        add(l, b[1], 8);
        l.addView(time, new LinearLayout.LayoutParams(px(150), -2));
        l.addView(b[2]);
        add(l, b[3], 8);
        add(l, small("Min"), 10);
        show.run();
        return l;
    }

    private int px(float v) { return Math.round(v * dp); }

    private LinearLayout column() { LinearLayout l = new LinearLayout(a); l.setOrientation(LinearLayout.VERTICAL); return l; }

    private LinearLayout line() { LinearLayout l = new LinearLayout(a); l.setGravity(Gravity.CENTER_VERTICAL); return l; }

    private static void addTo(LinearLayout l, View v, int left) {
        LinearLayout.LayoutParams lp = v.getLayoutParams() instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) v.getLayoutParams() : new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = left;
        l.addView(v, lp);
    }

    private void add(LinearLayout l, View v, int leftDp) { addTo(l, v, px(leftDp)); }

    private LinearLayout row(String label, View control) {
        LinearLayout l = line();
        l.setMinimumHeight(px(66));
        l.addView(text(label, 18, Palette.SUBTEXT, Fonts.REGULAR), new LinearLayout.LayoutParams(0, -2, 1f));
        l.addView(control);
        return l;
    }

    private TextView text(String t, float size, int color, int face) {
        TextView v = new TextView(a);
        v.setText(dev.ccnc.common.Lang.part(t));
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Fonts.get(a, face));
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setSoundEffectsEnabled(false);
        v.setSingleLine(true);
        return v;
    }

    private TextView small(String t) { return text(t, 14, Palette.SUBTEXT, Fonts.REGULAR); }

    private TextView big(String t) { TextView v = text(t, 24, Palette.TEXT, Fonts.SEMIBOLD); v.setGravity(Gravity.CENTER); return v; }

    private TextView chip(String t) {
        TextView v = text(t, 16, Palette.TEXT, Fonts.SEMIBOLD);
        v.setGravity(Gravity.CENTER);
        v.setMinWidth(px(62));
        v.setPadding(px(12), 0, px(12), 0);
        v.setLayoutParams(new LinearLayout.LayoutParams(-2, px(46)));
        return v;
    }

    private TextView round(String t) {
        TextView v = text(t, 24, Palette.TEXT, Fonts.SEMIBOLD);
        v.setGravity(Gravity.CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(px(48), px(48)));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(Popup.softFill());
        v.setBackgroundDrawable(g);
        return v;
    }

    private void select(TextView v, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(23 * dp);
        g.setColor(on ? Popup.mainColor() : Popup.softFill());
        int l = v.getPaddingLeft(), r = v.getPaddingRight();
        v.setBackgroundDrawable(g);
        v.setPadding(l, 0, r, 0);
        v.setTextColor(!on ? Palette.TEXT : Palette.on(Popup.mainColor()));   // as Popup's buttons
    }
}
