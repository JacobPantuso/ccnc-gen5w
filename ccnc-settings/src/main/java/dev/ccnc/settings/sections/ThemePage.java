package dev.ccnc.settings.sections;

import android.app.Activity;
import android.content.Context;

import dev.ccnc.common.FontPrompt;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.ThemePacks;
import dev.ccnc.common.ThemeVideoPrompt;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Host;
import dev.ccnc.settings.api.Page;

/**
 * The Theme Settings tab (Screen Theme), shown while the theme in use comes with its own font and/or start-up video.
 * Each is a choice between ccNC's and the theme's; the theme's font asks first with the sizing warning (FontPrompt),
 * the theme's video with the restart warning (ThemeVideoPrompt).
 */
public final class ThemePage {
    private ThemePage() {}

    public static final String TAB = "Theme Settings";

    /** The theme pack in use when it has a font or start-up video (so the tab is shown), else null. */
    public static ThemePacks.Pack current(Context c, String themeId) {
        if (themeId == null || !themeId.startsWith("pack.")) return null;
        ThemePacks.Pack p = ThemePacks.find(c, themeId.substring(5));
        return p != null && p.extras() ? p : null;
    }

    public static void fill(Page page, final ThemePacks.Pack p) {
        final Host h = page.host();
        final Activity a = h.activity();
        if (p.font != null) {
            page.heading("Font");
            page.radios(new String[]{"ccNC", p.font.name}, new Fn.Int() {
                @Override public int get() { return p.id.equals(Fonts.chosen(a)) ? 1 : 0; }
            }, new Fn.SetInt() {
                @Override public void set(int v) {
                    boolean mine = p.id.equals(Fonts.chosen(a));
                    if (v == 1 && !mine) FontPrompt.ask(a, p, refresh(h));
                    else if (v == 0 && mine) FontPrompt.set(a, null);
                }
            });
        }
        // The video goes in as a NEMESIS package (ccNC Home's ThemeVideo): not offered on an HMG-API unit without NEMESIS.
        if (p.bootVideo != null && p.bootVideo.length() > 0 && dev.ccnc.common.Backend.nemesis()) {
            page.heading("Start-up Video");
            page.radios(new String[]{"ccNC", p.name + "'s Video"}, new Fn.Int() {
                // The choice shows at once, while NEMESIS is still putting it in and before the restart.
                @Override public int get() { return p.id.equals(ThemeVideoPrompt.chosen(a)) ? 1 : 0; }
            }, new Fn.SetInt() {
                @Override public void set(int v) {
                    if (ThemeVideoPrompt.busy(a)) {   // one change at a time
                        dev.ccnc.common.Notice.show(a.getApplicationContext(), "The start-up video is still being changed.");
                        h.refresh();
                        return;
                    }
                    boolean mine = p.id.equals(ThemeVideoPrompt.chosen(a));
                    if (v == 1 && !mine) ThemeVideoPrompt.askInstall(a, p.id, p.name, refresh(h));
                    else if (v == 0 && mine) ThemeVideoPrompt.askRemove(a, refresh(h));
                }
            });
        }
    }

    private static final android.os.Handler UI = new android.os.Handler(android.os.Looper.getMainLooper());
    private static boolean waiting;

    /**
     * A Screen Theme page was left (or Setup was): after a start-up video change made here, offer the restart once the
     * video is in. Main thread.
     */
    public static void left(final Host h) {
        if (waiting) return;
        // A change made here: wait for it to go in. One made elsewhere (Home's theme picker) and not yet asked about
        // is offered too (Home asks itself when it's in front: ThemeVideo.offer is shared).
        final boolean mine = ThemeVideoPrompt.changed;
        waiting = true;
        final long until = android.os.SystemClock.uptimeMillis() + 15 * 60 * 1000L;
        new Thread(new Runnable() { @Override public void run() {
            Activity a = h.activity();
            if (mine) while (ThemeVideoPrompt.busy(a) && android.os.SystemClock.uptimeMillis() < until) android.os.SystemClock.sleep(1000);
            final boolean offer = ThemeVideoPrompt.offer(a);
            final boolean stillBusy = mine && ThemeVideoPrompt.busy(a);
            UI.post(new Runnable() { @Override public void run() {
                waiting = false;
                final Activity a = h.activity();
                if (mine && !stillBusy) ThemeVideoPrompt.changed = false;
                if (!offer || a.isFinishing()) return;
                try {
                    new dev.ccnc.common.Popup(a, "Start-up Video Changed",
                            "Restart now to see it the next time you start the car, or it changes at the next restart.")
                            .buttons(new String[]{"Later", "Restart Now"}, new dev.ccnc.common.Popup.Pick() {
                                @Override public void onPick(int i) {
                                    new Thread(new Runnable() { @Override public void run() { ThemeVideoPrompt.asked(a); } }, "ccncAsked").start();
                                    if (i != 1) return;
                                    new Thread(new Runnable() { @Override public void run() {
                                        String r = dev.ccnc.common.SystemChanges.restart();
                                        android.util.Log.w("ccncThemeVideo", "restart didn't happen: " + r);
                                    } }, "ccncRestart").start();
                                }
                            }).show();
                } catch (Throwable t) { /* not in front: offered again on the next leave or return */ }
            } });
        } }, "ccncThemeVideoWait").start();
    }

    private static Runnable refresh(final Host h) {
        return new Runnable() { @Override public void run() { h.refresh(); } };
    }
}
