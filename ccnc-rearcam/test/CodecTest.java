package dev.ccnc.rearcam;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import javax.imageio.ImageIO;

/**
 * Host test: CodecTest <stock res dir> <dwebp-decoded dir> <tmp dir>. Every .webp is decoded by Vp8l and compared
 * pixel for pixel with dwebp's PNG (<dwebp dir>/<subdir>/<name>.png); every .png by Png and compared with ImageIO.
 * Each decoded image is encoded again (Vp8l.encode / Png.encode), decoded again (by dwebp via the caller's second
 * pass, and by our own decoder here) and compared.
 */
public final class CodecTest {
    public static void main(String[] a) throws Exception {
        if (a[0].equals("verify")) { verify(new File(a[1])); return; }
        File res = new File(a[0]), ref = new File(a[1]), tmp = new File(a[2]);
        tmp.mkdirs();
        int ok = 0, bad = 0;
        for (File d : res.listFiles()) {
            if (!d.isDirectory() || !d.getName().startsWith("drawable")) continue;
            for (File f : d.listFiles()) {
                String n = f.getName();
                byte[] b = Files.readAllBytes(f.toPath());
                Vp8l.Img im;
                BufferedImage r;
                try {
                    if (n.endsWith(".webp")) {
                        if (!Vp8l.isVp8l(b)) continue;
                        im = Vp8l.decode(b);
                        r = ImageIO.read(new File(ref, d.getName() + "/" + n.replace(".webp", ".png")));
                    } else if (n.endsWith(".png")) {
                        im = Png.decode(b);
                        r = ImageIO.read(f);
                    } else continue;
                } catch (Exception e) { System.out.println("FAIL decode " + d.getName() + "/" + n + ": " + e); bad++; continue; }
                String why = same(im, r);
                if (why == null) {
                    // round trip through our encoders and decoders
                    Vp8l.Img back = Vp8l.decode(Vp8l.encode(im.w, im.h, im.px));
                    Vp8l.Img back2 = Png.decode(Png.encode(im.w, im.h, im.px));
                    if (!java.util.Arrays.equals(back.px, im.px)) why = "vp8l round trip";
                    else if (!java.util.Arrays.equals(back2.px, im.px)) why = "png round trip";
                    else Files.write(new File(tmp, d.getName() + "__" + n.replaceAll("\\.(webp|png)$", "") + ".webp").toPath(), Vp8l.encode(im.w, im.h, im.px));
                }
                if (why == null) ok++; else { bad++; System.out.println("FAIL " + d.getName() + "/" + n + ": " + why); }
            }
        }
        System.out.println(ok + " ok, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }

    /** CodecTest verify <dir>: each <name>.webp (our encoder's) against dwebp's <name>.png next to it. */
    static void verify(File dir) throws Exception {
        int ok = 0, bad = 0;
        for (File f : dir.listFiles()) {
            if (!f.getName().endsWith(".webp")) continue;
            Vp8l.Img im = Vp8l.decode(Files.readAllBytes(f.toPath()));
            String why = same(im, ImageIO.read(new File(dir, f.getName().replace(".webp", ".png"))));
            if (why == null) ok++; else { bad++; System.out.println("FAIL " + f.getName() + ": " + why); }
        }
        System.out.println("libwebp reads our encoder: " + ok + " ok, " + bad + " failed");
        System.exit(bad == 0 && ok > 0 ? 0 : 1);
    }

    static String same(Vp8l.Img im, BufferedImage r) {
        if (r == null) return "no reference";
        if (r.getWidth() != im.w || r.getHeight() != im.h) return "size " + im.w + "x" + im.h + " vs " + r.getWidth() + "x" + r.getHeight();
        int diff = 0, first = -1;
        for (int y = 0; y < im.h; y++) for (int x = 0; x < im.w; x++) {
            int p = im.px[y * im.w + x], q = r.getRGB(x, y);
            if (r.getRaster().getNumBands() == 2) { // grey + alpha: ImageIO converts grey through a colour space
                int g = r.getRaster().getSample(x, y, 0), al = r.getRaster().getSample(x, y, 1);
                q = al << 24 | g << 16 | g << 8 | g;
            }
            if (p != q && !((p >>> 24) == 0 && (q >>> 24) == 0)) { if (first < 0) first = y * im.w + x; diff++; }
        }
        return diff == 0 ? null : diff + " pixels differ, first at " + first + String.format(" ours %08x ref %08x", im.px[first], r.getRGB(first % im.w, first / im.w));
    }
}
