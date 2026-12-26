package dev.ccnc.home;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.util.Log;

import java.util.List;

/**
 * The car's NAV key opens ccNC Navigation, the MEDIA key's source list opens ccNC Media and the SETUP key opens ccNC
 * Settings, without patching anything.
 *
 * The unit's mode service sends these keys as ordered broadcasts with no permission (NAVI_SHORTCUT, MEDIAGATE_SHORTCUT,
 * SETUP_SHORTCUT),
 * and every stock receiver sits at priority 0. This one is at 1000, so it runs first and stops the stock app opening.
 * It lives in Home because Home is never a "stopped" package (the broadcasts don't include stopped packages).
 * Removing ccNC, or setting ccnc_hardkeys = 0 (adb: settings put global ccnc_hardkeys 0), gives the stock keys back.
 * Holding SETUP opens the stock settings' main menu (stock: its General page, one level down), the way to a stock setting
 * ccNC Settings doesn't have.
 * The MAP key stays stock: ccNC Navigation's Map tile opens the same stock map.
 */
public final class HardKeyReceiver extends BroadcastReceiver {
    static final String TAG = "ccncKeys";
    static final String NAVI = "com.hkmc.intent.action.NAVI_SHORTCUT";
    static final String SETUP = "com.hkmc.intent.action.SETUP_SHORTCUT";
    /** SETUP held: the mode service's own action for it, answered by the stock General settings. */
    static final String SETUP_LONG = "com.hkmc.intent.action.SETUP_SHORTCUT_LONG";
    static final ComponentName STOCK_SETTINGS = new ComponentName("com.android.settings", "com.android.settings.Settings");
    static final String MEDIAGATE = "com.mobis.intent.action.MEDIAGATE_SHORTCUT";
    static final String X_REASON = "com.hkmc.mode.EXTRA_SHORTCUT_REASON";
    static final String HARD_KEY = "dev.ccnc.action.HARD_KEY";
    /** ModeConstants.ShortcutReason: hardware key, long press, custom key, steering-wheel key. */
    static final int HWKEY = 3, HWLONGKEY = 0xe, HWKEY_CUSTOM = 0x12, HWKEY_SWRC = 0x13;
    static final String NAVI_PKG = "dev.ccnc.navi", MEDIA_PKG = "dev.ccnc.media", SETTINGS_PKG = "dev.ccnc.settings";
    /** Receivers that only watch the NAV key (they open nothing); they still get a copy after we stop the broadcast. */
    static final String[] NAVI_WATCHERS = {"com.nemesis.manager", "com.hkmc.telematics.service", "com.mnsoft.navipopupservice"};
    /** The SETUP key's watchers: NEMESIS Manager (it opens on three quick SETUP presses) and the navigation popups. */
    static final String[] SETUP_WATCHERS = {"com.nemesis.manager", "com.mnsoft.navipopupservice"};

