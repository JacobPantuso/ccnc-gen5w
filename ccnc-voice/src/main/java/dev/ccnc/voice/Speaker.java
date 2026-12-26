package dev.ccnc.voice;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import java.util.HashMap;
import java.util.Locale;

/**
 * Says the replies on the stream the car gives Voice (CarAudio). The voice is ccNC Voice's own ready-made sentences
 * (Kokoro): a reply, or a sentence of one, that isn't ready-made is only shown. The car has no text-to-speech engine
 * of its own; the unit's engine (Android's TextToSpeech) only speaks in a build without the ready-made sentences.
 */
final class Speaker {
    interface Done { void spoken(); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Kokoro voice;               // null: this build has no voice of its own
    private TextToSpeech tts;
    private volatile boolean ready;
    private boolean initDone;   // the engine answered (main thread): if it isn't ready by then, it never will be
    private Done pending;
    private int next;
    private String waiting;     // said before the engine was ready: spoken from onInit
    private Done waitingDone;
    private final CarAudio car;               // the car's media goes down while Voice listens and speaks
    private final Earcon earcon;              // the listening sounds, on the replies' stream

    Speaker(Context c) { this(c, VoiceFiles.EN); }

    /** lang: the replies' language (VoiceFiles.lang), so the voice is that language's bank. */
    Speaker(Context c, String lang) {
        car = new CarAudio(c);
        voice = Kokoro.get(c, lang);
        if (voice != null) voice.stream = car.stream();
        earcon = new Earcon(c, car.stream());
        if (voice != null) voice.prepare();
        if (voice == null) try {   // the unit's engine: only without ready-made sentences (the car has none anyway)
            tts = new TextToSpeech(c.getApplicationContext(), new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    if (status != TextToSpeech.SUCCESS || tts == null) {   // tts == null: called from its constructor
                        Log.i(Brain.TAG, "no text-to-speech: " + status);
                        main.post(new Runnable() { @Override public void run() {
                            initDone = true;
                            Done d = waitingDone; waiting = null; waitingDone = null;
                            if (d != null) { release(); d.spoken(); }
                        } });
                        return;
                    }
                    int set = tts.setLanguage(Locale.getDefault());
                    if (set < 0) set = tts.setLanguage(Locale.US);
                    ready = set >= 0;
                    Log.i(Brain.TAG, "text-to-speech " + tts.getDefaultEngine() + " ready=" + ready);
                    main.post(new Runnable() { @Override public void run() {
                        initDone = true;
                        String w = waiting; Done d = waitingDone;
                        waiting = null; waitingDone = null;
                        if (d != null) engine(w, d);
                    } });
                }
            });
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { finished(id); }
                @Override public void onError(String id) { finished(id); }
            });
        } catch (Throwable t) {
            Log.w(Brain.TAG, "text-to-speech unavailable", t);
            tts = null;
        }
    }

    /** Says it, then calls back (at once when there's no voice), unless stopped first. */
    void say(final String text, final Done done) {
        if (text == null || text.trim().isEmpty()) { release(); done.spoken(); return; }
        if (voice != null) {
            pending = null;
            next++;   // a stopped engine reply finishing now mustn't let the music back up
            waiting = null; waitingDone = null;
            focus();
            voice.say(text, new Kokoro.Done() { @Override public void spoken(boolean said) {
                release();   // said or not (not ready-made: only shown), the reply is over
                done.spoken();
            } });
            return;
        }
        engine(text, done);
    }

    /** The unit's own text-to-speech engine. */
    private void engine(String text, Done done) {
        if (tts == null || (initDone && !ready)) { release(); done.spoken(); return; }   // no engine, or no English voice
        if (!ready) { waiting = text; waitingDone = done; return; }   // onInit says it (or calls back without a voice)
        pending = done;
        focus();
        String id = "ccnc" + (++next);
        HashMap<String, String> p = new HashMap<String, String>();
        p.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id);
        p.put(TextToSpeech.Engine.KEY_PARAM_STREAM, String.valueOf(car.stream()));
        // the symbols the screen shows, as words
        String spoken = text.replace("|", " ").replace("°C", " degrees").replace("°F", " degrees").replace("°", " degrees")
                .replace("“", "").replace("”", "");
        if (tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, p) != TextToSpeech.SUCCESS) { pending = null; release(); done.spoken(); }
    }

    boolean speaking() { return (voice != null && voice.speaking()) || (tts != null && ready && tts.isSpeaking()); }

    // the car's media goes down while the reply is said, and comes back after it
    private void focus() { begin(); }

    /** The car's media down; the sounds on the stream the car gave Voice this time (prompt or voice channel). */
    private void begin() {
        car.begin();
        if (voice != null) voice.stream = car.stream();
        earcon.stream(car.stream());
    }

    private void release() { car.end(); }

    /** Voice is listening: the car's media goes down (and stays down into the reply). */
    void hold() { begin(); }

    /** Voice has started listening (LISTEN) or stopped (DONE): its short sound. */
    void chime(String which) { earcon.play(which); }

    /** How long the listening sound lasts (ms): the microphone ignores that much. */
    int chimeMs() { return earcon.listenMs(); }

    /** Voice is closing: the car's media comes back. */
    void quiet() { stop(); release(); }

    /** Stops the reply being said. The car's media stays down: a new turn (listening or a reply) follows. */
    void stop() {
        pending = null;
        next++;
        waiting = null; waitingDone = null;
        if (voice != null) voice.stop();
        if (tts != null) try { tts.stop(); } catch (Throwable ignored) { }
    }

    /** Recognition is ready: the ready-made sentences' index loads now, if it hasn't. */
    void warm() { if (voice != null) voice.prepare(); }

    void shutdown() {
        quiet();
        earcon.release();
        // the voice stays loaded for the next time Voice opens
        if (tts != null) try { tts.shutdown(); } catch (Throwable ignored) { }
        tts = null;
    }

    private void finished(final String id) {
        main.post(new Runnable() { @Override public void run() {
            if (!("ccnc" + next).equals(id)) return;
            Done d = pending;
            pending = null;
            release();
            if (d != null) d.spoken();
        } });
    }
}
