package dev.ccnc.voice;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import dev.ccnc.common.Themes;

/**
 * ccNC Voice: a see-through layer over the current screen with ccNC's light along the bottom edge. It listens, works out
 * what was asked on the head unit itself (Brain), does it (Act), says the reply (Speaker) and closes.
 *
 * Hearing is Vosk, offline (Hearing); the light follows the microphone's level. A sentence can also come in as the
 * "text" extra:  am start -n dev.ccnc.voice/.VoiceActivity --es text "heat my seat"
 * Tap to close (or to ask again once answered), Back to close.
 */
public final class VoiceActivity extends Activity {
    static final String EXTRA_TEXT = "text";
    private static final long CLOSE_AFTER_MS = 6000;

    private VoiceView view;
    private Brain brain;
    private Act act;
    private Speaker speaker;
    private Hearing hearing;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean answered, busy, asking, resumed, wantEars;
    private int turn;   // a reply from an older turn is dropped

    private final Runnable close = new Runnable() { @Override public void run() { finish(); } };

    private final Hearing.Listener ears = new Hearing.Listener() {
        @Override public void status(String s) { if (!busy && !answered) view.listening(s); }
        @Override public void level(float v) { view.mic(v); }
        @Override public void partial(String words) { view.heard(Brain.digits(words)); }
        @Override public void heard(String text, short[] audio) { understand(text, audio); }
        @Override public void nothing(int why) {
            wantEars = false;
            show(new Act.Answer(why == Hearing.NOT_INSTALLED ? "Speech recognition isn't available."
                    : why == Hearing.NO_MIC ? "The microphone isn't available." : "I didn't catch that."));
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // before anything loads (the voice models are large): a blocked button press just closes
        if (buttonBlocked(getIntent())) { finish(); return; }
        Themes.apply(this);
        view = new VoiceView(this);
        setContentView(view);
        // the car has no system bars here; on a phone-style emulator hide them so the light reaches the edge
        view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        brain = Brain.get(this);
        act = new Act(this);
        speaker = new Speaker(this);
        hearing = new Hearing(this);
        view.setOnTap(new VoiceView.Tap() { @Override public void tapped() {
            if (answered) listen(); else finish();
        } });
        begin(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (buttonBlocked(i)) return;   // keep what's showing
        setIntent(i);
        begin(i);
    }

    /**
     * The steering wheel voice button (opened by ccNC Home's VoiceKey, extra "ccnc.key") does nothing during a call or with the rear
     * camera on, as the car's own key dispatcher does with it. Opening from the menu or with "text" isn't affected.
     */
    private boolean buttonBlocked(Intent i) {
        if (i == null || i.getStringExtra("ccnc.key") == null) return false;
        try {
            int m = ((android.media.AudioManager) getSystemService(AUDIO_SERVICE)).getMode();
            if (m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION
                    || m == android.media.AudioManager.MODE_RINGTONE) {
                android.util.Log.i(Brain.TAG, "voice button ignored: call");
                return true;
            }
        } catch (Throwable t) { android.util.Log.w(Brain.TAG, "audio mode", t); }
        try {   // the car's mode manager (boot classpath); not on an emulator
            Object modes = Class.forName("com.hkmc.mode.ModeManager").getConstructor(android.content.Context.class).newInstance(this);
            if (Boolean.TRUE.equals(modes.getClass().getMethod("isRearViewOn").invoke(modes))) {
                android.util.Log.i(Brain.TAG, "voice button ignored: rear camera");
                return true;
            }
        } catch (ClassNotFoundException e) {
            // not a head unit
        } catch (Throwable t) { android.util.Log.w(Brain.TAG, "rear camera state", t); }
        return false;
    }

    private void begin(Intent i) {
        String said = i == null ? null : i.getStringExtra(EXTRA_TEXT);
        if (said != null && !said.trim().isEmpty()) understand(said, null);
        else listen();
    }

    /** A new turn: listening. */
    private void listen() {
        turn++;
        answered = false; busy = false;
        main.removeCallbacks(close);
        speaker.stop();
        view.speaking(false);
        view.listening(null);
        wantEars = true;
        hear();
    }

    /** Starts the microphone if this turn is listening, the screen is showing and recording is allowed. */
    private void hear() {
        if (!wantEars || !resumed || asking) return;
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            asking = true;   // the permission dialog pauses this screen: that isn't leaving it
            requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 1);
            return;
        }
        // debug builds: --es wav /path/to/16khz-mono.wav hears a recording instead of the microphone (for the emulator)
        String wav = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 && getIntent() != null
                ? getIntent().getStringExtra("wav") : null;
        hearing.start(ears, wav == null ? null : new java.io.File(wav));
    }

