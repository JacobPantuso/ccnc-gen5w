package dev.ccnc.storage;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.StatFs;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.ccnc.common.DevMenu;

/**
 * One look at the unit's storage.
 *
 * Free / used space of /data, /system and /cache comes from StatFs (no root needed). The /data breakdown needs root:
 * an app can't list other apps' folders. Root (DevMenu.root: the NEMESIS CLI) runs scan.sh, which writes
 * "ls -laR /data" (toolbox ls, Android 4.4 has no du) into this app's cache; the listing is summed here by folder.
 * File sizes, not disk blocks, so the parts add up to a little less than "used".
 */
final class Scan {
    private static final String TAG = "ccncStorage";
    /** tmpfs folder for the listing; removed after each scan. */
    private static final String RAM_DIR = "/dev/ccnc-storage";

    /** A storage area: StatFs numbers. */
    static final class Area {
        final String label, path;
        final long total, free;
        Area(String label, String path, long total, long free) { this.label = label; this.path = path; this.total = total; this.free = free; }
        long used() { return Math.max(0, total - free); }
    }

    /** Car app (stock), ccNC app, or an app the owner added. */
    static final int CAR = 0, CCNC = 1, ADDED = 2;

    static final class App {
        final String pkg;
        String label;
        int kind = ADDED;
        long code, data, cache;
        App(String pkg) { this.pkg = pkg; this.label = pkg; }
        long total() { return code + data; }
        /** Its cache can be cleared here: a ccNC or added app, never a car app or the package manager's own. */
        boolean cleanable() { return kind != CAR && Clean.safePackage(pkg) && cache > 0; }
    }

    /** A leftover installer file in /data/local/tmp. */
    static final class Leftover {
        final String path; final long size;
        Leftover(String path, long size) { this.path = path; this.size = size; }
    }

    /** One line of the /data breakdown. */
    static final class Part {
        final String label; final long size;
        Part(String label, long size) { this.label = label; this.size = size; }
    }

    final List<Area> areas = new ArrayList<Area>();
    /** False when root wasn't available: only {@link #areas} is filled. */
    boolean detailed;
    final List<Part> parts = new ArrayList<Part>();
    final List<App> apps = new ArrayList<App>();
    final List<Leftover> leftovers = new ArrayList<Leftover>();
    final long when = System.currentTimeMillis();
    /** Made-up numbers (debug builds only). */
    boolean demo;

    Area data() { for (Area a : areas) if (a.path.equals("/data")) return a; return null; }

    long leftoverBytes() { long n = 0; for (Leftover l : leftovers) n += l.size; return n; }

    long cleanableCache() { long n = 0; for (App a : apps) if (a.cleanable()) n += a.cache; return n; }

    // ---- scanning ----

