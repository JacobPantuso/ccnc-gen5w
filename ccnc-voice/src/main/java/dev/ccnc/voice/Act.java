package dev.ccnc.voice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.KeyEvent;

import java.util.Date;
import java.util.Locale;

import dev.ccnc.common.VoiceText;
import dev.ccnc.common.WeatherFeed;

/**
 * Carries out what Brain understood and says what happened. Car settings go to the ccNC app that owns them, as an
 * ordered broadcast only ccNC apps can send or receive (dev.ccnc.permission.VOICE): Climate for the climate, seats and
 * wheel, Home for the ambient light, Navigation for routes and chargers. That app answers with the sentence to say,
 * so the reply always matches what the car actually did. Media keys, opening apps, the time, the weather (the car's own
 * feed) and the arrival time (CarPlay's route guidance, through ccNC Home) are handled here.
 */
final class Act {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND", PERMISSION = "dev.ccnc.permission.VOICE";
    /** Result codes of a command: done, couldn't (the reply says why), not on this car or not set up. */
    static final int DONE = 1, FAILED = 0, UNAVAILABLE = 2, NO_ANSWER = -1;

    /** What to say and show. */
    static final class Answer {
        String reply, icon, title = "", sub = "", big = "";
        /** What's said, when it isn't the reply as shown: put together from ready-made pieces (tts/phrases.py), each
         *  piece marked off with | (see Phonemes.pieces). */
        String say;
        /** A colour shown in place of big, as a circle: 1 colour, 2 (upper / lower), empty = the car's custom colour. */
        int[] swatch;
        /** Close the voice screen once it's said (an app or the map is opening, or the driver said never mind). */
        boolean close;
        /** Runs once Voice has closed and handed the car's audio back (media commands: see MediaControl). */
        Runnable after;
        Answer(String reply) { this.reply = reply; }
        Answer say(String s) { say = s; return this; }
        String spoken() { return say != null ? say : reply; }
        Answer card(String icon, String title, String sub, String big) {
            this.icon = icon; this.title = title == null ? "" : title; this.sub = sub == null ? "" : sub; this.big = big == null ? "" : big;
            return this;
        }
        boolean hasCard() { return icon != null || !title.isEmpty(); }
    }

    interface Done { void answer(Answer a); }

    private final Context a;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** This turn's language (the sentence was heard in it: Brain.Meaning.lang), and French / Spanish. Main thread. */
    private String lang = VoiceFiles.EN;
    private boolean fr, es;

    Act(Context a) { this.a = a; }

    /** The reply in this turn's language. */
    private String t(String en, String fr, String es) { return VoiceText.t(lang, en, fr, es); }

