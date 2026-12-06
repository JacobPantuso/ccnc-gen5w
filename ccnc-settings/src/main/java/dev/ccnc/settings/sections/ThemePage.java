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
        if (p.bootVideo != null && p.bootVideo.length() > 0) {
            page.heading("Start-up Video");
            page.radios(new String[]{"ccNC", p.name + "'s Video"}, new Fn.Int() {
                // The choice shows at once, while NEMESIS is still putting it in and before the restart.
                @Override public int get() { return p.id.equals(ThemeVideoPrompt.chosen(a)) ? 1 : 0; }
            }, new Fn.SetInt() {
                @Override public void set(int v) {
                    if (ThemeVideoPrompt.busy(a)) {   // one change at a time; the page says it's under way
                        h.refresh();
                        return;
                    }
                    boolean mine = p.id.equals(ThemeVideoPrompt.chosen(a));
                    if (v == 1 && !mine) ThemeVideoPrompt.askInstall(a, p.id, p.name, refresh(h));
                    else if (v == 0 && mine) ThemeVideoPrompt.askRemove(a, refresh(h));
                }
            });
            boolean busy = ThemeVideoPrompt.busy(a);
            page.note(busy ? "Changing the start-up video\u2026"
                    : ThemeVideoPrompt.restartNeeded(a) ? "The new video plays after a restart."
                    : "Changing the video needs a restart.");
            if (busy) a.getWindow().getDecorView().postDelayed(new Runnable() {   // until it's in
                @Override public void run() { if (!a.isFinishing()) h.refresh(); }
            }, 2000);
        }
    }

    private static Runnable refresh(final Host h) {
        return new Runnable() { @Override public void run() { h.refresh(); } };
    }
}
