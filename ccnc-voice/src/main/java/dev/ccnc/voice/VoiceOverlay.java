package dev.ccnc.voice;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;

import dev.ccnc.common.Themes;
import dev.ccnc.common.VoiceText;

/**
 * ccNC Voice on screen: a see-through window over whatever is showing, CarPlay included, with ccNC's light along the
 * bottom edge. It is a window, not an activity, so the app underneath is never paused or stopped: CarPlay keeps its
 * screen and its sound, and is simply still there when Voice closes. (Window as ccNC's seat popup, SeatOverlay:
 * TYPE_SYSTEM_ALERT so it gets touches on 4.4, not focusable so the app underneath keeps the keys.)
 *
 * It listens, works out what was asked on the head unit itself (Brain), does it (Act), says the reply (Speaker) and
 * listens again for a follow-up; silence, or talk that isn't a request (people talking to each other), closes it
 * quietly. Tap to close (or to ask again once answered); the steering wheel voice button again closes it at once.
 * Opened by KeepWarm (OPEN), which ccNC Home's VoiceKey and VoiceActivity start. Main thread only.
 */
final class VoiceOverlay {
    static final String EXTRA_TEXT = "text", EXTRA_KEY = "ccnc.key";
    /** A follow-up nobody starts: closed after this much silence. */
    private static final long FOLLOW_UP_SILENT_MS = 5000;
    /** A second press this soon after opening is the same press arriving twice, not "close". */
    private static final long ECHO_MS = 600;

    private static VoiceOverlay shown;
    private static long openedAt;

    /** Opens Voice, or (the wheel button while it's open) closes it; with "text", asks that instead of listening. */
    static void open(Context c, Intent i) {
        boolean key = i != null && i.getStringExtra(EXTRA_KEY) != null;
        long now = SystemClock.uptimeMillis();
        if (shown != null) {
            if (!key) { shown.begin(i); return; }
            if (now - openedAt < ECHO_MS) { Log.i(Brain.TAG, "voice button again " + (now - openedAt) + " ms after opening: kept open"); return; }
            Log.i(Brain.TAG, "voice button again: closing");
            shown.close();
            return;
        }
        if (key && buttonBlocked(c)) return;
        MediaControl.start(c);
        MediaControl.opened();
        openedAt = now;
        VoiceOverlay o = new VoiceOverlay(c.getApplicationContext());
        if (o.show()) o.begin(i);
    }

    private final Context app;
    private final WindowManager wm;
    private final VoiceView view;
    private final Brain brain;
    /** This open's language (VoiceFiles.lang): French or Spanish when the unit is in it and its pack (ccnc.voice.fr,
     *  ccnc.voice.es) is installed. Hearing, the model, the replies and the voice all follow it. */
    private final String lang;
    private final Act act;
    private final Speaker speaker;
    private final Hearing hearing;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** What the last answer runs once Voice is gone, and how long after: the source picks up its sound again first. */
    private Runnable after;
    private static final long AFTER_MS = 900;
    private Object modes;   // the car's mode manager, for the rear camera; null elsewhere
    private Intent intent;
    private boolean answered, busy, wantEars, attached;
    private boolean followUp;   // this turn listens after a reply: only a real request keeps Voice open
    private int turn;   // a reply from an older turn is dropped

    private final Runnable close = new Runnable() { @Override public void run() { close(); } };

    /** Reversing while Voice is up: the camera must not be covered. */
    private final Runnable camera = new Runnable() { @Override public void run() {
        if (!attached) return;
        if (rearViewOn(modes)) { Log.i(Brain.TAG, "rear camera on: closing"); close(); return; }
        main.postDelayed(this, 400);
    } };

