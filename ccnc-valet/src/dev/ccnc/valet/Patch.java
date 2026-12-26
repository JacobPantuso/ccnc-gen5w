package dev.ccnc.valet;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * On-unit patcher for the stock Bluelink app's valet screens (java.util.zip only; runs with dalvikvm or a desktop
 * JVM): {@code Patch <valet.list> <in.apk> <out.apk>}.
 *
 * Puts ccNC's valet look into a copy of HKMC_TAppVRM.apk. Every other entry keeps its content, name, order, method and
 * time (stored entries are copied as they are, 4-byte aligned; deflated ones are compressed again), so the odex, the
 * manifest and META-INF are untouched. The code (in the odex) is never changed: same window, same PIN check, same
 * lockout, same ways to end valet.
 *
 * The list's lines are "group entry file crc". A group goes in whole or not at all:
 * <ul>
 * <li>{@code crc} a hex CRC-32: the stock entry must have exactly that CRC (the valet layouts, which are compiled
 *     against this build's resource ids; the group also lists resources.arsc with file "-" as a requirement only).</li>
 * <li>{@code crc} "-": the art rule (as ccnc-rearcam): the stock entry is a PNG of the same size and, for a compiled
 *     9-patch, with the same stretch divs and padding.</li>
 * <li>Group {@code text}: entry resources.arsc, file = tab-separated "old new" lines. Each old string is replaced in
 *     place in the arsc's global string pool ({@link Strings}); a string not found exactly once stays stock.</li>
 * </ul>
 *
 * Exit 0: written and re-read (each copied entry has the stock size and CRC, each replaced one our bytes);
 * 10: nothing to do (no group fits this build, or it's already ccNC's), nothing written;
 * 2: usage / unreadable input; 3: the written file didn't check out (removed).
 */
public final class Patch {
    static final String ARSC = "resources.arsc";

    static final class Row {
        final String entry; final File file; final long crc;   // crc -1: the art rule
        Row(String entry, File file, long crc) { this.entry = entry; this.file = file; this.crc = crc; }
    }

    public static void main(String[] a) {
        if (a.length != 3) { System.err.println("usage: Patch <valet.list> <in.apk> <out.apk>"); System.exit(2); }
        int rc;
        try { rc = run(new File(a[0]), new File(a[1]), new File(a[2])); }
        catch (Throwable t) { System.out.println("error: " + t); rc = 2; }
        System.exit(rc);
    }

    static int run(File listFile, File inFile, File outFile) throws IOException {
        ZipFile in = new ZipFile(inFile);
        try {
            Map<String, byte[]> repl = new HashMap<String, byte[]>();
            List<String> used = new ArrayList<String>(), ours = new ArrayList<String>(), skipped = new ArrayList<String>();
            for (Map.Entry<String, List<Row>> g : groups(listFile).entrySet()) {
                String name = g.getKey();
                if (name.equals("text")) {
                    String r = text(in, g.getValue(), repl);
                    if (r == null) used.add(name);
                    else if (r.startsWith("already")) ours.add(name);
                    else skipped.add(name + " (" + r + ")");
                    continue;
                }
                Map<String, byte[]> mine = new HashMap<String, byte[]>();
                String why = null;
                boolean same = true;
                // first: is it already ours? (then the stock checks don't apply)
                for (Row r : g.getValue()) {
                    if (r.file == null) continue;
                    ZipEntry z = in.getEntry(r.entry);
                    if (z == null) { why = "no " + r.entry; break; }
                    byte[] art = read(new FileInputStream(r.file));
                    if (!Arrays.equals(read(in.getInputStream(z)), art)) same = false;
                    mine.put(r.entry, art);
                }
                if (why == null && same) { ours.add(name); continue; }
                for (Row r : g.getValue()) {
                    if (why != null) break;
                    ZipEntry z = in.getEntry(r.entry);
                    if (z == null) { why = "no " + r.entry; break; }
                    if (r.crc >= 0) {
                        if (z.getCrc() != r.crc) why = r.entry + " is from another build";
                    } else if (r.file != null) {
                        why = differs(read(in.getInputStream(z)), mine.get(r.entry));
                        if (why != null) why = r.entry + ": " + why;
                    }
                }
                if (why != null) { skipped.add(name + " (" + why + ")"); continue; }
                repl.putAll(mine);
                used.add(name);
            }
            for (String s : skipped) System.out.println("left stock: " + s);
            if (repl.isEmpty()) {
                System.out.println(!ours.isEmpty() && skipped.isEmpty() ? "already ccNC's valet look" : "nothing to change in this build");
                return 10;
            }
            write(in, outFile, repl);
            String bad = check(in, outFile, repl);
            if (bad != null) { outFile.delete(); System.out.println("check failed: " + bad); return 3; }
            System.out.println("valet look: " + used + (skipped.isEmpty() ? "" : ", " + skipped.size() + " group(s) left stock"));
            return 0;
        } finally {
            in.close();
        }
    }

    /** The text group: null when the arsc was edited (put in repl), else why not ("already..." when it's ours). */
    static String text(ZipFile in, List<Row> rows, Map<String, byte[]> repl) throws IOException {
        if (rows.size() != 1 || !rows.get(0).entry.equals(ARSC) || rows.get(0).file == null) return "bad text group";
        ZipEntry z = in.getEntry(ARSC);
        if (z == null) return "no " + ARSC;
        List<String[]> pairs = new ArrayList<String[]>();
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(rows.get(0).file), "UTF-8"));
        try {
            for (String line; (line = r.readLine()) != null;) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\t");
                if (p.length != 2) return "bad strings line";
                pairs.add(p);
            }
        } finally {
            r.close();
        }
        byte[] arsc = read(in.getInputStream(z));
        Strings.Result res;
        try { res = Strings.edit(arsc, pairs); }
        catch (IOException e) { return "string pool: " + e.getMessage(); }   // only this group stays stock
        for (String s : res.notes) System.out.println("text: " + s);
        if (res.edited == 0) return res.already > 0 ? "already ccNC's text" : "no string found";
        repl.put(ARSC, res.out);
        return null;
    }

    /** Null when {@code art} can stand in for {@code stock}, else why not. */
    static String differs(byte[] stock, byte[] art) {
        try {
            if (!isPng(stock)) return "stock isn't a PNG";
            if (!isPng(art)) return "art isn't a PNG";
            int[] s = size(stock), o = size(art);
            if (s[0] != o[0] || s[1] != o[1]) return "stock is " + s[0] + "x" + s[1] + ", art " + o[0] + "x" + o[1];
            int[] sd = nine(stock), od = nine(art);
            if ((sd == null) != (od == null)) return sd == null ? "stock isn't a 9-patch" : "stock is a 9-patch";
            if (sd != null && !Arrays.equals(sd, od)) return "9-patch divs differ";
            return null;
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    static boolean isPng(byte[] b) {
        return b.length >= 33 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }

    static int[] size(byte[] b) { return new int[]{be(b, 16), be(b, 20)}; }

    /** The npTc chunk's stretch divs and padding (numX, numY, pad l/r/t/b, divs...), or null for a plain PNG. */
    static int[] nine(byte[] b) throws IOException {
        int i = 8;
        while (i + 8 <= b.length) {
            int n = be(b, i);
            int d = i + 8;
            if (n < 0 || d + n + 4 > b.length) throw new IOException("bad PNG chunk");
            if (b[i + 4] == 'n' && b[i + 5] == 'p' && b[i + 6] == 'T' && b[i + 7] == 'c') {
                int nx = b[d + 1] & 0xFF, ny = b[d + 2] & 0xFF;
                int[] o = new int[6 + nx + ny];
                o[0] = nx;
                o[1] = ny;
                for (int k = 0; k < 4; k++) o[2 + k] = be(b, d + 12 + 4 * k);
                for (int k = 0; k < nx + ny; k++) o[6 + k] = be(b, d + 32 + 4 * k);
                return o;
            }
            if (b[i + 4] == 'I' && b[i + 5] == 'E' && b[i + 6] == 'N' && b[i + 7] == 'D') break;
            i = d + n + 4;
        }
        return null;
    }

    static int be(byte[] b, int i) {
        return ((b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16) | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
    }

    static LinkedHashMap<String, List<Row>> groups(File listFile) throws IOException {
        File base = listFile.getAbsoluteFile().getParentFile();
        LinkedHashMap<String, List<Row>> groups = new LinkedHashMap<String, List<Row>>();
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(listFile), "UTF-8"));
        try {
            for (String line; (line = r.readLine()) != null;) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split(" ");
                if (p.length != 4) throw new IOException("bad list line: " + line);
                List<Row> g = groups.get(p[0]);
                if (g == null) groups.put(p[0], g = new ArrayList<Row>());
                g.add(new Row(p[1], p[2].equals("-") ? null : new File(base, p[2]),
                        p[3].equals("-") ? -1 : Long.parseLong(p[3], 16)));
            }
        } finally {
            r.close();
        }
        return groups;
    }

    // ---- writing (as ccnc-rearcam's Skin)

    private static void write(ZipFile in, File outFile, Map<String, byte[]> repl) throws IOException {
        outFile.delete();
        Counting count = new Counting(new BufferedOutputStream(new FileOutputStream(outFile)));
        ZipOutputStream out = new ZipOutputStream(count);
        try {
            for (Enumeration<? extends ZipEntry> en = in.entries(); en.hasMoreElements();) {
                ZipEntry e = en.nextElement();
                ZipEntry n = new ZipEntry(e.getName());
                n.setTime(e.getTime());
                byte[] art = repl.get(e.getName());
                if (art != null || e.getMethod() == ZipEntry.STORED) n.setExtra(align(count.n, e.getName()));
                if (art != null) {
                    CRC32 crc = new CRC32();
                    crc.update(art);
                    n.setMethod(ZipEntry.STORED);
                    n.setSize(art.length);
                    n.setCompressedSize(art.length);
                    n.setCrc(crc.getValue());
                    out.putNextEntry(n);
                    out.write(art);
                } else if (e.getMethod() == ZipEntry.STORED) {
                    n.setMethod(ZipEntry.STORED);
                    n.setSize(e.getSize());
                    n.setCompressedSize(e.getSize());
                    n.setCrc(e.getCrc());
                    out.putNextEntry(n);
                    copy(in.getInputStream(e), out);
                } else {
                    n.setMethod(ZipEntry.DEFLATED);
                    out.putNextEntry(n);
                    copy(in.getInputStream(e), out);
                }
                out.closeEntry();
            }
        } finally {
            out.close();
        }
    }

    /** The zipalign-style extra field that puts a stored entry's data on a 4-byte boundary (id 0xD935). */
    static byte[] align(long at, String name) throws UnsupportedEncodingException {
        int base = 30 + name.getBytes("UTF-8").length + 6;
        int pad = (int) ((4 - (at + base) % 4) % 4);
        byte[] x = new byte[6 + pad];
        x[0] = 0x35; x[1] = (byte) 0xD9;
        x[2] = (byte) (2 + pad); x[3] = 0;
        x[4] = 4; x[5] = 0;
        return x;
    }

    static final class Counting extends FilterOutputStream {
        long n;
        Counting(OutputStream o) { super(o); }
        @Override public void write(int b) throws IOException { out.write(b); n++; }
        @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); n += len; }
    }

    /** Re-reads what was written: same entries in the same order, stock ones unchanged, ours byte for byte. */
    private static String check(ZipFile in, File outFile, Map<String, byte[]> repl) throws IOException {
        List<String> order = new ArrayList<String>();
        for (Enumeration<? extends ZipEntry> en = in.entries(); en.hasMoreElements();) order.add(en.nextElement().getName());
        ZipFile chk = new ZipFile(outFile);
        try {
            int i = 0;
            for (Enumeration<? extends ZipEntry> en = chk.entries(); en.hasMoreElements(); i++) {
                ZipEntry e = en.nextElement();
                if (i >= order.size() || !order.get(i).equals(e.getName())) return "entry order at " + e.getName();
                byte[] got = read(chk.getInputStream(e));
                byte[] art = repl.get(e.getName());
                if (art != null) {
                    if (!Arrays.equals(got, art)) return "replaced " + e.getName();
                } else {
                    ZipEntry s = in.getEntry(e.getName());
                    CRC32 c = new CRC32();
                    c.update(got);
                    if (got.length != s.getSize() || c.getValue() != s.getCrc()) return "copied " + e.getName();
                }
            }
            return i == order.size() ? null : "entry count";
        } finally {
            chk.close();
        }
    }

    static byte[] read(InputStream s) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        copy(s, b);
        return b.toByteArray();
    }

    private static void copy(InputStream s, OutputStream o) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        try {
            while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
        } finally {
            s.close();
        }
    }
}
