package dev.ccnc.navi;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.List;

import dev.ccnc.common.DevMenu;

/**
 * Brings Home, Work and the favourites saved in the stock navigation into ccNC Navigation. The stock provider
 * (content://com.mnsoft.navi) isn't exported, so it is read as NEMESIS root with Android's own {@code content query};
 * read only. What the driver sets, changes or clears in ccNC stays that way ({@link Places#fromCar}).
 *
 * The rows are the driver's addresses: root writes them into a file only ccNC Navigation can read, which is deleted at
 * once, and nothing but their count is logged.
 */
final class CarPlaces {
    private CarPlaces() {}

    private static final long AGAIN_MS = 10 * 60000, RETRY_MS = 60000, TIMEOUT_MS = 30000;
    private static long next, retry = RETRY_MS;
    private static boolean running;
    private static Runnable changed;

    /** @param onChange run on the main thread when something new came in, until {@link #quiet}. */
    static synchronized void refresh(Context c, Runnable onChange) {
        changed = onChange;
        long now = SystemClock.elapsedRealtime();
        if (running || now < next) return;
        running = true;
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() { @Override public void run() {
            boolean special = false, any = false;
            try {
                List<CarRows.Row> rows = read(app);
                if (rows != null) {
                    for (CarRows.Row r : rows) special |= r.type != CarRows.FAVORITE;
                    any = Places.fromCar(app, rows);
                }
            } catch (Throwable e) {
                Log.w(StockNavi.TAG, "car places: " + e.getClass().getSimpleName());
            }
            // The stock navigation fills Home and Work in some time after it starts. Without them it's asked again sooner,
            // then less and less often: many cars have none, or no NEMESIS root.
            synchronized (CarPlaces.class) {
                running = false;
                next = SystemClock.elapsedRealtime() + (special ? AGAIN_MS : retry);
                retry = special ? RETRY_MS : Math.min(AGAIN_MS, retry * 2);
            }
            if (any) new Handler(Looper.getMainLooper()).post(new Runnable() { @Override public void run() {
                Runnable r;
                synchronized (CarPlaces.class) { r = changed; }
                if (r != null) r.run();
            } });
        } }, "ccncCarPlaces");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** The screen went away. */
    static synchronized void quiet() { changed = null; }

    /** null = couldn't be read. */
    private static List<CarRows.Row> read(Context c) throws Exception {
        File f = new File(c.getFilesDir(), "car-places");
        try {
            f.delete();                           // left by a run that was cut off
            new FileOutputStream(f).close();      // ours, and private: root only fills it
            f.setReadable(false, false);
            f.setReadable(true, true);
            StringBuilder cmd = new StringBuilder("umask 077; [ -f " + f.getPath() + " ] || exit 0; (");   // started late, after the file went: nothing to fill
            for (String t : new String[]{"Special", "G1", "G2", "G3"})
                cmd.append("content query --uri content://com.mnsoft.navi/RegistPnt_").append(t).append("_Table --projection ")
                        .append(t.equals("Special") ? CarRows.SPECIAL : CarRows.GROUP).append("; ");
            cmd.append("echo end) > ").append(f.getPath()).append(" 2>/dev/null");
            DevMenu.root(cmd.toString(), TIMEOUT_MS);
            byte[] b = new byte[(int) Math.min(f.length(), 1 << 20)];
            FileInputStream in = new FileInputStream(f);
            int n = 0;
            try { for (int k; n < b.length && (k = in.read(b, n, b.length - n)) > 0; ) n += k; } finally { in.close(); }
            String out = new String(b, 0, n, "UTF-8");
            if (!out.trim().endsWith("end")) return null;
            List<CarRows.Row> l = CarRows.parse(out);
            int h = 0, w = 0;
            for (CarRows.Row r : l) if (r.type == CarRows.HOME) h++; else if (r.type == CarRows.WORK) w++;
            Log.i(StockNavi.TAG, "car places: home " + h + ", work " + w + ", favorites " + (l.size() - h - w));
            return l;
        } finally {
            f.delete();
        }
    }
}
