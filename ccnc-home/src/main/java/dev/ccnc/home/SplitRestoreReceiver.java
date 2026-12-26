package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Run by the package's uninstall script (root: am broadcast -n dev.ccnc.home/.SplitRestoreReceiver) before the
 * apps go: gives the right-screen panel back ({@link SplitScreenHider#restore}). Not exported.
 */
public final class SplitRestoreReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        SplitScreenHider.restore(c);
    }
}
