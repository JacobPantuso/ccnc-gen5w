package dev.ccnc.common;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/**
 * Asks before a theme's own start-up video goes in or comes out (ccNC Home's ThemeVideo, a NEMESIS LivePatch package
 * that needs a restart). Used by the theme's own page in Setup (ThemePage), never for automatic theme changes. The video follows a
 * theme picked by hand without asking ({@link #follow}).
 */
public final class ThemeVideoPrompt {
    private ThemeVideoPrompt() {}

    private static final String TAG = "ccncThemeVideo";
    private static final Uri URI = Uri.parse("content://dev.ccnc.home.theme");

    /** The owner started a video change in this process; Setup offers the restart when the page is left. */
    public static volatile boolean changed;

    /** Asks before the pack's start-up video goes in (a NEMESIS package, then a restart); after runs when it closes. */
    public static void askInstall(final Activity a, final String pack, String name, final Runnable after) {
        final boolean[] picked = {false};
        Popup pop = new Popup(a, "Use " + name + "'s Start-up Video?",
                "A restart is needed to finish.")
                .buttons(new String[]{"Cancel", "Use Video"}, new Popup.Pick() {
                    @Override public void onPick(int i) {
                        if (i != 1) return;
                        picked[0] = true;
                        changed = true;
                        start(a, "video_install", pack, after);
                    }
                });
        dismissed(a, pop, picked, after);
        pop.show();
    }

    /** Goes back to ccNC's own start-up video, after asking; after runs when it closes. */
    public static void askRemove(final Activity a, Runnable after) {
        final boolean[] picked = {false};
        Popup pop = new Popup(a, "Use ccNC's Start-up Video?", "A restart is needed to finish.")
                .buttons(new String[]{"Cancel", "Use ccNC's Video"}, new Popup.Pick() {
                    @Override public void onPick(int i) {
                        if (i != 1) return;
                        picked[0] = true;
                        changed = true;
                        start(a, "video_remove", null, after);
                    }
                });
        dismissed(a, pop, picked, after);
        pop.show();
    }

    /** Cancelled (or closed): after runs at once. A confirmed change runs it from {@link #start} instead. */
    private static void dismissed(final Activity a, Popup pop, final boolean[] picked, final Runnable after) {
        if (after != null) pop.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) { if (!picked[0] && !a.isFinishing()) after.run(); }
        });
    }

    /**
     * Asks Home to start the change, then runs after on the main thread. Only then does Home report the new choice
     * (video_info "chosen"): a page refreshed before that showed the old video picked again.
     */
    private static void start(final Activity a, final String method, final String arg, final Runnable after) {
        new Thread(new Runnable() { @Override public void run() {
            call(a, method, arg);
            if (after != null) a.runOnUiThread(new Runnable() { @Override public void run() { if (!a.isFinishing()) after.run(); } });
        } }, "ccncThemeVideoStart").start();
    }

    /**
     * The owner picked this theme by hand: the start-up video follows it. A theme with its own video brings it along; any
     * other theme goes back to ccNC's when a theme's video is in. Setup then offers the restart, or Later. Never call
     * this for automatic theme changes (Day/Night, profiles): it needs a restart. Any thread.
     */
    public static void follow(android.content.Context c, final String themeId) {
        if (themeId == null || !Backend.nemesis()) return;   // the video is a NEMESIS package
        final android.content.Context app = c.getApplicationContext();
        final String pack = themeId.startsWith("pack.") ? themeId.substring(5) : null;
        new Thread(new Runnable() { @Override public void run() {
            Bundle b = call(app, "video_info", pack);
            if (b == null || b.getBoolean("busy")) return;
            String current = b.getString("current");
            if (pack != null && b.getBoolean("has")) { if (!pack.equals(current)) { changed = true; call(app, "video_install", pack); } }
            else if (current != null) { changed = true; call(app, "video_remove", null); }
        } }, "ccncThemeFollow").start();
    }

    /** The installed theme video's pack id, or null for ccNC's own (blocking). */
    public static String current(android.content.Context c) {
        Bundle b = call(c, "video_info", null);
        return b == null ? null : b.getString("current");
    }

    /** The video the owner chose, also while it is still going in: a pack id, or null for ccNC's own (blocking). */
    public static String chosen(android.content.Context c) {
        Bundle b = call(c, "video_info", null);
        return b == null ? null : b.containsKey("chosen") ? b.getString("chosen") : b.getString("current");
    }

    /** The video was changed since this start, so the new one plays after a restart (blocking). */
    public static boolean restartNeeded(android.content.Context c) {
        Bundle b = call(c, "video_info", null);
        return b != null && b.getBoolean("restart", false);
    }

    /**
     * The restart for the last start-up video change should be offered now: it's in, and the owner hasn't been asked
     * about it yet (from Home or Setup; Later counts). Blocking.
     */
    public static boolean offer(android.content.Context c) {
        Bundle b = call(c, "video_info", null);
        return b != null && b.getBoolean("offer", false);
    }

    /** The owner was asked about that restart (Restart Now or Later): not offered again until the next change. */
    public static void asked(android.content.Context c) { call(c, "video_asked", null); }

    /** True while a theme video install or removal is still running (blocking). */
    public static boolean busy(android.content.Context c) {
        Bundle b = call(c, "video_info", null);
        return b != null && b.getBoolean("busy", false);
    }

    private static Bundle call(android.content.Context c, String method, String arg) {
        try { return c.getContentResolver().call(URI, method, arg, null); }
        catch (Throwable t) { Log.w(TAG, method + ": " + t); return null; }
    }
}
