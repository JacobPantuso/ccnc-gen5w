package dev.ccnc.naviskin;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * On-unit patcher (java.util.zip only, runs with dalvikvm or a desktop JVM):
 * {@code Skin <list> <in.apk> <out.apk>}. Puts ccNC's art (made by {@link Art}) into a copy of a stock navigation
 * apk. The list's lines are "group entry file"; a group is used only when every one of its entries is in the apk
 * as a PNG of the same pixel size and, for a compiled 9-patch, the same stretch divs and padding (so the layouts
 * that use them look as designed). Every other entry, resources.arsc, the manifest and META-INF are copied
 * byte-for-byte (same order, method and time); replaced entries are STORED, as aapt stores PNGs.
 *
 * Exit 0: written and re-read (each copied entry has the stock size and CRC, each replaced one our bytes);
 * 10: nothing to do (no group fits this build, or the apk already has our art), nothing written;
 * 2: usage / unreadable input; 3: the written file didn't check out (removed).
 */
public final class Skin {
    public static void main(String[] a) {
        if (a.length != 3) { System.err.println("usage: Skin <list> <in.apk> <out.apk>"); System.exit(2); }
        int rc;
        try { rc = run(new File(a[0]), new File(a[1]), new File(a[2])); }
        catch (Throwable t) { System.out.println("error: " + t); rc = 2; }
        System.exit(rc);
    }

