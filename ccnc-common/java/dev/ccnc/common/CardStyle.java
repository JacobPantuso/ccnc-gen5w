package dev.ccnc.common;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The look of the cards on Home and in Setup (Setup > Theme / Screen Layout > Card Style): Hyundai's rounded frosted
 * cards, or Kia's: two cut corners, soft pastel art over a dark name panel, white line icons.
 *
 * The theme comes first. Kia's shape and layout apply over any theme, but a theme pack's own card pictures
 * ({@link Palette#CARDS}), card colour ({@link Palette#OWN_CARD}) and icons ({@link Palette#ICONS}) are kept; the
 * pastel art only fills cards the theme says nothing about.
 */
public final class CardStyle {
    private CardStyle() {}

    /** Column of Home's theme provider and Home's own setting. */
    public static final String KEY = "card_style";
    public static final String HYUNDAI = "hyundai", KIA = "kia";
    public static final String[] IDS = {HYUNDAI, KIA}, NAMES = {"Hyundai", "Kia"};

    private static boolean kia;

    public static boolean kia() { return kia; }

    /** Takes the owner's choice (null or unknown: Hyundai); true if it changed. */
    public static boolean use(String id) {
        boolean k = KIA.equals(id);
        if (k == kia) return false;
        kia = k;
        if (!k) synchronized (arts) { arts.clear(); }
        return true;
    }

    /** The pastel art may fill a card: the theme has no card colour of its own (pictures are the caller's to check). */
    public static boolean pastel() { return kia && !Palette.OWN_CARD; }

    // ---- shape ----

    /** Kia's card outline: {@code r} with its top-left and bottom-right corners cut off. */
    public static void shape(Path p, RectF r, float cut) {
        p.reset();
        p.moveTo(r.left + cut, r.top);
        p.lineTo(r.right, r.top);
        p.lineTo(r.right, r.bottom - cut);
        p.lineTo(r.right - cut, r.bottom);
        p.lineTo(r.left, r.bottom);
        p.lineTo(r.left, r.top + cut);
        p.close();
    }

    /** Kia's dark name panel (and Setup tile): a theme's card colour, deeper on dark themes, as it is on light ones. */
    public static int panel(int card, boolean light) {
        if (light) return card;
        int r = (card >> 16 & 0xFF) * 45 / 100, g = (card >> 8 & 0xFF) * 45 / 100, b = (card & 0xFF) * 45 / 100;
        return 0xD0000000 | r << 16 | g << 8 | b;
    }

    // ---- icons ----

    /** ccNC's icon names whose line version has another name in the Kia set (the rest of its plain names are solid shapes). */
    private static final Map<String, String> LINE = new HashMap<String, String>();
    static {
        String[] same = {"button", "datanetwork", "deviceconnections", "display", "ev", "general", "navi", "sound",
                "themelayout", "userprofile", "vehicle", "voicerecognition"};
        for (String s : same) LINE.put(s, "set_" + s);
        LINE.put("setup", "set_general");
        LINE.put("voicememo", "set_voicerecognition");
        LINE.put("radio", "media_radio");
        LINE.put("usb_music", "media_usbmusic");
        LINE.put("bt_audio", "set_bluetooth");
    }

    /**
     * The line icon for ccNC's icon {@code name}, to be drawn in one colour; null to keep the normal icon: Hyundai
     * style, the theme pack brings this icon itself, a logo, or no such icon.
     */
    public static Bitmap icon(Context c, String name) {
        if (!kia || name == null || name.endsWith("bluelink") || name.endsWith("alexa")) return null;
        if (Art.themed(c, name) != null) return null;
        String line = LINE.get(name);
        if (line == null) line = name;
        // Kia draws its set_, media_ and navi_ icons as lines; of the others the Hyundai set has the line version.
        boolean k = line.startsWith("set_") || line.startsWith("media_") || line.startsWith("navi_");
        Bitmap b = Art.of(c, k ? "kia" : "hyundai", line);
        return k || b == null ? b : heavier(b);
    }

    private static final Map<Bitmap, Bitmap> heavy = new java.util.WeakHashMap<Bitmap, Bitmap>();

    /** The Hyundai set's hairlines, drawn about as heavy as Kia's own line icons. */
    private static Bitmap heavier(Bitmap b) {
        synchronized (heavy) {
            Bitmap out = heavy.get(b);
            if (out != null) return out;
            out = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            out.setDensity(b.getDensity());
            Canvas c = new Canvas(out);
            float[] d = {0, 0, -.8f, 0, .8f, 0, 0, -.8f, 0, .8f};
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            for (int i = 0; i < d.length; i += 2) c.drawBitmap(b, d[i], d[i + 1], p);
            heavy.put(b, out);
            return out;
        }
    }

    // ---- pastel art ----

    private static final int ARTS = 6;

    /** Art number for a card: {@code hint} (0..5) for an app Kia has its own for, else always the same one per key. */
    public static int pick(int hint, String key) {
        return hint >= 0 ? hint % ARTS : (key.hashCode() & 0x7fffffff) % ARTS;
    }

    /** Drawn pictures, by size: a home page needs two sizes (cards and halves) of each at most. */
    private static final Map<String, Bitmap> arts = new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > 18; }
    };

    /** The art {@code n} at {@code w} x {@code h}, its top-left corner cut off. Null when there's no memory for it. */
    public static Bitmap art(int n, int w, int h, float cut, boolean light) {
        if (w <= 0 || h <= 0) return null;
        String key = n + "/" + w + "x" + h + "/" + Math.round(cut) + (light ? "L" : "D");
        synchronized (arts) {
            Bitmap b = arts.get(key);
            if (b != null) return b;
            try { b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); } catch (OutOfMemoryError e) { return null; }
            b.setDensity(Bitmap.DENSITY_NONE);
            new Painter(new Canvas(b), w, h, cut, light).paint(n);
            arts.put(key, b);
            return b;
        }
    }

    /** Draws the pictures in a 0..1 box: big flat shapes, each fading from one soft colour to another. */
    private static final class Painter {
        private final Canvas c;
        private final float w, h;
        private final boolean light;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

        Painter(Canvas c, float w, float h, float cut, boolean light) {
            this.c = c; this.w = w; this.h = h; this.light = light;
            this.cut = cut;
        }

        private final float cut;

        /** On a light theme the same hue, washed out towards white. */
        private int tone(int color) {
            if (!light) return color;
            int r = color >> 16 & 0xFF, g = color >> 8 & 0xFF, b = color & 0xFF, max = Math.max(1, Math.max(r, Math.max(g, b)));
            r = r * 255 / max; g = g * 255 / max; b = b * 255 / max;   // the hue at full brightness
            return color & 0xFF000000 | (r + 2 * 255) / 3 << 16 | (g + 2 * 255) / 3 << 8 | (b + 2 * 255) / 3;
        }

        /** Fills {@code s} fading from {@code a} at (x0, y0) to {@code b} at (x1, y1). */
        private void fill(Path s, int a, int b, float x0, float y0, float x1, float y1) {
            p.setShader(new LinearGradient(x0 * w, y0 * h, x1 * w, y1 * h, tone(a), tone(b), Shader.TileMode.CLAMP));
            c.drawPath(s, p);
        }

        private void base(int a, int b) {
            Path s = new Path();
            s.addRect(0, 0, w, h, Path.Direction.CW);
            fill(s, a, b, 0, 0, 1, 1);
        }

        /** Straight-edged shape through the given points. */
        private Path poly(float... q) {
            Path s = new Path();
            s.moveTo(q[0] * w, q[1] * h);
            for (int i = 2; i < q.length; i += 2) s.lineTo(q[i] * w, q[i + 1] * h);
            s.close();
            return s;
        }

        /** From (x0, y0) along a curve to (x3, y3), closed through the straight points in {@code rest}. */
        private Path curve(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, float... rest) {
            Path s = new Path();
            s.moveTo(x0 * w, y0 * h);
            s.cubicTo(x1 * w, y1 * h, x2 * w, y2 * h, x3 * w, y3 * h);
            for (int i = 0; i < rest.length; i += 2) s.lineTo(rest[i] * w, rest[i + 1] * h);
            s.close();
            return s;
        }

        void paint(int n) {
            switch (n) {
                case 0:   // bands: a hanging bowl over a rising swell (Phone Projection)
                    base(0xFF1B2946, 0xFF16203A);
                    fill(curve(0, .30f, .02f, .62f, .40f, .72f, 1, .72f, 1, 0, 0, 0), 0xFF66704F, 0xFF2C3D5C, 0, .2f, .9f, .5f);
                    fill(curve(0, .82f, .50f, .80f, .82f, .84f, 1, .98f, 1, 1, 0, 1), 0xFF2F4F78, 0xFF7D8658, 0, .9f, 1, .95f);
                    break;
                case 1:   // hill under a red corner (Voice Memo)
                    base(0xFF27463F, 0xFF223A3C);
                    fill(poly(.56f, 0, 1, 0, 1, .48f), 0xFF7A4038, 0xFF5A3338, .6f, 0, 1, .4f);
                    fill(curve(.16f, 1, .14f, .58f, .30f, .22f, .56f, 0, 1, .48f, 1, 1), 0xFF87805A, 0xFF2F584C, .5f, 0, .55f, .85f);
                    break;
                case 2:   // folded sheet (Weather)
                    base(0xFF263650, 0xFF1D2A40);
                    fill(poly(0, 0, .25f, 0, .25f, 1, 0, 1), 0xFF66707A, 0xFF4A7480, 0, 0, 0, 1);
                    fill(poly(0, .38f, .82f, 1, 0, 1), 0x9A8FA9BC, 0x553F5877, 0, .5f, .7f, 1);
                    break;
                case 3:   // beam (Phone, Valet Mode)
                    base(0xFF1F3B4A, 0xFF2B4648);
                    fill(poly(0, .62f, .45f, 1, 0, 1), 0xFF5E4F42, 0x005E4F42, 0, 1, .4f, .75f);
                    fill(poly(.18f, .98f, .18f, .58f, .74f, 0, 1, 0, 1, .16f), 0xB38DB4B4, 0x40567F8C, .15f, .9f, .95f, .05f);
                    break;
                case 4:   // dunes (Navigation, Vehicle Diagnostics)
                    base(0xFF1F2F55, 0xFF1C2946);
                    fill(curve(0, .82f, .45f, .74f, .80f, .46f, 1, .12f, 1, 1, 0, 1), 0xFF2A4776, 0xFF44767C, 0, .9f, 1, .3f);
                    fill(curve(0, .91f, .50f, .86f, .84f, .66f, 1, .42f, 1, 1, 0, 1), 0xFF315890, 0xFF5A8272, 0, .9f, 1, .5f);
                    fill(curve(0, .98f, .50f, .95f, .82f, .86f, 1, .72f, 1, 1, 0, 1), 0xFF3F6CA6, 0xFF7F8F66, 0, 1, 1, .8f);
                    break;
                default:  // dial and wedge (Setup)
                    base(0xFF33293F, 0xFF4A4A38);
                    Path dial = new Path();
                    dial.addCircle(.04f * w, .80f * h, .90f * w, Path.Direction.CW);
                    fill(dial, 0xFF823F34, 0xFF5C3A34, 0, .2f, .8f, .7f);
                    fill(poly(.06f, .84f, 1, .12f, 1, 1, .22f, 1), 0xD96F7350, 0xFF2B5650, .9f, .2f, .6f, .95f);
                    break;
            }
            p.setShader(null);
            if (!light) c.drawColor(0x59101A28);   // Kia's home screen keeps them dim, the brighter ones are for its Media screen
            // The cut corner.
            p.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
            Path corner = new Path();
            corner.lineTo(cut, 0);
            corner.lineTo(0, cut);
            corner.close();
            c.drawPath(corner, p);
            p.setXfermode(null);
        }
    }
}
