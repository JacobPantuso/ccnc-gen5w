package dev.ccnc.valet;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Build-time (JDK, headless AWT) art for HKMC_TAppVRM's keypads: {@code Art <out dir>} writes the images under
 * {@code <out>/res/...} and the rows of {@code valet.list} for them to {@code <out>/art.list}.
 *
 * Drawn here, never taken from firmware. Every image has the stock entry's pixel size and, for a 9-patch, the stock
 * entry's stretch divs and (zero) padding, so the stock layouts that share these images (all the app's PIN and number
 * keypads) keep their geometry. The stretch rows and columns are flat colour, so the plates are flat: no gradient.
 *
 * Night: graphite keys, bronze when pressed. Day: warm white keys, pale amber when pressed. Both: an amber rim for
 * pressed and focused, amber PIN dots. The digits on the keys are the stock flipping greys (ime1), which stay readable on
 * both pressed colours.
 */
public final class Art {
    static final int AMBER = 0xFFE8A33D;

    /** One look: day or night. */
    static final class Look {
        final String dir;
        final int key, keyLip, keyEdge, fn, fnLip, push, well, wellEdge, glyph;
        Look(String dir, int key, int keyLip, int keyEdge, int fn, int fnLip, int push, int well, int wellEdge, int glyph) {
            this.dir = dir; this.key = key; this.keyLip = keyLip; this.keyEdge = keyEdge; this.fn = fn; this.fnLip = fnLip;
            this.push = push; this.well = well; this.wellEdge = wellEdge; this.glyph = glyph;
        }
    }

    static final Look NIGHT = new Look("res/drawable-night-nodpi/", 0xFF2A2C31, 0xFF16171A, 0, 0xFF1A1B1F, 0xFF0F1012,
            0xFF6B4A16, 0xFF121316, 0xFF2A2C31, 0xFFB6C1C8);
    static final Look DAY = new Look("res/drawable-nodpi/", 0xFFF4F1EC, 0xFFD6CFC3, 0xFFE2DCD1, 0xFFE4E0D8, 0xFFC9C2B6,
            0xFFF6D9A6, 0xFFF4F1EC, 0xFFDDD7CC, 0xFF62797F);

    /**
     * The stock stretch divs ({x0, x1, y0, y1}) of each 9-patch, day and night (CEEV.CAN 250818; offline-test.sh checks
     * them against the stock app, and the on-unit patcher leaves a group stock when they differ).
     */
    static int[] divs(Look l, String name) {
        boolean d = l == DAY;
        switch (name) {
            case "ime_bt_key1_fo": return d ? new int[]{25, 54, 25, 53} : new int[]{25, 53, 25, 53};
            case "ime_bt_key2_fo": return new int[]{25, 53, 25, 53};
            case "ime_bt_key1_nor": case "ime_bt_key1_push": case "ime_bt_key2_nor": case "ime_bt_key2_push":
                return new int[]{38, 39, 38, 39};
            case "co_bg_box_nor": case "co_bg_box_disable": return new int[]{29, 30, 29, 30};
            case "co_bg_box_focus": return d ? new int[]{28, 29, 10, 47} : new int[]{10, 47, 29, 30};
            case "co_bg_box_push": return d ? new int[]{29, 30, 10, 47} : new int[]{29, 30, 29, 30};
            default: throw new IllegalArgumentException(name);
        }
    }

    private final File out;
    private final List<String> rows = new ArrayList<String>();

    private Art(File out) { this.out = out; }

    public static void main(String[] a) throws Exception {
        if (a.length != 1) { System.err.println("usage: Art <out dir>"); System.exit(2); }
        Art art = new Art(new File(a[0]));
        for (Look l : new Look[]{DAY, NIGHT}) art.draw(l);
        PrintWriter w = new PrintWriter(new File(a[0], "art.list"), "UTF-8");
        for (String r : art.rows) w.println(r);
        w.close();
    }

