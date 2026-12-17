package dev.ccnc.automation;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;

/** The editor's popups: a list, a number, a time, weekdays and text. Each calls back only when the driver confirms. */
final class Pick {
    private Pick() {}

    interface Int { void set(int v); }
    interface Str { void set(String s); }

    static void options(Activity a, String title, String[] labels, int selected, final Int done) {
        new Popup(a, title, null).options(labels, selected, new Popup.Pick() { @Override public void onPick(int i) { done.set(i); } }).show();
    }

    static void number(Activity a, String title, int min, int max, int step, int value, Views.Stepper.Show show, final Int done) {
        final Views.Stepper s = new Views.Stepper(a, min, max, step, value, show);
        new Popup(a, title, null).view(pad(a, s)).buttons(new String[]{"Cancel", "Done"}, new Popup.Pick() {
            @Override public void onPick(int i) { if (i == 1) done.set(s.value); }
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
    static void time(Activity a, int minute, final Int done) {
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
        new Popup(a, "Time", null).view(pad(a, row)).buttons(new String[]{"Cancel", "Done"}, new Popup.Pick() {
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
            g.setColor(on ? Palette.ACCENT : Popup.softFill());
            chips[d].setBackgroundDrawable(g);
            chips[d].setTextColor(on && Palette.lum(Palette.ACCENT) > 0.55f ? 0xFF0B1117 : Palette.TEXT);
        }
    }

    static void text(Activity a, String title, String value, int maxLen, final Str done) {
        final EditText e = new EditText(a);
        e.setText(value == null ? "" : value);
        e.setSelection(e.getText().length());
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);   // the popup stays in view
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLen)});
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 32);
        e.setTextColor(Palette.TEXT);
        e.setTypeface(Fonts.get(a, Fonts.REGULAR));
        e.setPadding(24, 18, 24, 18);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(16);
        g.setColor(Popup.softFill());
        e.setBackgroundDrawable(g);
        Popup p = new Popup(a, title, null).view(e).buttons(new String[]{"Cancel", "Done"}, new Popup.Pick() {
            @Override public void onPick(int i) { if (i == 1) done.set(e.getText().toString().trim()); }
        });
        // the keyboard comes up with the popup, on the field
        p.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        e.requestFocus();
        p.show();
    }
}