    @Override public void onReceive(Context c, Intent i) {
        if (!isOrderedBroadcast()) return;                        // a copy sent directly: not the key
        int reason = i.getIntExtra(X_REASON, -1);
        String act = i.getAction();
        if (act != null && act.startsWith("com.hkmc.intent.action.") && act.endsWith("_SHORTCUT")
                && !NAVI.equals(act) && !MEDIAGATE.equals(act) && !SETUP.equals(act)) { radioKey(c, i, reason); return; }
        if (reason != HWKEY && reason != HWLONGKEY && reason != HWKEY_CUSTOM && reason != HWKEY_SWRC) return;
        if (!enabled(c)) return;
        String a = i.getAction();
        if (NAVI.equals(a)) {
            if (NAVI_PKG.equals(top(c))) return;                    // second press on ccNC Navigation: stock navigation
            if (!open(c, NAVI_PKG, i)) return;
            abortBroadcast();
            for (String p : NAVI_WATCHERS) {
                try { c.sendBroadcast(new Intent(i).setPackage(p)); } catch (Throwable ignored) { }
            }
            Log.i(TAG, "NAV key -> ccNC Navigation");
        } else if (SETUP.equals(a)) {
            if (SETTINGS_PKG.equals(top(c))) return;                // second press on ccNC Settings: the stock settings
            if (!open(c, SETTINGS_PKG, i)) return;
            abortBroadcast();
            for (String p : SETUP_WATCHERS) {
                try { c.sendBroadcast(new Intent(i).setPackage(p)); } catch (Throwable ignored) { }
            }
            Log.i(TAG, "SETUP key -> ccNC Settings");
        } else if (SETUP_LONG.equals(a)) {
            try {
                c.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(STOCK_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable t) { Log.w(TAG, "stock settings: leaving the held key to stock", t); return; }
            abortBroadcast();
            Log.i(TAG, "SETUP held -> stock settings");
        } else if (MEDIAGATE.equals(a)) {
            if (MEDIA_PKG.equals(top(c))) {                         // the list is showing: close it, like stock
                abortBroadcast();
                try {
                    c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable ignored) { }
                Log.i(TAG, "MEDIA key on ccNC Media -> Home");
                return;
            }
            if (!open(c, MEDIA_PKG, i)) return;
            abortBroadcast();
            Log.i(TAG, "MEDIA key (source list) -> ccNC Media");
        }
    }

    static final String RADIO_PKG = "dev.ccnc.radio", STOCK_RADIO_PKG = "com.hkmc.av.app.radiona";
    static final String X_RUNNING = "com.hkmc.mode.EXTRA_RUNNING_STATE";

    /**
     * The MEDIA key while the radio (FM, AM, SiriusXM) plays: the mode service starts the stock radio's service with
     * this action and that service opens its own screen ~100 ms later, which a receiver can't stop. So ccNC Radio is
     * opened over it once it's up. Only for a key (shortcut reason) asking for the screen (running state 1, foreground);
     * the source changes ccNC Radio makes itself come with running state 2 (background) and are left alone.
     */
    private void radioKey(final Context c, Intent i, int reason) {
        if (reason != HWKEY && reason != HWLONGKEY && reason != HWKEY_CUSTOM && reason != HWKEY_SWRC) return;
        if (i.getIntExtra(X_RUNNING, -1) != 1 || !enabled(c)) return;
        if (c.getPackageManager().getLaunchIntentForPackage(RADIO_PKG) == null) return;
        final String why = i.getAction();
        final Context app = c.getApplicationContext();
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final long until = android.os.SystemClock.uptimeMillis() + 2000;
        h.post(new Runnable() { @Override public void run() {
            String top = top(app);
            if (STOCK_RADIO_PKG.equals(top) || android.os.SystemClock.uptimeMillis() > until) {
                try {
                    app.startActivity(new Intent(HARD_KEY).setComponent(new ComponentName(RADIO_PKG, RADIO_PKG + ".MainActivity"))
                            .putExtra("key", why).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                    Log.i(TAG, why + " -> ccNC Radio (over " + top + ")");
                } catch (Throwable t) { Log.w(TAG, "can't open ccNC Radio", t); }
                return;
            }
            h.postDelayed(this, 60);
        } });
    }

    static boolean enabled(Context c) {
        try { return !"0".equals(Settings.Global.getString(c.getContentResolver(), "ccnc_hardkeys")); }
        catch (Throwable t) { return true; }
    }

    /** Opens the ccNC app; false (stock path) if it isn't installed or won't start. */
    static boolean open(Context c, String pkg, Intent from) {
        try {
            c.startActivity(new Intent(HARD_KEY).setComponent(new ComponentName(pkg, pkg + ".MainActivity"))
                    .putExtra("key", from.getAction()).putExtra(X_REASON, from.getIntExtra(X_REASON, -1))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "can't open " + pkg + ": leaving the key to the stock app", t);
            return false;
        }
    }

    /** The package on screen (Home holds GET_TASKS). */
    static String top(Context c) {
        try {
            List<ActivityManager.RunningTaskInfo> t =
                    ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(1);
            return t.isEmpty() ? "" : t.get(0).topActivity.getPackageName();
        } catch (Throwable e) { return ""; }
    }
}
