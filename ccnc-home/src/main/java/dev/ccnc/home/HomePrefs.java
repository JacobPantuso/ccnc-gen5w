package dev.ccnc.home;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;
import java.util.Set;

/**
 * ccNC Home's settings for the active profile: theme, accent and Home layout (card order, groups, hidden apps,
 * welcome page and its cards) are per profile, like on ccNC. Each profile has its own file, home_p0..home_p2;
 * the first time a profile is used its file starts as a copy of the shared "home" file (the setup from before
 * settings were per profile). Weather and Theme Store data stay in the shared file.
 */
final class HomePrefs {
    private HomePrefs() {}

    /** The profile the settings were last read for; -2 = not read yet, -1 = unknown (shared file). */
    static volatile int profile = -2;

    static SharedPreferences get(Context c) {
        int p = profile;
        if (p == -2) p = refresh(c);
        return forProfile(c, p);
    }

    /** Re-reads the active profile; returns it. */
    static int refresh(Context c) {
        int p;
        try { p = dev.ccnc.common.Profiles.active(c.getApplicationContext()); } catch (Throwable t) { p = -1; }
        profile = p < 0 || p > 2 ? -1 : p;
        return profile;
    }

    static SharedPreferences forProfile(Context c, int p) {
        if (p < 0) return shared(c);
        SharedPreferences sp = c.getSharedPreferences("home_p" + p, Context.MODE_PRIVATE);
        if (!sp.getBoolean("_seeded", false)) seed(shared(c), sp);
        return sp;
    }

    static SharedPreferences shared(Context c) { return c.getSharedPreferences("home", Context.MODE_PRIVATE); }

    /** Every profile's file and the shared one (for changes that apply to all, e.g. a removed theme pack). */
    static SharedPreferences[] all(Context c) {
        return new SharedPreferences[]{shared(c), forProfile(c, 0), forProfile(c, 1), forProfile(c, 2)};
    }

    @SuppressWarnings("unchecked")
    private static synchronized void seed(SharedPreferences from, SharedPreferences to) {
        if (to.getBoolean("_seeded", false)) return;
        SharedPreferences.Editor e = to.edit();
        for (Map.Entry<String, ?> x : from.getAll().entrySet()) {
            Object v = x.getValue();
            String k = x.getKey();
            if (v instanceof String) e.putString(k, (String) v);
            else if (v instanceof Integer) e.putInt(k, (Integer) v);
            else if (v instanceof Boolean) e.putBoolean(k, (Boolean) v);
            else if (v instanceof Long) e.putLong(k, (Long) v);
            else if (v instanceof Float) e.putFloat(k, (Float) v);
            else if (v instanceof Set) e.putStringSet(k, (Set<String>) v);
        }
        e.putBoolean("_seeded", true).commit();
    }
}
