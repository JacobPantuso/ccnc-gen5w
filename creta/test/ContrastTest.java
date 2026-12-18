import dev.ccnc.common.Palette;

/** Exercise the drawing code's cached foreground through successive day/night accent changes. */
public final class ContrastTest {
    private static double channel(int c) {
        double x = (c & 255) / 255.;
        return x <= .04045 ? x / 12.92 : Math.pow((x + .055) / 1.055, 2.4);
    }

    public static void main(String[] args) {
        int count = 0;
        for (int rgb = 0; rgb <= 0xffffff; rgb += 257) {
            Palette.ACCENT = 0xff000000 | rgb;
            double y = .2126 * channel(rgb >> 16) + .7152 * channel(rgb >> 8) + .0722 * channel(rgb);
            int ink = Palette.onAccent();
            double ratio = ink == 0xffffffff ? 1.05 / (y + .05) : (y + .05) / .05;
            if (ratio < 4.5 || ink != Palette.onAccent()) throw new AssertionError(Integer.toHexString(rgb));
            count++;
        }
        System.out.println("ok " + count + " sampled accent colours, contrast >= 4.5:1");
    }
}
