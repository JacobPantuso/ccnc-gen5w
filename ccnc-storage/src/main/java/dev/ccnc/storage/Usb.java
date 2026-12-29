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
import java.util.concurrent.atomic.AtomicReference;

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
            out.add(new Stick(m, out.isEmpty() ? "USB Stick" : "USB Stick " + (out.size() + 1), total, free));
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

    /** Stands for the USB menu's first page, the sticks themselves, where a folder is expected. */
    static final File STICKS = new File("/storage");

    /** Everything one USB page shows, so drawing it never asks the stick. */
    static final class Listing {
        /** The mounted sticks (only for {@link #STICKS}). */
        List<Stick> sticks;
        /** The folder's rows; null when it can't be read or isn't on a mounted stick. */
        Entry[] files;
        /** The folder had more than the rows kept; it's inside a stick (so it can be deleted); it's there at all. */
        boolean more, inside, exists = true;

        /** These rows without f, which was just deleted. */
        Listing without(File f) {
            if (files == null) return this;
            List<Entry> keep = new ArrayList<Entry>();
            for (Entry e : files) if (!e.file.equals(f)) keep.add(e);
            Listing l = new Listing();
            l.files = keep.toArray(new Entry[keep.size()]);
            l.more = more; l.inside = inside;
            return l;
        }
    }

    /**
     * Reads one USB page: slow, or stuck for good on a bad stick, so never on the screen's thread. had: this
     * folder's rows when already read, which are given back while the folder is still there. Null as soon as asker
     * is emptied (nobody waits for it any more).
     */
    static Listing read(File dir, int max, Listing had, AtomicReference<?> asker) {
        if (asker.get() == null) return null;
        Listing l = new Listing();
        try {
            if (dir.equals(STICKS)) { l.sticks = sticks(); return l; }
            l.inside = stickOf(dir) != null;
            if (l.inside || mounts().contains(dir.getAbsolutePath())) {
                if (had != null && dir.isDirectory()) return had;
                if (!list(dir, max, l, asker)) return null;
            }
            if (l.files == null) l.exists = dir.exists();
        } catch (Throwable t) {
            l.files = null;
        }
        return l;
    }

    /**
     * Folders first, then files, each A to Z; at most max rows. l.files stays null when the folder can't be read.
     * Each entry is asked the stick once (folder or file); sizes and dates only for the rows kept. False when
     * nobody waits for it any more.
     */
    private static boolean list(File dir, int max, Listing l, AtomicReference<?> asker) {
        String[] names = dir.list();
        if (names == null) return true;
        final int n = names.length;
        final String[] lower = new String[n];
        final boolean[] isDir = new boolean[n];
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            if (asker.get() == null) return false;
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
            if (asker.get() == null) return false;
            File f = new File(dir, names[order[j]]);
            String v = null;
            if (!isDir[order[j]]) { String d = date(f); v = dev.ccnc.storage.Scan.size(f.length()) + (d == null ? "" : " · " + d); }
            out[j] = new Entry(f, isDir[order[j]], v);
        }
        l.files = out;
        l.more = n > max;
        return true;
    }

    static String date(File f) {
        long t = f.lastModified();
        return t <= 0 ? null : new SimpleDateFormat("MMM d, yyyy", Locale.US).format(new Date(t));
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
