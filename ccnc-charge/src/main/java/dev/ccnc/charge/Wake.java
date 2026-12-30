package dev.ccnc.charge;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import dev.ccnc.common.DevMenu;

/**
 * Starts bin/chargescreen.sh as root when the car is switched off and when the head unit starts (it may start with the
 * car off). The script waits for a charge, and ends by itself when the car is on or another one runs. The green
 * ambient light (GlowService) hears of every switch-on and switch-off. EVs only.
 */
public final class Wake extends BroadcastReceiver {
    static final String ACC = "com.hkmc.intent.action.ACTION_ACC_STATUS_CHANGED", STATUS = "android.ibox.mode.EXTRA_ACC_STATUS";

    static boolean on(int s) { return s == 0 || s == 1; }
    static boolean off(int s) { return s == 2 || s == 6 || s == 7 || s == 255; }

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        boolean installed = !Intent.ACTION_BOOT_COMPLETED.equals(a) && !ACC.equals(a);   // the installer's wake-up
        int s = i.getIntExtra(STATUS, -1);
        try { c.getPackageManager().getPackageInfo("com.hkmc.daudio.app.ev3", 0); } catch (Throwable t) { return; }
        boolean on = on(s), off = off(s);
        // Anything else (5: the head unit just started) says nothing about the car: the service asks it.
        GlowService.start(c, on ? Boolean.TRUE : off ? Boolean.FALSE : null);
        // After an update only the light: the old version may have been stopped while it was green or off.
        if (installed || ACC.equals(a) && on) return;
        script("watch", goAsync());   // the process may be stopped once the receiver is done
    }

    /** done: the broadcast to finish afterwards, or null. */
    static void script(final String what, final PendingResult done) {
        new Thread(new Runnable() { @Override public void run() {
            DevMenu.rootOnce("[ -f " + MainActivity.SCRIPT + " ] || exit 1; sh " + MainActivity.SCRIPT + " " + what + " </dev/null >/dev/null 2>&1 &", 8000);
            if (done != null) done.finish();
        } }, "ccnc-charge-script").start();
    }
}
