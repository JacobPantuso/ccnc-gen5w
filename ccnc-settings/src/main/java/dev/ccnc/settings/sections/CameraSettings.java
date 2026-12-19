package dev.ccnc.settings.sections;

import android.content.Context;
import android.util.Log;

import dev.ccnc.settings.api.Category;
import dev.ccnc.settings.api.Demo;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Page;
import dev.ccnc.settings.api.Sys;

/**
 * Display > Camera Settings: ccNC's own page for the stock camera app's settings (HKMC_RearCamera's
 * VehicleSettingView).
 *
 * On a car only the camera brightness is shown, and only where the stock app surely keeps it in Settings.System: a unit
 * with ro.product.opt.new.cameraspec=true (one of the conditions of DisplayTuning.bo(), and enough on its own; the
 * CEEV.CAN unit has it). There the stock app writes
 * camera_bright_setting_day / _night (0..10, default 5, DisplayTuning.T / U) and then sends both to the camera
 * module with PgsManager.requestSetCameraBrightness(day, night), a oneway call. This page does the same, and
 * shows the value as -5..5 around the default (the stock screen shows -5..+5). The stock app reads the
 * saved values and sends them again whenever the camera picture opens (DisplayTuning's constructor), so a failed
 * send here still takes effect next time. The per-driver copies (_dr1 / _dr2) are left to the stock profile backup,
 * as the stock settings screen does.
 *
 * Display contents, as the stock app's CCVRManager.setValueByKeyID (a.b(Context,int,int), keys 0x75fb..0x75fd). The
 * module keeps them; stock reads them back as four bits (a.a()): PgsManager.getAvmOption() bit 0 = rear view guide
 * lines, bit 1 = parking distance warning; getAvmOption2() as a byte (out of -128..127 = -1), bit 0 = top view guide
 * lines, bit 1 = the rear view distance guide. Each change resends a pair with the other bit as read:
 *   top view guide lines      AvmManager.requestOption2(on, bit1 of option2, 0, 0)
 *   rear view guide lines     AvmManager.requestOption(on, distance warning, 0, 0)
 *   parking distance warning  AvmManager.requestOption(rear guide lines, on, 0, 0)
 * Only on a surround-view car (PgsManager.isSvmVehicleSetting(), as stock); a rear-camera-only car (stock's RVM path,
 * PgsManager.requestGuideLineState) gets none. Nothing is sent if the current options can't be read.
 *
 * The stock contrast isn't saved: it is set live on the open camera stream (DisplayTuning.W), so it is only in the
 * demo preview.
 */
final class CameraSettings {
    private CameraSettings() {}

    private static final String TAG = "ccnc.CameraSettings";
    static final String DAY = "camera_bright_setting_day", NIGHT = "camera_bright_setting_night";
    static final int MIN = 0, MAX = 10, DEF = 5;

    static void tab(Category c) {
        final Context x = c.context();
        final boolean demo = Demo.on();
        if (!demo && !newCameraSpec()) return;
        c.tab("Camera Settings", new Fn.Build() {
            @Override public void build(Page p) {
                if (demo) {
                    p.heading("Display Contents");
                    toggle(p, "Top View Parking Guide Lines", "cam.topGuide");
                    toggle(p, "Rear View Parking Guide Lines", "cam.rearGuide");
                    toggle(p, "Parking Distance Warning", "cam.pdw");
                    p.heading("Display Settings");
                } else if (surround(x) && options(x) != null) {
                    p.heading("Display Contents");
                    option(p, x, "Top View Parking Guide Lines", 2);
                    option(p, x, "Rear View Parking Guide Lines", 0);
                    option(p, x, "Parking Distance Warning", 1);
                    p.heading("Display Settings");
                }
                brightness(p, x, "Brightness: Daylight", DAY);
                brightness(p, x, "Brightness: Night", NIGHT);
                p.note("Brightness changes show the next time the camera opens.");
                if (demo) {
                    p.slider("Contrast", MIN - DEF, MAX - DEF,
                            new Fn.Int() { @Override public int get() { return Demo.getInt("cam.contrast", 0); } },
                            new Fn.SetInt() { @Override public void set(int v) { Demo.put("cam.contrast", v); } });
                }
            }
        });
    }

    private static void brightness(Page p, final Context x, String t, final String key) {
        p.slider(t, MIN - DEF, MAX - DEF,
                new Fn.Int() { @Override public int get() { return clamp(Sys.getInt(x, key, DEF)) - DEF; } },
                new Fn.SetInt() { @Override public void set(int v) { setBrightness(x, key, v + DEF); } });
    }

