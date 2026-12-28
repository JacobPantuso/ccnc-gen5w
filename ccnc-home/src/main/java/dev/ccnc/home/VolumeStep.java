package dev.ccnc.home;

/** Prompt-channel display decisions from upstream 0f1ab2c, preserving Creta's mute behavior. */
final class VolumeStep {
    static final int QUIET = 0, SHOW = 1, WAIT_FOR_VOICE = 2;
    private static final int CARPLAY_PROMPT = 13, ANDROID_AUTO_PROMPT = 18;

    static int action(int oldStream, int oldLevel, boolean oldMute, int stream,
                      int level, boolean mute, int step, boolean voice) {
        if (oldStream < 0) return QUIET;
        if (oldMute != mute) return SHOW;
        if (oldStream != stream) return step == stream ? WAIT_FOR_VOICE : QUIET;
        if (oldLevel == level) return QUIET;
        // A change on the same prompt stream can be Voice borrowing its level.
        if (!voice && (stream == CARPLAY_PROMPT || stream == ANDROID_AUTO_PROMPT)) return WAIT_FOR_VOICE;
        return SHOW;
    }
}
