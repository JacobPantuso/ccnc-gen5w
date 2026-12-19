package dev.ccnc.rearcam;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.imageio.ImageIO;

/** Host preview: Preview <out.png> <cell> <files...>: each image stock | repainted, on a dark and a light band. */
public final class Preview {
    public static void main(String[] a) throws Exception {
        int cell = Integer.parseInt(a[1]);
        int n = a.length - 2, cols = Math.max(1, 1800 / (2 * cell + 30));
        int rows = (n + cols - 1) / cols;
        BufferedImage o = new BufferedImage(cols * (2 * cell + 30), rows * (cell + 20), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = o.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        for (int i = 0; i < n; i++) {
            File f = new File(a[i + 2]);
            byte[] b = Files.readAllBytes(f.toPath());
            if (!Vp8l.isVp8l(b) && !Png.isPng(b)) continue;
            Vp8l.Img im = Vp8l.isVp8l(b) ? Vp8l.decode(b) : Png.decode(b);
            int[] rp = im.px.clone();
            boolean[] m = Paint.car(rp, im.w, im.h, 2000, f.getName().startsWith("cam_pdw_car") ? 0.42 : 0.20);
            if (m != null) Paint.repaint(rp, m, Paint.BLACK);
            int cx = (i % cols) * (2 * cell + 30), cy = (i / cols) * (cell + 20);
            g.setColor(new Color(0x0B1117)); g.fillRect(cx, cy, 2 * cell + 20, cell / 2);
            g.setColor(new Color(0xE8EAED)); g.fillRect(cx, cy + cell / 2, 2 * cell + 20, cell / 2);
            double s = Math.min((double) cell / im.w, (double) cell / im.h);
            int w = (int) (im.w * s), h = (int) (im.h * s);
            g.drawImage(img(im.w, im.h, im.px), cx, cy, w, h, null);
            g.drawImage(img(im.w, im.h, rp), cx + cell + 10, cy, w, h, null);
            g.setColor(Color.YELLOW); g.setFont(new Font("SansSerif", Font.PLAIN, 10));
            g.drawString(f.getName(), cx, cy + cell + 12);
        }
        ImageIO.write(o, "png", new File(a[0]));
    }

    static BufferedImage img(int w, int h, int[] px) {
        BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px, 0, w);
        return b;
    }
}
