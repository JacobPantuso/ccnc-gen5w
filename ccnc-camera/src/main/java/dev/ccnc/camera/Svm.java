package dev.ccnc.camera;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * The car's camera, gear and surround-view module, reached by reflection (the classes exist only on the head unit):
 * android.hardware.RearCamera, com.hkmc.pgs.PgsManager and com.hkmc.pgs.AvmManager. The camera and gear calls are
 * the ones the stock camera app (HKMC_RearCamera) makes; {@link #selectView} and {@link #setBrightness} say where
 * they differ from it.
 */
final class Svm {
    static final String TAG = "ccnc.camera";

    /** The picture: where the stock reverse screen puts it (RearMode, wide screen): 1780 x 720 at x 140. */
    static final int X = 140, Y = 0, W = 1780, H = 720;

    /**
     * Surround-view layouts, the codes the stock view buttons send (AvmMode.d(int,int) -> AvmManager.requestSelectMenu).
     * Index 0..2: wide, top view with the camera, corners. FRONT for the front camera, REAR for the rear one.
     */
    static final int[] FRONT = {11, 1, 13}, REAR = {12, 2, 14};

    /** Camera brightness, as the stock camera settings store it (Settings.System, 0..10, 5 = middle). */
    static final String DAY = "camera_bright_setting_day", NIGHT = "camera_bright_setting_night";
    static final int BRIGHT_MID = 5, BRIGHT_MAX = 10;

    private final Context app;
    private final Object pgs, avm;   // null off the car
    private Method gearP, reverse;   // looked up once: the gear is read every 50 ms
    private Object cam;              // RearCamera, while open

    Svm(Context c) {
        app = c.getApplicationContext();
        pgs = make("com.hkmc.pgs.PgsManager");
        avm = make("com.hkmc.pgs.AvmManager");
        if (pgs != null) {
            try {
                gearP = pgs.getClass().getMethod("getGearPStatus");
                reverse = pgs.getClass().getMethod("requestReverseStatus");
            } catch (Throwable t) {
                gearP = reverse = null;
            }
        }
    }

    private Object make(String cls) {
        try { return Class.forName(cls).getConstructor(Context.class).newInstance(app); }
        catch (Throwable t) { return null; }
    }

    /** True on the head unit: the camera and gear services are there. */
    boolean onCar() {
        if (pgs == null) return false;
        try { Class.forName("android.hardware.RearCamera"); return true; } catch (Throwable t) { return false; }
    }

    // ------------------------------------------------------------------ gear

    static final int PARKED = 1, NOT_PARKED = 0, UNKNOWN = -1;
    /** {@link #open}'s answer when the gear changed while opening (not a failure). */
    static final String GEAR = "\u0000gear";


    /** PARKED only when the car says P and not reversing (the stock wrapper's getGearPStatus / requestReverseStatus). */
    int gear() {
        if (gearP == null || reverse == null) return UNKNOWN;
        try {
            boolean p = (Boolean) gearP.invoke(pgs);
            boolean r = (Boolean) reverse.invoke(pgs);
            return p && !r ? PARKED : NOT_PARKED;
        } catch (Throwable t) {
            return UNKNOWN;
        }
    }

    // ------------------------------------------------------------------ camera

    boolean isOpen() { return cam != null; }

    interface Check { boolean stillOk(); }

    /**
     * Opens the camera and starts the picture at {@link #X},{@link #Y} (the stock settings screen's sequence: open,
     * error callback, getParameters / setPreviewSize / setPreviewOverlay / setParameters, startPreview). {@code ok} is
     * asked again before the picture starts; on any failure the camera is let go. Returns null, or why it failed.
     */
    String open(Check ok, Runnable onError) {
        if (cam != null) return null;
        Object c = null;
        try {
            Class<?> rc = Class.forName("android.hardware.RearCamera");
            c = rc.getMethod("open").invoke(null);
            if (c == null) return "no camera";
            cam = c;
            errorCallback(rc, c, onError);
            if (!ok.stillOk()) { close(); return GEAR; }
            Object prm = rc.getMethod("getParameters").invoke(c);
            prm.getClass().getMethod("setPreviewSize", int.class, int.class).invoke(prm, W, H);
            prm.getClass().getMethod("setPreviewOverlay", int.class, int.class).invoke(prm, X, Y);
            rc.getMethod("setParameters", prm.getClass()).invoke(c, prm);
            if (!ok.stillOk()) { close(); return GEAR; }
            rc.getMethod("startPreview").invoke(c);
            return null;
        } catch (Throwable t) {
            Throwable e = t.getCause() != null ? t.getCause() : t;
            Log.w(TAG, "camera open failed", e);
            close();
            return String.valueOf(e.getMessage() != null ? e.getMessage() : e);
        }
    }

    /** -1 if it can't be read. What the values mean isn't known yet: logged for the car test. */
    int videoSignal() {
        Object c = cam;
        if (c == null) return -1;
        try { return (Integer) c.getClass().getMethod("checkVideoSignal").invoke(c); } catch (Throwable t) { return -1; }
    }

    /** stopPreview, then release (stock closeCamera). Safe to call any time. */
    void close() {
        Object c = cam;
        cam = null;
        if (c == null) return;
        try { c.getClass().getMethod("stopPreview").invoke(c); } catch (Throwable t) { Log.w(TAG, "stopPreview", t); }
        try { c.getClass().getMethod("release").invoke(c); } catch (Throwable t) { Log.w(TAG, "release", t); }
    }

    private void errorCallback(Class<?> rc, final Object c, final Runnable onError) {
        try {
            Class<?> cb = Class.forName("android.hardware.RearCamera$ErrorCallback");
            Object proxy = Proxy.newProxyInstance(cb.getClassLoader(), new Class<?>[]{cb}, new InvocationHandler() {
                @Override public Object invoke(Object p, Method m, Object[] a) {
                    String n = m.getName();
                    if (n.equals("hashCode")) return System.identityHashCode(p);
                    if (n.equals("equals")) return a != null && a.length == 1 && p == a[0];
                    if (n.equals("toString")) return "ccNC camera error callback";
                    if (n.equals("onError")) {
                        Log.w(TAG, "camera error " + (a != null && a.length > 0 ? a[0] : "?"));
                        onError.run();
                    }
                    return null;
                }
            });
            rc.getMethod("setErrorCallback", cb).invoke(c, proxy);
        } catch (Throwable t) {
            Log.w(TAG, "no error callback", t);
        }
    }

    // ------------------------------------------------------------------ module

    /**
     * The stock view buttons' command (AvmManager.requestSelectMenu). Stock sends it only from its own screen; from
     * here it may wake the stock surround view, whose CAMERA_APP_START broadcast then closes this screen. Returns false if not sent.
     */
    boolean selectView(int code) {
        if (avm == null) return false;
        try {
            avm.getClass().getMethod("requestSelectMenu", int.class).invoke(avm, code);
            Log.i(TAG, "requestSelectMenu " + code);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "requestSelectMenu", t);
            return false;
        }
    }

    // ------------------------------------------------------------------ brightness

    static int clamp(int v) { return Math.max(0, Math.min(BRIGHT_MAX, v)); }

    int brightness(String key) {
        if (pgs == null) return clamp(app.getSharedPreferences("demo", 0).getInt(key, BRIGHT_MID));
        return clamp(Settings.System.getInt(app.getContentResolver(), key, BRIGHT_MID));
    }

    /**
     * Saves it where the stock camera settings do and sends both values to the camera module
     * (PgsManager.requestSetCameraBrightness(day, night)): the stock screen's path on units with
     * ro.product.opt.new.cameraspec=true (DisplayTuning.bo()), which this car has.
     */
    void setBrightness(String key, int v) {
        v = clamp(v);
        if (pgs == null) { app.getSharedPreferences("demo", 0).edit().putInt(key, v).apply(); return; }
        try {
            if (!Settings.System.putInt(app.getContentResolver(), key, v)) Log.w(TAG, "brightness not saved: " + key);
            pgs.getClass().getMethod("requestSetCameraBrightness", int.class, int.class)
                    .invoke(pgs, brightness(DAY), brightness(NIGHT));
        } catch (Throwable t) {
            Log.w(TAG, "brightness", t);
        }
    }
}
