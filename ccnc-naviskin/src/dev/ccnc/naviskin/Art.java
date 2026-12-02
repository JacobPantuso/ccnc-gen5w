package dev.ccnc.naviskin;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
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

import javax.imageio.ImageIO;

/**
 * Build-time generator (JDK, headless AWT) of the ccNC art for the stock navigation's Android-side screens:
 * {@code java dev.ccnc.naviskin.Art <outdir>} writes {@code <outdir>/<target>/<entry path>} PNGs and one
 * {@code <outdir>/<target>.list} per target ("group entry file" lines, read by {@link Skin} on the unit).
 *
 * The art is drawn from the ccNC palette (dev.ccnc.common.Palette / Popup, default dark theme), not copied from
 * any firmware, so it can live in the repository's build. Each image keeps the stock entry's pixel size and, for
 * a compiled 9-patch, the stock npTc stretch divs and padding (written below from the stock 250818 apks); only the
 * per-region colour hints are recomputed from our pixels. {@link Skin} refuses a group whose stock entries differ.
 *
 * Targets:
 *   popup  /system/app/HKMC_NaviPopupService.apk  (com.mnsoft.navipopupservice: route / question / loading popups)
 *   navi   /system/app/HKMC_Navi_ExSL.apk         (com.mnsoft.navi: start-up loading screen, searching spinner, OSD)
 * The map, its menus, search and lists are drawn by the native ExSL engine in GL and aren't touched.
 */
public final class Art {
    // ccNC palette (dark default): Palette.java and Popup.java
    static final int PANEL = 0xFA17212C, BORDER = 0x21FFFFFF, DIVIDER = 0x1FFFFFFF, SOFT = 0x26FFFFFF;
    static final int ACCENT = 0xFF00AAD2, ACCENT_DIM = 0x6600AAD2, TRACK = 0x26FFFFFF, WHITE = 0xFFFFFFFF;
    static final int[] BG = {0xFF0B1117, 0xFF101922, 0xFF15212C, 0xFF0A1016};
    static final int GLOW1 = 0x44304A5E, GLOW2 = 0x281E3A4C;
    static final int RADIUS = 24;

    private final File out;
    private final List<String[]> rows = new ArrayList<String[]>();