    private void draw(Look l) throws IOException {
        // keys: digits (key1) and the function keys, delete and Clear (key2)
        for (int fn = 0; fn < 2; fn++) {
            String k = fn == 0 ? "ime_bt_key1" : "ime_bt_key2";
            int fill = fn == 0 ? l.key : l.fn, lip = fn == 0 ? l.keyLip : l.fnLip;
            nine("keys", l, k + "_nor", key(fill, lip, l.keyEdge, 0));
            nine("keys", l, k + "_push", key(l.push, lip, 0, AMBER));
            nine("keys", l, k + "_fo", key(fill, lip, l.keyEdge, AMBER));
        }
        // PIN boxes
        nine("boxes", l, "co_bg_box_nor", well(l.well, l.wellEdge, 0, 255));
        nine("boxes", l, "co_bg_box_push", well(l.well, l.wellEdge, 0, 255));
        nine("boxes", l, "co_bg_box_focus", well(l.well, l.wellEdge, AMBER, 255));
        nine("boxes", l, "co_bg_box_disable", well(l.well, l.wellEdge, 0, 102));
        // the PIN dot and the delete icon
        png("dot", l, "ic_pw_input", dot());
        png("delete", l, "ime_ico_del_nor", delete(l.glyph));
        png("delete", l, "ime_ico_del_dis", delete((0x33 << 24) | (l.glyph & 0xFFFFFF)));
    }

    // ---- drawing

