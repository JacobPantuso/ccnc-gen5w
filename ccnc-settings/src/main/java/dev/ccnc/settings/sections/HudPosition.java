package dev.ccnc.settings.sections;

import android.content.Context;
import android.util.Log;

import dev.ccnc.settings.api.Car;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Page;

/**
 * Head-up display image Height / Rotation / Brightness (Vehicle > Head-Up Display > Display Control). These are not in
 * the stock app's smart-control table, so they're read and written as the stock HUD screen does it, through the
 * framework's USMManager (automotive.jar, getHUD_Height / setHUD_Height ...: framework names, the same on every build
 * seen so far). Raw values and ranges are the stock screen's (Kia V016 headupdisplay.HeadUpDisplaySecondDepth and
 * util/au): Height and Brightness 0..19 (shown 1..20), Rotation 0..5 = centre..5 steps counter-clockwise and 17..21 =
 * 1..5 steps clockwise (shown -5..5). Any other raw value is the car saying the control isn't there (the stock screen
 * then hides it too), so a row is only offered while the car reports a valid value. The encoding (rotation's 0x10
 * direction bit) is the HUD's CAN signal, expected to be the same on Hyundai; the "hud: raw" log line confirms it.
 */
final class HudPosition {
    private HudPosition() { }

    private static final String TAG = "ccncVeh";
    private static final String USM = "com.hkmc.usm.USMManager";

    private static Object usm(Context c) { return Car.manager(c, USM); }

    private static int raw(Context c, String getter) { return Car.getInt(usm(c), getter, -1); }

    /** Height / Brightness: raw 0..19 -> 1..20; 0 = not reported. */
    static int level(Context c, String getter) { int r = raw(c, getter); return r >= 0 && r <= 19 ? r + 1 : 0; }

    /** Rotation: raw -> -5..5 (negative = counter-clockwise); Integer.MIN_VALUE = not reported. */
    static int rotation(Context c) {
        int r = raw(c, "getHUD_Rotation");
        if (r >= 0 && r <= 5) return -r;
        if (r >= 17 && r <= 21) return r - 16;
        return Integer.MIN_VALUE;
    }

    static int rotationRaw(int v) { return v <= 0 ? -v : 16 + v; }

    /** True when the car reports at least one of the three. */
    static boolean any(Context c) {
        return level(c, "getHUD_Height") > 0 || level(c, "getHUD_Brightness") > 0 || rotation(c) != Integer.MIN_VALUE;
    }

    /** The stock HUD screen's "Display Control" title, in the car's language. */
    static String title(Context x) {
        return word(ButtonSectionStock.open(x, VehicleSectionUsm.PKG, null, null), "display_control", "Display Control");
    }

    /**
     * The stock table's own Display Control group (its Height / Rotation / Brightness rows have no smart-control
     * value, so only its auto-save check box shows): the sliders go in there instead of a second page of the same name.
     */
    static boolean isDisplayControl(Context x, String text) {
        return text != null && text.trim().equalsIgnoreCase(title(x).trim());
    }

    /** The Display Control row (a page with the three sliders), when the car reports any of them. */
    static void row(final Page p) {
        final Context x = p.context();
        if (!any(x)) { Log.w(TAG, "hud: no height/rotation/brightness reported"); return; }
        p.drill(title(x), null, new Fn.Build() { @Override public void build(Page q) { sliders(q); } });
    }

    /** Height / Rotation / Brightness sliders for the ones the car reports. */
    static void sliders(final Page q) {
        final Context x = q.context();
        if (!any(x)) { Log.w(TAG, "hud: no height/rotation/brightness reported"); return; }
        // ranges read from the Kia V016 screen; the raw values are logged so another build's can be checked
        Log.w(TAG, "hud: raw height " + raw(x, "getHUD_Height") + " rotation " + raw(x, "getHUD_Rotation")
                + " brightness " + raw(x, "getHUD_Brightness"));
        final ButtonSectionStock s = ButtonSectionStock.open(x, VehicleSectionUsm.PKG, null, null);
        final String h = word(s, "height", "Height"), r = word(s, "rotation", "Rotation"), b = word(s, "brightness", "Brightness");
        if (level(x, "getHUD_Height") > 0)
            q.slider(h, 1, 20,
                    new Fn.Int() { @Override public int get() { return level(x, "getHUD_Height"); } },
                    new Fn.SetInt() { @Override public void set(int v) { write(x, "setHUD_Height", v - 1); } });
        if (rotation(x) != Integer.MIN_VALUE)
            q.slider(r, -5, 5,
                    new Fn.Int() { @Override public int get() { int v = rotation(x); return v == Integer.MIN_VALUE ? 0 : v; } },
                    new Fn.SetInt() { @Override public void set(int v) { if (v >= -5 && v <= 5) write(x, "setHUD_Rotation", rotationRaw(v)); } });
        if (level(x, "getHUD_Brightness") > 0)
            q.slider(b, 1, 20,
                    new Fn.Int() { @Override public int get() { return level(x, "getHUD_Brightness"); } },
                    new Fn.SetInt() { @Override public void set(int v) { write(x, "setHUD_Brightness", v - 1); } });
    }

    /** Sends a raw value; false when it couldn't be sent. */
    static boolean send(Context c, String setter, int raw) {
        boolean ok = Car.invoke(usm(c), setter, new Class<?>[] { int.class }, raw);
        Log.w(TAG, "hud: " + setter + "(" + raw + ") " + (ok ? "sent" : "failed"));
        return ok;
    }

    private static void write(Context c, String setter, int raw) {
        if (!send(c, setter, raw)) dev.ccnc.common.Notice.warn(c, "Couldn't change the head-up display.");
    }

    private static String word(ButtonSectionStock s, String name, String def) {
        String w = s == null ? null : s.str(name);
        return w == null || w.trim().isEmpty() ? def : w;
    }
}
