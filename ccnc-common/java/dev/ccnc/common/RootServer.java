package dev.ccnc.common;

import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Semaphore;

/**
 * ccNC's root service in the HMG-API mod: what the NEMESIS CLI's "root -c" is for the NEMESIS package. HMG-API's own
 * daemon gives a mod's apps no root, so the mod runs this as a root service (mod.json "services", user root):
 *
 *   CLASSPATH=<ccNC apk> app_process /system/bin dev.ccnc.common.RootServer [--setup <script>]
 *
 * --setup runs the mod's setup script once at start (sh, cwd = the mod's folder), next to the socket. hmgapid runs a
 * service in its own folder (/data/hmgapi/run/<mod>/<name>) and passes the mod's folder as HMGAPI_MOD_DIR, so a
 * relative script path is taken from there.
 *
 * Listens on the abstract socket @ccnc-root. Only ccNC's own apps (their uids in /data/system/packages.list) are
 * answered; anyone else is closed at once. A request is "CCNC1\n<timeout ms>\n<command>" (then the client shuts its
 * output); the command runs in /system/bin/sh -c, its output (stdout + stderr) comes back, then a last line
 * "\u0001exit <code>" (124 = timed out). The client ({@link #run}) checks that the server is root, so another app
 * holding the name first gets nothing done. At most four commands at once.
 */
public final class RootServer {
    private RootServer() {}

    static final String TAG = "ccncRoot";
    static final String NAME = "ccnc-root";
    static final String HELLO = "CCNC1";
    static final char END = '\u0001';
    static final long MAX_MS = 30 * 60 * 1000L;
    /** The ccNC apps (scripts/common.sh APPS). */
    static final String[] APPS = {"dev.ccnc.settings", "dev.ccnc.climate", "dev.ccnc.media", "dev.ccnc.weather",
            "dev.ccnc.phone", "dev.ccnc.radio", "dev.ccnc.voicememo", "dev.ccnc.profile", "dev.ccnc.ev", "dev.ccnc.phev",
            "dev.ccnc.navi", "dev.ccnc.home"};

    private static final Semaphore SLOTS = new Semaphore(4);

    // ---- the service ----

    public static void main(String[] args) throws Exception {
        if (android.os.Process.myUid() != 0) { System.out.println("ccNC root service: not root, stopping"); System.exit(1); }
        LocalServerSocket server;
        try { server = new LocalServerSocket(NAME); } catch (java.io.IOException e) {
            System.out.println("ccNC root service: @" + NAME + " is taken by another process (" + e.getMessage() + ")");
            throw e;
        }
        // Setup only once the socket is ours: a start that fails here (hmgapid tries again) runs no second copy.
        String mod = System.getenv("HMGAPI_MOD_DIR");
        for (int i = 0; i + 1 < args.length; i++) if (args[i].equals("--setup")) setup(mod, args[i + 1]);
        System.out.println("ccNC root service: listening on @" + NAME);
        while (true) {
            final LocalSocket s = server.accept();
            new Thread(new Runnable() { @Override public void run() { serve(s); } }, "ccncRootReq").start();
        }
    }

    private static void setup(final String modDir, final String script) {
        new Thread(new Runnable() { @Override public void run() {
            try {
                File dir = modDir != null && modDir.length() > 0 ? new File(modDir) : new File(script).getAbsoluteFile().getParentFile().getParentFile();
                File f = new File(script).isAbsolute() ? new File(script) : new File(dir, script);
                if (!f.isFile()) { System.out.println("ccNC setup: no " + f); return; }
                ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", f.getAbsolutePath()).directory(dir).redirectErrorStream(true);
                rootEnv(pb);
                Process p = pb.start();
                InputStream in = p.getInputStream();
                byte[] b = new byte[4096];
                int n;
                while ((n = in.read(b)) > 0) System.out.write(b, 0, n);
                System.out.flush();
                System.out.println("ccNC setup: exit " + p.waitFor());
            } catch (Throwable t) { System.out.println("ccNC setup: " + t); }
        } }, "ccncSetup").start();
    }

