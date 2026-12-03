package dev.ccnc.navi;

import android.content.Context;
import android.content.Intent;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.ccnc.common.NaviRows;

/**
 * The stock navigation's own places and search results, through the read-only bridge (ccnc-navibridge). Without the bridge
 * (off, not root, not answering) everything here stays empty and ccNC Navigation works from its own places and the map's
 * search. Main thread in and out; the work is on "ccncEngine". Only lengths and counts are logged.
 */
final class Engine {
    private Engine() {}

    interface Done { void onDone(List<Place> places); }

    private static final String POI_SEARCH = "android.intent.action.VIT_REQ_POI_SEARCH";
    private static final long SEARCH_MS = 8000, POLL_MS = 500;

    /** The last answers (main thread); empty or null until {@link #load} got some. */
    static boolean ready;
    static List<Place> recents = new ArrayList<Place>(), favorites = new ArrayList<Place>();
    static Place home, work;

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Handler worker;
    private static volatile int searchId;

    private static synchronized Handler thread() {
        if (worker == null) {
            HandlerThread t = new HandlerThread("ccncEngine");
            t.start();
            worker = new Handler(t.getLooper());
        }
        return worker;
    }

    private static List<Map<String, String>> rows(String table) throws Exception {
        LocalSocket s = new LocalSocket();
        try {
            s.connect(new LocalSocketAddress(NaviRows.SOCKET));
            if (s.getPeerCredentials().getUid() != 0) throw new SecurityException("not the bridge");   // any app can take a socket name
            s.setSoTimeout(5000);
            DataOutputStream o = new DataOutputStream(s.getOutputStream());
            o.writeUTF(table);
            o.flush();
            return NaviRows.read(new DataInputStream(new java.io.BufferedInputStream(s.getInputStream())));
        } finally { try { s.close(); } catch (Throwable ignored) { } }
    }

    private static List<Map<String, String>> some(String table) {
        try { return rows(table); } catch (Throwable t) { Log.i(StockNavi.TAG, "bridge: " + table + " (" + t.getClass().getSimpleName() + ")"); return new ArrayList<Map<String, String>>(); }
    }

    /** Reads recents, favorites, Home and Work. done always runs; {@link #ready} says whether the bridge answered. */
    static void load(final Runnable done) {
        thread().post(new Runnable() { @Override public void run() {
            final List<Map<String, String>> special;
            try { special = rows("RegistPnt_Special_Table"); }
            catch (Throwable t) {
                Log.i(StockNavi.TAG, "bridge: not available (" + t.getClass().getSimpleName() + ")");
                main.post(new Runnable() { @Override public void run() { ready = false; done.run(); } });
                return;
            }
            final List<Place> rec = EngineRows.recents(some("NonSearch_Table"));
            List<Place> f = EngineRows.places(some("RegistPnt_G1_Table"));
            for (String t : new String[]{"RegistPnt_G2_Table", "RegistPnt_G3_Table", "MemoryPoint_Table"}) f = EngineRows.merge(f, EngineRows.places(some(t)));
            final List<Place> fav = f;
            main.post(new Runnable() { @Override public void run() {
                ready = true;
                recents = rec;
                favorites = fav;
                home = EngineRows.special(special, EngineRows.HOME);
                work = EngineRows.special(special, EngineRows.WORK);
                done.run();
            } });
        } });
    }

    static void cancelSearch() { searchId++; }

    /**
     * A search in the engine, as its voice recognition asks for one. Nothing announces the results: the table changing does.
     * An unchanged table can't be told from an old search's results, so that counts as no answer (null).
     */
    static void search(Context c, final String query, final Done done) { run(c, query, null, done); }

    /** An address {house number, street, city, state}. The order of the engine's fields is read from its voice recognition. */
    static void address(Context c, String[] a, Done done) { run(c, null, a, done); }

    /** The car's area, which the engine's voice recognition sends with a name search; 0 when it can't be read. */
    private static int area() {
        try {
            List<Map<String, String>> l = rows("CurrentLoc_Table");
            return l.isEmpty() ? 0 : Integer.parseInt(l.get(0).get("Info_AdminCode"));
        } catch (Throwable t) { return 0; }
    }

    private static Intent request(String query, String[] a) {
        // Every extra, always: the receiver runs in the guidance process and doesn't check for missing ones.
        if (a == null) return new Intent(POI_SEARCH).setPackage(StockNavi.PKG).putExtra("Value1", query).putExtra("Value2", area());
        return new Intent("android.intent.action.VIT_REQ_ADDRESS_SEARCH_NA").setPackage(StockNavi.PKG).putExtra("Value1", a[0].trim().isEmpty() ? 2 : 1)
                .putExtra("Value2", a[3].trim()).putExtra("Value3", a[2].trim()).putExtra("Value4", a[1].trim()).putExtra("Value5", a[0].trim());
    }

    private static void run(Context c, final String query, final String[] addr, final Done done) {
        final Context app = c.getApplicationContext();
        final int id = ++searchId;
        thread().post(new Runnable() { @Override public void run() {
            List<Place> out = null;
            try {
                String before = EngineRows.print(rows("Search_Table"));
                Intent req = request(query, addr);
                app.sendBroadcast(req);
                Log.i(StockNavi.TAG, "search: sent " + req.getAction().substring(22) + (req.getIntExtra("Value2", 1) == 0 ? " without an area" : ""));
                long end = SystemClock.elapsedRealtime() + SEARCH_MS;
                String last = before;
                while (id == searchId && SystemClock.elapsedRealtime() < end) {
                    SystemClock.sleep(POLL_MS);
                    List<Map<String, String>> r = rows("Search_Table");
                    String now = EngineRows.print(r);
                    if (!r.isEmpty() && !now.equals(before) && now.equals(last)) { out = EngineRows.places(r); break; }   // written to the end
                    last = now;
                }
            } catch (Throwable t) { Log.w(StockNavi.TAG, "search: " + t.getClass().getSimpleName()); }
            final List<Place> res = out;
            Log.i(StockNavi.TAG, "search: " + (res == null ? "no results table" : res.size() + " results"));
            main.post(new Runnable() { @Override public void run() { if (id == searchId) done.onDone(res); } });
        } });
    }
}
