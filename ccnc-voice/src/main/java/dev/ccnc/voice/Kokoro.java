package dev.ccnc.voice;

import android.content.Context;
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
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * ccNC Voice's own voice: Kokoro (82M, Apache 2.0, hexgrad) speaking as "Heart". Only the bank ships: the replies known
 * ahead of time (tts/phrases.py), and the pieces replies are built from (a time, a temperature), made on the computer at
 * build time (tts/prerender.py) and stored as AAC, looked up by their text. The model itself isn't on the unit: it took
 * about a minute per sentence on the car's CPU and 100 MB of the app. A sentence that isn't in the bank is left unsaid
 * (the reply is still shown). One per process, kept loaded between replies; a worker thread decodes each sentence while
 * a player thread plays the one before.
 */
final class Kokoro {
    interface Done { void spoken(boolean said); }

    private static final String DIR = "tts";
    private static final int RATE = 24000;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler work;
    private volatile int generation;          // bumped by stop(): a reply that's been stopped neither plays nor answers
    private volatile AudioTrack track;
    /** Silence before every reply, for the car's amplifier to open (see the player). */
    private static final int LEAD_IN_MS = 200;
    /** The stream replies play on: the unit's TTS stream on the car (CarAudio), the music elsewhere. */
    volatile int stream = AudioManager.STREAM_MUSIC;
    private volatile boolean speaking;

    // the worker thread's
    private boolean tried;                     // the bank: tried to load
    private Map<String, long[]> bank;          // Phonemes.key(sentence) -> {part, offset, length} in tts/bank.<part>.dat
    /** The package's copy of the bank (VoiceFiles), or null: the app's assets. Set by get(). */
    private File files;
    private final int rate = RATE;

    private static Kokoro instance;
    /** A language pack's voice, by language (VoiceFiles.FR, ES). */
    private static final Map<String, Kokoro> packs = new java.util.HashMap<String, Kokoro>();

    /** The process's English voice; null when this build has none. Main thread. */
    static Kokoro get(Context c) { return get(c, VoiceFiles.EN); }

    /** The voice for a language (VoiceFiles.lang): English is Voice's own bank, French or Spanish its
     *  pack's (ccnc.voice.fr: ff_siwis, ccnc.voice.es: ef_dora); null when there's none. Main thread. */
    static Kokoro get(Context c, String lang) {
        boolean pack = !VoiceFiles.EN.equals(lang);
        if (pack ? packs.get(lang) == null : instance == null) {   // looked for each time until found: the package may still be installing
            try {
                File pkg = VoiceFiles.dir(c, lang, DIR);   // the package's copy first (ccnc.voice ships it; a pack always)
                String[] files = pkg != null ? pkg.list() : pack ? null : c.getAssets().list(DIR);
                if (files != null && Arrays.asList(files).contains("bank.idx")) {
                    Kokoro k = new Kokoro(c.getApplicationContext());
                    k.files = pkg;
                    if (pack) packs.put(lang, k); else instance = k;
                }
            } catch (Exception ignored) { }
        }
        return pack ? packs.get(lang) : instance;
    }

    private Kokoro(Context app) {
        this.app = app;
        HandlerThread t = new HandlerThread("ccnc-voice-speech");
        t.start();
        work = new Handler(t.getLooper());
    }

    /** Starts loading the ready-made replies now, so they're there by the time there's something to say. */
    void prepare() {
        work.post(new Runnable() { @Override public void run() { try { load(); } catch (Throwable ignored) { } } });
    }

    /** Says it, then answers on the main thread: said = false when nothing of it is in the bank (no answer once
     *  stopped). */
    void say(final String text, final Done done) {
        final int g = ++generation;
        work.post(new Runnable() { @Override public void run() {
            if (g != generation) return;
            boolean ok;
            try {
                ok = load() && play(text, g);
            } catch (Throwable t) {   // out of memory, say: the reply is only shown
                Log.e(Brain.TAG, "voice failed", t);
                ok = false;
            }
            final boolean said = ok;
            main.post(new Runnable() { @Override public void run() { if (g == generation) done.spoken(said); } });
        } });
    }

    boolean speaking() { return speaking; }

    void stop() {
        generation++;
        AudioTrack t = track;
        if (t != null) try { t.pause(); t.flush(); } catch (Throwable ignored) { }
    }


    // ---- on the worker thread ----

    /** Loads the ready-made replies' index once: false when this unit can't play them. */
    private boolean load() {
        if (bank != null) return !bank.isEmpty();
        if (tried) return false;
        tried = true;
        long t0 = SystemClock.uptimeMillis();
        Map<String, long[]> b = readBank();
        // one ready-made sound as a test: if this unit can't decode them, none count as ready
        if (!b.isEmpty()) {
            long[] first = b.values().iterator().next();
            if (decode(first) == null) { Log.w(Brain.TAG, "voice: ready-made replies don't play here"); b.clear(); }
        }
        bank = b;
        Log.i(Brain.TAG, "voice: " + bank.size() + " ready-made sentences, loaded in " + (SystemClock.uptimeMillis() - t0) + " ms");
        return !bank.isEmpty();
    }

    private static final short[] END = new short[0];

