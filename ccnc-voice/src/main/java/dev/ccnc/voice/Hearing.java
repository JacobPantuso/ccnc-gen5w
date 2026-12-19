package dev.ccnc.voice;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;

/**
 * Hearing: the microphone into Vosk, on the head unit itself (nothing is recorded to storage or sent anywhere). The
 * model (about 70 MB) is read from the ccNC Voice package's files (VoiceFiles); a build for testing over adb carries
 * it in its assets instead and unpacks it into its files on first use, once per app version.
 *
 * The recogniser listens for ccNC's own phrases (assets/vosk/grammar.json, written by model/grammar.py), which keeps
 * it accurate in a noisy car. A place name isn't in that list, so for a navigation search the same audio is heard
 * again with every word the model knows (hearAgain).
 *
 * All Vosk calls run on one background thread; the listener is called on the main thread.
 */
final class Hearing {
    interface Listener {
        /** Status above the words: "Getting ready" while the model loads, null once listening. */
        void status(String s);
        void level(float level);
        void partial(String words);
        /** The sentence, and its audio (for hearAgain). */
        void heard(String text, short[] audio);
        /** Nothing came of it: NOT_HEARD, NOT_INSTALLED or NO_MIC. */
        void nothing(int why);
    }
    interface Again { void heard(String text); }

    static final int NOT_HEARD = 0, NOT_INSTALLED = 1, NO_MIC = 2;
    private static final int RATE = 16000;
    private static final long SILENT_MS = 7000, LONGEST_MS = 12000;
    private static final String MODEL_DIR = "vosk", MARK = ".ccnc-unpacked", LOADING = "vosk-loading";

    // one model for the life of the process: loading it takes seconds
    private static HandlerThread thread;
    private static Handler worker;
    private static long model, commands, open;
    private static String loadedLang;   // the language of model, commands and open (VoiceFiles.EN, FR, ES)
    private static boolean broken;   // the libraries won't load or crashed loading the model: don't try again

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile int session;   // a newer start() or stop() ends the current one
    private volatile int again;     // a newer start() or close() drops a hearAgain still running
    /** The microphone's first lead ms are heard as silence: Voice's listening sound is playing then. */
    volatile int lead;
    /** No speech for this long (ms): NOT_HEARD. Shorter for a follow-up, which nobody may want. */
    volatile long silentMs = SILENT_MS;
    /** The language to hear (VoiceFiles.lang): English is Voice's own model, another its pack's. A change loads the
     *  other model at the next listen (the one before is freed: two don't fit the unit's memory). */
    volatile String lang = VoiceFiles.EN;

    Hearing(Context c) {
        app = c.getApplicationContext();
        synchronized (Hearing.class) {
            if (thread == null) {
                thread = new HandlerThread("ccncVoiceHear");
                thread.start();
                worker = new Handler(thread.getLooper());
            }
        }
    }

    /** Listens for one sentence. Ends any earlier listening. wav: a 16 kHz mono 16-bit WAV file to hear instead of the
     *  microphone (debug builds only, for testing on an emulator), else null. */
    void start(final Listener l, final File wav) {
        final int s = ++session;
        again++;
        worker.post(new Runnable() { @Override public void run() { listen(s, l, wav); } });
    }

