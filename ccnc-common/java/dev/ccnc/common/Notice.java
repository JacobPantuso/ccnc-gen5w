package dev.ccnc.common;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Every short status message in ccNC: the same bottom popup as the climate and seat notices (ccNC Home's ClimateNotice),
 * whichever app it comes from. Use this, not android.widget.Toast. Without ccNC Home, Android's toast shows instead.
 * Any thread: from the UI thread, ccNC Home (whose process may have to start) is asked on a worker.
 */
public final class Notice {
    private Notice() {}

    /** Icons, as ClimateNotice numbers them. */
    public static final int INFO = 3, WARN = 5, USB = 6;

    /** One thread, so notices show in the order they were made; ends when idle. */
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<Runnable>(), new ThreadFactory() {
                @Override public Thread newThread(Runnable r) { return new Thread(r, "ccncNotice"); }
            });
    static { worker.allowCoreThreadTimeOut(true); }

    private static final Uri HOME = Uri.parse("content://dev.ccnc.home.theme");

    public static void show(Context c, CharSequence text) { show(c, text, INFO); }

    /** Something that didn't work or can't be done. */
    public static void warn(Context c, CharSequence text) { show(c, text, WARN); }

    public static void show(Context c, CharSequence text, final int icon) {
        if (c == null || text == null || text.length() == 0) return;
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        final String t = text.toString();
        if (Looper.myLooper() != Looper.getMainLooper()) { send(app, t, icon); return; }   // a worker already
        worker.execute(new Runnable() { @Override public void run() { send(app, t, icon); } });
    }

    private static void send(final Context app, final String t, int icon) {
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
