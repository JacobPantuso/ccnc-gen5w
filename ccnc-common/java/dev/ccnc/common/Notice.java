package dev.ccnc.common;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * Every short status message in ccNC: the same bottom popup as the climate and seat notices (ccNC Home's ClimateNotice),
 * whichever app it comes from. Use this, not android.widget.Toast. Without ccNC Home, Android's toast shows instead.
 * Any thread.
 */
public final class Notice {
    private Notice() {}

    /** Icons, as ClimateNotice numbers them. */
    public static final int INFO = 3, WARN = 5, USB = 6;

    private static final Uri HOME = Uri.parse("content://dev.ccnc.home.theme");

    public static void show(Context c, CharSequence text) { show(c, text, INFO); }

    /** Something that didn't work or can't be done. */
    public static void warn(Context c, CharSequence text) { show(c, text, WARN); }

    public static void show(Context c, CharSequence text, int icon) {
        if (c == null || text == null || text.length() == 0) return;
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        final String t = Lang.part(text.toString());
        try {
            Bundle x = new Bundle();
            x.putString("text", t);
            x.putInt("icon", icon);
            Bundle r = app.getContentResolver().call(HOME, "notice", null, x);
            if (r != null && r.getBoolean("shown")) return;
        } catch (Throwable ignored) { }
        new Handler(Looper.getMainLooper()).post(new Runnable() { @Override public void run() {
            try { Toast.makeText(app, t, Toast.LENGTH_LONG).show(); } catch (Throwable ignored) { }
        } });
    }
}