    /** Loads the model now, at background priority, without listening (Voice getting ready after the unit starts);
     *  then calls back on the main thread. */
    void prepare(final Runnable then) {
        worker.post(new Runnable() { @Override public void run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            try { ready(-1, null); } catch (Throwable t) { Log.w(Brain.TAG, "getting ready failed", t); }
            finally { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DEFAULT); }
            main.post(then);
        } });
    }

    /** Stops listening (no more calls to the listener). */
    void stop() { session++; }

    /** The screen is going away: stop listening and drop any hearAgain. */
    void close() { session++; again++; }

    /** The same audio again, with the model's whole vocabulary (for place names). Calls back with null if it can't. */
    void hearAgain(final short[] audio, final Again a) {
        final int s = again;
        worker.post(new Runnable() { @Override public void run() {
            String text = null;
            try {
                if (model != 0 && open == 0) open = Vosk.recognizer(model, RATE, null);
                if (open != 0) {
                    Vosk.reset(open);
                    short[] buf = new short[RATE / 10];
                    for (int i = 0; i < audio.length && s == again; i += buf.length) {
                        int n = Math.min(buf.length, audio.length - i);
                        System.arraycopy(audio, i, buf, 0, n);
                        if (Vosk.accept(open, buf, n)) {   // a pause mid-sentence ends a part: keep what came before
                            String part = text(Vosk.result(open), "text", false);
                            if (!part.isEmpty()) text = text == null ? part : text + " " + part;
                        }
                    }
                    String last = text(Vosk.finalResult(open), "text", false);
                    if (!last.isEmpty()) text = text == null ? last : text + " " + last;
                }
            } catch (Throwable t) {
                Log.e(Brain.TAG, "hearing again failed", t);
            }
            final String result = text;
            main.post(new Runnable() { @Override public void run() { if (s == again) a.heard(result); } });
        } });
    }

    // ---- on the worker thread ----

    private boolean ready(int s, Listener l) {
        String want = lang;
        if (commands != 0 && want.equals(loadedLang)) return true;
        if (broken) return false;
        if (model != 0) {   // the other language's model: freed first
            Log.i(Brain.TAG, "speech recognition: " + loadedLang + " -> " + want);
            if (open != 0) Vosk.free(open);
            if (commands != 0) Vosk.free(commands);
            Vosk.freeModel(model);
            open = commands = model = 0;
            loadedLang = null;
        }
        status(s, l, dev.ccnc.common.VoiceText.t(want, "Getting ready", "Je me prépare", "Preparándome"));
        // a mark kept only while native code starts. Still there means the start was cut short: a crash, or the power going
        // off mid-start. Two in a row for this app version and it stays off until the app is updated.
        File loading = new File(app.getFilesDir(), LOADING);
        try {
            String stamp = stamp(), last = read(loading);
            int tries = last != null && last.startsWith(stamp + "#") ? Integer.parseInt(last.substring(stamp.length() + 1).trim()) : 0;
            if (tries >= 2) { Log.e(Brain.TAG, "speech recognition crashed starting twice: off"); broken = true; return false; }
            long t0 = SystemClock.uptimeMillis();
            File dir = unpack(stamp, want);
            if (dir == null) return false;   // no model (yet: the package may still be installing): look again next time
            write(loading, stamp + "#" + (tries + 1));
            if (!Vosk.load()) { broken = true; loading.delete(); return false; }
            model = Vosk.model(dir.getPath());
            if (model == 0) {   // damaged files (power lost while unpacking?): unpack again next time
                loading.delete();
                new File(dir, MARK).delete();   // (none in the package's copy: that one is as installed)
                return false;
            }
            long t1 = SystemClock.uptimeMillis();
            commands = Vosk.recognizer(model, RATE, read(new File(dir, "grammar.json")));
            loading.delete();
            if (commands == 0) return false;
            loadedLang = want;
            Log.i(Brain.TAG, "speech recognition ready: model " + (t1 - t0) + " ms, phrases " + (SystemClock.uptimeMillis() - t1) + " ms");
            return true;
        } catch (Throwable t) {   // Java trouble (storage full, say): try again next time
            Log.e(Brain.TAG, "speech recognition failed to start", t);
            loading.delete();
            return false;
        }
    }

    private String stamp() throws Exception {
        PackageInfo pi = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
        return pi.versionCode + ":" + pi.lastUpdateTime;
    }

    private void listen(final int s, final Listener l, File wav) {
        if (s != session) return;
        boolean ok = ready(s, l);
        if (s != session) return;
        if (!ok) { nothing(s, l, NOT_INSTALLED); return; }
        status(s, l, null);
        AudioRecord rec = null;
        InputStream file = null;
        try {
            if (wav != null) file = wavData(wav);
            else {
                int size = Math.max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE * 2);   // a second, in case decoding falls behind
                rec = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size);
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    Log.i(Brain.TAG, "microphone unavailable");
                    rec.release(); rec = null;
                    nothing(s, l, NO_MIC);
                    return;
                }
                rec.startRecording();
            }
            Vosk.reset(commands);
            short[] buf = new short[RATE / 30];   // about 30 level updates a second
            byte[] bytes = new byte[buf.length * 2];
            int odd = 0;   // bytes of a sample split across two reads
            short[] audio = new short[(int) (RATE * LONGEST_MS / 1000)];
            int have = 0;
            String shown = "";
            boolean spoke = false;
            long began = SystemClock.uptimeMillis();
            while (s == session) {
                long t = SystemClock.uptimeMillis() - began;
                int n;
                if (file != null) {   // a test recording, at the pace it was spoken, then silence
                    int got = file.read(bytes, odd, bytes.length - odd);
                    if (got <= 0) { Arrays.fill(buf, (short) 0); n = buf.length; odd = 0; }
                    else {
                        got += odd;
                        n = got / 2;
                        for (int i = 0; i < n; i++) buf[i] = (short) ((bytes[2 * i] & 0xff) | (bytes[2 * i + 1] << 8));
                        odd = got % 2;
                        if (odd == 1) bytes[0] = bytes[got - 1];
                    }
                    SystemClock.sleep(1000L * n / RATE);
                } else {
                    n = rec.read(buf, 0, buf.length);
                    if (n < 0) { Log.i(Brain.TAG, "microphone taken: " + n); nothing(s, l, NO_MIC); return; }   // a call, the car's own voice control
                }
                if (n == 0) { if (t > silentMs) { nothing(s, l, NOT_HEARD); return; } continue; }

                int keep = Math.min(n, audio.length - have);
                System.arraycopy(buf, 0, audio, have, keep);
                have += keep;
                String text = null;
                if (file == null && t < lead) Arrays.fill(buf, 0, n, (short) 0);   // our own sound, not the driver
                level(l, buf, n);
                if (Vosk.accept(commands, buf, n)) {
                    text = text(Vosk.result(commands), "text", true);
                    if (text.isEmpty()) { have = 0; shown = ""; partial(s, l, ""); spoke = false; }   // just noise: start over
                } else {
                    String p = text(Vosk.partial(commands), "partial", true);
                    if (!p.equals(shown)) { shown = p; partial(s, l, p); if (!p.isEmpty()) spoke = true; }
                    if (t > LONGEST_MS || have == audio.length) {   // too long: take what there is
                        text = text(Vosk.finalResult(commands), "text", true);
                        if (text.isEmpty()) { nothing(s, l, NOT_HEARD); return; }
                    } else if (!spoke && t > silentMs) { nothing(s, l, NOT_HEARD); return; }
                }
                if (text != null && !text.isEmpty()) { Log.i(Brain.TAG, "heard: " + text); heard(s, l, text, Arrays.copyOf(audio, have)); return; }
            }
        } catch (Throwable t) {
            Log.e(Brain.TAG, "listening failed", t);
            nothing(s, l, NOT_HEARD);
        } finally {
            if (rec != null) {
                try { rec.stop(); } catch (Throwable ignored) { }
                rec.release();
            }
            if (file != null) try { file.close(); } catch (Throwable ignored) { }
            final int ss = s;
            main.post(new Runnable() { @Override public void run() { if (ss == session) l.level(0); } });
        }
    }

    /** A Vosk JSON result's text, without "[unk]" (speech outside the phrase list) when clean. */
    private static String text(String json, String key, boolean clean) {
        String t = "";
        try { if (json != null) t = new JSONObject(json).optString(key, ""); } catch (Exception ignored) { }
        if (clean) t = t.replace("[unk]", " ");
        return t.trim().replaceAll("\\s+", " ");
    }

    private void level(Listener l, short[] buf, int n) {
        double sum = 0;
        for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
        double rms = Math.sqrt(sum / n) / 32768.0;
        // speech sits around -50..-15 dBFS: map that onto 0..1
        double db = 20 * Math.log10(Math.max(rms, 1e-6));
        final float v = (float) Math.max(0, Math.min(1, (db + 52) / 36));
        l.level(v);   // the view only stores it: fine from this thread
    }

    private void status(final int s, final Listener l, final String text) {
        if (l == null) return;   // prepare(): no one to tell
        main.post(new Runnable() { @Override public void run() { if (s == session) l.status(text); } });
    }
    private void partial(final int s, final Listener l, final String words) {
        main.post(new Runnable() { @Override public void run() { if (s == session) l.partial(words); } });
    }
    private void heard(final int s, final Listener l, final String text, final short[] audio) {
        main.post(new Runnable() { @Override public void run() { if (s == session) l.heard(text, audio); } });
    }
    private void nothing(final int s, final Listener l, final int why) {
        main.post(new Runnable() { @Override public void run() { if (s == session) l.nothing(why); } });
    }

    /** A WAV file's samples (debug test input): skips the header chunks up to "data". */
    private static InputStream wavData(File f) throws Exception {
        java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(f)));
        byte[] id = new byte[4];
        in.readFully(id); in.readInt(); in.readFully(id);   // RIFF, size, WAVE
        while (true) {
            in.readFully(id);
            int size = Integer.reverseBytes(in.readInt());
            if (new String(id, "US-ASCII").equals("data")) return in;
            in.skipBytes(size + (size & 1));
        }
    }

    // ---- the model files ----

    /** The model: the ccNC Voice package's copy (VoiceFiles), read where it is; else assets/vosk unpacked into the
     *  app's files, once per app version (a build for testing over adb); null if there's none (not installed yet). Each
     *  file is synced before the mark is written, so a power cut (ignition off) can't leave a half-written model marked
     *  done. */
    private File unpack(String stamp, String lang) throws Exception {
        if (!VoiceFiles.EN.equals(lang)) {   // a language pack: read where it's installed, never unpacked
            File pack = VoiceFiles.dir(app, lang, MODEL_DIR);
            if (pack == null || !new File(pack, "am/final.mdl").isFile()) return null;
            Log.i(Brain.TAG, "speech model (" + lang + "): " + pack.getPath());
            return pack;
        }
        File pkg = VoiceFiles.dir(app, MODEL_DIR);
        if (pkg != null && new File(pkg, "am/final.mdl").isFile()) {
            File old = new File(app.getFilesDir(), MODEL_DIR);   // unpacked by a test build: about 70 MB of /data
            if (old.exists()) { delete(old); Log.i(Brain.TAG, "speech model: the app's own copy removed"); }
            Log.i(Brain.TAG, "speech model: " + pkg.getPath());
            return pkg;
        }
        AssetManager am = app.getAssets();
        String[] top = am.list(MODEL_DIR);
        if (top == null || top.length == 0) return null;
        File dir = new File(app.getFilesDir(), MODEL_DIR);
        File mark = new File(dir, MARK);
        if (stamp.equals(read(mark))) return dir;
        File tmp = new File(app.getFilesDir(), MODEL_DIR + ".tmp");
        delete(tmp);
        delete(dir);
        try {
            copy(am, MODEL_DIR, tmp);
            write(new File(tmp, MARK), stamp);
            if (!tmp.renameTo(dir)) throw new Exception("can't move the model into place");
        } finally {
            delete(tmp);   // what's left of a copy that failed (storage full): about 70 MB
        }
        Log.i(Brain.TAG, "speech model unpacked");
        return dir;
    }

    private static void copy(AssetManager am, String path, File to) throws Exception {
        String[] kids = am.list(path);
        if (kids != null && kids.length > 0) {
            if (!to.mkdirs() && !to.isDirectory()) throw new Exception("can't make " + to);
            for (String k : kids) copy(am, path + "/" + k, new File(to, k));
            return;
        }
        InputStream in = am.open(path);
        try {
            FileOutputStream out = new FileOutputStream(to);
            try {
                byte[] b = new byte[64 * 1024];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                out.getFD().sync();
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    private static void delete(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) delete(k);
        f.delete();
    }

    private static String read(File f) throws Exception {
        if (!f.exists()) return null;
        InputStream in = new java.io.FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[16 * 1024];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    private static void write(File f, String s) throws Exception {
        FileOutputStream out = new FileOutputStream(f);
        try { out.write(s.getBytes("UTF-8")); out.getFD().sync(); } finally { out.close(); }
    }
}
