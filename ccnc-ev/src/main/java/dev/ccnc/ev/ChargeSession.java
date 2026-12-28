package dev.ccnc.ev;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

/**
 * The charging session for the Charging Now tab: energy and range added since the plug-in, and the charging power
 * worked out from how fast the battery level climbs (the car reports it in 0.5 % steps) times the pack's usable
 * energy (BMS_EVENERGYCAPA). On AC the car's own reading is used when there is one (at the socket); worked out, it is
 * the battery side (charger losses excluded). The session start is kept in prefs, so reopening the app mid-charge keeps it.
 * Values the car doesn't give stay unknown (-1 / NaN) and their tiles are left out.
 */
final class ChargeSession {

    /** Two quiet polls (about 6 s) before a stop counts, so a blip in the charging flags doesn't end the session. */
    private static final int STOP_POLLS = 2;
    /** Steps older than this don't count towards the power; the reading goes once no step came for this long. */
    private static final long WINDOW_MS = 10 * 60 * 1000L, STALE_MIN_MS = 3 * 60 * 1000L;

    private final SharedPreferences prefs;
    private boolean active;
    private int startRaw, startDte, startOdo, lastRaw;
    private long lastSeen, savedAt;
    private int quiet;

    /** Times (elapsedRealtime) and raw levels of the battery level steps seen while charging, oldest first. */
    private final long[] stepT = new long[400];
    private final int[] stepRaw = new int[400];
    private int steps, prevRaw = -1;

    ChargeSession(Context c) {
        prefs = c.getSharedPreferences("charge_session", Context.MODE_PRIVATE);
        active = prefs.getBoolean("active", false);
        startRaw = prefs.getInt("start_raw", -1);
        startDte = prefs.getInt("start_dte", -1);
        startOdo = prefs.getInt("start_odo", -1);
        lastRaw = prefs.getInt("last_raw", -1);
        lastSeen = prefs.getLong("last_seen", 0);
    }

    /** Takes one poll and fills the session fields of {@code s}. */
    void update(EvData.Snapshot s) {
        if (!s.live) return;
        long wall = System.currentTimeMillis(), now = SystemClock.elapsedRealtime();
        if (!s.charging()) {
            if (++quiet >= STOP_POLLS) {
                prevRaw = -1;
                steps = 0;
                if (active) { active = false; save(); }
            }
            return;
        }
        quiet = 0;
        int raw = s.socRaw;
        if (raw < 0) return;
        // A new session when none is running, the car moved or the level dropped since (driven in between with the app
        // closed at the stop), or the last one was seen over a day ago.
        boolean moved = startOdo >= 0 && s.odo >= 0 && s.odo != startOdo;
        if (!active || moved || raw < lastRaw - 1 || wall - lastSeen > 24 * 3600 * 1000L || wall < lastSeen) {
            active = true;
            startRaw = raw;
            startDte = s.dte;
            startOdo = s.odo;
            prevRaw = -1;
            steps = 0;
        }
        if (startDte < 0 && s.dte >= 0 && raw == startRaw) startDte = s.dte;
        if (startOdo < 0 && s.odo >= 0) startOdo = s.odo;
        boolean changed = raw != lastRaw || wall - savedAt > 60 * 1000L || wall < savedAt;
        lastRaw = raw;
        lastSeen = wall;
        if (changed) save();

        // Power: battery level steps seen in this run of the app (the first reading isn't a step: when it began is unknown).
        if (prevRaw >= 0 && raw != prevRaw) {
            if (raw < prevRaw) steps = 0;
            else {
                if (steps == stepT.length) shift(1);
                stepT[steps] = now;
                stepRaw[steps] = raw;
                steps++;
            }
        }
        prevRaw = raw;
        int old = 0;
        while (old < steps - 2 && now - stepT[old] > WINDOW_MS) old++;
        if (old > 0) shift(old);

        float kw = Float.NaN;
        // At least two whole steps over a minute or more: one 3 s poll of timing error is then a few percent at most.
        if (steps >= 3 && s.capWh > 0) {
            long dt = stepT[steps - 1] - stepT[0];
            int dr = stepRaw[steps - 1] - stepRaw[0];
            if (dt >= 60 * 1000L && dr > 0) {
                long each = dt / Math.max(1, steps - 1);
                if (now - stepT[steps - 1] <= Math.max(STALE_MIN_MS, each * 5 / 2))
                    kw = dr / 200f * s.capWh / (dt / 3600000f) / 1000f;
            }
        }
        s.chargeKw = s.acKw > 0 ? s.acKw : kw > 0 && kw < 400 ? kw : Float.NaN;
        s.addedWh = s.capWh > 0 && raw > startRaw ? Math.round((raw - startRaw) / 200f * s.capWh) : -1;
        s.addedDist = startDte >= 0 && s.dte > startDte ? s.dte - startDte : -1;
    }

    private void shift(int n) {
        System.arraycopy(stepT, n, stepT, 0, steps - n);
        System.arraycopy(stepRaw, n, stepRaw, 0, steps - n);
        steps -= n;
    }

    private void save() {
        savedAt = lastSeen;
        prefs.edit().putInt("start_odo", startOdo).putBoolean("active", active).putInt("start_raw", startRaw).putInt("start_dte", startDte)
                .putInt("last_raw", lastRaw).putLong("last_seen", lastSeen).apply();
    }
}