    private final Hearing.Listener ears = new Hearing.Listener() {
        @Override public void status(String s) {
            if (s == null) {   // listening: its sound; the voice's model may load now without slowing that down
                if (!busy && !answered && !followUp) speaker.chime(Earcon.LISTEN);   // a follow-up just listens
                speaker.warm();
            }
            if (!busy && !answered && !(followUp && s == null)) view.listening(s);   // a follow-up keeps the last answer up
        }
        @Override public void level(float v) { view.mic(v); }
        @Override public void partial(String words) { view.heard(shown(words)); }
        @Override public void heard(String text, short[] audio) { if (!followUp) speaker.chime(Earcon.DONE); understand(text, audio); }
        @Override public void nothing(int why) {
            wantEars = false;
            if (why == Hearing.NOT_HEARD && !followUp) speaker.chime(Earcon.DONE);
            if (followUp) { Log.i(Brain.TAG, "no follow-up: closing"); close(); return; }
            show(new Act.Answer(why == Hearing.NOT_INSTALLED ? VoiceText.t(lang, "Speech recognition isn't available.", "La reconnaissance vocale n'est pas disponible.", "El reconocimiento de voz no está disponible.")
                    : why == Hearing.NO_MIC ? VoiceText.t(lang, "The microphone isn't available.", "Le micro n'est pas disponible.", "El micrófono no está disponible.")
                    : VoiceText.t(lang, "I didn't catch that.", "Je n'ai pas compris.", "No te entendí.")));
        }
    };

    private VoiceOverlay(Context c) {
        app = c;
        Themes.apply(app);
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        view = new VoiceView(app);
        String lang = VoiceFiles.lang(app);
        Brain b = Brain.get(app, lang);
        if (b == null && !VoiceFiles.EN.equals(lang)) { Log.w(Brain.TAG, "no " + lang + " model: English"); lang = VoiceFiles.EN; b = Brain.get(app); }
        brain = b;
        this.lang = lang;
        Log.i(Brain.TAG, "language: " + lang);
        view.lang = lang;
        act = new Act(app);
        speaker = new Speaker(app, lang);
        hearing = new Hearing(app);
        hearing.lang = lang;
        hearing.lead = speaker.chimeMs() + 60;   // the room tail too
        view.setOnTap(new VoiceView.Tap() { @Override public void tapped() {
            if (answered) listen(false); else close();
        } });
        modes = modeManager(app);
    }

