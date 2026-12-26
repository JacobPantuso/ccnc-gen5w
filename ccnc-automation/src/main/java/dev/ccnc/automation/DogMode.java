package dev.ccnc.automation;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;

/**
 * Whether Dog Mode has the car: switched off and locked with the climate on and an animal inside. A routine then could
 * stop the climate, open a window or cover its screen, so none runs (Runner). Read from the status its script
 * (bin/dogmode.sh) writes about once a second: "boot id, uptime in seconds, screen, arguments".
 */
final class DogMode {
    private DogMode() { }

    static final int OFF = 0, ON = 1;
    /** It ended without the owner back, or its script is gone in the middle: on until the car is switched on. */
    static final int LEFT = 2;

    /** As ccnc-dog: an older status means the script is gone. */
    static final int STALE_S = 30;

    static String status() { return line("/data/ccnc/dog/status"); }

    static int state(String status) {
        return status == null ? OFF : state(status, line("/proc/sys/kernel/random/boot_id"), android.os.SystemClock.elapsedRealtime() / 1000);
    }

    static int state(String status, String boot, long uptime) {
        String[] f = status == null ? new String[0] : status.split(" ", 4);
        if (f.length < 3) return OFF;
        // From before a restart of the head unit: the script is gone, and the climate was left running with the animal inside.
        boolean before = !f[0].equals(boot);
        String screen = f[2];
        if (screen.equals("over")) return OFF;
        // Switching the climate off: with the owner back, or (as over() in the script tells them apart) maybe not.
        String why = f.length > 3 ? f[3] : "";
        if (screen.equals("ending") && (why.startsWith("back") || why.equals("Cancelled.") || why.endsWith("switched on."))) return OFF;
        if (screen.equals("failed") || screen.equals("stuck")) return LEFT;
        long at;
        try { at = Long.parseLong(f[1]); } catch (NumberFormatException e) { return OFF; }
        if (!before && uptime - at <= STALE_S) return ON;
        return screen.equals("leave") || screen.equals("locking") ? OFF : LEFT;
    }

    private static String line(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(path), "UTF-8"));
            return r.readLine();
        } catch (java.io.IOException e) {
            return null;   // no Dog Mode on this car, or never used
        } finally {
            if (r != null) try { r.close(); } catch (java.io.IOException ignored) { }
        }
    }
}
