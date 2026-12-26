package dev.ccnc.rearcam;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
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

/**
 * Build-time generator (JDK, headless AWT) of ccNC's art for the stock camera app's controls:
 * {@code java dev.ccnc.rearcam.Art <outdir>} writes {@code <outdir>/rearcam/<entry>} and {@code <outdir>/rearcam.list}
 * ("group entry file" lines, read by {@link Skin} on the unit).
 *
 * Everything is drawn here from the ccNC palette, not copied from any firmware, so it can live in the build. Each
 * image keeps the stock entry's pixel size, its kind (PNG or lossless WebP) and, for a compiled 9-patch, the stock
 * stretch divs and padding (the numbers below were read from the CEEV.CAN 250818 app); {@link Skin} leaves a whole
 * group stock when any of its stock entries differs.
 *
 * The stock app has a day set (res/drawable-nodpi: white controls, its text is dark) and a night set
 * (res/drawable-night-nodpi: near-black controls, light text). ccNC keeps that split: day entries get ccNC's light
 * card, night entries its dark slate card; both use the ccNC accent for pressed, selected and focused states.
 *
 * Older camera apps (Korean V039, US V015, Kia V016) have one dark set, all in res/drawable-nodpi, with other sizes:
 * {@link #older} draws those, in the night look, into rearcam/older/. Their group names end in {@link Skin#OLDER}, so
 * they only go into an app without a night set, and the day / night art only into one with it.
 *
 * Only controls and surfaces are drawn: the camera-view buttons' plate and selection glow, back, plus / minus, zoom,
 * the brightness bars, check boxes and radio buttons, and the camera settings screens' page, list, popup, bottom
 * buttons and slider. Warning art (sensor segments, cross-traffic, doors, SOS, error),
 * the car pictures and anything with text in it stay stock.
 */
public final class Art {
    static final int ACCENT = 0xFF00AAD2;

    /** One look: day (light) or night (dark). */
    static final class Look {
        final String dir;
        final int card, border, glyph, press, track, plate, plateBorder;
        Look(String dir, int card, int border, int glyph, int press, int track, int plate, int plateBorder) {
            this.dir = dir; this.card = card; this.border = border; this.glyph = glyph; this.press = press;
            this.track = track; this.plate = plate; this.plateBorder = plateBorder;
        }
    }

    static final Look DAY = new Look("res/drawable-nodpi/", 0xFFF5F7F9, 0xFFD2D9DF, 0xFF2B3742, 0xFFCCEEF6,
            0xFFD5DCE2, 0xD9F5F7F9, 0xFFD2D9DF);
    static final Look NIGHT = new Look("res/drawable-night-nodpi/", 0xFF1A2530, 0x38FFFFFF, 0xFFFFFFFF, 0xFF0B4A5B,
            0xFF2A3642, 0xCC17212C, 0x33FFFFFF);

    /** The older apps' one set: the night look in the day folder. */
    static final Look OLDER = new Look(DAY.dir, NIGHT.card, NIGHT.border, NIGHT.glyph, NIGHT.press, NIGHT.track,
            NIGHT.plate, NIGHT.plateBorder);

    /** "" or "older/": the folder under rearcam/ the images go to; the group names' ending. */
    private String sub = "", suffix = "";
    private final File out;
    private final List<String[]> rows = new ArrayList<String[]>();

