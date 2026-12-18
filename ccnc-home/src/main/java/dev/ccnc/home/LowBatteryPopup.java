package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import dev.ccnc.common.Fonts;
import dev.ccnc.common.Notice;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;
import dev.ccnc.common.Themes;

import java.util.Locale;

/**
 * ccNC's low-battery popup, in place of the EV app's own (HKMC_TAppEV3, LowBatteryActivity).
 *
 * The stock EV app still decides when: its EV_Service watches the car's low-SOC alert level (CAN, HEVListener
 * onEconomicChargeTimeChanged[11]) and launches its popup when the level rises to 1 or 2 with the ignition on, not
 * charging, and no emergency. The LivePatch step "lowbattery" turns that one launch into a broadcast with the
 * same intent (action {@link #ACTION}, the stock activity's type descriptor, every extra the stock popup reads) and
 * drops the EV app's request that CarPlay give up its screen first.
 *
 * {@link Receiver} shows a compact {@link Popup} as an overlay window over whatever is on screen, CarPlay included,
 * the way ccNC Climate's seat popup does: no activity starts and CarPlay keeps running underneath. Without the overlay
 * permission (an emulator) a {@link Notice} shows instead.
 *
 * It keeps the stock popup's handshake with EV_Service: CREATE when it opens (EV_Service then sends DATA_CHANGED with fresh
 * figures and doesn't launch again while it is up), DESTROY when it closes. On alert level 0 it closes, as the stock one.
 *
 * Where the EV app shows a short OSD instead (a call, the rear camera, valet mode), that OSD is a notification:
 * MediaNotificationBlocker removes it and {@link #osd} shows ccNC's bottom notice.
 *
 * Emulator test (no EV app there), with a debuggable build and the overlay permission:
 *   adb shell am broadcast -a 'Lcom/hkmc/daudio/app/ev3/service/popup/LowBatteryActivity;' -n 'dev.ccnc.home/.LowBatteryPopup$Receiver' \
 *       --ei low_soc_alert 2 --ei display_soc 9 --ei display_dte 38 --ei display_trip_unit 1
 */
final class LowBatteryPopup {
    static final String TAG = "ccncLowBat";
    /** The patched EV app's broadcast (see DexPatch lowbattery). */
    static final String ACTION = "Lcom/hkmc/daudio/app/ev3/service/popup/LowBatteryActivity;";
    static final String EV_PKG = "com.hkmc.daudio.app.ev3";
    static final String EV = "com.hkmc.daudio.app.ev.";
    static final String CREATE = EV + "ACTION_CREATE_LOW_BATTERY_POPUP", DESTROY = EV + "ACTION_DESTROY_LOW_BATTERY_POPUP",
            DATA = EV + "ACTION_DATA_CHANGED_LOW_BATTERY_POPUP", FINISH = EV + "ACTION_FINISH_LOW_BATTERY_POPUP";
    /** The stock popup closes the EV app's other two popups when it opens; they send FINISH (ours closes) when they do. */
    static final String[] FINISH_OTHERS = {EV + "ACTION_FINISH_CHARGING_FAULT_POPUP", EV + "ACTION_FINISH_CLIMATE_WARNING_POPUP"};
    /** The stock popup's "nearby charging stations": the navigation's charger search (Value1 31, From 5 = the EV app). */
    static final String NAVI_SHORTCUT = "com.hkmc.intent.action.ACTION_NAVI_SHORTCUT";
    static final String NAVI_PKG = "com.mnsoft.navi";
    static final int WIDTH_DP = 440, GAUGE_DP = 64;
    static final int RED = 0xFFE5484D, AMBER = 0xFFF2A93B;

