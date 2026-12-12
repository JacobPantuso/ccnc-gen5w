package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.ccnc.common.AmbientLight;
import dev.ccnc.common.QuickCar;

/**
 * The ambient light colour for Quick Control's Ambient Light widget, through the same path as ccNC Setup's
 * Vehicle Settings (VehicleSectionUsm): the stock Vehicle Settings app (com.android.vehiclesettings).
 *  - Its item table (VehicleSettingsProvider: keyid, parentid, type, en_US / per-locale text) holds the colour as a
 *    radio group (keyid 1xxxx) whose options (2xxxx, parentid = the group) are colour names (dev.ccnc.common.AmbientLight).
 *  - SCONTROL_GET_REQ(type, keyID = group) is answered with SCONTROL_GET_RES(keyID, statusValue = the selected
 *    option's keyid); SCONTROL_SET_REQ(type, keyID, statusValue = option keyid) selects one, then SCONTROL_SET_RES.
 * Only while the panel is open. Without the car (emulator) it uses demo options kept here.
 */
final class QuickAmbient {
    interface Listener { void onAmbient(); }

    static final class Option {
        final int key;
        final String text;
        final int[] swatch;   // AmbientLight.of: 1 colour, 2 (upper / lower), empty = custom, null = unknown
        Option(int key, String text, int[] swatch) { this.key = key; this.text = text; this.swatch = swatch; }
    }

    private static final String TAG = "ccncQuick", PKG = "com.android.vehiclesettings";
    private static final Uri URI = Uri.parse("content://com.android.vehiclesettings.provider.VehicleSettingsProvider/VehicleSettingsDB.db/VehicleSettings");
    private static final String GET_REQ = "com.mobis.intent.action.SCONTROL_GET_REQ", GET_RES = "com.mobis.intent.action.SCONTROL_GET_RES",
            SET_REQ = "com.mobis.intent.action.SCONTROL_SET_REQ", SET_RES = "com.mobis.intent.action.SCONTROL_SET_RES";

    /** The car's colour options, in its own order; empty until read (or when this car has none). */
    volatile List<Option> options = new ArrayList<Option>();
    /** The selected option's key; -1 until the car has said. */
    volatile int selected = -1;
    /** The table has been read (options may still be empty: no ambient colour on this car). */
    volatile boolean read;

    private final Context ctx;
    private final Listener cb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** One worker for the life of Home (not one per opening): a table read still running from the last opening
     *  finishes before the next one starts, so the group lists are only ever touched from this thread. */
    private static Handler work;
    private boolean started;
    private BroadcastReceiver receiver;
    /** Colour groups found in the table (more than one: the first the car answers for wins); their SCONTROL type. */
    private final List<int[]> groups = new ArrayList<int[]>();   // {key, type}
    private final Map<Integer, List<Option>> groupOptions = new HashMap<Integer, List<Option>>();
    private volatile int group = -1, groupType;

    private static final String[] DEMO = {"Polar White", "Moon White", "Ice Blue", "Ocean Blue", "Jade Green",
            "Orchid Green", "Freesia Yellow", "Sunrise Red", "Aurora Purple", "Lightning Violet", "Custom Color"};
    private static int demoSelected = 20604;

    QuickAmbient(Context ctx, Listener cb) { this.ctx = ctx.getApplicationContext(); this.cb = cb; }

