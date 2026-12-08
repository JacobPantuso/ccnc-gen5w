package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;

/**
 * Finishes uninstalling ccNC for Gen5W after the restart. The package's uninstall keeps ccNC Climate and ccNC Home
 * until then, because LivePatch's patched files stay mounted until the restart and the car's climate/seat buttons
 * would otherwise open nothing. It leaves /data/ccnc/uninstall-pending; at the next boot (or when Home starts), once
 * the unit has restarted, this removes Climate, /data/ccnc and Home itself through NEMESIS root.
 *
 * <p>Restarted: the mark's "boot" line (the kernel's boot id when the package was uninstalled) differs from this
 * boot's. A mark without one (written by 2.0.7 or older) falls back to "none of the files ccNC patched is mounted",
 * which never came true when another NEMESIS package patches one of the same files: Climate and Home stayed (#31).
 * Installing ccNC again before the restart deletes the mark (scripts/pre.sh).
 */
public final class UninstallCleanup extends BroadcastReceiver {
    static final String TAG = "ccncCleanup";
    static final String MARK = "/data/ccnc/uninstall-pending";
    private static final String[] TARGETS = {
            "/system/framework/automotive-service.odex", "/system/app/RightScreenHome.odex",
            "/system/app/HKMC_Climate.odex", "/system/app/WelcomeGoodbye.apk"};
    private static boolean started;

    @Override public void onReceive(Context c, Intent i) { run(c); }

    static synchronized void run(Context c) {
        if (started || !new File(MARK).exists()) return;
        // The HMG-API mod is installed now (after the NEMESIS package's uninstall): its setup removes the mark, and
        // these apps are the mod's, not leftovers.
        if (dev.ccnc.common.Backend.hmgapi()) return;
        if (!restarted()) return;
        started = true;
        new Thread(new Runnable() { @Override public void run() {
            Log.i(TAG, "removing ccNC Climate and Home after the uninstall");
            String r = dev.ccnc.common.DevMenu.root(
                    "pm uninstall dev.ccnc.climate; rm -rf /data/ccnc; pm uninstall dev.ccnc.home", 60000);
            Log.i(TAG, r);   // only reached if Home is still here: the cleanup didn't finish
        } }, "ccncCleanup").start();
    }

    /** True once the unit has restarted since the uninstall. */
    private static boolean restarted() {
        String mark = read(MARK), now = read("/proc/sys/kernel/random/boot_id");
        String then = null;
        if (mark != null) for (String l : mark.split("\n")) if (l.startsWith("boot ")) then = l.substring(5).trim();
        if (then != null && then.length() > 0 && now != null && now.trim().length() > 0) {
            boolean r = !then.equals(now.trim());
            if (!r) Log.i(TAG, "uninstalled in this boot: not restarted yet");
            return r;
        }
        // Older mark, or no boot id: the mounts, as before.
        String mounts = read("/proc/mounts");
        if (mounts == null) return false;
        for (String t : TARGETS) if (mounts.contains(" " + t + " ")) { Log.i(TAG, t + " still mounted: not restarted yet"); return false; }
        return true;
    }

    private static String read(String path) {
        try {
            FileInputStream in = new FileInputStream(path);
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            in.close();
            return o.toString();
        } catch (Throwable t) { return null; }
    }
}
