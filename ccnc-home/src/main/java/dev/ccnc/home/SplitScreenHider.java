package dev.ccnc.home;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * Hides the Gen5W right-screen (split screen) tab. ccNC has no split screen.
 *
 * The tab lives in com.mobis.splitscreen.right (SplitScreenHome), which also draws the volume and
 * media OSDs and the call banners, so the package stays enabled. The service's own API
 * (SplitScreenManager, bootclasspath automotive.jar) has a per-activity "button off" list: when a
 * listed activity is resumed the tab is hidden. We put every activity of every installed app on it,
 * turn the panel itself off the way the stock General Settings does, and hide the button now.
 * The list is in memory in the service, so this runs on every Home start and again later.
 *
 * <p>The panel-off is the owner's setting (isUser = true) and would outlive ccNC: before the first change the
 * stock value (Settings.System split_screen_on) is kept, and {@link #restore} (run by ccNC's uninstall through
 * {@link SplitRestoreReceiver}) turns the panel back on unless it was off before ccNC.
 */
final class SplitScreenHider {

    static final String TAG = "ccncSplit";

    private final Context ctx;
    private static android.os.HandlerThread thread;
    private static Handler worker;
    private static boolean listed;   // the per-activity list is in the service's memory: once per Home process
    private Object mgr;

    SplitScreenHider(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    /**
     * Off the main thread. The cheap part (panel off, tab hidden) at once, every time. The whole list (every
     * activity of every app from the package manager, then ~1000 calls into the service, each logged by it)
     * once per process and again 30 s later in case the service was still starting; at start-up it waits for
     * the start-up screen and ccNC's chooser to go (StartupHold), as it was one of the biggest loads then.
     * Main thread only.
     */
    void apply() {
        android.content.SharedPreferences p = ctx.getSharedPreferences("split", Context.MODE_PRIVATE);
        if (p.getBoolean("restored", false)) return;   // being uninstalled
        if (!p.contains("was_on")) {
            int was = -1;
            try { was = android.provider.Settings.System.getInt(ctx.getContentResolver(), "split_screen_on", -1); } catch (Throwable ignored) { }
            p.edit().putInt("was_on", was).commit();
            Log.i(TAG, "split screen before ccNC: split_screen_on=" + was);
        }
        if (worker == null) {
            thread = new android.os.HandlerThread("ccncSplit", android.os.Process.THREAD_PRIORITY_BACKGROUND);
            thread.start();
            worker = new Handler(thread.getLooper());
        }
        worker.post(new Runnable() { @Override public void run() { run1(false); } });
        if (!listed) {
            listed = true;
            dev.ccnc.common.StartupHold.run("splitList", new Runnable() { @Override public void run() {
                worker.post(new Runnable() { @Override public void run() { run1(true); } });
                worker.postDelayed(new Runnable() { @Override public void run() { run1(true); } }, 30000);
            } });
        }
    }

    private void run1(boolean full) {
        try {
            if (mgr == null) {
                Class<?> c = Class.forName("com.hkmc.split.manager.SplitScreenManager");
                mgr = c.getMethod("getInstance", Context.class).invoke(null, ctx);
            }
            call("requestSplitScreenOn", false, true);
            call("requestSplitButton", false);
            if (!full) return;
            int n = 0;
            for (String cls : activityClasses()) if (call("addBtnOffScreen", cls)) n++;
            Log.i(TAG, "split screen: panel off, tab hidden, " + n + " activity classes on the button-off list");
        } catch (Throwable t) {
            Log.w(TAG, "split screen service not reachable", t);
        }
    }

    /** Puts the panel back as it was before ccNC (on, unless the owner had it off); for the uninstall. */
    static void restore(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("split", Context.MODE_PRIVATE);
        p.edit().putBoolean("restored", true).commit();
        int was = p.getInt("was_on", -1);
        if (was == 0) { Log.i(TAG, "split screen was off before ccNC: left off"); return; }
        SplitScreenHider h = new SplitScreenHider(c);
        try {
            h.mgr = Class.forName("com.hkmc.split.manager.SplitScreenManager").getMethod("getInstance", Context.class).invoke(null, h.ctx);
            boolean a = h.call("requestSplitScreenOn", true, true), b = h.call("requestSplitButton", true);
            Log.i(TAG, "split screen restored (panel " + a + ", button " + b + ")");
        } catch (Throwable t) {
            Log.w(TAG, "split screen not restored", t);
        }
    }

    private List<String> activityClasses() {
        List<String> out = new ArrayList<String>();
        PackageManager pm = ctx.getPackageManager();
        for (PackageInfo p : pm.getInstalledPackages(PackageManager.GET_ACTIVITIES)) {
            if (p.activities == null) continue;
            for (ActivityInfo a : p.activities) out.add(a.name);
        }
        return out;
    }


    /** Calls the manager method with this name and argument count; false if it isn't there or fails. */
    private final java.util.HashMap<String, Method> methods = new java.util.HashMap<String, Method>();

    private boolean call(String name, Object... args) {
        try {
            String key = name + "/" + args.length;
            Method found = methods.get(key);
            if (found == null) {
                for (Method m : mgr.getClass().getMethods()) {
                    if (m.getName().equals(name) && m.getParameterTypes().length == args.length) { found = m; break; }
                }
                if (found != null) methods.put(key, found);
            }
            if (found != null) {
                found.invoke(mgr, args);
                return true;
            }
            Log.w(TAG, "no method " + key);
        } catch (Throwable t) {
            Log.w(TAG, name + " failed", t);
        }
        return false;
    }
}
