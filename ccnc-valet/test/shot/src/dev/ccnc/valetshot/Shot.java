package dev.ccnc.valetshot;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.loader.ResourcesLoader;
import android.content.res.loader.ResourcesProvider;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;

/**
 * Renders the valet screens of a patched HKMC_TAppVRM.apk (its resources only, through a ResourcesLoader) as the stock
 * service shows them: inflate, the stock code's findViewById + casts, the texts it fills in, then draw at 1920x630
 * (240 dpi, 1280 dp wide), day and night. Writes PNGs and "OK"/"FAIL ..." lines to its files folder.
 */
public final class Shot extends Activity {
    static final String TAG = "valetshot";
    Resources res;
    String pkg;
    final StringBuilder log = new StringBuilder();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        File dir = getExternalFilesDir(null);
        try {
            ResourcesLoader loader = new ResourcesLoader();
            loader.addProvider(ResourcesProvider.loadFromApk(ParcelFileDescriptor.open(new File(dir, "vrm.apk"), ParcelFileDescriptor.MODE_READ_ONLY)));
            for (boolean night : new boolean[]{false, true}) {
                Configuration c = new Configuration(getResources().getConfiguration());
                c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | (night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
                c.densityDpi = 240; c.screenWidthDp = 1280; c.screenHeightDp = 420; c.smallestScreenWidthDp = 420;
                c.setLocale(Locale.US);
                Context ctx = createConfigurationContext(c);
                ctx.getResources().addLoaders(loader);
                res = ctx.getResources();
                pkg = res.getResourcePackageName(0x7f0300ba);
                String n = night ? "night" : "day";
                shot(ctx, dir, "pin-" + n, 0x7f0300ba, 0, false);
                shot(ctx, dir, "locked-" + n, 0x7f0300ba, 0, true);
                shot(ctx, dir, "remote-" + n, 0x7f0300c1, 1, false);
                shot(ctx, dir, "dk-" + n, 0x7f0300b8, 2, false);
                other(ctx, dir, "keypad-" + n);
            }
        } catch (Throwable t) {
            log.append("FAIL ").append(Log.getStackTraceString(t)).append('\n');
        }
        try {
            FileOutputStream o = new FileOutputStream(new File(dir, "result.txt"));
            o.write(log.toString().getBytes("UTF-8"));
            o.close();
        } catch (Exception ignored) {}
        finish();
    }

    int id(String type, String name) {
        int i = res.getIdentifier(name, type, pkg);
        if (i == 0) throw new IllegalStateException("no " + type + "/" + name);
        return i;
    }

    View v(View root, String name) {
        View x = root.findViewById(id("id", name));
        if (x == null) throw new IllegalStateException("findViewById " + name + " = null");
        return x;
    }

    String s(String name) { return res.getString(id("string", name)); }

