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
import java.util.List;
import java.util.Locale;

import dev.ccnc.common.AmbientLight;
import dev.ccnc.common.QuickCar;
import dev.ccnc.common.VoiceVehicle;

/**
 * The ambient light colour for Quick Control's Ambient Light widget, through the same path as ccNC Setup's
 * Vehicle Settings (VehicleSectionUsm): the stock Vehicle Settings app (com.android.vehiclesettings).
 *  - Its item table (VehicleSettingsProvider: keyid, parentid, type (always 678), major, en_US / per-locale text)
 *    holds the colour as a radio group of the Lights menu (major 3319; on CEEV.CAN 250818 keyid 10753 "Color") whose
 *    options (parentid = the group) are colour names (dev.ccnc.common.AmbientLight). Only the Lights menu is searched:
 *    the head-up display's Speed Color (10478: Orange / White / Green) is a colour list too, and on a car without a HUD
 *    it was picked instead (three colours, no answer, taps went nowhere).
 *  - SCONTROL_GET_REQ(type, keyID = group) is answered with SCONTROL_GET_RES(keyID, statusValue = the selected
 *    option's keyid); SCONTROL_SET_REQ(type, keyID, statusValue = option keyid) selects one, then SCONTROL_SET_RES.
 *  - What the stock handler (provider.k, getStatusValue_LIGHTS / setRESStatusToController_LIGHTS) does with 10753 on
 *    CEEV.CAN 250818: it reports the Hyundai presets (20762-20771), the dual-colour themes (20773-20778) and the custom
 *    colour as 772 on a Hyundai (761 otherwise; 779 custom dual), never the Kia presets (20754-20760); it sets all of
 *    those and ignores Disney 100 (20811). The table's Custom Color row is 761 (a key under 10000, a page row), so on a
 *    Hyundai that option is sent and matched as 772; Kia presets are left out on a Hyundai, Disney 100 everywhere.
 * Only while the panel is open. Without the car (emulator) it uses demo options kept here.
 */
final class QuickAmbient {
    interface Listener { void onAmbient(); }

    static final class Option {
        final int key;        // the table's keyid
        final int send;       // the value SET takes (and GET reports) for it: key, except the custom colour on a Hyundai
        final String text;
        final int[] swatch;   // AmbientLight.of: 1 colour, 2 (upper / lower), empty = custom, null = unknown
        Option(int key, int send, String text, int[] swatch) { this.key = key; this.send = send; this.text = text; this.swatch = swatch; }
        boolean is(int v) { return v == key || v == send; }
        /** A custom colour (its colour is set in the car's settings, not picked here). */
        boolean custom() { return swatch != null && swatch.length == 0; }
    }

    static final int LIGHTS_MAJOR = 3319, COLOR_GROUP = 10753, CUSTOM = 761, CUSTOM_HMC = 772, DISNEY = 20811,
            KIA_FIRST = 20754, KIA_LAST = 20760;

    /** Hyundai firmware, from the firmware itself (not ccNC's brand override or its Hyundai default): only then are the
     *  Kia presets left out and the custom colour sent as 772. Unknown firmware keeps every option. */
    private static boolean hyundaiFirmware() {
        String product = prop("ro.build.product").toUpperCase(Locale.US), brand = prop("ro.product.brand").toLowerCase(Locale.US);
        return product.startsWith("CEEV") || product.startsWith("NEEV") || brand.contains("hyundai") || brand.endsWith("hmc");
    }

