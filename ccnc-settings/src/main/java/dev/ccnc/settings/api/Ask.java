package dev.ccnc.settings.api;

import android.app.Activity;

import dev.ccnc.common.Keyboard;
import dev.ccnc.common.Popup;

/** ccNC-styled questions for the Setup pages: a yes/no confirmation and a one-line text entry. */
public final class Ask {
    private Ask() {}

    public interface Text { void onText(String value); }

    /** Confirmation popup (ccNC Popup): runs yes only when the user picks the action label. Nothing happens otherwise. */
    public static void confirm(Activity a, String title, String message, String action, final Runnable yes) {
        try {
            new Popup(a, title, message).options(new String[] { action, "Cancel" }, -1, new Popup.Pick() {
                @Override public void onPick(int index) { if (index == 0) try { yes.run(); } catch (Throwable ignored) { } }
            }).show();
        } catch (Throwable t) { /* activity gone */ }
    }

    /**
     * One line of text on ccNC's keyboard. done gets the trimmed text on Done. A password is shown as it is typed, so the
     * driver can check it.
     */
    public static void text(final Activity a, String title, String initial, boolean password, int maxLen, final Text done) {
        Keyboard.ask(a, title, initial, maxLen, Keyboard.PLAIN, new Keyboard.Done() {
            @Override public void onText(String s) { done.onText(s); }
        });
    }
}
