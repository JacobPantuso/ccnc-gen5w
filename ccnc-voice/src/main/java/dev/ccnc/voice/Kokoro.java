package dev.ccnc.voice;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.AssetFileDescriptor;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * ccNC Voice's own voice: Kokoro (82M, Apache 2.0, hexgrad) speaking as "Heart", from tts/fetch-tts.sh, played on the
 * music stream. Each sentence comes from, in order:
 *  - the bank: replies known ahead of time (tts/phrases.py), made on the computer at build time (tts/prerender.py) and
 *    shipped as AAC, so they start at once;
 *  - the cache: sentences this unit has made before;
 *  - the model itself, run offline by onnxruntime through tts/ccnckokoro.c. Slow on the car's CPU.
 * One per process, kept loaded between replies. A worker thread gets each sentence while a player thread plays the one
 * before. Speaker falls back to the unit's own text-to-speech when this can't speak, or when a reply would have to be
 * made on a unit that has proved too slow for it and the unit's engine can take it.
 */
final class Kokoro {
    interface Done { void spoken(boolean said); }

    private static final String DIR = "tts", LOADING = "voice-loading", MAKING = "voice-making", PREFS = "voice";
    private static final int CACHE_FILES = 200, RATE = 24000, STYLE = 256, MAX_TOKENS = 510;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler work;
    private volatile int generation;          // bumped by stop(): a reply that's been stopped neither plays nor answers
    private volatile AudioTrack track;
    private volatile boolean speaking;

    // the worker thread's
    private boolean tried, broken;             // the dictionary and bank: tried to load / couldn't
    private boolean modelTried, modelBroken;   // the model (model()'s lock): tried to open / couldn't
    private long session;                      // set under model()'s lock, read after it
    private boolean made;                      // the model has made a sentence
    private Phonemes phonemes;
    private Map<Integer, Integer> vocab;
    private float[] style;                     // the voice: one 256-float row per sentence length in tokens
    private Map<String, long[]> bank;          // phonemes -> {offset, length} in tts/bank.dat
    private final int rate = RATE;
    private File cache;
    private int runs;                          // sentences made since the voice loaded

    private static Kokoro instance;
    private static boolean looked;

    /** The process's voice; null when this build has none. Main thread. */
    static Kokoro get(Context c) {
        if (!looked) {
            looked = true;
            try {
                String[] files = c.getAssets().list(DIR);
                if (files != null && Arrays.asList(files).contains("voice.onnx")) instance = new Kokoro(c.getApplicationContext());
            } catch (Exception ignored) { }
        }
        return instance;
    }

    private Kokoro(Context app) {
        this.app = app;
        HandlerThread t = new HandlerThread("ccnc-voice-speech");
        t.start();
        work = new Handler(t.getLooper());
    }

    /** Starts loading the dictionary and the ready-made replies now, so they're there by the time there's something to
     *  say. Then, unless this unit has proved too slow to make sentences, the model opens on a thread of its own, so
     *  ready-made replies don't wait for it; on a slow unit it opens only if a sentence has to be made. */
    void prepare() {
        work.post(new Runnable() { @Override public void run() {
            try {
                if (!load() || slow()) return;
                Thread t = new Thread(new Runnable() { @Override public void run() {
                    try { model(); } catch (Throwable ignored) { }
                } }, "ccnc-voice-model");
                t.setPriority(Thread.MIN_PRIORITY);
                t.start();
            } catch (Throwable ignored) { }
        } });
    }

    /** Says it, then answers on the main thread: said = false when nothing could be said (no answer once stopped).
     *  orElse: the unit's engine can take this reply, so one that would have to be made on a unit too slow for it
     *  is left to the engine. */
    void say(final String text, final boolean orElse, final Done done) {
        final int g = ++generation;
        work.post(new Runnable() { @Override public void run() {
            if (g != generation) return;
            boolean ok;
            try {
                ok = load() && !(orElse && slow() && !ready(text)) && play(text, g);
            } catch (Throwable t) {   // out of memory, say: the unit's engine takes this reply
                Log.e(Brain.TAG, "voice failed", t);
                ok = false;
            }
            final boolean said = ok;
            main.post(new Runnable() { @Override public void run() { if (g == generation) done.spoken(said); } });
        } });
    }

    boolean speaking() { return speaking; }