    void shot(Context ctx, File dir, String name, int layout, int mode, boolean locked) throws Exception {
        FrameLayout host = new FrameLayout(ctx);
        View root = LayoutInflater.from(ctx).inflate(layout, host, false);
        host.addView(root);
        if (!(root instanceof ViewGroup)) throw new IllegalStateException("root isn't a ViewGroup");
        // the stock service's lookups and casts (ValetModeServiceNew)
        TextView on = (TextView) v(root, "valet_mode_on"), off = (TextView) v(root, "valet_ign_off"),
                dist = (TextView) v(root, "valet_driving_distance"), time = (TextView) v(root, "valet_driving_time"),
                top = (TextView) v(root, "valet_top_speed");
        for (String t : new String[]{"valet_mode_on_txt", "valet_ign_off_txt", "valet_driving_distance_txt", "valet_driving_time_txt", "valet_top_speed_txt"})
            ((TextView) v(root, t)).getText();
        TextView main = (TextView) v(root, "main_msg");
        on.setText("2:12 PM"); off.setText("2:31 PM"); dist.setText("3.4 km"); time.setText("9 min"); top.setText("42 km/h");
        if (mode == 0 || mode == 2) {
            for (TextView t : new TextView[]{time, dist}) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) t.getLayoutParams();
                lp.topMargin = 0;
                t.setLayoutParams(lp);
            }
        }
        String app = "MyHyundai with Bluelink";
        if (mode != 2) main.setText(s("valet_mode_on_text_line1") + "\n" + String.format(s("valet_mode_on_text_line2"), app));
        if (mode == 0) {
            GridLayout g = (GridLayout) v(root, "ime_bg");
            for (String k : new String[]{"btn_zero", "btn_one", "btn_two", "btn_three", "btn_four", "btn_five", "btn_six", "btn_seven", "btn_eight", "btn_nine", "btn_clear"})
                ((TextView) v(root, k)).getText();
            ImageButton del = (ImageButton) v(root, "btn_del");
            for (int i = 1; i <= 4; i++) {
                ImageView dot = (ImageView) v(root, "input_" + i);
                TextView et = (TextView) v(root, "edit_text" + i);
                if (i <= 2) { dot.setVisibility(View.VISIBLE); et.setVisibility(View.GONE); }
            }
            LinearLayout wrong = (LinearLayout) v(root, "wrong_layout"), valet = (LinearLayout) v(root, "valet_layout");
            TextView wm = (TextView) v(root, "wrong_message");
            if (locked) {
                valet.setVisibility(View.GONE);
                wrong.setVisibility(View.VISIBLE);
                wm.setText(String.format(s("valet_wrong_without_ccs_number"), app));
            } else {
                v(root, "btn_seven").setPressed(true);
            }
        } else {
            TextView block = (TextView) v(root, "main_block_msg");
            if (mode == 1) block.setText(String.format(s("valet_mode_screen_lock_msg"), app, app));
            else ((TextView) v(root, "btn_deactive")).getText();
        }
        // ValetModeServiceNew.eD() (USE_ECOGUI_COMMON, on for this unit): a 9 px shadow strip at 90 px from the top
        View shadow = new View(ctx);
        shadow.setBackground(res.getDrawable(id("drawable", "co_bg_status_shadow"), null));
        ((ViewGroup) root).addView(shadow, new ViewGroup.LayoutParams(-1, 9));
        shadow.setTranslationY(90);
        draw(host, dir, name);
    }

    /**
     * The other keypads share the art: a keypad at the stock key size (132 x 80.5 dp, stock text styles) with a
     * pressed, a focused and a disabled key, and PIN boxes in each state. (The stock screens themselves use 4.4
     * framework drawables the emulator doesn't have.)
     */
    void other(Context ctx, File dir, String name) throws Exception {
        float dp = res.getDisplayMetrics().density;
        LinearLayout host = new LinearLayout(ctx);
        host.setOrientation(LinearLayout.VERTICAL);
        host.setPadding((int) (40 * dp), (int) (24 * dp), 0, 0);
        host.setBackgroundColor(res.getColor(id("color", "stroke"), null));
        LinearLayout boxes = new LinearLayout(ctx);
        String[] states = {"nor", "push", "focus", "disable"};
        for (int i = 0; i < 4; i++) {
            View b = new View(ctx);
            b.setBackground(res.getDrawable(id("drawable", "co_bg_box_" + states[i]), null));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (96.5 * dp), (int) (78 * dp));
            lp.rightMargin = (int) (6 * dp);
            boxes.addView(b, lp);
        }
        ImageView dot = new ImageView(ctx);
        dot.setBackground(res.getDrawable(id("drawable", "ic_pw_input"), null));
        boxes.addView(dot, new LinearLayout.LayoutParams((int) (50 * dp), (int) (50 * dp)));
        host.addView(boxes);
        GridLayout g = new GridLayout(ctx);
        g.setColumnCount(4);
        String[] keys = {"1", "2", "3", "x", "4", "5", "6", "del", "7", "8", "9", "dis", "pressed", "0", "Clear", "focus"};
        for (String k : keys) {
            View key;
            boolean fn = k.equals("Clear") || k.equals("del") || k.equals("dis");
            if (k.equals("del") || k.equals("dis")) {
                ImageButton ib = new ImageButton(ctx);
                ib.setImageDrawable(res.getDrawable(id("drawable", "co_ime_del_selector"), null));
                ib.setEnabled(!k.equals("dis"));
                key = ib;
            } else {
                android.widget.Button bt = new android.widget.Button(ctx);
                bt.setAllCaps(false);
                bt.setText(k.equals("pressed") ? "7" : k.equals("focus") ? "8" : k.equals("x") ? "Clear" : k);
                bt.setTextSize(k.length() > 1 ? 26 : 34);
                bt.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                bt.setTextColor(res.getColorStateList(id("color", "ime_bt_key_1"), null));
                bt.setStateListAnimator(null);
                if (k.equals("x")) bt.setEnabled(false);
                key = bt;
            }
            key.setBackground(res.getDrawable(id("drawable", fn || k.equals("x") ? "ime_bt_key2" : "ime_bt_key"), null));
            if (k.equals("pressed")) key.setPressed(true);
            if (k.equals("focus")) { key.setFocusable(true); key.setFocusableInTouchMode(true); key.requestFocus(); }
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = (int) (132 * dp); lp.height = (int) (80.5 * dp);
            lp.rightMargin = (int) (8 * dp); lp.bottomMargin = (int) (6 * dp);
            g.addView(key, lp);
        }
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.topMargin = (int) (16 * dp);
        host.addView(g, glp);
        draw(host, dir, name);
        if (dp < 1.4f || dp > 1.6f) log.append("FAIL density ").append(dp).append('\n');
    }

    void draw(View host, File dir, String name) throws Exception {
        host.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(630, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, 1920, 630);
        Bitmap bm = Bitmap.createBitmap(1920, 630, Bitmap.Config.ARGB_8888);
        host.draw(new Canvas(bm));
        FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"));
        bm.compress(Bitmap.CompressFormat.PNG, 100, o);
        o.close();
        log.append("OK ").append(name).append('\n');
    }
}