    /** Says the reply sentence by sentence, each played by a player thread while the next is decoded: false if not a
     *  sound came out. */
    private boolean play(String text, final int g) {
        // the sentences, and the pieces marked | inside them (a time, a number), each said on its own; join: no breath
        // between a piece and the next
        List<String> parts = new java.util.ArrayList<String>();
        List<Boolean> joins = new java.util.ArrayList<Boolean>();
        String[] chunks = text.split("\\|");
        for (int c = 0; c < chunks.length; c++) {
            List<String> s = Phonemes.sentences(chunks[c]);
            for (int j = 0; j < s.size(); j++) { parts.add(s.get(j)); joins.add(c < chunks.length - 1 && j == s.size() - 1); }
        }
        final int buffer = Math.max(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 2 * 2);
        final AudioTrack t;
        try {
            t = new AudioTrack(stream, rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, buffer, AudioTrack.MODE_STREAM);
            if (t.getState() != AudioTrack.STATE_INITIALIZED) { t.release(); return false; }
        } catch (Throwable e) {
            Log.w(Brain.TAG, "voice: no audio track", e);
            return false;
        }
        final long start = SystemClock.uptimeMillis();
        final LinkedBlockingQueue<short[]> queue = new LinkedBlockingQueue<short[]>();
        final boolean[] played = { false };
        Thread player = new Thread(new Runnable() { @Override public void run() {
            int frames = 0, peak = 0;
            try {
                for (short[] pcm; (pcm = queue.take()) != END; ) {
                    if (g != generation) continue;   // stopped: drain until the end
                    if (!played[0]) {
                        track = t;
                        speaking = true;
                        t.play();
                        played[0] = true;
                        Log.i(Brain.TAG, "voice: first sound after " + (SystemClock.uptimeMillis() - start) + " ms");
                        // silence first: the car's amplifier opens (route, unmute ramp) as the output starts, and
                        // whatever plays in that moment is lost, the start of the first word with it
                        frames += write(t, new short[rate * LEAD_IN_MS / 1000], g);
                    }
                    for (short v : pcm) { int a = v < 0 ? -v : v; if (a > peak) peak = a; }
                    frames += write(t, pcm, g);   // a sound, or the silence between two sentences
                }
                if (!played[0] || g != generation) return;
                // silence after the sound, so short replies get past the track's start threshold
                write(t, new short[buffer / 2], g);
                long end = SystemClock.uptimeMillis() + frames * 1000L / rate + 1500;
                while (g == generation && SystemClock.uptimeMillis() < end) {
                    if ((t.getPlaybackHeadPosition() & 0xFFFFFFFFL) >= frames) break;
                    SystemClock.sleep(20);
                }
                // for car tests: what was written, how loud, and how much of it the track actually played
                Log.i(Brain.TAG, "voice: played " + frames + " frames on stream " + stream + ", peak "
                        + (peak == 0 ? "silent" : String.format(java.util.Locale.US, "%.1f dBFS", 20 * Math.log10(peak / 32767.0)))
                        + ", head " + (t.getPlaybackHeadPosition() & 0xFFFFFFFFL) + ", state " + t.getPlayState());
            } catch (InterruptedException ignored) {
            } finally {
                speaking = false;
                track = null;
                try { t.stop(); } catch (Throwable ignored) { }
                t.release();
            }
        } }, "ccnc-voice-player");
        player.start();
        try {
            for (int p = 0; p < parts.size(); p++) {
                if (g != generation) break;
                short[] pcm = sentence(parts.get(p));
                if (pcm == null || pcm.length == 0) continue;   // not ready-made: left unsaid
                queue.add(pcm);
                if (!joins.get(p)) queue.add(new short[rate / 5]);   // a breath between sentences
            }
        } finally {
            queue.add(END);
        }
        try { player.join(); } catch (InterruptedException ignored) { }
        return played[0];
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

    /** One sentence's sound from the bank; null when it isn't there (it's left unsaid). */
    private short[] sentence(String text) {
        long[] at = bank.get(Phonemes.key(text));
        if (at == null) { Log.i(Brain.TAG, "voice: not ready-made, left unsaid: " + text); return null; }
        return decode(at);
    }

    // ---- the bank ----

    /** tts/bank.idx: one line per sentence, "Phonemes.key<TAB>part<TAB>offset<TAB>length" into tts/bank.<part>.dat (in
     *  the APK stored uncompressed). The bank is in parts of at most 16 MB: the package's installer holds each file in
     *  memory while it unpacks it. */
    private Map<String, long[]> readBank() {
        Map<String, long[]> m = new HashMap<String, long[]>();
        try {
            String idx = new String(files != null ? read(new File(files, "bank.idx")) : asset(DIR + "/bank.idx"), "UTF-8");
            for (String line : idx.split("\n")) {
                String[] p = line.split("\t");
                if (p.length == 4) m.put(p[0], new long[] { Long.parseLong(p[1]), Long.parseLong(p[2]), Long.parseLong(p[3]) });
            }
            Log.i(Brain.TAG, "voice: bank from " + (files != null ? files.getPath() : "the app"));
        } catch (Exception e) {
            Log.i(Brain.TAG, "voice: no ready-made replies in this build");
        }
        return m;
    }

    /** One AAC sound from the bank ({part, offset, length}) as 16-bit samples at RATE; null if it won't decode here. */
    private short[] decode(long[] where) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        AssetFileDescriptor afd = null;
        FileInputStream fin = null;
        try {
            String name = "bank." + where[0] + ".dat";
            if (files != null) {
                fin = new FileInputStream(new File(files, name));
                ex.setDataSource(fin.getFD(), where[1], where[2]);
            } else {
                afd = app.getAssets().openFd(DIR + "/" + name);
                ex.setDataSource(afd.getFileDescriptor(), afd.getStartOffset() + where[1], where[2]);
            }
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
            if (fin != null) try { fin.close(); } catch (Exception ignored) { }
        }
    }

    private static byte[] read(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[64 * 1024];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    // ---- small things ----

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
}
