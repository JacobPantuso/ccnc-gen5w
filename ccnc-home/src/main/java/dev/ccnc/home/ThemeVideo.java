package dev.ccnc.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import dev.ccnc.common.ThemePacks;

/**
 * A theme pack's start-up video on the car (theme.json "boot_video"). The welcome app's video can only change
 * through NEMESIS LivePatch (it checks every patched file at boot), so ccNC builds a small package here,
 * ccnc.theme.video, from the pack's own video and ccNC's tool (assets/themevideo: lp-themevideo, patch.jar, the
 * descriptor), and installs it through the NEMESIS daemon; it plays after the next restart (Setup offers one). One
 * at a time (fixed id): a new theme's video replaces the last one; removing it brings ccNC's own video back after
 * the next restart. Only when the owner picks a theme or its video (ThemeVideoPrompt): automatic theme changes (Day/Night, profiles)
 * never touch it. The welcome app has no separate goodbye video, so a pack's "shutdown_video" isn't used.
 */
final class ThemeVideo {
    private ThemeVideo() {}

    static final String TAG = "ccncThemeVideo";
    static final String PKG_ID = "ccnc.theme.video";
    private static final String NEMESIS_D = "/data/ccnc/nemesis-d";
    private static final String PREFS = "theme_video";

    /** An install or removal is running (one at a time: both write the same package zip and restart the unit). */
    private static final java.util.concurrent.atomic.AtomicBoolean BUSY = new java.util.concurrent.atomic.AtomicBoolean();

    static boolean busy() { return BUSY.get(); }

    /** While busy: the pack whose video is going in, or "" when ccNC's own is coming back. */
    private static volatile String target;

    /** Claims the one install/removal slot; false when another is still running. Release with {@link #done()}. */
    static boolean begin(String packId) {
        if (!BUSY.compareAndSet(false, true)) return false;
        target = packId == null ? "" : packId;
        return true;
    }

    static void done() { target = null; BUSY.set(false); }

    /** The video the owner chose: the one going in while busy, else the installed one (null for ccNC's own). */
    static String chosen(Context c) {
        String t = target;
        if (t != null && busy()) return t.isEmpty() ? null : t;
        return current(c);
    }

    /** The video was changed since this start: the new one plays after a restart. */
    static boolean restartNeeded(Context c) {
        String b = prefs(c).getString("boot", null);
        return b != null && b.equals(bootId());
    }

    /** Marks a change made in this start (Linux's id for this boot; empty if it can't be read); it's offered again. */
    private static void changed(Context c) { prefs(c).edit().putString("boot", bootId()).remove("asked").apply(); }

    /**
     * The restart for the last video change should be offered: one is needed, nothing is still going in, and the
     * owner hasn't been asked since that change (Home or Setup, whichever is in front; Later counts as asked).
     */
    static boolean offer(Context c) {
        return restartNeeded(c) && !busy() && !bootId().equals(prefs(c).getString("asked", null));
    }

    /** The owner was asked about the restart (Restart Now or Later). */
    static void asked(Context c) { prefs(c).edit().putString("asked", bootId()).apply(); }