    private Art(File out) { this.out = out; }

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true");
        if (a.length != 1) { System.err.println("usage: Art <outdir>"); System.exit(2); }
        Art p = new Art(new File(a[0], "popup"));
        p.popup();
        p.list(new File(a[0], "popup.list"));
        Art n = new Art(new File(a[0], "navi"));
        n.navi();
        n.list(new File(a[0], "navi.list"));
    }

    // ---------------------------------------------------------------- HKMC_NaviPopupService.apk

    private void popup() throws IOException {
        // The popup frame: a three-piece stack (top / middle / bottom) or one body. ccNC: a 24 px rounded near-black
        // card with a 1 px light border, no grey bevel and no title band.
        nine("frame", "res/drawable/co_pop_b_bg.9.png", 450, 132, frame(450, 132, true, true, false),
                xy(225, 226), xy(66, 67), pad(2, 2, 2, 2));
        nine("frame", "res/drawable/popup_bg_03.9.png", 62, 62, frame(62, 62, true, true, false),
                xy(31, 32), xy(31, 32), pad(3, 3, 3, 3));
        nine("frame", "res/drawable/pop_bg_msg_top.9.png", 55, 55, frame(55, 55, true, false, false),
                xy(27, 28), xy(28, 29), pad(2, 2, 2, 2));
        nine("frame", "res/drawable/pop_bg_list_tit.9.png", 55, 55, frame(55, 55, true, false, true),
                xy(27, 28), xy(28, 29), pad(2, 2, 2, 2));
        nine("frame", "res/drawable/pop_bg_msg_mid.9.png", 55, 48, frame(55, 48, false, false, false),
                xy(26, 27), xy(24, 25), pad(0, 0, 0, 0));
        nine("frame", "res/drawable/pop_bg_list_mid_n.9.png", 55, 55, frame(55, 55, false, false, false),
                xy(29, 30), xy(29, 30), pad(2, 2, 0, 0));
        nine("frame", "res/drawable/pop_bg_list_bottom.9.png", 55, 55, frame(55, 55, false, true, false),
                xy(27, 28), xy(25, 26), pad(3, 2, 0, 2));
        nine("frame", "res/drawable/popup_list_line.9.png", 1, 1, fill(1, 1, DIVIDER),
                xy(0, 1), xy(0, 1), pad(0, 0, 0, 0));
        nine("frame", "res/drawable/co_bt_subtitle.9.png", 200, 75, fill(200, 75, 0x9917212C),
                xy(101, 102), xy(36, 37), pad(0, 0, 0, 1));

        // Buttons (dialog_button_selector: pressed and jog-selected use the "push" image): ccNC soft pill, accent
        // when pressed or selected.
        nine("buttons", "res/drawable/co_pop_btn_normal.9.png", 46, 47, pill(46, 47, SOFT, 0),
                xy(22, 23), xy(22, 23), pad(1, 1, 1, 1));
        nine("buttons", "res/drawable/co_pop_btn_push.9.png", 46, 47, pill(46, 47, ACCENT_DIM, ACCENT),
                xy(22, 23), xy(22, 23), pad(1, 1, 1, 1));

        // Question / info icons
        png("icons", "res/drawable/co_pop_icon_i.png", glyph(45, 'i'));
        png("icons", "res/drawable/co_pop_icon_q.png", glyph(45, '?'));
        png("icons", "res/drawable-mdpi/pop_icon_q.png", glyph(45, '?'));

        // Loading spinners: the generic one and the Hyundai / Kia ones (Genesis and eco keep theirs).
        spinner("spinner", "res/drawable-mdpi/popup_processing_%02d_69x69_w.png", 69, 16);
        spinner("spinner_hmc", "res/drawable-mdpi/new_hmc_popup_processing_%02d_69x69_w.png", 69, 16);
        spinner("spinner_kmc", "res/drawable-mdpi/new_kmc_popup_processing_%02d_69x69_w.png", 69, 16);
        spinner("spinner_search", "res/drawable/dm_etc_searani_%02d.png", 100, 16);
    }

    // ---------------------------------------------------------------- HKMC_Navi_ExSL.apk

    private void navi() throws IOException {
        // Start-up loading screen (res/raw, shown full screen while the engine loads) and the home-widget one.
        png("loading", "res/raw/loading_800x480.png", loading(800, 418));
        png("loading", "res/raw/loading_homewidget.png", loading(395, 395));
        // Searching spinner (searching_progressbar rotates frame 01; the rest are the frame animation).
        spinner("spinner_search", "res/drawable/dm_etc_searani_%02d.png", 100, 12);
        // OSD strip: its text is dark (#111111, in the binary layout), so it stays light: ccNC's light panel.
        png("osd", "res/drawable/osd_bg_01.png", osd(800, 62));
    }

    // ---------------------------------------------------------------- drawing

    private static BufferedImage image(int w, int h) { return new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); }

    private static Graphics2D g(BufferedImage im) {
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }

    private static Color c(int argb) { return new Color(argb, true); }

    private static BufferedImage fill(int w, int h, int argb) {
        BufferedImage im = image(w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) im.setRGB(x, y, argb);
        return im;
    }

    /**
     * One piece of the popup card. A side that isn't rounded continues past the image edge (so pieces stack
     * seamlessly) and gets no border there; {@code divider} adds a hairline under a title piece.
     */
    private static BufferedImage frame(int w, int h, boolean roundTop, boolean roundBottom, boolean divider) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        double r = RADIUS, ext = 2 * r + 4;
        double top = roundTop ? 0 : -ext, bottom = roundBottom ? h : h + ext;
        Shape card = new RoundRectangle2D.Double(0, top, w, bottom - top, 2 * r, 2 * r);
        g.setColor(c(PANEL));
        g.fill(card);
        g.setColor(c(BORDER));
        g.setStroke(new BasicStroke(1f));
        g.draw(new RoundRectangle2D.Double(0.5, top + 0.5, w - 1, bottom - top - 1, 2 * r - 1, 2 * r - 1));
        if (divider) {
            g.setColor(c(DIVIDER));
            g.fill(new Rectangle2D.Double(1, h - 1, w - 2, 1));
        }
        g.dispose();
        return im;
    }

    private static BufferedImage pill(int w, int h, int fill, int edge) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        double r = 20;
        g.setColor(c(fill));
        g.fill(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 2 * r, 2 * r));
        if (edge != 0) {
            g.setColor(c(edge));
            g.setStroke(new BasicStroke(1.5f));
            g.draw(new RoundRectangle2D.Double(1.75, 1.75, w - 3.5, h - 3.5, 2 * r - 1.5, 2 * r - 1.5));
        }
        g.dispose();
        return im;
    }

    /** ccNC line icon: a white ring with "i" or "?" in it. */
    private static BufferedImage glyph(int s, char ch) {
        BufferedImage im = image(s, s);
        Graphics2D g = g(im);
        double m = s / 2.0, r = s * 0.42, sw = s * 0.06;
        g.setColor(c(WHITE));
        g.setStroke(new BasicStroke((float) sw));
        g.draw(new Ellipse2D.Double(m - r, m - r, 2 * r, 2 * r));
        if (ch == 'i') {
            double bw = s * 0.1;
            g.fill(new Ellipse2D.Double(m - bw * 0.65, s * 0.25, bw * 1.3, bw * 1.3));
            g.fill(new RoundRectangle2D.Double(m - bw / 2, s * 0.43, bw, s * 0.32, bw, bw));
        } else {
            // A "?" built from an arc, a stem and a dot (no font: the same pixels on every build machine).
            g.setStroke(new BasicStroke((float) (s * 0.095), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            double hr = s * 0.13, cy = s * 0.38;
            Path2D q = new Path2D.Double();
            q.append(new Arc2D.Double(m - hr, cy - hr, 2 * hr, 2 * hr, 160, -235, Arc2D.OPEN), false);
            q.lineTo(m, s * 0.58);
            g.draw(q);
            double d = s * 0.11;
            g.fill(new Ellipse2D.Double(m - d / 2, s * 0.68, d, d));
        }
        g.dispose();
        return im;
    }

    /** ccNC loading spinner: an accent arc with a fading tail on a faint track, turning clockwise frame by frame. */
    private static BufferedImage spin(int s, int frame, int frames) {
        BufferedImage im = image(s, s);
        Graphics2D g = g(im);
        double m = s / 2.0, r = s * 0.36, sw = Math.max(3, s * 0.085);
        g.setStroke(new BasicStroke((float) sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(c(TRACK));
        g.draw(new Ellipse2D.Double(m - r, m - r, 2 * r, 2 * r));
        double head = 90 - 360.0 * frame / frames; // degrees, AWT counter-clockwise from 3 o'clock
        int steps = 24;
        double span = 120;
        for (int i = 0; i < steps; i++) { // tail: from transparent to full accent
            double a0 = head + span * (steps - i) / steps;
            int alpha = (int) Math.round(255 * Math.pow((i + 1) / (double) steps, 1.6));
            g.setColor(c((alpha << 24) | (ACCENT & 0xFFFFFF)));
            g.setStroke(new BasicStroke((float) sw, i == steps - 1 ? BasicStroke.CAP_ROUND : BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Double(m - r, m - r, 2 * r, 2 * r, a0, -span / steps - (i == steps - 1 ? 0 : 0.6), Arc2D.OPEN));
        }
        g.dispose();
        return im;
    }

    /** Opaque ccNC loading screen: the Home background (gradient, glows, shade) and the navigation mark. */
    private static BufferedImage loading(int w, int h) {
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = g(im);
        g.setPaint(new GradientPaint(0, 0, c(BG[1]), 0, h, c(BG[3])));
        g.fill(new Rectangle2D.Double(0, 0, w, h));
        float big = Math.max(w, h);
        g.setPaint(new RadialGradientPaint(w * 0.18f, h * 0.1f, big * 0.7f, new float[]{0f, 1f},
                new Color[]{c(GLOW1), c(GLOW1 & 0xFFFFFF)}));
        g.fill(new Rectangle2D.Double(0, 0, w, h));
        g.setPaint(new RadialGradientPaint(w * 0.9f, h * 0.35f, big * 0.55f, new float[]{0f, 1f},
                new Color[]{c(GLOW2), c(GLOW2 & 0xFFFFFF)}));
        g.fill(new Rectangle2D.Double(0, 0, w, h));
        double s = Math.min(w, h), m = w / 2.0, cy = h / 2.0, r = s * 0.17, sw = Math.max(3, s * 0.018);
        // ring: faint track with an accent arc (the same mark as the loading spinner, at rest)
        g.setStroke(new BasicStroke((float) sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(c(TRACK));
        g.draw(new Ellipse2D.Double(m - r, cy - r, 2 * r, 2 * r));
        g.setColor(c(ACCENT));
        g.draw(new Arc2D.Double(m - r, cy - r, 2 * r, 2 * r, 90, -110, Arc2D.OPEN));
        // navigation arrow (white, notched)
        double a = r * 0.62;
        Path2D p = new Path2D.Double();
        p.moveTo(m, cy - a);
        p.lineTo(m + a * 0.72, cy + a * 0.78);
        p.lineTo(m, cy + a * 0.38);
        p.lineTo(m - a * 0.72, cy + a * 0.78);
        p.closePath();
        g.setColor(c(WHITE));
        g.fill(p);
        g.dispose();
        return im;
    }

    private static BufferedImage osd(int w, int h) {
        BufferedImage im = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = g(im);
        g.setColor(c(0xFFF5F8FA));
        g.fill(new Rectangle2D.Double(0, 0, w, h));
        g.setColor(c(0xFFDCE3E8));
        g.fill(new Rectangle2D.Double(0, h - 1, w, 1));
        g.setColor(c(ACCENT));
        g.fill(new Rectangle2D.Double(0, 0, 6, h));
        g.dispose();
        return im;
    }

    // ---------------------------------------------------------------- output

    private void spinner(String group, String pattern, int size, int frames) throws IOException {
        for (int i = 1; i <= frames; i++) png(group, String.format(pattern, i), spin(size, i - 1, frames));
    }

    private void png(String group, String entry, BufferedImage im) throws IOException {
        write(group, entry, encode(im, null));
    }

    private void nine(String group, String entry, int w, int h, BufferedImage im, int[] xd, int[] yd, int[] pad) throws IOException {
        if (im.getWidth() != w || im.getHeight() != h) throw new IllegalStateException(entry + ": size");
        write(group, entry, encode(im, npTc(im, xd, yd, pad)));
    }

    private void write(String group, String entry, byte[] png) throws IOException {
        File f = new File(out, entry);
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        o.write(png);
        o.close();
        rows.add(new String[]{group, entry, out.getName() + "/" + entry});
    }

    private void list(File f) throws IOException {
        PrintWriter w = new PrintWriter(f, "UTF-8");
        w.println("# group entry file (generated by dev.ccnc.naviskin.Art; read by dev.ccnc.naviskin.Skin)");
        for (String[] r : rows) w.println(r[0] + " " + r[1] + " " + r[2]);
        w.close();
    }

    private static int[] xy(int a, int b) { return new int[]{a, b}; }
    private static int[] pad(int l, int r, int t, int b) { return new int[]{l, r, t, b}; }

    /**
     * Android's compiled 9-patch chunk (Res_png_9patch, serialised big-endian by aapt): wasDeserialized, numXDivs,
     * numYDivs, numColors, two 0 offsets, padding l/r/t/b, a 0 offset, xDivs, yDivs, then one colour hint per
     * region (row by row): the region's colour when it's one solid colour, 0 when fully transparent, 1 otherwise.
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

    /** PNG bytes from ImageIO, with an npTc chunk put right after IHDR when given. */
    static byte[] encode(BufferedImage im, byte[] np) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ImageIO.write(im, "png", o);
        byte[] png = o.toByteArray();
        if (np == null) return png;
        int ihdrEnd = 8 + 8 + 13 + 4;
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        r.write(png, 0, ihdrEnd);
        ByteBuffer ch = ByteBuffer.allocate(12 + np.length);
        ch.putInt(np.length).put(new byte[]{'n', 'p', 'T', 'c'}).put(np);
        CRC32 crc = new CRC32();
        crc.update(ch.array(), 4, 4 + np.length);
        ch.putInt((int) crc.getValue());
        r.write(ch.array());
        r.write(png, ihdrEnd, png.length - ihdrEnd);
        return r.toByteArray();
    }
}
