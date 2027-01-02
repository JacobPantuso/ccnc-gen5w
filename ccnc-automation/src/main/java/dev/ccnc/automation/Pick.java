package dev.ccnc.automation;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Keyboard;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;

/** The editor's popups: a list, a number, a time, weekdays and text. Each calls back only when the driver confirms. */
final class Pick {
    private Pick() {}

    interface Int { void set(int v); }
    interface Chosen { void set(Apps.App x); }
    interface Str { void set(String s); }

    static void options(Activity a, String title, String[] labels, int selected, final Int done) {
        new Popup(a, title, null).options(labels, selected, new Popup.Pick() { @Override public void onPick(int i) { done.set(i); } }).show();
    }

    static void number(Activity a, String title, int min, int max, int step, int value, Views.Stepper.Show show, final Int done) {
        final Views.Slider s = new Views.Slider(a, min, max, step, value, false, show);
        sheet(a, title, new Runnable() { @Override public void run() { done.set(s.value); } }, s);
    }

    /** Several controls in one popup, top to bottom; {@code done} reads them. */
    static void sheet(Activity a, String title, final Runnable done, View... controls) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, 10, 0, 10);
        for (int i = 0; i < controls.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lp.topMargin = 22;
            box.addView(controls[i], lp);
        }
        new Popup(a, title, null).view(box).buttons(new String[]{"Cancel", "Done"}, new Popup.Pick() {
            @Override public void onPick(int i) { if (i == 1) done.run(); }
        }).show();
    }

    private static View pad(Activity a, View v) {
        LinearLayout box = new LinearLayout(a);
        box.setGravity(Gravity.CENTER);
        box.setPadding(0, 20, 0, 10);
        box.addView(v);
        return box;
    }

    /** A time of day: hours and minutes (5-minute steps). */
    static void time(Activity a, int minute, Int done) { time(a, "Time", minute, done); }

    static void time(Activity a, String title, int minute, final Int done) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        final Views.Stepper hours = new Views.Stepper(a, 0, 23, 1, minute / 60, new Views.Stepper.Show() {
            @Override public String text(int v) { return Text.clock(v * 60).replace(":00", ""); }
        });
        final Views.Stepper mins = new Views.Stepper(a, 0, 55, 5, (minute % 60) / 5 * 5, new Views.Stepper.Show() {
            @Override public String text(int v) { return String.format(java.util.Locale.US, ":%02d", v); }
        });
        row.addView(hours);
        row.addView(mins);
        new Popup(a, title, null).view(pad(a, row)).buttons(new String[]{"Cancel", "Done"}, new Popup.Pick() {
            @Override public void onPick(int i) { if (i == 1) done.set(hours.value * 60 + mins.value); }
        }).show();
    }

    /** Weekdays as chips, Monday first; bit 0 = Sunday. */
    static void days(final Activity a, int mask, final Int done) {
        final int[] m = {mask == 0 ? 0x7f : mask & 0x7f};
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        final TextView[] chips = new TextView[7];
        for (int k = 1; k <= 7; k++) {
            final int d = k % 7;
            final TextView t = Views.text(a, Text.DAY[d], 28, Palette.TEXT, Fonts.SEMIBOLD);
            t.setGravity(Gravity.CENTER);
            chips[d] = t;
            t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Chrome.beep(a);
                m[0] ^= 1 << d;
                paint(chips, m[0]);
            } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(104, 84);
            lp.leftMargin = lp.rightMargin = 6;
            row.addView(t, lp);
        }
        paint(chips, m[0]);
        new Popup(a, "Days", null).view(pad(a, row)).buttons(new String[]{"Cancel", "Done"}, new Popup.Pick() {
            @Override public void onPick(int i) { if (i == 1) done.set(m[0] == 0 ? 0x7f : m[0]); }
        }).show();
    }

    private static void paint(TextView[] chips, int mask) {
        for (int d = 0; d < 7; d++) {
            boolean on = (mask & (1 << d)) != 0;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(42);
            g.setColor(on ? Popup.mainColor() : Popup.softFill());
            chips[d].setBackgroundDrawable(g);
            chips[d].setTextColor(on && Palette.lum(Popup.mainColor()) > 0.55f ? 0xFF0B1117 : Palette.TEXT);
        }
    }

    /** One line of text on ccNC's keyboard; done gets it trimmed. */
    static void text(Activity a, String title, String value, int maxLen, final Str done) {
        Keyboard.ask(a, title, value, maxLen, Keyboard.SENTENCES, new Keyboard.Done() {
            @Override public void onText(String s) { done.set(s); }
        });
    }
}
