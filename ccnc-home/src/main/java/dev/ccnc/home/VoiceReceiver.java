package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.Locale;

import dev.ccnc.common.AmbientLight;
import dev.ccnc.common.VoiceText;

/**
 * ccNC Voice's ambient light command (dev.ccnc.action.VOICE_COMMAND, cmd ambient.color, only from ccNC apps:
 * dev.ccnc.permission.VOICE). Reads the car's colour list and selects through Quick Control's own path (QuickAmbient):
 * the option named as said ("Ocean Blue"), else one whose name has the colour word ("blue"), else the nearest swatch.
 * Custom colours are never picked. Answers with the sentence to say, a card and a code (1 done, 0 failed, 2 not on
 * this car).
 */
public final class VoiceReceiver extends BroadcastReceiver {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND", TAG = "ccncQuick";
    private static final long WAIT_MS = 8000, SETTLE_MS = 1200;

    @Override public void onReceive(Context c, Intent i) {
        if (!isOrderedBroadcast() || !COMMAND.equals(i.getAction()) || !"ambient.color".equals(i.getStringExtra("cmd"))) return;
        final String colour = i.getStringExtra("colour");
        final String lang = VoiceText.lang(i);   // the replies in the language Voice heard
        final PendingResult r = goAsync();
        final Handler main = new Handler(Looper.getMainLooper());
        final boolean[] over = {false}, chosen = {false};
        final QuickAmbient[] qa = new QuickAmbient[1];
        final Runnable timeout = new Runnable() { @Override public void run() {
            finish(r, qa[0], over, 0, VoiceText.t(lang, "The ambient light didn't answer.", "L'éclairage d'ambiance n'a pas répondu.", "La luz ambiental no respondió."), null);
        } };
        qa[0] = new QuickAmbient(c, new QuickAmbient.Listener() {
            @Override public void onAmbient() {
                if (over[0] || chosen[0] || !qa[0].read) return;
                main.removeCallbacks(timeout);
                if (qa[0].options.isEmpty()) { finish(r, qa[0], over, 2, VoiceText.t(lang, "This car's ambient light colour can't be changed here.",
                        "La couleur de l'éclairage d'ambiance de cette voiture ne se change pas ici.", "El color de la luz ambiental de este auto no se puede cambiar aquí."), null); return; }
                final QuickAmbient.Option o = pick(qa[0], colour);
                if (o == null) { finish(r, qa[0], over, 0, VoiceText.t(lang, "That colour isn't one of the car's.", "Cette couleur n'est pas offerte par la voiture.", "El auto no tiene ese color."), null); return; }
                chosen[0] = true;   // further callbacks (the select, the car's answer) change nothing here
                if (dev.ccnc.common.VoiceVehicle.HMG_API) {
                    // Request a temporary override. Keep the stock preset as the restore target.
                    new Thread(new Runnable() { @Override public void run() {
                        final boolean ok = o.swatch != null && o.swatch.length > 0 && dev.ccnc.common.VoiceVehicle.ambient(o.swatch[0]);
                        main.post(new Runnable() { @Override public void run() {
                            Bundle card = new Bundle();
                            card.putString("icon", "bulb");
                            card.putString("title", "Ambient Light");
                            card.putString("sub", o.text);
                            card.putIntArray("swatch", o.swatch);
                            finish(r, qa[0], over, ok ? 1 : 2, ok ? "Requested " + o.text + "." :
                                "Check Park and the ambient light setting.", ok ? card : null);
                        } });
                    } }, "ccncAmbientVoice").start();
                    return;
                }
                qa[0].select(o.key);
                Log.i(TAG, "voice: ambient " + o.text);
                main.postDelayed(new Runnable() { @Override public void run() {
                    Bundle card = new Bundle();
                    card.putString("icon", "bulb");   // ccNC Voice draws a light bulb for it
                    card.putString("title", VoiceText.t(lang, "Ambient Light", "Éclairage d'ambiance", "Luz ambiental"));
                    card.putString("sub", o.text);
                    card.putString("big", "");
                    if (o.swatch != null) card.putIntArray("swatch", o.swatch);   // shown as a circle of the colour
                    finish(r, qa[0], over, 1, VoiceText.t(lang, "I've set the ambient light to " + o.text + ".",
                            "J'ai réglé l'éclairage d'ambiance sur " + o.text + ".", "Puse la luz ambiental en " + color(o.text) + "."), card);
                } }, SETTLE_MS);
            }
        });
        main.postDelayed(timeout, WAIT_MS);
        qa[0].start();
    }

    private static void finish(PendingResult r, QuickAmbient qa, boolean[] over, int code, String say, Bundle card) {
        if (over[0]) return;
        over[0] = true;
        try { if (qa != null) qa.stop(); } catch (Throwable ignored) { }
        r.setResult(code, say, card);
        r.finish();
    }

    /** The car's colour name as a Spanish reply says it (tts/phrases_es.py COLOURS); a name not listed stays as the car
     *  shows it. */
    static String color(String name) {
        String n = name.trim().toLowerCase(Locale.US);
        String[][] es = {{"polar white", "blanco polar"}, {"moon white", "blanco luna"}, {"ice blue", "azul hielo"},
                {"ocean blue", "azul océano"}, {"jade green", "verde jade"}, {"orchid green", "verde orquídea"},
                {"freesia yellow", "amarillo fresia"}, {"sunrise red", "rojo amanecer"}, {"aurora purple", "morado aurora"},
                {"lightning violet", "violeta relámpago"}, {"red", "rojo"}, {"orange", "naranja"}, {"yellow", "amarillo"},
                {"green", "verde"}, {"blue", "azul"}, {"purple", "morado"}, {"white", "blanco"}, {"pink", "rosa"}};
        for (String[] p : es) if (p[0].equals(n)) return p[1];
        return name;
    }

    /** The option for what was said: same name, a name with the colour word, then the nearest colour. */
    static QuickAmbient.Option pick(QuickAmbient qa, String said) {
        if (said == null) return null;
        String s = said.trim().toLowerCase(Locale.US);
        for (QuickAmbient.Option o : qa.options) if (!o.custom() && o.text.trim().toLowerCase(Locale.US).equals(s)) return o;
        // names with the colour word ("blue": Ice Blue, Ocean Blue); several: the nearest shade of them
        java.util.List<QuickAmbient.Option> named = new java.util.ArrayList<QuickAmbient.Option>();
        for (QuickAmbient.Option o : qa.options) {
            if (o.custom()) continue;
            for (String w : o.text.toLowerCase(Locale.US).split("[^a-z]+")) if (!w.isEmpty() && s.equals(w)) { named.add(o); break; }
        }
        if (named.size() == 1) return named.get(0);
        int[] want = AmbientLight.of(said);
        if (want == null || want.length == 0) return named.isEmpty() ? null : named.get(0);
        QuickAmbient.Option best = null;
        double bestD = Double.MAX_VALUE;
        for (QuickAmbient.Option o : named.isEmpty() ? qa.options : named) {
            if (o.custom() || o.swatch == null || o.swatch.length == 0) continue;
            int a = want[0], b = o.swatch[0];
            double d = Math.pow(Color.red(a) - Color.red(b), 2) + Math.pow(Color.green(a) - Color.green(b), 2) + Math.pow(Color.blue(a) - Color.blue(b), 2);
            if (d < bestD) { bestD = d; best = o; }
        }
        return best;
    }
}
