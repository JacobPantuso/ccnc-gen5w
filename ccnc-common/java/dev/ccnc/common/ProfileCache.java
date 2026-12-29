package dev.ccnc.common;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;

/**
 * This app's own copy of ccNC Profile's photos and start-up settings (default profile, auto-advance). Asking ccNC
 * Profile for them starts its process, which at start-up costs about a second while the head unit is at its
 * busiest; the copy is read instead then, and brought up to date once start-up is over and whenever ccNC Profile
 * reports a change. Without a copy yet, ccNC Profile is asked as before.
 *
 * The top bar's chip (ProfileChip) uses the copy all the time and asks ccNC Profile only when the photo isn't
 * {@link #current}: once in this process, then after a reported change ({@link #changed}) or {@link #MAX_AGE}.
 */
public final class ProfileCache {
    private ProfileCache() {}

    static final String TAG = "ccncProfiles";
    private static final String PREFS = "profile_cache";

    /** A photo is asked for again after this even without a report: the car can replace a Bluelink photo without one. */
    static final long MAX_AGE = 60 * 60 * 1000L;
    /** After ccNC Profile gave no photo (being updated, not installed): not asked again on every screen. */
    static final long RETRY = 30 * 1000L;

    // The photos in this process (up to 220 px each), under the lock of `mem`.
    private static final Bitmap[] mem = new Bitmap[Profiles.COUNT];
    private static final long[] until = new long[Profiles.COUNT];   // current until then (elapsedRealtime); 0 = ask
    private static int changes;

    /** Profiles or photos changed: every photo is asked for again when it's next needed. The copies stay until then. */
    static void changed() {
        synchronized (mem) { changes++; java.util.Arrays.fill(until, 0); }
    }

    /** ccNC Profile needn't be asked for profile {@code id}'s photo now. */
    static boolean current(int id) {
        if (id < 0 || id >= mem.length) return true;   // no such profile: nothing to ask for
        synchronized (mem) { return SystemClock.elapsedRealtime() < until[id]; }
    }

    /** The copy of profile {@code id}'s photo, current or not; null without one. Off the UI thread. */
    static Bitmap copy(Context c, int id) {
        if (id < 0 || id >= mem.length) return null;
        synchronized (mem) { if (mem[id] != null) return mem[id]; }
        File f = file(c, id);   // read outside the lock: changed() takes it on the main thread
        Bitmap b = f.isFile() ? BitmapFactory.decodeFile(f.getPath()) : null;
        synchronized (mem) {
            if (mem[id] == null) mem[id] = b;
            return mem[id];
        }
    }

    private static File dir(Context c) { return new File(c.getFilesDir(), "profile_cache"); }
    private static File file(Context c, int id) { return new File(dir(c), "photo_" + id + ".png"); }

    /** Profile {@code id}'s photo: the copy unless {@code fresh} (or there's no copy yet). Off the UI thread. */
    public static Bitmap photo(Context c, int id, boolean fresh) {
        Bitmap old = copy(c, id);
        if (!fresh && old != null) return old;
        int before;
        synchronized (mem) { before = changes; }
        Bitmap b = Profiles.photo(c, id);
        if (id >= 0 && id < mem.length) synchronized (mem) {
            if (b != null) mem[id] = b;
            // A change reported meanwhile: this may still be the photo before it.
            until[id] = before != changes ? 0 : SystemClock.elapsedRealtime() + (b != null ? MAX_AGE : RETRY);
        }
        if (b != null && (old == null || !b.sameAs(old))) save(c, id, b);
        return b;
    }

    /** ccNC Profile's setting {@code key}: the copy unless {@code fresh} (or there's no copy yet). Off the UI thread. */
    public static int setting(Context c, String key, int def, boolean fresh) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!fresh && p.contains(key)) return p.getInt(key, def);
        int v = Profiles.setting(c, key, Integer.MIN_VALUE);
        if (v == Integer.MIN_VALUE) return p.getInt(key, def);   // ccNC Profile not there: the copy, if any
        p.edit().putInt(key, v).apply();
        return v;
    }

    /** Brings the whole copy up to date, in the background. */
    public static void refresh(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            for (int i = 0; i < Profiles.COUNT; i++) photo(c, i, true);
            for (String k : new String[]{"default_profile", "auto_advance", "auto_advance_custom"}) setting(c, k, 0, true);
            // A chip drawn from the copy at start-up keeps that photo until told: redraw it from the fresh one.
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() { @Override public void run() { ProfileChip.reloadAll(); } });
        } }, "ccncProfileCache").start();
    }

    private static synchronized void save(Context c, int id, Bitmap b) {
        File d = dir(c);
        if (!d.isDirectory() && !d.mkdirs()) return;
        File tmp = new File(d, "photo_" + id + ".tmp"), f = file(c, id);
        try {
            FileOutputStream o = new FileOutputStream(tmp);
            try { b.compress(Bitmap.CompressFormat.PNG, 100, o); } finally { o.close(); }
            if (!tmp.renameTo(f)) tmp.delete();
        } catch (Throwable t) {
            tmp.delete();
            Log.w(TAG, "photo copy", t);
        }
    }
}
