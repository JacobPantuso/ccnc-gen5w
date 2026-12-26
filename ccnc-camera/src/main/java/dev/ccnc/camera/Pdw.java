package dev.ccnc.camera;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.hkmc.pgs.PgsStatusListener;

/**
 * The parking-sensor view stock's rear-camera screen (RearMode) shows right of the picture on cars with parking sensors
 * (PgsManager.getPASOption() 1..5), drawn by ccNC Camera so stock's screen doesn't have to come up for it.
 *
 * Source: PgsStatusListener.onVehicleWarningStatus. Types 9 / 10 / 11 front left / middle / right, 12 / 13 / 14 rear
 * left / middle / right: 0 nothing, 1 far, 2 near, 3 closest (blinks), 4 or 7 that side's sensors failed. 15 the PAS
 * option changed (the status is the new one). 16 / 17 parking collision-avoidance (PCA) state, for its icon and the
 * rear line. The car only sends changes, so the values are kept for the whole process from the first {@link #listen}
 * (KeepWarm, at start-up), not from when the screen opens.
 *
 * What is drawn (stock's own pictures, by name): option 1 / 4 rear sensors only, 2 / 3 / 5 front and rear; 3, 4 and 5
 * use the "cam_pdw_01_" set (three steps on every sensor), 1 and 2 the plain one (corners from step 2). Cars with two
 * rear sensors (Build.PRODUCT bi3 / qy in region 12) or two front ones (sp2cpe / cn7cpe) use the "_2_" pictures and no
 * middle. The car picture by Build.PRODUCT's car code, else by ro.product.opt.vehiclesegment (2 hatch, 3 SUV, else
 * sedan). Positions are stock's splitscreen_pdw.xml at density 1.5, in a 640 x 720 panel at x 1280.
 */
final class Pdw {
    private static final String TAG = Svm.TAG;

    // ------------------------------------------------------------------ the car's values, for the whole process

    /** Last status per type (index = type, 9..17); 0 until the car says otherwise. Main thread only. */
    private static final int[] vals = new int[18];
    private static boolean listening;
    private static Object pgs;
    private static Pdw shown;               // the view on screen, told of each change
    private static final Handler main = new Handler(Looper.getMainLooper());

    /** Starts keeping the sensor values (once per process). Main thread. */
    static void listen(Context c) {
        if (listening) return;
        try {
            pgs = Class.forName("com.hkmc.pgs.PgsManager").getConstructor(Context.class).newInstance(c.getApplicationContext());
            pgs.getClass().getMethod("registerPgsStatusListener", PgsStatusListener.class).invoke(pgs, new PgsStatusListener() {
                @Override public void onVehicleWarningStatus(final int type, final int status) {
                    if (type < 9 || type > 17) return;
                    main.post(new Runnable() { @Override public void run() { value(type, status); } });
                }
            });
            listening = true;
            Log.i(TAG, "pdw: listening");
        } catch (Throwable t) {
            Log.w(TAG, "pdw: PgsStatusListener not registered: " + t);
        }
    }

    /** A side's sensors failed: its last value was 4 or 7, any other value clears it (stock: in arrival order). */
    private static boolean frontFail, rearFail;

    private static void value(int type, int status) {
        if (type >= 9 && type <= 11) frontFail = status == 4 || status == 7 || (frontFail && status == vals[type]);
        if (type >= 12 && type <= 14) rearFail = status == 4 || status == 7 || (rearFail && status == vals[type]);
        if (vals[type] == status && type != 15) return;
        vals[type] = status;
        if (shown != null) shown.changed(type);
    }

    /**
     * ccNC Camera can't draw what stock shows on this rear-camera-only car: its sensor layout can't be read, or it has
     * parking sensors and their values or pictures aren't there. Stock's screen is left up then (CamView doesn't open
     * ccNC Camera, and an open one closes: the watchdog shows stock's).
     */
    static boolean cantDraw(Context c) {
        int o = option(c);
        if (o < 0) return true;
        if (o < 1 || o > 5) return false;
        if (!listening) listen(c);
        if (!listening) return true;
        if (pictures == null) {
            Resources r = Stock.resources(c);
            pictures = r != null && r.getIdentifier("cam_pdw_rear_bg", "drawable", Stock.PKG) != 0
                    && r.getIdentifier("cam_pdw_01_rear_bg", "drawable", Stock.PKG) != 0;
        }
        return !pictures;
    }

