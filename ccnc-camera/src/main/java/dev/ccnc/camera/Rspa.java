package dev.ccnc.camera;

import android.content.Context;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;

import java.lang.reflect.Method;

/**
 * The parking-assist (RSPA) screens in ccNC Camera's own window: stock's own RspaView (custom.G) and its layout
 * (rspa_main), loaded from the stock camera package and run in this process, fed the same calls stock's AvmMode makes.
 * The screens, buttons and requests to the module are stock's, so they stay exactly as the car expects; stock's window
 * never needs to show for them. RspaStyle gives them ccNC's look.
 *
 * What AvmMode does with its RspaView, and what this does instead:
 *   created (bK)            only if ro.product.opt.new.cameraspec; then b(doors), s(reverse), cd() if z.C(context).
 *                           The constructor asks the module to send every RSPA value again (z.z: requestRspaInfo 1..19).
 *   view mode changes       ac(viewMode), r(PgsManager.getRspaStatus()), cb(). Views 25..27 open the screens.
 *   onRspaInfoChanged       k(info, value).
 *   onDoorStatus            b(front left, front right, rear left, rear right): bits 8 / 4 (swapped right-hand drive),
 *                           32, 16.
 *   reverse (micom)         s(reverse), cb(). ccNC has no micom listener: reverse here is "not P, in a rear view".
 *
 * Everything goes through reflection on the stock package's class loader; any failure only logs, and the screens stay
 * off (stock's backup still shows them if ccNC Camera can't).
 */
final class Rspa {
    private static final String TAG = Svm.TAG, STOCK = "com.hkmc.system.app.rearcamera";

    final View root;
    private final Context sc;
    private final Object view;
    private final ClassLoader cl;
    private int vm = -1;
    private int reverse = -1;

    private Rspa(Context sc, View root, Object view) {
        this.sc = sc;
        this.root = root;
        this.view = view;
        this.cl = sc.getClassLoader();
    }

    /** Null when this car has no parking assist, or the stock camera app can't be loaded. Main thread. */
    static Rspa create(Context c, FrameLayout parent) {
        if (!sysBool("ro.product.opt.new.cameraspec", false) && !testing(c)) return null;
        try {
            Context sc = Warm.stock != null ? Warm.stock
                    : c.createPackageContext(STOCK, Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            int layout = sc.getResources().getIdentifier("rspa_main", "layout", STOCK);
            if (layout == 0) throw new IllegalStateException("no rspa_main layout");
            View root = LayoutInflater.from(sc).inflate(layout, parent, false);
            Object g = sc.getClassLoader().loadClass(STOCK + ".custom.G").getConstructor(Context.class, View.class)
                    .newInstance(sc, root);
            Rspa r = new Rspa(sc, root, g);
            r.call("s", new Class<?>[] { boolean.class }, false);
            if (Boolean.TRUE.equals(r.stat("z", "C", sc))) r.call("cd", new Class<?>[0]);
            try { new RspaStyle(c, sc, root); } catch (Throwable t) { Log.w(TAG, "rspa: ccNC look not applied: " + t); }
            Log.i(TAG, "rspa: stock parking-assist view loaded");
            return r;
        } catch (Throwable t) {
            Log.w(TAG, "rspa: stock parking-assist view not loaded", t.getCause() != null ? t.getCause() : t);
            return null;
        }
    }

    /**
     * Emulator test: a debuggable build with the system property debug.ccnc.rspa = true (adb shell setprop) loads the
     * view without the car's spec property and takes RSPA_TEST broadcasts (see Overlays). Never true on a car.
     */
    static boolean testing(Context c) {
        return (c.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && sysBool("debug.ccnc.rspa", false);
    }

    /** A reused screen's next open: send the view and gear to stock's views again. */
    void reset() { vm = -1; reverse = -1; }

    /** ccNC Camera came to the front: the module sends every RSPA value again (stock's requestRspaAllInfo). */
    void refresh() {
        stat("z", "z", sc);
    }

    void viewMode(int v) {
        if (v == vm) return;
        vm = v;
        call("ac", new Class<?>[] { int.class }, v);
        Object st = null;
        try {
            Object y = cl.loadClass(STOCK + ".y").getMethod("q", Context.class).invoke(null, sc);
            st = y.getClass().getMethod("getRspaStatus").invoke(y);
        } catch (Throwable t) {
            Log.w(TAG, "rspa: getRspaStatus: " + t);
        }
        call("r", new Class<?>[] { boolean.class }, Boolean.TRUE.equals(st));
        call("cb", new Class<?>[0]);
    }

    void reverse(boolean r) {
        if ((r ? 1 : 0) == reverse) return;
        reverse = r ? 1 : 0;
        call("s", new Class<?>[] { boolean.class }, r);
        call("cb", new Class<?>[0]);
    }

    void info(int info, int value) {
        call("k", new Class<?>[] { int.class, int.class }, info, value);
    }

    void doors(boolean fl, boolean fr, boolean rl, boolean rr) {
        call("b", new Class<?>[] { boolean.class, boolean.class, boolean.class, boolean.class }, fl, fr, rl, rr);
    }

    /** Stock's screen is up (its layout or one of its popups showing). */
    boolean showing() {
        if (!(root instanceof android.view.ViewGroup)) return false;
        android.view.ViewGroup g = (android.view.ViewGroup) root;
        for (int i = 0; i < g.getChildCount(); i++) if (g.getChildAt(i).getVisibility() == View.VISIBLE) return true;
        return false;
    }

    private void call(String m, Class<?>[] types, Object... args) {
        try {
            view.getClass().getMethod(m, types).invoke(view, args);
        } catch (Throwable t) {
            Log.w(TAG, "rspa: " + m + " failed: " + (t.getCause() != null ? t.getCause() : t));
        }
    }

    private Object stat(String cls, String m, Context arg) {
        try {
            return cl.loadClass(STOCK + "." + cls).getMethod(m, Context.class).invoke(null, arg);
        } catch (Throwable t) {
            Log.w(TAG, "rspa: " + cls + "." + m + " failed: " + (t.getCause() != null ? t.getCause() : t));
            return null;
        }
    }

    static boolean sysBool(String k, boolean def) {
        try {
            return (Boolean) Class.forName("android.os.SystemProperties").getMethod("getBoolean", String.class, boolean.class)
                    .invoke(null, k, def);
        } catch (Throwable t) {
            return def;
        }
    }
}
