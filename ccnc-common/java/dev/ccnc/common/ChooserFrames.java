package dev.ccnc.common;

/** Host chooser drawing only. The stock screen is still checked on every frame. */
final class ChooserFrames {
    static final int NONE = 0, RING = 1, FULL = 2;
    private boolean wasMoving = true;
    private boolean wasCounting;
    private long lastRing;

    int repaint(boolean moving, boolean counting, long now) {
        // Paint the exact final pose even if a slow frame skipped the end of a transition.
        boolean full = moving || wasMoving || counting != wasCounting;
        wasMoving = moving;
        wasCounting = counting;
        if (full) {
            lastRing = now;
            return FULL;
        }
        if (!counting || now - lastRing < 50) return NONE;
        lastRing = now;
        return RING;
    }
}
