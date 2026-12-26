package dev.ccnc.rearcam;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * On-unit patcher for the stock camera app (java.util.zip only; runs with dalvikvm or a desktop JVM):
 * {@code Skin <list|-> <paint> <in.apk> <out.apk>}.
 *
 * Two things go into a copy of HKMC_RearCamera.apk. Every other entry keeps its content, name, order, method and time
 * (stored entries are copied as they are; deflated ones are compressed again, so their compressed bytes differ), and
 * stored entries are 4-byte aligned as zipalign leaves them, so resources.arsc can still be mapped.
 *
 * 1. ccNC's art for the camera screen's controls (made by {@link Art} at build time from the ccNC palette, never
 *    from firmware art). The list's lines are "group entry file". A group goes in only when every one of its
 *    entries is in the apk as the same kind of image (PNG or lossless WebP), of the same pixel size and, for a
 *    compiled 9-patch, with the same stretch divs and padding; otherwise the whole group stays stock.
 *    "-" = no art (the controls stay stock). A group ending in {@link #OLDER} is for apps without a night image set,
 *    the others for apps with one; of groups named "x{@link #OR}1", "x{@link #OR}2" the first that fits goes in.
 *
 * 2. The car's body colour ({@code paint}: a name from {@link #PAINTS}, or "stock" for none). The stock app's car
 *    renders ({@link #paintable}: the parking-sensor car and the camera-view pictures) are decoded here, repainted
 *    ({@link Paint}; only white cars, see {@link Paint#car}) and written back in the stock entry's format. Night
 *    entries (res/drawable-night-nodpi) take the car outline from their day entry and keep their own, dimmer shading;
 *    a car's day and night images change together or not at all. Parking-assist frames and anything that shows a
 *    warning or a state are not in the set. An image that can't be read or painted here stays stock.
 *
 * Exit 0: written and re-read (each copied entry has the stock size and CRC, each replaced one our bytes);
 * 10: nothing to do (no art group fits and paint is stock or no car could be painted), nothing written;
 * 2: usage / unreadable input; 3: the written file didn't check out (removed).
 */
public final class Skin {
    /** Paint names (Setup's choices) and their body colours. */
    static final String[] PAINT_NAMES = {"black", "grey", "silver", "red", "blue", "teal", "green", "gold"};
    static final int[] PAINTS = {0xFF15181E, 0xFF4A4F56, 0xFF9DA2A8, 0xFF8E1418, 0xFF1D3866, 0xFF1F6468, 0xFF2E4A3A, 0xFF8A7650};

    static final String DAY = "res/drawable-nodpi/", NIGHT = "res/drawable-night-nodpi/";

    static final String OLDER = "@older", OR = "#";

    /** Whether the app has the night image set (the newer generation). */
    static boolean night(ZipFile z) {
        for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements();)
            if (en.nextElement().getName().startsWith(NIGHT)) return true;
        return false;
    }

    public static void main(String[] a) {
        if (a.length != 4) { System.err.println("usage: Skin <list|-> <paint> <in.apk> <out.apk>"); System.exit(2); }
        int rc;
        try { rc = run(a[0].equals("-") ? null : new File(a[0]), a[1], new File(a[2]), new File(a[3])); }
        catch (Throwable t) { System.out.println("error: " + t); rc = 2; }
        System.exit(rc);
    }

    static int paint(String name) {
        for (int i = 0; i < PAINT_NAMES.length; i++) if (PAINT_NAMES[i].equals(name)) return PAINTS[i];
        return 0;
    }

    /** A day entry's file name (no folder) is one of the car renders that take the body colour. */
    static boolean paintable(String n) {
        if (!(n.endsWith(".webp") || n.endsWith(".png")) || n.endsWith(".9.png")) return false;
        String b = n.substring(0, n.lastIndexOf('.'));
        if (b.startsWith("cam_pdw_car")) return b.equals("cam_pdw_car") || b.startsWith("cam_pdw_car_");
        // Parking-assist (img_rspa_*) frames show search beams, sensor waves and states: they stay stock.
        return b.startsWith("cam_img_cameraview");
    }

    static int run(File listFile, String paintName, File inFile, File outFile) throws IOException {
        int body = 0;
        if (!paintName.equals("stock")) {
            body = paint(paintName);
            if (body == 0) { System.out.println("unknown paint '" + paintName + "'"); return 2; }
        }
        ZipFile in = new ZipFile(inFile);
        try {
            Map<String, byte[]> repl = new HashMap<String, byte[]>();
            int ours = 0, used = 0;
            Map<String, String> skipped = new LinkedHashMap<String, String>();
            if (listFile != null) {
                boolean night = night(in);
                Set<String> done = new HashSet<String>();
                for (Map.Entry<String, LinkedHashMap<String, File>> g : groups(listFile).entrySet()) {
                    if (g.getKey().endsWith(OLDER) == night) continue;      // drawn for the other generation
                    int or = g.getKey().indexOf(OR);
                    String name = or < 0 ? g.getKey().replace(OLDER, "") : g.getKey().substring(0, or);
                    if (done.contains(name)) continue;
                    String why = null;
                    Map<String, byte[]> mine = new HashMap<String, byte[]>();
                    boolean same = true;
                    for (Map.Entry<String, File> e : g.getValue().entrySet()) {
                        byte[] art = read(new FileInputStream(e.getValue()));
                        ZipEntry z = in.getEntry(e.getKey());
                        if (z == null) { why = "no " + e.getKey(); break; }
                        byte[] stock = read(in.getInputStream(z));
                        String d = differs(stock, art);
                        if (d != null) { why = e.getKey() + ": " + d; break; }
                        if (!Arrays.equals(stock, art)) same = false;
                        mine.put(e.getKey(), art);
                    }
                    if (why != null) { skipped.put(name, name + " (" + why + ")"); continue; }
                    done.add(name);
                    skipped.remove(name);
                    if (same) { ours++; continue; }
                    repl.putAll(mine);
                    used++;
                }
            }
            for (String s : skipped.values()) System.out.println("left stock: " + s);
            int painted = 0, paintSkipped = 0;
            if (body != 0) {
                for (Enumeration<? extends ZipEntry> en = in.entries(); en.hasMoreElements();) {
                    ZipEntry e = en.nextElement();
                    String name = e.getName();
                    if (!name.startsWith(DAY) || !paintable(name.substring(DAY.length())) || repl.containsKey(name)) continue;
                    try {
                        byte[] dayStock = read(in.getInputStream(e));
                        Vp8l.Img day = decode(dayStock);
                        if (day == null) { paintSkipped++; continue; }
                        int[] dayPx = day.px.clone();
                        // a top view is the car alone; a camera-view picture also has the monitor and the sign
                        boolean top = name.startsWith(DAY + "cam_pdw_car");
                        boolean[] mask = Paint.car(dayPx, day.w, day.h, 2000, top ? 0.42 : 0.20);
                        if (mask == null) { paintSkipped++; continue; }
                        if (Paint.repaint(dayPx, mask, body) == 0) continue;
                        byte[] dayOut = encodeLike(dayStock, day.w, day.h, dayPx);
                        // the night image, when there is one, must be painted too, or neither changes
                        String nn = NIGHT + name.substring(DAY.length());
                        ZipEntry ne = in.getEntry(nn);
                        byte[] nightOut = null;
                        if (ne != null) {
                            byte[] nightStock = read(in.getInputStream(ne));
                            Vp8l.Img night = decode(nightStock);
                            if (night == null || night.w != day.w || night.h != day.h) { paintSkipped++; continue; }
                            int[] nightPx = night.px.clone();
                            if (Paint.repaintNight(nightPx, day.px, dayPx, mask) > 0)
                                nightOut = encodeLike(nightStock, night.w, night.h, nightPx);
                        }
                        repl.put(name, dayOut);
                        painted++;
                        if (nightOut != null) { repl.put(nn, nightOut); painted++; }
                    } catch (Exception x) {
                        paintSkipped++;
                        System.out.println("left stock: " + name + " (" + x + ")");
                    } catch (OutOfMemoryError x) {
                        paintSkipped++;
                        System.out.println("left stock: " + name + " (out of memory)");
                    }
                }
            }
            if (repl.isEmpty()) {
                System.out.println(ours > 0 ? "already ccNC's art" : "nothing to change in this build");
                return 10;
            }
            write(in, outFile, repl);
            String bad = check(in, outFile, repl);
            if (bad != null) { outFile.delete(); System.out.println("check failed: " + bad); return 3; }
            System.out.println((repl.size() - painted) + " control images in " + used + " group(s)"
                    + (skipped.isEmpty() ? "" : ", " + skipped.size() + " group(s) left stock")
                    + "; " + painted + " car images painted " + paintName
                    + (paintSkipped > 0 ? ", " + paintSkipped + " left stock" : ""));
            return 0;
        } finally {
            in.close();
        }
    }

    /** Null when the image can't be read here (lossy or extended WebP, 16-bit PNG...): it then stays stock. */
    static Vp8l.Img decode(byte[] b) throws IOException {
        if (Vp8l.isVp8l(b)) return Vp8l.decode(b);
        if (Png.isPng(b)) {
            if (Png.nine(b) != null) return null;
            return Png.decode(b);
        }
        return null;
    }

    static byte[] encodeLike(byte[] stock, int w, int h, int[] px) throws IOException {
        return Vp8l.isVp8l(stock) ? Vp8l.encode(w, h, px) : Png.encode(w, h, px);
    }

    /** Null when {@code art} can stand in for {@code stock}, else why not. */
    static String differs(byte[] stock, byte[] art) {
        try {
            boolean sp = Png.isPng(stock), sw = Vp8l.isVp8l(stock);
            if (!sp && !sw) return "stock isn't a PNG or lossless WebP";
            if (sp != Png.isPng(art) || sw != Vp8l.isVp8l(art)) return "not the stock's kind of image";
            int[] s = sp ? Png.size(stock) : Vp8l.size(stock), o = sp ? Png.size(art) : Vp8l.size(art);
            if (s == null || o == null) return "unreadable size";
            if (s[0] != o[0] || s[1] != o[1]) return "stock is " + s[0] + "x" + s[1] + ", art " + o[0] + "x" + o[1];
            if (sp) {
                int[] sd = Png.nine(stock), od = Png.nine(art);
                if ((sd == null) != (od == null)) return sd == null ? "stock isn't a 9-patch" : "stock is a 9-patch";
                if (sd != null && !Arrays.equals(sd, od)) return "9-patch divs differ";
            }
            return null;
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    static LinkedHashMap<String, LinkedHashMap<String, File>> groups(File listFile) throws IOException {
        File base = listFile.getAbsoluteFile().getParentFile();
        LinkedHashMap<String, LinkedHashMap<String, File>> groups = new LinkedHashMap<String, LinkedHashMap<String, File>>();
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(listFile), "UTF-8"));
        try {
            for (String line; (line = r.readLine()) != null;) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split(" ");
                if (p.length != 3) throw new IOException("bad list line: " + line);
                LinkedHashMap<String, File> g = groups.get(p[0]);
                if (g == null) groups.put(p[0], g = new LinkedHashMap<String, File>());
                g.put(p[1], new File(base, p[2]));
            }
        } finally {
            r.close();
        }
        return groups;
    }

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

    /**
     * The extra field that puts a stored entry's data on a 4-byte boundary (as zipalign; Android's 0xD935 alignment
     * field: id, size, then the alignment and zero padding). {@code at}: where the entry's local header starts.
     */
    static byte[] align(long at, String name) throws UnsupportedEncodingException {
        int base = 30 + name.getBytes("UTF-8").length + 6;
        int pad = (int) ((4 - (at + base) % 4) % 4);
        byte[] x = new byte[6 + pad];
        x[0] = 0x35; x[1] = (byte) 0xD9;
        x[2] = (byte) (2 + pad); x[3] = 0;
        x[4] = 4; x[5] = 0;
        return x;
    }

    /** Counts the bytes written through it (the zip's offset). */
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
                    // our images must decode again here, at their size
                    Vp8l.Img im = Vp8l.isVp8l(art) ? Vp8l.decode(art) : Png.decode(art);
                    int[] s = Vp8l.isVp8l(art) ? Vp8l.size(art) : Png.size(art);
                    if (im.w != s[0] || im.h != s[1]) return "decode " + e.getName();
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
