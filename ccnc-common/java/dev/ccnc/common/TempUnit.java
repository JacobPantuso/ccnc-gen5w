package dev.ccnc.common;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

/**
 * The temperature unit the car is set to: the vehicle settings' TempUnit (1 °C, 2 °F), on the unit itself, so it is
 * there with no data connection. Setup's General › Units › Temperature Unit and the stock settings change it.
 */
public final class TempUnit {
    private TempUnit() {}

    private static final Uri TMU_INFO = Uri.parse("content://com.hkmc.telematics.service.util.db.VehicleSettingProvider/tmu_info");

    /** True for °F, false for °C, null when the setting can't be read (off the car). */
    public static Boolean fahrenheit(Context c) {
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(TMU_INFO, null, null, null, null);
            if (cur != null && cur.moveToLast()) {
                int col = cur.getColumnIndex("TempUnit");
                if (col >= 0) return cur.getInt(col) == 2;
            }
        } catch (Throwable t) {
            Log.w("ccncTempUnit", "TempUnit not readable", t);
        } finally {
            if (cur != null) cur.close();
        }
        return null;
    }
}
