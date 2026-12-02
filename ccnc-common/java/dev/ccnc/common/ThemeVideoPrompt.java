package dev.ccnc.common;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/**
 * Asks before a theme's own start-up video goes in or comes out (ccNC Home's ThemeVideo, a NEMESIS LivePatch package
 * that needs a restart). Used by the theme's own page in Setup (ThemePage), never for automatic theme changes.
 */
public final class ThemeVideoPrompt {
    private ThemeVideoPrompt() {}

    private static final String TAG = "ccncThemeVideo";
    private static final Uri URI = Uri.parse("content://dev.ccnc.home.theme");

    /** Asks before the pack's start-up video goes in (a NEMESIS package, then a restart); after runs when it closes. */
    public static void askInstall(final Activity a, final String pack, String name, final Runnable after) {
        Popup pop = new Popup(a, "Use " + name + "'s Start-up Video?",
                "The head unit restarts once it's installed. You can go back to ccNC's video on this page.")
                .buttons(new String[]{"Cancel", "Use Video and Restart"}, new Popup.Pick() {
                    @Override public void onPick(int i) {
                        if (i != 1) return;
                        new Thread(new Runnable() { @Override public void run() { call(a, "video_install", pack); } }).start();
                    }
                });
        dismissed(a, pop, after);
        pop.show();
    }

    /** Goes back to ccNC's own start-up video, after asking; after runs when it closes. */
    public static void askRemove(final Activity a, Runnable after) {
        Popup pop = new Popup(a, "Use ccNC's Start-up Video?", "The theme's start-up video is removed. ccNC's video plays from the next restart.")
                .buttons(new String[]{"Cancel", "Use ccNC's Video"}, new Popup.Pick() {
                    @Override public void onPick(int i) {
                        if (i != 1) return;
                        new Thread(new Runnable() { @Override public void run() { call(a, "video_remove", null); } }).start();
                    }
                });
        dismissed(a, pop, after);
        pop.show();
    }

    private static void dismissed(final Activity a, Popup pop, final Runnable after) {
        if (after != null) pop.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface d) { if (!a.isFinishing()) after.run(); }
        });
    }

    /** The installed theme video's pack id, or null for ccNC's own (blocking). */
    public static String current(android.content.Context c) {
        Bundle b = call(c, "video_info", null);
        return b == null ? null : b.getString("current");
    }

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
