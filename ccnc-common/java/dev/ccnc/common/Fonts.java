package dev.ccnc.common;

import android.content.Context;
import android.graphics.Typeface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Loads the CCNC signature typefaces from assets. Brand bundles live under
 * assets/fonts/{hyundai,kia}/ as subsetted TTFs produced by ccnc-common/build-fonts.sh.
 * Falls back to the closest system face when a bundle file is missing.
 * The owner can choose a theme pack's font instead (Setup's Font choice, kept by ccNC Home: its theme provider's
 * "font" column, a pack id or empty for ccNC's own); {@link #refresh} picks it up, and every weight the pack's font
 * can't load falls back to ccNC's.
 */
public final class Fonts {

    public static final int REGULAR = 0;
    public static final int SEMIBOLD = 1;
    public static final int BOLD = 2;
    public static final int NUMERIC = 3;       // tabular-ish numerals for clocks/values
    public static final int NUMERIC_SEMIBOLD = 4;

    private static Typeface[] faces = new Typeface[5];
    private static String loadedBrand;

    private Fonts() {}

    /** Firmware product prefixes (ro.build.product, as HMG-API's car maps list them) -> brand. */
    private static final String[][] PRODUCTS = {
            {"CVEV", "kia"},                                   // Kia EV6
            {"CEEV", "hyundai"}, {"NEEV", "hyundai"},           // Hyundai Ioniq 6 (CE) / Ioniq 5 (NE, incl. NEEV23)
            {"SU2IEV", "hyundai"},                             // Hyundai Creta Electric (India)
    };

    /**
     * Brand bundle name: "kia" or "hyundai", from (in order) the persist.sys.ccnc.brand override, the firmware product
     * prefix (ro.build.product), the vendor code in ro.product.brand ("...kmc" Kia, "...hmc" Hyundai), else Hyundai.
     * Resolved once, then cached.
     */
    public static synchronized String brand(Context c) { return brand(); }

    /** Same, for code without a Context (the brand comes from system properties only). */
    public static synchronized String brand() {
        if (loadedBrand == null) loadedBrand = detectBrand();
        return loadedBrand;
    }

    public static boolean kia() { return "kia".equals(brand()); }

