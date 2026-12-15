package dev.ccnc.navi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * ccNC Voice's navigation commands (dev.ccnc.action.VOICE_COMMAND, only from ccNC apps: dev.ccnc.permission.VOICE), through
 * the same StockNavi hand-offs as this app's screens:
 *   nav.home / nav.work   route to the home or work saved in ccNC Navigation
 *   nav.place             the stock map's search with the place as said (no stock interface answers a search to an app)
 *   nav.charger           the engine's nearest charging station (REQUEST_NEAREST_CHARGING_STATION), then a route to it
 *   nav.cancel            the stock cancel-route shortcut
 * Answers with the sentence to say, a card and a code (1 done, 0 failed, 2 not set up); "close" in the extras when the
 * map comes to the front.
 */
public final class VoiceReceiver extends BroadcastReceiver {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND";
    private static final long CHARGER_WAIT_MS = 8000;

    @Override public void onReceive(Context c, Intent i) {
        if (!COMMAND.equals(i.getAction())) return;
        final Context app = c.getApplicationContext();
        String cmd = String.valueOf(i.getStringExtra("cmd"));
        Log.i(StockNavi.TAG, "voice: " + cmd);
        if (!StockNavi.installed(app)) { setResult(2, "The navigation app isn't available.", null); return; }
        if (cmd.equals("nav.home") || cmd.equals("nav.work")) {
            boolean home = cmd.equals("nav.home");
            Place p = home ? Places.home(app) : Places.work(app);
            if (p == null || !p.valid()) { setResult(2, (home ? "Home" : "Work") + " isn't set in ccNC Navigation.", null); return; }
            if (!StockNavi.route(app, p)) { setResult(0, "The route didn't start.", null); return; }
            setResult(1, home ? "Taking you home." : "Taking you to work.", card(home ? "navi_home" : "navi_office", home ? "Home" : "Work", p.address, true));
            return;
        }
        if (cmd.equals("nav.place")) {
            String q = i.getStringExtra("place");
            if (q == null || q.trim().isEmpty()) { setResult(0, "Where would you like to go?", null); return; }
            if (!StockNavi.stockSearch(app, q)) { setResult(0, "The map didn't open.", null); return; }
            setResult(1, "I'm searching for " + q + ".", card("navi_search", title(q), "", true));
            return;
        }
        if (cmd.equals("nav.cancel")) {
            int g = StockNavi.guidance(app);
            if (g == StockNavi.NONE) { setResult(1, "No route is set.", null); return; }
            StockNavi.cancelRoute(app);
            setResult(1, "I've cancelled the route.", null);
            return;
        }
        if (cmd.equals("nav.charger")) { charger(app, goAsync()); return; }
        setResult(2, "I can't do that with navigation yet.", null);
    }

    private static String title(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.trim().split("\\s+")) {
            if (b.length() > 0) b.append(' ');
            b.append(w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        return b.toString();
    }

    private static Bundle card(String icon, String title, String sub, boolean close) {
        Bundle b = new Bundle();
        b.putString("icon", icon); b.putString("title", title); b.putString("sub", sub == null ? "" : sub); b.putString("big", "");
        b.putBoolean("close", close);
        return b;
    }

    /** Asks the engine for the nearest charging station and routes there (as Categories' Charging Stations tile). */
    private static void charger(final Context app, final PendingResult r) {
        final Handler main = new Handler(Looper.getMainLooper());
        final boolean[] over = {false};
        final BroadcastReceiver[] rx = new BroadcastReceiver[1];
        final Runnable none = new Runnable() { @Override public void run() {
            if (over[0]) return;
            over[0] = true;
            try { app.unregisterReceiver(rx[0]); } catch (Throwable ignored) { }
            r.setResult(0, "I couldn't find a charger nearby.", null);
            r.finish();
        } };
        rx[0] = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (over[0] || isInitialStickyBroadcast()) return;   // an old answer, not ours
                over[0] = true;
                main.removeCallbacks(none);
                try { app.unregisterReceiver(this); } catch (Throwable ignored) { }
                String[] d = new String[1];
                Place p = StockNavi.charger(i, d);
                if (p == null || !p.valid()) { r.setResult(0, "I couldn't find a charger nearby.", null); r.finish(); return; }
                boolean ok = StockNavi.route(app, p);
                String name = p.name.isEmpty() ? "the nearest charger" : p.name;
                r.setResult(ok ? 1 : 0, ok ? "Taking you to " + name + (d[0] != null ? ", " + d[0] + " away." : ".") : "The route didn't start.",
                        ok ? card("navi_station", p.name.isEmpty() ? "Charging Station" : p.name, d[0], true) : null);
                r.finish();
            }
        };
        app.registerReceiver(rx[0], new IntentFilter(StockNavi.RES_CHARGER));
        main.postDelayed(none, CHARGER_WAIT_MS);
        StockNavi.requestCharger(app);
    }
}
