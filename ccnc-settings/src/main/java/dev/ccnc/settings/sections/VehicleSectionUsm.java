package dev.ccnc.settings.sections;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.ccnc.settings.api.Host;

/**
 * Stock Vehicle Settings (com.android.vehiclesettings) data for VehicleSection:
 *  - the item tree from the stock app's own VehicleSettingsProvider (the table its search uses; rows carry the
 *    stock wording per locale, keyid/parentid and spc; keyid ranges: <10000 group, 1xxxx radio group,
 *    2xxxx radio option, 3xxxx check box, 4xxxx level). EV3 rows it marks spc 1 (not on this car) are hidden while
 *    the table is live (see stockHides); otherwise the stock getters' answers decide.
 *  - values and changes through the stock app's exported VehicleSettingsSearchReceiver ("smart control"):
 *    SCONTROL_GET_REQ(type,keyID) -> SCONTROL_GET_RES(keyID,statusValue); SCONTROL_SET_REQ(type,keyID,statusValue).
 *    Check box: 0/1; radio group: keyID of the selected option; -1 unknown.
 *  - the stock left-menu feature checks (ui.uiUtils.checkFirstViewType) called through the stock class loader, by the
 *    obfuscated names of the build they were read from (CheckNames). The table is picked by firmware when known, else
 *    by which table's names all exist with the right shape in this car's stock app; with no such table the checks are
 *    skipped and the stock getters' answers decide.
 *  - SCONTROL_SET_RES "result": 0 done. Vehicle Settings: 3 refused, 5 not now, 7 car off. EV3: 1 failed / timed out,
 *    2 replaced by a newer request (ignored), 3 not supported. After a refused change the value is read back, and a
 *    short Notice shows if it still isn't what was asked (it used to flip back with no word).
 */
final class VehicleSectionUsm {
    static final String PKG = "com.android.vehiclesettings";
    private static final Uri URI = Uri.parse("content://com.android.vehiclesettings.provider.VehicleSettingsProvider/VehicleSettingsDB.db/VehicleSettings");
    private static final String GET_REQ = "com.mobis.intent.action.SCONTROL_GET_REQ";
    private static final String GET_RES = "com.mobis.intent.action.SCONTROL_GET_RES";
    private static final String SET_REQ = "com.mobis.intent.action.SCONTROL_SET_REQ";
    private static final String SET_RES = "com.mobis.intent.action.SCONTROL_SET_RES";
    static final int ROOT_MAJOR = 3313;
    static final String TAG = "ccncVeh";

    static final class Node {
        int key, parent, type, major, minor, spc;
        boolean supported;
        long id;
        String text, name;
        final List<Node> kids = new ArrayList<Node>();
    }

    private static VehicleSectionUsm one, ev;
    static synchronized VehicleSectionUsm get(Context c) {
        dev.ccnc.settings.api.Demo.init(c);
        if (one == null) one = new VehicleSectionUsm(c.getApplicationContext(), PKG, URI, ROOT_MAJOR);
        return one;
    }

    /**
     * The stock EV app (HKMC_TAppEV3) uses the same search table helper (com.hkmc.ssearch, type 16) and answers the
     * same smart-control broadcasts (ssearch.b: SCONTROL_SET_REQ type 16 -> its own HEVManager/USMManager writes).
     */
    static final String EV_PKG = "com.hkmc.daudio.app.ev3";
    private static final Uri EV_URI = Uri.parse("content://com.hkmc.daudio.app.ev3.ssearch.EvSettingsProvider/settingDB.db");
    static synchronized VehicleSectionUsm ev(Context c) {
        dev.ccnc.settings.api.Demo.init(c);
        if (ev == null) ev = new VehicleSectionUsm(c.getApplicationContext(), EV_PKG, EV_URI, -1);
        return ev;
    }