    private static Boolean pictures;

    /** The PAS option (0 none, 1..5 a sensor layout), or -1 if it can't be read. */
    static int option(Context c) {
        try {
            if (pgs == null) pgs = Class.forName("com.hkmc.pgs.PgsManager").getConstructor(Context.class).newInstance(c.getApplicationContext());
            return (Integer) pgs.getClass().getMethod("getPASOption").invoke(pgs);
        } catch (Throwable t) {
            return testOption;              // -1, but for an emulator test's option
        }
    }

    // ------------------------------------------------------------------ the view

    private static final long BLINK_ON = 600, BLINK_OFF = 200;   // stock's 400 ms blink thread: shown 600, hidden 200

    final FrameLayout root;
    private final Context c;
    private final Resources sr;
    private final FrameLayout front, rear;
    private final ImageView frontBg, rearBg, line, car, pca;
    private final ImageView[] zones = new ImageView[6];     // front l, m, r, rear l, m, r
    private final boolean[] blink = new boolean[6];
    private boolean blinkOn, frontTwo, rearTwo, pcaNew;
    private int option = -1;

    Pdw(Context c) {
        this.c = c;
        sr = Stock.resources(c);
        root = new FrameLayout(c);
        FrameLayout group = new FrameLayout(c);
        root.addView(group, at(147, 46, 348, 627));
        front = new FrameLayout(c);
        group.addView(front, at(1, 0, 348, 198));
        rear = new FrameLayout(c);
        group.addView(rear, at(0, 396, 348, 231));
        frontBg = fill(front);
        rearBg = fill(rear);
        for (int i = 0; i < 6; i++) { zones[i] = fill(i < 3 ? front : rear); zones[i].setVisibility(View.GONE); }
        line = image(130, 441, 381, 204);
        line.setBackgroundDrawable(drawable("cam_pdw_rear_line"));
        line.setVisibility(View.GONE);
        car = image(210, 175, 219, 459);
        pca = image(265, 517, 111, 92);
        pca.setVisibility(View.GONE);
        String p = android.os.Build.PRODUCT != null ? android.os.Build.PRODUCT : "";
        rearTwo = (p.contains("bi3") || p.contains("qy")) && region() == 12;
        frontTwo = p.contains("sp2cpe") || p.contains("cn7cpe");
        String cp = carPicture(p);
        car.setBackgroundDrawable(drawable(cp));
        Log.i(TAG, "pdw: car picture " + cp + (rearTwo ? ", two rear sensors" : "") + (frontTwo ? ", two front sensors" : ""));
    }

    /** Shown on screen: true when this car has parking sensors (the clock gives way). Main thread. */
    boolean open() {
        option = option(c);
        try { pcaNew = (Boolean) pgs.getClass().getMethod("isSupportPcaNewSpec").invoke(pgs); } catch (Throwable t) { pcaNew = false; }
        shown = this;
        sideShown[0] = frontFail; sideShown[1] = rearFail;
        layout();
        for (int t = 9; t <= 14; t++) zone(t);
        pcaIcon();
        Log.i(TAG, "pdw: PAS option " + option + (active() ? ", sensor view" : ", no sensor view") + ", listening " + listening
                + ", values 9..17 " + java.util.Arrays.toString(java.util.Arrays.copyOfRange(vals, 9, 18)));
        return active();
    }

    void close() {
        if (shown == this) shown = null;
        main.removeCallbacks(blinker);
        blinkOn = false;
    }

    /** The car has a sensor layout this view draws. */
    boolean active() { return option >= 1 && option <= 5; }