    /** True once replies have kept taking much longer to make than to say: this unit's CPU is too slow to make new
     *  sentences. Found again after each app update. */
    boolean slow() {
        SharedPreferences p = app.getSharedPreferences(PREFS, 0);
        try { return p.getBoolean("slow", false) && stamp().equals(p.getString("stamp", "")); } catch (Exception e) { return false; }
    }

    void stop() {
        generation++;
        AudioTrack t = track;
        if (t != null) try { t.pause(); t.flush(); } catch (Throwable ignored) { }
    }


    // ---- on the worker thread ----

    /** Loads the dictionary, the voice's style and the ready-made replies once. */
    private boolean load() {
        if (phonemes != null) return true;
        if (tried || broken) return false;
        tried = true;
        try {
            long t0 = SystemClock.uptimeMillis();
            JSONObject map = new JSONObject(new String(asset(DIR + "/vocab.json"), "UTF-8"));
            vocab = new HashMap<Integer, Integer>();
            for (java.util.Iterator<String> it = map.keys(); it.hasNext(); ) {
                String k = it.next();
                if (k.length() > 0) vocab.put(k.codePointAt(0), map.getInt(k));
            }
            ByteBuffer sb = ByteBuffer.wrap(asset(DIR + "/voice.style")).order(ByteOrder.LITTLE_ENDIAN);
            style = new float[sb.remaining() / 4];
            sb.asFloatBuffer().get(style);
            if (style.length < STYLE) throw new Exception("no voice style");
            bank = readBank();
            // one ready-made sound as a test: if this unit can't decode them, none count as ready
            if (!bank.isEmpty()) {
                long[] first = bank.values().iterator().next();
                if (decode(first[0], first[1]) == null) { Log.w(Brain.TAG, "voice: ready-made replies don't play here"); bank.clear(); }
            }
            cache = new File(app.getCacheDir(), "voice-" + stamp().replaceAll("[^0-9A-Za-z]", ""));
            clearOldCaches();
            phonemes = new Phonemes(asset(DIR + "/lexicon.bin"));
            Log.i(Brain.TAG, "voice: " + bank.size() + " ready-made sentences, loaded in " + (SystemClock.uptimeMillis() - t0) + " ms");
            return true;
        } catch (Throwable t) {   // a damaged asset
            Log.e(Brain.TAG, "voice unavailable", t);
            broken = true;
            return false;
        }
    }

