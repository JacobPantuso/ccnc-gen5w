package dev.ccnc.settings.sections;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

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
 * (DATC_OUT_TEMP_SNSR in the same frame), so there's no offset. The stock EV3 never shows it, so the bands are ccNC's
 * (dev.ccnc.common.PackTemp, from E-GMP charging behaviour).
 *
 * Two controls, as on the car: the stock Battery Conditioning Mode checkmark (EV3 table key 30003, written through its
 * smart-control receiver -> HEVManager.setBatteryConditioning 2 on / 1 off) only allows the feature; Activate, in the
 * bottom bar, starts conditioning now with the navigation's route signal (ConditioningService). The button follows the
 * car's VCU indicator, BCMManager.getBattCondIndSta(): Deactivate only while it is on.
 */
final class EvConditioning {
    private EvConditioning() { }

    private static final String TAG = "ccncSetup";
    static final int KEY = 30003;
    static final int UNKNOWN = Integer.MIN_VALUE;

    /** At or above this the car usually doesn't heat the pack (Ioniq 6 / EV6 20 C, Ioniq 5 21 C, owners' reports). */
    static final int WARM_SKIP = 20;
    /** The bands, their words and colours: dev.ccnc.common.PackTemp, shared with ccNC Home's Quick Control widget. */
    static final String[] WORDS = dev.ccnc.common.PackTemp.WORDS;

    /** 0 Cold .. 4 Hot, -1 unknown. */
    static int band(int c) { return c == UNKNOWN ? -1 : dev.ccnc.common.PackTemp.band(c); }

    static int colour(int band) { return dev.ccnc.common.PackTemp.colour(band, Skin.sub()); }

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

    static void build(final Page p, final VehicleSectionUsm u, final int key, final String title, final String modeTitle) {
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

        // Activate sits in the middle of the bottom bar (Chrome.action). It starts conditioning now (ConditioningService);
        // it reads Deactivate only while the car says it is conditioning, Cancel while the car hasn't confirmed yet.
        final android.app.Activity act = p.host().activity();
        final Object[] click = new Object[1];
        final Runnable show = new Runnable() {
            @Override public void run() {
                int c = Temp.celsius(), b = band(c);
                int svc = dev.ccnc.settings.ConditioningService.state();
                boolean running = dev.ccnc.settings.ConditioningService.indicator(x) == 1;
                icon.set(b, colour(b), running);
                // no reading yet on a fresh open: blank, not Unavailable, while the first answer comes
                word.setText(dev.ccnc.common.Lang.part(b >= 0 ? WORDS[b] : Temp.waiting() ? "" : "Unavailable"));
                word.setTextColor(colour(b));
                deg.setText(b < 0 ? "" : c + "\u00B0C");
                deg.setVisibility(b < 0 ? View.GONE : View.VISIBLE);
                String label = running ? "Deactivate" : svc != dev.ccnc.settings.ConditioningService.OFF ? "Cancel" : "Activate";
                dev.ccnc.common.Chrome.action(act, panel, label, running || svc != dev.ccnc.settings.ConditioningService.OFF, (Runnable) click[0]);
            }
        };
        click[0] = new Runnable() {
            @Override public void run() {
                boolean busy = dev.ccnc.settings.ConditioningService.indicator(x) == 1
                        || dev.ccnc.settings.ConditioningService.state() != dev.ccnc.settings.ConditioningService.OFF;
                if (busy) {
                    dev.ccnc.settings.ConditioningService.stop(x);
                } else if (unsupported(x, u, key)) {
                    dev.ccnc.common.Notice.warn(x, "This car can't start conditioning.");
                    return;
                } else if (modeOff(x, u, key)) {
                    dev.ccnc.common.Notice.warn(x, dev.ccnc.common.Lang.f("Turn on {} first.", dev.ccnc.common.Lang.asIs(dev.ccnc.common.Lang.t(modeTitle))));
                    return;
                } else if (notReady(x)) {
                    dev.ccnc.common.Notice.warn(x, "Turn the car on first.");
                    return;
                } else {
                    int c = Temp.celsius();
                    if (c != UNKNOWN && c >= WARM_SKIP) dev.ccnc.common.Notice.show(x, "The battery is warm. The car may not heat it.");
                    dev.ccnc.settings.ConditioningService.start(x);
                }
                Log.i(TAG, "ev: Activate pressed (" + (busy ? "stop" : "start") + ")");
                panel.postDelayed(show, 300);
            }
        };
        panel.show = show;
        panel.setMinimumHeight(16 + 104 + 4 + 120);
        p.view(panel, -2);
        show.run();   // after the panel is on the page, so its detach always takes the bar's Activate away
        // The car's own switch: with it off the car never conditions the battery (navigation or Activate).
        p.toggle(dev.ccnc.common.Lang.t(modeTitle), "When off, the car never conditions the battery.",
                new dev.ccnc.settings.api.Fn.Bool() { @Override public boolean get() { return u.value(key) == 1; } },
                new dev.ccnc.settings.api.Fn.SetBool() { @Override public void set(boolean on) {
                    u.set(key, on ? 1 : 0);
                    if (!on) dev.ccnc.settings.ConditioningService.stopIfRunning(x);   // off: the car won't do it anyway
                } });
    }


