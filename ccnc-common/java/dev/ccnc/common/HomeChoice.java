package dev.ccnc.common;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The default home screen (the "Always" answer in Android's Home chooser).
 *
 * Android keeps that answer as a preferred activity for the HOME intent, stored with the set of home apps it was
 * chosen from. The Gen5W setup has no screen to clear it, so a wrong tap on Always used to stick:
 *   - Always on the stock home: uninstalling ccNC drops only ccNC's own preferences, so the stock one stays. After
 *     a reinstall the set of home apps is the same as when it was chosen again, so Android keeps answering stock and
 *     never asks again.
 *   - Always on ccNC Home: dropped when ccNC Home is uninstalled, but an uninstall keeps Home until the restart, so
 *     reinstalling before the restart kept it too.
 *
 * Clearing another app's preferences needs SET_PREFERRED_APPLICATIONS, which root has, so the clear runs in a root
 * process: this class's {@link #main} under app_process, given any ccNC apk as its class path (every ccNC app carries
 * ccnc-common). The package's scripts run it the same way. In the app, {@link #reset} runs it through NEMESIS root,
 * then {@link #ask} opens Android's own Home chooser so the owner picks again.
 *
 *   CLASSPATH=<ccNC apk> app_process /system/bin dev.ccnc.common.HomeChoice status|clear
 * status  prints each preferred HOME activity, one component per line, or "none"
 * clear   clears every package that has a preferred HOME activity (plus ccNC Home and the stock home), prints what
 *         it cleared. Other preferences of those packages go too: home apps here have no others.
 */
public final class HomeChoice {
    private HomeChoice() {}

    static final String TAG = "ccncHome";
    public static final String CCNC_HOME = "dev.ccnc.home";
    public static final String STOCK_HOME = "com.android.launcher3";

    /** Default home is ccNC Home / the stock home / another app / none (Android asks). */
    public static final int CCNC = 1, STOCK = 2, OTHER = 3, NONE = 0;

    // ---- in an app ----

    /** Which home the Home key opens without asking. */
    public static int current(Context c) {
        try {
            ResolveInfo r = c.getPackageManager().resolveActivity(homeIntent(), PackageManager.MATCH_DEFAULT_ONLY);
            if (r == null || r.activityInfo == null) return NONE;
            String p = r.activityInfo.packageName;
            // No default: the HOME intent resolves to the chooser itself (package "android", ResolverActivity).
            if ("android".equals(p) || r.activityInfo.name.endsWith("ResolverActivity")) return NONE;
            if (CCNC_HOME.equals(p)) return CCNC;
            if (STOCK_HOME.equals(p)) return STOCK;
            return OTHER;
        } catch (Throwable t) {
            return NONE;
        }
    }

    public static String currentLabel(Context c) {
        switch (current(c)) {
            case CCNC: return "ccNC Home";
            case STOCK: return "Stock Home";
            case OTHER: return "Another App";
            default: return "Ask Every Time";
        }
    }

    /**
     * Clears the default home through NEMESIS root (blocking: call it off the main thread). Returns null when the
     * default is gone, otherwise why not.
     */
    public static String reset(Context c) {
        if (current(c) == NONE) return null;
        String r = DevMenu.root(command(c.getPackageCodePath(), "clear"), 30000);
        Log.i(TAG, "reset: " + r);
        if (current(c) == NONE) return null;
        // Without root the app can still drop its own preference (no permission needed for that).
        try { c.getPackageManager().clearPackagePreferredActivities(c.getPackageName()); } catch (Throwable ignored) { }
        if (current(c) == NONE) return null;
        return r;
    }

    /** Android's Home chooser (with Always / Just once), as the Home key shows it when there's no default. */
    public static void ask(Context c) {
        try {
            c.startActivity(homeIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) { Log.w(TAG, "home chooser", t); }
    }

    static Intent homeIntent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    }

    /**
     * The root shell command that runs {@link #main} from apk. Sets the start-up environment app_process needs
     * (BOOTCLASSPATH from /init.environ.rc when the root shell doesn't have it, as bin/lp-welcome does).
     */
    public static String command(String apk, String what) {
        return "b=$BOOTCLASSPATH; [ -n \"$b\" ] || while read x y z; do [ \"$x\" = export ] && [ \"$y\" = BOOTCLASSPATH ] && b=$z; done < /init.environ.rc; "
                + "BOOTCLASSPATH=$b ANDROID_ROOT=/system ANDROID_DATA=/data CLASSPATH='" + apk + "' "
                + "/system/bin/app_process /system/bin " + HomeChoice.class.getName() + " " + what;
    }

    // ---- as root (app_process) ----

    public static void main(String[] a) {
        String cmd = a.length > 0 ? a[0] : "";
        try {
            Object pm = packageService();
            if (cmd.equals("status")) {
                List<IntentFilter> f = new ArrayList<IntentFilter>();
                List<ComponentName> act = new ArrayList<ComponentName>();
                preferred(pm, f, act);
                int n = 0;
                for (int i = 0; i < f.size() && i < act.size(); i++)
                    if (isHome(f.get(i))) { System.out.println(act.get(i).flattenToShortString()); n++; }
                if (n == 0) System.out.println("none");
            } else if (cmd.equals("clear")) {
                Set<String> pkgs = homePackages(pm);
                pkgs.add(CCNC_HOME);
                pkgs.add(STOCK_HOME);
                Method clear = pm.getClass().getMethod("clearPackagePreferredActivities", String.class);
                for (String p : pkgs) {
                    clear.invoke(pm, p);
                }
                Set<String> left = homePackages(pm);
                System.out.println(left.isEmpty() ? "default home cleared" : "still a default home: " + left);
                if (!left.isEmpty()) System.exit(1);
            } else {
                System.err.println("usage: HomeChoice status|clear");
                System.exit(2);
            }
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t; // reflection wraps the service's exception
            System.err.println("HomeChoice " + cmd + ": " + c);
            System.exit(1);
        }
    }

    /** IPackageManager, straight from the service manager (no Context in app_process). */
    static Object packageService() throws Exception {
        Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "package");
        Object pm = Class.forName("android.content.pm.IPackageManager$Stub")
                .getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, b);
        if (pm == null) throw new IllegalStateException("no package service");
        return pm;
    }

    /** Every preferred activity of the calling user (packageName null = all packages). */
    static void preferred(Object pm, List<IntentFilter> f, List<ComponentName> act) throws Exception {
        pm.getClass().getMethod("getPreferredActivities", List.class, List.class, String.class).invoke(pm, f, act, null);
    }

    static Set<String> homePackages(Object pm) throws Exception {
        List<IntentFilter> f = new ArrayList<IntentFilter>();
        List<ComponentName> act = new ArrayList<ComponentName>();
        preferred(pm, f, act);
        Set<String> s = new LinkedHashSet<String>();
        for (int i = 0; i < f.size() && i < act.size(); i++) if (isHome(f.get(i))) s.add(act.get(i).getPackageName());
        return s;
    }

    static boolean isHome(IntentFilter f) {
        return f != null && f.hasAction(Intent.ACTION_MAIN) && f.hasCategory(Intent.CATEGORY_HOME);
    }
}
