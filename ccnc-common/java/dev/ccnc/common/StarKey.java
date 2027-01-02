package dev.ccnc.common;

import android.content.Context;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.List;

/**
 * ccNC apps as functions of the car's star buttons: Custom Button ☆ on the head unit (persist.sys.key.custom) and ★ on
 * the steering wheel (persist.sys.key.swrccustom). ccNC Setup's Button page offers them beside the stock functions.
 *
 * The unit's mode service (com.hkmc.micom.ModeKeyDispatcher) stores any action it is given and broadcasts it on a press,
 * so each app has an action of its own, {@link #PREFIX} + the end of its package name. ccNC Home's StarKeyReceiver
 * declares every one of them in its manifest and opens the app: a new app here needs its action there too.
 */
public final class StarKey {
    private StarKey() {}

    public static final String PREFIX = "dev.ccnc.star.";
    /** Not a button function: asks ccNC Home to set a star button that opens a ccNC app back to None (uninstall). */
    public static final String RESET = PREFIX + "RESET";

    public static final String HEAD_PROP = "persist.sys.key.custom", WHEEL_PROP = "persist.sys.key.swrccustom";
    /** The stock "None" of each button. */
    public static final String HEAD_NONE = "com.mobis.intent.action.CUSTOM_SHORTCUT",
            WHEEL_NONE = "com.mobis.intent.action.SWRC_CUSTOM_SHORTCUT";
    /** ModeManager.setKey's key type for the steering wheel's button. */
    public static final int WHEEL_KEY = 5;

    /** The apps offered, in the order they are listed: {end of the package name, name, stock app the car must have or null}. */
    private static final String[][] APPS = {
            {"media", "Media", null},
            {"navi", "Navigation", null},
            {"phone", "Phone", null},
            {"climate", "Climate", null},
            {"radio", "Radio", null},
            {"weather", "Weather", null},
            {"ev", "EV", "com.hkmc.daudio.app.ev3"},
            {"dog", "Dog Mode", "com.hkmc.daudio.app.ev3"},
            {"phev", "Plug-in Hybrid", "com.hkmc.daudio.app.phev2"},
            {"voicememo", "Voice Memo", null},
            {"automation", "Automation", null},
            {"profile", "Profile", null},
            {"settings", "Setup", null},
    };

    /** Not an app: starts the routines set to this button in ccNC Automation (Runner.Wake takes the broadcast itself). */
    public static final String RUN_HEAD = PREFIX + "run_head", RUN_WHEEL = PREFIX + "run_wheel";

    /** What a press does while the button's app is already on screen ({@link #again}). */
    public static final int AGAIN_NOTHING = 0, AGAIN_LAST = 1, AGAIN_PHONE = 2, AGAIN_HOME = 3;
    public static final String[] AGAIN = {"Do Nothing", "Return to the Last App", "Open CarPlay or Android Auto", "Go Home"};

    /** Settings.System key (ccNC Setup writes it, ccNC Home reads it) of AGAIN for the app {@code action} opens. */
    public static String againKey(String action) { return "ccnc_star_again_" + action.substring(PREFIX.length()); }

    public static int again(Context c, String action) {
        try { return android.provider.Settings.System.getInt(c.getContentResolver(), againKey(action), AGAIN_NOTHING); }
        catch (Throwable t) { return AGAIN_NOTHING; }
    }

    /** A button's action now, "" when never set or unreadable. */
    public static String current(boolean wheel) {
        try { return String.valueOf(Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, wheel ? WHEEL_PROP : HEAD_PROP, "")); }
        catch (Throwable t) { return ""; }
    }

    /** Sets a button's action through the mode service, as the stock Button settings do. */
    public static boolean set(Context c, boolean wheel, String action) {
        try {
            Class<?> k = Class.forName("com.hkmc.mode.ModeManager");
            Object mm = k.getConstructor(Context.class).newInstance(c.getApplicationContext());
            if (wheel) k.getMethod("setKey", int.class, String.class).invoke(mm, WHEEL_KEY, action);
            else k.getMethod("setCustomKey", String.class).invoke(mm, action);
            return true;
        } catch (Throwable t) { android.util.Log.w("ccncStar", "set", t); return false; }
    }

    public static boolean ours(String action) { return action != null && action.startsWith(PREFIX); }

    /** The package a button action opens, or null when it isn't one of ours. */
    public static String pkg(String action) {
        if (!ours(action)) return null;
        String end = action.substring(PREFIX.length());
        for (String[] a : APPS) if (a[0].equals(end)) return "dev.ccnc." + end;
        return null;
    }

    /** {action, label} of each ccNC app this car has, and of running a button's routines. */
    public static List<String[]> list(Context c, boolean wheel) {
        PackageManager pm = c.getPackageManager();
        List<String[]> out = new ArrayList<String[]>();
        for (String[] a : APPS) {
            if (!installed(pm, "dev.ccnc." + a[0]) || a[2] != null && !installed(pm, a[2])) continue;
            out.add(new String[]{PREFIX + a[0], "ccNC " + Lang.t(a[1])});
        }
        if (installed(pm, "dev.ccnc.automation")) out.add(new String[]{wheel ? RUN_WHEEL : RUN_HEAD, Lang.t("Run Automations")});
        return out;
    }

    private static boolean installed(PackageManager pm, String pkg) {
        try { pm.getPackageInfo(pkg, 0); return true; } catch (Throwable t) { return false; }
    }
}
