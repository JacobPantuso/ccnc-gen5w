package dev.ccnc.settings.sections;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Locale;

import dev.ccnc.settings.api.Car;

/**
 * The ambient light's custom colour, as the stock Vehicle Settings sets it (lights/CustomColorActivity, Hyundai
 * firmware): one of 64 fixed colours (its ColorPickerView ring: the RGB tables util.ab dNH / dNI / dNJ, which
 * ab.HI/HJ/HK return on a Hyundai), sent with com.hkmc.micom.VehicleInfoManager.setSMLRGB(r, g, b), each value as two
 * bytes, high first (LightsBaseActivity.h / dr). Its OK button sends only that; the custom colour is selected in the
 * Color list first, so ccNC selects it too (SET of the colour group, 772 on a Hyundai: see the Home's QuickAmbient).
 * The stock app keeps its last pick in its own preferences, which ccNC can't read: ccNC remembers its own.
 * Kia firmware uses other tables (not decoded): no picker there. Dual custom colour: not offered.
 */
final class CustomAmbient {
    private CustomAmbient() {}

    static final int COLOR_GROUP = 10753, CUSTOM = 761, CUSTOM_HMC = 772;
    private static final String TAG = "ccncSetup", PREFS = "custom_ambient";

    private static final int[] R = {247, 230, 210, 175, 119, 58, 10, 0, 0, 0, 0, 0, 0, 0, 0, 0, 25, 55, 81, 100, 109,
            122, 125, 128, 130, 143, 156, 167, 176, 195, 205, 232, 255, 255, 255, 255, 255, 255, 255, 255, 254, 255, 254,
            254, 255, 254, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 254, 255, 254};
    private static final int[] G = {255, 254, 255, 254, 254, 255, 255, 217, 180, 161, 140, 125, 115, 99, 85, 62, 0, 0,
            0, 0, 42, 52, 25, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 3, 34, 48, 60, 65, 73, 88,
            96, 107, 113, 125, 137, 148, 160, 172, 177, 191, 207, 216, 237};
    private static final int[] B = {182, 186, 188, 191, 196, 198, 235, 245, 255, 255, 255, 255, 254, 255, 255, 255,
            255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 255, 254, 254, 254, 241, 195, 158, 137, 117, 111,
            106, 101, 95, 72, 58, 30, 10, 0, 23, 42, 49, 73, 88, 106, 116, 113, 115, 107, 119, 111, 113, 108, 123, 138,
            147, 165};

    /** The 64 colours, ARGB, in the stock ring's order. */
    static int[] colours() {
        int[] out = new int[R.length];
        for (int i = 0; i < out.length; i++) out[i] = 0xFF000000 | R[i] << 16 | G[i] << 8 | B[i];
        return out;
    }

    /** Hyundai firmware (the tables above are the Hyundai ones); the emulator demo counts as one. */
    static boolean supported() {
        if (dev.ccnc.settings.api.Demo.on()) return true;
        if (dev.ccnc.common.Creta.is()) return false; // Use only the guarded HMG-API path in CretaAmbient.
        String product = Car.prop("ro.build.product").toUpperCase(Locale.US), brand = Car.prop("ro.product.brand").toLowerCase(Locale.US);
        return product.startsWith("CEEV") || product.startsWith("NEEV") || brand.contains("hyundai") || brand.endsWith("hmc");
    }

    /** The colour last picked in ccNC, or -1. */
    static int picked(Context c) { return prefs(c).getInt("index", -1); }

    private static final android.os.Handler UI = new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * Selects the custom colour (unless it already is) and sends colour i (0-63). Main thread: the manager answers on
     * the looper it's made on, so it's made here, not on a worker. The colour goes out shortly after the selection
     * and, after a selection, once more a second later: the selection travels through the stock app (which may have
     * to start first) and could otherwise land after the colour and bring back the old one.
     */
    static void apply(final Context c, final VehicleSectionUsm u, final int i) {
        if (i < 0 || i >= R.length) return;
        prefs(c).edit().putInt("index", i).apply();
        int now = u.value(COLOR_GROUP);
        boolean select = now != CUSTOM && now != CUSTOM_HMC;
        if (select) u.set(COLOR_GROUP, CUSTOM_HMC);
        final Object m = Car.manager(c, "com.hkmc.micom.VehicleInfoManager");
        if (m == null) { Log.w(TAG, "custom ambient colour: no VehicleInfoManager"); return; }
        Runnable send = new Runnable() { @Override public void run() {
            if (picked(c) != i) return;   // a newer pick has taken over
            Object r = Car.call(m, "setSMLRGB", new Class<?>[] { byte[].class, byte[].class, byte[].class }, two(R[i]), two(G[i]), two(B[i]));
            Log.i(TAG, "custom ambient colour " + i + ": " + R[i] + "," + G[i] + "," + B[i] + (r == null ? "" : " " + r));
        } };
        UI.postDelayed(send, select ? 150 : 0);   // the stock app also waits between its light messages
        if (select) UI.postDelayed(send, 1200);
    }

    private static byte[] two(int v) { return new byte[] { (byte) (v >> 8), (byte) v }; }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
}
