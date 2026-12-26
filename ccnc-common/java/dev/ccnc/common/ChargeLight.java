package dev.ccnc.common;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The green ambient light while charging: the owner's switch (ccNC Setup > EV > Charging) and which of the car's own
 * colours is the green one. ccnc-charge's GlowService does the rest.
 */
public final class ChargeLight {
    private ChargeLight() {}

    /** Settings.System: 0 = off, anything else (or nothing) = on. */
    public static final String SETTING = "ccnc_charge_light";
    /** The stock settings app's Color group (see ccNC Home's QuickAmbient). */
    public static final int GROUP = 10753;
    public static final String PKG = "com.android.vehiclesettings";
    private static final Uri TABLE = Uri.parse("content://com.android.vehiclesettings.provider.VehicleSettingsProvider/VehicleSettingsDB.db/VehicleSettings");
    private static final int KIA_FIRST = 20754, KIA_LAST = 20760;
    /** Best first: Orchid Green is the owner's choice, the others are for cars without it. */
    private static final String[] GREENS = {"orchid green", "green", "jade green", "peaceful forest"};

    /** The green option's key and the type its requests carry; null until {@link #find} found one. */
    private static volatile int[] green;

    public static boolean on(Context c) {
        try { return Settings.System.getInt(c.getContentResolver(), SETTING, 1) != 0; } catch (Throwable t) { return true; }
    }

    /** {key, type} of the car's green, or null: no ambient colours, no green, or not read yet. */
    public static int[] green() { return green; }

    /** Reads the stock app's table unless the green is known already. Off the UI thread. */
    public static int[] find(Context c) {
        if (green != null) return green;
        List<Object[]> rows = new ArrayList<Object[]>();
        Cursor t = null;
        try {
            t = c.getContentResolver().query(TABLE, null, null, null, null);
            if (t == null) return null;
            int key = t.getColumnIndex("keyid"), parent = t.getColumnIndex("parentid"), type = t.getColumnIndex("type"), en = t.getColumnIndex("en_US");
            while (t.moveToNext())
                if (t.getInt(parent) == GROUP && t.getString(en) != null) rows.add(new Object[]{t.getInt(key), t.getInt(type), t.getString(en)});
        } catch (Throwable e) { Log.w("ccncCharge", "ambient colours: " + e); return null;
        } finally { if (t != null) try { t.close(); } catch (Throwable ignored) { } }
        return green = pick(rows, hyundai(prop("ro.build.product"), prop("ro.product.brand")));
    }

    /** rows: {key, type, English name}. A Hyundai lists the Kia presets too but doesn't take them. */
    static int[] pick(List<Object[]> rows, boolean hyundai) {
        for (String want : GREENS) for (Object[] r : rows) {
            int k = (Integer) r[0];
            if (k < 20000 || k >= 30000 || hyundai && k >= KIA_FIRST && k <= KIA_LAST) continue;
            if (want.equals(((String) r[2]).trim().toLowerCase(Locale.US))) return new int[]{k, (Integer) r[1]};
        }
        return null;
    }

    static boolean hyundai(String product, String brand) {
        String p = product.toUpperCase(Locale.US), b = brand.toLowerCase(Locale.US);
        return p.startsWith("CEEV") || p.startsWith("NEEV") || b.contains("hyundai") || b.endsWith("hmc");
    }

    private static String prop(String key) {
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, key, "");
            return v == null ? "" : v.toString().trim();
        } catch (Throwable t) { return ""; }
    }
}