    private static String prop(String key) {
        try {
            // android.os.SystemProperties is @hide, so go through reflection.
            Class<?> sp = Class.forName("android.os.SystemProperties");
            String v = (String) sp.getMethod("get", String.class, String.class).invoke(null, key, "");
            return v == null ? "" : v.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    static String detectBrand() {
        String o = prop("persist.sys.ccnc.brand").toLowerCase(java.util.Locale.US);
        if (o.equals("kia") || o.equals("hyundai")) return o;
        String product = prop("ro.build.product").toUpperCase(java.util.Locale.US);
        for (String[] p : PRODUCTS) if (product.startsWith(p[0])) return p[1];
        String b = prop("ro.product.brand").toLowerCase(java.util.Locale.US);
        if (b.contains("kia") || b.endsWith("kmc")) return "kia";
        if (b.contains("hyundai") || b.endsWith("hmc")) return "hyundai";
        android.util.Log.w("ccnc", "brand unknown (product=" + product + ", brand=" + b + "): using hyundai");
        return "hyundai";
    }

    private static final String[] NAMES = {"sans_regular.ttf", "sans_semibold.ttf", "sans_bold.ttf",
            "numeric_regular.ttf", "numeric_semibold.ttf"};

    /** The chosen pack font ("" = ccNC's own) as "<pack>@<version>", and its files. */
    private static String fontKey = "";
    private static ThemePacks.Font packFont;

    /**
     * Re-reads the owner's font choice from ccNC Home. True when it changed: the faces are dropped, so screens built
     * from here on use the new font (the caller rebuilds what's already on screen). Themes.apply calls this.
     */
    public static boolean refresh(Context c) { return use(c, chosen(c)); }

    /** The font chosen in Setup: a pack id, or null for ccNC's own. */
    public static String chosen(Context c) {
        android.database.Cursor cur = null;
        try {
            cur = c.getContentResolver().query(android.net.Uri.parse("content://dev.ccnc.home.theme/theme"), null, null, null, null);
            int col = cur == null ? -1 : cur.getColumnIndex("font");
            if (col >= 0 && cur.moveToFirst()) { String v = cur.getString(col); return v == null || v.length() == 0 ? null : v; }
        } catch (Throwable ignored) {
        } finally { if (cur != null) cur.close(); }
        return null;
    }

    /** Uses a pack's font (null: ccNC's own); true when that changed the faces. */
    static boolean use(Context c, String packId) {
        ThemePacks.Pack p = packId == null ? null : ThemePacks.find(c, packId);
        ThemePacks.Font f = p == null ? null : p.font;
        String key = f == null ? "" : p.id + "@" + p.version;
        synchronized (Fonts.class) {
            if (key.equals(fontKey)) return false;
            fontKey = key;
            packFont = f;
            faces = new Typeface[5];
        }
        android.util.Log.i("ccnc", "font: " + (f == null ? "ccNC's" : f.name + " (" + key + ")"));
        return true;
    }

    /** The font in use: its name, or null for ccNC's own. */
    public static synchronized String fontName() { return packFont == null ? null : packFont.name; }

    public static synchronized Typeface get(Context c, int which) {
        if (faces[which] != null) return faces[which];
        Typeface t = packFont == null ? null : fromPack(c, packFont.files[which], fontKey);
        if (t == null) t = brandFace(c, which);
        faces[which] = t;
        return t;
    }

    /** ccNC's own face for the car's brand (never a pack's). */
    static Typeface brandFace(Context c, int which) {
        Typeface t = fromAsset(c, "fonts/" + brand(c) + "/" + NAMES[which]);
        if (t == null) {
            if (which == BOLD) t = Typeface.create("sans-serif", Typeface.BOLD);
            else if (which == SEMIBOLD) t = Typeface.create("sans-serif", Typeface.BOLD);
            else t = Typeface.create("sans-serif", Typeface.NORMAL);
        }
        return t;
    }

    /**
     * A pack's font file, through ccNC Home's provider, copied once into this app's cache (per pack version):
     * KitKat makes typefaces from files only. Null when it can't be read or isn't a font Android can use.
     */
    static Typeface fromPack(Context c, String packPath, String key) {
        if (packPath == null) return null;
        File out = new File(c.getCacheDir(), "packfont_" + Integer.toHexString((key + "|" + packPath).hashCode()) + ".ttf");
        try {
            if (!out.isFile() || out.length() == 0) {
                File tmp = new File(out.getPath() + ".tmp");
                InputStream in = ThemePacks.open(c, packPath);
                if (in == null) return null;
                FileOutputStream fos = new FileOutputStream(tmp);
                try {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                } finally { fos.close(); in.close(); }
                if (!tmp.renameTo(out)) { tmp.delete(); return null; }
            }
            return Typeface.createFromFile(out);
        } catch (Throwable e) {   // not a font Android can use ("native typeface cannot be made"), or unreadable
            android.util.Log.w("ccnc", "pack font " + packPath + " not usable: " + e);
            out.delete();
            return null;
        }
    }

    /**
     * How a pack's font compares with ccNC's own, for Setup's warning: short sentences, empty when it's sized
     * about the same. Measures letter height, line height, width of ordinary text and whether its digits are all
     * the same width (clocks and values that change). Null when the font can't be loaded at all. Blocking.
     */
    public static java.util.List<String> compare(Context c, ThemePacks.Pack p) {
        if (p == null || p.font == null) return null;
        String key = p.id + "@" + p.version;
        Typeface mine = fromPack(c, p.font.files[REGULAR], key), base = brandFace(c, REGULAR);
        if (mine == null) return null;
        Typeface mineNum = fromPack(c, p.font.files[NUMERIC], key);
        java.util.List<String> out = new java.util.ArrayList<String>();
        android.graphics.Paint a = paint(base), b = paint(mine);
        float cap = capHeight(b) / Math.max(1f, capHeight(a));
        if (cap > 1.12f) out.add("Taller letters: text may be clipped or crowded.");
        else if (cap < 0.88f) out.add("Smaller letters: text may be hard to read.");
        android.graphics.Paint.FontMetrics fa = a.getFontMetrics(), fb = b.getFontMetrics();
        float line = (fb.descent - fb.ascent) / Math.max(1f, fa.descent - fa.ascent);
        if (line > 1.18f || line < 0.85f) out.add("Different line height: text may sit off-centre.");
        String sample = "Navigation Media Climate Phone 12:45 72\u00b0";
        float wide = b.measureText(sample) / Math.max(1f, a.measureText(sample));
        if (wide > 1.08f) out.add("Wider: long names and labels may be cut short.");
        else if (wide < 0.9f) out.add("Narrower: text may look sparse.");
        android.graphics.Paint n = paint(mineNum != null ? mineNum : mine);
        float min = Float.MAX_VALUE, max = 0;
        for (char d = '0'; d <= '9'; d++) { float w = n.measureText(String.valueOf(d)); min = Math.min(min, w); max = Math.max(max, w); }
        if (min > 0 && max / min > 1.06f) out.add("Uneven digits: the clock and values shift as they change.");
        return out;
    }

    /** A pack font's face for a preview (null when it can't be loaded); ccNC's own when p is null. Blocking. */
    public static Typeface preview(Context c, ThemePacks.Pack p, int which) {
        if (p == null || p.font == null) return brandFace(c, which);
        return fromPack(c, p.font.files[which], p.id + "@" + p.version);
    }

    private static android.graphics.Paint paint(Typeface t) {
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(t);
        p.setTextSize(100f);
        return p;
    }

    private static float capHeight(android.graphics.Paint p) {
        android.graphics.Rect r = new android.graphics.Rect();
        p.getTextBounds("H", 0, 1, r);
        return r.height();
    }

    /**
     * KitKat's Typeface.createFromAsset leaves the asset stream open on some
     * builds and fails on compressed assets, so extract to cache first: once per installed version of this app
     * (the file name carries it), then used as it is on every later start.
     */
    private static synchronized Typeface fromAsset(Context c, String path) {
        String version = version(c);
        File out = new File(c.getCacheDir(), "font_" + version + "_" + path.replace('/', '_'));
        for (int i = 0; i < 2; i++) {
            try {
                if (!out.isFile() || out.length() == 0) extract(c, path, out);
                Typeface t = Typeface.createFromFile(out);
                tidy(c, version);
                return t;
            } catch (IOException e) {
                return null;   // no such font in this app, or no space for it
            } catch (RuntimeException e) {   // "native typeface cannot be made": a damaged copy, made again once
                android.util.Log.w("ccnc", "font copy " + out.getName() + " not usable: " + e);
                out.delete();
            }
        }
        return null;
    }

    /** Written beside, on disk before it gets its name: a power cut leaves the old state, not half a font. */
    private static void extract(Context c, String path, File out) throws IOException {
        InputStream in = c.getAssets().open(path);
        File tmp = new File(out.getPath() + "." + android.os.Process.myPid() + ".tmp");   // two processes of one app
        boolean ok = false;
        try {
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                fos.getFD().sync();
            } finally { fos.close(); }
            ok = tmp.renameTo(out);
            if (!ok) throw new IOException("can't write " + out);
        } finally {
            in.close();
            if (!ok) tmp.delete();
        }
    }

    /** This app's installed version: its version code, when it was installed, and its apk's own date and size. */
    private static String version(Context c) {
        long v = 0;
        try {
            android.content.pm.PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            v = p.versionCode * 31L + p.lastUpdateTime;
        } catch (Throwable ignored) { }
        File apk = new File(c.getPackageCodePath());
        return Long.toHexString((v * 31 + apk.lastModified()) * 31 + apk.length());
    }

    private static boolean tidied;

    /** Once per process: removes the copies earlier versions of this app left (and those of ccNC before 2.1.2). */
    private static void tidy(Context c, String version) {
        if (tidied) return;
        tidied = true;
        File[] all = c.getCacheDir().listFiles();
        if (all == null) return;
        long hourAgo = System.currentTimeMillis() - 3600000L;
        for (File f : all) {
            String n = f.getName();
            boolean ours = n.startsWith("font_" + version + "_");
            if (n.startsWith("fonts_") || n.startsWith("font_") && !ours
                    || ours && n.endsWith(".tmp") && f.lastModified() < hourAgo) f.delete();
        }
    }
}
