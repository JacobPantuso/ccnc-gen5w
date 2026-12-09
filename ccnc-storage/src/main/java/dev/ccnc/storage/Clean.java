package dev.ccnc.storage;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

import dev.ccnc.common.DevMenu;

/**
 * The only things ccNC Storage deletes, each after the owner confirms it:
 *   - leftover ccNC installer files in /data/local/tmp (ccnc-*.apk, ccnc-consent.*, ccnc-stock.*), older than
 *     10 minutes so a running install keeps its own;
 *   - the cache folder contents of a ccNC app or an app the owner added (never a car app's, never the package
 *     manager's or HMG-API's).
 * Both checks are made here (the car-app check too, from PackageManager) and again in clean.sh, which root runs
 * with the exact paths; clean.sh also re-checks the 10-minute age with the unit's own clock.
 */
final class Clean {
    private Clean() {}

    static boolean leftoverName(String n) {
        if (!n.matches("[A-Za-z0-9_.-]+")) return false;
        return (n.startsWith("ccnc-") && n.endsWith(".apk")) || n.startsWith("ccnc-consent.") || n.startsWith("ccnc-stock.");
    }

    /** Never the package manager (NEMESIS), HMG-API, or this app (its own cache holds the scan). */
    static boolean safePackage(String pkg) {
        String p = pkg.toLowerCase(java.util.Locale.US);
        return !p.contains("nemesis") && !p.contains("hmg") && !pkg.equals("dev.ccnc.storage")
                && pkg.matches("[A-Za-z][A-Za-z0-9_.]*");
    }

    static String cacheDir(String pkg) { return "/data/data/" + pkg + "/cache"; }

    /** Deletes the given paths as root. True when root removed something. */
    static boolean run(Context c, List<String> paths) {
        StringBuilder args = new StringBuilder();
        android.content.pm.PackageManager pm = c.getPackageManager();
        for (String p : paths) {
            String name = p.substring(p.lastIndexOf('/') + 1);
            String pkg = p.startsWith("/data/data/") && p.endsWith("/cache")
                    ? p.substring("/data/data/".length(), p.length() - "/cache".length()) : null;
            boolean ok = p.startsWith("/data/local/tmp/") && p.lastIndexOf('/') == "/data/local/tmp".length() && leftoverName(name)
                    || pkg != null && safePackage(pkg) && Scan.kind(pm, pkg) != Scan.CAR;
            // Plain names only, so the paths go to root unquoted (no shell characters to escape).
            if (!ok || p.contains("..") || !p.matches("[A-Za-z0-9_./-]+")) continue;
            args.append(' ').append(p);
        }
        if (args.length() == 0) return false;
        try {
            File s = script(c, "clean.sh",
                    "#!/system/bin/sh\n"
                    + "# ccNC Storage clean-up: removes only the paths given, and only these kinds.\n"
                    + "umask 022\n"
                    + "n=0\n"
                    + "# minutes since midnight of an ls -l stamp (\"yyyy-MM-dd HH:mm\"), and of now: same clock as ls\n"
                    + "now=$(date +%Y-%m-%d); hm=$(date +%H:%M); nowm=$(( 1${hm%:*} * 60 + 1${hm#*:} - 6100 ))\n"
                    + "for p in \"$@\"; do\n"
                    + "  case $p in *..*) continue;; esac\n"
                    + "  [ -L \"$p\" ] && continue\n"
                    + "  case $p in\n"
                    + "    /data/local/tmp/ccnc-*.apk|/data/local/tmp/ccnc-consent.*|/data/local/tmp/ccnc-stock.*)\n"
                    + "      case ${p#/data/local/tmp/} in */*) continue;; esac\n"
                    + "      [ -f \"$p\" ] || continue\n"
                    + "      # younger than 10 minutes: may belong to an install that is running now (\"1\" prefix: 08 is not octal;\n"
                    + "      # set -- is fine here, the for list was expanded when the loop started)\n"
                    + "      set -- $(/system/bin/ls -l \"$p\"); day=$5; t=$6\n"
                    + "      if [ \"$day\" = \"$now\" ]; then m=$(( 1${t%:*} * 60 + 1${t#*:} - 6100 )); [ $(( nowm - m )) -lt 10 ] && continue; fi\n"
                    + "      rm -f \"$p\" && n=$((n + 1));;\n"
                    + "    /data/data/*/cache)\n"
                    + "      pkg=${p#/data/data/}; pkg=${pkg%/cache}\n"
                    + "      case $pkg in */*|*[Nn][Ee][Mm][Ee][Ss][Ii][Ss]*|*[Hh][Mm][Gg]*|dev.ccnc.storage) continue;; esac\n"
                    + "      [ -d \"$p\" ] || continue\n"
                    + "      for f in \"$p\"/* \"$p\"/.[!.]*; do [ -e \"$f\" -o -L \"$f\" ] && rm -rf \"$f\" && n=$((n + 1)); done;;\n"
                    + "  esac\n"
                    + "done\n"
                    + "echo \"cleaned $n\"\n"
                    + "[ $n -gt 0 ]\n");
            String r = DevMenu.root("sh " + s.getAbsolutePath() + args, 60000);
            return r.startsWith("Ran through");
        } catch (Throwable t) {
            return false;
        }
    }

    static void writeText(File f, String text) throws java.io.IOException {
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(text.getBytes("UTF-8")); } finally { o.close(); }
    }

    /**
     * A root script in this app's files (readable by root). Written only when missing or changed, so it is still
     * there when /data is too full to write.
     */
    static File script(Context c, String name, String text) throws java.io.IOException {
        File f = new File(c.getFilesDir(), name);
        byte[] want = text.getBytes("UTF-8");
        if (f.length() == want.length) {
            byte[] have = new byte[want.length];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try { int n = 0, k; while (n < have.length && (k = in.read(have, n, have.length - n)) > 0) n += k; } finally { in.close(); }
            if (java.util.Arrays.equals(have, want)) return f;
        }
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(want); } finally { o.close(); }
        return f;
    }
}