    /** What was heard (audio: what it sounded like, if it came from the microphone): understand it and do it. */
    void understand(final String said, short[] audio) {
        final int t = ++turn;
        answered = false; busy = true;
        wantEars = false;
        hearing.stop();
        main.removeCallbacks(close);
        speaker.stop();
        view.speaking(false);
        view.listening(null);
        view.heard(Brain.digits(said));
        view.thinking();
        if (brain == null) { show(new Act.Answer("Voice isn't available.")); return; }
        Brain.Meaning m = brain.understand(this, said);
        // a route request the phrase list turned into a car change or nothing ("take me to the light red"): hear it again too
        boolean misheard = Brain.routeLike(said) && (Brain.CHANGES_CAR.matcher(m.intent).find() || "other".equals(m.intent)
                || m.confidence < Brain.SURE);
        if (audio != null && ("nav.place".equals(m.intent) || misheard)) {
            // place names aren't in the recogniser's phrase list: hear the sentence again with every word it knows
            hearing.hearAgain(audio, new Hearing.Again() { @Override public void heard(String text) {
                if (t != turn || isFinishing()) return;
                android.util.Log.i(Brain.TAG, "heard again: " + text);
                Brain.Meaning again = text == null || text.isEmpty() ? null : brain.understand(VoiceActivity.this, text);
                if (again != null && "nav.place".equals(again.intent)) { view.heard(Brain.digits(text)); act(t, again); }
                else act(t, brain.understand(VoiceActivity.this, said));
            } });
            return;
        }
        act(t, m);
    }

    private void act(final int t, Brain.Meaning m) {
        act.run(m, new Act.Done() { @Override public void answer(Act.Answer a) {
            if (t != turn || isFinishing()) return;
            show(a);
        } });
    }

    private void show(final Act.Answer a) {
        answered = true; busy = false;
        wantEars = false;
        hearing.stop();
        android.util.Log.i(Brain.TAG, "reply: " + a.reply + (a.hasCard() ? " | card: " + a.title + " / " + a.sub + " / " + a.big : ""));
        if (a.close && (a.reply == null || a.reply.isEmpty())) { finish(); return; }
        view.answer(a);
        view.speaking(true);
        final int t = turn;
        speaker.say(a.reply, new Speaker.Done() { @Override public void spoken() {
            if (t != turn) return;
            view.speaking(false);
            main.postDelayed(close, a.close ? 600 : CLOSE_AFTER_MS);
        } });
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        view.start();
        if (!asking) hear();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        asking = false;
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) hear();
        else if (wantEars) { wantEars = false; show(new Act.Answer("Voice needs the microphone.")); }
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        if (!asking) hearing.stop();   // listening starts again on resume while this turn still wants it
        view.stop();
    }

    @Override protected void onStop() {
        super.onStop();
        if (asking) return;
        // covered by something else (an app or the map it opened): nothing more to say. (Not on pause: a new request
        // while this screen is open pauses it for a moment too.)
        speaker.stop();
        hearing.stop();
        if (!isFinishing() && !busy) finish();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        if (hearing != null) hearing.close();   // null: closed at once by a blocked button press
        if (act != null) act.cancel();
        if (speaker != null) speaker.shutdown();
    }

    @Override public void onBackPressed() { finish(); }
}
