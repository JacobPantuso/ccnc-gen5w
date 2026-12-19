package dev.ccnc.voice;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import java.io.File;

/**
 * Voice's big files (the speech model and the ready-made replies) ship as files of its NEMESIS package (ccnc.voice,
 * livepatch/gen5w/voice), not in the app: NEMESIS keeps an installed package's files at /data/nemesis/apps/<id>/
 * (readable by apps; on /oem_data with NEMESIS's storage feature, which the package requires), so Voice reads them
 * there and /data only holds the small app. A build for testing over adb (car-test.sh, the emulator) still carries
 * them in its assets instead. Turning ccNC Voice off in ccNC Setup (ccNC System Changes) uninstalls the package: app and files go.
 */
final class VoiceFiles {
    private VoiceFiles() {}

    /** ccnc.voice = the package id (dev.ccnc.common.SystemChanges.VOICE_ID). */
    static final String DIR = "/data/nemesis/apps/ccnc.voice/files/voice";
    /** A language pack's files: ccnc.voice.<language> (livepatch/gen5w/mkvoicelang.sh, VOICE_LANG=fr or es), which depends on ccnc.voice
     *  and ships only files, laid out as Voice's own: vosk/ (the speech model and grammar.json), brain/brain.bin (the
     *  intent model) and tts/ (the reply bank). */
    static final String PACK_DIR = "/data/nemesis/apps/ccnc.voice.%s/files/voice";
    static final String EN = "en", FR = "fr", ES = "es";
    /** The languages a pack can add. */
    static final String[] PACKS = {FR, ES};

    private static boolean said;

    /** The language Voice works in: the unit's, when its pack is installed (ccnc.voice.fr, ccnc.voice.es); else English,
     *  which is built in. Looked at each time Voice opens, so a pack installed or removed counts from the next open. */
    static String lang(Context c) {
        // the current configuration, not Locale.getDefault(), which a running Voice may still hold from its start
        @SuppressWarnings("deprecation")
        java.util.Locale l = c.getApplicationContext().getResources().getConfiguration().locale;
        String unit = (l != null ? l : java.util.Locale.getDefault()).getLanguage();
        String use = EN;
        for (String p : PACKS) {
            if (!p.equals(unit)) continue;
            File v = dir(c, p, "vosk");
            if (v != null && new File(v, "am/final.mdl").isFile() && dir(c, p, "brain") != null) use = p;
        }
        return use;
    }

    /** Voice's own copy of one part ("vosk", "tts"), or null when it isn't there (or can't be read). */
    static File dir(Context c, String part) { return dir(c, EN, part); }

    /** One part of a language's files: English from ccnc.voice, another language from its pack; null when it isn't
     *  there (or can't be read). A debuggable build (the emulator, which has no NEMESIS) also takes a copy in its own
     *  files: files/test-voice for English, files/test-voice-<lang> for a pack's language (run-as cp). */
    static File dir(Context c, String lang, String part) {
        boolean en = EN.equals(lang);
        String base = en ? DIR : String.format(PACK_DIR, lang);
        File d = new File(base, part);
        String[] list = d.list();
        if (list != null && list.length > 0) return d;
        if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            File t = new File(c.getFilesDir(), (en ? "test-voice/" : "test-voice-" + lang + "/") + part);
            String[] l = t.list();
            if (l != null && l.length > 0) return t;
        }
        if (!said && new File(base).exists()) {   // there, but not for this app (the unit's security rules?)
            said = true;
            Log.w(Brain.TAG, "voice files: " + base + " is there but " + part + " can't be read");
        }
        return null;
    }
}
