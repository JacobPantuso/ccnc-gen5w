package dev.ccnc.climate;

import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Creta fork: tells other climate automation on the unit that the owner just pressed something in ccNC Climate, so
 * it isn't mistaken for the car (HMG-API's climate-creta mod follows the passenger's knob when Sync drops, and would
 * otherwise re-sync after a Sync-off pressed here).
 *
 * <p>Written just before each press is sent: {@code /data/data/dev.ccnc.climate/files/owner_press}, one line
 * "{@code <SystemClock.elapsedRealtime() ms> <control id> <value>}", readable by every uid (the app's data and files
 * folders are o+x on Android 4.4). Readers take a press within a few seconds of their own clock as the owner's.
 */
final class OwnerPress {
    private OwnerPress() {}

    static final File DIR = new File("/data/data/dev.ccnc.climate/files");
    static final String FILE = "owner_press";

    static void mark(int control, int value) {
        try {
            if (!DIR.isDirectory() && !DIR.mkdirs()) return;
            DIR.setExecutable(true, false);
            File parent = DIR.getParentFile();
            if (parent != null) parent.setExecutable(true, false);
            File tmp = new File(DIR, FILE + ".new"), out = new File(DIR, FILE);
            FileOutputStream o = new FileOutputStream(tmp);
            try {
                o.write((SystemClock.elapsedRealtime() + " 0x" + Integer.toHexString(control) + " " + value + "\n").getBytes("UTF-8"));
            } finally {
                o.close();
            }
            tmp.setReadable(true, false);
            if (!tmp.renameTo(out)) Log.w("ccncClimate", "owner_press not renamed");
        } catch (Throwable t) {
            Log.w("ccncClimate", "owner_press", t);
        }
    }
}
