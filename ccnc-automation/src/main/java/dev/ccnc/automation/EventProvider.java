package dev.ccnc.automation;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;

import dev.ccnc.common.Extensions;

/**
 * Where other apps say that one of their triggers happened: call("fire", id). Who calls comes from Android (the
 * caller's uid), not from the call, so an app can only fire its own triggers; and only a routine the driver made with
 * that trigger runs. At most {@link #MOST} events in 10 s from one app.
 */
public final class EventProvider extends ContentProvider {
    static final String FIRE = "fire";
    private static final int MOST = 20;
    private static final long WINDOW_MS = 10000;

    /** Per uid: {the window's start, events in it}. */
    private final Map<Integer, long[]> seen = new HashMap<Integer, long[]>();

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (!FIRE.equals(method) || arg == null || getContext() == null) return null;
        Bundle out = new Bundle();
        int uid = Binder.getCallingUid();
        String[] pkgs = getContext().getPackageManager().getPackagesForUid(uid);
        if (pkgs == null || !allowed(uid, SystemClock.elapsedRealtime())) { Log.w(Store.TAG, "event from uid " + uid + " not taken"); return out; }
        long id = Binder.clearCallingIdentity();
        try {
            // usually one; apps sharing a uid are one app to Android
            for (String p : pkgs) {
                String key = Extensions.key(p, arg);
                if (Extensions.is(key)) { Runner.ext(getContext(), key); out.putBoolean("ok", true); }
            }
        } finally { Binder.restoreCallingIdentity(id); }
        return out;
    }

    synchronized boolean allowed(int uid, long now) {
        long[] w = seen.get(uid);
        if (w == null || now - w[0] >= WINDOW_MS) { seen.put(uid, new long[]{now, 1}); return true; }
        return ++w[1] <= MOST;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
