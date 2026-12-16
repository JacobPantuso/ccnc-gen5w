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

    private static boolean said;

    /** The package's copy of one part ("vosk", "tts"), or null when it isn't there (or can't be read). A debuggable
     *  build (the emulator, which has no NEMESIS) also takes a copy in its own files: files/test-voice (run-as cp). */
    static File dir(Context c, String part) {
        File d = new File(DIR, part);
        String[] list = d.list();
        if (list != null && list.length > 0) return d;
        if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            File t = new File(c.getFilesDir(), "test-voice/" + part);
            String[] l = t.list();
            if (l != null && l.length > 0) return t;
        }
        if (!said && new File(DIR).exists()) {   // there, but not for this app (the unit's security rules?)
            said = true;
            Log.w(Brain.TAG, "voice files: " + DIR + " is there but " + part + " can't be read");
        }
        return null;
    }
}