    static int run(File listFile, File inFile, File outFile) throws IOException {
        File base = listFile.getAbsoluteFile().getParentFile();
        LinkedHashMap<String, LinkedHashMap<String, File>> groups = new LinkedHashMap<String, LinkedHashMap<String, File>>();
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(listFile), "UTF-8"));
        for (String line; (line = r.readLine()) != null;) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] p = line.split(" ");
            if (p.length != 3) throw new IOException("bad list line: " + line);
            LinkedHashMap<String, File> g = groups.get(p[0]);
            if (g == null) groups.put(p[0], g = new LinkedHashMap<String, File>());
            g.put(p[1], new File(base, p[2]));
        }
        r.close();

        ZipFile in = new ZipFile(inFile);
        Map<String, byte[]> repl = new HashMap<String, byte[]>();
        int ours = 0, used = 0;
        List<String> skipped = new ArrayList<String>();
        for (Map.Entry<String, LinkedHashMap<String, File>> g : groups.entrySet()) {
            String why = null;
            Map<String, byte[]> mine = new HashMap<String, byte[]>();
            boolean same = true;
            for (Map.Entry<String, File> e : g.getValue().entrySet()) {
                byte[] art = read(new FileInputStream(e.getValue()));
                ZipEntry z = in.getEntry(e.getKey());
                if (z == null) { why = "no " + e.getKey(); break; }
                byte[] stock = read(in.getInputStream(z));
                String d = Png.differs(stock, art);
                if (d != null) { why = e.getKey() + ": " + d; break; }
                if (!Arrays.equals(stock, art)) same = false;
                mine.put(e.getKey(), art);
            }
            if (why != null) { skipped.add(g.getKey() + " (" + why + ")"); continue; }
            if (same) { ours++; continue; }
            repl.putAll(mine);
            used++;
        }
        for (String s : skipped) System.out.println("left stock: " + s);
        if (repl.isEmpty()) {
            in.close();
            System.out.println(ours > 0 ? "already ccNC's art" : "no ccNC art fits this build");
            return 10;
        }

        outFile.delete();
        ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(outFile)));
        List<String> order = new ArrayList<String>();
        for (Enumeration<? extends ZipEntry> en = in.entries(); en.hasMoreElements();) {
            ZipEntry e = en.nextElement();
            order.add(e.getName());
            ZipEntry n = new ZipEntry(e.getName());
            n.setTime(e.getTime());
            byte[] art = repl.get(e.getName());
            if (art != null) {
                stored(n, art);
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
        out.close();

        // Re-read what was written.
        String bad = null;
        ZipFile chk = new ZipFile(outFile);
        int i = 0;
        for (Enumeration<? extends ZipEntry> en = chk.entries(); en.hasMoreElements() && bad == null; i++) {
            ZipEntry e = en.nextElement();
            if (i >= order.size() || !order.get(i).equals(e.getName())) { bad = "entry order at " + e.getName(); break; }
            byte[] got = read(chk.getInputStream(e));
            byte[] art = repl.get(e.getName());
            if (art != null) {
                if (!Arrays.equals(got, art)) bad = "replaced " + e.getName();
            } else {
                ZipEntry s = in.getEntry(e.getName());
                CRC32 c = new CRC32();
                c.update(got);
                if (got.length != s.getSize() || c.getValue() != s.getCrc()) bad = "copied " + e.getName();
            }
        }
        if (bad == null && i != order.size()) bad = "entry count";
        chk.close();
        in.close();
        if (bad != null) { outFile.delete(); System.out.println("check failed: " + bad); return 3; }
        System.out.println(repl.size() + " images in " + used + " group(s)" + (skipped.isEmpty() ? "" : ", " + skipped.size() + " left stock"));
        return 0;
    }

    private static void stored(ZipEntry n, byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        n.setMethod(ZipEntry.STORED);
        n.setSize(data.length);
        n.setCompressedSize(data.length);
        n.setCrc(crc.getValue());
    }

    static byte[] read(InputStream s) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        copy(s, b);
        return b.toByteArray();
    }

    private static void copy(InputStream s, OutputStream o) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = s.read(buf)) > 0) o.write(buf, 0, n);
        s.close();
    }

    /** The parts of a PNG that the layouts depend on: pixel size and the 9-patch stretch divs and padding. */
    static final class Png {
        int w = -1, h = -1;
        int[] divs; // numX, numY, pad l/r/t/b, xDivs..., yDivs... (colour hints left out: they follow the pixels)

        static Png parse(byte[] b) throws IOException {
            if (b.length < 33 || (b[0] & 0xFF) != 0x89 || b[1] != 'P' || b[2] != 'N' || b[3] != 'G') throw new IOException("not a PNG");
            Png p = new Png();
            int i = 8;
            while (i + 8 <= b.length) {
                int n = be(b, i);
                String t = new String(b, i + 4, 4, "ISO-8859-1");
                int d = i + 8;
                if (n < 0 || d + n > b.length) throw new IOException("bad chunk");
                if (t.equals("IHDR")) { p.w = be(b, d); p.h = be(b, d + 4); }
                else if (t.equals("npTc")) {
                    int nx = b[d + 1] & 0xFF, ny = b[d + 2] & 0xFF;
                    p.divs = new int[6 + nx + ny];
                    p.divs[0] = nx;
                    p.divs[1] = ny;
                    for (int k = 0; k < 4; k++) p.divs[2 + k] = be(b, d + 12 + 4 * k);
                    for (int k = 0; k < nx + ny; k++) p.divs[6 + k] = be(b, d + 32 + 4 * k);
                } else if (t.equals("IEND")) break;
                i = d + n + 4;
            }
            if (p.w <= 0) throw new IOException("no IHDR");
            return p;
        }

        /** Null when {@code art} can stand in for {@code stock}, else why not. */
        static String differs(byte[] stock, byte[] art) {
            try {
                Png s = parse(stock), o = parse(art);
                if (s.w != o.w || s.h != o.h) return "stock is " + s.w + "x" + s.h + ", art " + o.w + "x" + o.h;
                if ((s.divs == null) != (o.divs == null)) return s.divs == null ? "stock isn't a 9-patch" : "stock is a 9-patch";
                if (s.divs != null && !Arrays.equals(s.divs, o.divs)) return "9-patch divs differ";
                return null;
            } catch (IOException e) {
                return e.getMessage();
            }
        }

        private static int be(byte[] b, int i) {
            return ((b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16) | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
        }
    }
}