    private Art(File out) { this.out = out; }

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true");
        if (a.length != 1) { System.err.println("usage: Art <outdir>"); System.exit(2); }
        Art p = new Art(new File(a[0], "rearcam"));
        for (Look l : new Look[]{DAY, NIGHT}) p.draw(l);
        p.sub = "older/";
        p.suffix = Skin.OLDER;
        p.older(OLDER);
        p.list(new File(a[0], "rearcam.list"));
    }

    private void draw(Look l) throws IOException {
        String d = l.dir;
        // Camera-view buttons (the column beside the camera image): the plate behind each icon (a 28x28 9-patch,
        // stretched to the button) and the glow behind the selected one.
        nine("view", d + "cam_bg_view_button.9.png", plate(28, 28, l), xy(14, 15), xy(14, 15));
        webp("view", d + "cam_btn_view_sel.webp", glow(87, 99));

        // Back (69x69): normal, pressed, disabled.
        png("back", d + "cam_btn_back_n.png", back(69, l, l.card, 255));
        png("back", d + "cam_btn_back_p.png", back(69, l, l.press, 255));
        png("back", d + "cam_btn_back_d.png", back(69, l, l.card, 90));
        // The wider back button of the rear-view-mirror camera screen (day set only in the stock app).
        if (l == DAY) {
            png("backwide", d + "cam_btn_back_drvm_n.png", back(141, 84, l, l.card, 255));
            png("backwide", d + "cam_btn_back_drvm_p.png", back(141, 84, l, l.press, 255));
        }

        // The round bottom-row button plate (36x36 9-patch: a circle that stretches into a pill).
        nine("round", d + "cam_btn_bg_bottom_nor.9.png", disc(36, l.card, l.border, 0), xy(17, 18), xy(17, 18));
        nine("round", d + "cam_btn_bg_bottom_push.9.png", disc(36, l.press, l.border, 0), xy(17, 18), xy(17, 18));
        nine("round", d + "cam_btn_bg_bottom_sel.9.png", disc(36, l.card, 0, ACCENT), xy(17, 18), xy(15, 19));
        nine("round", d + "cam_btn_bg_bottom_dis.9.png", fade(disc(36, l.card, l.border, 0), 110), xy(17, 18), xy(17, 18));

        // Plus / minus (120x72: a 58 px button in the middle), with and without the "ic" name.
        for (String s : new String[]{"plus", "minus"}) {
            boolean plus = s.equals("plus");
            for (String ic : new String[]{"", "_ic"}) {
                png("plusminus", d + "cam_btn_" + s + ic + "_nor.png", round(120, 72, 58, l, l.card, plus, 255));
                png("plusminus", d + "cam_btn_" + s + ic + "_push.png", round(120, 72, 58, l, l.press, plus, 255));
                png("plusminus", d + "cam_btn_" + s + ic + "_dis.png", round(120, 72, 58, l, l.card, plus, 90));
            }
        }

        // Zoom in / out (96x96): normal, pressed, focused (jog), disabled.
        for (String s : new String[]{"in", "out"}) {
            boolean plus = s.equals("in");
            png("zoom", d + "cam_btn_zoom_" + s + "_nor.png", square(96, l, l.card, 0, plus, 255));
            png("zoom", d + "cam_btn_zoom_" + s + "_push.png", square(96, l, l.press, 0, plus, 255));
            png("zoom", d + "cam_btn_zoom_" + s + "_focus.png", square(96, l, l.card, ACCENT, plus, 255));
            png("zoom", d + "cam_btn_zoom_" + s + "_dis.png", square(96, l, l.card, 0, plus, 90));
        }

        // Brightness / contrast bars (774x15 tracks; the five-step ones fill from the middle, x = 387).
        png("bars", d + "cam_etc_bar_5_bg.png", track(774, 15, 1, 772, l.track, -1, -1));
        png("bars", d + "cam_etc_bar_5_bar_plus.png", track(774, 15, 1, 772, l.track, 387, 772));
        png("bars", d + "cam_etc_bar_5_bar_minus.png", track(774, 15, 1, 772, l.track, 1, 386));
        png("bars", d + "cam_etc_bar_5_bg_new.png", segments(774, 15, l.track, -1, -1));
        png("bars", d + "cam_etc_bar_plus.png", segments(774, 15, l.track, 388, 770));
        png("bars", d + "cam_etc_bar_minus.png", segments(774, 15, l.track, 3, 386));
        webp("bars", d + "cam_etc_bar_5_bar_01.webp", fillBar(174, 9, 0, 174));
        webp("bars", d + "cam_etc_popup_bar_5_bg.webp", track(546, 15, 4, 541, l.track, -1, -1));
        webp("bars", d + "cam_etc_popup_bar_5_bar_01.webp", fillBar(270, 9, 1, 270));

        // Check boxes and radio buttons (60x60).
        for (String on : new String[]{"on", "off"}) {
            boolean v = on.equals("on");
            png("checks", d + "co_btn_check_" + on + "_nor.png", check(60, l, v, false, false, 255));
            png("checks", d + "co_btn_check_" + on + "_push.png", check(60, l, v, true, false, 255));
            png("checks", d + "co_btn_check_" + on + "_focus.png", check(60, l, v, false, true, 255));
            png("checks", d + "co_btn_check_" + on + "_disable.png", check(60, l, v, false, false, 100));
            png("checks", d + "co_btn_check_" + on + "_focus_disable.png", check(60, l, v, false, true, 100));
            png("checks", d + "co_btn_radio_" + on + "_nor.png", radio(60, l, v, false));
            png("checks", d + "co_btn_radio_" + on + "_push.png", radio(60, l, v, true));
        }

        settings(l);
    }

    /**
     * The older apps' set (sizes and 9-patch divs read from the Korean V039 app; US V015 and Kia V016 are the same but
     * for Kia's pressed list row). Their buttons are rectangles whose fixed corners are 15 to 17 px, so they become
     * rounded cards, not pills. The text on all of it is white, but black on the value bubble.
     */
    private void older(Look l) throws IOException {
        String d = l.dir;
        nine("view", d + "cam_bg_view_button.9.png", plate(28, 28, l), xy(14, 15), xy(14, 15));
        webp("view", d + "cam_btn_view_sel.webp", glow(87, 99));
        for (String s : new String[]{"n", "p", "d"})
            png("back", d + "cam_btn_back_" + s + ".png", back(69, l, s.equals("p") ? l.press : l.card, s.equals("d") ? 90 : 255));
        png("backwide", d + "cam_btn_back_drvm_n.png", back(141, 84, l, l.card, 255));
        png("backwide", d + "cam_btn_back_drvm_p.png", back(141, 84, l, l.press, 255));

        // Bottom-row buttons of the camera view (136x76) and of the settings screens (138x78).
        String r = d + "cam_btn_bg_bottom_", b = d + "co_btn_bg_bottom_";
        int[] rx = xy(17, 121), ry = xy(16, 60), bx = xy(17, 121), by = xy(17, 61);
        nine("round", r + "nor.9.png", box(136, 76, l.card, l.border, 0), rx, ry);
        nine("round", r + "push.9.png", box(136, 76, l.press, l.border, 0), rx, ry);
        nine("round", r + "sel.9.png", box(136, 76, l.card, 0, ACCENT), rx, ry);
        nine("round", r + "dis.9.png", fade(box(136, 76, l.card, l.border, 0), 110), rx, ry);
        nine("bottom", b + "nor.9.png", box(138, 78, l.card, l.border, 0), bx, by);
        nine("bottom", b + "push.9.png", box(138, 78, l.press, l.border, 0), bx, by);
        nine("bottom", b + "sel.9.png", box(138, 78, l.card, 0, ACCENT), bx, by);
        nine("bottom", b + "disable.9.png", fade(box(138, 78, l.card, l.border, 0), 110), bx, by);

        for (String s : new String[]{"plus", "minus"}) {
            boolean plus = s.equals("plus");
            for (String st : new String[]{"nor", "push", "dis"}) {
                int fill = st.equals("push") ? l.press : l.card, a = st.equals("dis") ? 90 : 255;
                png("plusminus", d + "cam_btn_" + s + "_" + st + ".png", square(69, l, fill, 0, plus, a));
                png("plusminus", d + "cam_btn_" + s + "_ic_" + st + ".png", round(120, 72, 58, l, fill, plus, a));
                png("setpm", d + "set_btn_" + s + "_" + st + ".png", round(120, 72, 58, l, fill, plus, a));
            }
        }
        for (String s : new String[]{"in", "out"}) {
            boolean plus = s.equals("in");
            png("zoom", d + "cam_btn_zoom_" + s + "_nor.png", square(96, l, l.card, 0, plus, 255));
            png("zoom", d + "cam_btn_zoom_" + s + "_push.png", square(96, l, l.press, 0, plus, 255));
            png("zoom", d + "cam_btn_zoom_" + s + "_focus.png", square(96, l, l.card, ACCENT, plus, 255));
            png("zoom", d + "cam_btn_zoom_" + s + "_dis.png", square(96, l, l.card, 0, plus, 90));
        }

        // Bars: the settings one is 364 wide with 174 px fills over it, the camera view's 540, filled from the middle.
        png("bars", d + "cam_etc_bar_5_bg.png", track(364, 15, 2, 361, l.track, -1, -1));
        png("bars", d + "cam_etc_bar_5_bar_plus.png", track(540, 15, 1, 538, l.track, 270, 538));
        png("bars", d + "cam_etc_bar_5_bar_minus.png", track(540, 15, 1, 538, l.track, 1, 269));
        png("bars", d + "cam_etc_bar_5_bg_new.png", segments(774, 15, l.track, -1, -1));
        png("bars", d + "cam_etc_bar_plus.png", segments(774, 15, l.track, 388, 770));
        png("bars", d + "cam_etc_bar_minus.png", segments(774, 15, l.track, 3, 386));
        webp("bars", d + "cam_etc_bar_5_bar_01.webp", fillBar(174, 9, 0, 174));
        webp("bars", d + "cam_etc_popup_bar_5_bg.webp", track(546, 15, 4, 541, l.track, -1, -1));
        webp("bars", d + "cam_etc_popup_bar_5_bar_01.webp", fillBar(270, 9, 1, 270));

        for (String on : new String[]{"on", "off"}) {
            boolean v = on.equals("on");
            png("checks", d + "co_btn_check_" + on + "_nor.png", check(60, l, v, false, false, 255));
            png("checks", d + "co_btn_check_" + on + "_push.png", check(60, l, v, true, false, 255));
            png("checks", d + "co_btn_check_" + on + "_focus.png", check(60, l, v, false, true, 255));
            png("checks", d + "co_btn_check_" + on + "_disable.png", check(60, l, v, false, false, 100));
            png("checks", d + "co_btn_check_" + on + "_focus_disable.png", check(60, l, v, false, true, 100));
            png("checks", d + "co_btn_radio_" + on + "_nor.png", radio(60, l, v, false));
            png("checks", d + "co_btn_radio_" + on + "_push.png", radio(60, l, v, true));
        }

        // Page, title bar and popup title: the stock bars are see-through with a line at the bottom; so are these.
        int line = 0xFF26313C;
        png("screen", d + "co_bg.png", nightPage(1280, 720));
        nine("screen", d + "co_bg_title_bar.9.png", underline(90, 90, line, 0, 1), xy(44, 45), xy(45, 46));
        nine("lines", d + "co_bg_list_line.9.png", hLine(60, 2, line), xy(30, 31), xy(1, 2));
        png("lines", d + "co_bg_list_tabline.png", vLine(2, 540, line));
        nine("popup", d + "co_bg_popup.9.png", card(120, 120, 9, l.card, l.border, true), xy(9, 111), xy(9, 111));
        nine("popup", d + "co_bg_popup_title.9.png", underline(90, 90, line, 1, 2), xy(2, 88), xy(45, 46));

        // The list, with the pressed row's two known layouts: whichever fits goes in.
        int[][] push = {xy(85, 91), xy(69, 80)};
        for (int k = 0; k < push.length; k++) {
            String g = "list" + Skin.OR + (k + 1);
            nine(g, d + "co_btn_bg_list_sel.9.png", listRow(375, 108, l, 0), xy(5, 370), xy(36, 37));
            nine(g, d + "co_btn_bg_list_focus.9.png", listRow(375, 108, l, 1), xy(5, 370), xy(36, 37));
            nine(g, d + "co_btn_bg_list_push.9.png", k == 0 ? "" : "kia/", listRow(375, 108, l, 0xFF1F2B37), xy(5, 370), push[k]);
        }

        // Slider: the thumb is a 75x39 box here, and the bubble's text is black, so the bubble stays light.
        png("slider", d + "cam_btn_vol_box_nor.png", thumb(81, 39, l));
        png("slider", d + "cam_btn_vol_bubble_01.png", bubble(81, 48, 0xFF8FDDF0, 38));
        png("slider", d + "cam_ic_pointer.png", pointer(30, 12, 0xFFA9B6C2));
    }

    /**
     * The camera settings screens (Setup > camera, the surround-view and split-screen brightness popups): the page
     * background and title bar, the list's dividers and row states, the popup card and its title strip, the bottom
     * button plates, the slider's thumb, value bubble and centre mark, and the settings plus / minus. The stock text
     * colours stay: grey-teal #62797f by day and light grey #b6c1c8 at night (lists, the value on the slider's knob,
     * the bubble), white when a row is selected and on the popup title, cyan when a row is active. So the page, list,
     * popup card, bottom plates and knob keep their stock lightness (light by day, dark at night); the popup title
     * strip and the value bubble are slate in both, which reads with white and with light grey text.
     */
    private void settings(Look l) throws IOException {
        String d = l.dir;
        boolean day = l == DAY;
        int bar = day ? 0xFFF5F7F9 : 0xFF101922;        // title bar
        int line = day ? 0xFFD2D9DF : 0xFF26313C;       // dividers
        int rowPress = day ? 0xFFE1E7EC : 0xFF1F2B37;   // a pressed list row
        int title = day ? 0xFF2B3742 : 0xFF223142;      // the popup's title strip (stock text on it is white)

        // Page: ccNC's day grey, or its night gradient with the soft top-left glow.
        png("screen", d + "co_bg.png", day ? solid(1920, 720, 0xFFF0F0F0) : nightPage(1920, 720));
        nine("screen", d + "co_bg_title_bar.9.png", solid(18, 18, bar), xy(9, 10), xy(9, 10));

        // Dividers: the list line (row 0 of 294x2, ends fading) and the vertical tab line (column 1 of 2x540).
        nine("lines", d + "co_bg_list_line.9.png", hLine(294, 2, line), xy(2, 292), xy(1, 2));
        png("lines", d + "co_bg_list_tabline.png", vLine(2, 540, line));

        // List rows (375x108; only x 5..370 and row 36 stretch): selected / active, pressed, focused.
        nine("list", d + "co_btn_bg_list_sel.9.png", listRow(375, 108, l, 0), xy(5, 370), xy(36, 37));
        nine("list", d + "co_btn_bg_list_push.9.png", listRow(375, 108, l, rowPress), xy(5, 370), xy(36, 37));
        nine("list", d + "co_btn_bg_list_focus.9.png", listRow(375, 108, l, 1), xy(5, 370), xy(36, 37));

        // Popup card (33x33, corners in the fixed 16 px) and its title strip (90x90, fixed 45 px).
        nine("popup", d + "co_bg_popup.9.png", card(33, 33, 14, l.card, l.border, true), xy(16, 17), xy(16, 17));
        nine("popup", d + "co_bg_popup_title.9.png", card(90, 90, 14, title, 0, false), xy(45, 46), xy(45, 46));

        // Bottom button plates (78x78, a circle that stretches into a pill), as the camera view's round buttons.
        nine("bottom", d + "co_btn_bg_bottom_nor.9.png", disc(78, l.card, l.border, 0), xy(38, 39), xy(38, 39));
        nine("bottom", d + "co_btn_bg_bottom_push.9.png", disc(78, l.press, l.border, 0), xy(38, 39), xy(38, 39));
        nine("bottom", d + "co_btn_bg_bottom_sel.9.png", disc(78, l.card, 0, ACCENT), xy(38, 39), xy(38, 39));
        nine("bottom", d + "co_btn_bg_bottom_disable.9.png", fade(disc(78, l.card, l.border, 0), 110),
                xy(38, 39), xy(38, 39));

        // Slider: the thumb (a 64 px knob in 81x81, the value is drawn on it), the value bubble and the centre mark.
        png("slider", d + "cam_btn_vol_box_nor.png", knob(81, 64, l));
        png("slider", d + "cam_btn_vol_bubble_01.png", bubble(81, 51, day ? 0xFF2B3742 : 0xFF2A3A4B));
        png("slider", d + "cam_ic_pointer.png", pointer(30, 12, day ? 0xFF7A8691 : 0xFFA9B6C2));

        // The settings plus / minus (120x72). The stock app has only a day set, shown at night too, so these are
        // a slate button with a white glyph (as the stock navy ones) that sits well on both pages.
        if (day) {
            Look slate = new Look(d, 0, 0x33FFFFFF, 0xFFFFFFFF, 0, 0, 0, 0);
            for (String s : new String[]{"plus", "minus"}) {
                boolean plus = s.equals("plus");
                png("setpm", d + "set_btn_" + s + "_nor.png", round(120, 72, 58, slate, 0xFF2B3742, plus, 255));
                png("setpm", d + "set_btn_" + s + "_push.png", round(120, 72, 58, slate, 0xFF0090B3, plus, 255));
                png("setpm", d + "set_btn_" + s + "_dis.png", round(120, 72, 58, slate, 0xFF2B3742, plus, 90));
            }
        }
    }

    // ---------------------------------------------------------------- drawing

    private static BufferedImage image(int w, int h) { return new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); }

    private static Graphics2D g(BufferedImage im) {
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }

    private static Color c(int argb) { return new Color(argb, true); }

    private static int alpha(int argb, int a) { return ((((argb >>> 24) * a) / 255) << 24) | (argb & 0xFFFFFF); }

    /** The view buttons' plate: a translucent ccNC card, corners inside the 9-patch's fixed 14 px. */
    private static BufferedImage plate(int w, int h, Look l) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        double r = 12;
        g.setColor(c(l.plate));
        g.fill(new RoundRectangle2D.Double(0, 0, w, h, 2 * r, 2 * r));
        g.setColor(c(l.plateBorder));
        g.setStroke(new BasicStroke(1f));
        g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 2 * r - 1, 2 * r - 1));
        g.dispose();
        return im;
    }

    /** The selected view's glow: a soft accent oval with a firmer core (the same on day and night). */
    private static BufferedImage glow(int w, int h) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        float cx = w / 2f, cy = h / 2f, r = Math.min(w, h) * 0.48f;
        g.translate(cx, cy);
        g.scale(1.0, (double) h / w);
        g.setPaint(new RadialGradientPaint(0, 0, r, new float[]{0f, 0.45f, 1f},
                new Color[]{c(alpha(ACCENT, 200)), c(alpha(ACCENT, 120)), c(ACCENT & 0xFFFFFF)}));
        g.fill(new Ellipse2D.Double(-r, -r, 2 * r, 2 * r));
        g.dispose();
        return im;
    }

    /** A rounded-square button with ccNC's back arrow (a hooked arrow pointing left). */
    private static BufferedImage back(int s, Look l, int fill, int glyphAlpha) { return back(s, s, l, fill, glyphAlpha); }

    private static BufferedImage back(int w, int h, Look l, int fill, int glyphAlpha) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        double r = 16;
        g.setColor(c(fill));
        g.fill(new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 2 * r, 2 * r));
        g.setColor(c(l.border));
        g.setStroke(new BasicStroke(1f));
        g.draw(new RoundRectangle2D.Double(1.5, 1.5, w - 3, h - 3, 2 * r - 1, 2 * r - 1));
        g.setColor(c(alpha(l.glyph, glyphAlpha)));
        g.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double k = Math.min(w, h) / 69.0;   // the arrow is drawn in a 69 px square, scaled and centred
        g.translate((w - 69 * k) / 2.0, (h - 69 * k) / 2.0);
        Path2D p = new Path2D.Double();
        p.moveTo(23 * k, 28 * k);
        p.lineTo(40 * k, 28 * k);
        p.curveTo(52 * k, 28 * k, 52 * k, 46 * k, 40 * k, 46 * k);
        p.lineTo(28 * k, 46 * k);
        g.draw(p);
        Path2D head = new Path2D.Double();
        head.moveTo(30 * k, 21 * k);
        head.lineTo(23 * k, 28 * k);
        head.lineTo(30 * k, 35 * k);
        g.draw(head);
        g.dispose();
        return im;
    }

    /** A circle filling the image (for a 9-patch: stretched, it becomes a pill). {@code ring}: an accent ring. */
    private static BufferedImage disc(int s, int fill, int border, int ring) {
        BufferedImage im = image(s, s);
        Graphics2D g = g(im);
        g.setColor(c(fill));
        g.fill(new Ellipse2D.Double(0.5, 0.5, s - 1, s - 1));
        if (border != 0) {
            g.setColor(c(border));
            g.setStroke(new BasicStroke(1f));
            g.draw(new Ellipse2D.Double(1, 1, s - 2, s - 2));
        }
        if (ring != 0) {
            g.setColor(c(ring));
            g.setStroke(new BasicStroke(2.5f));
            g.draw(new Ellipse2D.Double(1.75, 1.75, s - 3.5, s - 3.5));
        }
        g.dispose();
        return im;
    }

    private static BufferedImage fade(BufferedImage im, int a) {
        for (int y = 0; y < im.getHeight(); y++)
            for (int x = 0; x < im.getWidth(); x++) im.setRGB(x, y, alpha(im.getRGB(x, y), a));
        return im;
    }

    private static void plusMinus(Graphics2D g, double cx, double cy, double len, double sw, boolean plus, int color) {
        g.setColor(c(color));
        g.setStroke(new BasicStroke((float) sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(cx - len / 2, cy, cx + len / 2, cy));
        if (plus) g.draw(new Line2D.Double(cx, cy - len / 2, cx, cy + len / 2));
    }

    /** A {@code d} px round button with + or − in the middle of a w x h image. */
    private static BufferedImage round(int w, int h, int d, Look l, int fill, boolean plus, int glyphAlpha) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        double x = (w - d) / 2.0, y = (h - d) / 2.0;
        g.setColor(c(fill));
        g.fill(new Ellipse2D.Double(x, y, d, d));
        g.setColor(c(l.border));
        g.setStroke(new BasicStroke(1f));
        g.draw(new Ellipse2D.Double(x + 0.5, y + 0.5, d - 1, d - 1));
        plusMinus(g, w / 2.0, h / 2.0, d * 0.36, 4, plus, alpha(l.glyph, glyphAlpha));
        g.dispose();
        return im;
    }

    /** A rounded-square button with + or −; {@code ring}: the accent focus border. */
    private static BufferedImage square(int s, Look l, int fill, int ring, boolean plus, int glyphAlpha) {
        BufferedImage im = image(s, s);
        Graphics2D g = g(im);
        double r = 20;
        g.setColor(c(fill));
        g.fill(new RoundRectangle2D.Double(2, 2, s - 4, s - 4, 2 * r, 2 * r));
        if (ring != 0) {
            g.setColor(c(ring));
            g.setStroke(new BasicStroke(3f));
            g.draw(new RoundRectangle2D.Double(3.5, 3.5, s - 7, s - 7, 2 * r - 3, 2 * r - 3));
        } else {
            g.setColor(c(l.border));
            g.setStroke(new BasicStroke(1f));
            g.draw(new RoundRectangle2D.Double(2.5, 2.5, s - 5, s - 5, 2 * r - 1, 2 * r - 1));
        }
        plusMinus(g, s / 2.0, s / 2.0, s * 0.3, 5, plus, alpha(l.glyph, glyphAlpha));
        g.dispose();
        return im;
    }

    /** A rounded track on rows 3..11 from x0 to x1, filled with the accent from f0 to f1 (none when f0 < 0). */
    private static BufferedImage track(int w, int h, int x0, int x1, int color, int f0, int f1) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        Shape2 t = new Shape2(x0, 3, x1 + 1 - x0, 9);
        g.setColor(c(color));
        g.fill(t.rr());
        if (f0 >= 0) {
            g.setClip(new Rectangle2D.Double(f0, 0, f1 + 1 - f0, h));
            g.setColor(c(ACCENT));
            g.fill(t.rr());
        }
        g.dispose();
        return im;
    }

    /** The segmented track: 9 px squares every 11 px from x = 3, rows 3..11; segments from f0 to f1 in the accent. */
    private static BufferedImage segments(int w, int h, int color, int f0, int f1) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        for (int x = 3; x + 9 <= w - 3; x += 11) {
            boolean lit = f0 >= 0 && x + 4 >= f0 && x + 4 <= f1;
            g.setColor(c(lit ? ACCENT : color));
            g.fill(new RoundRectangle2D.Double(x, 3, 9, 9, 4, 4));
        }
        g.dispose();
        return im;
    }

    /** A full-height accent fill (the stock pieces are opaque from x0 to x1). */
    private static BufferedImage fillBar(int w, int h, int x0, int x1) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        g.setColor(c(ACCENT));
        g.fill(new Rectangle2D.Double(x0, 0, x1 - x0, h));
        g.dispose();
        return im;
    }

    private static final class Shape2 {
        final double x, y, w, h;
        Shape2(double x, double y, double w, double h) { this.x = x; this.y = y; this.w = w; this.h = h; }
        RoundRectangle2D rr() { return new RoundRectangle2D.Double(x, y, w, h, h, h); }
    }

    /** ccNC check box: accent box with a white tick when on; a card with a border when off. */
    private static BufferedImage check(int s, Look l, boolean on, boolean push, boolean focus, int a) {
        BufferedImage im = image(s, s);
        Graphics2D g = g(im);
        double b = 36, x = (s - b) / 2.0, r = 9;
        if (focus) {
            g.setColor(c(alpha(ACCENT, 110)));
            g.setStroke(new BasicStroke(3f));
            g.draw(new RoundRectangle2D.Double(x - 4.5, x - 4.5, b + 9, b + 9, 2 * r + 9, 2 * r + 9));
        }
        if (on) {
            g.setColor(c(alpha(push ? 0xFF0090B3 : ACCENT, a)));
            g.fill(new RoundRectangle2D.Double(x, x, b, b, 2 * r, 2 * r));
            g.setColor(c(alpha(0xFFFFFFFF, a)));
            g.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D t = new Path2D.Double();
            t.moveTo(x + b * 0.24, x + b * 0.52);
            t.lineTo(x + b * 0.43, x + b * 0.70);
            t.lineTo(x + b * 0.77, x + b * 0.32);
            g.draw(t);
        } else {
            g.setColor(c(alpha(push ? l.press : l.card, a)));
            g.fill(new RoundRectangle2D.Double(x, x, b, b, 2 * r, 2 * r));
            g.setColor(c(alpha(l.border == 0x38FFFFFF ? 0x66FFFFFF : 0xFFAEB8C1, a)));
            g.setStroke(new BasicStroke(2f));
            g.draw(new RoundRectangle2D.Double(x + 1, x + 1, b - 2, b - 2, 2 * r - 2, 2 * r - 2));
        }
        g.dispose();
        return im;
    }

    /** ccNC radio button: an accent ring with a dot when on, a plain ring when off. */
    private static BufferedImage radio(int s, Look l, boolean on, boolean push) {
        BufferedImage im = image(s, s);
        Graphics2D g = g(im);
        double d = 34, x = (s - d) / 2.0;
        g.setColor(c(push ? l.press : l.card));
        g.fill(new Ellipse2D.Double(x, x, d, d));
        g.setColor(c(on ? ACCENT : (l != DAY ? 0x66FFFFFF : 0xFFAEB8C1)));
        g.setStroke(new BasicStroke(on ? 3f : 2f));
        g.draw(new Ellipse2D.Double(x + 1.5, x + 1.5, d - 3, d - 3));
        if (on) {
            double dd = 15;
            g.setColor(c(ACCENT));
            g.fill(new Ellipse2D.Double((s - dd) / 2.0, (s - dd) / 2.0, dd, dd));
        }
        g.dispose();
        return im;
    }

    private static BufferedImage solid(int w, int h, int color) {
        BufferedImage im = image(w, h);
        Graphics2D g = im.createGraphics();
        g.setColor(c(color));
        g.fillRect(0, 0, w, h);
        g.dispose();
        return im;
    }

    /** ccNC's night background: the four-stop diagonal gradient with a soft glow top left (Palette.BG, GLOW1). */
    private static BufferedImage nightPage(int w, int h) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        g.setPaint(new LinearGradientPaint(0, 0, w, h, new float[]{0f, 0.35f, 0.7f, 1f},
                new Color[]{c(0xFF0B1117), c(0xFF101922), c(0xFF15212C), c(0xFF0A1016)}));
        g.fillRect(0, 0, w, h);
        float r = 900;
        g.setPaint(new RadialGradientPaint(0, 0, r, new float[]{0f, 1f}, new Color[]{c(0x44304A5E), c(0x00304A5E)}));
        g.fill(new Ellipse2D.Double(-r, -r, 2 * r, 2 * r));
        g.dispose();
        return im;
    }

    /** A 1 px line on row 0 that fades out over the last 2 px at each end (as the stock one); row 1 empty. */
    private static BufferedImage hLine(int w, int h, int color) {
        BufferedImage im = image(w, h);
        for (int x = 0; x < w; x++) {
            int e = Math.min(x, w - 1 - x);
            im.setRGB(x, 0, e >= 2 ? color : alpha(color, 40 + 70 * e));
        }
        return im;
    }

    /** A 1 px line in column 1 (column 0 empty), as the stock tab line. */
    private static BufferedImage vLine(int w, int h, int color) {
        BufferedImage im = image(w, h);
        for (int y = 0; y < h; y++) im.setRGB(1, y, color);
        return im;
    }

    /**
     * A list row: {@code kind} 0 is selected / active (a faint accent wash with an accent bar on the left, so the
     * stock grey, white or cyan text all read on it), 1 is focused (an accent outline), anything else a pressed
     * row of that colour. The bar sits in the fixed left 5 px, the outline's corners in the fixed ends.
     */
    private static BufferedImage listRow(int w, int h, Look l, int kind) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        if (kind == 0) {
            g.setColor(c(alpha(ACCENT, l == DAY ? 0x22 : 0x2E)));
            g.fillRect(0, 0, w, h);
            g.setColor(c(ACCENT));
            g.fill(new RoundRectangle2D.Double(0, 12, 5, h - 24, 4, 4));
        } else if (kind == 1) {
            g.setColor(c(ACCENT));
            g.setStroke(new BasicStroke(3f));
            g.draw(new RoundRectangle2D.Double(1.5, 1.5, w - 3, h - 3, 6, 6));
        } else {
            g.setColor(c(kind));
            g.fillRect(0, 0, w, h);
        }
        g.dispose();
        return im;
    }

    /** A card: rounded top corners ({@code r}), and bottom ones too when {@code all}; a 1 px border when given. */
    private static BufferedImage card(int w, int h, double r, int fill, int border, boolean all) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        Path2D p = new Path2D.Double();
        double rb = all ? r : 0;
        p.moveTo(0, r);
        p.quadTo(0, 0, r, 0);
        p.lineTo(w - r, 0);
        p.quadTo(w, 0, w, r);
        p.lineTo(w, h - rb);
        p.quadTo(w, h, w - rb, h);
        p.lineTo(rb, h);
        p.quadTo(0, h, 0, h - rb);
        p.closePath();
        g.setColor(c(fill));
        g.fill(all ? new RoundRectangle2D.Double(0, 0, w, h, 2 * r, 2 * r) : p);
        if (border != 0) {
            g.setColor(c(border));
            g.setStroke(new BasicStroke(1f));
            g.draw(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 2 * r - 1, 2 * r - 1));
        }
        g.dispose();
        return im;
    }

    /** The slider knob: a {@code d} px disc (white by day, the dark card at night, as stock) with an accent ring. */
    private static BufferedImage knob(int s, int d, Look l) {
        BufferedImage im = image(s, s);
        Graphics2D g = g(im);
        double x = (s - d) / 2.0;
        g.setColor(c(0x33000000));
        g.fill(new Ellipse2D.Double(x, x + 2, d, d));
        g.setColor(c(l == DAY ? 0xFFFFFFFF : l.card));
        g.fill(new Ellipse2D.Double(x, x, d, d));
        g.setColor(c(ACCENT));
        g.setStroke(new BasicStroke(5f));
        g.draw(new Ellipse2D.Double(x + 2.5, x + 2.5, d - 5, d - 5));
        g.dispose();
        return im;
    }

    /** A rounded card for a rectangular 9-patch (its corners fit the fixed 15 px). {@code ring}: an accent outline. */
    private static BufferedImage box(int w, int h, int fill, int border, int ring) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        double r = 14;
        g.setColor(c(fill));
        g.fill(new RoundRectangle2D.Double(0.5, 0.5, w - 1, h - 1, 2 * r, 2 * r));
        double sw = ring != 0 ? 2.5 : 1;
        if (ring != 0 || border != 0) {
            g.setColor(c(ring != 0 ? ring : border));
            g.setStroke(new BasicStroke((float) sw));
            g.draw(new RoundRectangle2D.Double(0.5 + sw / 2, 0.5 + sw / 2, w - 1 - sw, h - 1 - sw, 2 * r - sw, 2 * r - sw));
        }
        g.dispose();
        return im;
    }

    /** See-through with a line over the last {@code t} rows, {@code in} px short of each side. */
    private static BufferedImage underline(int w, int h, int color, int in, int t) {
        BufferedImage im = image(w, h);
        for (int y = h - t; y < h; y++) for (int x = in; x < w - in; x++) im.setRGB(x, y, color);
        return im;
    }

    /** The older slider's thumb: a dark pill (x 3..77, as stock) with an accent ring; the value is drawn on it. */
    private static BufferedImage thumb(int w, int h, Look l) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        g.setColor(c(l.card));
        g.fill(new RoundRectangle2D.Double(3, 0.5, w - 6, h - 1, h - 1, h - 1));
        g.setColor(c(ACCENT));
        g.setStroke(new BasicStroke(3f));
        g.draw(new RoundRectangle2D.Double(4.5, 2, w - 9, h - 4, h - 4, h - 4));
        g.dispose();
        return im;
    }

    /** The value bubble: a slate pill (rows 1..41, where the stock text sits) with a tail pointing down. */
    private static BufferedImage bubble(int w, int h, int fill) { return bubble(w, h, fill, 40); }

    private static BufferedImage bubble(int w, int h, int fill, int body) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        g.setColor(c(fill));
        g.fill(new RoundRectangle2D.Double(3, 1, w - 6, body, body, body));
        Path2D t = new Path2D.Double();
        t.moveTo(w / 2.0 - 8, body);
        t.lineTo(w / 2.0, body + 8);
        t.lineTo(w / 2.0 + 8, body);
        t.closePath();
        g.fill(t);
        g.dispose();
        return im;
    }

    /** The slider's centre mark: a small rounded triangle pointing up (rows 5..10, x 10..20, as stock). */
    private static BufferedImage pointer(int w, int h, int color) {
        BufferedImage im = image(w, h);
        Graphics2D g = g(im);
        g.setColor(c(color));
        g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Path2D t = new Path2D.Double();
        t.moveTo(w / 2.0, 5);
        t.lineTo(w / 2.0 + 5, 10.5);
        t.lineTo(w / 2.0 - 5, 10.5);
        t.closePath();
        g.fill(t);
        g.draw(t);
        g.dispose();
        return im;
    }

    // ---------------------------------------------------------------- output

    private static int[] pixels(BufferedImage im) {
        return im.getRGB(0, 0, im.getWidth(), im.getHeight(), null, 0, im.getWidth());
    }

    private void png(String group, String entry, BufferedImage im) throws IOException {
        write(group, entry, Png.encode(im.getWidth(), im.getHeight(), pixels(im)));
    }

    private void webp(String group, String entry, BufferedImage im) throws IOException {
        write(group, entry, Vp8l.encode(im.getWidth(), im.getHeight(), pixels(im)));
    }

    /** A compiled 9-patch: our pixels with the stock stretch divs, no padding (as stock), colour hints from ours. */
    private void nine(String group, String entry, BufferedImage im, int[] xd, int[] yd) throws IOException {
        nine(group, entry, "", im, xd, yd);
    }

    private void nine(String group, String entry, String in, BufferedImage im, int[] xd, int[] yd) throws IOException {
        byte[] png = Png.encode(im.getWidth(), im.getHeight(), pixels(im));
        write(group, entry, in, withChunk(png, npTc(im, xd, yd, new int[]{0, 0, 0, 0})));
    }

    private void write(String group, String entry, byte[] data) throws IOException { write(group, entry, "", data); }

    /** {@code in}: a folder of its own, for a second version of an entry. */
    private void write(String group, String entry, String in, byte[] data) throws IOException {
        String path = sub + in + entry;
        File f = new File(out, path);
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        o.write(data);
        o.close();
        rows.add(new String[]{group + suffix, entry, out.getName() + "/" + path});
    }

    private void list(File f) throws IOException {
        PrintWriter w = new PrintWriter(f, "UTF-8");
        w.println("# group entry file (generated by dev.ccnc.rearcam.Art; read by dev.ccnc.rearcam.Skin)");
        for (String[] r : rows) w.println(r[0] + " " + r[1] + " " + r[2]);
        w.close();
    }

    private static int[] xy(int a, int b) { return new int[]{a, b}; }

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
