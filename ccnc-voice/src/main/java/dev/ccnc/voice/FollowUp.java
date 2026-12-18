package dev.ccnc.voice;

import android.content.Context;

import java.util.Arrays;
import java.util.List;

/**
 * Follow-ups: a sentence that leans on the command before it. After "heat my seat": "higher", "a bit more", "turn it
 * off", "and the passenger", "the other one too". After "set the temperature to 21": "make it 22", "warmer". After
 * "open my window": "close it", "halfway". The model reads such a sentence as "follow" (model/phrases.py); here it gets
 * the last command's action and seat, with what the new sentence changes. A full command keeps its own meaning (a seat, side
 * or window not said is the driver's, as in 1.0.0; the owner's call), except a few that only make sense after a seat
 * or the fan: "warmer" / "cooler" right after a seat command are that seat (English), "heat it up" and "turn off the
 * heat" right after the seat heat too, and "put it on 2" after a seat or the fan is its level.
 *
 * Only the last command is kept: its action, side, level, window and so on, a few numbers, for KEEP_MS. Voice asks
 * rather than guesses when there is nothing to lean on ("What should I change?"), or when the sentence can't pick one
 * ("the other one" after both seats: "Which seat?"); the answer then completes the question's command.
 * Main thread (Brain.understand, Act.run).
 */
final class FollowUp {
    /** How long a command can be followed up: through Voice's own follow-up listening, or the wheel button pressed
     *  again soon after ("higher" a moment later). Past it a follow-up is asked about, never guessed. */
    static final long KEEP_MS = 45000;

    /** What Voice asks back (Meaning.ask): what to change, which seat, which window. */
    static final String ASK_CHANGE = "change", ASK_SEAT = "seat", ASK_WINDOW = "window";

    /** Commands a follow-up can lean on. */
    private static final List<String> KEPT = Arrays.asList("seat.heat", "seat.vent", "wheel.heat", "climate.temp_set",
            "climate.warmer", "climate.cooler", "climate.fan_up", "climate.fan_down", "climate.ac", "climate.power",
            "climate.defrost", "climate.sync", "climate.driver_only", "climate.mode", "window.open", "window.close",
            "ambient.color");

    // the last command (null: none)
    private static String intent, side, lang;
    private static int level, step, windows, windowCmd;
    private static Boolean on;
    private static float number = Float.NaN;
    private static long at;

    private FollowUp() {}

    /** Added to the clock: test/run.sh moves time on to see a command forgotten. */
    static long skewMs;

    private static long now() { return System.nanoTime() / 1000000L + skewMs; }

    /** Forgets the last command (tests; a new language). */
    static synchronized void clear() { intent = null; }

    /** Carried out or asked about: a command the next sentence may lean on. Any other request ends the last one;
     *  a sentence not understood keeps it, to be said again. */
    static synchronized void remember(Brain.Meaning m) {
        if (m.ask != null) {   // asked back: the command asked about stays as it was, for the answer
            if (intent != null && intent.equals(m.intent)) at = now();
            return;
        }
        if (KEPT.contains(m.intent)) {
            intent = m.intent; side = m.side; lang = m.lang; level = m.level; step = m.step; on = m.on; number = m.number;
            windows = m.windows; windowCmd = m.windowCmd;
            at = now();
        } else if (!"follow".equals(m.intent) && !"other".equals(m.intent)) intent = null;
    }

    private static boolean fresh(String l) { return intent != null && now() - at <= KEEP_MS && l.equals(lang); }

    // ---- words, in the sentence's language (cleaned as its Brain cleans: no accents, no apostrophes) ----

    private static boolean has(String padded, String... any) {
        for (String a : any) if (padded.contains(" " + a + " ")) return true;
        return false;
    }

    private static String cleaned(Brain.Meaning m) {
        String s = VoiceFiles.FR.equals(m.lang) ? BrainFr.clean(m.text) : VoiceFiles.ES.equals(m.lang) ? BrainEs.clean(m.text) : Brain.clean(m.text);
        return " " + s + " ";
    }

    /** "the other one", "l'autre", "el otro". */
    private static boolean other(String t) { return has(t, "other", "autre", "otro", "otra"); }

    /** A window closing: "close it", "roll it up", "ferme-la", "ciérrala". */
    private static boolean closing(String t) {
        return has(t, "close", "shut", "up", "raise", "closed", "ferme", "fermer", "referme", "remonte", "monte", "cierra",
                "cerrar", "cierrala", "cierralo", "cierralas", "cierralos", "sube", "subela", "subelas");
    }

