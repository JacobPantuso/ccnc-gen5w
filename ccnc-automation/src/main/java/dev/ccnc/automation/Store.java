package dev.ccnc.automation;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import dev.ccnc.common.Profiles;

/**
 * The routines, one list per driver profile (Guest, Driver 1, Driver 2: dev.ccnc.common.Profiles), in this app's
 * prefs ("routines", key "p0".."p2"). A profile that can't be read uses Driver 1's list. Any thread.
 */
final class Store {
    private Store() {}

    static final String TAG = "ccncAuto";
    private static final String PREFS = "routines";

    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** The active profile (a binder call on the car: off the UI thread where it matters). */
    static int profile(Context c) {
        int p = Profiles.active(c);
        return p >= 0 && p < Profiles.COUNT ? p : Profiles.DRIVER1;
    }

    static synchronized List<Model.Routine> load(Context c, int profile) {
        List<Model.Routine> out = new ArrayList<Model.Routine>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("p" + profile, "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.optJSONObject(i); if (o != null) out.add(Model.Routine.of(o)); }
        } catch (Throwable t) { Log.w(TAG, "load", t); }
        return out;
    }

    static synchronized void save(Context c, int profile, List<Model.Routine> list) {
        try {
            JSONArray a = new JSONArray();
            for (Model.Routine r : list) a.put(r.json());
            prefs(c).edit().putString("p" + profile, a.toString()).commit();
        } catch (Throwable t) { Log.w(TAG, "save", t); }
        Runner.changed(c);
    }

    /** Adds the routine (a new id when it has none) or replaces the one with its id. */
    static synchronized void put(Context c, int profile, Model.Routine r) {
        List<Model.Routine> l = load(c, profile);
        if (r.id == 0) r.id = newId(c);
        boolean found = false;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id == r.id) { l.set(i, r); found = true; break; }
        if (!found) l.add(r);
        save(c, profile, l);
    }

    static synchronized void remove(Context c, int profile, long id) {
        List<Model.Routine> l = load(c, profile);
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id == id) l.remove(i);
        save(c, profile, l);
    }

    static synchronized Model.Routine get(Context c, int profile, long id) {
        for (Model.Routine r : load(c, profile)) if (r.id == id) return r;
        return null;
    }

    static synchronized long newId(Context c) {
        SharedPreferences p = prefs(c);
        long id = Math.max(System.currentTimeMillis(), p.getLong("last_id", 0) + 1);
        p.edit().putLong("last_id", id).commit();
        return id;
    }

    /** Small settings shared by the screens and the runner (the temperature unit, demo positions). */
    static SharedPreferences misc(Context c) { return c.getApplicationContext().getSharedPreferences("auto", Context.MODE_PRIVATE); }
}
