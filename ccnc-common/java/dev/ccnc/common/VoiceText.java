package dev.ccnc.common;

import android.content.Intent;

import java.util.Locale;

/**
 * The language of ccNC Voice's replies, for the apps that answer its commands (each VoiceReceiver) and for Voice
 * itself. Voice sends the language it heard in ("lang": "en", "fr" or "es") with every command; without it (an older
 * Voice), the unit's language counts. Each reply is written once per language at the line that makes it:
 *
 *     VoiceText.use(intent);   // on the thread that builds the reply
 *     say = VoiceText.t("I've turned the A/C on.", "J'ai allumé l'air climatisé.", "Encendí el aire acondicionado.");
 *
 * English, French and Spanish (Latin American, informal "tú"). The French and Spanish are careful first passes, to be
 * checked by native speakers. Voice says them from the ccnc.voice.fr / ccnc.voice.es pack's bank
 * (ccnc-voice/tts/phrases_fr.py, phrases_es.py): keep them in step.
 */
public final class VoiceText {
    private VoiceText() {}

    public static final String EN = "en", FR = "fr", ES = "es";

    private static final ThreadLocal<String> LANG = new ThreadLocal<String>();

    /** One of EN, FR, ES for a language tag ("fr-CA", "es", "es-419"); English for anything else. */
    public static String of(String tag) {
        if (tag == null) return EN;
        if (tag.startsWith("fr")) return FR;
        if (tag.startsWith("es")) return ES;
        return EN;
    }

    /** The language for a command: its "lang" extra, else the unit's language. */
    public static String lang(Intent i) {
        String l = i == null ? null : i.getStringExtra("lang");
        return of(l != null ? l : Locale.getDefault().getLanguage());
    }

    /** The replies built on this thread are in the command's language (lang(i)). */
    public static void use(Intent i) { LANG.set(lang(i)); }

    /** The replies built on this thread are in this language (EN, FR or ES). */
    public static void use(String lang) { LANG.set(of(lang)); }

    /** The language of the replies built on this thread (use()); the unit's language if use() wasn't called. */
    public static String lang() {
        String l = LANG.get();
        return l != null ? l : of(Locale.getDefault().getLanguage());
    }

    /** French for the replies built on this thread. */
    public static boolean fr() { return FR.equals(lang()); }

    /** Spanish for the replies built on this thread. */
    public static boolean es() { return ES.equals(lang()); }

    /** The reply in this thread's language. */
    public static String t(String en, String fr, String es) { return t(lang(), en, fr, es); }

    /** The reply in this language. */
    public static String t(String lang, String en, String fr, String es) {
        String l = of(lang);
        return FR.equals(l) ? fr : ES.equals(l) ? es : en;
    }
}