    /** A window opening: "open it", "roll it down", "halfway", "ouvre-la", "ábrela". */
    private static boolean opening(String t) {
        return has(t, "open", "down", "lower", "crack", "ouvre", "ouvrir", "baisse", "descends", "entrouvre", "abre", "abrir",
                "abrela", "abrelo", "abrelas", "abrelos", "baja", "bajala", "bajalas");
    }

    /** "more", "further", "all the way": a window opened further. */
    private static boolean further(String t) {
        return has(t, "more", "further", "all the way", "plus", "encore", "completement", "mas", "toda", "todo", "completamente");
    }

    /** A temperature a cabin is set to. */
    static boolean setpoint(float n) { return !Float.isNaN(n) && (n >= 14 && n <= 32 || n >= 57 && n <= 90); }

    // ---- the meaning ----

    /** Gives a follow-up the last command's meaning, or asks; lets a full command lean on the last one. After slots(). */
    static synchronized void resolve(Context c, Brain.Meaning m) {
        String t = cleaned(m);
        boolean fresh = fresh(m.lang);
        if ("follow".equals(m.intent)) {
            if (m.confidence < Brain.SURE) return;
            if (!fresh) {
                if (setpoint(m.number)) m.intent = "climate.temp_set";   // "twenty two" on its own
                else m.ask = ASK_CHANGE;
                return;
            }
            follow(c, m, t);
        } else if (fresh && m.confidence >= Brain.SURE) lean(c, m, t);
        // a window command keeps which windows and how far, for the next sentence
        if (m.intent.startsWith("window.")) {
            if (m.windows == 0) m.windows = Windows.which(c, t);
            if (m.windowCmd == 0) m.windowCmd = Windows.amount(t, "window.open".equals(m.intent));
        }
    }

    /** A full command, read with the last one in mind. */
    private static void lean(Context c, Brain.Meaning m, String t) {
        // a small number after a seat or the fan ("put it on 2", "set it to 5") is its level, not a temperature
        if (m.intent.equals("climate.temp_set") && !Float.isNaN(m.number) && !setpoint(m.number) && m.number >= 1 && m.number <= 8
                && (intent.startsWith("seat.") || intent.startsWith("climate.fan_")) && !has(t, "temperature", "temp", "degrees")) {
            follow(c, m, t);
            return;
        }
        boolean seat = intent.startsWith("seat.");
        boolean en = VoiceFiles.EN.equals(m.lang);
        // "turn off the heat" right after the seat heat: the seat's, not the climate (no climate, heater or air said)
        if (en && intent.equals("seat.heat") && m.intent.equals("climate.power") && Boolean.FALSE.equals(m.on)
                && has(t, "heat", "heating") && !has(t, "climate", "heater", "hvac", "everything", "air", "ac", "a c", "fan", "cabin", "car")) {
            m.intent = intent; m.side = side; m.sideSaid = true; m.level = 0; m.step = 0;
            return;
        }
        // "warmer" / "a bit cooler" / "heat it up" right after a seat command: that seat (no "I'm", no cabin, no
        // temperature said; "heat" only after the seat heat)
        if (seat && en && (m.intent.equals("climate.warmer") || m.intent.equals("climate.cooler"))
                && !m.sideSaid && !has(t, "i", "im", "me", "its", "it is", "in here", "cabin", "car", "temperature", "temp",
                "degrees", "degree", "air", "cold", "hot", "freezing", "chilly", "side", "passenger")
                && !(has(t, "heat", "heating") && !intent.equals("seat.heat"))) {
            boolean warmer = m.intent.equals("climate.warmer");
            m.step = intent.equals("seat.heat") == warmer ? 1 : -1;   // a cooled seat gets cooler with more air
            m.intent = intent; m.side = side; m.level = 0; m.on = null;
            m.sideSaid = true;
            return;
        }
    }

