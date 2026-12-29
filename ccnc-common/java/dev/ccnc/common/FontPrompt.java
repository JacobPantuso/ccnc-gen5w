package dev.ccnc.common;

import android.app.Activity;
import android.content.ContentValues;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Theme fonts (theme.json "font"), chosen on the theme's own page in Setup (ThemePage). A theme's font is only used
 * after a warning that shows it next to ccNC's font and lists what Fonts.compare found; going back to ccNC's font
 * doesn't ask.
 */
public final class FontPrompt {
    private FontPrompt() {}

    /** An activity that rebuilds itself in place when the font changes (Setup keeps its page); others are recreated. */
    public interface Rebuild { void fontChanged(); }

    private static final Uri THEME = Uri.parse("content://dev.ccnc.home.theme/theme");

    /** Asks before a theme's font is used (warning, preview of both fonts); after runs when it's closed without it. */
    public static void ask(Activity a, ThemePacks.Pack p, Runnable after) { warn(a, p, false, after); }

    /** Uses a theme's font (null: ccNC's) and rebuilds the screen. */
    public static void set(Activity a, String packId) {
        try {
            ContentValues v = new ContentValues();
            v.put("font", packId == null ? "" : packId);
            a.getContentResolver().update(THEME, v, null, null);
        } catch (Throwable ignored) { }
        Themes.apply(a);
        if (a instanceof Rebuild) ((Rebuild) a).fontChanged(); else if (!a.isFinishing()) a.recreate();
    }

    /** Measures the font against ccNC's (off the UI thread), then shows the warning with a preview of both. */
    private static void warn(final Activity a, final ThemePacks.Pack p, final boolean fromTheme, final Runnable then) {
        new Thread(new Runnable() { @Override public void run() {
            final List<String> diff = Fonts.compare(a, p);
            final Typeface[] mine = {Fonts.preview(a, p, Fonts.NUMERIC_SEMIBOLD), Fonts.preview(a, p, Fonts.REGULAR)};
            final Typeface[] base = {Fonts.preview(a, null, Fonts.NUMERIC_SEMIBOLD), Fonts.preview(a, null, Fonts.REGULAR)};
            a.runOnUiThread(new Runnable() { @Override public void run() {
                if (a.isFinishing()) return;
                if (diff == null) {
                    dev.ccnc.common.Notice.warn(a, Lang.f("{} can't be used: the head unit can't read its font file.", Lang.asIs(p.font.name)));
                    if (then != null) then.run();
                    return;
                }
                final boolean[] used = {false};
                Popup pop = new Popup(a, Lang.f("Use {}?", Lang.asIs(p.font.name)),
                        (fromTheme ? Lang.f("{} comes with its own font. ", Lang.asIs(p.name)) : "")
                                + Lang.part("Some ccNC screens may look off with it."));
                LinearLayout cards = new LinearLayout(a);
                cards.addView(sample(a, pop, "ccNC", base), weight(a, 0));
                cards.addView(sample(a, pop, p.font.name, mine), weight(a, 12));
                pop.view(cards);
                pop.notes(diff.isEmpty() ? null : "Compared with ccNC's font",
                        diff.isEmpty() ? new String[]{"Sized close to ccNC's font."} : diff.toArray(new String[0]));
                pop.buttons(new String[]{fromTheme ? "Not Now" : "Cancel", "Use Font"}, new Popup.Pick() {
                    @Override public void onPick(int i) { if (i == 1) { used[0] = true; set(a, p.id); } }
                });
                pop.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(android.content.DialogInterface d) {
                        if (then != null && !used[0] && !a.isFinishing()) then.run();   // a rebuilt screen asks nothing more
                    }
                });
                pop.show();
            } });
        } }, "ccncFontCheck").start();
    }

    /** A preview card: the font's name, a clock and a few ccNC labels set in it. */
    private static View sample(Activity a, Popup pop, String name, Typeface[] f) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(pop.px(18), pop.px(10), pop.px(18), pop.px(12));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(16 * a.getResources().getDisplayMetrics().density);
        g.setColor(Popup.softFill());
        c.setBackgroundDrawable(g);
        c.addView(pop.text(name, 13, Palette.SUBTEXT, Fonts.SEMIBOLD));
        TextView clock = pop.text("8:36", 34, Palette.TEXT, Fonts.REGULAR);
        if (f[0] != null) clock.setTypeface(f[0]);
        clock.setIncludeFontPadding(false);
        clock.setPadding(0, pop.px(4), 0, pop.px(2));
        c.addView(clock);
        TextView words = pop.text("Navigation · Media · 72°", 16, Palette.TEXT, Fonts.REGULAR);
        if (f[1] != null) words.setTypeface(f[1]);
        words.setSingleLine(true);
        words.setEllipsize(android.text.TextUtils.TruncateAt.END);
        c.addView(words);
        c.setGravity(Gravity.LEFT);
        return c;
    }

    private static LinearLayout.LayoutParams weight(Activity a, int leftDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);   // both cards as tall as the taller
        lp.leftMargin = Math.round(leftDp * a.getResources().getDisplayMetrics().density);
        return lp;
    }
}
