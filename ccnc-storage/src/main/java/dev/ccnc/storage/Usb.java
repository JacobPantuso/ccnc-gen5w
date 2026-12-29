package dev.ccnc.storage;

import android.content.Context;
import android.os.StatFs;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import dev.ccnc.common.DevMenu;

/**
 * USB sticks: the mounted /storage/usbN folders, browsed read-only as this app (READ_EXTERNAL_STORAGE). Nothing
 * outside a mounted stick is ever listed or touched.
 *
 * The one change: deleting a file or folder on a stick, after the owner confirms. Android 4.4 doesn't let an app
 * write to a USB stick, so root does it (usb-delete.sh), and only when every check passes, here and again in the
 * script: the stick is still mounted at /storage/usbN, the target is inside it (never the stick itself), and no
 * part of its path is a link. The path reaches root in a file, never on the command line, so no file name can
 * become a shell command.
 */
final class Usb {
    private Usb() {}

    static final class Stick {
        final String path, label;
        final long total, free;
        Stick(String path, String label, long total, long free) { this.path = path; this.label = label; this.total = total; this.free = free; }
    }

    /** Mounted sticks, in mount order. */
    static List<Stick> sticks() {
        List<Stick> out = new ArrayList<Stick>();
        for (String m : mounts()) {
            long total = 0, free = 0;
            try {
                StatFs f = new StatFs(m);
                total = f.getBlockCountLong() * f.getBlockSizeLong();
                free = f.getAvailableBlocksLong() * f.getBlockSizeLong();
            } catch (Throwable ignored) { }
            out.add(new Stick(m, out.isEmpty() ? "USB Stick" : dev.ccnc.common.Lang.f("USB Stick {}", out.size() + 1), total, free));
        }
        return out;
    }

    /** Every mount point in /proc/mounts. */
    static List<String> allMountPoints() {
        List<String> out = new ArrayList<String>();
        try {
            BufferedReader in = new BufferedReader(new FileReader("/proc/mounts"));
            try {
                String l;
                while ((l = in.readLine()) != null) { String[] f = l.split(" "); if (f.length > 1) out.add(f[1]); }
            } finally { in.close(); }
        } catch (Throwable ignored) { }
        return out;
    }

    /** Mount points /storage/usbN from /proc/mounts. */
    static List<String> mounts() {
        List<String> out = new ArrayList<String>();
        try {
            BufferedReader in = new BufferedReader(new FileReader("/proc/mounts"));
            try {
                String l;
                while ((l = in.readLine()) != null) {
                    String[] f = l.split(" ");
                    if (f.length > 1 && f[1].matches("/storage/usb[0-9]{1,2}") && !out.contains(f[1])) out.add(f[1]);
                }
            } finally { in.close(); }
        } catch (Throwable ignored) { }
        return out;
    }

    /** The mounted stick f is on (f itself excluded), or null: f must be a real path inside it, with no links. */
    static String stickOf(File f) {
        try {
            String abs = f.getAbsolutePath();
            if (abs.indexOf('\n') >= 0 || !abs.equals(f.getCanonicalPath())) return null;   // a link or ".." somewhere
            // Never a folder that is, or holds, another mount (rm -rf would cross into it).
            for (String mp : allMountPoints()) if (mp.equals(abs) || mp.startsWith(abs + "/")) return null;
            for (String m : mounts()) if (abs.startsWith(m + "/") && abs.length() > m.length() + 1) return m;
        } catch (Throwable ignored) { }
        return null;
    }

    /** One row of a folder, read once (a slow stick shouldn't be asked again on every redraw). */
    static final class Entry {
        final File file; final boolean folder; final String value;
        Entry(File f, boolean folder, String value) { this.file = f; this.folder = folder; this.value = value; }
    }

    /** Folder listings already read, by path, and the folders that had more than the rows kept. */
    private static final java.util.Map<String, Entry[]> SEEN = new java.util.HashMap<String, Entry[]>();
    private static final java.util.Set<String> MORE = new java.util.HashSet<String>();

    /** Forget the listings (after a delete, or when the USB menu is opened again). */
    static void forget() { SEEN.clear(); MORE.clear(); }

    static boolean more(File dir) { return MORE.contains(dir.getAbsolutePath()); }