    final String pkg;
    private final Uri uri;
    private final int rootMajor;

    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<Integer, Integer> vals = new java.util.concurrent.ConcurrentHashMap<Integer, Integer>();
    private volatile long lastAnswer;
    private final Map<Integer, Long> asked = new java.util.concurrent.ConcurrentHashMap<Integer, Long>();
    private final Map<Integer, Integer> types = new java.util.concurrent.ConcurrentHashMap<Integer, Integer>();
    /** Level range the stock answer gave (minValue / maxValue), when it gives one. */
    private final Map<Integer, Integer> mins = new java.util.concurrent.ConcurrentHashMap<Integer, Integer>();
    private final Map<Integer, Integer> maxs = new java.util.concurrent.ConcurrentHashMap<Integer, Integer>();
    /** Changes ccNC asked for (key -> {time, asked value}): only their SET_RES can show a Notice. */
    private final Map<Integer, long[]> pending = new java.util.concurrent.ConcurrentHashMap<Integer, long[]>();
    /** Keys whose change came back refused: {time, asked value, result}; the Notice shows only if the re-read (within
     *  30 s) still differs. */
    private final Map<Integer, long[]> refusedWait = new java.util.concurrent.ConcurrentHashMap<Integer, long[]>();
    /** The stock wording per key, for the Notice. */
    private final Map<Integer, String> labels = new java.util.concurrent.ConcurrentHashMap<Integer, String>();
    /** keyIDs of this app's table: answers for other keys (the other stock app's) are ignored. */
    private final java.util.Set<Integer> known = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<Integer, Boolean>());
    private volatile Host host;
    private final Runnable refresh = new Runnable() {
        @Override public void run() { Host h = host; if (h != null) try { h.refresh(); } catch (Throwable ignored) { } }
    };

    private VehicleSectionUsm(Context app, String pkg, Uri uri, int rootMajor) {
        this.app = app;
        this.pkg = pkg;
        this.uri = uri;
        this.rootMajor = rootMajor;
        try {
            IntentFilter f = new IntentFilter(GET_RES);
            f.addAction(SET_RES);
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { onResult(i); }
            }, f, null, bg());
        } catch (Throwable ignored) { }
    }

    private final Map<Integer, Integer> cretaPending = new HashMap<Integer, Integer>(); // main thread only

    boolean direct(int key) {
        Integer t = types.get(key);
        int current = known(key);
        return SmartControl.writable(pkg, key) && t != null && t == 678 && (current == 0 || current == 1);
    }

    private void onResult(Intent i) {
        try {
            int key = i.getIntExtra("keyID", -1);
            if (key < 0 || !known.contains(key)) return; // not a key of this app's table
            // Vehicle Settings and EV3 both answer on these actions and their keyIDs can overlap: the "type" tells them apart.
            int t = i.getIntExtra("type", -1);
            Integer mine = types.get(key);
            if (t >= 0 && mine != null && mine != t) return;
            if (SET_RES.equals(i.getAction())) {
                int r = i.getIntExtra("result", 0);
                boolean superseded = rootMajor < 0 && r == 2;
                // EV3 answers 2 for a request a newer one replaced: keep the newer one's entry for its own answer
                long[] at = superseded ? pending.get(key) : pending.remove(key);
                Log.w(TAG, "set res " + key + " result " + r + (at == null ? " (not ours)" : ""));
                int[] w = writing.get(key);
                if (w != null && !superseded) w[0] = r;
                else if (at != null && !superseded && r != 0 && System.currentTimeMillis() - at[0] < 30000)
                    refusedWait.put(key, new long[] {System.currentTimeMillis(), at[1], r});
                asked.remove(key); ask(key); return;
            }
            if (!i.hasExtra("statusValue")) return;
            int v = i.getIntExtra("statusValue", -1);
            if (i.hasExtra("minValue")) mins.put(key, i.getIntExtra("minValue", 0));
            if (i.hasExtra("maxValue")) maxs.put(key, i.getIntExtra("maxValue", 0));
            Log.w(TAG, "res " + key + "=" + v + (i.hasExtra("maxValue") ? " (" + mins.get(key) + ".." + maxs.get(key) + ")" : ""));
            // a refused change that still landed (the stock app checks after 1-2 s; some take longer) says nothing
            long[] rw = refusedWait.remove(key);
            if (rw != null && System.currentTimeMillis() - rw[0] < 30000) {
                if (v != rw[1]) refused(key, (int) rw[2]); else Log.w(TAG, "set " + key + " landed after result " + rw[2]);
            }
            lastAnswer = android.os.SystemClock.elapsedRealtime();
            answeredAt.put(key, lastAnswer);
            Integer old = vals.put(key, v);
            if (old == null || old != v) { ui.removeCallbacks(refresh); ui.postDelayed(refresh, 150); }
        } catch (Throwable ignored) { }
    }

    void attach(Host h) { host = h; }

    /** The stock app said no to a change ccNC asked for: say so (the value is read back right after). */
    private void refused(int key, int result) {
        String what = labels.get(key);
        final String msg;
        if (rootMajor < 0 && result == 3) msg = (what != null ? what : "This setting") + " can't be changed on this car.";
        else if (rootMajor > 0 && result == 7) msg = "Turn the car on to change this setting.";
        else msg = "Couldn't change " + (what != null ? what : "this setting") + ".";
        Log.w(TAG, "refused " + key + " result " + result);
        ui.post(new Runnable() { @Override public void run() { dev.ccnc.common.Notice.warn(app, msg); } });
    }

    /** Level range from the stock answer; def when it gave none. */
    int min(int key, int def) { Integer v = mins.get(key); return v == null ? def : v; }
    int max(int key, int def) { Integer v = maxs.get(key); return v == null ? def : v; }
    boolean hasRange(int key) { return mins.containsKey(key) && maxs.containsKey(key) && maxs.get(key) > mins.get(key); }

    /** A value ccNC learned another way (e.g. the EV charge limits read from HEVManager); the page redraws. */
    void local(int key, int v) {
        Integer old = vals.put(key, v);
        if (old == null || old != v) { ui.removeCallbacks(refresh); ui.postDelayed(refresh, 150); }
    }

    /** Ask the stock app for a fresh value now (after a change made another way). */
    void reread(int key) { asked.remove(key); ask(key); }

    private static Handler bg() {
        android.os.HandlerThread t = new android.os.HandlerThread("ccncVeh");
        t.start();
        return new Handler(t.getLooper());
    }

    /** First open, off the UI thread: ask for the menus' values and wait for the answers (Section.prepare). */
    void prepare() {
        List<Node> ms = menus();
        long start = android.os.SystemClock.elapsedRealtime();
        prefetch(ms);
        if (!settled && !ms.isEmpty() && !dev.ccnc.settings.api.Demo.on()) awaitFirstAnswers(start);
        if (!ms.isEmpty() || dev.ccnc.settings.api.Demo.on()) settled = true;   // no table yet: wait again next open
    }

    /**
     * First open: wait (max 2.5 s) until the stock app has answered the prefetch and gone quiet for 300 ms. Only answers
     * after start count: one asked earlier by another screen (the Quick Control battery tile asks Battery Conditioning)
     * must not end the wait before the rest have come in.
     */
    private void awaitFirstAnswers(long start) {
        while (android.os.SystemClock.elapsedRealtime() - start < 2500) {
            long la = lastAnswer;
            if (la >= start && android.os.SystemClock.elapsedRealtime() - la > 300) break;
            try { Thread.sleep(50); } catch (InterruptedException e) { break; }
        }
        Log.w(TAG, "answers: " + vals.size() + " after " + (android.os.SystemClock.elapsedRealtime() - start) + " ms");
    }

    /** Set once prepare() has waited for the first full round of answers. */
    private volatile boolean settled;

    /** The page can be built: the first full round of answers is in (Section.ready). */
    boolean settled() { return settled; }

    boolean anyAnswer() { return !vals.isEmpty(); }

    /** Last value the stock app reported for keyID, -1 if none yet; asks for a fresh one. */
    int value(int key) { ask(key); Integer v = vals.get(key); return v == null ? -1 : v; }

    private void ask(int key) {
        if (dev.ccnc.settings.api.Demo.on()) return; // emulator demo: values are seeded with the demo tree
        Long t = asked.get(key);
        long now = System.currentTimeMillis();
        if (t != null && now - t < 10000) return;
        asked.put(key, now);
        try {
            Integer type = types.get(key);
            app.sendBroadcast(new Intent(GET_REQ).setPackage(pkg).putExtra("type", type == null ? 0 : type).putExtra("keyID", key));
        } catch (Throwable ignored) { }
    }

    /** Not tested on car. */
    void set(final int key, final int status) {
        if (dev.ccnc.settings.api.Demo.on()) {
            // emulator demo: Smart Regeneration is refused when turned on, as a car that can't hold it answers
            if (rootMajor < 0 && key == 30006 && status == 1) { refused(key, 3); local(key, 0); return; }
            vals.put(key, status);
            return;
        }
        if (!SmartControl.writable(pkg, key)) { Log.w(TAG, "not sent: " + pkg + " key " + key + " (not a SmartControl item)"); return; }
        try {
            Integer type = types.get(key);
            boolean creta = dev.ccnc.common.Creta.is();
            if (creta && (!direct(key) || (status != 0 && status != 1) || cretaPending.containsKey(key) || known(key) == status)) return;
            // Creta keeps a two-second lock through SET_RES and confirms by readback.
            if (!creta) {
                pending.put(key, new long[] {System.currentTimeMillis(), status});
                refusedWait.remove(key);
            }
            Log.w(TAG, "set " + key + "=" + status + " (" + pkg + ")");
            app.sendBroadcast(new Intent(SET_REQ).setPackage(pkg).putExtra("type", type == null ? 0 : type)
                    .putExtra("keyID", key).putExtra("statusValue", status));
            if (!creta) { vals.put(key, status); return; }
            // Never seed the cache with a requested value. Poll the stock receiver even without SET_RES.
            cretaPending.put(key, status);
            for (int delay : new int[]{250, 1000}) ui.postDelayed(new Runnable() {
                @Override public void run() { asked.remove(key); ask(key); }
            }, delay);
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    cretaPending.remove(key);
                    if (known(key) != status) dev.ccnc.common.Notice.warn(app, "Change not confirmed. Check Vehicle Settings.");
                    refresh.run();
                }
            }, 2000);
        } catch (Throwable e) { Log.w(TAG, "Unable to change vehicle setting " + key, e); }
    }

    // ---- for a routine (AutoSettings): waits for the stock app's own word ----

    static final int NO_ANSWER = -2;
    /** Keys write() waits for: {SET_RES result}, NO_ANSWER until it comes. A refusal is then the routine's to report. */
    private final Map<Integer, int[]> writing = new java.util.concurrent.ConcurrentHashMap<Integer, int[]>();
    /** When each key's value last came from the stock app (elapsedRealtime). */
    private final Map<Integer, Long> answeredAt = new java.util.concurrent.ConcurrentHashMap<Integer, Long>();

    /** The value the stock app gives now, waiting up to {@code ms}; NO_ANSWER if it doesn't. Not on the UI thread. */
    int fresh(int key, long ms) {
        if (dev.ccnc.settings.api.Demo.on()) return known(key);
        long from = android.os.SystemClock.elapsedRealtime();
        reread(key);
        while (android.os.SystemClock.elapsedRealtime() - from < ms) {
            Long at = answeredAt.get(key);
            if (at != null && at >= from) return known(key);
            android.os.SystemClock.sleep(50);
        }
        return NO_ANSWER;
    }

    /** Changes a setting and waits up to {@code ms} for the answer: 0 done, NO_ANSWER, else SET_RES's result. */
    int write(int key, int status, long ms) {
        if (dev.ccnc.settings.api.Demo.on()) { set(key, status); return known(key) == status ? 0 : 3; }
        int[] w = {NO_ANSWER};
        writing.put(key, w);
        try {
            long from = android.os.SystemClock.elapsedRealtime();
            set(key, status);
            while (w[0] == NO_ANSWER && android.os.SystemClock.elapsedRealtime() - from < ms) android.os.SystemClock.sleep(50);
            if (w[0] == 0) return 0;
            // a refused change can still land a second or two later: what the car has then decides
            android.os.SystemClock.sleep(1000);
            return fresh(key, 1000) == status ? 0 : w[0];
        } finally { writing.remove(key); }
    }

    // ---- item tree (stock provider) ----

    private List<Node> menus;
    private long menusAt;

    /** Top-level stock menus (major 3313) with their trees; empty when the provider isn't there. */
    synchronized List<Node> menus() {
        if (dev.ccnc.settings.api.Demo.on()) { // emulator demo: the invented tree instead of the stock provider's table
            if (menus == null) {
                Map<Integer, Integer> seed = new HashMap<Integer, Integer>();
                menus = DemoData.menus(rootMajor < 0, seed);
                vals.putAll(seed);
                for (Node m : menus) label(m);
            }
            return menus;
        }
        if (menus != null && System.currentTimeMillis() - menusAt < 10000) return menus;
        List<Node> out = new ArrayList<Node>();
        Map<Integer, Node> byKey = new HashMap<Integer, Node>();
        List<Node> all = new ArrayList<Node>();
        Cursor c = null;
        boolean anyShown = false;
        try {
            c = app.getContentResolver().query(uri, null, null, null, "_id");
            // The ssearch table (com.hkmc.ssearch.DataBaseHelperBase) numbers its rows "no", not "_id": a provider
            // that passes the sort straight to SQLite (the EV3 app's EvSettingsProvider) fails on "_id" and answers
            // null, which read as "no EV settings". Its natural order is the same row order.
            if (c == null) c = app.getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                Locale l = Locale.getDefault();
                int txt = c.getColumnIndex(l.getLanguage() + "_" + l.getCountry());
                if (txt < 0 || "ko".equals(l.getLanguage()) && !"KR".equals(l.getCountry())) txt = c.getColumnIndex("en_US");
                int en = c.getColumnIndex("en_US");
                int ck = c.getColumnIndex("keyid"), cp = c.getColumnIndex("parentid"), ct = c.getColumnIndex("type"),
                    cma = c.getColumnIndex("major"), cmi = c.getColumnIndex("minor"), cs = c.getColumnIndex("spc"), cl = c.getColumnIndex("lid");
                while (c.moveToNext()) {
                    Node n = new Node();
                    n.id = c.getPosition(); n.key = c.getInt(ck); n.parent = c.getInt(cp); n.type = c.getInt(ct);
                    n.major = c.getInt(cma); n.minor = c.getInt(cmi); n.spc = cs < 0 ? 0 : c.getInt(cs);
                    n.supported = cs >= 0 && !c.isNull(cs) && n.spc == 0;
                    n.text = txt >= 0 ? c.getString(txt) : null;
                    if ((n.text == null || n.text.length() == 0) && en >= 0) n.text = c.getString(en);
                    n.name = cl >= 0 ? c.getString(cl) : null;
                    if (n.text == null || n.text.trim().length() == 0) continue;
                    n.text = n.text.trim();
                    if (n.spc == 0) anyShown = true;
                    all.add(n);
                }
            }
        } catch (Throwable t) { Log.w(TAG, "item table: " + t);
        } finally { if (c != null) try { c.close(); } catch (Throwable ignored) { } }
        // menus: major 3313 rows that are real menus (key 1 = root, key 0 = Reset/title rows, 2xxxx = options)
        Map<Integer, Node> menuByKey = new HashMap<Integer, Node>();
        if (rootMajor > 0) {
            for (Node n : all)
                if (n.major == rootMajor && n.key > 1 && n.key < 20000) { out.add(n); if (!menuByKey.containsKey(n.key)) menuByKey.put(n.key, n); }
        } else {
            // No fixed root (EV): top-level groups are the menus; loose top-level settings go in a first, untitled one.
            Map<Integer, Node> first = new HashMap<Integer, Node>();
            for (Node n : all) if (n.key > 1 && !first.containsKey(n.key)) first.put(n.key, n);
            Node loose = new Node();
            loose.key = 0; loose.id = -1;
            for (Node n : all) {
                if (first.get(n.key) != n) continue;
                boolean top = n.parent <= 1 || n.parent == n.key || !first.containsKey(n.parent);
                if (!top) continue;
                if (n.key < 10000) { out.add(n); menuByKey.put(n.key, n); }
                else if (n.key < 20000 || n.key >= 30000) loose.kids.add(n);
            }
            if (!loose.kids.isEmpty()) { out.add(0, loose); }
        }
        // items: first row per key wins (later rows with the same key are the same setting under another trim's label)
        for (Node n : all) {
            if (out.contains(n) || n.key <= 1) continue;
            if (byKey.containsKey(n.key) || menuByKey.containsKey(n.key) && n.key < 10000) continue;
            byKey.put(n.key, n);
            types.put(n.key, n.type);
        }
        for (Node n : byKey.values()) {
            Node p = n.parent == n.key ? null : byKey.get(n.parent);
            if (p == null) p = menuByKey.get(n.parent);
            if (p != null && p != n) p.kids.add(n);
        }
        for (Node m : out) types.put(m.key, m.type);
        for (Node n : all) if (n.key > 1 && !labels.containsKey(n.key)) labels.put(n.key, n.text);
        // EV3 keeps its search table's spc up to date with what this car reports (ssearch: e.g. Smart Regeneration is
        // spc 1 when the car has no SMART_REGENERATION signal or uses the regen-level map instead). With the car off it
        // marks every row 2, so the column is only used once a row is shown (0): then rows it marks 1 are left out.
        spcLive = rootMajor < 0 && anyShown;
        if (spcLive) {
            java.util.Set<Integer> h = new java.util.TreeSet<Integer>();
            for (Node n : all) if (stockHides(n)) h.add(n.key);
            if (!h.isEmpty()) Log.w(TAG, "EV3 marks not on this car: " + h);
        }
        if (rootMajor < 0) for (Node n : all) if (!types.containsKey(n.key)) types.put(n.key, n.type);
        known.clear();
        known.addAll(types.keySet());
        sortKids(out);
        Log.w(TAG, "items " + byKey.size() + " menus " + out.size() + " (" + pkg + ")");
        menus = out;
        menusAt = System.currentTimeMillis();
        return out;
    }

    private void label(Node n) {
        if (n.key > 1 && n.text != null) labels.put(n.key, n.text);
        for (Node k : n.kids) label(k);
    }

    /** Value the stock app reported (no new request); -2 = no answer yet. */
    int known(int key) { Integer v = vals.get(key); return v == null ? -2 : v; }

    /** Leaf (check/radio group/level) the stock getter answers with a real value on this car. */
    boolean leafOk(Node n) { return known(n.key) >= 0; }

    /** Keep table order (_id) for children: byKey iteration is unordered. */
    private void sortKids(List<Node> ms) {
        for (Node m : ms) sortRec(m);
    }
    private void sortRec(Node n) {
        java.util.Collections.sort(n.kids, new java.util.Comparator<Node>() {
            @Override public int compare(Node a, Node b) { return a.id < b.id ? -1 : a.id > b.id ? 1 : 0; }
        });
        for (Node k : n.kids) sortRec(k);
    }

    /** Children this car has: leaves the stock getter answers (-1 = not supported), groups holding one. */
    List<Node> visible(Node n) {
        List<Node> l = new ArrayList<Node>();
        for (Node k : n.kids) if (has(k)) l.add(k);
        return l;
    }

    /** EV only: the stock table's spc column is current (see menus()). */
    private volatile boolean spcLive;

    /** EV3 says this setting isn't on this car (search table spc 1, while the table is current). */
    boolean stockHides(Node k) { return spcLive && k.spc == 1 && k.key >= 10000 && (k.key < 20000 || k.key >= 30000); }

    private boolean has(Node k) {
        if (stockHides(k)) return false;
        if (k.key >= 20000 && k.key < 30000) return true; // radio option: shown with its group
        if (k.key >= 10000) return leafOk(k) || rootMajor > 0 && !nested(k).isEmpty();
        for (Node c : k.kids) if (has(c)) return true;
        return k.kids.isEmpty() && false;
    }

    /**
     * What the stock table lists under a radio group beside its options, as far as this car has it: e.g. Parking Safety's
     * Surround View Monitor Auto On, Blind-Spot Safety's Safe Exit Warning. Stock shows them on the group's own page.
     */
    List<Node> nested(Node group) {
        List<Node> l = new ArrayList<Node>();
        if (group.key < 10000 || group.key >= 20000) return l;
        for (Node k : group.kids) {
            if (k.key >= 20000 && k.key < 30000 || k.key == CustomAmbient.CUSTOM || k.key == CustomAmbient.CUSTOM_HMC) continue;   // the custom colour has its own row
            if (has(k)) l.add(k);
        }
        return l;
    }

    /** Ask the stock app for every leaf value (once per 10 s); pages redraw as answers arrive. */
    void prefetch(List<Node> ms) {
        for (Node m : ms) prefetch(m);
    }
    private void prefetch(Node n) {
        if ((n.key >= 10000 && n.key < 20000) || (n.key >= 30000 && n.key < 50000)) ask(n.key);
        for (Node c : n.kids) prefetch(c);
    }

    // ---- stock feature checks ----

    private ClassLoader cl;
    private Context stockCtx;
    private final Map<String, Boolean> checks = new HashMap<String, Boolean>();
    private long checksAt;

    private ClassLoader loader() {
        if (cl != null) return cl;
        try {
            stockCtx = app.createPackageContext(PKG, Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            cl = stockCtx.getClassLoader();
            Class<?> u = cl.loadClass(PKG + ".util.Utils");
            Field f = u.getDeclaredField("mContext");
            f.setAccessible(true);
            if (f.get(null) == null) f.set(null, stockCtx);
        } catch (Throwable t) { cl = null; }
        return cl;
    }

    /** Static boolean check of the stock app (cls under com.android.vehiclesettings.util); null if it can't run. */
    private Boolean call(String cls, String m, boolean withCtx) {
        String id = cls + "." + m;
        if (System.currentTimeMillis() - checksAt > 10000) { checks.clear(); checksAt = System.currentTimeMillis(); }
        if (checks.containsKey(id)) return checks.get(id);
        Boolean r = null;
        try {
            ClassLoader l = loader();
            if (l != null) {
                Class<?> c = l.loadClass(PKG + ".util." + cls);
                Object v;
                if (withCtx) { Method mm = c.getMethod(m, Context.class, boolean.class); v = mm.invoke(null, stockCtx, false); }
                else v = c.getMethod(m).invoke(null);
                r = (Boolean) v;
            }
        } catch (Throwable t) { r = null; Log.w(TAG, "stock check " + id + " failed: " + t); }
        Log.w(TAG, "check " + id + " = " + r);
        checks.put(id, r);
        return r;
    }

    private static Boolean or(Boolean a, Boolean b) {
        if (Boolean.TRUE.equals(a) || Boolean.TRUE.equals(b)) return Boolean.TRUE;
        return a == null || b == null ? null : Boolean.FALSE;
    }

    /**
     * The stock left-menu checks (ui.uiUtils.checkFirstViewType) by the obfuscated names of one stock build:
     * {DA, DM, ECO, ASD, HUD, Cluster, Climate factory/check, Seat, Light, Door, DKey a, DKey b, Conv}. ECO is
     * EcoUtils.c(Context, boolean) and DA Utils.isSupportDriverAssistance() on both. The same short names exist on
     * other builds with other meanings (on the Kia V016 build Utils.tm is the Door check and Utils.Qb Blind-Spot
     * Safety), so a table is used only on a firmware it was read from, or when it is the one table whose names all
     * exist in this car's stock app as static boolean checks (see fits).
     */
    static final class CheckNames {
        /** ro.build.product2 prefixes (car code + version) the names were read from; empty = matched by shape only. */
        String[] builds = new String[0];
        final String label, dm, asd, hud, cluster, climateFactory, climateCheck, seat, light, door, dkeyA, dkeyB, conv;
        CheckNames(String label, String dm, String asd, String hud, String cluster, String climateFactory, String climateCheck,
                   String seat, String light, String door, String dkeyA, String dkeyB, String conv) {
            this.label = label; this.dm = dm; this.asd = asd; this.hud = hud; this.cluster = cluster;
            this.climateFactory = climateFactory; this.climateCheck = climateCheck; this.seat = seat; this.light = light;
            this.door = door; this.dkeyA = dkeyA; this.dkeyB = dkeyB; this.conv = conv;
        }
    }

    /** The owner's Hyundai builds (Ioniq 6 CEEV): the names ccNC has always used. */
    static final CheckNames HYUNDAI = new CheckNames("hyundai", "OY", "Py", "qc", "tl", "A", "vf", "Pk", "tj", "Cd", "Qb", "Qc", "tm");
    /** Kia CVEV V016.010.260903 (EV6 US), read from its HKMC_VehicleSetting ui/aw. */
    static final CheckNames KIA_V016 = new CheckNames("kia-v016", "Pb", "PB", "qe", "tn", "B", "vh", "Pn", "tl", "Ch", "Qe", "Qf", "to");
    static {
        HYUNDAI.builds = new String[] {"CEEV."}; // the owner's Ioniq 6, where these names were read
        KIA_V016.builds = new String[] {"CVEV.USA.S5W_M.V016.010.260903"};
    }
    /** Every known table: add one per stock build read (its builds, or none to match by shape). */
    static final CheckNames[] TABLES = {HYUNDAI, KIA_V016};

    private CheckNames names;
    private boolean namesChosen;

    /**
     * The name table for this car's stock build, the same way on every brand: a table read from this firmware, else
     * the one table whose names all fit this car's stock app; null = skip the checks (no table, or more than one, fits).
     */
    synchronized CheckNames names() {
        // SU2IEV 260902 ui.aw.bs has the same twelve method names as CVEV V016.
        if (dev.ccnc.common.Creta.is()) return KIA_V016;
        if (namesChosen) return names;
        String fw = dev.ccnc.settings.api.Car.prop("ro.build.product2");
        CheckNames byFw = null;
        for (CheckNames t : TABLES) for (String b : t.builds) if (fw.startsWith(b)) byFw = t;
        if (byFw != null) { names = byFw; namesChosen = true; Log.w(TAG, "menu checks: " + names.label + " (firmware " + fw + ")"); return names; }
        ClassLoader l = loader();
        if (l == null) return null; // try again next time: the stock app isn't readable yet
        CheckNames only = null;
        int fitting = 0;
        StringBuilder why = new StringBuilder();
        for (CheckNames t : TABLES) {
            String miss = fits(l, t);
            if (miss == null) { only = t; fitting++; }
            why.append(' ').append(t.label).append(miss == null ? " fits" : " misses " + miss).append(';');
        }
        names = fitting == 1 ? only : null;
        namesChosen = true;
        Log.w(TAG, "menu checks: " + (names == null ? "skipped" : names.label) + " (firmware " + fw + ":" + why + ")");
        return names;
    }

    /** null when every name of the table is a static boolean check in this stock app; else the first one that isn't. */
    private static String fits(ClassLoader cl, CheckNames t) {
        String[][] utils = {{"Utils", t.dm}, {"Utils", t.asd}, {"HeadUpUtils", t.hud}, {"ClusterUtils", t.cluster},
                {"Utils", t.seat}, {"Utils", t.light}, {"DoorTrunkUtils", t.door}, {"Utils", t.dkeyA}, {"Utils", t.dkeyB},
                {"Utils", t.conv}};
        for (String[] u : utils) if (!staticCheck(cl, u[0], u[1])) return u[0] + "." + u[1];
        try {
            Class<?> c = cl.loadClass(PKG + ".util.o");
            Method f = c.getMethod(t.climateFactory, Context.class);
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers())) return "o." + t.climateFactory;
            Method m = f.getReturnType().getMethod(t.climateCheck);
            if (m.getReturnType() != boolean.class && m.getReturnType() != Boolean.class) return "o." + t.climateCheck;
        } catch (Throwable e) { return "o." + t.climateFactory + "/" + t.climateCheck; }
        return null;
    }

    private static boolean staticCheck(ClassLoader cl, String cls, String name) {
        try {
            Method m = cl.loadClass(PKG + ".util." + cls).getMethod(name);
            return java.lang.reflect.Modifier.isStatic(m.getModifiers())
                    && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class);
        } catch (Throwable e) { return false; }
    }

    /** The stock left-menu check for a menu (by its minor id); null when it can't be evaluated. */
    Boolean menuSupported(int minor) {
        if (dev.ccnc.settings.api.Demo.on()) return null; // demo: a menu shows when it has items
        CheckNames n = names();
        // with no table, only the check whose name isn't obfuscated still runs
        if (n == null) return minor == 3315 ? call("Utils", "isSupportDriverAssistance", false) : null;
        switch (minor) {
            // a missing name logs and returns null (the stock getters' answers then decide)
            case 3315: return call("Utils", "isSupportDriverAssistance", false);
            case 3316: return call("Utils", n.dm, false);
            case 3318: return call("EcoUtils", "c", true);
            case 3326: return call("Utils", n.asd, false);
            case 3314: return call("HeadUpUtils", n.hud, false);
            case 3321: return call("ClusterUtils", n.cluster, false);
            case 3317: return climate(n);
            case 3323: return call("Utils", n.seat, false);
            case 3319: return call("Utils", n.light, false);
            case 3320: return call("DoorTrunkUtils", n.door, false);
            case 3324: return or(call("Utils", n.dkeyA, false), call("Utils", n.dkeyB, false));
            case 3322: return call("Utils", n.conv, false);
            default: return null;
        }
    }

    /** util.o.<factory>(ctx).<check>() */
    private Boolean climate(CheckNames n) {
        try {
            ClassLoader l = loader();
            if (l == null) return null;
            Class<?> c = l.loadClass(PKG + ".util.o");
            Method f = c.getMethod(n.climateFactory, Context.class);
            Object o = f.invoke(null, stockCtx);
            return (Boolean) f.getReturnType().getMethod(n.climateCheck).invoke(o); // as fits() tests it
        } catch (Throwable t) { Log.w(TAG, "stock check util.o." + n.climateFactory + "/" + n.climateCheck + " missing: " + t); return null; }
    }
}
