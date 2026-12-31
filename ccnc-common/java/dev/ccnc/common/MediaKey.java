package dev.ccnc.common;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * The car's MEDIA key on every ccNC screen. While a source plays, the unit's key dispatcher hands the key
 * (KEYCODE_SHORTCUT_MEDIA, 251) first to the app in front and only if that app leaves it to the current source's
 * own service, which opens its stock screen (Bluetooth Audio's MusicActivityNew, and so on). So each ccNC screen
 * takes the key itself: ccNC Media opens, or, from ccNC Media, Home (as the stock key closes the source screen).
 * The stock source-list broadcast (MEDIAGATE_SHORTCUT) is still handled by ccNC Home's HardKeyReceiver.
 * Over CarPlay, Android Auto or stock screens the key is left alone.
 */
final class MediaKey {
    private MediaKey() {}

    static final String TAG = "ccncKeys";
    static final int KEYCODE_SHORTCUT_MEDIA = 251;
    static final String MEDIA_PKG = "dev.ccnc.media";

    /** Wraps the activity window's callback so the MEDIA key is seen before the views. */
    static void install(final Activity a) {
        try {
            final Window w = a.getWindow();
            final Window.Callback orig = w.getCallback();
            if (orig == null || orig instanceof Keys) return;
            w.setCallback(new Keys(a, orig));
        } catch (Throwable t) {
            Log.w(TAG, "MEDIA key hook", t);
        }
    }

    /**
     * The window's own callback, with the MEDIA key taken out. Plain calls: every touch of the screen goes through here.
     * An Activity only in name (never started): Android 6 added two methods to Window.Callback, one with a class
     * Android 4.4 doesn't have. Activity brings them where they exist, so this builds with any SDK from 4.4 on.
     */
    private static final class Keys extends Activity {
        private final Activity a;
        private final Window.Callback orig;

        Keys(Activity a, Window.Callback orig) { this.a = a; this.orig = orig; }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (e.getKeyCode() != KEYCODE_SHORTCUT_MEDIA) return orig.dispatchKeyEvent(e);
            if (e.getAction() == KeyEvent.ACTION_UP) pressed(a);
            return true;   // taken: the source's own service doesn't open its stock screen
        }

        @Override public boolean dispatchKeyShortcutEvent(KeyEvent e) { return orig.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { return orig.dispatchTouchEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return orig.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return orig.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e) { return orig.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int id) { return orig.onCreatePanelView(id); }
        @Override public boolean onCreatePanelMenu(int id, Menu m) { return orig.onCreatePanelMenu(id, m); }
        @Override public boolean onPreparePanel(int id, View v, Menu m) { return orig.onPreparePanel(id, v, m); }
        @Override public boolean onMenuOpened(int id, Menu m) { return orig.onMenuOpened(id, m); }
        @Override public boolean onMenuItemSelected(int id, MenuItem i) { return orig.onMenuItemSelected(id, i); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams p) { orig.onWindowAttributesChanged(p); }
        @Override public void onContentChanged() { orig.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean has) { orig.onWindowFocusChanged(has); }
        @Override public void onAttachedToWindow() { orig.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { orig.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int id, Menu m) { orig.onPanelClosed(id, m); }
        @Override public boolean onSearchRequested() { return orig.onSearchRequested(); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback c) { return orig.onWindowStartingActionMode(c); }
        @Override public void onActionModeStarted(ActionMode m) { orig.onActionModeStarted(m); }
        @Override public void onActionModeFinished(ActionMode m) { orig.onActionModeFinished(m); }
    }

    private static void pressed(Activity a) {
        if (MEDIA_PKG.equals(a.getPackageName())) {
            Log.i(TAG, "MEDIA key on ccNC Media -> Home");
            Chrome.goHome(a);
            return;
        }
        Intent i = a.getPackageManager().getLaunchIntentForPackage(MEDIA_PKG);
        if (i == null) { Log.i(TAG, "MEDIA key: no ccNC Media, left to the car"); return; }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { a.startActivity(i); Log.i(TAG, "MEDIA key on " + a.getLocalClassName() + " -> ccNC Media"); }
        catch (Throwable t) { Log.w(TAG, "MEDIA key", t); }
    }
}
