package dev.ccnc.voice;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Voice's two short sounds (tts/earcon.py makes them): LISTEN when it starts listening, DONE when it stops. Each is a
 * ready track on the replies' stream (the car's voice-prompt stream, while the media is down), so it plays at once.
 * A build without them is quiet. Main thread.
 */
final class Earcon {
    static final String LISTEN = "listen", DONE = "done";
    private static final int RATE = 24000;

    private final Context app;
    private int stream;
    private short[] listenPcm, donePcm;
    private AudioTrack listen, done;
    private boolean read;
    private int listenPlays, donePlays;   // a newer play of the same sound isn't stopped by the older one's timer
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    Earcon(Context c, int stream) { app = c.getApplicationContext(); this.stream = stream; }

    /** How long LISTEN lasts (ms), 0 if there's none: the microphone ignores that much, so it doesn't hear it. */
    int listenMs() { load(); return listenPcm == null ? 0 : (int) (listenPcm.length * 1000L / RATE); }

    void play(String which) {
        load();
        boolean l = LISTEN.equals(which);
        // made at the first play, and again if that failed (an audio service that isn't ready yet)
        if (l && listen == null && listenPcm != null) listen = track(listenPcm);
        if (!l && done == null && donePcm != null) done = track(donePcm);
        AudioTrack t = l ? listen : done;
        if (t == null) return;
        try {
            if (t.getPlayState() != AudioTrack.PLAYSTATE_STOPPED) t.stop();
            t.reloadStaticData();
            t.play();
            Log.i(Brain.TAG, "earcon: " + which);
            // stopped when it's over: a finished static track still counts as playing, which kept the car's output busy.
            // Then the output was never set up again after the microphone closed (startOutput only routes an idle
            // output to the speakers) and everything after listening, the reply included, was silent.
            final AudioTrack playing = t;
            final boolean isListen = l;
            final int n = l ? ++listenPlays : ++donePlays;
            int frames = (l ? listenPcm : donePcm).length;
            main.postDelayed(new Runnable() { @Override public void run() {
                if (n != (isListen ? listenPlays : donePlays)) return;
                try { if (playing.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) playing.stop(); } catch (Throwable ignored) { }
            } }, frames * 1000L / RATE + 80);
        } catch (Throwable e) { Log.w(Brain.TAG, "earcon", e); }
    }

    /** Plays on this stream from now on (the tracks are made again for it). */
    void stream(int s) {
        if (s == stream) return;
        stream = s;
        release();
    }

    void release() {
        main.removeCallbacksAndMessages(null);
        if (listen != null) listen.release();
        if (done != null) done.release();
        listen = done = null;
    }

    private void load() {
        if (read) return;
        read = true;
        listenPcm = read("tts/" + LISTEN + ".pcm");
        donePcm = read("tts/" + DONE + ".pcm");
    }

    private AudioTrack track(short[] pcm) {
        try {
            AudioTrack t = new AudioTrack(stream, RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    pcm.length * 2, AudioTrack.MODE_STATIC);
            if (t.write(pcm, 0, pcm.length) != pcm.length || t.getState() != AudioTrack.STATE_INITIALIZED) { t.release(); return null; }
            return t;
        } catch (Throwable e) {
            Log.w(Brain.TAG, "earcon track", e);
            return null;
        }
    }

    private short[] read(String asset) {
        InputStream in = null;
        try {
            in = app.getAssets().open(asset);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            byte[] bytes = out.toByteArray();
            short[] s = new short[bytes.length / 2];
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
            return s;
        } catch (Throwable e) {
            return null;   // not in this build
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
    }
}
