package dev.ccnc.charge;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;

import dev.ccnc.common.Charge;
import dev.ccnc.common.ChargeLog;

/**
 * Keeps a DC charge's power and its {@link ChargeLog}, one for the whole app: fed by {@link GlowService} while the car
 * is on, whatever is on the screen, and by the charging screen while it's off. Never on the UI thread: it writes a file.
 */
final class Recorder {
    private static final int SAVE_MS = 30000;
    private static Recorder one;

    static synchronized Recorder get(Context c) {
        if (one == null) one = new Recorder(new File(c.getApplicationContext().getFilesDir(), "charge.csv"));
        return one;
    }

    private final File file;
    private Charge.Power power = new Charge.Power();
    private ChargeLog log;
    /** elapsedRealtime of the log's start. */
    private long base, savedAt, fedAt;
    private float kw;
    private int idle;

    private Recorder(File f) {
        file = f;
        log = ChargeLog.read(load());
        if (log == null) return;
        // After a restart only the wall clock knows how long ago that was, and it may not be set yet.
        long ago = System.currentTimeMillis() - log.start;
        base = SystemClock.elapsedRealtime() - Math.max(ago, (log.last() + 10) * 1000L);
    }

    /** A reading during a DC charge; the power in kW, 0 while it isn't known. */
    synchronized float add(int raw, int capacityWh, String values) {
        long now = SystemClock.elapsedRealtime();
        int sec = (int) ((now - base) / 1000);
        if (log == null || log.over(sec, raw)) {
            log = new ChargeLog(System.currentTimeMillis());
            base = now; sec = 0;
            power = new Charge.Power();
            Log.i("ccncCharge", "charge: a new one at " + raw / 2f + " %");
        }
        idle = 0; fedAt = now;
        if (capacityWh > 0) log.capacityWh = capacityWh;
        kw = power.add(now, raw, capacityWh);
        boolean first = log.n == 0;
        if (log.add(sec, raw, Math.round(kw * 10), values) && (first || now - savedAt >= SAVE_MS)) save(now);
        return kw;
    }

    /** Not DC charging. One odd reading doesn't end a charge. */
    synchronized void idle() {
        if (log == null || log.ended || ++idle < 3) return;
        log.ended = true; kw = 0;
        save(SystemClock.elapsedRealtime());
        Log.i("ccncCharge", "charge: over after " + log.last() / 60 + " min at " + (log.n == 0 ? 0 : log.level[log.n - 1] / 2f) + " %");
    }

    /** What ccNC EV shows, or null without a charge going on. */
    synchronized String text() { return fresh() ? log.write(false) : null; }
    synchronized float kw() { return fresh() ? kw : 0; }
    private boolean fresh() { return log != null && !log.ended && fedAt != 0 && SystemClock.elapsedRealtime() - fedAt < 30000; }

    synchronized void flush() { if (log != null && !log.ended) save(SystemClock.elapsedRealtime()); }

    private void save(long now) {
        savedAt = now;
        try {
            File t = new File(file.getPath() + ".tmp");
            FileOutputStream o = new FileOutputStream(t);
            try { o.write(log.write(true).getBytes("UTF-8")); } finally { o.close(); }
            if (!t.renameTo(file)) Log.w("ccncCharge", "charge: not saved");
        } catch (java.io.IOException e) { Log.w("ccncCharge", "charge: " + e); }
    }

    private String load() {
        StringBuilder b = new StringBuilder();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            try { for (String l; (l = r.readLine()) != null; ) b.append(l).append('\n'); } finally { r.close(); }
        } catch (java.io.IOException e) { return null; }
        return b.toString();
    }
}
