package dev.ccnc.settings.sections;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.ccnc.common.Palette;
import dev.ccnc.settings.api.Car;
import dev.ccnc.settings.api.Demo;
import dev.ccnc.settings.api.Page;
import dev.ccnc.settings.api.Skin;

/**
 * EV Battery Conditioning, laid out like the stock EV screen: the title with the battery's temperature status (icon and
 * word) on the right, a short caption, the stock EV3 conditioning picture in the guide area, and Activate in the middle of the bottom bar.
 *
 * Temperature: the HV battery's lowest cell temperature, XEV_MinBattTemp, from the MICOM's Navigation BATTERY_INFO
 * message (automotive.jar NavigationCluster.requestBatteryInfoReq -> NavigationClusterListener.onHandleBatteryInfoResp,
 * index 1 = Navigation.BATTERY_INFO_RX.XEV_MIN_BATT_TEMP). It is the reading the stock navigation takes for its
 * route-based conditioning. Whole degrees C, one signed byte: this Ioniq 6 logged 12 and 13 on 4-8 C mornings
 * (DATC_OUT_TEMP_SNSR in the same frame), so there's no offset. The stock EV3 never shows it, so the bands are ccNC's,
 * from E-GMP charging behaviour: DC power is cut hard below about 5 C, still limited below 20 C (Hyundai quotes its
 * charge times at a 25 C pack), full between 20 and 40 C, and the pack starts protecting itself from about 45-50 C.
 *
 * Activate is the stock EV3's own Battery Conditioning switch (setting key 30003 in its table, written through its
 * smart-control receiver, which calls HEVManager.setBatteryConditioning(2 on / 1 off), HEVFlag EV_BATTERYCONDITIONING
 * 0x5e). On this EV3 the switch is the manual start: the car heats or cools the pack while it's on and clears it when
 * the car is switched off. Whether it is actually running comes from the VCU, BCMManager.getBattCondIndSta() (1 on).
 */
final class EvConditioning {
    private EvConditioning() { }

    private static final String TAG = "ccncSetup";
    static final int KEY = 30003;
    static final int UNKNOWN = Integer.MIN_VALUE;

    /** Status bands, in C: below COLD Cold, below COOL Cool, below WARM Normal, below HOT Warm, else Hot. */
    static final int COLD = 5, COOL = 20, WARM = 40, HOT = 50;
    static final String[] WORDS = {"Cold", "Cool", "Normal", "Warm", "Hot"};
    static final int[] COLOURS = {0xFF5AA9FF, 0xFF7FD3F0, 0, 0xFFFFB547, 0xFFFF6A5C};   // 0: the accent

    /** 0 Cold .. 4 Hot, -1 unknown. */
    static int band(int c) {
        if (c == UNKNOWN) return -1;
        return c < COLD ? 0 : c < COOL ? 1 : c < WARM ? 2 : c < HOT ? 3 : 4;
    }

    static int colour(int band) {
        if (band < 0) return Skin.sub();
        return COLOURS[band] != 0 ? COLOURS[band] : Palette.ACCENT;
    }

    /**
     * The XEV_MIN_BATT_TEMP value as degrees C, or UNKNOWN when out of the pack's range. One signed byte, which may
     * arrive sign-extended (-5) or as the raw byte (251): both read -5. 0xFF (-1 C) can't be told from the CAN
     * "invalid" value and is shown as -1 C.
     */
    static int decode(int raw) {
        if (raw < -128 || raw > 255) return UNKNOWN;
        int c = raw > 127 ? raw - 256 : raw;
        return c < -40 || c > 90 ? UNKNOWN : c;
    }

    // ---- the page ----------------------------------------------------------------------------------