    /**
     * The Mode checkmark is off: the stock app's answer, or (no answer) HEVFlag EV_BATTERYCONDITIONING 1 (2 on, 0 the
     * car has no battery conditioning). 0 only counts once the stock app has said the car has no Mode switch: right
     * after start-up the flag may read 0 before the car has reported anything. Unreadable never blocks.
     */
    static boolean modeOff(Context x, VehicleSectionUsm u, int key) {
        int v = u.value(key);
        if (v >= 0) return v == 0;
        int f = dev.ccnc.settings.ConditioningService.hevFlag(x, "EV_BATTERYCONDITIONING");
        return f == 1 || (f == 0 && u.known(key) == -1);
    }

    /**
     * The car can't condition its battery from here: the framework lacks the start calls, or the stock EV app has no
     * Mode switch (it answered, not just late) and the car reports no battery conditioning (HEVFlag 0, e.g. Ioniq 5
     * firmware with only Winter Mode).
     */
    static boolean unsupported(Context x, VehicleSectionUsm u, int key) {
        if (!dev.ccnc.settings.ConditioningService.supported(x)) return true;
        return u.known(key) == -1 && dev.ccnc.settings.ConditioningService.hevFlag(x, "EV_BATTERYCONDITIONING") == 0;
    }

    /**
     * The car has the Battery Conditioning tab and can start it from here: the stock EV app's table lists the Battery
     * Conditioning Mode switch (EvSection.isConditioning, as the tab is made) and unsupported() is false. ccNC Home's
     * Quick Control only offers its Battery Conditioning widget then (VoiceReceiver, ev.condition_status).
     */
    static boolean offered(Context x, VehicleSectionUsm u) {
        boolean listed = false;
        for (VehicleSectionUsm.Node m : u.menus()) if (lists(u, m)) { listed = true; break; }
        return listed && !unsupported(x, u, KEY);
    }

    private static boolean lists(VehicleSectionUsm u, VehicleSectionUsm.Node n) {
        if (n.key != 0 && EvSection.isConditioning(n)) return true;
        if (n.key != 0 && n.key >= 10000) return false;   // a setting, not a menu
        for (VehicleSectionUsm.Node k : u.visible(n)) if (lists(u, k)) return true;
        return false;
    }

    /** EV_RDY readable and not 1 (as EV Routing's Precondition reads it); unreadable never blocks. */
    static boolean notReady(Context x) {
        int r = dev.ccnc.settings.ConditioningService.hevFlag(x, "EV_RDY");
        return r >= 0 && r != 1;
    }

