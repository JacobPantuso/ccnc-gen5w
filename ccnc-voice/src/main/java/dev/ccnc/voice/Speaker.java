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
 * Says the replies on the music stream, which ducks meanwhile. The voice is ccNC Voice's own (Kokoro, offline) when
 * this build has one; otherwise, or when it can't speak, or a reply would have to be made on a unit too slow for it,
 * the unit's own text-to-speech engine (Android's TextToSpeech). Without either the reply is only shown. ASSUMPTION: whether the head
 * unit exposes an engine to apps is unconfirmed; the log says which one answered (ccncVoice).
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
    private final AudioManager audio;
    private final AudioManager.OnAudioFocusChangeListener focus = new AudioManager.OnAudioFocusChangeListener() {
        @Override public void onAudioFocusChange(int change) { }
    };

    Speaker(Context c) {
        audio = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        voice = Kokoro.get(c);
        if (voice != null) voice.prepare();
        try {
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
                    int lang = tts.setLanguage(Locale.getDefault());
                    if (lang < 0) lang = tts.setLanguage(Locale.US);
                    ready = lang >= 0;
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
        if (text == null || text.trim().isEmpty()) { done.spoken(); return; }
        // our own voice; a reply it would have to make on a unit too slow for it goes to the unit's engine, if ready
        if (voice != null) {
            pending = null;
            next++;   // a stopped engine reply finishing now mustn't let the music back up
            waiting = null; waitingDone = null;
            focus();
            voice.say(text, ready, new Kokoro.Done() { @Override public void spoken(boolean said) {
                if (said) { release(); done.spoken(); }
                else engine(text, done);   // it couldn't: the unit's engine, if there is one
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
        p.put(TextToSpeech.Engine.KEY_PARAM_STREAM, String.valueOf(AudioManager.STREAM_MUSIC));
        // the symbols the screen shows, as words
        String spoken = text.replace("°C", " degrees").replace("°F", " degrees").replace("°", " degrees")
                .replace("“", "").replace("”", "");
        if (tts.speak(spoken, TextToSpeech.QUEUE_FLUSH, p) != TextToSpeech.SUCCESS) { pending = null; release(); done.spoken(); }
    }

    boolean speaking() { return (voice != null && voice.speaking()) || (tts != null && ready && tts.isSpeaking()); }

    // the music ducks while the reply is said
    private void focus() {
        try { audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK); } catch (Throwable ignored) { }
    }

    private void release() { try { audio.abandonAudioFocus(focus); } catch (Throwable ignored) { } }

    void stop() {
        pending = null;
        next++;
        waiting = null; waitingDone = null;
        release();
        if (voice != null) voice.stop();
        if (tts != null) try { tts.stop(); } catch (Throwable ignored) { }
    }

    void shutdown() {
        stop();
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