    /** Runs the scan (slow: call it off the main thread). */
    static Scan run(Context c) {
        Scan s = new Scan();
        s.area("Internal Storage", "/data");
        s.area("System", "/system");
        s.area("Cache", "/cache");
        try {
            File script = Clean.script(c, "scan.sh",
                    "#!/system/bin/sh\n"
                    + "# ccNC Storage: lists /data for the breakdown (toolbox ls; no du on Android 4.4) into $1.\n"
                    + "umask 022\n"
                    + "d=${1%/*}; case $d in /dev/*) [ -d \"$d\" ] || mkdir \"$d\"; chmod 755 \"$d\";; esac\n"
                    + "/system/bin/ls -laR /data > \"$1.tmp\" 2>/dev/null\n"
                    + "mv \"$1.tmp\" \"$1\" && chmod 644 \"$1\" && echo scanned\n");
            // The listing goes to RAM (/dev is tmpfs) first: a full /data is exactly when this app is opened.
            // The fallback writes to /data itself: only when that leaves room (root could use the reserved blocks).
            Area data = s.data();
            boolean roomy = data != null && data.free > 64L * 1024 * 1024;
            File[] outs = roomy ? new File[]{new File(RAM_DIR, "scan.txt"), new File(c.getCacheDir(), "scan.txt")}
                    : new File[]{new File(RAM_DIR, "scan.txt")};
            for (File out : outs) {
                String r = DevMenu.root("sh " + script.getAbsolutePath() + " " + out.getAbsolutePath(), 120000);
                try {
                    if (r.startsWith("Ran through") && out.isFile() && out.canRead()) {
                        s.parse(c, out);
                        s.detailed = true;
                        break;
                    }
                    Log.w(TAG, "no breakdown via " + out + ": " + r);
                } finally {
                    if (out.getPath().startsWith(RAM_DIR)) DevMenu.root("rm -rf " + RAM_DIR, 15000);
                    else out.delete();
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "scan failed", t);
        }
        return s;
    }

    private void area(String label, String path) {
        try {
            StatFs f = new StatFs(path);
            long bs = f.getBlockSizeLong();
            long total = f.getBlockCountLong() * bs;
            if (total > 0) areas.add(new Area(label, path, total, f.getAvailableBlocksLong() * bs));
        } catch (Throwable t) { Log.w(TAG, "statfs " + path + ": " + t); }
    }

    // ---- the listing ----

    private static final String[] LOG_DIRS = {"/data/log", "/data/logs", "/data/anr", "/data/tombstones",
            "/data/system/dropbox", "/data/klog", "/data/misc/logd"};
    private static final SimpleDateFormat STAMP = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
    /** Installer files younger than this may belong to an install that is running now: left alone. */
    private static final long LEFTOVER_AGE = 10 * 60 * 1000L;

    private void parse(Context c, File listing) throws java.io.IOException {
        Map<String, App> byPkg = new HashMap<String, App>();
        long nemesis = 0, ccnc = 0, tmp = 0, dalvik = 0, logs = 0, other = 0;
        String dir = "/data";
        BufferedReader in = new BufferedReader(new FileReader(listing), 65536);
        try {
            String l;
            while ((l = in.readLine()) != null) {
                if (l.length() == 0) continue;
                if (l.charAt(0) == '/' && l.endsWith(":")) { dir = l.substring(0, l.length() - 1); continue; }
                if (l.charAt(0) != '-') continue;       // regular files only (no dirs, links, devices)
                String[] f = l.trim().split("\\s+");
                // toolbox ls -l: mode user group size yyyy-MM-dd HH:mm name
                final int i = 3;
                if (f.length < i + 4 || !isNum(f[i])) continue;
                long size = Long.parseLong(f[i]);
                String name = join(f, i + 3);

                String pkg;
                if ((pkg = under(dir, "/data/data/")) != null) {
                    App a = app(byPkg, pkg);
                    a.data += size;
                    String rest = dir.substring(("/data/data/" + pkg).length());
                    if (rest.equals("/cache") || rest.startsWith("/cache/")) a.cache += size;
                } else if (dir.equals("/data/app") || dir.equals("/data/app-private") || dir.equals("/data/app-asec")) {
                    app(byPkg, stripVersion(name)).code += size;
                } else if ((pkg = under(dir, "/data/app-lib/")) != null || (pkg = under(dir, "/data/app-asec/")) != null) {
                    app(byPkg, stripVersion(pkg)).code += size;
                } else if (within(dir, "/data/nemesis") || within(dir, "/data/local/tmp/nemesis")) nemesis += size;
                else if (within(dir, "/data/ccnc")) ccnc += size;
                else if (within(dir, "/data/local/tmp")) {
                    tmp += size;
                    if (dir.equals("/data/local/tmp") && Clean.leftoverName(name) && old(f[i + 1] + " " + f[i + 2]))
                        leftovers.add(new Leftover(dir + "/" + name, size));
                } else if (within(dir, "/data/dalvik-cache")) dalvik += size;
                else if (isLog(dir)) logs += size;
                else other += size;
            }
        } finally { in.close(); }

        PackageManager pm = c.getPackageManager();
        long car = 0, ours = 0, added = 0;
        for (App a : byPkg.values()) {
            a.kind = kind(pm, a.pkg);
            try { a.label = pm.getApplicationLabel(pm.getApplicationInfo(a.pkg, 0)).toString(); }
            catch (Throwable t) { a.label = a.pkg; }
            if (a.total() == 0) continue;
            apps.add(a);
            if (a.kind == CAR) car += a.total(); else if (a.kind == CCNC) ours += a.total(); else added += a.total();
        }
        Collections.sort(apps, new Comparator<App>() {
            @Override public int compare(App x, App y) { return Long.compare(y.total(), x.total()); }
        });

        // Labels are what the driver reads: no folder names.
        add("Car Apps", car);
        add("ccNC Apps", ours);
        add("Added Apps", added);
        add("Mod Manager", nemesis);
        add("ccNC Files", ccnc);
        add("Temporary Files", tmp);
        add("Optimized Apps", dalvik);
        add("Logs", logs);
        add("Other", other);
        Collections.sort(parts, new Comparator<Part>() {
            @Override public int compare(Part x, Part y) {
                if (x.label.equals("Other") != y.label.equals("Other")) return x.label.equals("Other") ? 1 : -1; // Other last
                return Long.compare(y.size, x.size);
            }
        });
    }

    private void add(String label, long size) { if (size > 0) parts.add(new Part(label, size)); }

    static int kind(PackageManager pm, String pkg) {
        if (pkg.startsWith("dev.ccnc.")) return CCNC;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            if ((ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) return CAR;
        } catch (Throwable ignored) { }
        // Firmware apps the unit installs as ordinary apps, and folders of apps that are gone: count as the car's.
        String[] carPrefixes = {"android", "com.android.", "com.google.", "com.hkmc.", "com.hyundai", "com.kia",
                "com.daudio.", "com.mobis.", "com.mnsoft.", "com.lge.", "com.telenav", "com.SoundHound"};
        for (String p : carPrefixes) if (pkg.startsWith(p)) return CAR;
        try { pm.getApplicationInfo(pkg, 0); return ADDED; } catch (Throwable t) { return CAR; }
    }

    private static App app(Map<String, App> m, String pkg) {
        App a = m.get(pkg);
        if (a == null) { a = new App(pkg); m.put(pkg, a); }
        return a;
    }

    /** The first path element below prefix ("com.x" for /data/data/com.x/cache), or null. */
    private static String under(String dir, String prefix) {
        if (!dir.startsWith(prefix) || dir.length() == prefix.length()) return null;
        int s = dir.indexOf('/', prefix.length());
        return s < 0 ? dir.substring(prefix.length()) : dir.substring(prefix.length(), s);
    }

    private static boolean within(String dir, String top) { return dir.equals(top) || dir.startsWith(top + "/"); }

    private static boolean isLog(String dir) { for (String d : LOG_DIRS) if (within(dir, d)) return true; return false; }

    /** "com.x-1.apk" / "com.x-2" -> "com.x". */
    static String stripVersion(String n) {
        for (String ext : new String[]{".apk", ".asec", ".zip"}) if (n.endsWith(ext)) n = n.substring(0, n.length() - ext.length());
        int d = n.lastIndexOf('-');
        if (d > 0 && isNum(n.substring(d + 1))) n = n.substring(0, d);
        return n;
    }

    private static boolean old(String stamp) {
        try { return System.currentTimeMillis() - STAMP.parse(stamp).getTime() > LEFTOVER_AGE; }
        catch (Throwable t) { return false; }
    }

    private static boolean isNum(String s) {
        if (s.length() == 0) return false;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        return true;
    }

    private static String join(String[] f, int from) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < f.length; i++) { if (b.length() > 0) b.append(' '); b.append(f[i]); }
        return b.toString();
    }

    /** "3.4 GB", "820 MB", "12 KB". */
    static String size(long b) {
        if (b >= 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f GB", b / (1024.0 * 1024 * 1024));
        if (b >= 1024L * 1024 * 10) return String.format(Locale.US, "%d MB", b / (1024 * 1024));
        if (b >= 1024L * 1024) return String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024));
        if (b >= 1024) return String.format(Locale.US, "%d KB", b / 1024);
        return b + " B";
    }

    // ---- made-up numbers for the emulator (debug builds, --ez demo true) ----

    static Scan demo() {
        Scan s = new Scan();
        s.demo = true;
        long g = 1024L * 1024 * 1024, m = 1024L * 1024;
        s.areas.add(new Area("Internal Storage", "/data", 5600 * m, 420 * m));
        s.areas.add(new Area("System", "/system", 2 * g, 180 * m));
        s.areas.add(new Area("Cache", "/cache", 1 * g, 900 * m));
        s.detailed = true;
        s.parts.add(new Part("Car Apps", 2100 * m));
        s.parts.add(new Part("Optimized Apps", 980 * m));
        s.parts.add(new Part("Mod Manager", 640 * m));
        s.parts.add(new Part("Temporary Files", 410 * m));
        s.parts.add(new Part("ccNC Apps", 310 * m));
        s.parts.add(new Part("Logs", 260 * m));
        s.parts.add(new Part("ccNC Files", 120 * m));
        s.parts.add(new Part("Added Apps", 45 * m));
        s.parts.add(new Part("Other", 330 * m));
        String[][] apps = {{"com.mnsoft.navi", "Navigation", "0", "900"}, {"dev.ccnc.home", "ccNC Home", "1", "160"},
                {"com.hkmc.telematics.Weather", "Weather", "0", "120"}, {"dev.ccnc.navi", "ccNC Navigation", "1", "70"},
                {"com.nemesis.manager", "NEMESIS", "2", "45"}};
        for (String[] a : apps) {
            App x = new App(a[0]);
            x.label = a[1]; x.kind = Integer.parseInt(a[2]); x.code = Long.parseLong(a[3]) * m / 2; x.data = x.code;
            x.cache = x.kind == CCNC ? 24 * m : 8 * m;
            s.apps.add(x);
        }
        s.leftovers.add(new Leftover("/data/local/tmp/ccnc-home.apk", 38 * m));
        s.leftovers.add(new Leftover("/data/local/tmp/ccnc-navi.apk", 21 * m));
        return s;
    }
}