    void run(final Brain.Meaning m, final Done done) {
        Log.i(Brain.TAG, "meaning: " + m);
        lang = m.lang;
        fr = VoiceFiles.FR.equals(lang);
        es = VoiceFiles.ES.equals(lang);
        String i = m.intent;
        boolean writes = i.startsWith("climate.") || i.startsWith("seat.") || i.equals("wheel.heat") || i.equals("ambient.color") || i.startsWith("nav.")
                || i.startsWith("ev.") || i.startsWith("window.");
        // a place search that plainly starts like one ("take me to ...") only opens a search the driver sees: it's done
        // whenever it's the best reading, however unusual the place name made the model
        boolean search = i.equals("nav.place") && m.place != null && Brain.routeLike(m.text, m.lang);
        String missed = t("Sorry, I didn't catch that.", "Désolé, je n'ai pas compris.", "Perdón, no te entendí.");
        // a follow-up with nothing to lean on, or that can't pick a seat or window: ask (FollowUp)
        if (m.ask != null && m.confidence >= Brain.SURE) {
            FollowUp.remember(m);   // the answer ("the passenger") completes the question's command
            done.answer(new Answer(FollowUp.ASK_SEAT.equals(m.ask) ? t("Which seat?", "Quel siège?", "¿Qué asiento?")
                    : FollowUp.ASK_WINDOW.equals(m.ask) ? t("Which window?", "Quelle vitre?", "¿Qué ventana?")
                    : t("What should I change?", "Que dois-je changer?", "¿Qué quieres que cambie?")));
            return;
        }
        if (writes && !search && m.confidence < Brain.SURE_TO_ACT && !"other".equals(i)) { done.answer(new Answer(missed)); return; }
        if (!search && (m.confidence < Brain.SURE || "other".equals(i))) {
            done.answer(new Answer(m.confidence < Brain.SURE && !"other".equals(i) ? missed
                    : t("Sorry, I can't help with that yet.", "Désolé, je ne sais pas encore faire ça.", "Perdón, todavía no puedo ayudarte con eso.")));
            return;
        }
        FollowUp.remember(m);   // understood: "higher", "and the passenger" may follow it
        if (i.startsWith("climate.") || i.startsWith("seat.") || i.equals("wheel.heat")) { command("dev.ccnc.climate", i, m, "climate", "Climate", done); return; }
        if (i.startsWith("ev.")) { command("dev.ccnc.settings", i, m, "ev", "Setup", done); return; }   // battery conditioning
        if (i.equals("ambient.color")) {
            if (m.colour == null) { done.answer(new Answer(t("Which colour would you like?", "Quelle couleur voulez-vous?", "¿Qué color quieres?"))); return; }
            command("dev.ccnc.home", i, m, "customization_frs", "Ambient Light", done);
            return;
        }
        if (i.startsWith("nav.")) {
            if (i.equals("nav.place") && m.place == null) { done.answer(new Answer(t("Where would you like to go?", "Où voulez-vous aller?", "¿A dónde quieres ir?"))); return; }
            command("dev.ccnc.navi", i, m, i.equals("nav.home") ? "navi_home" : i.equals("nav.work") ? "navi_office"
                    : i.equals("nav.charger") ? "navi_station" : "navi", "Navigation", done);
            return;
        }
        if (i.startsWith("media.")) { done.answer(media(i)); return; }
        if (i.startsWith("window.") || i.equals("query.windows")) {
            final String wi = i;
            final Brain.Meaning wm = m;
            new Thread("ccncWindows") { @Override public void run() {   // waits to see the windows move
                final Answer x = Windows.run(a, wi, wm);
                main.post(new Runnable() { @Override public void run() { done.answer(x); } });
            } }.start();
            return;
        }
        if (i.equals("app.open")) { done.answer(open(m.app)); return; }
        if (i.equals("query.time")) { done.answer(time(m)); return; }
        if (i.equals("query.eta")) { done.answer(eta(m)); return; }
        if (i.equals("query.weather")) { weather(m, done); return; }
        if (i.equals("chat.hello")) { done.answer(new Answer(t("Hi! What can I do?", "Bonjour! Que puis-je faire?", "¡Hola! ¿Qué puedo hacer?"))); return; }
        if (i.equals("chat.thanks")) { Answer x = new Answer(t("You're welcome.", "Avec plaisir.", "De nada.")); x.close = true; done.answer(x); return; }
        if (i.equals("chat.help")) {
            done.answer(new Answer(t("Try “heat my seat”, “take me home” or “make the lights blue”.",
                            "Essayez «chauffe mon siège», «ramène-moi à la maison» ou «mets les lumières en bleu».", "Prueba con “calienta mi asiento”, “llévame a casa” o “pon las luces en azul”."))
                    .card("voicerecognition", t("Things to Try", "Exemples", "Ejemplos"),
                            t("Find a charger · What’s the weather · Next song", "Trouve une borne · Quel temps fait-il · Chanson suivante", "Busca un cargador · Qué tiempo hace · Siguiente canción"), ""));
            return;
        }
        if (i.equals("chat.cancel")) { Answer x = new Answer(""); x.close = true; done.answer(x); return; }
        done.answer(new Answer(t("Sorry, I can't help with that yet.", "Désolé, je ne sais pas encore faire ça.", "Perdón, todavía no puedo ayudarte con eso.")));
    }

    /** "El clima" for "Climate": an app named in a Spanish reply. */
    private static String appEs(String app) {
        return "Climate".equals(app) ? "El clima" : "Ambient Light".equals(app) ? "La luz ambiental"
                : "Navigation".equals(app) ? "La navegación" : app;
    }

    /** "La climatisation" for "Climate": an app named in a French reply. */
    private static String appFr(String app) {
        return "Climate".equals(app) ? "La climatisation" : "Setup".equals(app) ? "La configuration"
                : "Ambient Light".equals(app) ? "L'éclairage d'ambiance" : "Navigation".equals(app) ? "La navigation" : app;
    }

    // ---- other ccNC apps ----

