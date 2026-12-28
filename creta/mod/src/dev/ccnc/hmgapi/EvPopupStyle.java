package dev.ccnc.hmgapi;

import android.app.Activity;
import android.app.Application;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.util.ArrayList;

/** Style only the factory EV3 panels on 260902. No replacement window or warning dispatch. */
final class EvPopupStyle implements Application.ActivityLifecycleCallbacks {
    static final String PACKAGE = "com.hkmc.daudio.app.ev3";
    private static final String PREFIX = PACKAGE + ".service.popup.";
    private static final int[][] STATES = {
        {-android.R.attr.state_enabled}, {android.R.attr.state_pressed},
        {android.R.attr.state_focused}, {android.R.attr.state_selected}, {}
    };

    public void onActivityResumed(Activity a) {
        try {
            String name = a.getClass().getName();
            boolean low = (PREFIX + "LowBatteryActivity").equals(name);
            if (!low && !(PREFIX + "ChargingFaultPopupActivity").equals(name)
                    && !(PREFIX + "UsingClimateWarningActivity").equals(name)) return;
            if (!CcncHooks.on(a, "lowbattery")) return;
            // The activity window contains popup_empty_layout. EV3 keeps the separately
            // inflated dialog content in gl on these three firmware-specific classes.
            java.lang.reflect.Field content = a.getClass().getDeclaredField("gl");
            if (content.getType() != View.class) return;
            content.setAccessible(true);
            View dialog = (View) content.get(a);
            if (!(dialog instanceof ViewGroup)) return;
            int id = a.getResources().getIdentifier("text_eco_input_normal", "color", PACKAGE);
            if (id == 0) return;
            int color = a.getResources().getColor(id);
            if (color != 0xff62797f && color != 0xffffffff) return;
            boolean day = color == 0xff62797f;
            ArrayList<Edit> edits = new ArrayList<Edit>();
            if (low) {
                if (!panel(a, dialog, "low_battery_warning_layout", "lowbattery_button_ok", 8, 5, day, edits)
                        || !panel(a, dialog, "unable_to_start_vehicle_layout", "unable_to_start_ok", 3, 5, day, edits)) return;
            } else if (!panel(a, dialog, "batteryWarn", "button_ok", 1, 1, day, edits)) return;
            int i = 0;
            try {
                for (; i < edits.size(); i++) edits.get(i).apply(false);
            } catch (Throwable failure) {
                for (; i >= 0; i--) try { edits.get(i).apply(true); } catch (Throwable ignored) {}
                throw failure;
            }
            CcncHooks.log("EV warning styled " + a.getClass().getSimpleName());
        } catch (Throwable ignored) { /* never interrupt the factory lifecycle */ }
    }

    private static boolean panel(Activity a, View dialog, String root, String ok, int buttons, int labels,
                                 boolean day, ArrayList<Edit> edits) {
        int id = a.getResources().getIdentifier(root, "id", PACKAGE);
        int action = a.getResources().getIdentifier(ok, "id", PACKAGE);
        if (id == 0 || action == 0) return false;
        View v = dialog.findViewById(id);
        if (!(v instanceof ViewGroup) || !(v.findViewById(action) instanceof Button)) return false;
        edits.add(new Edit(v, shape(day ? 0xfaf5f8fa : 0xfa17212c, 22), null));
        int[] counts = new int[2];
        return collect((ViewGroup) v, day, edits, counts, 0)
                && counts[0] == buttons && counts[1] == labels;
    }

    private static boolean collect(ViewGroup parent, boolean day, ArrayList<Edit> edits, int[] counts, int depth) {
        if (depth > 5 || edits.size() > 32) return false;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View v = parent.getChildAt(i);
            if (v instanceof ViewGroup) {
                if (!collect((ViewGroup) v, day, edits, counts, depth + 1)) return false;
            } else if (v instanceof Button) {
                counts[0]++;
                StateListDrawable bg = new StateListDrawable();
                int[] fills = {0xff455564, 0xff96daff, 0xff74cdfa, 0xff74cdfa, 0xff4fb3e8};
                for (int j = 0; j < STATES.length; j++) bg.addState(STATES[j], shape(fills[j], 12));
                edits.add(new Edit(v, bg, new ColorStateList(STATES, new int[]{
                        0xffdee6ec, 0xff0b1117, 0xff0b1117, 0xff0b1117, 0xff0b1117})));
            } else if (v instanceof TextView) {
                counts[1]++;
                TextView t = (TextView) v;
                // Leave severity colours, the gauge and any stateful labels under EV3's control.
                int c = t.getCurrentTextColor();
                if (t.getTextColors().isStateful()) continue;
                if (c == 0xff62797f || c == 0xff6a6a6a || c == 0xff888888 || c == 0xffffffff)
                    edits.add(new Edit(v, null, ColorStateList.valueOf(day ? 0xff16212a : 0xffffffff)));
                else if (c == 0xff42a3ff && day)
                    edits.add(new Edit(v, null, ColorStateList.valueOf(0xff00618a)));
            }
        }
        return true;
    }

    private static Drawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private static final class Edit {
        final View view;
        final Drawable original, replacement;
        final ColorStateList text, oldText;
        final int left, top, right, bottom;
        Edit(View v, Drawable bg, ColorStateList ink) {
            view = v;
            original = v.getBackground();
            replacement = bg;
            text = ink;
            oldText = ink == null ? null : ((TextView) v).getTextColors();
            left = v.getPaddingLeft();
            top = v.getPaddingTop();
            right = v.getPaddingRight();
            bottom = v.getPaddingBottom();
        }
        void apply(boolean restore) {
            if (replacement != null) {
                view.setBackground(restore ? original : replacement);
                view.setPadding(left, top, right, bottom);
            }
            if (text != null) ((TextView) view).setTextColor(restore ? oldText : text);
        }
    }

    public void onActivityCreated(Activity a, Bundle b) {}
    public void onActivityStarted(Activity a) {}
    public void onActivityPaused(Activity a) {}
    public void onActivityStopped(Activity a) {}
    public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    public void onActivityDestroyed(Activity a) {}
}