    /** The patched EV app's broadcast: shows the popup (or updates it when it is already up). */
    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (i == null || !ACTION.equals(i.getAction())) return;
            if (dev.ccnc.common.Backend.hmgapi()) return; // EV3 retains its own dialog
            Log.i(TAG, "low battery: alert " + i.getIntExtra("low_soc_alert", -1) + ", " + i.getIntExtra("display_soc", -1) + " %");
            show(c.getApplicationContext(), i);
        }
    }

    private static final Handler ui = new Handler(Looper.getMainLooper());
    /** The popup that is up, or null. Main thread only. */
    private static LowBatteryPopup up;

    private final Context app;
    private Intent data;
    private Popup pop;
    private Gauge gauge;

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (FINISH.equals(i.getAction())) { close(); return; }
            if (i.getIntExtra("low_soc_alert", -1) == 0) { close(); return; }   // DATA_CHANGED, level 0: as stock
            Intent n = new Intent(data);
            if (i.getExtras() != null) n.putExtras(i.getExtras());
            update(n);
        }
    };

    private LowBatteryPopup(Context app) { this.app = app; }

    static void show(final Context app, final Intent i) {
        ui.post(new Runnable() { @Override public void run() {
            if (i.getIntExtra("low_soc_alert", -1) == 0) { if (up != null) up.close(); return; }   // the stock popup closes at once on 0
            if (up != null) { up.update(i); return; }
            if (!new LowBatteryPopup(app).open(i)) Notice.warn(app, "Low battery. Charge soon.");
        } });
    }

    private boolean open(Intent i) {
        data = new Intent(i);
        try { Themes.apply(app); } catch (Throwable ignored) { }
        final boolean navi = hasNavi(app);
        gauge = new Gauge(app);
        pop = new Popup(app, "Low Battery", subtitle(i)).overlay().width(WIDTH_DP).noClose();
        pop.lead(gauge, GAUGE_DP);
        pop.buttons(navi ? new String[]{"OK", "Find Chargers"} : new String[]{"OK"}, true, new Popup.Pick() {
            @Override public void onPick(int idx) { if (navi && idx == 1) findChargers(); }
        });
        pop.countdown(0, COUNTDOWN_S);   // OK closes it by itself after 5 s
        pop.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) { pop = null; close(); }
        });
        gauge.set(i);
        up = this;
        wake();
        try {
            pop.show();
        } catch (Throwable t) {   // no overlay permission (emulator) or no window: the caller shows a notice
            Log.w(TAG, "overlay not shown", t);
            restore();
            up = null;
            pop = null;
            return false;
        }
        for (String f : FINISH_OTHERS) app.sendBroadcast(new Intent(f));
        IntentFilter f = new IntentFilter(FINISH);
        f.addAction(DATA);
        app.registerReceiver(events, f);
        app.sendBroadcast(new Intent(CREATE));
        return true;
    }

    /*
     * Like the stock popup: a warning that comes while the display is off (the Display Off button) or the unit is
     * switched off turns it on (power on with audio off, after 500 ms as stock), and closing puts it back the way it was.
     * MicomPowerManager / ModeManager by reflection (no-ops on an emulator).
     */
    private boolean screenWasOff, powerWasOff;
    /** The pending 500 ms power step (on at open, off at close): the other one cancels it, so the unit never flickers. */
    private static Runnable powerStep;

    private void wake() {
        final Object pm = manager("com.hkmc.power.MicomPowerManager"), mm = manager("com.hkmc.mode.ModeManager");
        if (powerStep != null) { ui.removeCallbacks(powerStep); powerStep = null; }
        if (Boolean.TRUE.equals(call(pm, "isPowerOff"))) {
            powerWasOff = true;
            ui.postDelayed(powerStep = new Runnable() { @Override public void run() { powerStep = null; if (Boolean.TRUE.equals(call(pm, "isPowerOff"))) call(pm, "powerOnWithAvOff"); } }, 500);
            Log.i(TAG, "unit was off: power on, audio off");
        }
        if (Boolean.FALSE.equals(call(mm, "isScreenOn"))) {
            screenWasOff = true;
            call(pm, "setScreenOn", true);
            Log.i(TAG, "display was off: on");
        }
    }

    private void restore() {
        boolean was = screenWasOff || powerWasOff;
        if (powerStep != null) { ui.removeCallbacks(powerStep); powerStep = null; }
        if (was && inCall()) { Log.i(TAG, "call active: display and power left on"); screenWasOff = powerWasOff = false; return; }   // as stock
        final Object pm = manager("com.hkmc.power.MicomPowerManager"), mm = manager("com.hkmc.mode.ModeManager");
        if (screenWasOff && Boolean.TRUE.equals(call(mm, "isScreenOn"))) { call(pm, "setScreenOn", false); Log.i(TAG, "display back off"); }
        if (powerWasOff) ui.postDelayed(powerStep = new Runnable() { @Override public void run() {
            powerStep = null;
            if (Boolean.FALSE.equals(call(pm, "isPowerOff"))) { call(pm, "powerOff"); Log.i(TAG, "unit back off"); }
        } }, 500);
        screenWasOff = powerWasOff = false;
    }

    /** A phone call (Bluetooth or CarPlay) has the audio in call mode. */
    private boolean inCall() {
        try {
            int m = ((android.media.AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).getMode();
            return m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION || m == android.media.AudioManager.MODE_RINGTONE;
        } catch (Throwable t) { return false; }
    }

    private Object manager(String cls) {
        try { return Class.forName(cls).getConstructor(Context.class).newInstance(app); } catch (Throwable t) { return null; }
    }

    private static Object call(Object o, String name, Object... args) {
        if (o == null) return null;
        try {
            for (java.lang.reflect.Method m : o.getClass().getMethods())
                if (m.getName().equals(name) && m.getParameterTypes().length == args.length) return m.invoke(o, args);
        } catch (Throwable t) { Log.w(TAG, name, t); }
        return null;
    }

    /*
     * The stock popup closes as soon as another screen comes to the front. This one is an overlay that takes every touch,
     * so OK closes it by itself after COUNTDOWN_S (a ring around OK (in its text colour) runs down), and it never stays over a screen
     * the driver went to with a hard key.
     */
    static final int COUNTDOWN_S = 5;

    private void update(Intent i) {
        data = new Intent(i);
        if (pop != null) pop.subtitle(subtitle(i));
        if (gauge != null) gauge.set(i);
    }

    private void close() {
        if (up != this) return;
        up = null;
        restore();
        try { app.unregisterReceiver(events); } catch (Throwable ignored) { }
        if (pop != null) { Popup p = pop; pop = null; p.setOnDismissListener(null); try { p.dismiss(); } catch (Throwable ignored) { } }
        app.sendBroadcast(new Intent(DESTROY));
    }

    /** "About 38 km left" (the percentage is in the gauge), or "Charge soon." when the car doesn't know the range. */
    static String subtitle(Intent i) {
        String r = range(i);
        return r != null ? r + " left" : "Charge soon.";
    }

    /**
     * The range as the stock popup shows it: display_dte is in km and is converted when the car uses miles
     * (display_trip_unit 2). Unknown (null) when the car says so: -1, 65535, display_dte_off,
     * or alert level 3 / 7 on an older CAN DB (candb_gen below 2).
     */
    static String range(Intent i) {
        int dte = i.getIntExtra("display_dte", -1), unit = i.getIntExtra("display_trip_unit", 3);
        int alert = i.getIntExtra("low_soc_alert", -1), gen = i.getIntExtra("candb_gen", -1);
        if (dte < 0 || dte >= 0xffff || i.getIntExtra("display_dte_off", 0) == 1 || (gen >= 0 && gen < 2 && (alert == 3 || alert == 7)))
            return null;
        // 3 = not reported: miles on a US unit (stock's region check: Build.PRODUCT has "_us"), km elsewhere
        boolean mi = unit == 2 || (unit != 1 && String.valueOf(android.os.Build.PRODUCT).split("-")[0].contains("_us"));
        int v = mi ? Math.round(dte * 0.6213592f) : dte;
        return String.format(Locale.US, "About %d %s", v, mi ? "mi" : "km");
    }

    static boolean hasNavi(Context c) {
        try { c.getPackageManager().getPackageInfo(NAVI_PKG, 0); return true; }
        catch (Throwable t) { return false; }
    }

    private void findChargers() {
        Intent n = new Intent(NAVI_SHORTCUT);
        n.putExtra("Value1", 31);
        n.putExtra("From", 5);
        app.sendBroadcast(n);
    }

    /** The battery ring: the charge left as an arc (red at alert level 2, amber at 1) with the percentage inside. */
    static final class Gauge extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int soc = -1, color = RED;

        Gauge(Context c) {
            super(c);
            float dp = c.getResources().getDisplayMetrics().density;
            for (Paint p : new Paint[]{track, arc}) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(5 * dp); p.setStrokeCap(Paint.Cap.ROUND); }
            track.setColor(Popup.softFill());
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setTextSize(18 * dp);
            try { txt.setTypeface(Fonts.get(c, Fonts.SEMIBOLD)); } catch (Throwable ignored) { }
        }

        void set(Intent i) {
            int s = i.getIntExtra("display_soc", -1);
            soc = s >= 0 && s <= 100 ? s : -1;
            color = i.getIntExtra("low_soc_alert", 2) == 1 ? AMBER : RED;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = arc.getStrokeWidth() / 2f;
            r.set(w, w, getWidth() - w, getHeight() - w);
            c.drawOval(r, track);
            arc.setColor(color);
            if (soc > 0) c.drawArc(r, -90f, Math.max(6f, 360f * soc / 100f), false, arc);
            txt.setColor(soc >= 0 ? color : Palette.SUBTEXT);
            Paint.FontMetrics fm = txt.getFontMetrics();
            c.drawText(soc >= 0 ? soc + "%" : "--", getWidth() / 2f, getHeight() / 2f - (fm.ascent + fm.descent) / 2f, txt);
        }
    }

    /**
     * The EV app's low-battery OSD (a notification: tag MUSIC_OSD_TAG, id 1000, its low_battery_warnning_osd_message
     * text) shown instead of the popup during a call or with the rear camera: true when it is that one and ccNC's notice
     * went up in its place. Other EV app OSDs stay stock, and so does this one when the step isn't applied.
     */
    static boolean osd(Context c, String pkg, String tag, int id, CharSequence text) {
        if (!EV_PKG.equals(pkg) || !"MUSIC_OSD_TAG".equals(tag) || id != 1000 || text == null) return false;
        if (dev.ccnc.common.Backend.hmgapi()) return false;
        if (!"applied".equals(dev.ccnc.common.SystemChanges.record("lowbattery"))) return false;
        String own;
        try {
            Resources r = c.getPackageManager().getResourcesForApplication(EV_PKG);
            int sid = r.getIdentifier("low_battery_warnning_osd_message", "string", EV_PKG);
            if (sid == 0 || !(own = norm(r.getString(sid))).equals(norm(text.toString()))) return false;
        } catch (Throwable t) { return false; }
        // ccNC's wording in English (as the climate notices); the car's own text in other languages
        ClimateNotice.show(c, new ClimateNotice.Match(ClimateNotice.WARN, "en".equals(Locale.getDefault().getLanguage()) ? "Low battery. Charge soon." : own));
        return true;
    }

    private static String norm(String s) { return s.replaceAll("\\s+", " ").trim(); }
}
