package dev.ccnc.home;

/**
 * Who may show the phone's map, and when (MapHost). Every surface handed out gets a new, larger generation; an answer for
 * an older one is ignored, so a late "visible" never uncovers a surface that was replaced. Plain Java (test/MapLinkTest).
 */
final class MapLink {
    static final int VERSION = 1;
    /** What the renderer reports about the surface it was given. */
    static final int WAITING = 0, VISIBLE = 1, HIDDEN = 2, BUSY = 3, DENIED = 4, FAILED = 5;

    private Object sink;
    private int generation;
    private boolean out, visible, refused;

    /** A renderer offers itself; it replaces the one before. False: a version this Home doesn't know. */
    synchronized boolean offer(int version, Object s) {
        if (version != VERSION || s == null) return false;
        sink = s; out = visible = refused = false;
        return true;
    }

    /** The renderer is gone. False when a newer one has already taken its place. */
    synchronized boolean lost(Object s) {
        if (s != sink) return false;
        sink = null; out = visible = refused = false;
        return true;
    }

    synchronized Object sink() { return sink; }
    /** There is a renderer and it hasn't turned this Home down. */
    synchronized boolean usable() { return sink != null && !refused; }
    synchronized boolean visible() { return visible; }

    /** The generation for a new surface. */
    synchronized int attach() { out = true; visible = false; return ++generation; }

    /** The surface is being taken back: nothing about it counts any more. */
    synchronized void detach() { out = visible = false; }

    /** True when the answer is about the surface that is out now. */
    synchronized boolean state(int gen, int result) {
        if (!out || gen != generation || result < WAITING || result > FAILED) return false;
        visible = result == VISIBLE;
        if (result == DENIED || result == FAILED || result == BUSY) refused = true;
        return true;
    }

    /** The unit's system processes only (the CarPlay app runs as one), checked on each call. A debug build takes any. */
    static boolean trusted(int uid, boolean debuggable) { return uid == 1000 || debuggable; }
}