    /**
     * Folders first, then files, each A to Z; at most max rows. Null when the folder can't be read or isn't on a
     * mounted stick. Each entry is asked the stick once (folder or file); sizes and dates only for the rows kept.
     */
    static Entry[] list(File dir, int max) {
        String key = dir.getAbsolutePath();
        if (stickOf(dir) == null && !mounts().contains(key)) return null;
        Entry[] cached = SEEN.get(key);
        if (cached != null && dir.isDirectory()) return cached;
        String[] names = dir.list();
        if (names == null) return null;
        final int n = names.length;
        final String[] lower = new String[n];
        final boolean[] isDir = new boolean[n];
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            lower[i] = names[i].toLowerCase(Locale.US);
            isDir[i] = new File(dir, names[i]).isDirectory();
            order[i] = i;
        }
        Arrays.sort(order, new Comparator<Integer>() {
            @Override public int compare(Integer a, Integer b) {
                if (isDir[a] != isDir[b]) return isDir[a] ? -1 : 1;
                return lower[a].compareTo(lower[b]);
            }
        });
        int k = Math.min(n, max);
        Entry[] out = new Entry[k];
        for (int j = 0; j < k; j++) {
            File f = new File(dir, names[order[j]]);
            String v = null;
            if (!isDir[order[j]]) { String d = date(f); v = dev.ccnc.storage.Scan.size(f.length()) + (d == null ? "" : " · " + d); }
            out[j] = new Entry(f, isDir[order[j]], v);
        }
        SEEN.put(key, out);
        if (n > max) MORE.add(key); else MORE.remove(key);
        return out;
    }

    static String date(File f) {
        long t = f.lastModified();
        return t <= 0 ? null : (dev.ccnc.common.Lang.french() || dev.ccnc.common.Lang.spanish() ? new SimpleDateFormat("d MMM yyyy", Locale.getDefault()) : new SimpleDateFormat("MMM d, yyyy", Locale.US)).format(new Date(t));
    }

    /** Deletes f (a file or a whole folder) on a stick as root. True when it's gone. */
    static boolean delete(Context c, File f) {
        String stick = stickOf(f);
        if (stick == null) return false;
        try {
            File target = new File(c.getFilesDir(), "usb-target.txt");
            Clean.writeText(target, f.getAbsolutePath());
            File s = Clean.script(c, "usb-delete.sh",
                    "#!/system/bin/sh\n"
                    + "# ccNC Storage: deletes one file or folder on a USB stick. $1 = the stick, $2 = a file holding the path.\n"
                    + "umask 022\n"
                    + "m=$1; p=$(cat \"$2\")\n"
                    + "case $m in /storage/usb[0-9]|/storage/usb[0-9][0-9]) ;; *) echo 'not a stick'; exit 3;; esac\n"
                    + "ok=; while read d mp rest; do [ \"$mp\" = \"$m\" ] && ok=1; done < /proc/mounts\n"
                    + "[ -n \"$ok\" ] || { echo 'not mounted'; exit 4; }\n"
                    + "case $p in \"$m\"/?*) ;; *) echo 'not on the stick'; exit 5;; esac\n"
                    + "case /$p/ in */../*|*/./*) echo 'dots'; exit 6;; esac\n"
                    + "case $p in *//*|*/) echo 'slashes'; exit 6;; esac\n"
                    + "while read d mp rest; do case $mp in \"$p\"|\"$p\"/*) echo 'a mount'; exit 9;; esac; done < /proc/mounts\n"
                    + "q=$p\n"
                    + "while [ \"$q\" != \"$m\" ]; do [ -L \"$q\" ] && { echo 'link'; exit 7; }; q=${q%/*}; done\n"
                    + "[ -L \"$m\" ] && { echo 'link'; exit 7; }\n"
                    + "rm -rf \"$p\"\n"
                    + "[ -e \"$p\" ] && { echo 'still there'; exit 8; }\n"
                    + "echo deleted\n");
            String r = DevMenu.root("sh " + s.getAbsolutePath() + " " + stick + " " + target.getAbsolutePath(), 120000);
            target.delete();
            return r.startsWith("Ran through") && !f.exists();
        } catch (Throwable t) {
            return false;
        }
    }
}
