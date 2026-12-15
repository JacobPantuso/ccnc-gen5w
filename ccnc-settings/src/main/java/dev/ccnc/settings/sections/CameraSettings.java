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
 * Demo mode (the emulator) also shows a layout preview of the rest, kept only in the demo store. Those rows are NOT
 * on a car, on purpose: the display contents (guide lines, distance warning) and default views are sent to the
 * surround-view module as bundled AvmManager.requestOption / requestOption2 / PgsManager.requestGuideLineState
 * commands built from its current state, so one wrong argument could switch off the parking distance warning
 * display. They need mapping from the stock code and a test on the car first. The stock contrast isn't saved: it is set live
 * on the open camera stream (DisplayTuning.W), so it can't be set from here.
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
                }
                brightness(p, x, "Brightness: Daylight", DAY);
                brightness(p, x, "Brightness: Night", NIGHT);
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

    private static void toggle(Page p, String t, final String key) {
        p.toggle(t,
                new Fn.Bool() { @Override public boolean get() { return Demo.getInt(key, 1) == 1; } },
                new Fn.SetBool() { @Override public void set(boolean on) { Demo.put(key, on ? 1 : 0); } });
    }
}
