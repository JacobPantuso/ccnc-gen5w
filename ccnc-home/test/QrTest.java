package dev.ccnc.common;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileWriter;
import javax.imageio.ImageIO;

/** Writes a PNG per text (args: out dir, texts...) and a list file "<png>\t<text>" for qr-decode.swift to check. */
public final class QrTest {
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        FileWriter list = new FileWriter(new File(dir, "list.tsv"));
        for (int i = 1; i < a.length; i++) {
            Qr q = Qr.encode(a[i]);
            int s = 8, n = q.size + 8;
            BufferedImage img = new BufferedImage(n * s, n * s, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < n * s; y++)
                for (int x = 0; x < n * s; x++) {
                    int mx = x / s - 4, my = y / s - 4;
                    boolean d = mx >= 0 && my >= 0 && mx < q.size && my < q.size && q.dark(mx, my);
                    img.setRGB(x, y, d ? 0 : 0xFFFFFF);
                }
            File f = new File(dir, "qr" + i + ".png");
            ImageIO.write(img, "png", f);
            list.write(f.getPath() + "\t" + a[i] + "\n");
            System.out.println("version " + (q.size - 17) / 4 + " (" + a[i].length() + " chars)");
        }
        list.close();
        boolean threw = false;
        try { Qr.encode(new String(new char[214]).replace('\0', 'x')); } catch (IllegalArgumentException e) { threw = true; }
        if (!threw) throw new AssertionError("214 bytes should be too long");
    }
}
