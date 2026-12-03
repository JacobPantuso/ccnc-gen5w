package dev.ccnc.navibridge;

import android.database.Cursor;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import dev.ccnc.common.NaviRows;

/**
 * Read-only window onto the stock navigation's provider (com.mnsoft.navi, not exported) for ccNC Navigation. Started by
 * bin/navibridge.sh as root with app_process. It can only query the tables in {@link NaviRows#TABLES}: no writes, no
 * input, no activity starts, nothing stored, and no row contents in the log. Only ccNC Navigation's uid is answered, and
 * the navigation is never started by it (a query of a stopped provider would).
 */
public final class Bridge {
    private static final String NAVI = "com.mnsoft.navi", CLIENT = "dev.ccnc.navi";

    public static void main(String[] a) {
        try {
            LocalServerSocket s = new LocalServerSocket(NaviRows.SOCKET);
            log("listening");
            while (true) serve(s.accept());
        } catch (Throwable t) {
            log("stopped: " + t);
            System.exit(1);
        }
    }

    private static void serve(LocalSocket c) {
        try {
            c.setSoTimeout(2000);
            DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(c.getOutputStream()));
            int uid = c.getPeerCredentials().getUid();
            if (uid < 10000 || uid != uidOf(CLIENT)) { refuse(out, NaviRows.REFUSED); log("refused uid " + uid); return; }
            String table = new DataInputStream(c.getInputStream()).readUTF();
            if (!NaviRows.TABLES.contains(table)) { refuse(out, NaviRows.REFUSED); log("refused a table"); return; }
            if (!running()) { refuse(out, NaviRows.NOT_RUNNING); return; }
            long t = System.nanoTime();
            List<String[]> rows = new ArrayList<String[]>();
            String[] cols;
            try { cols = query(table, rows); }
            catch (Throwable e) {
                Throwable why = e.getCause() != null ? e.getCause() : e;
                log(table + " failed: " + why.getClass().getName());
                refuse(out, NaviRows.FAILED);
                return;
            }
            NaviRows.write(out, cols, rows);
            log(table + ": " + rows.size() + " rows, " + (System.nanoTime() - t) / 1000000 + " ms");
        } catch (Throwable t) {
            log("client: " + t.getClass().getName());
        } finally {
            try { c.close(); } catch (Throwable ignored) { }
        }
    }

    private static void refuse(DataOutputStream out, int code) throws java.io.IOException { out.writeByte(code); out.flush(); }

    /** The way /system/bin/content does it on 4.4: the provider through ActivityManager, held by a token only. */
    private static String[] query(String table, List<String[]> rows) throws Exception {
        Object am = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null);
        IBinder token = new Binder();
        Object holder = am.getClass().getMethod("getContentProviderExternal", String.class, int.class, IBinder.class).invoke(am, NAVI, 0, token);
        if (holder == null) throw new IllegalStateException("no provider");
        Cursor c = null;
        try {
            Object p = holder.getClass().getField("provider").get(holder);
            Method q = null;
            for (Method m : Class.forName("android.content.IContentProvider").getMethods())
                if (m.getName().equals("query") && m.getParameterTypes().length == 7) q = m;
            if (q == null) throw new IllegalStateException("no query");
            c = (Cursor) q.invoke(p, null, Uri.parse("content://" + NAVI + "/" + table), null, null, null, null, null);
            if (c == null) throw new IllegalStateException("no cursor");
            String[] cols = c.getColumnNames();
            if (cols.length > NaviRows.MAX_COLS) throw new IllegalStateException("columns");
            while (rows.size() < NaviRows.MAX_ROWS && c.moveToNext()) {
                String[] r = new String[cols.length];
                for (int i = 0; i < r.length; i++) r[i] = c.isNull(i) || c.getType(i) == Cursor.FIELD_TYPE_BLOB ? null : c.getString(i);
                rows.add(r);
            }
            return cols;
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) { }
            am.getClass().getMethod("removeContentProviderExternal", String.class, IBinder.class).invoke(am, NAVI, token);
        }
    }

    /** A package's uid from the system's own list (name uid ...), or -1. */
    private static int uidOf(String pkg) throws Exception {
        BufferedReader r = new BufferedReader(new FileReader("/data/system/packages.list"));
        try {
            String l;
            while ((l = r.readLine()) != null) if (l.startsWith(pkg + " ")) return Integer.parseInt(l.split(" ")[1]);
            return -1;
        } finally { r.close(); }
    }

    private static boolean running() {
        String[] ps = new File("/proc").list();
        if (ps == null) return false;
        byte[] b = new byte[64];
        for (String p : ps) {
            if (!Character.isDigit(p.charAt(0))) continue;
            try {
                FileInputStream in = new FileInputStream("/proc/" + p + "/cmdline");
                int n;
                try { n = in.read(b); } finally { in.close(); }
                if (n > 0 && new String(b, 0, n, "US-ASCII").split("\0")[0].equals(NAVI)) return true;
            } catch (Throwable ignored) { }
        }
        return false;
    }

    private static void log(String s) { System.out.println("navibridge: " + s); }
}