    private void changed(int type) {
        if (type == 15) {
            int was = option, o = option(c);
            if (o < 1 || o > 5) return;   // as stock: only a sensor layout changes the view
            option = o;
            Log.i(TAG, "pdw: PAS option " + option);
            layout();
            for (int t = 9; t <= 14; t++) zone(t);
            if (active() != (was >= 1 && was <= 5) && listener != null) listener.run();
            return;
        }
        if (type >= 9 && type <= 14) {
            boolean failed = type < 12 ? frontFail : rearFail;
            if (failed != sideShown[type < 12 ? 0 : 1]) {
                sideShown[type < 12 ? 0 : 1] = failed;
                Log.i(TAG, "pdw: " + (type < 12 ? "front" : "rear") + " sensors " + (failed ? "failed" : "back"));
                layout();
                for (int t = type < 12 ? 9 : 12; t < (type < 12 ? 12 : 15); t++) zone(t);
            } else zone(type);
        }
        if (type >= 12) pcaIcon();
    }

    private final boolean[] sideShown = new boolean[2];
    private Runnable listener;
    /** Told when the sensor view comes or goes (the PAS option changed). */
    void onActive(Runnable r) { listener = r; }

    private boolean style01() { return option >= 3 && option <= 5; }

    private void layout() {
        boolean on = active();
        root.setVisibility(on ? View.VISIBLE : View.GONE);
        front.setVisibility(on && option != 1 && option != 4 ? View.VISIBLE : View.GONE);
        rear.setVisibility(on ? View.VISIBLE : View.GONE);
        frontBg.setBackgroundDrawable(drawable(sideBg(true, frontFail)));
        rearBg.setBackgroundDrawable(drawable(sideBg(false, rearFail)));
        for (int k = 0; k < 6; k++) if (k < 3 ? frontFail : rearFail) { blink[k] = false; zones[k].setVisibility(View.GONE); }
    }

    private String sideBg(boolean f, boolean err) {
        String s = f ? "front" : "rear";
        boolean two = f ? frontTwo : rearTwo;
        if (f) return err ? (style01() ? "cam_pdw_01_front_fail" : two ? "cam_pdw_front_2_fail" : "cam_pdw_front_fail")
                : two ? "cam_pdw_front_2_bg" : style01() ? "cam_pdw_01_front_bg" : "cam_pdw_front_bg";
        return two ? "cam_pdw_rear_2_" + (err ? "fail" : "bg") : (style01() ? "cam_pdw_01_" : "cam_pdw_") + s + "_" + (err ? "fail" : "bg");
    }

    /** One sensor's value (type 9..14) to its picture. */
    private void zone(int type) {
        int i = type - 9, v = vals[type];
        boolean f = i < 3;
        if (f ? frontFail : rearFail) return;   // layout() shows the side's fail picture, no sensors
        if (v < 0 || v > 3) return;
        String name = picture(i, v);
        Drawable d = name != null ? drawable(name) : null;
        blink[i] = d != null && v == 3;
        if (d == null) { zones[i].setVisibility(View.GONE); return; }
        zones[i].setBackgroundDrawable(d);
        zones[i].setVisibility(View.VISIBLE);
        if (blink[i] && !blinkOn) { blinkOn = true; main.postDelayed(blinker, BLINK_ON); }
    }

    /** Stock's picture for sensor i (0..5) at step v (1..3), or null for none. */
    private String picture(int i, int v) {
        if (v == 0) return null;
        boolean f = i < 3;
        String side = f ? "front" : "rear", pos = new String[] {"l", "m", "r"}[i % 3];
        boolean two = f ? frontTwo : rearTwo;
        if (!f && two) return pos.equals("m") ? null : "cam_pdw_rear_" + pos + "_2_0" + v;
        if (f && two && pos.equals("m")) return null;
        if (style01()) return "cam_pdw_01_" + side + "_" + pos + "_0" + v;
        if (f && two) return pos.equals("m") || v == 1 ? null : "cam_pdw_front_" + pos + "_2_0" + v;
        if (!pos.equals("m") && v == 1) return null;
        return "cam_pdw_" + side + "_" + pos + "_0" + v;
    }

