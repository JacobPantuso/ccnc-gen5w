package dev.ccnc.automation;

import android.content.ContentProviderClient;
import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The climate from ccNC Climate (its StateProvider), as {@link Hvac}'s readings. Never on the UI thread. */
final class ClimateRead {
    private ClimateRead() {}

    private static final String AUTHORITY = "dev.ccnc.climate.state";
    private static final long WAIT_MS = 8000;

    /** The controls this car doesn't have ("sync", "seat_vent", ...); empty until the car has said. */
    static final Set<String> NOT_SAID = Collections.unmodifiableSet(new HashSet<String>());
    static volatile Set<String> lacks = NOT_SAID;

    /** What is known now; all unknown when ccNC Climate isn't there or didn't answer. */
    static int[] now(Context c) {
        int[] r = Hvac.none();
        ContentProviderClient p = null;
        try {
            p = c.getApplicationContext().getContentResolver().acquireUnstableContentProviderClient(AUTHORITY);
            Bundle b = p == null ? null : p.call("state", null, null);
            if (b == null) return r;
            for (int i = 0; i < r.length; i++) r[i] = b.getInt(Hvac.NAMES[i], Hvac.UNKNOWN);
            List<String> l = b.getStringArrayList("lacks");
            if (l != null) lacks = new HashSet<String>(l);
        } catch (Throwable t) { Log.w(Store.TAG, "climate: " + t); }
        finally { if (p != null) try { p.release(); } catch (Throwable ignored) { } }
        return r;
    }

    /** For an "if" step: the car can take a moment to report after the first question. Null when it can't be told. */
    static Boolean check(Context c, String key, int a, String side) {
        long end = SystemClock.elapsedRealtime() + WAIT_MS;
        while (true) {
            int[] r = Hvac.settle(now(c));
            Boolean b = Hvac.check(r, key, a, side);
            // with the climate off there is no fan level or air flow to wait for
            if (b != null || Hvac.get(r, "power") == 0 && (key.startsWith("hv_fan") || key.equals("hv_flow"))) return b == null ? Boolean.FALSE : b;
            if (SystemClock.elapsedRealtime() >= end) return null;
            SystemClock.sleep(400);
        }
    }

    /** Whether a trigger, step or condition is for a control this car doesn't have. */
    static boolean lacking(String type, String key) {
        String k = type.equals("if") ? key : type;
        if (Hvac.is(k)) k = k.substring(3);
        else if (type.equals("if")) return false;
        else if (k.equals("heat_mode")) k = "heat";
        return lacks.contains(k);
    }
}