    private static String prop(String key) {
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class).invoke(null, key, "");
            return v == null ? "" : v.toString().trim();
        } catch (Throwable t) { return ""; }
    }

    private static final String TAG = "ccncQuick", PKG = "com.android.vehiclesettings";
    private static final Uri URI = Uri.parse("content://com.android.vehiclesettings.provider.VehicleSettingsProvider/VehicleSettingsDB.db/VehicleSettings");
    private static final String GET_REQ = "com.mobis.intent.action.SCONTROL_GET_REQ", GET_RES = "com.mobis.intent.action.SCONTROL_GET_RES",
            SET_RES = "com.mobis.intent.action.SCONTROL_SET_RES";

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
            for (int i = 0; i < DEMO.length; i++) l.add(new Option(20601 + i, 20601 + i, DEMO[i], AmbientLight.of(DEMO[i])));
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
        work.post(new Runnable() { @Override public void run() { readTable(); ask(); } });
    }

    void stop() {
        started = false;
        if (receiver != null) { try { ctx.unregisterReceiver(receiver); } catch (Throwable ignored) {} receiver = null; }
    }

    /** Selects an option (shown at once; the car's answer follows). */
    void select(final int key) {
        if (VoiceVehicle.HMG_API) {
            if (!started || work == null) return;
            for (final Option option : options) {
                if (option.key != key || option.swatch == null || option.swatch.length != 1) continue;
                work.post(new Runnable() { @Override public void run() {
                    final boolean ok = VoiceVehicle.ambient(option.swatch[0]);
                    ui.post(new Runnable() { @Override public void run() {
                        if (!started) return;
                        if (ok) { selected = key; changed(); }
                        else dev.ccnc.common.Notice.warn(ctx, "Check Park and the ambient light setting.");
                    } });
                } });
                return;
            }
        } else {
            selected = key;
            changed();
            if (!QuickCar.onCar(ctx)) { demoSelected = key; return; }
            final int g = group, type = groupType;
            Option o = null;
            for (Option x : options) if (x.key == key) o = x;
            if (g < 0 || o == null) return;
            final int v = o.send;
            work.post(new Runnable() { @Override public void run() {
                try {
                    if (VoiceVehicle.HMG_API) return; // javac also emits this Runnable in the HMG build.
                    ctx.sendBroadcast(new Intent("com.mobis.intent.action.SCONTROL_SET_REQ").setPackage(PKG).putExtra("type", type).putExtra("keyID", g).putExtra("statusValue", v));
                    Log.i(TAG, "ambient: set " + g + "=" + v);
                } catch (Throwable t) { Log.w(TAG, "ambient set", t); }
            } });
        }
    }

    /** The next colour after the current one, for the Small widget's tap; custom colours are skipped (set in Setup). */
    int nextKey() {
        List<Option> l = new ArrayList<Option>();
        for (Option o : options) if (!o.custom()) l.add(o);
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
        List<int[]> rows = new ArrayList<int[]>();             // {key, parent, type, major}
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
                int ck = c.getColumnIndex("keyid"), cp = c.getColumnIndex("parentid"), ct = c.getColumnIndex("type"),
                    cm = c.getColumnIndex("major");
                java.util.Set<Long> seen = new java.util.HashSet<Long>();
                while (c.moveToNext()) {
                    int key = c.getInt(ck), parent = c.getInt(cp);
                    // first row per key and parent: a page row (Custom Color 761) can be listed under several parents
                    if (key <= 1 || key >= 30000 || !seen.add(((long) key << 32) | (parent & 0xFFFFFFFFL))) continue;
                    String shown = txt >= 0 ? c.getString(txt) : null, eng = en >= 0 ? c.getString(en) : null;
                    if (shown == null || shown.trim().isEmpty()) shown = eng;
                    if (shown == null || shown.trim().isEmpty()) continue;
                    rows.add(new int[]{key, parent, ct >= 0 ? c.getInt(ct) : 0, cm >= 0 ? c.getInt(cm) : -1});
                    texts.add(new String[]{shown.trim(), eng == null ? shown.trim() : eng.trim()});
                }
            }
        } catch (Throwable t) { Log.w(TAG, "ambient: item table: " + t);
        } finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        boolean hyundai = hyundaiFirmware();
        int pick = -1, pickType = 0, pickRank = -1;
        List<Option> pickOpts = null;
        java.util.Set<Integer> done = new java.util.HashSet<Integer>();
        for (int i = 0; i < rows.size(); i++) {
            int[] g = rows.get(i);
            if (g[0] < 10000 || g[0] >= 20000 || !done.add(g[0])) continue;   // radio groups, once each
            List<Option> opts = new ArrayList<Option>();
            List<String> names = new ArrayList<String>();
            java.util.Set<Integer> sends = new java.util.HashSet<Integer>();
            for (int j = 0; j < rows.size(); j++) {
                int[] o = rows.get(j);
                if (o[1] != g[0] || o[0] == g[0] || o[0] >= 30000) continue;
                if (o[0] >= 10000 && o[0] < 20000) continue;              // a nested group, not an option
                String en = texts.get(j)[1];
                if (o[0] == DISNEY) continue;                              // the stock handler ignores it
                if (hyundai && o[0] >= KIA_FIRST && o[0] <= KIA_LAST) continue;   // never reported on a Hyundai
                int[] sw = AmbientLight.of(en);
                // HMG-API accepts one RGB colour, not OEM preset IDs or dual-zone themes.
                if (VoiceVehicle.HMG_API && (sw == null || sw.length != 1)) continue;
                if (o[0] < 10000 && sw == null) continue;                  // a page row that is not a colour (Set Custom Color...)
                int send = hyundai && o[0] == CUSTOM ? CUSTOM_HMC : o[0];
                if (!sends.add(send)) continue;                            // 761 and 772 both listed: one Custom chip
                opts.add(new Option(o[0], send, texts.get(j)[0], sw));
                names.add(en);
            }
            if (opts.size() < 2 || !AmbientLight.isColourList(names.toArray(new String[0]))) continue;
            // Best: 10753; then any colour group of the Lights menu (major 3319); then, on a table with other menu
            // numbers, the largest colour group outside the HUD's Speed Color (10478).
            int rank = g[0] == COLOR_GROUP ? 3 : g[3] == LIGHTS_MAJOR ? 2 : g[3] < 0 || g[0] != 10478 ? 1 : 0;
            Log.i(TAG, "ambient: colour group " + g[0] + " major " + g[3] + " (" + opts.size() + " options)");
            if (rank > pickRank || rank == pickRank && opts.size() > pickOpts.size()) {
                pick = g[0]; pickType = g[2]; pickOpts = opts; pickRank = rank;
            }
        }
        if (pickRank == 0) { pick = -1; pickOpts = null; }                // only the HUD's Speed Color: not ambient
        group = pick; groupType = pickType;
        options = pickOpts != null ? pickOpts : new ArrayList<Option>();
        Log.i(TAG, "ambient: using " + pick + " from " + rows.size() + " rows");
        read = true;
        changed();
    }

    private void ask() {
        if (group < 0) return;
        try { ctx.sendBroadcast(new Intent(GET_REQ).setPackage(PKG).putExtra("type", groupType).putExtra("keyID", group)); }
        catch (Throwable t) { Log.w(TAG, "ambient get", t); }
    }

    private void onResult(Intent i) {
        int key = i.getIntExtra("keyID", -1);
        if (key < 0 || key != group) return;   // another setting, or another app's key
        int t = i.getIntExtra("type", -1);
        if (t >= 0 && t != groupType) return;   // Vehicle Settings and the EV app share these actions; keyIDs can overlap
        if (SET_RES.equals(i.getAction())) { ask(); return; }
        if (!i.hasExtra("statusValue")) return;
        int v = i.getIntExtra("statusValue", -1);
        Option hit = null;
        for (Option o : options) if (o.is(v)) hit = o;
        Log.i(TAG, "ambient: " + key + "=" + v + (hit != null ? "" : " (not an option)"));
        if (hit == null) return;
        selected = hit.key;
        changed();
    }
}
