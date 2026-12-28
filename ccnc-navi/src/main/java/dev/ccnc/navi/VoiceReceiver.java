package dev.ccnc.navi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import dev.ccnc.common.VoiceText;

/**
 * ccNC Voice's navigation commands (dev.ccnc.action.VOICE_COMMAND, only from ccNC apps: dev.ccnc.permission.VOICE), through
 * the same StockNavi hand-offs as this app's screens:
 *   nav.home / nav.work   route to the home or work saved in ccNC Navigation
 *   nav.place             the stock map's search with the place as said (no stock interface answers a search to an app)
 *   nav.charger           the engine's nearest charging station (REQUEST_NEAREST_CHARGING_STATION), then a route to it
 *   nav.cancel            the stock cancel-route shortcut
 *   nav.places            ccNC Automation: Home and Work's positions in the extras (home_lat / _lon, work_lat / _lon)
 * Answers with the sentence to say, a card and a code (1 done, 0 failed, 2 not set up); "close" in the extras when the
 * map comes to the front.
 */
public final class VoiceReceiver extends BroadcastReceiver {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND";
    private static final long CHARGER_WAIT_MS = 8000;

    @Override public void onReceive(Context c, Intent i) {
        if (!isOrderedBroadcast() || !COMMAND.equals(i.getAction())) return;
        final Context app = c.getApplicationContext();
        String cmd = String.valueOf(i.getStringExtra("cmd"));
        Log.i(StockNavi.TAG, "voice: " + cmd);
        String lang = VoiceText.lang(i);   // the replies in the language Voice heard
        if (cmd.equals("nav.places")) {   // ccNC Automation's Arrive / Leave: where Home and Work are (read only)
            Bundle out = new Bundle();
            Place h = Places.home(app), w = Places.work(app);
            if (h != null && h.valid()) { out.putDouble("home_lat", h.lat); out.putDouble("home_lon", h.lon); }
            if (w != null && w.valid()) { out.putDouble("work_lat", w.lat); out.putDouble("work_lon", w.lon); }
            setResult(1, null, out);
            return;
        }
        if (!StockNavi.installed(app)) { setResult(2, VoiceText.t(lang, "The navigation app isn't available.", "L'application de navigation n'est pas disponible.", "La navegación no está disponible."), null); return; }
        if (cmd.equals("nav.home") || cmd.equals("nav.work")) {
            boolean home = cmd.equals("nav.home");
            Place p = home ? Places.home(app) : Places.work(app);
            if (p == null || !p.valid()) { setResult(2, VoiceText.t(lang, (home ? "Home" : "Work") + " isn't set in ccNC Navigation.",
                    "L'adresse " + (home ? "du domicile" : "du travail") + " n'est pas définie dans ccNC Navigation.",
                    (home ? "No hay casa guardada" : "No hay trabajo guardado") + " en ccNC Navigation."), null); return; }
            if (!StockNavi.route(app, p)) { setResult(0, VoiceText.t(lang, "The route didn't start.", "L'itinéraire n'a pas démarré.", "La ruta no empezó."), null); return; }
            setResult(1, home ? VoiceText.t(lang, "Taking you home.", "Je vous ramène à la maison.", "Te llevo a casa.") : VoiceText.t(lang, "Taking you to work.", "Je vous emmène au travail.", "Te llevo al trabajo."),
                    card(home ? "navi_home" : "navi_office", home ? VoiceText.t(lang, "Home", "Domicile", "Casa") : VoiceText.t(lang, "Work", "Travail", "Trabajo"), p.address, true));
            return;
        }
        if (cmd.equals("nav.place")) {
            String q = i.getStringExtra("place");
            if (q == null || q.trim().isEmpty()) { setResult(0, VoiceText.t(lang, "Where would you like to go?", "Où voulez-vous aller?", "¿A dónde quieres ir?"), null); return; }
            if (!StockNavi.stockSearch(app, q)) { setResult(0, VoiceText.t(lang, "The map didn't open.", "La carte ne s'est pas ouverte.", "El mapa no se abrió."), null); return; }
            setResult(1, VoiceText.t(lang, "I'm searching for " + q + ".", "Je cherche " + q + ".", "Estoy buscando " + q + "."), card("navi_search", title(q), "", true));
            return;
        }
        if (cmd.equals("nav.cancel")) {
            int g = StockNavi.guidance(app);
            if (g == StockNavi.NONE) { setResult(1, VoiceText.t(lang, "No route is set.", "Aucun itinéraire en cours.", "No hay ninguna ruta."), null); return; }
            StockNavi.cancelRoute(app);
            setResult(1, VoiceText.t(lang, "I've cancelled the route.", "J'ai annulé l'itinéraire.", "Cancelé la ruta."), null);
            return;
        }
        if (cmd.equals("nav.charger")) { charger(app, goAsync(), lang); return; }
        setResult(2, VoiceText.t(lang, "I can't do that with navigation yet.", "Je ne sais pas encore faire ça avec la navigation.", "Todavía no puedo hacer eso con la navegación."), null);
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
    private static void charger(final Context app, final PendingResult r, final String lang) {
        final Handler main = new Handler(Looper.getMainLooper());
        final boolean[] over = {false};
        final BroadcastReceiver[] rx = new BroadcastReceiver[1];
        final Runnable none = new Runnable() { @Override public void run() {
            if (over[0]) return;
            over[0] = true;
            try { app.unregisterReceiver(rx[0]); } catch (Throwable ignored) { }
            r.setResult(0, VoiceText.t(lang, "I couldn't find a charger nearby.", "Je n'ai pas trouvé de borne à proximité.", "No encontré ningún cargador cerca."), null);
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
                if (p == null || !p.valid()) { r.setResult(0, VoiceText.t(lang, "I couldn't find a charger nearby.", "Je n'ai pas trouvé de borne à proximité.", "No encontré ningún cargador cerca."), null); r.finish(); return; }
                boolean ok = StockNavi.route(app, p);
                String name = p.name.isEmpty() ? "the nearest charger" : p.name, nom = p.name.isEmpty() ? "la borne la plus proche" : p.name;
                String loin = d[0] == null ? null : d[0].replace('.', ',');   // French writes 1,2 km
                r.setResult(ok ? 1 : 0, ok ? VoiceText.t(lang, "Taking you to " + name + (d[0] != null ? ", " + d[0] + " away." : "."),
                                "Je vous emmène vers " + nom + (loin != null ? ", à " + loin + "." : "."),
                                (p.name.isEmpty() ? "Te llevo al cargador más cercano" : "Te llevo a " + p.name) + (d[0] != null ? ", a " + d[0] + "." : "."))
                                : VoiceText.t(lang, "The route didn't start.", "L'itinéraire n'a pas démarré.", "La ruta no empezó."),
                        ok ? card("navi_station", p.name.isEmpty() ? VoiceText.t(lang, "Charging Station", "Borne de recharge", "Estación de carga") : p.name, d[0], true) : null);
                r.finish();
            }
        };
        app.registerReceiver(rx[0], new IntentFilter(StockNavi.RES_CHARGER));
        main.postDelayed(none, CHARGER_WAIT_MS);
        StockNavi.requestCharger(app);
    }
}