    /** The stock DisplayTuning.T / U: save the value (0..10 only), then send day and night to the camera module. */
    static void setBrightness(Context x, String key, int v) {
        if (v < MIN || v > MAX) return;
        if (!Sys.putInt(x, key, v)) { Log.w(TAG, "putInt " + key + " failed"); return; }
        if (Demo.on()) return;
        int day = clamp(Sys.getInt(x, DAY, DEF)), night = clamp(Sys.getInt(x, NIGHT, DEF));
        try {
            // A new PgsManager each time (it only looks the service up), so one made before the service was up
            // isn't kept.
            Object pgs = Class.forName("com.hkmc.pgs.PgsManager").getConstructor(Context.class)
                    .newInstance(x.getApplicationContext());
            pgs.getClass().getMethod("requestSetCameraBrightness", int.class, int.class).invoke(pgs, day, night);
        } catch (Throwable t) {
            Log.w(TAG, "requestSetCameraBrightness failed (applied when the camera next opens): " + t);
        }
    }

    private static int clamp(int v) { return v < MIN || v > MAX ? DEF : v; }

    /** ro.product.opt.new.cameraspec: the stock app keeps the camera brightness in Settings.System only then. */
    private static boolean newCameraSpec() {
        try {
            return (Boolean) Class.forName("android.os.SystemProperties")
                    .getMethod("getBoolean", String.class, boolean.class).invoke(null, "ro.product.opt.new.cameraspec", false);
        } catch (Throwable t) {
            return false;
        }
    }

    private static Object pgs(Context x) throws Exception {
        return Class.forName("com.hkmc.pgs.PgsManager").getConstructor(Context.class).newInstance(x.getApplicationContext());
    }

    /** PgsManager.isSvmVehicleSetting(): the surround-view module's settings apply (stock's check). */
    private static boolean surround(Context x) {
        try {
            Object g = pgs(x);
            return (Boolean) g.getClass().getMethod("isSvmVehicleSetting").invoke(g);
        } catch (Throwable t) {
            Log.w(TAG, "isSvmVehicleSetting: " + t);
            return false;
        }
    }

    /**
     * What was last sent for each bit, and when: the module answers over CAN a moment later, so for 3 s the sent value
     * stands in for the read one (the row shows it, and a second change resends it, not the old value).
     */
    private static final int[] sent = new int[4];
    private static final long[] sentAt = new long[4];
    private static final long SENT_MS = 3000;

    /**
     * Stock's a.a(): {rear view guide lines, parking distance warning, top view guide lines, rear view distance guide},
     * each 0 / 1, or null if they can't be read.
     */
    static int[] options(Context x) {
        try {
            Object g = pgs(x);
            int o1 = (Integer) g.getClass().getMethod("getAvmOption").invoke(g);
            int o2 = (Integer) g.getClass().getMethod("getAvmOption2").invoke(g);
            byte b = o2 < -128 || o2 > 127 ? (byte) -1 : (byte) o2;   // stock's z.bm(int)
            int[] o = { o1 & 1, (o1 >> 1) & 1, b & 1, ((b & 0xff) >> 1) & 1 };
            long now = android.os.SystemClock.uptimeMillis();
            for (int i = 0; i < 4; i++) if (sentAt[i] != 0 && now - sentAt[i] < SENT_MS) o[i] = sent[i];
            return o;
        } catch (Throwable t) {
            Log.w(TAG, "getAvmOption: " + t);
            return null;
        }
    }

    /** Stock's setValueByKeyID for one bit (index into options()): resends its pair with the other bit as read. */
    static boolean setOption(Context x, int i, boolean on) {
        int[] o = options(x);
        if (o == null) return false;
        int v = on ? 1 : 0;
        try {
            Object avm = Class.forName("com.hkmc.pgs.AvmManager").getConstructor(Context.class)
                    .newInstance(x.getApplicationContext());
            String m = i == 2 ? "requestOption2" : "requestOption";
            int a = i == 0 ? v : i == 1 ? o[0] : v, b = i == 0 ? o[1] : i == 1 ? v : o[3];
            avm.getClass().getMethod(m, int.class, int.class, int.class, int.class).invoke(avm, a, b, 0, 0);
            Log.i(TAG, m + "(" + a + ", " + b + ", 0, 0), options were " + o[0] + o[1] + o[2] + o[3]);
            sent[i] = v;
            sentAt[i] = android.os.SystemClock.uptimeMillis();
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "option " + i + " failed: " + t);
            return false;
        }
    }

    private static void option(Page p, final Context x, String t, final int i) {
        p.toggle(t,
                new Fn.Bool() { @Override public boolean get() { int[] o = options(x); return o != null && o[i] == 1; } },
                new Fn.SetBool() { @Override public void set(boolean on) { setOption(x, i, on); } });
    }

    private static void toggle(Page p, String t, final String key) {
        p.toggle(t,
                new Fn.Bool() { @Override public boolean get() { return Demo.getInt(key, 1) == 1; } },
                new Fn.SetBool() { @Override public void set(boolean on) { Demo.put(key, on ? 1 : 0); } });
    }
}