    static void build(final Page p, final VehicleSectionUsm u, final int key, final String title) {
        final Context x = p.context();
        u.attach(p.host());

        final Panel panel = new Panel(x);

        // header: the title, and on the right the battery-temperature icon with the status word
        FrameLayout head = new FrameLayout(x);
        TextView t = Skin.text(x, dev.ccnc.common.Lang.t(title), 32, Skin.fg(), true, 40, 2);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Skin.LIST_W - 44 - 360, -2, Gravity.CENTER_VERTICAL);
        tl.leftMargin = 44;
        head.addView(t, tl);
        LinearLayout status = new LinearLayout(x);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setGravity(Gravity.CENTER_VERTICAL);
        final Icon icon = new Icon(x);
        status.addView(icon, new LinearLayout.LayoutParams(60, 44));
        final TextView word = Skin.text(x, "", 32, Skin.sub(), true, 40, 1);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2);
        wl.leftMargin = 16;
        status.addView(word, wl);
        final TextView deg = Skin.text(x, "", 28, Skin.sub(), false, 40, 1);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.leftMargin = 14;
        status.addView(deg, dl);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        sl.rightMargin = 50;
        head.addView(status, sl);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(-1, 104);
        hl.topMargin = 16;
        panel.addView(head, hl);

        TextView cap = Skin.text(x, "Readies the battery for fast charging. Range may be lower while it runs.",
                28, Skin.sub(), false, 38, 4);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(Skin.LIST_W - 44 - 50, -2);
        cl.leftMargin = 44; cl.topMargin = 16 + 104 + 4;
        panel.addView(cap, cl);

        // Activate sits in the middle of the bottom bar (Chrome.action), accent-filled while the car's switch is on.
        final android.app.Activity act = p.host().activity();
        final Object[] click = new Object[1];
        final Runnable show = new Runnable() {
            @Override public void run() {
                int c = Temp.celsius(), b = band(c);
                boolean on = u.value(key) == 1;
                int running = Demo.on() ? (on ? 1 : 0) : Indicator.read(x);
                icon.set(b, colour(b), running == 1);
                // no reading yet on a fresh open: blank, not Unavailable, while the first answer comes
                word.setText(b >= 0 ? WORDS[b] : Temp.waiting() ? "" : "Unavailable");
                word.setTextColor(colour(b));
                deg.setText(b < 0 ? "" : c + "°C");
                deg.setVisibility(b < 0 ? View.GONE : View.VISIBLE);
                dev.ccnc.common.Chrome.action(act, panel, on ? "Deactivate" : "Activate", on, (Runnable) click[0]);
            }
        };
        click[0] = new Runnable() {
            @Override public void run() {
                boolean on = u.value(key) == 1;
                u.set(key, on ? 0 : 1);
                Log.i(TAG, "ev: battery conditioning " + (on ? "off" : "on"));
                show.run();
            }
        };
        panel.show = show;
        panel.setMinimumHeight(16 + 104 + 4 + 120);
        p.view(panel, -2);
        show.run();   // after the panel is on the page, so its detach always takes the bar's Activate away
    }


    /**
     * The page's panel: while it is on screen (attached and its window visible) it listens for the temperature and
     * asks every 10 s; it stops when Setup goes to the background or the page goes, and takes its Activate off the bar.
     */
    private static final class Panel extends FrameLayout {
        private final Handler h = new Handler(Looper.getMainLooper());
        Runnable show;
        private boolean live;
        private final Runnable loop = new Runnable() {
            @Override public void run() { Temp.request(); if (show != null) show.run(); h.postDelayed(this, 10000); }
        };

        Panel(Context c) { super(c); }

        private void live(boolean on) {
            if (on == live) return;
            live = on;
            h.removeCallbacks(loop);
            if (on) {
                Temp.start(getContext(), show);
                if (show != null) show.run();
                h.postDelayed(loop, 10000);
            } else Temp.stop(show);
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); live(getWindowVisibility() == VISIBLE); }
        @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); live(v == VISIBLE && getWindowToken() != null); }
        @Override protected void onDetachedFromWindow() {
            live(false);
            if (getContext() instanceof android.app.Activity) dev.ccnc.common.Chrome.clearAction((android.app.Activity) getContext(), this);
            super.onDetachedFromWindow();
        }
    }

    /** BCMManager.getBattCondIndSta (1 conditioning), -1 when unreadable; a unit without it is asked once. */
    private static final class Indicator {
        private static boolean missing;
        static int read(Context x) {
            if (missing) return -1;
            Object m = Car.manager(x, "com.hkmc.bcm.BCMManager");
            if (m == null || !Car.hasMethod(m, "getBattCondIndSta")) { missing = true; return -1; }
            return Car.getInt(m, "getBattCondIndSta", -1);
        }
    }

    /** Battery outline with a thermometer, ccNC line style: the pack fills by band, heat lines while conditioning. */
    private static final class Icon extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int band = -1, colour = 0xFF888888;
        private boolean running;

        Icon(Context c) { super(c); }

        void set(int band, int colour, boolean running) {
            this.band = band; this.colour = colour; this.running = running;
            invalidate();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), s = 3f;
            int line = Skin.fg();
            // body
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s);
            p.setColor(line);
            r.set(s, h * 0.18f, w * 0.66f, h * 0.82f);
            cv.drawRoundRect(r, 5, 5, p);
            p.setStyle(Paint.Style.FILL);
            r.set(w * 0.66f + 1, h * 0.38f, w * 0.66f + 6, h * 0.62f);
            cv.drawRoundRect(r, 2, 2, p);
            // charge-like fill: how ready the pack is (Cold 1 of 5 .. Normal full .. Hot full)
            if (band >= 0) {
                int[] fill = {1, 3, 5, 5, 5};
                float x0 = s + 4, x1 = w * 0.66f - 4, seg = (x1 - x0) / 5f;
                p.setColor(colour);
                for (int i = 0; i < fill[band]; i++) {
                    r.set(x0 + i * seg + 1, h * 0.18f + 6, x0 + (i + 1) * seg - 2, h * 0.82f - 6);
                    cv.drawRect(r, p);
                }
            }
            // thermometer, right of the terminal
            float tx = w * 0.88f, top = h * 0.08f, bulbY = h * 0.78f, rad = h * 0.12f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.5f);
            p.setColor(line);
            r.set(tx - rad * 0.55f, top, tx + rad * 0.55f, bulbY - rad * 0.6f);
            cv.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(band >= 0 ? colour : line);
            cv.drawCircle(tx, bulbY, rad, p);
            float level = band < 0 ? 0.3f : new float[]{0.2f, 0.4f, 0.6f, 0.8f, 1f}[band];
            r.set(tx - rad * 0.25f, bulbY - (bulbY - top - rad * 0.6f) * level, tx + rad * 0.25f, bulbY);
            cv.drawRect(r, p);
            // conditioning: three heat lines above the pack
            if (running) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.5f);
                p.setColor(Palette.ACCENT);
                for (int i = 0; i < 3; i++) {
                    float cx = w * (0.14f + i * 0.18f);
                    cv.drawLine(cx, 0, cx, h * 0.12f, p);
                }
            }
        }
    }

    // ---- the temperature ---------------------------------------------------------------------------

    /**
     * XEV_MIN_BATT_TEMP through the car's NavigationCluster. The listener is added while the page is on screen and
     * removed when it goes (the cluster service keeps a list of listeners, so the stock navigation's own is untouched;
     * it also gets the answers to these requests and only keeps the latest values, as when it asks itself). Requested
     * on open and every 10 s. A cluster that couldn't be made is tried again next time. Emulator demo:
     * debug.ccnc.batttemp (default 25; not a number: unavailable).
     */
    static final class Temp {
        private static volatile int celsius = UNKNOWN;
        private static volatile long at, since;
        private static Object cluster, listener;
        private static Runnable watcher;
        private static final Handler UI = new Handler(Looper.getMainLooper());

        /** Last reading, UNKNOWN when there is none from the last 60 s. */
        static int celsius() {
            if (Demo.on()) {
                String v = Car.prop("debug.ccnc.batttemp");
                try { return v.length() > 0 ? Integer.parseInt(v.trim()) : 25; } catch (Throwable t) { return UNKNOWN; }
            }
            return System.currentTimeMillis() - at < 60000 ? celsius : UNKNOWN;
        }

        /** True for the first 6 s after the page opened with no reading: the first answer may still come. */
        static boolean waiting() { return !Demo.on() && System.currentTimeMillis() - since < 6000; }

        static synchronized void start(Context c, Runnable w) {
            watcher = w;
            if (Demo.on()) return;
            since = System.currentTimeMillis();
            try {
                if (cluster == null) cluster = Bridge.cluster(c.getApplicationContext());
                if (listener == null) listener = Bridge.listen(cluster);
            } catch (Throwable t) { Log.w(TAG, "ev: no NavigationCluster: " + t); }
            request();
        }

        /** The page went: stop listening (only if w is still the watcher; a newer page keeps its own). */
        static synchronized void stop(Runnable w) {
            if (watcher != w) return;
            watcher = null;
            if (cluster != null && listener != null) {
                try { Bridge.unlisten(cluster, listener); } catch (Throwable t) { Log.w(TAG, "ev: removeListener failed: " + t); }
            }
            listener = null;
        }

        static synchronized void request() {
            if (cluster == null || listener == null) return;
            try { Bridge.ask(cluster); } catch (Throwable t) { Log.w(TAG, "ev: battery info request failed: " + t); }
        }

        static void answer(int[] d) {
            if (d == null || d.length < 2) return;
            int c = decode(d[1]);
            boolean changed = c != celsius || System.currentTimeMillis() - at >= 60000;
            if (changed) Log.i(TAG, "ev: XEV_MIN_BATT_TEMP raw " + d[1] + " = " + (c == UNKNOWN ? "?" : c + " C")
                    + (d.length > 5 ? ", VCU_BATT_COND_IND_STA " + d[5] : ""));
            if (c == UNKNOWN) return;
            celsius = c;
            at = System.currentTimeMillis();
            if (changed) UI.post(new Runnable() { @Override public void run() {
                Runnable r;
                synchronized (Temp.class) { r = watcher; }
                if (r != null) try { r.run(); } catch (Throwable ignored) { }
            } });
        }
    }

    /** The only code that names the car's cluster classes (compile-only stubs; never loaded on the emulator). */
    private static final class Bridge {
        static Object cluster(Context c) { return new com.hkmc.cluster.NavigationCluster(c); }

        static Object listen(Object n) {
            com.hkmc.cluster.NavigationClusterListener l = new com.hkmc.cluster.NavigationClusterListener() {
                @Override public void onHandleBatteryInfoResp(int[] data) {
                    try { super.onHandleBatteryInfoResp(data); } catch (Throwable ignored) { }
                    Temp.answer(data);
                }
            };
            ((com.hkmc.cluster.NavigationCluster) n).addListener(l);
            return l;
        }

        static void unlisten(Object n, Object l) {
            ((com.hkmc.cluster.NavigationCluster) n).removeListener((com.hkmc.cluster.NavigationClusterListener) l);
        }

        static void ask(Object n) { ((com.hkmc.cluster.NavigationCluster) n).requestBatteryInfoReq(); }
    }
}
