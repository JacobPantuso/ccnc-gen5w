package dev.ccnc.common;

import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Other apps' widgets (Home, Quick Control) and routine steps, conditions and triggers (Automation): the ccNC side.
 * The app's side is ccnc-sdk's CcncExtension; docs/EXTENSIONS.md describes both.
 *
 * An app offers them through one exported content provider with the intent filter {@link #ACTION}. ccNC asks it with
 * ContentProvider.call: what there is (LIST), a widget's contents (WIDGET), a tap (TAP), a step (RUN), a condition
 * (CHECK). The answers are plain Bundles; ccNC draws everything itself, so nothing of the app's runs in ccNC.
 *
 * The other app may be slow, broken or gone, and must not take ccNC with it:
 *  - unstable provider clients only: with a stable one (ContentResolver.call) Android kills the caller when the
 *    provider's process dies;
 *  - every call runs on that app's own thread with a time limit, never on the UI thread; a call that was given up
 *    before it began isn't made later;
 *  - texts are cleaned and cut, pictures scaled down, ids checked, counts limited.
 */
public final class Extensions {
    private Extensions() {}

    static final String TAG = "ccncExt";
    public static final String ACTION = "dev.ccnc.action.EXTENSION";
    /** The version of the contract this ccNC speaks, sent with every call as "api". */
    public static final int API = 1;
    /** Optional surface protocol, independent of the existing v1 calls. */
    public static final int SURFACE_API = 2;
    public static final String SURFACE_ATTACH = "ccnc.surface.attach", SURFACE_DETACH = "ccnc.surface.detach";
    public static final String SURFACE_TOKEN = "dev.ccnc.surface";
    public static final int MAX_SPAN = 4;
    public static final String LIST = "ccnc.list", WIDGET = "ccnc.widget", TAP = "ccnc.tap", RUN = "ccnc.run", CHECK = "ccnc.check";
    public static final String T_WIDGET = "widget", T_ACTION = "action", T_CONDITION = "condition", T_TRIGGER = "trigger";
    /** An action's value: a switch, one of a list, a number, or none (as Automation's car settings). */
    public static final int SWITCH = 0, OPTIONS = 1, LEVEL = 2, NONE = 3;

    private static final int MAX_ITEMS = 40, MAX_OPTIONS = 20, MAX_ICON = 192;
    private static final long LIST_MS = 8000;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.-]{1,40}"), PKG = Pattern.compile("[A-Za-z0-9_.]{1,150}");

    // ---- keys: "ext/<package>/<id>", kept in layouts and routines ----

    private static final String PRE = "ext/";

    public static String key(String pkg, String id) { return PRE + pkg + "/" + id; }

    /** {package, id}, or null when this isn't an extension's key. */
    public static String[] parse(String key) {
        if (key == null || !key.startsWith(PRE)) return null;
        int s = key.indexOf('/', PRE.length());
        if (s < 0) return null;
        String pkg = key.substring(PRE.length(), s), id = key.substring(s + 1);
        return PKG.matcher(pkg).matches() && ID.matcher(id).matches() ? new String[]{pkg, id} : null;
    }

    public static boolean is(String key) { return parse(key) != null; }

    /** One thing an app offers. */
    public static final class Item {
        public String pkg = "", app = "", type = "", id = "", label = "";
        /** A condition's opposite ("Garage Is Closed"). */
        public String not = "";
        /** Widgets: where it can go. */
        public boolean home = true, quick = true;
        public boolean live;
        public int minSpan = 1, preferredSpan = 1;
        /** Actions: the value ({@link #SWITCH}...). */
        public int kind = NONE, min, max, step = 1, start;
        public String unit = "";
        public int[] values = {};
        public String[] names = {};

        public String key() { return Extensions.key(pkg, id); }

        JSONObject json() throws JSONException {
            JSONArray v = new JSONArray(), n = new JSONArray();
            for (int i = 0; i < values.length; i++) { v.put(values[i]); n.put(names[i]); }
            return new JSONObject().put("type", type).put("id", id).put("label", label).put("not", not).put("home", home).put("quick", quick)
                    .put("live", live).put("min_span", minSpan).put("preferred_span", preferredSpan)
                    .put("kind", kind).put("min", min).put("max", max).put("step", step).put("start", start).put("unit", unit)
                    .put("values", v).put("names", n);
        }

        static Item of(JSONObject o) {
            Item x = new Item();
            x.type = o.optString("type"); x.id = o.optString("id"); x.label = o.optString("label"); x.not = o.optString("not");
            x.home = o.optBoolean("home", true); x.quick = o.optBoolean("quick", true);
            x.live = o.optBoolean("live"); x.minSpan = o.optInt("min_span", 1); x.preferredSpan = o.optInt("preferred_span", 1);
            x.kind = o.optInt("kind", NONE); x.min = o.optInt("min"); x.max = o.optInt("max"); x.step = o.optInt("step", 1);
            x.start = o.optInt("start"); x.unit = o.optString("unit");
            JSONArray v = o.optJSONArray("values"), n = o.optJSONArray("names");
            int c = v == null || n == null ? 0 : Math.min(v.length(), n.length());
            x.values = new int[c]; x.names = new String[c];
            for (int i = 0; i < c; i++) { x.values[i] = v.optInt(i); x.names[i] = n.optString(i); }
            return x;
        }

        /** From the app's answer; null when it isn't usable. */
        static Item of(Bundle b) {
            Item x = new Item();
            x.type = clean(b.getString("type"), 20); x.id = clean(b.getString("id"), 60); x.label = clean(b.getString("label"), 34);
            x.not = clean(b.getString("not"), 34);
            x.home = b.getBoolean("home", true); x.quick = b.getBoolean("quick", true);
            x.live = b.getBoolean("live"); x.minSpan = b.getInt("min_span", 1); x.preferredSpan = b.getInt("preferred_span", 1);
            x.kind = b.getInt("kind", NONE);
            x.min = b.getInt("min"); x.max = b.getInt("max"); x.step = b.getInt("step", 1); x.start = b.getInt("start");
            x.unit = clean(b.getString("unit"), 8);
            int[] v = b.getIntArray("values");
            String[] n = b.getStringArray("names");
            int c = v == null || n == null ? 0 : Math.min(MAX_OPTIONS, Math.min(v.length, n.length));
            x.values = new int[c]; x.names = new String[c];
            for (int i = 0; i < c; i++) { x.values[i] = v[i]; x.names[i] = clean(n[i], 34); }
            return x.good() ? x : null;
        }

        /** Whether it can be shown and used; puts a number's limits in order. */
        boolean good() {
            if (!ID.matcher(id).matches() || label.isEmpty()) return false;
            if (type.equals(T_CONDITION)) { if (not.isEmpty()) not = "Not " + label; return true; }
            if (type.equals(T_WIDGET)) {
                minSpan = Math.max(1, Math.min(MAX_SPAN, minSpan));
                preferredSpan = Math.max(minSpan, Math.min(MAX_SPAN, preferredSpan));
                if (live) quick = false; // no surface host in Quick Control
                return true;
            }
            if (!type.equals(T_ACTION)) return type.equals(T_TRIGGER);
            if (kind == OPTIONS) { for (String s : names) if (s.isEmpty()) return false; return names.length > 0; }
            if (kind == LEVEL) {
                min = Math.max(-100000, min); max = Math.min(100000, max); step = Math.max(1, step);
                if (min >= max) return false;
                start = Math.max(min, Math.min(max, start));
                return true;
            }
            return kind == SWITCH || kind == NONE;
        }
    }

    /** What a widget shows now. */
    public static final class State {
        public String value = "", line1 = "", line2 = "";
        public Bitmap icon;
        /** 0 to 100, or -1 for no bar. */
        public int progress = -1;
        /** Highlighted: something is on. */
        public boolean on;
        /** A tap goes to the app (TAP) instead of opening it. */
        public boolean tap;
        /** Up to three buttons (Quick Control, Medium). */
        public String[] buttonIds = {}, buttons = {};
        public boolean[] buttonOn = {};

        static State of(Bundle b) {
            State s = new State();
            s.value = clean(b.getString("value"), 24); s.line1 = clean(b.getString("line1"), 40); s.line2 = clean(b.getString("line2"), 40);
            s.progress = b.containsKey("progress") ? Math.max(-1, Math.min(100, b.getInt("progress", -1))) : -1;
            s.on = b.getBoolean("on"); s.tap = b.getBoolean("tap");
            Object p = b.get("icon");
            if (p instanceof Bitmap) s.icon = small((Bitmap) p);
            String[] ids = b.getStringArray("button_ids"), names = b.getStringArray("buttons");
            boolean[] on = b.getBooleanArray("button_on");
            int c = ids == null || names == null ? 0 : Math.min(3, Math.min(ids.length, names.length));
            for (int i = 0; i < c; i++) if (ids[i] == null || !ID.matcher(ids[i]).matches() || clean(names[i], 16).isEmpty()) c = i;
            s.buttonIds = new String[c]; s.buttons = new String[c]; s.buttonOn = new boolean[c];
            for (int i = 0; i < c; i++) {
                s.buttonIds[i] = ids[i]; s.buttons[i] = clean(names[i], 16);
                s.buttonOn[i] = on != null && i < on.length && on[i];
            }
            return s;
        }
    }

    /** One line, without control characters, at most {@code max} characters. */
    static String clean(String s, int max) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < max; i++) {
            char c = s.charAt(i);
            if (Character.isISOControl(c) || c == '\u2028' || c == '\u2029') c = ' ';
            if (c >= '\u202a' && c <= '\u202e' || c >= '\u2066' && c <= '\u2069') continue;   // text direction overrides
            if (c == ' ' && (b.length() == 0 || b.charAt(b.length() - 1) == ' ')) continue;
            b.append(c);
        }
        if (b.length() > 0 && Character.isHighSurrogate(b.charAt(b.length() - 1))) b.setLength(b.length() - 1);
        return b.toString().trim();
    }

    private static Bitmap small(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0) return null;
        float s = Math.min(1f, MAX_ICON / (float) Math.max(w, h));
        return s == 1f ? b : Bitmap.createScaledBitmap(b, Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
    }

    // ---- the apps ----

    /** Package to authority of every installed app with an extension (one per app). Any thread. */
    private static Map<String, ProviderInfo> providers(Context c) {
        Map<String, ProviderInfo> out = new java.util.LinkedHashMap<String, ProviderInfo>();
        try {
            for (ResolveInfo r : c.getPackageManager().queryIntentContentProviders(new Intent(ACTION), 0)) {
                ProviderInfo p = r.providerInfo;
                if (p == null || !p.exported || p.authority == null || p.readPermission != null || p.writePermission != null) continue;
                if (PKG.matcher(p.packageName).matches() && !out.containsKey(p.packageName)) out.put(p.packageName, p);
            }
        } catch (Throwable t) { Log.w(TAG, "providers", t); }
        return out;
    }

    private static String authority(Context c, String pkg) {
        ProviderInfo p = providers(c).get(pkg);
        return p == null ? null : p.authority.split(";")[0];
    }

    /** What the app announces when a widget changed: ContentResolver.notifyChange on this address. Null: no such app. */
    public static Uri widgetUri(Context c, String key) {
        String[] k = parse(key);
        String a = k == null ? null : authority(c, k[0]);
        return a == null ? null : new Uri.Builder().scheme("content").authority(a).appendPath("widget").appendPath(k[1]).build();
    }

    public static boolean installed(Context c, String key) {
        String[] k = parse(key);
        if (k == null) return false;
        try { c.getPackageManager().getPackageInfo(k[0], 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; }
        catch (Throwable t) { return true; }   // can't tell: keep it
    }

    // ---- calls ----

    private static final Map<String, ThreadPoolExecutor> threads = new HashMap<String, ThreadPoolExecutor>();

    /** That app's own thread (it ends after 30 s without work). */
    static synchronized ThreadPoolExecutor thread(final String pkg) {
        ThreadPoolExecutor t = threads.get(pkg);
        if (t == null) {
            t = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(), new ThreadFactory() {
                @Override public Thread newThread(Runnable r) { Thread x = new Thread(r, "ccncExt " + pkg); x.setDaemon(true); return x; }
            });
            t.allowCoreThreadTimeOut(true);
            threads.put(pkg, t);
        }
        return t;
    }

    /**
     * Runs {@code work} on {@code pkg}'s thread and waits up to {@code ms}: null when it failed or took too long. Work
     * given up while it was still waiting for its turn is not done later.
     */
    static <T> T limited(String pkg, Callable<T> work, long ms) {
        ThreadPoolExecutor t = thread(pkg);
        Future<T> f = t.submit(work);
        try { return f.get(ms, TimeUnit.MILLISECONDS); }
        catch (InterruptedException e) { f.cancel(false); Thread.currentThread().interrupt(); }
        catch (java.util.concurrent.TimeoutException e) { f.cancel(false); Log.w(TAG, pkg + ": no answer in " + ms + " ms"); }
        catch (Throwable e) { Log.w(TAG, pkg, e); }
        t.purge();
        return null;
    }

    /** Asks the app and waits for its answer; null when it isn't there, failed or took longer than {@code ms}. Never on the UI thread. */
    public static Bundle call(Context c, final String pkg, final String method, final String arg, final Bundle extras, long ms) {
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        return limited(pkg, new Callable<Bundle>() { @Override public Bundle call() {
            String authority = authority(app, pkg);
            if (authority == null) return null;
            ContentProviderClient p = null;
            try {
                p = app.getContentResolver().acquireUnstableContentProviderClient(authority);
                if (p == null) return null;
                Bundle in = extras == null ? new Bundle() : new Bundle(extras);
                in.putInt("api", SURFACE_ATTACH.equals(method) || SURFACE_DETACH.equals(method) ? SURFACE_API : API);
                Bundle b = p.call(method, arg, in);
                if (b != null) { b.setClassLoader(Bundle.class.getClassLoader()); b.isEmpty(); }   // read here, where a bad one is caught
                return b;
            } catch (Throwable t) { Log.w(TAG, pkg + " " + method + " " + arg + ": " + t); return null; }
            finally { if (p != null) try { p.release(); } catch (Throwable ignored) { } }
        } }, ms);
    }

    /** A widget's contents, or null. */
    public static State widget(Context c, String key, long ms) {
        String[] k = parse(key);
        if (k == null) return null;
        Bundle b = call(c, k[0], WIDGET, k[1], null, ms);
        try { return b == null ? null : State.of(b); } catch (Throwable t) { Log.w(TAG, key, t); return null; }
    }

    /** Tells the app its widget was tapped ({@code button}: null for the widget itself). False: it didn't take it. */
    public static boolean tap(Context c, String key, String button, long ms) {
        String[] k = parse(key);
        if (k == null) return false;
        Bundle x = new Bundle();
        if (button != null) x.putString("button", button);
        Bundle b = call(c, k[0], TAP, k[1], x, ms);
        try { return b != null && b.getBoolean("ok"); } catch (Throwable t) { return false; }
    }

    // ---- what the apps offer, kept so lists open at once ----

    private static final String PREFS = "extensions", KEPT = "apps";
    private static List<Item> items;
    private static boolean refreshing, askAll, askAgain;
    private static final List<Runnable> waiting = new ArrayList<Runnable>();

    private static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** What the apps offered when last asked ({@link #refresh}); {@code type}: one of T_*. Any thread. */
    public static synchronized List<Item> items(Context c, String type) {
        if (items == null) {
            items = new ArrayList<Item>();
            JSONObject kept = kept(c);
            java.util.Iterator<String> i = kept.keys();
            while (i.hasNext()) { String pkg = i.next(); items.addAll(read(pkg, kept.optJSONObject(pkg))); }
            sort(items);
        }
        List<Item> out = new ArrayList<Item>();
        for (Item x : items) if (x.type.equals(type)) out.add(x);
        return out;
    }

    public static Item find(Context c, String type, String key) {
        for (Item x : items(c, type)) if (x.key().equals(key)) return x;
        return null;
    }

    private static JSONObject kept(Context c) {
        try { return new JSONObject(prefs(c).getString(KEPT, "{}")); } catch (Throwable t) { return new JSONObject(); }
    }

    private static List<Item> read(String pkg, JSONObject o) {
        List<Item> l = new ArrayList<Item>();
        JSONArray a = o == null ? null : o.optJSONArray("items");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject j = a.optJSONObject(i);
            Item x = j == null ? null : Item.of(j);
            if (x == null || !x.good()) continue;
            x.pkg = pkg; x.app = o.optString("app", pkg);
            l.add(x);
        }
        return l;
    }

    /** By app name, each app's in its own order. */
    private static void sort(List<Item> l) {
        java.util.Collections.sort(l, new java.util.Comparator<Item>() { @Override public int compare(Item a, Item b) {
            int n = a.app.compareToIgnoreCase(b.app);
            return n != 0 ? n : a.pkg.compareTo(b.pkg);
        } });
    }

    /**
     * Asks the apps what they offer, in the background, then runs {@code done} on the UI thread (may be null).
     * {@code all} false: only new and updated apps, so start-up doesn't wake every one of them. An app that doesn't
     * answer keeps what it offered before.
     */
    public static void refresh(Context context, final boolean all, Runnable done) {
        final Context c = context.getApplicationContext();
        synchronized (Extensions.class) {
            if (done != null) waiting.add(done);
            askAll |= all;
            if (refreshing) { askAgain = true; return; }   // this app may be newer than the list being asked
            refreshing = true;
        }
        new Thread(new Runnable() { @Override public void run() {
            final List<Runnable> after;
            boolean every;
            synchronized (Extensions.class) { every = askAll; askAll = false; }
            while (true) {
                try { ask(c, every); } catch (Throwable t) { Log.w(TAG, "refresh", t); }
                synchronized (Extensions.class) {
                    if (askAgain) { every = askAll && !every; askAll = askAgain = false; continue; }   // asked meanwhile
                    askAll = false; refreshing = false;
                    after = new ArrayList<Runnable>(waiting); waiting.clear();
                    break;
                }
            }
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() { @Override public void run() {
                for (Runnable r : after) r.run();
            } });
        } }, "ccncExtList").start();
    }

    private static void ask(final Context c, boolean all) throws Exception {
        final JSONObject before = kept(c);
        JSONObject now = new JSONObject();
        final Map<String, Future<Bundle>> asked = new java.util.LinkedHashMap<String, Future<Bundle>>();
        Map<String, String> names = new HashMap<String, String>();
        Map<String, Long> updated = new HashMap<String, Long>();
        PackageManager pm = c.getPackageManager();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newCachedThreadPool();   // side by side: one slow app doesn't hold up the rest
        try {
            for (Map.Entry<String, ProviderInfo> e : providers(c).entrySet()) {
                final String pkg = e.getKey();
                long at;
                try { at = pm.getPackageInfo(pkg, 0).lastUpdateTime; } catch (Throwable t) { continue; }
                updated.put(pkg, at);
                String n = clean(String.valueOf(pm.getApplicationLabel(e.getValue().applicationInfo)), 24);
                names.put(pkg, n.isEmpty() ? pkg : n);
                JSONObject old = before.optJSONObject(pkg);
                if (!all && old != null && old.optLong("at") == at && old.optBoolean("ok")) { now.put(pkg, old); continue; }
                asked.put(pkg, pool.submit(new Callable<Bundle>() { @Override public Bundle call() {
                    return Extensions.call(c, pkg, LIST, null, null, LIST_MS);
                } }));
            }
            for (Map.Entry<String, Future<Bundle>> e : asked.entrySet()) {
                String pkg = e.getKey();
                JSONArray a = null;
                try {
                    Bundle b = e.getValue().get();
                    ArrayList<Bundle> l = b == null ? null : b.<Bundle>getParcelableArrayList("items");
                    if (l != null) {
                        a = new JSONArray();
                        java.util.Set<String> have = new java.util.HashSet<String>();
                        for (int i = 0; i < l.size() && a.length() < MAX_ITEMS; i++) {
                            Bundle one = l.get(i);
                            if (one == null) continue;
                            one.setClassLoader(Bundle.class.getClassLoader());
                            Item x = Item.of(one);
                            if (x != null && have.add(x.type + "/" + x.id)) a.put(x.json());
                            else Log.w(TAG, pkg + ": item " + i + " isn't usable");
                        }
                    }
                } catch (Throwable t) { Log.w(TAG, pkg + " list", t); a = null; }
                JSONObject old = before.optJSONObject(pkg);
                boolean ok = a != null;
                if (a == null) a = old == null ? null : old.optJSONArray("items");
                now.put(pkg, new JSONObject().put("at", updated.get(pkg)).put("ok", ok).put("app", names.get(pkg)).put("items", a == null ? new JSONArray() : a));
                Log.i(TAG, pkg + ": " + (ok ? a.length() + " items" : "no answer"));
            }
        } finally { pool.shutdown(); }
        synchronized (Extensions.class) {
            prefs(c).edit().putString(KEPT, now.toString()).apply();
            items = null;
        }
    }
}