    private boolean show() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                // not focusable: the app underneath keeps focus and its keys; Voice only needs touches
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.windowAnimations = 0;
        lp.setTitle("ccNC Voice");
        try {
            wm.addView(view, lp);
        } catch (Throwable t) {
            Log.w(Brain.TAG, "voice window not shown", t);
            shutdown();
            return false;
        }
        attached = true;
        shown = this;
        view.start();
        if (modes != null) main.postDelayed(camera, 400);
        return true;
    }

    private void begin(Intent i) {
        intent = i;
        String said = i == null ? null : i.getStringExtra(EXTRA_TEXT);
        if (said != null && !said.trim().isEmpty()) understand(said, null);
        else listen(false);
    }

    private void listen(boolean follow) {
        followUp = follow;
        hearing.silentMs = follow ? FOLLOW_UP_SILENT_MS : 7000;
        hearing.lead = follow ? 0 : speaker.chimeMs() + 60;   // no listening sound on a follow-up: nothing to ignore
        turn++;
        answered = false; busy = false;
        main.removeCallbacks(close);
        speaker.stop();
        speaker.hold();   // the car's media goes down while Voice listens, as with the car's own voice recognition
        if (follow) view.followUp();
        else { view.speaking(false); view.listening(null); }
        wantEars = true;
        hear();
    }

    private void hear() {
        if (!wantEars || !attached) return;
        if (Build.VERSION.SDK_INT >= 23 && app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            wantEars = false;
            show(new Act.Answer(VoiceText.t(lang, "Voice needs the microphone.", "Voice a besoin du micro.", "Voice necesita el micrófono.")));
            return;
        }
        // debug builds: --es wav /path/to/16khz-mono.wav hears a recording instead of the microphone (for the emulator)
        String wav = (app.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 && intent != null
                ? intent.getStringExtra("wav") : null;
        hearing.start(ears, wav == null ? null : new java.io.File(wav));
    }

    /** What was heard (audio: what it sounded like, if it came from the microphone): understand it and do it. */
    private void understand(final String said, short[] audio) {
        final int t = ++turn;
        answered = false; busy = true;
        wantEars = false;
        hearing.stop();
        main.removeCallbacks(close);
        speaker.stop();
        view.speaking(false);
        view.listening(null);
        view.heard(shown(said));
        view.thinking();
        if (brain == null) { show(new Act.Answer(VoiceText.t(lang, "Voice isn't available.", "Voice n'est pas disponible.", "Voice no está disponible."))); return; }
        Brain.Meaning m = brain.understand(app, said);
        // a route request the phrase list turned into a car change or nothing ("take me to the light red"): hear it again too
        boolean misheard = brain.routeLikeHere(said) && (Brain.CHANGES_CAR.matcher(m.intent).find() || "other".equals(m.intent)
                || m.confidence < Brain.SURE);
        // a follow-up that isn't a request (the people in the car talking to each other): just close
        if (followUp && !misheard && ("other".equals(m.intent) || m.confidence < Brain.SURE)) {
            Log.i(Brain.TAG, "follow-up isn't a request (" + m.intent + " " + m.confidence + "): closing");
            close();
            return;
        }
        if (audio != null && ("nav.place".equals(m.intent) || misheard)) {
            // place names aren't in the recogniser's phrase list: hear the sentence again with every word it knows
            hearing.hearAgain(audio, new Hearing.Again() { @Override public void heard(String text) {
                if (t != turn || !attached) return;
                Log.i(Brain.TAG, "heard again: " + text);
                Brain.Meaning again = text == null || text.isEmpty() ? null : brain.understand(app, text);
                if (again != null && "nav.place".equals(again.intent)) { view.heard(shown(text)); act(t, again); }
                else act(t, brain.understand(app, said));
            } });
            return;
        }
        act(t, m);
    }

    /** The words heard as the screen shows them (numbers as digits), in this open's language. */
    private String shown(String words) { return brain != null ? brain.display(words) : words; }

    private void act(final int t, Brain.Meaning m) {
        act.run(m, new Act.Done() { @Override public void answer(Act.Answer a) {
            if (t != turn || !attached) return;
            show(a);
        } });
    }

    private void show(final Act.Answer a) {
        if (!attached) return;
        answered = true; busy = false;
        wantEars = false;
        hearing.stop();
        after = a.after;
        Log.i(Brain.TAG, "reply: " + a.reply + (a.hasCard() ? " | card: " + a.title + " / " + a.sub + " / " + a.big : ""));
        if (a.close && (a.reply == null || a.reply.isEmpty())) { close(); return; }
        view.answer(a);
        view.speaking(true);
        final int t = turn;
        speaker.say(a.spoken(), new Speaker.Done() { @Override public void spoken() {
            if (t != turn) return;
            view.speaking(false);
            if (a.close || !attached) { main.postDelayed(close, 600); return; }
            listen(true);   // a follow-up: "and the passenger's too", "what about tomorrow"
        } });
    }

    /** Gone at once: listening and the reply stop, the car's media comes back, the app underneath is just there. */
    void close() {
        if (!attached) return;
        attached = false;
        if (shown == this) shown = null;
        turn++;
        view.stop();
        try { wm.removeView(view); } catch (Throwable t) { Log.w(Brain.TAG, "voice window", t); }
        shutdown();
        Log.i(Brain.TAG, "closed");
        if (after != null) { main.postDelayed(after, AFTER_MS); after = null; }
    }

    private void shutdown() {
        main.removeCallbacksAndMessages(null);
        hearing.close();
        act.cancel();
        speaker.shutdown();
    }

    /**
     * The steering wheel voice button (ccNC Home's VoiceKey, extra "ccnc.key") does nothing during a call or with the
     * rear camera on, as the car's own key dispatcher does with it. Opening with "text" isn't affected.
     */
    private static boolean buttonBlocked(Context c) {
        try {
            int m = ((android.media.AudioManager) c.getSystemService(Context.AUDIO_SERVICE)).getMode();
            if (m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION
                    || m == android.media.AudioManager.MODE_RINGTONE) {
                Log.i(Brain.TAG, "voice button ignored: call");
                return true;
            }
        } catch (Throwable t) { Log.w(Brain.TAG, "audio mode", t); }
        if (rearViewOn(modeManager(c))) { Log.i(Brain.TAG, "voice button ignored: rear camera"); return true; }
        return false;
    }

    /** The car's mode manager (boot classpath); null on an emulator. */
    private static Object modeManager(Context c) {
        try { return Class.forName("com.hkmc.mode.ModeManager").getConstructor(Context.class).newInstance(c); }
        catch (ClassNotFoundException e) { return null; }   // not a head unit
        catch (Throwable t) { Log.w(Brain.TAG, "mode manager", t); return null; }
    }

    private static boolean rearViewOn(Object modes) {
        if (modes == null) return false;
        try { return Boolean.TRUE.equals(modes.getClass().getMethod("isRearViewOn").invoke(modes)); }
        catch (Throwable t) { return false; }
    }
}
