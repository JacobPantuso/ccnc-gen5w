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
    /** requestSelectMenu codes, buttons 01/02/03 (the stock screen's own requests, car log 2026-12-15 18:01). */
    static final int[] REAR = {11, 1, 13}, FRONT = {12, 2, 14};
    /** The 3D view's requestSelectMenu code (view_mode 19). */
    static final int VIEW_3D = 18;
    /** The module's view_mode for each of REAR / FRONT's views, and for 3D (1 = off). */
    static final int[] REAR_MODES = {16, 2, 20}, FRONT_MODES = {17, 3, 21};
    static final int MODE_3D = 19;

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


    /**
     * PARKED only when the car says P (PgsManager.getGearPStatus). Not requestReverseStatus: on this car that is
     * "rear view on", which turns true in P too as soon as the surround-view module shows a view (car log
     * 2026-12-15, camera button in P: setReverseStatus true with GearP true).
     */
    int gear() {
        if (gearP == null) return UNKNOWN;
        try {
            return (Boolean) gearP.invoke(pgs) ? PARKED : NOT_PARKED;
        } catch (Throwable t) {
            return UNKNOWN;
        }
    }

    /** The parking service's "rear view on" (requestReverseStatus), for the log; -1 if it can't be read. */
    int rearView() {
        if (reverse == null) return -1;
        try { return (Boolean) reverse.invoke(pgs) ? 1 : 0; } catch (Throwable t) { return -1; }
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
            if (!surround()) {
                // RearMode (rear camera only) places the picture; AvmMode (surround view) sets no parameters at
                // all: it goes from open straight to startPreview (car log 2026-12-06), and setting them on this
                // car makes the V4L2 driver log "Invalid argument".
                Object prm = rc.getMethod("getParameters").invoke(c);
                prm.getClass().getMethod("setPreviewSize", int.class, int.class).invoke(prm, W, H);
                prm.getClass().getMethod("setPreviewOverlay", int.class, int.class).invoke(prm, X, Y);
                rc.getMethod("setParameters", prm.getClass()).invoke(c, prm);
                if (!ok.stillOk()) { close(); return GEAR; }
            }
            rc.getMethod("startPreview").invoke(c);
            return null;
        } catch (Throwable t) {
            Throwable e = t.getCause() != null ? t.getCause() : t;
            Log.w(TAG, "camera open failed", e);
            close();
            return String.valueOf(e.getMessage() != null ? e.getMessage() : e);
        }
    }

    /**
     * A surround-view car: PgsManager.getCameraVariantCode() == 3, as the stock CameraService picks its surround-view
     * screen (AvmMode, or AvmModeLowCam when isSVideoSVM). False if it can't be read.
     */
    boolean surround() { return variant() == 3; }

    /** PgsManager.getCameraVariantCode() (0, 1 rear camera, 2 LVS, 3 surround view), or -1 if it can't be read. */
    int variant() {
        if (pgs == null) return -1;
        try { return (Integer) pgs.getClass().getMethod("getCameraVariantCode").invoke(pgs); } catch (Throwable t) { return -1; }
    }

    /**
     * The car says it has no surround view: stock's CameraService runs its rear-camera screen (RearMode, variant 0 or 1)
     * or LVS (2). False when the variant can't be read or isn't valid yet (stock retries it then).
     */
    boolean rearOnly() {
        int v = variant();
        return v >= 0 && v <= 2;
    }

    /**
     * The surround-view module's state, for the log: AvmManager.getAvmStatus()'s int getters. The stock app opens the
     * camera only once the module reports a view on (onAvmStatus view_mode other than 1, which is off); while it is
     * off the module's picture may be black.
     */
    /** The module's view mode (AvmManager.getAvmStatus().getmViewMode(): 1 = off), or -1 if it can't be read. */
    int viewMode() {
        if (avm == null) return -1;
        try {
            Object st = avm.getClass().getMethod("getAvmStatus").invoke(avm);
            return st == null ? -1 : (Integer) st.getClass().getMethod("getmViewMode").invoke(st);
        } catch (Throwable t) {
            return -1;
        }
    }

    String moduleState() {
        if (avm == null) return "no AvmManager";
        try {
            Object st = avm.getClass().getMethod("getAvmStatus").invoke(avm);
            if (st == null) return "null";
            StringBuilder b = new StringBuilder();
            for (Method m : st.getClass().getMethods()) {
                if (m.getParameterTypes().length != 0 || m.getReturnType() != int.class) continue;
                if (!m.getName().startsWith("get")) continue;
                try { b.append(m.getName()).append('=').append(m.invoke(st)).append(' '); } catch (Throwable ignored) { }
            }
            return b.toString().trim();
        } catch (Throwable t) {
            return "unreadable: " + t;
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

    /** Switches the surround-view module off (PgsManager.requestCameraOff: the parking service's HU_AVM_CameraOff). */
    void cameraOff() {
        if (pgs == null) return;
        try {
            pgs.getClass().getMethod("requestCameraOff").invoke(pgs);
            Log.i(TAG, "requestCameraOff");
        } catch (Throwable t) {
            Log.w(TAG, "requestCameraOff", t);
        }
    }

    /** The 3D view's drag (AvmManager.requestAllTouchInfo(state, x, y): 1 down, 2 move, 3 up), as the stock screen. */
    void touch(int state, int x, int y) {
        if (avm == null) return;
        try {
            avm.getClass().getMethod("requestAllTouchInfo", int.class, int.class, int.class).invoke(avm, state, x, y);
            if (state != 2) Log.i(TAG, "requestAllTouchInfo " + state + " " + x + "," + y);
        } catch (Throwable t) {
            Log.w(TAG, "requestAllTouchInfo", t);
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
