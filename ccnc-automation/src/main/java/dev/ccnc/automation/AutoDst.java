package dev.ccnc.automation;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.util.TimeZone;

import dev.ccnc.common.Dst;

/**
 * Setup's Automatic Daylight Saving Time: keeps the car's daylight saving switch right for the place the car is in
 * (dev.ccnc.common.Dst). The runner calls {@link #check} on its thread with every poll, so a change while the car was
 * off, a cold boot and another driver profile are all put right as soon as the clock is. The position is only
 * compared here: never logged, and only the rule found with it is kept, in this app's prefs.
 */
final class AutoDst {
    private AutoDst() {}

    /** The car's switch: the unit's zones are an hour ahead while this file exists (TimePolicyService.setDst). */
    private static final File FLAG = new File("/data/system/user_dst");
    /** The active profile's setting and each profile's own, which the stock settings copy over on a profile change. */
    private static final String[] KEYS = {"summer_time", "summer_time_g", "summer_time_dr1", "summer_time_dr2"};
    private static final long RETRY_MS = 60000;   // only while it won't take

    private static final Class<?> TIME = time();   // null off the car

    private static Class<?> time() {
        try { return Class.forName("com.hkmc.time.TimePolicyManager"); } catch (Throwable t) { return null; }
    }

    private static long triedAt;
    private static int tried = -1;

    static void check(Context c) {
        ContentResolver r = c.getContentResolver();
        SharedPreferences m = Store.misc(c);
        int rule = m.getInt("dst_rule", Dst.NONE);
        if (Settings.System.getInt(r, Dst.AUTO, 0) != 1) {
            if (rule != Dst.NONE) m.edit().remove("dst_rule").apply();
            return;
        }
        int zone = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000 - (FLAG.exists() ? 60 : 0);
        double[] p = Runner.position;
        int here = p == null ? Dst.BORDER : Dst.place(p[0], p[1], zone);
        if (here == rule || here <= Dst.NONE) { if (p != null) seen = null; }
        else if (here > Dst.NONE && (rule == Dst.NONE || again(p, here))) {
            rule = here;
            m.edit().putInt("dst_rule", rule).apply();
        }
        int state = Dst.fits(rule, zone) ? Dst.READY : rule != Dst.NONE || here == Dst.AWAY ? Dst.OTHER_ZONE : Dst.NO_PLACE;
        if (Settings.System.getInt(r, Dst.STATE, -1) != state) put(r, Dst.STATE, state);

        int want = Dst.wanted(rule, zone, System.currentTimeMillis());
        if (want < 0) return;
        if (Settings.System.getInt(r, KEYS[0], 0) == want && (TIME == null || FLAG.exists() == (want == 1))) { tried = -1; return; }
        long now = SystemClock.elapsedRealtime();
        if (want == tried && now - triedAt < RETRY_MS) return;
        try {
            Object tm = TIME == null ? null : TIME.getConstructor(Context.class).newInstance(c);
            if (tm != null && !(Boolean) TIME.getMethod("isRealTimeSet").invoke(tm)) return;
            tried = want;
            triedAt = now;
            Log.i(Store.TAG, "daylight saving " + (want == 1 ? "on" : "off"));
            for (String k : KEYS) put(r, k, want);
            if (tm == null) return;
            TIME.getMethod("setDst", boolean.class).invoke(tm, want == 1);
            TIME.getMethod("requestRealTime").invoke(tm);   // as the stock profile change does after setDst
        } catch (Throwable t) { Log.w(Store.TAG, "daylight saving", t); }
    }

    private static double[] seen;
    private static int seenRule;
    private static long seenAt;

    /** A position a minute later agrees, with none in between that doesn't: a bad fix can't change a rule found before. */
    private static boolean again(double[] p, int rule) {
        long now = SystemClock.elapsedRealtime();
        if (seen != null && seenRule == rule) return p != seen && now - seenAt >= 60000;
        seen = p;
        seenAt = now;
        seenRule = rule;
        return false;
    }

    private static void put(ContentResolver r, String key, int v) {
        try { Settings.System.putInt(r, key, v); } catch (Throwable t) { Log.w(Store.TAG, "daylight saving " + key, t); }
    }
}
