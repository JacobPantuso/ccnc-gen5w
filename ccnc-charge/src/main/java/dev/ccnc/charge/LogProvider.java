package dev.ccnc.charge;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import dev.ccnc.common.ChargeLog;

/** The DC charge going on, for ccNC EV: call("charge") gives "kw" and "log" ({@link ChargeLog}), or null without one. Read only. */
public final class LogProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (!ChargeLog.CALL.equals(method) || getContext() == null) return null;
        Recorder r = Recorder.get(getContext());
        String s = r.text();
        if (s == null) return null;
        Bundle b = new Bundle();
        b.putString("log", s);
        b.putFloat("kw", r.kw());
        return b;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