    /** Opens the model, once, when a sentence has to be made. Marks kept on disk while the native code opens it and
     *  while it makes its first sentence: one still there (a crash), twice for this app version, keeps the model off
     *  until the app is updated. Ready-made and kept sentences still play. */
    private synchronized boolean model() {
        if (session != 0) return true;
        if (modelTried || modelBroken) return false;
        modelTried = true;
        File loading = new File(app.getFilesDir(), LOADING);
        try {
            String stamp = stamp();
            if (tries(loading, stamp) >= 2 || tries(new File(app.getFilesDir(), MAKING), stamp) >= 2) {
                Log.e(Brain.TAG, "voice crashed twice: making new sentences is off");
                modelBroken = true;
                return false;
            }
            long t0 = SystemClock.uptimeMillis();
            write(loading, stamp + "#" + (tries(loading, stamp) + 1));
            System.loadLibrary("vt");           // what Android 4.4 lacks; libonnxruntime.so asks for it by name
            System.loadLibrary("onnxruntime");
            System.loadLibrary("ccnckokoro");
            AssetFileDescriptor afd = app.getAssets().openFd(DIR + "/voice.onnx");   // stored uncompressed
            int threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));
            try {
                ParcelFileDescriptor pfd = afd.getParcelFileDescriptor();
                session = open(pfd.getFd(), afd.getStartOffset(), afd.getLength(), threads);
            } finally {
                afd.close();
            }
            loading.delete();
            if (session == 0) { modelBroken = true; return false; }
            Log.i(Brain.TAG, "voice ready: " + (SystemClock.uptimeMillis() - t0) + " ms (" + threads + " threads)");
            return true;
        } catch (Throwable t) {   // no native code for this unit
            Log.e(Brain.TAG, "voice model unavailable", t);
            loading.delete();
            modelBroken = true;
            return false;
        }
    }

    private static int tries(File mark, String stamp) {
        String last = read(mark);
        try {
            return last != null && last.startsWith(stamp + "#") ? Integer.parseInt(last.substring(stamp.length() + 1).trim()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final short[] END = new short[0];

    /** Makes the reply sentence by sentence, each played by a player thread while the next is made: false if not a
     *  sound came out. */
    private boolean play(String text, final int g) {
        List<String> parts = Phonemes.sentences(text);
        final int buffer = Math.max(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 2 * 2);
        final AudioTrack t;
        try {
            t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, buffer, AudioTrack.MODE_STREAM);
            if (t.getState() != AudioTrack.STATE_INITIALIZED) { t.release(); return false; }
        } catch (Throwable e) {
            Log.w(Brain.TAG, "voice: no audio track", e);
            return false;
        }
        final long start = SystemClock.uptimeMillis();
        final LinkedBlockingQueue<short[]> queue = new LinkedBlockingQueue<short[]>();
        final boolean[] played = { false };
        Thread player = new Thread(new Runnable() { @Override public void run() {
            int frames = 0;
            try {
                for (short[] pcm; (pcm = queue.take()) != END; ) {
                    if (g != generation) continue;   // stopped: drain until the end
                    if (!played[0]) {
                        track = t;
                        speaking = true;
                        t.play();
                        played[0] = true;
                        Log.i(Brain.TAG, "voice: first sound after " + (SystemClock.uptimeMillis() - start) + " ms");
                    }
                    frames += write(t, pcm, g);
                    frames += write(t, new short[rate / 5], g);   // a breath between sentences
                }
                if (!played[0] || g != generation) return;
                // silence after the sound, so short replies get past the track's start threshold
                write(t, new short[buffer / 2], g);
                long end = SystemClock.uptimeMillis() + frames * 1000L / rate + 1500;
                while (g == generation && SystemClock.uptimeMillis() < end) {
                    if ((t.getPlaybackHeadPosition() & 0xFFFFFFFFL) >= frames) break;
                    SystemClock.sleep(20);
                }
            } catch (InterruptedException ignored) {
            } finally {
                speaking = false;
                track = null;
                try { t.stop(); } catch (Throwable ignored) { }
                t.release();
            }
        } }, "ccnc-voice-player");
        player.start();
        long making = 0;
        int made = 0;
        try {
            for (String part : parts) {
                if (g != generation) break;
                long m0 = SystemClock.uptimeMillis();
                boolean[] fresh = { false };
                short[] pcm = sentence(part, fresh);
                if (pcm == null || pcm.length == 0) continue;
                // the voice's first run is slow everywhere (memory being set up): not a measure of this unit
                if (fresh[0] && runs++ > 0) { making += SystemClock.uptimeMillis() - m0; made += pcm.length; }
                queue.add(pcm);
            }
        } finally {
            queue.add(END);
        }
        try { player.join(); } catch (InterruptedException ignored) { }
        if (!played[0]) return false;
        if (made > 0 && g == generation) speed(making / 1000f / (made / (float) rate));
        return true;
    }

    private int write(AudioTrack t, short[] pcm, int g) {
        int at = 0;
        while (at < pcm.length && g == generation) {
            int n = t.write(pcm, at, Math.min(2048, pcm.length - at));
            if (n <= 0) break;
            at += n;
        }
        return at;
    }

    /** True when every sentence of the reply is in the bank or the cache: it can be said at once. */
    private boolean ready(String text) {
        for (String part : Phonemes.sentences(text)) {
            String ipa = phonemes.ipa(part);
            if (ipa.isEmpty() || bank.containsKey(ipa)) continue;
            if (!cacheFile(ipa).isFile()) return false;
        }
        return true;
    }

    private File cacheFile(String ipa) { return new File(cache, Integer.toHexString(ipa.hashCode()) + "-" + ipa.length()); }

    /** One sentence's sound: from the bank, the cache, or made now (and kept). fresh[0]: it was made now. */
    private short[] sentence(String text, boolean[] fresh) {
        String ipa = phonemes.ipa(text);
        if (ipa.isEmpty()) return null;
        long[] at = bank.get(ipa);
        if (at != null) {
            short[] pcm = decode(at[0], at[1]);
            if (pcm != null) return pcm;
        }
        File f = cacheFile(ipa);
        short[] pcm = fromCache(f, ipa);
        if (pcm != null) return pcm;
        // the 0 at each end; a sentence longer than the model takes is cut (the reply splits at full stops before this)
        long[] tokens = new long[Math.min(ipa.length(), MAX_TOKENS) + 2];
        int n = 1;
        for (int i = 0; i < ipa.length() && n < tokens.length - 1; ) {
            int cp = ipa.codePointAt(i);
            i += Character.charCount(cp);
            Integer id = vocab.get(cp);
            if (id != null) tokens[n++] = id;   // a sound the voice doesn't know is left out
        }
        if (n <= 1) return null;
        tokens[n++] = 0;
        if (n < tokens.length) tokens = Arrays.copyOf(tokens, n);
        int row = Math.min(n - 2, style.length / STYLE - 1);
        float[] st = Arrays.copyOfRange(style, row * STYLE, row * STYLE + STYLE);
        if (!model()) return null;
        File making = new File(app.getFilesDir(), MAKING);
        String stamp = null;
        if (!made) {
            try { stamp = stamp(); write(making, stamp + "#" + (tries(making, stamp) + 1)); } catch (Exception ignored) { }
        }
        pcm = speak(session, tokens, st, 1.0f);
        if (!made) { made = true; making.delete(); }   // it can make sentences without crashing
        fresh[0] = true;
        if (pcm != null && text.length() <= 200) toCache(f, ipa, pcm);
        return pcm;
    }

    // ---- the bank ----

    /** tts/bank.idx: one line per sentence, "phonemes<TAB>offset<TAB>length" into tts/bank.dat (stored uncompressed). */
    private Map<String, long[]> readBank() {
        Map<String, long[]> m = new HashMap<String, long[]>();
        try {
            String idx = new String(asset(DIR + "/bank.idx"), "UTF-8");
            for (String line : idx.split("\n")) {
                String[] p = line.split("\t");
                if (p.length == 3) m.put(p[0], new long[] { Long.parseLong(p[1]), Long.parseLong(p[2]) });
            }
        } catch (Exception e) {
            Log.i(Brain.TAG, "voice: no ready-made replies in this build");
        }
        return m;
    }

    /** One AAC sound from the bank as 16-bit samples at RATE; null if it won't decode here. */
    private short[] decode(long offset, long length) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        AssetFileDescriptor afd = null;
        try {
            afd = app.getAssets().openFd(DIR + "/bank.dat");
            ex.setDataSource(afd.getFileDescriptor(), afd.getStartOffset() + offset, length);
            if (ex.getTrackCount() < 1) return null;
            MediaFormat in = ex.getTrackFormat(0);
            ex.selectTrack(0);
            codec = MediaCodec.createDecoderByType(in.getString(MediaFormat.KEY_MIME));
            codec.configure(in, null, null, 0);
            codec.start();
            ByteBuffer[] ins = codec.getInputBuffers(), outs = codec.getOutputBuffers();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            int outRate = in.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels = in.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            boolean inDone = false, outDone = false;
            for (int spins = 0; spins < 2000; spins++) {
                if (!inDone) {
                    int i = codec.dequeueInputBuffer(5000);
                    if (i >= 0) {
                        int n = ex.readSampleData(ins[i], 0);
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                        else { codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 5000);
                if (o >= 0) {
                    if (info.size > 0) {
                        byte[] b = new byte[info.size];
                        ByteBuffer buf = outs[o];
                        buf.position(info.offset);
                        buf.limit(info.offset + info.size);
                        buf.get(b);
                        pcm.write(b, 0, b.length);
                    }
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) { outDone = true; break; }
                } else if (o == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                    outs = codec.getOutputBuffers();
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    outRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                }
            }
            if (!outDone || channels < 1 || outRate <= 0) return null;
            byte[] b = pcm.toByteArray();
            short[] s = new short[b.length / 2];
            ByteBuffer.wrap(b).order(ByteOrder.nativeOrder()).asShortBuffer().get(s);
            if (channels > 1) {   // some decoders give mono AAC back as stereo
                short[] m = new short[s.length / channels];
                for (int i = 0; i < m.length; i++) {
                    int sum = 0;
                    for (int c = 0; c < channels; c++) sum += s[i * channels + c];
                    m[i] = (short) (sum / channels);
                }
                s = m;
            }
            if (outRate != RATE) {   // played at the voice's rate
                int n = (int) ((long) s.length * RATE / outRate);
                short[] r = new short[n];
                for (int i = 0; i < n; i++) {
                    double at = (double) i * outRate / RATE;
                    int j = (int) at;
                    double f = at - j;
                    int a = s[Math.min(j, s.length - 1)], c = s[Math.min(j + 1, s.length - 1)];
                    r[i] = (short) Math.round(a + (c - a) * f);
                }
                s = r;
            }
            return s.length > 0 ? s : null;
        } catch (Throwable t) {
            Log.w(Brain.TAG, "voice: ready-made sound unreadable", t);
            return null;
        } finally {
            if (codec != null) try { codec.stop(); } catch (Throwable ignored) { }
            if (codec != null) try { codec.release(); } catch (Throwable ignored) { }
            ex.release();
            if (afd != null) try { afd.close(); } catch (Exception ignored) { }
        }
    }

    /** Remembers how fast the voice is made here; three replies in a row made at under 2/3 of speaking speed mark this
     *  unit as too slow to make new sentences. */
    private void speed(float r) {
        Log.i(Brain.TAG, String.format(java.util.Locale.US, "voice: %.2f s to make 1 s of speech", r));
        SharedPreferences p = app.getSharedPreferences(PREFS, 0);
        String stamp;
        try { stamp = stamp(); } catch (Exception e) { return; }
        int before = stamp.equals(p.getString("stamp", "")) ? p.getInt("slowRuns", 0) : 0;   // counted for this version
        int slowRuns = r > 1.5f ? before + 1 : 0;
        if (slowRuns >= 3) Log.w(Brain.TAG, "voice: too slow on this unit, the unit's own text-to-speech takes over");
        p.edit().putInt("slowRuns", slowRuns).putBoolean("slow", slowRuns >= 3).putString("stamp", stamp).apply();
    }

    // ---- the cache: one file per sentence, the most recently used CACHE_FILES kept ----

    private static short[] fromCache(File f, String key) {
        if (!f.isFile()) return null;
        DataInputStream in = null;
        try {
            in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(f)));
            if (!key.equals(in.readUTF())) return null;
            int n = in.readInt();
            if (n <= 0 || n > 60 * RATE) return null;
            short[] pcm = new short[n];
            for (int i = 0; i < n; i++) pcm[i] = in.readShort();
            f.setLastModified(System.currentTimeMillis());
            return pcm;
        } catch (Exception e) {
            f.delete();
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
        }
    }

    private void toCache(File f, String key, short[] pcm) {
        DataOutputStream out = null;
        File tmp = new File(f.getPath() + ".tmp");
        try {
            if (!cache.isDirectory() && !cache.mkdirs()) return;
            out = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(tmp)));
            out.writeUTF(key);
            out.writeInt(pcm.length);
            for (short s : pcm) out.writeShort(s);
            out.close();
            out = null;
            if (!tmp.renameTo(f)) tmp.delete();
            File[] all = cache.listFiles();
            if (all != null && all.length > CACHE_FILES) {
                Arrays.sort(all, new java.util.Comparator<File>() {
                    @Override public int compare(File a, File b) { return Long.valueOf(a.lastModified()).compareTo(b.lastModified()); }
                });
                for (int i = 0; i < all.length - CACHE_FILES; i++) all[i].delete();
            }
        } catch (Exception e) {
            tmp.delete();
        } finally {
            if (out != null) try { out.close(); } catch (Exception ignored) { }
        }
    }

    /** Sounds kept by an older version (perhaps another voice) go. */
    private void clearOldCaches() {
        File[] old = app.getCacheDir().listFiles();
        if (old == null) return;
        for (File d : old) {
            if (d.isDirectory() && d.getName().startsWith("voice-") && !d.equals(cache)) {
                File[] kids = d.listFiles();
                if (kids != null) for (File k : kids) k.delete();
                d.delete();
            }
        }
    }

    // ---- small things ----

    private String stamp() throws Exception {
        PackageInfo p = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
        return p.versionCode + "-" + p.lastUpdateTime;
    }

    private byte[] asset(String path) throws Exception {
        InputStream in = app.getAssets().open(path);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[64 * 1024];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String read(File f) {
        if (!f.isFile()) return null;
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] b = new byte[(int) Math.min(f.length(), 256)];
                int n = in.read(b);
                return n <= 0 ? "" : new String(b, 0, n, "UTF-8");
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static void write(File f, String s) throws Exception {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(s.getBytes("UTF-8"));
            out.getFD().sync();
        } finally {
            out.close();
        }
    }

    private static native long open(int fd, long offset, long length, int threads);
    private static native void close(long session);
    private static native short[] speak(long session, long[] tokens, float[] style, float speed);
}