    /** A follow-up ("follow"): the last command with what this sentence changes. */
    private static void follow(Context c, Brain.Meaning m, String t) {
        // "the other one", "that one too": not level one
        if (m.number == 1f && has(t, "other one", "this one", "that one", "one too", "one as well")) {
            m.number = Float.NaN;
            if (m.level == 1) m.level = 0;
        }
        boolean valueSaid = m.level > 0 || m.step != 0 || m.on != null || !Float.isNaN(m.number);
        boolean other = other(t);
        String newSide = m.sideSaid ? m.side : null;
        if (other) {
            newSide = "driver".equals(side) ? "passenger" : "passenger".equals(side) ? "driver" : null;
            if (newSide == null && !intent.startsWith("window.")) {   // after both seats or the rear: which one?
                m.intent = intent; m.ask = ASK_SEAT;
                return;
            }
        }
        boolean sideOnly = (newSide != null || other) && !valueSaid;

        if (intent.startsWith("seat.") || intent.equals("wheel.heat")) {
            // a seat named after the wheel ("and the passenger"): that seat's heat, as the wheel was
            String to = intent.equals("wheel.heat") ? (newSide != null || has(t, "seat", "seats", "siege", "asiento") ? "seat.heat" : intent) : intent;
            m.intent = to;
            if (to.equals("wheel.heat")) {
                if (m.on == null) {
                    if (m.step > 0 || m.level > 0) m.on = Boolean.TRUE;
                    else if (m.step < 0) m.on = Boolean.FALSE;
                    else { m.ask = ASK_CHANGE; return; }
                }
                return;
            }
            m.side = newSide != null ? newSide : intent.equals("wheel.heat") ? "driver" : side;   // "and my seat": the driver's
            m.sideSaid = true;
            if (!valueSaid) { m.level = level; m.step = step; m.on = on; }   // "and the passenger": the same again
            if (!Float.isNaN(m.number) && m.level == 0) m.level = Math.max(1, Math.min(3, Math.round(m.number)));   // "put it on 2"
            return;
        }

        if (intent.equals("climate.temp_set") || intent.equals("climate.warmer") || intent.equals("climate.cooler")) {
            m.side = newSide != null ? newSide : side;
            m.sideSaid = true;
            if (other && newSide == null) { m.ask = ASK_CHANGE; return; }
            if (setpoint(m.number)) { m.intent = "climate.temp_set"; return; }
            if (m.step > 0 || m.step < 0) { m.intent = m.step > 0 ? "climate.warmer" : "climate.cooler"; m.number = Float.NaN; return; }
            if (m.on != null && newSide == null) { m.intent = "climate.power"; return; }   // "turn it off"
            if (sideOnly) {   // "and the passenger": the same setpoint or step
                m.intent = intent; m.number = number; m.step = step;
                return;
            }
            m.intent = intent; m.ask = ASK_CHANGE;
            return;
        }

        if (intent.equals("climate.fan_up") || intent.equals("climate.fan_down")) {
            float n = m.number;   // "level 5", "put it on 3"
            if (Float.isNaN(n)) {
                if (has(t, "max", "maximum", "highest", "high", "full", "all the way up", "fort", "au maximum", "a fond", "alto", "al maximo", "a tope")) n = 8;
                else if (has(t, "low", "lowest", "min", "minimum", "faible", "au minimum", "bajo", "al minimo")) n = 1;
                else if (has(t, "medium", "moyen", "moyenne", "medio")) n = 4;
            }
            if (!Float.isNaN(n) && n >= 1 && n <= 8) { m.intent = "climate.fan_up"; m.number = n; return; }
            if (m.step != 0) { m.intent = m.step > 0 ? "climate.fan_up" : "climate.fan_down"; m.number = Float.NaN; return; }
            if (m.on != null) { m.intent = "climate.power"; return; }
            m.intent = intent; m.ask = ASK_CHANGE;
            return;
        }

        if (intent.startsWith("window.")) {
            boolean close = closing(t), open = !close && (opening(t) || Windows.amountSaid(t) || further(t) || m.step > 0);
            int mask = windows;
            if (other) {
                mask = windows == Windows.DRIVER ? Windows.PASSENGER : windows == Windows.PASSENGER ? Windows.DRIVER : 0;
                if (mask == 0) { m.intent = intent; m.ask = ASK_WINDOW; return; }
            } else if (Windows.names(t) || newSide != null) mask = Windows.which(c, t);
            m.windows = mask;
            if (!close && !open) {
                if (Windows.names(t) || other) {   // "and the passenger": the same again
                    m.intent = intent; m.windowCmd = windowCmd;
                    return;
                }
                m.intent = intent; m.ask = ASK_CHANGE;
                return;
            }
            m.intent = close ? "window.close" : "window.open";
            if (close) { m.windowCmd = Windows.amount(t, false); return; }
            if (Windows.amountSaid(t) && !(further(t) && intent.equals("window.open"))) m.windowCmd = Windows.amount(t, true);
            else if (intent.equals("window.open") && further(t)) m.windowCmd = Windows.further(windowCmd);   // "a bit more"
            else m.windowCmd = Windows.amount(t, true);
            return;
        }

        if (intent.equals("ambient.color")) {
            m.intent = intent;
            if (m.colour == null) m.ask = ASK_CHANGE;
            return;
        }

        // the climate's switches (A/C, defrost, sync, driver only, the climate itself): on or off again
        m.intent = intent;
        if (m.on == null || intent.equals("climate.mode")) m.ask = ASK_CHANGE;
    }
}
