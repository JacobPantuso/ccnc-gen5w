package dev.ccnc.rearcam;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.List;
import java.util.zip.*;
import javax.imageio.ImageIO;

/** Host sheet: Compare <stock.apk> <out.apk> <sheet.png> <cell> <entry-regex>: stock | ours for each matching entry. */
public final class Compare {
    public static void main(String[] a) throws Exception {
        ZipFile s = new ZipFile(a[0]), o = new ZipFile(a[1]);
        int cell = Integer.parseInt(a[3]);
        List<String> names = new ArrayList<String>();
        for (Enumeration<? extends ZipEntry> en = o.entries(); en.hasMoreElements();) {
            String n = en.nextElement().getName();
            if (n.matches(a[4])) names.add(n);
        }
        Collections.sort(names);
        int cols = Math.max(1, 1800 / (2 * cell + 24)), rows = (names.size() + cols - 1) / cols;
        BufferedImage sheet = new BufferedImage(cols * (2 * cell + 24), rows * (cell + 18), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i);
            boolean night = n.contains("night");
            int cx = (i % cols) * (2 * cell + 24), cy = (i / cols) * (cell + 18);
            g.setColor(new Color(night ? 0x0B1117 : 0xC9CED3));
            g.fillRect(cx, cy, 2 * cell + 16, cell);
            for (int k = 0; k < 2; k++) {
                byte[] b = Skin.read((k == 0 ? s : o).getInputStream((k == 0 ? s : o).getEntry(n)));
                Vp8l.Img im = Vp8l.isVp8l(b) ? Vp8l.decode(b) : Png.isPng(b) ? Png.decode(b) : null;
                if (im == null) continue;
                BufferedImage bi = new BufferedImage(im.w, im.h, BufferedImage.TYPE_INT_ARGB);
                bi.setRGB(0, 0, im.w, im.h, im.px, 0, im.w);
                double sc = Math.min(Math.min((double) cell / im.w, (double) cell / im.h), 2.0);
                g.drawImage(bi, cx + k * (cell + 8), cy, (int) (im.w * sc), (int) (im.h * sc), null);
            }
            g.setColor(Color.YELLOW);
            g.setFont(new Font("SansSerif", Font.PLAIN, 10));
            String lab = n.substring(n.lastIndexOf('/') + 1) + (night ? " (night)" : "");
            g.drawString(lab.length() > 44 ? lab.substring(0, 44) : lab, cx, cy + cell + 12);
        }
        ImageIO.write(sheet, "png", new File(a[2]));
    }
}
