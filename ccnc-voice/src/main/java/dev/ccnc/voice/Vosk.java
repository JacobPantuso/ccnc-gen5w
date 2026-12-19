package dev.ccnc.voice;

import android.util.Log;

/**
 * Vosk, the offline speech recogniser (Apache 2.0, alphacephei.com), through jni/ccncvosk.c. Handles are native
 * pointers (0 = none); call everything from one thread.
 */
final class Vosk {
    private static Boolean loaded;

    /** Loads the native libraries once: false when this build has none or they won't load on this unit. */
    static synchronized boolean load() {
        if (loaded == null) {
            try {
                System.loadLibrary("vc");        // what Android 4.4 lacks; libvosk.so asks for it by name
                System.loadLibrary("vosk");
                System.loadLibrary("ccncvosk");
                logLevel(-1);                    // errors only
                loaded = true;
            } catch (Throwable t) {
                Log.e(Brain.TAG, "speech recognition unavailable", t);
                loaded = false;
            }
        }
        return loaded;
    }

    static native void logLevel(int level);
    static native long model(String path);
    static native void freeModel(long model);
    /** grammar: a JSON list of phrases, or null for every word the model knows */
    static native long recognizer(long model, float rate, String grammar);
    /** Feeds n samples (16-bit mono): true once the speaker has stopped, and result() holds the sentence. */
    static native boolean accept(long rec, short[] samples, int n);
    static native String partial(long rec);
    static native String result(long rec);
    static native String finalResult(long rec);
    static native void reset(long rec);
    static native void free(long rec);

    private Vosk() { }
}
