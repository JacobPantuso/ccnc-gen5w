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
    }

    static Context ctx() { return app; }
}
