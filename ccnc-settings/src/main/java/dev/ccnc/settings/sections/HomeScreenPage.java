package dev.ccnc.settings.sections;

import android.app.Activity;
import android.content.Context;
import android.widget.Toast;

import dev.ccnc.common.HomeChoice;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Host;
import dev.ccnc.settings.api.Page;

/**
 * Theme / Screen Layout > Home Screen: which home the Home key opens, and a way to choose again. The Gen5W setup has
 * no such screen, so an "Always" tapped by mistake in Android's Home chooser couldn't be undone ({@link HomeChoice}).
 */
final class HomeScreenPage {
    private HomeScreenPage() {}

    static final String TAB = "Home Screen";

    static void build(final Context x, Page p) {
        p.info("Default Home Screen", HomeChoice.currentLabel(x));
        p.button("Choose Home Screen", new Fn.Act() {
            @Override public void run(final Host h) { choose(x, h); }
        });
        p.note("Choose Home Screen clears the current default and opens the Home chooser. Pick ccNC Home or the stock "
                + "home, then Always to keep it, or Just once to be asked again next time.");
    }

    private static boolean busy;

    static void choose(final Context x, final Host h) {
        if (HomeChoice.current(x) == HomeChoice.NONE) { HomeChoice.ask(x); return; }
        if (busy) return;
        busy = true;
        final Activity a = h.activity();
        new Thread(new Runnable() { @Override public void run() {
            final String err = HomeChoice.reset(x);
            a.runOnUiThread(new Runnable() { @Override public void run() {
                busy = false;
                h.refresh();
                if (err == null) {
                    HomeChoice.ask(x);
                } else {
                    Toast.makeText(a, "Couldn't clear the default home screen (NEMESIS root didn't answer). "
                            + "Reinstalling ccNC for Gen5W also clears it.", Toast.LENGTH_LONG).show();
                }
            } });
        } }, "ccncHomeChoice").start();
    }
}