    private static String bootId() {
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream("/proc/sys/kernel/random/boot_id")));
            try { String s = r.readLine(); return s == null ? "" : s.trim(); } finally { r.close(); }
        } catch (Throwable t) { return ""; }
    }

    /** The pack whose video is installed (as far as ccNC knows), or null for ccNC's own. */
    static String current(Context c) { return prefs(c).getString("id", null); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** The pack's start-up video file in Home's storage, or null when it has none. */
    static File video(Context c, String packId) {
        ThemePacks.Pack p = ThemePacks.find(c, packId);
        if (p == null || p.bootVideo == null || p.bootVideo.isEmpty()) return null;
        File f = new File(new File(new File(c.getFilesDir(), "themes"), packId), p.bootVideo);
        return f.isFile() && f.length() > 1000 ? f : null;
    }

    /** Builds and installs the pack's video package (blocking: call off the UI thread). Null on success, else why. */
    static String install(Context c, String packId) {
        File v = video(c, packId);
        if (v == null) return "This theme has no start-up video.";
        ThemePacks.Pack p = ThemePacks.find(c, packId);
        File dir = new File(c.getFilesDir(), "themevideo");
        dir.mkdirs();
        File zip = new File(dir, PKG_ID + ".zip");
        try {
            // @ID@ becomes the tool's argument in NEMESIS's root shell command (unquoted): only safe characters.
            String data = asset(c, "themevideo/NEMESIS.data.in")
                    .replace("@ID@", safe(packId) + "-" + safe(p.version))
                    .replace("@NAME@", desc(p.name == null ? packId : p.name, packId))
                    .replace("@VERSION@", safe(p.version));
            byte[] jar = bytes(c.getAssets().open("themevideo/patch.jar"));
            byte[] tool = tool(bytes(c.getAssets().open("themevideo/lp-themevideo")), packId, v, jar);
            ZipOutputStream z = new ZipOutputStream(new FileOutputStream(zip));
            try {
                put(z, "NEMESIS.data", data.getBytes("UTF-8"));
                put(z, "bin/lp-themevideo", tool);
                put(z, "files/patch.jar", jar);
                putFile(z, "files/boot.mp4", v);
            } finally { z.close(); }
            unixModes(zip);
            zip.setReadable(true, false);
            dir.setExecutable(true, false);
        } catch (Throwable t) {
            Log.w(TAG, "package not built", t);
            return dev.ccnc.common.Lang.f("The video package couldn't be made ({}).", t.getMessage());
        }
        boolean update = installed();
        String r = quiet((update ? "install --update " : "install ") + zip.getPath(), 600000);
        Log.i(TAG, "install " + packId + ": " + r);
        if (r != null) return r;
        prefs(c).edit().putString("id", packId).apply();
        changed(c);
        return null;
    }

    /** Removes the theme video package: ccNC's own video is back after the next restart. Null on success. */
    static String remove(Context c) {
        String r = installed() ? quiet("uninstall " + PKG_ID, 300000) : null;
        Log.i(TAG, "remove: " + r);
        if (r == null) { prefs(c).edit().remove("id").apply(); changed(c); }
        return r;
    }

    /**
     * Forgets the video of a theme that is gone, once its package is gone too (the theme's uninstall script queues that).
     * Never uninstalls anything: that needs a restart, which only the owner may start. Blocking.
     */
    static void tidy(Context c) {
        String id = current(c);
        if (id == null || busy() || new File(new File(ThemeProvider.packsDir(c), id), "theme.json").isFile() || installed()) return;
        prefs(c).edit().remove("id").apply();
        Log.i(TAG, "theme and video package gone: record cleared");
    }

    /** Whether NEMESIS lists the package (pkg-list). */
    static boolean installed() {
        try {
            Process p = new ProcessBuilder(cli(), "pkg-list").redirectErrorStream(true).start();
            BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String l;
            boolean found = false;
            while ((l = in.readLine()) != null) if (l.startsWith(PKG_ID + "|")) found = true;
            p.waitFor();
            return found;
        } catch (Throwable t) { return false; }
    }

    /** The NEMESIS CLI that hands jobs to the daemon (full root), as ccNC's own installs use; else the SUID one. */
    private static String cli() { return new File(NEMESIS_D).canExecute() ? NEMESIS_D : "/system/xbin/nemesis"; }

    private static final String REBOOT_REQ = "/data/nemesis/queue/reboot.req";

    /**
     * Installs or uninstalls the video package without NEMESIS's own restart countdown (its popup restarts the unit
     * if nobody answers): Setup asks instead ("Start-up Video Changed", ThemePage.left). Run in NEMESIS's root shell
     * as part of a job (NEMESIS_JOB set), NEMESIS only notes the restart its LivePatch step wants (queue/reboot.req)
     * instead of counting it down; that note is ours and is removed, unless one was already waiting from another
     * install. Refused while NEMESIS is installing something else (this runs outside its install queue). args are
     * ccNC's own (fixed id, a path in Home's files). Null on success, else why. Blocking.
     */
    private static String quiet(String args, long timeoutMs) {
        String n = "/system/xbin/nemesis";
        String busy = "case \"$(" + n + " queue list 2>/dev/null)\" in *\" running \"*|*\" queued \"*) ";
        // The request is only removed when it is ours: none was waiting before, and no queue job (which could have
        // asked for its own restart meanwhile) is running or waiting now.
        String cmd = busy + "echo \"NEMESIS is busy installing. Try again when it's done.\"; exit 3 ;; esac; "
                + "had=0; [ -f " + REBOOT_REQ + " ] && had=1; "
                + "NEMESIS_JOB=" + PKG_ID + " " + n + " " + args + "; rc=$?; "
                + "[ $had = 0 ] && " + busy + "had=1 ;; esac; "
                + "[ $had = 0 ] && rm -f " + REBOOT_REQ + "; exit $rc";
        // Run once: DevMenu.root would try a second NEMESIS binary after a failure, installing twice.
        String r = dev.ccnc.common.DevMenu.rootOnce(cmd, timeoutMs);
        if (r.startsWith("Ran through")) return null;
        if (r.contains("NEMESIS is busy installing")) return "NEMESIS is busy installing. Try again when it's done.";
        if (r.contains("timed out")) return "NEMESIS didn't finish in time.";
        return "NEMESIS couldn't do it.";
    }

    // ---- the package zip ----

    /**
     * A pack's name as descriptor text: theme.json comes from downloaded packs, so quotes, backslashes and control
     * characters (a newline would start a new descriptor line) are dropped, and it's kept short.
     */
    static String desc(String name, String fallback) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < name.length() && b.length() < 60; i++) {
            char ch = name.charAt(i);
            b.append(Character.isISOControl(ch) || ch == '"' || ch == '\\'
                    || Character.getType(ch) == Character.LINE_SEPARATOR || Character.getType(ch) == Character.PARAGRAPH_SEPARATOR ? ' ' : ch);
        }
        String s = b.toString().replaceAll("\\s+", " ").trim();
        return s.isEmpty() ? fallback : s;
    }

    /**
     * The tool with a last comment line naming this pack, its video and ccNC's patch.jar. NEMESIS reuses a step's
     * earlier output while the package id, version and tool file are the same (not the video or patch.jar), so
     * without it another theme's video, a new video at the same theme version, or a newer patch.jar would leave the
     * last output in place.
     */
    static byte[] tool(byte[] script, String packId, File video, byte[] jar) throws Exception {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[65536];
        int n;
        InputStream in = new FileInputStream(video);
        try { while ((n = in.read(buf)) > 0) crc.update(buf, 0, n); } finally { in.close(); }
        String end = script.length > 0 && script[script.length - 1] == '\n' ? "" : "\n";
        CRC32 jc = new CRC32();
        jc.update(jar, 0, jar.length);
        String mark = end + "# video " + safe(packId) + " " + video.length() + " " + Long.toHexString(crc.getValue())
                + " patch " + Long.toHexString(jc.getValue()) + "\n";
        byte[] m = mark.getBytes("UTF-8");
        byte[] out = new byte[script.length + m.length];
        System.arraycopy(script, 0, out, 0, script.length);
        System.arraycopy(m, 0, out, script.length, m.length);
        return out;
    }

    private static String safe(String v) { return v == null || v.isEmpty() ? "1.0" : v.replaceAll("[^A-Za-z0-9._-]", "_"); }

    private static String asset(Context c, String name) throws Exception { return new String(bytes(c.getAssets().open(name)), "UTF-8"); }

    private static byte[] bytes(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }

    /** A video goes in STORED: it doesn't compress, and NEMESIS gets it back faster. */
    private static void putFile(ZipOutputStream z, String name, File f) throws Exception {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[65536];
        int n;
        InputStream in = new FileInputStream(f);
        while ((n = in.read(buf)) > 0) crc.update(buf, 0, n);
        in.close();
        ZipEntry e = new ZipEntry(name);
        e.setMethod(ZipEntry.STORED);
        e.setSize(f.length());
        e.setCompressedSize(f.length());
        e.setCrc(crc.getValue());
        z.putNextEntry(e);
        in = new FileInputStream(f);
        while ((n = in.read(buf)) > 0) z.write(buf, 0, n);
        in.close();
        z.closeEntry();
    }

    /**
     * Java's zip writer leaves out Unix file modes, so the tool might not come out executable: the central
     * directory gets "made by Unix" and the modes (bin/ 0755, the rest 0644) written in, as `zip` would.
     */
    static void unixModes(File zip) throws Exception {
        RandomAccessFile f = new RandomAccessFile(zip, "rw");
        try {
            long len = f.length();
            long eocd = -1;
            for (long i = len - 22; i >= Math.max(0, len - 66000); i--) {
                f.seek(i);
                if (Integer.reverseBytes(f.readInt()) == 0x06054b50) { eocd = i; break; }
            }
            if (eocd < 0) throw new IllegalStateException("no end of central directory");
            f.seek(eocd + 10);
            int count = Short.reverseBytes(f.readShort()) & 0xffff;
            f.seek(eocd + 16);
            long pos = Integer.reverseBytes(f.readInt()) & 0xffffffffL;
            for (int i = 0; i < count; i++) {
                f.seek(pos);
                if (Integer.reverseBytes(f.readInt()) != 0x02014b50) throw new IllegalStateException("bad central directory");
                f.seek(pos + 28);
                int nl = Short.reverseBytes(f.readShort()) & 0xffff, xl = Short.reverseBytes(f.readShort()) & 0xffff,
                        cl = Short.reverseBytes(f.readShort()) & 0xffff;
                byte[] nb = new byte[nl];
                f.seek(pos + 46);
                f.readFully(nb);
                String name = new String(nb, "UTF-8");
                int mode = name.startsWith("bin/") ? 0100755 : 0100644;
                f.seek(pos + 4);
                f.writeShort(Short.reverseBytes((short) 0x0314));           // made by Unix, zip 2.0
                f.seek(pos + 38);
                f.writeInt(Integer.reverseBytes(mode << 16));
                pos += 46 + nl + xl + cl;
            }
        } finally { f.close(); }
    }
}