    private static BufferedImage image(int w, int h) { return new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); }

    private static Graphics2D g(BufferedImage im) {
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g;
    }

    private static Color c(int argb) { return new Color(argb, true); }

    /** A key: 78x78, radius 20, a 3 px lip under the plate, an optional 1 px edge and a 2 px rim. */
    static BufferedImage key(int fill, int lip, int edge, int rim) {
        BufferedImage im = image(78, 78);
        Graphics2D g = g(im);
        double r = 20;
        g.setColor(c(lip));
        g.fill(new RoundRectangle2D.Double(0, 3, 78, 75, 2 * r, 2 * r));
        RoundRectangle2D plate = new RoundRectangle2D.Double(0, 0, 78, 75, 2 * r, 2 * r);
        g.setColor(c(edge != 0 ? edge : fill));
        g.fill(plate);
        if (edge != 0) {
            g.setColor(c(fill));
            g.fill(new RoundRectangle2D.Double(1, 1, 76, 73, 2 * r - 2, 2 * r - 2));
        }
        if (rim != 0) {
            g.setColor(c(rim));
            g.setStroke(new BasicStroke(2f));
            g.draw(new RoundRectangle2D.Double(1, 1, 76, 73, 2 * r - 2, 2 * r - 2));
        }
        g.dispose();
        return im;
    }

    /** A PIN box: 57x57, radius 10, a 1 px edge, an optional 2 px rim, {@code alpha} over all of it. */
    static BufferedImage well(int fill, int edge, int rim, int alpha) {
        BufferedImage im = image(57, 57);
        Graphics2D g = g(im);
        double r = 10;
        g.setColor(c(edge));
        g.fill(new RoundRectangle2D.Double(0, 0, 57, 57, 2 * r, 2 * r));
        g.setColor(c(fill));
        g.fill(new RoundRectangle2D.Double(1, 1, 55, 55, 2 * r - 2, 2 * r - 2));
        if (rim != 0) {
            g.setColor(c(rim));
            g.setStroke(new BasicStroke(2f));
            g.draw(new RoundRectangle2D.Double(1, 1, 55, 55, 2 * r - 2, 2 * r - 2));
        }
        g.dispose();
        if (alpha < 255)
            for (int y = 0; y < 57; y++)
                for (int x = 0; x < 57; x++) {
                    int p = im.getRGB(x, y);
                    im.setRGB(x, y, ((((p >>> 24) * alpha) / 255) << 24) | (p & 0xFFFFFF));
                }
        return im;
    }

    /** The PIN dot: 75x75, a 22 px amber dot in the middle. */
    static BufferedImage dot() {
        BufferedImage im = image(75, 75);
        Graphics2D g = g(im);
        g.setColor(c(AMBER));
        g.fill(new Ellipse2D.Double(26.5, 26.5, 22, 22));
        g.dispose();
        return im;
    }

    /** The delete icon: 90x57, a backspace outline with an x, 3 px strokes. */
    static BufferedImage delete(int color) {
        BufferedImage im = image(90, 57);
        Graphics2D g = g(im);
        g.setColor(c(color));
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double l = 27, r = 65, t = 15, b = 42, m = 28.5;
        Path2D p = new Path2D.Double();
        p.moveTo(l + 10, t);
        p.lineTo(r - 4, t);
        p.quadTo(r, t, r, t + 4);
        p.lineTo(r, b - 4);
        p.quadTo(r, b, r - 4, b);
        p.lineTo(l + 10, b);
        p.lineTo(l, m);
        p.closePath();
        g.draw(p);
        double cx = 49, s = 6;
        g.draw(new java.awt.geom.Line2D.Double(cx - s, m - s, cx + s, m + s));
        g.draw(new java.awt.geom.Line2D.Double(cx - s, m + s, cx + s, m - s));
        g.dispose();
        return im;
    }

    // ---- files

    private void png(String group, Look l, String name, BufferedImage im) throws IOException {
        write(group, l.dir + name + ".png", encode(im));
    }

    /** A compiled 9-patch: our pixels with the stock stretch divs and zero padding (as stock). */
    private void nine(String group, Look l, String name, BufferedImage im) throws IOException {
        int[] d = divs(l, name);
        write(group, l.dir + name + ".9.png",
                withChunk(encode(im), npTc(im, new int[]{d[0], d[1]}, new int[]{d[2], d[3]}, new int[]{0, 0, 0, 0})));
    }

    static byte[] encode(BufferedImage im) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (!ImageIO.write(im, "png", b)) throw new IOException("no PNG writer");
        return b.toByteArray();
    }

    private void write(String group, String entry, byte[] data) throws IOException {
        File f = new File(out, entry);
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        o.write(data);
        o.close();
        rows.add(group + " " + entry + " art/" + entry + " -");
    }

    /**
     * Android's compiled 9-patch chunk (Res_png_9patch, serialised big-endian by aapt): wasDeserialized, numXDivs,
     * numYDivs, numColors, two 0 offsets, padding l/r/t/b, a 0 offset, xDivs, yDivs, then one colour hint per
     * region (row by row): the region's colour when it's one solid colour, 0 when fully transparent, 1 otherwise.
     * (As ccnc-rearcam's Art.)
     */
    static byte[] npTc(BufferedImage im, int[] xd, int[] yd, int[] pad) {
        int w = im.getWidth(), h = im.getHeight();
        int[] xs = bounds(xd, w), ys = bounds(yd, h);
        int nc = (xs.length - 1) * (ys.length - 1);
        ByteBuffer b = ByteBuffer.allocate(32 + 4 * (xd.length + yd.length + nc));
        b.put((byte) 0).put((byte) xd.length).put((byte) yd.length).put((byte) nc);
        b.putInt(0).putInt(0);
        for (int p : pad) b.putInt(p);
        b.putInt(0);
        for (int x : xd) b.putInt(x);
        for (int y : yd) b.putInt(y);
        for (int j = 0; j + 1 < ys.length; j++)
            for (int i = 0; i + 1 < xs.length; i++) b.putInt(region(im, xs[i], ys[j], xs[i + 1], ys[j + 1]));
        return b.array();
    }

    private static int[] bounds(int[] divs, int max) {
        List<Integer> l = new ArrayList<Integer>();
        l.add(0);
        for (int d : divs) if (d != l.get(l.size() - 1)) l.add(d);
        if (l.get(l.size() - 1) != max) l.add(max);
        int[] r = new int[l.size()];
        for (int i = 0; i < r.length; i++) r[i] = l.get(i);
        return r;
    }

    private static int region(BufferedImage im, int x0, int y0, int x1, int y1) {
        int first = im.getRGB(x0, y0);
        boolean transparent = true, same = true;
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++) {
                int p = im.getRGB(x, y);
                if ((p >>> 24) != 0) transparent = false;
                if (p != first) same = false;
            }
        if (transparent) return 0;
        return same ? first : 1;
    }

    /** PNG bytes with an npTc chunk put right after IHDR. */
    static byte[] withChunk(byte[] png, byte[] np) {
        int ihdrEnd = 8 + 8 + 13 + 4;
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        r.write(png, 0, ihdrEnd);
        ByteBuffer ch = ByteBuffer.allocate(12 + np.length);
        ch.putInt(np.length).put(new byte[]{'n', 'p', 'T', 'c'}).put(np);
        CRC32 crc = new CRC32();
        crc.update(ch.array(), 4, 4 + np.length);
        ch.putInt((int) crc.getValue());
        r.write(ch.array(), 0, ch.array().length);
        r.write(png, ihdrEnd, png.length - ihdrEnd);
        return r.toByteArray();
    }
}
