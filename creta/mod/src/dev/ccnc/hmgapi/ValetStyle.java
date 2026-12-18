package dev.ccnc.hmgapi;

import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.RelativeLayout;
import android.widget.TextView;
import hmgapi.hook.MethodHook;
import hmgapi.hook.ModContext;

/** Cosmetic changes on the three stock VRM locks, SU2IEV India 260902.
 * Keep all original controls, PIN indicators, text, touch and accessibility handlers. */
final class ValetStyle {
    static final String PACKAGE = "com.hkmc.telematics.apps.Vrm.main";
    private static final String[] METRICS = {"valet_mode_on", "valet_ign_off",
        "valet_driving_distance", "valet_driving_time", "valet_top_speed"};
    private static final String[] KEYS = {"one","two","three","four","five","six",
        "seven","eight","nine","zero","clear"};
    private static final int AMBER = 0xffe8a33d, WHITE = 0xfff8f9fc;
    private static final int[][] STATES = {{-android.R.attr.state_enabled},
        {android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}};

    static void install(ModContext m) {
        m.hook(null, "framework.WindowManagerImpl.addView", new MethodHook() {
            @Override protected void afterHookedMethod(Param p) {
                try {
                    if (p.hasThrowable() || !(p.args[1] instanceof WindowManager.LayoutParams)
                            || ((WindowManager.LayoutParams)p.args[1]).type != 2032
                            || !(p.args[0] instanceof View)) return;
                    View root = (View)p.args[0];
                    if (root.getParent() == null || !PACKAGE.equals(root.getContext().getPackageName())
                            || !CcncHooks.on(root.getContext(), "valet")) return;
                    style(root);
                } catch (Throwable ignored) { /* No window contents in logs. */ }
            }
        });
    }

    private static View find(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", PACKAGE);
        return id == 0 ? null : root.findViewById(id);
    }

    private static void style(View root) {
        View title = find(root, "RelativeLayout_titleBarArea");
        if (!(title instanceof RelativeLayout) || !(title.getParent() instanceof RelativeLayout)) return;
        View panel = (View)title.getParent();
        View heading = find(title, "textView1"), guide = find(panel, "main_msg");
        if (!(heading instanceof TextView) || !(guide instanceof TextView)) return;
        TextView[] values = new TextView[METRICS.length], labels = new TextView[METRICS.length];
        for (int i = 0; i < METRICS.length; i++) {
            View value = find(panel, METRICS[i]), label = find(panel, METRICS[i] + "_txt");
            if (!(value instanceof TextView) || !(label instanceof TextView)) return;
            values[i] = (TextView)value;
            labels[i] = (TextView)label;
        }
        boolean keypad = find(panel, "ime_bg") != null;
        View message = find(panel, "main_block_msg");
        if (keypad == (message instanceof TextView)) return;
        Button[] buttons = new Button[keypad ? KEYS.length : 0];
        for (int i = 0; i < buttons.length; i++) {
            View key = find(panel, "btn_" + KEYS[i]);
            if (!(key instanceof Button)) return;
            buttons[i] = (Button)key;
        }
        panel.setBackgroundColor(0xff10151f);
        title.setBackgroundColor(0xff1b2331);
        ((TextView)heading).setTextColor(AMBER);
        ((TextView)guide).setTextColor(WHITE);
        if (message instanceof TextView) ((TextView)message).setTextColor(AMBER);
        for (int i = 0; i < METRICS.length; i++) {
            values[i].setTextColor(WHITE);
            labels[i].setTextColor(0xffb9cbe3);
        }
        for (Button key : buttons) styleKey(key);
    }

    private static void styleKey(Button key) {
        // Preserve the factory touch target, including any minimum supplied by a nine-patch.
        Drawable old = key.getBackground();
        int left = key.getPaddingLeft(), top = key.getPaddingTop();
        int right = key.getPaddingRight(), bottom = key.getPaddingBottom();
        int[] bg = {0xff202530, AMBER, 0xff445574, 0xff2b3546};
        StateListDrawable states = new StateListDrawable();
        for (int i = 0; i < bg.length; i++) {
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(8 * key.getResources().getDisplayMetrics().density);
            shape.setColor(bg[i]);
            if (old != null) shape.setSize(old.getMinimumWidth(), old.getMinimumHeight());
            states.addState(STATES[i], shape);
        }
        key.setBackground(states);
        key.setPadding(left, top, right, bottom);
        key.setTextColor(new ColorStateList(STATES, new int[]{0xff9ba7b9, 0xff10151f, WHITE, WHITE}));
    }
}
