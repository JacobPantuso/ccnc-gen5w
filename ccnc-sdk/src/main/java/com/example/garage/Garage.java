package com.example.garage;

import android.content.Context;
import android.content.SharedPreferences;

import dev.ccnc.sdk.CcncExtension;

/** The pretend garage: a door and a light, kept in preferences. A real app would talk to its device here. */
final class Garage {
    private Garage() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("garage", Context.MODE_PRIVATE); }

    static boolean open(Context c) { return prefs(c).getBoolean("open", false); }

    static int light(Context c) { return prefs(c).getInt("light", 40); }

    /** Opens or closes the door, tells ccNC's widgets, and fires the matching trigger. Not on the main thread. */
    static void setOpen(Context c, boolean open) {
        if (open == open(c)) return;
        prefs(c).edit().putBoolean("open", open).commit();
        CcncExtension.widgetChanged(c, "door");
        CcncExtension.fire(c, open ? "opened" : "closed");
    }

    static void setLight(Context c, int percent) {
        prefs(c).edit().putInt("light", percent).commit();
        CcncExtension.widgetChanged(c, "light");
    }
}
