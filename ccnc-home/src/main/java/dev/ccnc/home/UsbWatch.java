package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import java.io.File;

import dev.ccnc.common.Notice;
import dev.ccnc.common.SystemChanges;

/**
 * The popup for a USB stick without music or video, in place of the stock app's "No supported files" dialog: only while
 * the LivePatch step "usbfiles" has that dialog off. Reads names only, nothing is opened.
 */
final class UsbWatch {
    private static final String TAG = "ccncUsb";
    private static boolean on;

    static void install(Context c) {
        if (on) return;
        on = true;
        final Context app = c.getApplicationContext();
        IntentFilter f = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        f.addDataScheme("file");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                final String p = i.getData() == null ? null : i.getData().getPath();
                if (p == null || !p.startsWith("/storage/usb") || !"applied".equals(SystemChanges.record("usbfiles"))) return;
                new Thread(new Runnable() { @Override public void run() { look(app, new File(p)); } }, "ccncUsb").start();
            }
        }, f);
    }

    private static int left;

    private static synchronized void look(Context c, File root) {
        try {
            String[] top = root.list();
            if (top == null) { Log.w(TAG, "stick not readable"); return; }
            boolean nemesis = false;
            for (String n : top) nemesis |= UsbKind.nemesis(n);
            left = 5000;
            String m = UsbKind.message(nemesis, media(root, 0));
            Log.i(TAG, "stick: " + (m == null ? "has media" : m));
            if (m != null) Notice.show(c, m, Notice.USB);
        } catch (Throwable t) { Log.w(TAG, "stick", t); }
    }

    /** Media within four folder levels; a stick with more than 5000 entries counts as having some. */
    private static boolean media(File d, int depth) {
        File[] l = d.listFiles();
        if (l == null) return false;
        for (File f : l) {
            if (--left < 0) return true;
            if (UsbKind.media(f.getName()) && f.isFile()) return true;
        }
        if (depth < 4) for (File f : l) if (f.isDirectory() && !f.getName().startsWith(".") && media(f, depth + 1)) return true;
        return false;
    }
}