    void start() {
        if (started) return;
        started = true;
        if (work == null) {
            HandlerThread t = new HandlerThread("ccncQuickAmbient");
            t.start();
            work = new Handler(t.getLooper());
        }
        if (!QuickCar.onCar(ctx)) {
            List<Option> l = new ArrayList<Option>();
            for (int i = 0; i < DEMO.length; i++) l.add(new Option(20601 + i, DEMO[i], AmbientLight.of(DEMO[i])));
            options = l; selected = demoSelected; read = true;
            changed();
            return;
        }
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { try { onResult(i); } catch (Throwable t) { Log.w(TAG, "ambient result", t); } }
        };
        IntentFilter f = new IntentFilter(GET_RES);
        f.addAction(SET_RES);
        try { ctx.registerReceiver(receiver, f, null, work); } catch (Throwable t) { Log.w(TAG, "ambient receiver", t); receiver = null; }
        work.post(new Runnable() { @Override public void run() { answered = false; readTable(); askAll(); } });
    }

    void stop() {
        started = false;
        if (receiver != null) { try { ctx.unregisterReceiver(receiver); } catch (Throwable ignored) {} receiver = null; }
    }

    /** Selects an option (shown at once; the car's answer follows). */
    void select(final int key) {
        selected = key;
        changed();
        if (!QuickCar.onCar(ctx)) { demoSelected = key; return; }
        final int g = group, type = groupType;
        if (g < 0) return;
        work.post(new Runnable() { @Override public void run() {
            try {
                ctx.sendBroadcast(new Intent(SET_REQ).setPackage(PKG).putExtra("type", type).putExtra("keyID", g).putExtra("statusValue", key));
                Log.i(TAG, "ambient: set " + g + "=" + key);
            } catch (Throwable t) { Log.w(TAG, "ambient set", t); }
        } });
    }

    /** The option after the selected one (wrapping), or -1. */
    int nextKey() {
        List<Option> l = options;
        if (l.isEmpty()) return -1;
        for (int i = 0; i < l.size(); i++) if (l.get(i).key == selected) return l.get((i + 1) % l.size()).key;
        return l.get(0).key;
    }

    Option current() {
        for (Option o : options) if (o.key == selected) return o;
        return null;
    }

    private void changed() {
        ui.post(new Runnable() { @Override public void run() { cb.onAmbient(); } });
    }

    // ---- the car ----

    private void readTable() {
        groups.clear();
        groupOptions.clear();
        List<int[]> rows = new ArrayList<int[]>();             // {key, parent, type}
        List<String[]> texts = new ArrayList<String[]>();      // {shown, en_US}
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(URI, null, null, null, "_id");
            if (c == null) c = ctx.getContentResolver().query(URI, null, null, null, null);
            if (c != null) {
                Locale l = Locale.getDefault();
                int txt = c.getColumnIndex(l.getLanguage() + "_" + l.getCountry());
                int en = c.getColumnIndex("en_US");
                if (txt < 0 || "ko".equals(l.getLanguage()) && !"KR".equals(l.getCountry())) txt = en;   // as Setup
                int ck = c.getColumnIndex("keyid"), cp = c.getColumnIndex("parentid"), ct = c.getColumnIndex("type");
                java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
                while (c.moveToNext()) {
                    int key = c.getInt(ck);
                    if (key < 10000 || key >= 30000 || !seen.add(key)) continue;   // first row per key (as Setup)
                    String shown = txt >= 0 ? c.getString(txt) : null, eng = en >= 0 ? c.getString(en) : null;
                    if (shown == null || shown.trim().isEmpty()) shown = eng;
                    if (shown == null || shown.trim().isEmpty()) continue;
                    rows.add(new int[]{key, c.getInt(cp), ct >= 0 ? c.getInt(ct) : 0});
                    texts.add(new String[]{shown.trim(), eng == null ? shown.trim() : eng.trim()});
                }
            }
        } catch (Throwable t) { Log.w(TAG, "ambient: item table: " + t);
        } finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        for (int i = 0; i < rows.size(); i++) {
            int[] g = rows.get(i);
            if (g[0] >= 20000) continue;
            List<Option> opts = new ArrayList<Option>();
            List<String> names = new ArrayList<String>();
            for (int j = 0; j < rows.size(); j++) {
                int[] o = rows.get(j);
                if (o[0] < 20000 || o[1] != g[0]) continue;
                String en = texts.get(j)[1];
                opts.add(new Option(o[0], texts.get(j)[0], AmbientLight.of(en)));
                names.add(en);
            }
            if (opts.size() < 2 || !AmbientLight.isColourList(names.toArray(new String[0]))) continue;
            groups.add(new int[]{g[0], g[2]});
            groupOptions.put(g[0], opts);
        }
        if (!groups.isEmpty()) use(groups.get(0)[0]);
        else { group = -1; options = new ArrayList<Option>(); }   // none (any more): nothing to show or set
        Log.i(TAG, "ambient: " + groups.size() + " colour group(s) in " + rows.size() + " rows");
        read = true;
        changed();
    }

    private void use(int key) {
        for (int[] g : groups) if (g[0] == key) { group = key; groupType = g[1]; options = groupOptions.get(key); return; }
    }

    private void askAll() {
        for (int[] g : groups) {
            try { ctx.sendBroadcast(new Intent(GET_REQ).setPackage(PKG).putExtra("type", g[1]).putExtra("keyID", g[0])); }
            catch (Throwable t) { Log.w(TAG, "ambient get", t); }
        }
    }

    private boolean answered;

    private void onResult(Intent i) {
        int key = i.getIntExtra("keyID", -1);
        int[] g = null;
        for (int[] x : groups) if (x[0] == key) g = x;
        if (g == null) return;   // another setting, or another app's key
        int t = i.getIntExtra("type", -1);
        if (t >= 0 && t != g[1]) return;   // Vehicle Settings and the EV app share these actions; keyIDs can overlap
        if (SET_RES.equals(i.getAction())) {
            try { ctx.sendBroadcast(new Intent(GET_REQ).setPackage(PKG).putExtra("type", g[1]).putExtra("keyID", key)); } catch (Throwable ignored) {}
            return;
        }
        if (!i.hasExtra("statusValue")) return;
        int v = i.getIntExtra("statusValue", -1);
        boolean valid = false;
        for (Option o : groupOptions.get(key)) if (o.key == v) valid = true;
        Log.i(TAG, "ambient: " + key + "=" + v + (valid ? "" : " (not an option)"));
        if (!valid) return;
        // The first colour group the car answers with one of its options is the one shown.
        if (!answered || key == group) {
            if (!answered) use(key);
            answered = true;
            selected = v;
            changed();
        }
    }
}
