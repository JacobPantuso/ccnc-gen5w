package dev.ccnc.voice;

import android.content.Context;
import android.media.AudioManager;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Voice's turn on the car's speakers, the way the car's own voice recognition takes it (HKMC_VoiceHandler, VoiceMain:
 * startVUIMode, "VR TTS"):
 *  - audio focus on the unit's TTS stream (AudioManager.STREAM_TTS, 9) with GAIN_TRANSIENT, after
 *    setModeManagerExtension(false);
 *  - the amplifier's VUI channel (MicomAudioManager.startAudio(StreamType.VUI = 6), sound position 3), which lowers the
 *    car's media (radio, USB, Bluetooth, CarPlay) and makes the volume knob and its slider set the voice volume;
 *  - endAudio(VUI) and the focus back when the turn is over.
 * The sound plays on STREAM_TTS, as the car's own prompts do (AudioTrack stream 9 in its log): the VUI channel mutes
 * the music stream along with the media. Where there's no car (the emulator) the music just ducks and the sound
 * stays on the music stream. Begin and end may be called any number of times. Main thread.
 *
 * Not over CarPlay or Android Auto: the car tells the projection about every VUI start (ModeManager VUI ->
 * DipoActivity/DipoService onVuiStart), and CarPlay then borrows the main audio AND the screen ("borrowScreen
 * VUI_START"), pauses and hands the screen to the car's home: CarPlay closed under Voice. There Voice speaks the way
 * the car's navigation speaks its guidance (HKMC_Navi: startAudio(StreamType.NAVI = 3), AudioTrack on stream 12): the
 * amplifier lowers the media under it and the knob sets the guidance volume, with no mode change, so CarPlay keeps its
 * screen; and no audio focus is taken from it (that makes CarPlay "borrowMainAudio", pausing it).
 * Not the car's own NAVI channel (3) though: its type is TYPE_TTS_NAVI_OEM (0x33), which the volume knob ignores
 * (MicomAudioService.getCurStreamTypebyStack follows a navigation-stack stream only of type TYPE_TTS_NAVI 0x34 or
 * TYPE_TTS_MIXING 0x35), so the knob turned the media. The projection's own prompt channel is type 0x34: CarPlay's
 * DiPOALT (13), Android Auto's AANAVI (18). The knob sets that while Voice speaks, as during a CarPlay Maps prompt.
 * That channel's volume is the projection's navigation volume, so Voice lends it: at begin it saves it and sets it to
 * the Voice volume (the car's VUI volume, what the knob sets for Voice away from CarPlay); at end whatever the knob
 * made it becomes the Voice volume and the navigation volume goes back. Levels are set without the car's own popup.
 *
 * ccNC Home's volume popup is told which channel is Voice's (VOICE_CHANNEL, on and off), so it says "Voice".
 */
final class CarAudio {
    private static final int VUI = 6, SOUND_POSITION = 3, NAVI_STREAM = 12;
    /** The projections' own navigation-prompt channels (MicomAudioManagerConstant.StreamType DiPOALT, AANAVI). */
    private static final int CARPLAY_PROMPT = 13, ANDROID_AUTO_PROMPT = 18;
    private static final int UI_NOSHOW = 0xd;   // MicomAudioManagerConstant VOLUME_SET_UI_OPTION_NOSHOW
    /** To ccNC Home's volume popup: extra "channel" is Voice's amplifier channel now, -1 when it's done. */
    static final String VOICE_CHANNEL = "dev.ccnc.voice.CHANNEL";
    private static final String CARPLAY = "com.daudio.app.dipo", ANDROID_AUTO = "com.hkmc.software.connectivity.androidauto";

    private final AudioManager audio;
    private final AudioManager.OnAudioFocusChangeListener listener = new AudioManager.OnAudioFocusChangeListener() {
        @Override public void onAudioFocusChange(int change) { }
    };
    private Object micom;                  // com.hkmc.media.MicomAudioManager, null when not a head unit
    private Method start, end, getParam, setParam, position, getVolume, setVolume;
    private int lentVolume = -1;           // the projection's navigation volume while Voice uses its channel
    private int ttsStream = -1;            // AudioManager.STREAM_TTS on the unit
    private boolean on;
    private int channel = VUI;             // this turn's amplifier channel: VUI, or the projection's prompt channel
    private final Context app;

    CarAudio(Context c) {
        app = c.getApplicationContext();
        audio = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
        try {
            ttsStream = AudioManager.class.getField("STREAM_TTS").getInt(null);
            Class<?> m = Class.forName("com.hkmc.media.MicomAudioManager");
            micom = m.getConstructor(Context.class).newInstance(c.getApplicationContext());
            start = m.getMethod("startAudio", int.class);
            end = m.getMethod("endAudio", int.class);
            try {
                getVolume = m.getMethod("getVolume", int.class);
                setVolume = m.getMethod("setVolume", int.class, int.class, int.class);
            } catch (Throwable t) { getVolume = setVolume = null; }
            try {
                getParam = m.getMethod("getStreamTypeParameter", int.class);
                Class<?> p = Class.forName("com.hkmc.media.StreamTypeParameter");
                setParam = m.getMethod("setStreamTypeParameter", int.class, p);
                position = p.getMethod("setSoundPosition", int.class);
            } catch (Throwable t) { getParam = null; }
        } catch (Throwable t) {   // not a head unit
            micom = null;
        }
    }

    /** The stream to play the reply on. */
    int stream() {
        if (micom == null || ttsStream < 0) return AudioManager.STREAM_MUSIC;
        return channel == VUI ? ttsStream : NAVI_STREAM;
    }

    /** Voice is listening or speaking: the car's media goes down. */
    void begin() {
        if (on) return;
        on = true;
        if (micom == null) {
            try { audio.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK); } catch (Throwable ignored) { }
            return;
        }
        String front = front();
        // CarPlay playing underneath counts too: the voice channel would make CarPlay pause its music for Voice
        if (!ANDROID_AUTO.equals(front) && dev.ccnc.common.CarMedia.currentMode(app) == MODE_CARPLAY) front = CARPLAY;
        if (CARPLAY.equals(front) || ANDROID_AUTO.equals(front)) {
            channel = CARPLAY.equals(front) ? CARPLAY_PROMPT : ANDROID_AUTO_PROMPT;
            lend();
            tell(channel);
            try {
                Object ok = start.invoke(micom, channel);
                Log.i(Brain.TAG, "car audio: prompt channel " + (Boolean.TRUE.equals(ok) ? "on" : "refused") + " (over " + front + ")");
            } catch (Throwable t) { Log.w(Brain.TAG, "car audio: prompt channel failed", t); }
            return;
        }
        channel = VUI;
        tell(VUI);
        try { AudioManager.class.getMethod("setModeManagerExtension", boolean.class).invoke(audio, false); } catch (Throwable ignored) { }
        try { audio.requestAudioFocus(listener, ttsStream, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT); } catch (Throwable t) { Log.w(Brain.TAG, "voice focus", t); }
        try {
            if (getParam != null) {
                Object p = getParam.invoke(micom, VUI);
                if (p != null) { position.invoke(p, SOUND_POSITION); setParam.invoke(micom, VUI, p); }
            }
        } catch (Throwable t) { Log.w(Brain.TAG, "voice sound position", t); }
        try {
            Object ok = start.invoke(micom, VUI);
            Log.i(Brain.TAG, "car audio: voice channel " + (Boolean.TRUE.equals(ok) ? "on" : "refused"));
        } catch (Throwable t) { Log.w(Brain.TAG, "car audio: voice channel failed", t); }
    }

    /** Voice is done: the car's media comes back. */
    void end() {
        if (!on) return;
        on = false;
        if (micom != null) {
            try { end.invoke(micom, channel); Log.i(Brain.TAG, "car audio: " + (channel == VUI ? "voice" : "prompt") + " channel off"); }
            catch (Throwable t) { Log.w(Brain.TAG, "car audio: end failed", t); }
            tell(-1);
            if (channel != VUI) { giveBack(); return; }   // no focus was taken
        }
        try { audio.abandonAudioFocus(listener); } catch (Throwable ignored) { }
    }

    /** The prompt channel's volume becomes the Voice volume for this turn (its own level saved). */
    private void lend() {
        lentVolume = -1;
        if (getVolume == null) return;
        try {
            int nav = (Integer) getVolume.invoke(micom, channel), voice = (Integer) getVolume.invoke(micom, VUI);
            if (nav < 0 || voice < 0) return;
            lentVolume = nav;
            if (voice != nav) setVolume.invoke(micom, channel, voice, UI_NOSHOW);
            Log.i(Brain.TAG, "car audio: voice volume " + voice + " (navigation " + nav + " kept)");
        } catch (Throwable t) { Log.w(Brain.TAG, "car audio: volume", t); }
    }

    /** What the knob set during the turn is the Voice volume now; the navigation volume goes back. */
    private void giveBack() {
        if (lentVolume < 0 || getVolume == null) return;
        try {
            int v = (Integer) getVolume.invoke(micom, channel);
            if (v >= 0 && v != (Integer) getVolume.invoke(micom, VUI)) setVolume.invoke(micom, VUI, v, UI_NOSHOW);
            if (v != lentVolume) setVolume.invoke(micom, channel, lentVolume, UI_NOSHOW);
            Log.i(Brain.TAG, "car audio: voice volume now " + v + ", navigation back to " + lentVolume);
        } catch (Throwable t) { Log.w(Brain.TAG, "car audio: volume back", t); }
        lentVolume = -1;
    }

    /** ccNC Home's volume popup: the knob is setting Voice's channel now (or no longer: -1). */
    private void tell(int ch) {
        try {
            app.sendBroadcast(new android.content.Intent(VOICE_CHANNEL).setPackage("dev.ccnc.home").putExtra("channel", ch),
                    "dev.ccnc.permission.VOICE");
        } catch (Throwable t) { Log.w(Brain.TAG, "voice channel to Home", t); }
    }

    /** The app in front (GET_TASKS), or null. */
    @SuppressWarnings("deprecation")
    /** ModeConstants.ModeType.DIPO: CarPlay has the sound. */
    private static final int MODE_CARPLAY = 0x73;

    private String front() {
        try {
            java.util.List<android.app.ActivityManager.RunningTaskInfo> t =
                    ((android.app.ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(1);
            return t == null || t.isEmpty() ? null : t.get(0).topActivity.getPackageName();
        } catch (Throwable e) { return null; }
    }
}