    /**
     * The page's panel: while it is on screen (attached and its window visible) it listens for the temperature and
     * asks every 9 s (the button every 3 s); it stops when Setup goes to the background or the page goes, and takes its Activate off the bar.
     */
    private static final class Panel extends FrameLayout {
        private final Handler h = new Handler(Looper.getMainLooper());
        Runnable show;
        private boolean live;
        private int n;
        private final Runnable loop = new Runnable() {   // every 3 s (the button follows the car); temperature every 9 s
            @Override public void run() { if (++n % 3 == 0) Temp.request(); if (show != null) show.run(); h.postDelayed(this, 3000); }
        };

        Panel(Context c) { super(c); }

        private void live(boolean on) {
            if (on == live) return;
            live = on;
            h.removeCallbacks(loop);
            if (on) {
                Temp.start(getContext(), show);
                if (show != null) show.run();
                h.postDelayed(loop, 3000);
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

    /** Battery outline with a thermometer, ccNC line style: the pack fills by band, heat lines while conditioning. */
    private static final class Icon extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int band = -1, colour = 0xFF888888;
        private boolean running;

        Icon(Context c) { super(c); }

        void set(int band, int colour, boolean running) {
            this.band = band; this.colour = colour; this.running = running;
            invalidate();
        }

        @Override protected void onDraw(Canvas cv) {
            dev.ccnc.common.PackTemp.icon(cv, p, 0, 0, getWidth(), getHeight(), 1f, band, colour, running, Skin.fg());
        }
    }

    // ---- the temperature ---------------------------------------------------------------------------

    /**
     * XEV_MIN_BATT_TEMP through the car's NavigationCluster. The listener is added while the page is on screen and
     * removed when it goes (the cluster service keeps a list of listeners, so the stock navigation's own is untouched;
     * it also gets the answers to these requests and only keeps the latest values, as when it asks itself). Requested
     * on open and every 9 s. A cluster that couldn't be made is tried again next time. Emulator demo:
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

        /** Keeps the temperature coming for 30 s with no page open: ccNC Home's widget asks every few seconds
         *  (VoiceReceiver, ev.condition_status). Asks the car at most every 9 s, as the page does. */
        static synchronized void keep(final Context c) {
            keepUntil = SystemClock.elapsedRealtime() + KEEP_MS;
            UI.removeCallbacks(RELEASE);
            UI.postDelayed(RELEASE, KEEP_MS + 1000);
            if (Demo.on()) return;
            // The cluster and its listener are made on the UI thread, as the page makes them (the caller is a short-lived
            // receiver thread with no Looper).
            UI.post(new Runnable() { @Override public void run() {
                synchronized (Temp.class) {
                    boolean fresh = listener == null;
                    try {
                        if (cluster == null) cluster = Bridge.cluster(c.getApplicationContext());
                        if (listener == null) listener = Bridge.listen(cluster);
                    } catch (Throwable t) { Log.w(TAG, "ev: no NavigationCluster: " + t); }
                    if (fresh && watcher == null) since = System.currentTimeMillis();
                    if (fresh || SystemClock.elapsedRealtime() - asked >= 9000) request();
                }
            } });
        }

        private static final long KEEP_MS = 30000;
        private static long keepUntil, asked;
        private static final Runnable RELEASE = new Runnable() { @Override public void run() {
            synchronized (Temp.class) {
                if (watcher != null || SystemClock.elapsedRealtime() < keepUntil) return;   // the page (or a newer keep) has it
                unlisten();
            }
        } };

        private static void unlisten() {
            if (cluster != null && listener != null) {
                try { Bridge.unlisten(cluster, listener); } catch (Throwable t) { Log.w(TAG, "ev: removeListener failed: " + t); }
            }
            listener = null;
        }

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
            if (SystemClock.elapsedRealtime() < keepUntil) return;   // Home's widget still wants it: RELEASE ends it
            unlisten();
        }

        static synchronized void request() {
            if (cluster == null || listener == null) return;
            asked = SystemClock.elapsedRealtime();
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