    private static void serve(LocalSocket s) {
        try {
            int uid = s.getPeerCredentials().getUid();
            if (uid != 0 && !allowed().contains(uid)) { System.out.println("refused uid " + uid); return; }
            s.setSoTimeout(30000);   // the request comes at once; a client that never ends it doesn't hold a thread
            String req = new String(readAll(s.getInputStream(), 64 * 1024), "UTF-8");
            String[] p = req.split("\n", 3);
            OutputStream out = s.getOutputStream();
            if (p.length < 3 || !p[0].equals(HELLO)) { out.write((END + "exit 2\n").getBytes("UTF-8")); return; }
            long timeout;
            try { timeout = Math.max(1000, Math.min(MAX_MS, Long.parseLong(p[1].trim()))); } catch (NumberFormatException e) { timeout = 60000; }
            if (!SLOTS.tryAcquire()) { out.write(("ccNC root service is busy\n" + END + "exit 3\n").getBytes("UTF-8")); return; }
            try {
                System.out.println("uid " + uid + ": " + (p[2].length() > 200 ? p[2].substring(0, 200) + "…" : p[2]));
                int code = exec(p[2], timeout, out);
                synchronized (out) {
                    out.write(("\n" + END + "exit " + code + "\n").getBytes("UTF-8"));
                    out.flush();
                }
            } finally { SLOTS.release(); }
        } catch (Throwable t) {
            System.out.println("request: " + t);
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }

    /** Runs cmd as root, streaming its output to out; its exit code, 124 when it ran out of time. */
    private static int exec(String cmd, long timeout, final OutputStream out) throws Exception {
        ProcessBuilder pb = new ProcessBuilder("/system/bin/sh", "-c", cmd).redirectErrorStream(true);
        rootEnv(pb);
        final Process p = pb.start();
        p.getOutputStream().close();
        // Once the answer is sent, output from a child the command left running is dropped, not mixed into it.
        final boolean[] closed = {false};
        Thread pump = new Thread(new Runnable() { @Override public void run() {
            try {
                InputStream in = p.getInputStream();
                byte[] b = new byte[4096];
                int n;
                while ((n = in.read(b)) > 0) synchronized (out) {
                    if (closed[0]) continue;
                    // Client gone: keep reading (and dropping) the output, so the command isn't stopped by a full pipe.
                    try { out.write(b, 0, n); } catch (Throwable t) { closed[0] = true; }
                }
            } catch (Throwable ignored) { }
        } });
        pump.setDaemon(true);
        pump.start();
        long end = System.currentTimeMillis() + timeout;
        int code;
        while (true) {
            try { code = p.exitValue(); break; } catch (IllegalThreadStateException e) {
                // destroy() ends sh only: a child it started may go on (as with NEMESIS's root -c).
                if (System.currentTimeMillis() >= end) { p.destroy(); code = 124; break; }
                Thread.sleep(100);
            }
        }
        pump.join(2000);
        synchronized (out) { closed[0] = true; }
        return code;
    }

    /** NEMESIS's root -c environment rather than the service's: Android's own data folder and DNS. */
    private static void rootEnv(ProcessBuilder pb) {
        java.util.Map<String, String> e = pb.environment();
        e.put("ANDROID_DATA", "/data");
        e.remove("ANDROID_DNS_MODE");
    }

    /** The uids of the ccNC apps installed now. */
    private static Set<Integer> allowed() {
        Set<Integer> r = new HashSet<Integer>();
        Set<String> want = new HashSet<String>();
        for (String a : APPS) want.add(a);
        try {
            BufferedReader in = new BufferedReader(new FileReader("/data/system/packages.list"));
            try {
                String l;
                while ((l = in.readLine()) != null) {
                    String[] f = l.split(" ");
                    if (f.length > 1 && want.contains(f[0])) try { r.add(Integer.parseInt(f[1])); } catch (NumberFormatException ignored) { }
                }
            } finally { in.close(); }
        } catch (Throwable t) { System.out.println("packages.list: " + t); }
        return r;
    }

    private static byte[] readAll(InputStream in, int max) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
            if (b.size() > max) throw new IllegalArgumentException("request too long");
        }
        return b.toByteArray();
    }

    // ---- the client (in a ccNC app) ----

    /**
     * Runs cmd through the root service. Returns {exit code, output}, never throws: code -1 when the service isn't
     * there or isn't root (nothing was run), -2 when the request was sent but no exit code came back (the command may
     * have run: never run it again elsewhere). Blocking: call it off the main thread.
     */
    static Object[] run(String cmd, long timeoutMs) {
        LocalSocket s = new LocalSocket();
        boolean sent = false;
        try {
            s.connect(new LocalSocketAddress(NAME));
            if (s.getPeerCredentials().getUid() != 0) return new Object[]{-1, "@" + NAME + " isn't ccNC's root service"};
            s.setSoTimeout((int) Math.min(Integer.MAX_VALUE, timeoutMs + 15000));
            OutputStream o = s.getOutputStream();
            o.write((HELLO + "\n" + timeoutMs + "\n" + cmd).getBytes("UTF-8"));
            o.flush();
            s.shutdownOutput();
            sent = true;
            String r = new String(readAll(s.getInputStream(), 4 * 1024 * 1024), "UTF-8");
            int e = r.lastIndexOf(END + "exit ");
            if (e < 0) return new Object[]{-2, r + "\n(no exit code: the service stopped?)"};
            int code;
            try { code = Integer.parseInt(r.substring(e + 6).trim()); } catch (NumberFormatException x) { code = -1; }
            return new Object[]{code, r.substring(0, e).trim()};
        } catch (Throwable t) {
            Log.i(TAG, "root service: " + t);
            return sent ? new Object[]{-2, "no answer (" + t.getMessage() + ")"} : new Object[]{-1, "not running (" + t.getMessage() + ")"};
        } finally {
            try { s.close(); } catch (Throwable ignored) { }
        }
    }
}