    /** Blinking sensors (step 3): shown BLINK_ON, hidden BLINK_OFF. */
    private final Runnable blinker = new Runnable() {
        boolean hidden;
        @Override public void run() {
            boolean any = false;
            for (int k = 0; k < 6; k++) {
                if (!blink[k]) continue;
                any = true;
                zones[k].setVisibility(hidden ? View.VISIBLE : View.INVISIBLE);
            }
            if (!any) { blinkOn = false; hidden = false; return; }
            hidden = !hidden;
            main.postDelayed(this, hidden ? BLINK_OFF : BLINK_ON);
        }
    };

    /**
     * Parking collision-avoidance (types 16 / 17) and the rear middle sensor's failure (13): the warning or error icon
     * under the car, and the line behind it, as stock's split view sets them.
     */
    private void pcaIcon() {
        int a = vals[16], w = vals[17], m = vals[13];
        boolean err = a == 4 || a == 7, sensorErr = a == 3, escBroken = a == 1, a0 = a == 0, a2 = a == 2;
        boolean warn = w == 2 || (w == 3 && !pcaNew), assist = pcaNew && w == 3, w0 = w == 0;
        boolean midErr = m == 4 || m == 7;
        String icon = err ? "cam_pdw_error" : sensorErr ? (midErr ? "cam_pdw_error" : null)
                : escBroken || warn || assist ? "cam_pdw_warning" : midErr ? "cam_pdw_error" : null;
        Drawable d = icon != null ? drawable(icon) : null;
        pca.setBackgroundDrawable(d);
        pca.setVisibility(d != null ? View.VISIBLE : View.GONE);
        if (err || sensorErr || (a0 && w0) || (a2 && w0)) line.setVisibility(View.GONE);
        else if (a0 || escBroken || a2) line.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------ helpers

    /** Stock's car picture: cam_pdw_car_ + the car code in Build.PRODUCT if stock has one, else by body. */
    private String carPicture(String p) {
        String code = p.replaceFirst("^wp_[a-z]+_", "").replaceFirst("_[a-z]{2}$", "");
        if (code.length() > 0 && !code.equals(p)) {
            boolean ev = code.endsWith("ev") && code.length() > 2;
            String base = ev ? code.substring(0, code.length() - 2) : code;
            for (String n : new String[] {code, base + (ev ? "_ev" : ""), base}) {
                if (n.length() > 0 && id("cam_pdw_car_" + n) != 0) return "cam_pdw_car_" + n;
            }
        }
        int seg = sysInt("ro.product.opt.vehiclesegment", 0);
        return seg == 2 ? "cam_pdw_car_hatch" : seg == 3 ? "cam_pdw_car_suv" : "cam_pdw_car_sedan";
    }

    private static int region() {
        try { return Class.forName("com.hkmc.BuildInfo").getField("REGION").getInt(null); } catch (Throwable t) { return -1; }
    }

    private ImageView fill(FrameLayout parent) {
        ImageView v = new ImageView(c);
        parent.addView(v, new FrameLayout.LayoutParams(-1, -1));
        return v;
    }

    private ImageView image(int x, int y, int w, int h) {
        ImageView v = new ImageView(c);
        root.addView(v, at(x, y, w, h));
        return v;
    }

    private static FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(w, h);
        l.leftMargin = x; l.topMargin = y;
        l.gravity = Gravity.TOP | Gravity.LEFT;
        return l;
    }

    private int id(String name) {
        try { return sr == null ? 0 : sr.getIdentifier(name, "drawable", Stock.PKG); } catch (Throwable t) { return 0; }
    }

    private Drawable drawable(String name) {
        int id = id(name);
        try { return id == 0 ? null : sr.getDrawable(id); } catch (Throwable t) { return null; }
    }

    private static int sysInt(String k, int def) {
        try {
            return (Integer) Class.forName("android.os.SystemProperties").getMethod("getInt", String.class, int.class).invoke(null, k, def);
        } catch (Throwable t) {
            return def;
        }
    }

    /** Emulator test only: what the car's callbacks would deliver (type, status). */
    static void test(int type, int status) {
        if (type == 15) testOption = status;
        if (type >= 9 && type <= 17) value(type, status);
    }

    private static int testOption = -1;
}
