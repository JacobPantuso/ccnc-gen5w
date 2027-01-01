package dev.ccnc.common;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * ccNC artwork bundled from ccnc-common/assets/ccnc (see build-assets.sh):
 * 90x90 app icons per brand, and the 1920x720 home wallpapers.
 */
public final class Art {
    private Art() {}

    private static final Map<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private static final Bitmap MISSING = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8);

    /** App icon by short name ("phone", "set_display"...), in the brand's colours; null if absent. */
    public static Bitmap icon(Context c, String name) {
        if (name == null) return null;
        Bitmap b = themed(c, name);
        if (b != null) return b;
        return load(c, "ccnc/" + Fonts.brand(c) + "/icons/" + name + ".png");
    }

    /** The theme pack's own icon {@code name} (ccnc-themekit/icon-names.txt); null when there's no pack or it leaves this one out. */
    public static Bitmap themed(Context c, String name) {
        return name == null || Palette.ICONS == null ? null : load(c, Palette.ICONS + "/" + name + ".png");
    }

    /** An icon out of one brand's set, whatever the car and the theme (CardStyle). */
    public static Bitmap of(Context c, String brand, String name) { return load(c, "ccnc/" + brand + "/icons/" + name + ".png"); }

    /** Climate screen artwork by short name ("front", "driver_seat", "air_top_on"...); null if absent. */
    public static Bitmap climate(Context c, String name) {
        return load(c, "ccnc/climate/" + name + ".png");
    }

    /** Weather artwork: "clear_day", "few_clouds_night", "info_hum"...; null if absent. */
    public static Bitmap weather(Context c, String name) {
        return load(c, "ccnc/weather/" + name + ".png");
    }

    /** Profile avatar: "driver" or "guest"; null if absent. */
    public static Bitmap profile(Context c, String name) {
        return load(c, "ccnc/profile/" + name + ".png");
    }

    /** Driver-assistance graphic by file name without extension ("usm_da_015_on"); only bundled in ccnc-settings. */
    public static Bitmap da(Context c, String name) {
        return load(c, "ccnc/da/" + name + ".png");
    }

    /** Screenshot of an app's UI page ("climate", "radio"...); only bundled in ccnc-home. */
    public static Bitmap preview(Context c, String name) {
        return load(c, "ccnc/preview/" + name + ".jpg");
    }

    /** System-bar button glyph: "back" or "home". */
    public static Bitmap chrome(Context c, String name) {
        return load(c, "ccnc/chrome/" + name + ".png");
    }

    /** Wallpaper by name ("nebula", "starfield"); null if absent. */
    public static Bitmap wallpaper(Context c, String name) {
        if (name == null) return null;
        if (name.startsWith(ThemePacks.SCHEME)) return load(c, name); // a theme pack's own wallpaper
        return load(c, "ccnc/wallpaper/" + name + ".jpg");
    }

    /** The same, read afresh and not kept: for {@link Backdrop}, which draws into it. Null if absent. */
    static Bitmap wallpaperOnce(Context c, String name) {
        return decode(c, name.startsWith(ThemePacks.SCHEME) ? name : "ccnc/wallpaper/" + name + ".jpg", true);
    }

    /**
     * Light themes: {@code b} with its white and light-grey pixels (the ccNC icon artwork is white line art for a
     * dark background) redrawn in {@code ink}, keeping each pixel's alpha and its shade (a 60% grey stays lighter
     * than a white). Coloured pixels (accent, red record, orange heat) are kept as they are. Dark themes, or null:
     * {@code b} itself. Cached per bitmap and ink.
     */
    public static Bitmap ink(Bitmap b, int ink) {
        if (b == null || !Palette.LIGHT) return b;
        synchronized (inked) {
            android.util.SparseArray<Bitmap> of = inked.get(b);
            Bitmap done = of == null ? null : of.get(ink);
            if (done != null) return done;
        }
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int ir = (ink >> 16) & 0xFF, ig = (ink >> 8) & 0xFF, ib = ink & 0xFF;
        for (int i = 0; i < px.length; i++) {
            int p = px[i], a = p >>> 24;
            if (a == 0) continue;
            int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, bl = p & 0xFF;
            int max = Math.max(r, Math.max(g, bl)), min = Math.min(r, Math.min(g, bl));
            if (max - min > 40 || max < 110) continue;               // coloured or already dark: keep
            float k = max / 255f;                                      // white -> full ink, light grey -> lighter ink
            int na = Math.round(a * (0.35f + 0.65f * k));
            px[i] = (na << 24) | (ir << 16) | (ig << 8) | ib;
        }
        Bitmap out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        out.setDensity(b.getDensity());
        synchronized (inked) {
            android.util.SparseArray<Bitmap> of = inked.get(b);
            if (of == null) { of = new android.util.SparseArray<Bitmap>(2); inked.put(b, of); }
            of.put(ink, out);
        }
        return out;
    }

    /** {@link #ink(Bitmap, int)} in the theme's text colour. */
    public static Bitmap ink(Bitmap b) { return ink(b, Palette.TEXT); }

    /**
     * Source picture -> its copy per ink. Weak: once nothing draws a picture any more, its copies go too, and another
     * picture can't get them by landing on the same identity hash. (Bitmap compares by identity; the copies hold
     * their own pixels, never the source.)
     */
    private static final java.util.WeakHashMap<Bitmap, android.util.SparseArray<Bitmap>> inked =
            new java.util.WeakHashMap<Bitmap, android.util.SparseArray<Bitmap>>();

    private static int cardCount = -1;
    private static String cardDir;

    /**
     * The theme pack's card background for {@code key} (an app), or null when the theme has none: card_01.png,
     * card_02.png ... in the pack's cards folder, the same picture for the same key every time.
     */
    public static synchronized Bitmap card(Context c, String key) {
        String dir = Palette.CARDS;
        if (dir == null || key == null) return null;
        if (!dir.equals(cardDir)) {
            cardDir = dir; cardCount = 0;
            while (cardCount < 24 && load(c, String.format(java.util.Locale.US, "%s/card_%02d.png", dir, cardCount + 1)) != null) cardCount++;
        }
        if (cardCount == 0) return null;
        int i = (key.hashCode() & 0x7fffffff) % cardCount;
        return load(c, String.format(java.util.Locale.US, "%s/card_%02d.png", dir, i + 1));
    }

    /**
     * Forgets every loaded picture, so a theme pack installed again (an update keeps the same paths) or removed is
     * read afresh the next time it's drawn.
     */
    public static synchronized void flush() {
        cache.clear();
        Backdrop.flush();
        synchronized (inked) { inked.clear(); }
        cardDir = null;
        cardCount = -1;
    }

    /**
     * Forgets every loaded picture except those under {@code keep} (a fixed asset folder, the same in every theme), and
     * every recoloured copy. For an app whose process stays running across theme changes (ccNC Climate).
     */
    public static synchronized void flushExcept(String keep) {
        java.util.Iterator<String> it = cache.keySet().iterator();
        while (it.hasNext()) if (!it.next().startsWith(keep)) it.remove();
        Backdrop.flush();
        synchronized (inked) { inked.clear(); }
        cardDir = null;
        cardCount = -1;
    }

    private static synchronized Bitmap load(Context c, String path) {
        Bitmap b = cache.get(path);
        if (b != null) return b == MISSING ? null : b;
        b = decode(c, path, false);
        cache.put(path, b == null ? MISSING : b);
        return b;
    }

    private static Bitmap decode(Context c, String path, boolean mutable) {
        InputStream in = null;
        try {
            in = path.startsWith(ThemePacks.SCHEME) ? ThemePacks.open(c, path) : c.getAssets().open(path);
            BitmapFactory.Options o = new BitmapFactory.Options();
            // ARGB_8888 even for the opaque wallpapers: RGB_565 bands their dark gradients.
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            o.inScaled = false;
            o.inMutable = mutable;
            return BitmapFactory.decodeStream(in, null, o);
        } catch (Throwable e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) {}
        }
    }
}