    private void command(final String pkg, final String intent, Brain.Meaning m, final String icon, final String app, final Done done) {
        // foreground queue: the driver is waiting, so it mustn't sit behind boot or connectivity broadcasts
        Intent c = new Intent(COMMAND).setPackage(pkg).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("cmd", intent).putExtra("side", m.side).putExtra("level", m.level).putExtra("step", m.step)
                .putExtra("text", m.text).putExtra("lang", m.lang);
        if (m.on != null) c.putExtra("on", m.on.booleanValue());
        if (!Float.isNaN(m.number)) c.putExtra("number", m.number);
        if (m.colour != null) c.putExtra("colour", m.colour);
        if (m.place != null) c.putExtra("place", m.place);
        if (m.mode != null) c.putExtra("mode", m.mode);
        final boolean[] answered = {false};
        final Runnable late = new Runnable() { @Override public void run() {
            if (answered[0]) return;
            answered[0] = true;
            Log.w(Brain.TAG, pkg + " didn't answer " + intent);
            done.answer(new Answer(t(app + " didn't answer.", appFr(app) + " n'a pas répondu.", appEs(app) + " no respondió.")));
        } };
        try {
            a.sendOrderedBroadcast(c, PERMISSION, new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) {
                    if (answered[0]) return;
                    answered[0] = true;
                    main.removeCallbacks(late);
                    int code = getResultCode();
                    String said = getResultData();
                    Bundle x = getResultExtras(false);
                    Log.i(Brain.TAG, pkg + " answered " + intent + ": " + code);
                    if (code == NO_ANSWER) { done.answer(new Answer(t("That needs the latest ccNC " + app + ".", "Il faut la dernière version de ccNC " + app + ".",
                            "Para eso se necesita la última versión de ccNC " + app + "."))); return; }
                    Answer ans = new Answer(said == null || said.isEmpty() ? (code == DONE ? t("Done.", "C'est fait.", "Listo.") : t("That didn't work.", "Ça n'a pas marché.", "No funcionó.")) : said);
                    if (x != null && code == DONE && x.getString("title") != null) {
                        ans.card(x.getString("icon", icon), x.getString("title"), x.getString("sub"), x.getString("big"));
                        ans.swatch = x.getIntArray("swatch");
                    }
                    ans.close = x != null && x.getBoolean("close");
                    done.answer(ans);
                }
            }, main, NO_ANSWER, null, null);
        } catch (Throwable t) {
            Log.w(Brain.TAG, "command " + intent, t);
            answered[0] = true;
            done.answer(new Answer(t("That didn't work.", "Ça n'a pas marché.", "No funcionó.")));
            return;
        }
        main.postDelayed(late, 12000);   // the receivers answer within 10 s (Android's limit for a broadcast)
    }

    // ---- handled here ----

    private Answer media(String i) {
        final Context c = a;
        final String intent = i;
        Answer x = new Answer("");   // the music answers for itself
        x.close = true;
        // after Voice lets go of the audio: while its channel is up the source may be paused (and resumed after) or
        // ignore keys, so a pause or a skip sent then gets undone or lost
        x.after = new Runnable() { @Override public void run() {
            String failed = MediaControl.run(c, intent);   // the car's own way: CarPlay, Bluetooth, the panel's SEEK keys
            if (failed != null) Log.w(Brain.TAG, "media: " + failed);
        } };
        return x;
    }

    private Answer open(String pkg) {
        if (pkg == null) return new Answer(t("Which app?", "Quelle application?", "¿Qué aplicación?"));
        Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return new Answer(t("That app isn't installed.", "Cette application n'est pas installée.", "Esa aplicación no está instalada."));
        try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Throwable e) { return new Answer(t("That didn't open.", "Ça ne s'est pas ouvert.", "No se abrió.")); }
        Answer x = new Answer("");
        x.close = true;
        return x;
    }

    private Answer time(Brain.Meaning m) {
        if (fr) return timeFr(m);
        if (es) return timeEs(m);
        Date now = new Date();
        boolean date = m.text.toLowerCase(Locale.US).matches(".*\\b(date|day)\\b.*");
        String clock = DateFormat.getTimeFormat(a).format(now);
        String day = DateFormat.format("EEEE, MMMM d", now).toString();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String month = DateFormat.format("MMMM", now).toString(), weekday = DateFormat.format("EEEE", now).toString();
        return date ? new Answer("It's " + day + ".").say("It's|" + weekday + ",|" + month + " " + ordinal(cal.get(java.util.Calendar.DAY_OF_MONTH)) + ".").card("calendar", day, clock, "")
                : new Answer("It's " + clock + ".").say("It's|" + clock12(now) + ".").card("calendar", clock, day, "");
    }

    /** The time or the date in French: "Il est 17 h 42.", "Nous sommes le lundi 15 décembre." (24-hour when said,
     *  as French is; shown as the unit shows times). */
    private Answer timeFr(Brain.Meaning m) {
        Date now = new Date();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        boolean date = BrainFr.clean(m.text).matches("(?:.* )?(?:date|jour|quantieme)(?: .*)?");
        String clock = DateFormat.getTimeFormat(a).format(now);
        String weekday = new java.text.SimpleDateFormat("EEEE", Locale.FRENCH).format(now);
        String dm = jourMois(cal.get(java.util.Calendar.DAY_OF_MONTH), new java.text.SimpleDateFormat("MMMM", Locale.FRENCH).format(now));
        String day = weekday + " " + dm;
        String title = Character.toUpperCase(day.charAt(0)) + day.substring(1);
        return date ? new Answer("Nous sommes le " + day + ".").say("Nous sommes le|" + weekday + "|" + dm + ".").card("calendar", title, clock, "")
                : new Answer("Il est " + clock + ".").say("Il est|" + heure(now) + ".").card("calendar", clock, title, "");
    }

    private static final Locale SPANISH = new Locale("es");

    /** The time or the date in Spanish: "Son las 5:42 p. m.", "Hoy es lunes 15 de diciembre." (said 12-hour, as Latin
     *  America does; shown as the unit shows times). Pieces said: "Son las|5:42 p. m.", "Hoy es|lunes,|15 de diciembre." */
    private Answer timeEs(Brain.Meaning m) {
        Date now = new Date();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        boolean date = BrainEs.clean(m.text).matches("(?:.* )?(?:fecha|dia|dias|estamos)(?: .*)?");
        String clock = DateFormat.getTimeFormat(a).format(now);
        String weekday = new java.text.SimpleDateFormat("EEEE", SPANISH).format(now);
        String dm = cal.get(java.util.Calendar.DAY_OF_MONTH) + " de " + new java.text.SimpleDateFormat("MMMM", SPANISH).format(now);
        String day = weekday + " " + dm;
        String title = Character.toUpperCase(day.charAt(0)) + day.substring(1);
        boolean said1 = cal.get(java.util.Calendar.HOUR) == 1;   // "Es la una", as said (12-hour)
        return date ? new Answer("Hoy es " + day + ".").say("Hoy es|" + weekday + ",|" + dm + ".").card("calendar", title, clock, "")
                : new Answer((oneOClock(clock) ? "Es la " : "Son las ") + punto(clock)).say((said1 ? "Es la|" : "Son las|") + hora(now)).card("calendar", clock, title, "");
    }

    /** A time as shown starts at one o'clock ("1:05 p. m.", "01:05"; not "13:05"): "la una". */
    private static boolean oneOClock(String clock) { return clock.trim().matches("0?1[:.h].*"); }

    /** A shown time ending a sentence: one period, even after "p. m.". */
    private static String punto(String clock) { return clock.endsWith(".") ? clock : clock + ".";
    }

    /** The time as the Spanish replies say it: "5:42 p. m." (12-hour; tts/phrases_es.py has each), already ending in
     *  its own period. */
    private static String hora(Date d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        int h = c.get(java.util.Calendar.HOUR);
        return String.format(Locale.US, "%d:%02d %s", h == 0 ? 12 : h, c.get(java.util.Calendar.MINUTE),
                c.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM ? "a. m." : "p. m.");
    }

    /** "1er décembre", "15 décembre" (as tts/phrases_fr.py writes the dates). */
    private static String jourMois(int d, String month) { return (d == 1 ? "1er" : String.valueOf(d)) + " " + month; }

    /** The time as the French replies say it: "17 h 42", "0 h 05" (24-hour, whatever the screen shows). */
    private static String heure(Date d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        return String.format(Locale.US, "%d h %02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE));
    }

    /** Arrival time and distance from CarPlay's route guidance (ccNC Home's CarPlay feed). */
    private Answer eta(Brain.Meaning m) {
        Cursor c = null;
        try {
            c = a.getContentResolver().query(Uri.parse("content://dev.ccnc.home.carplay/route"), null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int state = c.getInt(c.getColumnIndex("state"));
                if (state == 1 || state >= 3) {   // CarPlay RouteGuidanceState: 1 active, 3 loading, 4 locating, 5 rerouting, 6 proceed to route
                    String dest = c.getString(c.getColumnIndex("destination"));
                    long eta = c.getLong(c.getColumnIndex("eta"));
                    String dist = c.getString(c.getColumnIndex("distance_left_text"));
                    String units = unitName(c.getInt(c.getColumnIndex("distance_left_units")));
                    if (fr) return etaFr(c, m, dest, eta, dist, c.getInt(c.getColumnIndex("distance_left_units")));
                    if (es) return etaEs(c, m, dest, eta, dist, c.getInt(c.getColumnIndex("distance_left_units")));
                    boolean turn = m.text.toLowerCase(Locale.US).contains("turn");
                    String next = turn ? nextManeuver() : null;
                    if (turn && next != null && !next.isEmpty()) {
                        String to = c.getString(c.getColumnIndex("to_next_text"));
                        String tu = unitName(c.getInt(c.getColumnIndex("to_next_units")));
                        String when = to == null || to.isEmpty() ? "" : "In " + to + " " + tu + ", ";
                        String say = (when.isEmpty() ? "" : "In|" + to + "|" + unitWords(tu) + ",|") + lower(next) + ".";
                        return new Answer(when + lower(next) + ".").say(say).card("navi", next, when.isEmpty() ? "" : to + " " + tu, "");
                    }
                    String at = eta > 0 ? DateFormat.getTimeFormat(a).format(new Date(eta)) : null;
                    String left = dist == null || dist.isEmpty() ? null : dist + " " + units;
                    if (at == null && left == null) return new Answer(t("I don't have an arrival time yet.", "Je n'ai pas encore d'heure d'arrivée.",
                            "Todavía no tengo hora de llegada."));
                    String say = (at != null ? "You'll arrive at " + at : "You're " + left + " away")
                            + (at != null && left != null ? ", " + left + " to go." : ".");
                    String words = dist == null || dist.isEmpty() ? null : dist.trim() + "|" + unitWords(units);
                    String spoken = at != null ? "You'll arrive at|" + clock12(new Date(eta)) + "." + (words != null ? " " + words + " to go." : "")
                            : "You're|" + words + " away.";
                    return new Answer(say).say(spoken).card("navi", dest == null || dest.isEmpty() ? "Destination" : dest, left == null ? "" : left + " to go", at == null ? "" : at);
                }
                if (state == 2) return new Answer(t("You've arrived.", "Vous êtes arrivé.", "Llegaste."));
            }
        } catch (Throwable t) {
            Log.i(Brain.TAG, "CarPlay route unavailable: " + t);
        } finally {
            if (c != null) c.close();
        }
        return new Answer(t("No route is set.", "Aucun itinéraire en cours.", "No hay ninguna ruta."));
    }

    /** The arrival in French: "Vous arriverez à 17:42. Encore 12 km.", the next turn: "Dans 300 m, tournez à gauche."
     *  (the turn as CarPlay words it, in the phone's language). Pieces said: "Vous arriverez à|17 h 42.|Il reste|12|kilomètres." */
    private Answer etaFr(Cursor c, Brain.Meaning m, String dest, long eta, String dist, int units) {
        String u = uniteFr(units);
        boolean turn = BrainFr.clean(m.text).matches("(?:.* )?(?:tourner|tourne|virage|etape|tournant)(?: .*)?");
        String next = turn ? nextManeuver() : null;
        if (turn && next != null && !next.isEmpty()) {
            String to = c.getString(c.getColumnIndex("to_next_text"));
            int tu = c.getInt(c.getColumnIndex("to_next_units"));
            String when = to == null || to.isEmpty() ? "" : "Dans " + virgule(to) + " " + uniteFr(tu) + ", ";
            String say = (when.isEmpty() ? "" : "Dans|" + virgule(to) + "|" + uniteMots(tu) + ",|") + lower(next) + ".";
            return new Answer(when + lower(next) + ".").say(say).card("navi", next, when.isEmpty() ? "" : virgule(to) + " " + uniteFr(tu), "");
        }
        String at = eta > 0 ? DateFormat.getTimeFormat(a).format(new Date(eta)) : null;
        String left = dist == null || dist.isEmpty() ? null : virgule(dist) + " " + u;
        if (at == null && left == null) return new Answer("Je n'ai pas encore d'heure d'arrivée.");
        String shown = at != null ? "Vous arriverez à " + at + "." + (left != null ? " Encore " + left + "." : "") : "Vous êtes à " + left + ".";
        String words = left == null ? null : virgule(dist.trim()) + "|" + uniteMots(units) + ".";
        String spoken = at != null ? "Vous arriverez à|" + heure(new Date(eta)) + "." + (words != null ? " Il reste|" + words : "")
                : "Vous êtes à|" + words;
        return new Answer(shown).say(spoken).card("navi", dest == null || dest.isEmpty() ? "Destination" : dest,
                left == null ? "" : "Encore " + left, at == null ? "" : at);
    }

    /** The arrival in Spanish: "Llegarás a las 5:42 p. m. Faltan 12 km.", the next turn: "En 300 m, gira a la
     *  izquierda." (the turn as CarPlay words it, in the phone's language). Pieces said:
     *  "Llegarás a las|5:42 p. m.|Faltan|12|kilómetros." */
    private Answer etaEs(Cursor c, Brain.Meaning m, String dest, long eta, String dist, int units) {
        String u = unidadEs(units);
        boolean turn = BrainEs.clean(m.text).matches("(?:.* )?(?:girar|giro|gira|doblar|doblo|dobla|vuelta|curva)(?: .*)?");
        String next = turn ? nextManeuver() : null;
        if (turn && next != null && !next.isEmpty()) {
            String to = c.getString(c.getColumnIndex("to_next_text"));
            int tu = c.getInt(c.getColumnIndex("to_next_units"));
            String when = to == null || to.isEmpty() ? "" : "En " + to.trim() + " " + unidadEs(tu) + ", ";
            String say = (when.isEmpty() ? "" : "En|" + ("1".equals(to.trim()) ? unidadUna(tu) : to.trim() + "|" + unidadPalabras(tu, to)) + ",|") + lower(next) + ".";
            return new Answer(when + lower(next) + ".").say(say).card("navi", next, when.isEmpty() ? "" : to.trim() + " " + unidadEs(tu), "");
        }
        String at = eta > 0 ? DateFormat.getTimeFormat(a).format(new Date(eta)) : null;
        String left = dist == null || dist.isEmpty() ? null : dist.trim() + " " + u;
        if (at == null && left == null) return new Answer("Todavía no tengo hora de llegada.");
        boolean uno = "1".equals(dist == null ? null : dist.trim());
        java.util.Calendar cal = java.util.Calendar.getInstance();
        if (eta > 0) cal.setTimeInMillis(eta);
        boolean one = eta > 0 && cal.get(java.util.Calendar.HOUR) == 1;
        String shown = at != null ? (oneOClock(at) ? "Llegarás a la " : "Llegarás a las ") + punto(at) + (left != null ? (uno ? " Falta " : " Faltan ") + left + "." : "")
                : "Estás a " + left + ".";
        String words = left == null ? null : uno ? unidadUna(units) + "." : dist.trim() + "|" + unidadPalabras(units, dist) + ".";
        String spoken = at != null ? (one ? "Llegarás a la|" : "Llegarás a las|") + hora(new Date(eta)) + (words != null ? "|" + (uno ? "Falta|" : "Faltan|") + words : "")
                : "Estás a|" + words;
        return new Answer(shown).say(spoken).card("navi", dest == null || dest.isEmpty() ? "Destino" : dest,
                left == null ? "" : (uno ? "Falta " : "Faltan ") + left, at == null ? "" : at);
    }

    /** One of a unit as said, the number agreeing with it: "un kilómetro", "una milla" (one piece; tts/phrases_es.py). */
    private static String unidadUna(int u) {
        switch (u) { case 0: return "un kilómetro"; case 1: return "una milla"; case 2: return "un metro"; case 3: return "una yarda"; case 4: return "un pie"; default: return ""; }
    }

    /** CarPlay's distance units as a Spanish screen shows them. */
    private static String unidadEs(int u) {
        switch (u) { case 0: return "km"; case 1: return "mi"; case 2: return "m"; case 3: return "yd"; case 4: return "ft"; default: return ""; }
    }

    /** ...and as said, singular for 1 (tts/phrases_es.py has each). */
    private static String unidadPalabras(int u, String n) {
        boolean one = "1".equals(n == null ? null : n.trim());
        switch (u) {
            case 0: return one ? "kilómetro" : "kilómetros"; case 1: return one ? "milla" : "millas"; case 2: return one ? "metro" : "metros";
            case 3: return one ? "yarda" : "yardas"; case 4: return one ? "pie" : "pies"; default: return "";
        }
    }

    /** CarPlay's distance units as a French screen shows them. */
    private static String uniteFr(int u) {
        switch (u) { case 0: return "km"; case 1: return "mi"; case 2: return "m"; case 3: return "verges"; case 4: return "pi"; default: return ""; }
    }

    /** ...and as said (tts/phrases_fr.py has each). */
    private static String uniteMots(int u) {
        switch (u) { case 0: return "kilomètres"; case 1: return "milles"; case 2: return "mètres"; case 3: return "verges"; case 4: return "pieds"; default: return ""; }
    }

    /** "12.5" as French writes it: "12,5". */
    private static String virgule(String n) { return n == null ? null : n.trim().replace('.', ','); }

    /** The description of the current maneuver (the provider marks it current = 1), or null. */
    private String nextManeuver() {
        Cursor c = null;
        try {
            c = a.getContentResolver().query(Uri.parse("content://dev.ccnc.home.carplay/maneuvers"), null, null, null, null);
            if (c == null) return null;
            int cur = c.getColumnIndex("current"), desc = c.getColumnIndex("description");
            while (c.moveToNext()) if (c.getInt(cur) == 1) { String d = c.getString(desc); return d == null || d.isEmpty() ? null : d; }
        } catch (Throwable t) {
            Log.i(Brain.TAG, "CarPlay maneuvers unavailable: " + t);
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    /** The screen is going: no late answers, no timers holding it. */
    void cancel() { main.removeCallbacksAndMessages(null); }

    private static String unitName(int u) {
        switch (u) { case 0: return "km"; case 1: return "miles"; case 2: return "metres"; case 3: return "yards"; case 4: return "feet"; default: return ""; }
    }

    /** 15 → "15th" (as tts/phrases.py writes the dates). */
    private static String ordinal(int d) {
        return d + (d % 100 >= 10 && d % 100 <= 20 ? "th" : d % 10 == 1 ? "st" : d % 10 == 2 ? "nd" : d % 10 == 3 ? "rd" : "th");
    }

    /** A distance unit as it's said. */
    private static String unitWords(String u) { return "km".equals(u) ? "kilometres" : u; }

    /** The time as the ready-made replies say it (12-hour, whatever the screen shows): "5:42 PM". */
    private static String clock12(Date d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        int h = c.get(java.util.Calendar.HOUR);
        return String.format(Locale.US, "%d:%02d %s", h == 0 ? 12 : h, c.get(java.util.Calendar.MINUTE),
                c.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM ? "AM" : "PM");
    }

    /** The weather service's condition codes 1..40, as said (as ccNC Weather shows them). */
    private static final String[] CONDITION = {"", "Clear", "Few clouds", "Broken clouds", "Overcast", "Cloudy, clearing later",
            "Clear, cloudy later", "Showers", "Showers", "Showers", "Rain", "Rain", "Rain", "Rain", "Rain",
            "Rain, clear later", "Rain, clear later", "Rain, clear later", "Snow", "Snow", "Snow", "Snow", "Snow",
            "Snow, clear later", "Snow, clear later", "Snow, clear later", "Sleet", "Sleet", "Sleet", "Sleet", "Sleet",
            "Sleet", "Sleet", "Sleet", "Sleet", "Sleet", "Sleet, clear later", "Sleet, clear later", "Sleet, clear later",
            "Thunderstorms", "Misty"};

    /** " Overcast." for a code, or the service's own words; "" for none. */
    private static String condition(int code, String shown) {
        String c = code >= 1 && code < CONDITION.length ? CONDITION[code] : shown;
        return c == null || c.isEmpty() ? "" : " " + c + ".";
    }

    /** "2 degrees" / "minus 5 degrees" in the unit the car shows (as WeatherFeed.Report.temp rounds). */
    private static String degrees(WeatherFeed.Report r, double c) {
        long t = r.fahrenheit ? Math.round(c * 1.8 + 32) : Math.round(c);
        return (t < 0 ? "minus " + (-t) : String.valueOf(t)) + " degrees";
    }

    private static String lower(String s) { return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1); }

    /** The car's own weather (the stock weather service): now, or tomorrow when asked. */
    private void weather(final Brain.Meaning m, final Done done) {
        final boolean[] answered = {false};
        final WeatherFeed[] feed = new WeatherFeed[1];
        final Runnable none = new Runnable() { @Override public void run() {
            if (answered[0]) return;
            answered[0] = true;
            feed[0].stop();
            done.answer(new Answer(t("The weather isn't available right now.", "La météo n'est pas disponible pour le moment.", "El pronóstico no está disponible ahora.")));
        } };
        feed[0] = new WeatherFeed(a, new WeatherFeed.Listener() {
            @Override public void onReport(final WeatherFeed.Report r) {
                main.post(new Runnable() { @Override public void run() {
                    if (answered[0]) return;
                    answered[0] = true;
                    main.removeCallbacks(none);
                    feed[0].stop();
                    done.answer(describe(r, m));
                } });
            }
        });
        main.postDelayed(none, 5000);
        feed[0].start();
    }

    /** The weather service's condition codes 1..40 in French (as CONDITION). */
    private static final String[] CONDITION_FR = {"", "Dégagé", "Quelques nuages", "Nuages épars", "Couvert",
            "Nuageux, puis éclaircies", "Dégagé, puis nuageux", "Averses", "Averses", "Averses", "Pluie", "Pluie", "Pluie",
            "Pluie", "Pluie", "Pluie, puis éclaircies", "Pluie, puis éclaircies", "Pluie, puis éclaircies", "Neige", "Neige",
            "Neige", "Neige", "Neige", "Neige, puis éclaircies", "Neige, puis éclaircies", "Neige, puis éclaircies", "Grésil",
            "Grésil", "Grésil", "Grésil", "Grésil", "Grésil", "Grésil", "Grésil", "Grésil", "Grésil", "Grésil, puis éclaircies",
            "Grésil, puis éclaircies", "Grésil, puis éclaircies", "Orages", "Brumeux"};

    /** The weather service's condition codes 1..40 in Spanish (as CONDITION; tts/phrases_es.py CONDITIONS). */
    private static final String[] CONDITION_ES = {"", "Despejado", "Algunas nubes", "Nubes dispersas", "Nublado",
            "Nublado, despejando más tarde", "Despejado, nublado más tarde", "Chubascos", "Chubascos", "Chubascos", "Lluvia",
            "Lluvia", "Lluvia", "Lluvia", "Lluvia", "Lluvia, despejando más tarde", "Lluvia, despejando más tarde",
            "Lluvia, despejando más tarde", "Nieve", "Nieve", "Nieve", "Nieve", "Nieve", "Nieve, despejando más tarde",
            "Nieve, despejando más tarde", "Nieve, despejando más tarde", "Aguanieve", "Aguanieve", "Aguanieve", "Aguanieve",
            "Aguanieve", "Aguanieve", "Aguanieve", "Aguanieve", "Aguanieve", "Aguanieve", "Aguanieve, despejando más tarde",
            "Aguanieve, despejando más tarde", "Aguanieve, despejando más tarde", "Tormentas", "Neblina"};

    private static String conditionEs(int code, String shown) {
        String c = code >= 1 && code < CONDITION_ES.length ? CONDITION_ES[code] : shown;
        return c == null ? "" : c;
    }

    /** "2 grados" / "1 grado" / "menos 5 grados", in the unit the car shows. */
    private static String grados(WeatherFeed.Report r, double c) {
        long t = r.fahrenheit ? Math.round(c * 1.8 + 32) : Math.round(c);
        return (t < 0 ? "menos " + (-t) : String.valueOf(t)) + (Math.abs(t) == 1 ? " grado" : " grados");
    }

    /** The weather in Spanish: "Hace 2°, nublado." / "Mañana: nublado, máxima de 5°, mínima de -2°." */
    private static Answer describeEs(WeatherFeed.Report r, Brain.Meaning m) {
        String place = r.place.isEmpty() ? "Clima" : r.place;
        String asked = BrainEs.clean(m.text).replaceAll("(?:^| )(?:esta|la|por la|en la) manana(?= |$)", " ");   // this morning
        if (asked.matches("(?:.* )?manana(?: .*)?") && r.days.size() > 1) {
            WeatherFeed.Day d = r.days.get(1);   // ASSUMPTION as describe(): the list starts with today
            String cond = conditionEs(d.code, d.condition);
            String shown = "Mañana: " + (cond.isEmpty() ? "" : cond.toLowerCase(SPANISH) + ", ") + "máxima de " + r.temp(d.maxC)
                    + ", mínima de " + r.temp(d.minC) + ".";
            String spoken = "Mañana." + (cond.isEmpty() ? "" : " " + cond + ".") + " Máxima de|" + grados(r, d.maxC) + "."
                    + " Mínima de|" + grados(r, d.minC) + ".";
            return new Answer(shown).say(spoken).card("weather", place + " · Mañana", cond, r.temp(d.maxC));
        }
        if (!r.hasTemp()) return new Answer("El pronóstico no está disponible ahora.");
        String cond = conditionEs(r.code, r.condition);
        long rain = !Double.isNaN(r.rain) && r.rain >= 40 ? Math.round(r.rain) : -1;
        String shown = "Hace " + r.temp(r.tempC) + (cond.isEmpty() ? "" : ", " + cond.toLowerCase(SPANISH)) + "."
                + (rain >= 0 ? " Probabilidad de lluvia: " + rain + " %." : "");
        String spoken = "Hace|" + grados(r, r.tempC) + "." + (cond.isEmpty() ? "" : " " + cond + ".")
                + (rain >= 0 ? " Hay un " + rain + " por ciento de probabilidad de lluvia." : "");
        return new Answer(shown).say(spoken).card("weather", place, cond, r.temp(r.tempC));
    }

    /** The condition in French for a code, or the service's own words; "" for none. */
    private static String conditionFr(int code, String shown) {
        String c = code >= 1 && code < CONDITION_FR.length ? CONDITION_FR[code] : shown;
        return c == null ? "" : c;
    }

    /** "2 degrés" / "1 degré" / "moins 5 degrés", in the unit the car shows. */
    private static String degres(WeatherFeed.Report r, double c) {
        long t = r.fahrenheit ? Math.round(c * 1.8 + 32) : Math.round(c);
        return (t < 0 ? "moins " + (-t) : String.valueOf(t)) + (Math.abs(t) < 2 ? " degré" : " degrés");
    }

    /** The weather in French: "Il fait 2°, couvert." / "Demain : couvert, maximum 5°, minimum -2°." */
    private static Answer describeFr(WeatherFeed.Report r, Brain.Meaning m) {
        String place = r.place.isEmpty() ? "Météo" : r.place;
        if (BrainFr.clean(m.text).matches("(?:.* )?demain(?: .*)?") && r.days.size() > 1) {
            WeatherFeed.Day d = r.days.get(1);   // ASSUMPTION as describe(): the list starts with today
            String cond = conditionFr(d.code, d.condition);
            String shown = "Demain : " + (cond.isEmpty() ? "" : cond.toLowerCase(Locale.FRENCH) + ", ") + "maximum " + r.temp(d.maxC)
                    + ", minimum " + r.temp(d.minC) + ".";
            String spoken = "Demain." + (cond.isEmpty() ? "" : " " + cond + ".") + " Maximum de|" + degres(r, d.maxC) + "."
                    + " Minimum de|" + degres(r, d.minC) + ".";
            return new Answer(shown).say(spoken).card("weather", place + " · Demain", cond, r.temp(d.maxC));
        }
        if (!r.hasTemp()) return new Answer("La météo n'est pas disponible pour le moment.");
        String cond = conditionFr(r.code, r.condition);
        long rain = !Double.isNaN(r.rain) && r.rain >= 40 ? Math.round(r.rain) : -1;
        String shown = "Il fait " + r.temp(r.tempC) + (cond.isEmpty() ? "" : ", " + cond.toLowerCase(Locale.FRENCH)) + "."
                + (rain >= 0 ? " Risque de pluie : " + rain + " %." : "");
        String spoken = "Il fait|" + degres(r, r.tempC) + "." + (cond.isEmpty() ? "" : " " + cond + ".")
                + (rain >= 0 ? " Risque de pluie de " + rain + " pour cent." : "");
        return new Answer(shown).say(spoken).card("weather", place, cond, r.temp(r.tempC));
    }

    private static Answer describe(WeatherFeed.Report r, Brain.Meaning m) {
        if (VoiceFiles.FR.equals(m.lang)) return describeFr(r, m);
        if (VoiceFiles.ES.equals(m.lang)) return describeEs(r, m);
        String t = m.text.toLowerCase(Locale.US);
        String place = r.place.isEmpty() ? "Weather" : r.place;
        if (t.contains("tomorrow") && r.days.size() > 1) {
            // ASSUMPTION: the forecast list starts with today (unconfirmed on the car)
            WeatherFeed.Day d = r.days.get(1);
            String cond = d.condition.isEmpty() ? "" : d.condition.toLowerCase(Locale.US);
            String say = "Tomorrow: " + (cond.isEmpty() ? "" : cond + ", ") + "a high of " + r.temp(d.maxC) + " and a low of " + r.temp(d.minC) + ".";
            String spoken = "Tomorrow." + condition(d.code, d.condition) + " A high of|" + degrees(r, d.maxC) + "." + " A low of|" + degrees(r, d.minC) + ".";
            return new Answer(say).say(spoken).card("weather", place + " · Tomorrow", d.condition, r.temp(d.maxC));
        }
        if (!r.hasTemp()) return new Answer("The weather isn't available right now.");
        String cond = r.condition.isEmpty() ? "" : " and " + r.condition.toLowerCase(Locale.US);
        String rain = !Double.isNaN(r.rain) && r.rain >= 40 ? " There's a " + Math.round(r.rain) + "% chance of rain." : "";
        String spoken = "It's|" + degrees(r, r.tempC) + "." + condition(r.code, r.condition)
                + (rain.isEmpty() ? "" : " There's a " + Math.round(r.rain) + " percent chance of rain.");
        return new Answer("It's " + r.temp(r.tempC) + cond + "." + rain).say(spoken).card("weather", place, r.condition, r.temp(r.tempC));
    }
}
