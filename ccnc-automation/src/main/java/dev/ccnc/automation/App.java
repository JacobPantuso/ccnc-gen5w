package dev.ccnc.automation;

import android.content.Context;

/** The app's context for code without one (Text's clock format). Set by every screen and the runner. */
final class App {
    private App() {}

    private static Context app;

    static void init(Context c) {
        if (app == null && c != null) {
            app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
            Text.fahrenheit = Store.misc(app).getBoolean("fahrenheit", false);
        }
        unit();
    }

    /**
     * Temperatures in the unit the car is set to (Setup's Temperature Unit), read again as each screen opens. Kept,
     * for off the car and for a read that fails; routines store Celsius either way.
     */
    static void unit() {
        if (app == null) return;
        Boolean f = dev.ccnc.common.TempUnit.fahrenheit(app);
        if (f == null || f == Text.fahrenheit) return;
        Text.fahrenheit = f;
        Store.misc(app).edit().putBoolean("fahrenheit", f).apply();
    }

    static Context ctx() { return app; }
}
