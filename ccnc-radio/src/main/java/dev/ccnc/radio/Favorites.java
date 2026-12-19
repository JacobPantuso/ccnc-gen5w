package dev.ccnc.radio;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * ccNC Radio's favourites: FM, AM and SiriusXM in one list of up to {@link #MAX}, like the stock radio's.
 *
 * Why ccNC keeps its own list: on this unit the tuner's preset slots are dead (RadioService logs "Called
 * writePreset(). But this method not used anymore." for MicomRadioManager.writePreset / readPreset). The stock
 * radio (HKMC_RadioNA) keeps its 40 favourites in its own process (RadioManager.mPresetItemList) and only mirrors
 * them to its database, rewriting all 40 rows from memory whenever anything changes; it exports no call, intent
 * or binder command that adds or removes one (IRemoteRadioService.sendCommand only does seek / tune / preset
 * up-down). Its provider rejects insert and delete on presets; an update is never read back into the stock app's
 * memory (it reads the table once, when its process starts) and is overwritten by its next save. The only reload
 * is its backup-restore broadcast, which replaces its whole database. So ccNC doesn't change the stock list, but
 * it can read it: the stock app's provider
 * (content://com.hkmc.av.app.radiona/presets, exported) is imported on every start, so favourites saved in the
 * stock radio show up here too. A stock favourite removed in ccNC is remembered and not imported again.
 */
final class Favorites {
    static final int MAX = 40;
    static final String TAG = "ccncRadio";
    private static final Uri STOCK = Uri.parse("content://com.hkmc.av.app.radiona/presets");

    private final SharedPreferences prefs;
    private final List<Radio.Preset> list = new ArrayList<Radio.Preset>();
    private final Set<String> removedStock = new HashSet<String>();

    Favorites(Context c) {
        prefs = c.getSharedPreferences("favourites", Context.MODE_PRIVATE);
        load();
    }

    /** A copy of the list, numbered 1.. in order. */
    synchronized List<Radio.Preset> all() {
        List<Radio.Preset> out = new ArrayList<Radio.Preset>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Radio.Preset p = copy(list.get(i));
            p.number = i + 1;
            out.add(p);
        }
        return out;
    }

    synchronized int count() { return list.size(); }

    synchronized boolean contains(int kind, int value) { return find(kind, value) >= 0; }

    /** Adds a favourite at the end: its number (1..), 0 when it already is one, -1 when all {@link #MAX} are used. */
    synchronized int add(int kind, int value, String name) {
        if (value <= 0) return -1;
        if (find(kind, value) >= 0) return 0;
        if (list.size() >= MAX) return -1;
        Radio.Preset p = new Radio.Preset();
        p.kind = kind; p.value = value; p.name = name == null ? "" : name.trim();
        list.add(p);
        removedStock.remove(p.key());
        save();
        return list.size();
    }

    /** Removes a favourite; true when it was one. */
    synchronized boolean remove(int kind, int value) {
        int i = find(kind, value);
        if (i < 0) return false;
        Radio.Preset p = list.remove(i);
        if (p.stock) removedStock.add(p.key());
        save();
        return true;
    }

    /** Fills in a missing name (the station's RDS name once it arrives, a SiriusXM channel's name). */
    synchronized void rename(int kind, int value, String name) {
        int i = find(kind, value);
        if (i < 0 || name == null || name.trim().isEmpty() || name.trim().equals(list.get(i).name)) return;
        list.get(i).name = name.trim();
        save();
    }

    /**
     * Appends the stock radio's favourites ccNC doesn't have yet (and that weren't removed in ccNC), in the stock
     * order. Returns true when the list changed. Off the UI thread: it is a provider query.
     */
    boolean importStock(Context c) {
        List<Radio.Preset> stock = new ArrayList<Radio.Preset>();
        int rows = -1;
        Cursor q = null;
        try {
            q = c.getContentResolver().query(STOCK, null, null, null, "preset_no");
            if (q == null) { Log.i(TAG, "stock favourites: no answer from the stock radio"); return false; }
            rows = q.getCount();
            int cb = q.getColumnIndex("band"), cf = q.getColumnIndex("frequency"), cn = q.getColumnIndex("rbds_ps_name"), cp = q.getColumnIndex("preset_no");
            while (q.moveToNext()) {
                int band = q.getInt(cb), no = cp >= 0 ? q.getInt(cp) : 0;
                int raw;
                try { raw = Integer.parseInt(q.getString(cf).trim()); } catch (Throwable t) { continue; }
                if (no < 1 || no > MAX || raw <= 0) continue;
                Radio.Preset p = new Radio.Preset();
                p.kind = band;
                p.value = band == Radio.KIND_FM ? fmUnits(raw) : band == Radio.KIND_AM ? amKhz(raw) : raw;
                if (band != Radio.KIND_FM && band != Radio.KIND_AM && band != Radio.KIND_SXM) continue;
                String n = cn >= 0 ? q.getString(cn) : null;
                p.name = n == null ? "" : n.trim();
                p.stock = true;
                stock.add(p);
            }
        } catch (Throwable t) {
            Log.w(TAG, "stock favourites unreadable", t);
            return false;
        } finally {
            if (q != null) try { q.close(); } catch (Throwable ignored) { }
        }
        boolean changed = false;
        synchronized (this) {
            for (Radio.Preset p : stock) {
                int i = find(p.kind, p.value);
                if (i >= 0) {
                    Radio.Preset have = list.get(i);
                    if (!have.stock) { have.stock = true; changed = true; }
                    if (have.name.isEmpty() && !p.name.isEmpty()) { have.name = p.name; changed = true; }
                    continue;
                }
                if (removedStock.contains(p.key()) || list.size() >= MAX) continue;
                list.add(p);
                changed = true;
            }
            if (changed) save();
        }
        // The stock table always has 40 rows (empty slots are band / frequency 0): "0 of 40" means no stock favourites.
        Log.i(TAG, "stock favourites: " + stock.size() + " of " + rows + " rows" + (changed ? ", list updated" : ""));
        return changed;
    }

    /** The stock table's FM frequency, in whatever unit it was stored (0.1 MHz, 0.01 MHz, kHz), as 0.01 MHz. */
    static int fmUnits(int raw) {
        int v = raw;
        while (v > 20000) v /= 10;
        if (v < 2000) v *= 10;
        return v;
    }

    static int amKhz(int raw) {
        int v = raw;
        while (v > 2000) v /= 10;
        return v;
    }

    private int find(int kind, int value) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).kind == kind && list.get(i).value == value) return i;
        return -1;
    }

    private static Radio.Preset copy(Radio.Preset s) {
        Radio.Preset p = new Radio.Preset();
        p.kind = s.kind; p.value = s.value; p.name = s.name; p.stock = s.stock;
        return p;
    }

    private void load() {
        list.clear();
        removedStock.clear();
        try {
            JSONArray a = new JSONArray(prefs.getString("list", "[]"));
            for (int i = 0; i < a.length() && list.size() < MAX; i++) {
                JSONObject o = a.getJSONObject(i);
                Radio.Preset p = new Radio.Preset();
                p.kind = o.optInt("k", Radio.KIND_FM);
                p.value = o.optInt("v");
                p.name = o.optString("n", "");
                p.stock = o.optBoolean("s", false);
                if (p.value > 0 && find(p.kind, p.value) < 0) list.add(p);
            }
            JSONArray r = new JSONArray(prefs.getString("removedStock", "[]"));
            for (int i = 0; i < r.length(); i++) removedStock.add(r.getString(i));
        } catch (Throwable t) { Log.w(TAG, "favourites unreadable", t); }
    }

    private void save() {
        try {
            JSONArray a = new JSONArray();
            for (Radio.Preset p : list) {
                JSONObject o = new JSONObject();
                o.put("k", p.kind); o.put("v", p.value); o.put("n", p.name);
                if (p.stock) o.put("s", true);
                a.put(o);
            }
            JSONArray r = new JSONArray();
            for (String k : removedStock) r.put(k);
            prefs.edit().putString("list", a.toString()).putString("removedStock", r.toString()).apply();
        } catch (Throwable t) { Log.w(TAG, "favourites not saved", t); }
    }
}
