package dev.ccnc.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;

import dev.ccnc.common.Palette;
import dev.ccnc.common.Themes;

import java.util.HashMap;
import java.util.Map;

/**
 * The colours of ccNC's volume, track and notice popups. A theme can set them ("popup", "popup_text", "slider",
 * "slider_track"); without them the popups keep ccNC's own art as it is. Main thread only.
 */
final class OsdLook {
    /** ccNC's own look. */
    static final OsdLook STOCK = new OsdLook(0, 0xFFFFFFFF, 0, 0);

    /** The panel colour in ccNC's art. */
    private static final int PANEL = 0xFF263140;

    /** Panel colour, 0 for ccNC's own. */
    final int fill;
    final int text;
    private final int slider, track;

    private OsdLook(int fill, int text, int slider, int track) { this.fill = fill; this.text = text; this.slider = slider; this.track = track; }

    private static OsdLook last = STOCK;

    /**
     * The chosen theme's popup colours. Read from Home's own settings, not through Themes.apply: that would move the shared
     * Palette while Home isn't looking, and Home would then miss that its icons changed.
     */
    static OsdLook of(Context c) {
        try {
            String id = Theme.savedId(c);
            Themes.T t = Theme.AUTO.equals(id) ? Themes.resolve(id) : Themes.find(c, id);
            int fill = t.popupColor(), slider = t.sliderColor(HomePrefs.get(c).getInt("accent", 0)), track = t.sliderTrackColor();
            int text = fill == 0 ? 0xFFFFFFFF : t.popupTextColor();
            if (last.fill == fill && last.text == text && last.slider == slider && last.track == track) return last;
            return last = new OsdLook(fill, text, slider, track);
        } catch (Throwable e) { return STOCK; }
    }

    /** The volume number: the bar's colour, or the text colour when that is hard to read on the panel. */
    int number(int own) {
        int c = level(own);
        return (fill != 0 || slider != 0) && contrast(c, Palette.or(fill, PANEL)) < 2.5 ? text : c;
    }

    /** WCAG contrast ratio, 1 to 21. */
    private static double contrast(int a, int b) {
        double x = light(a), y = light(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    private static double light(int c) { return 0.2126 * lin(Color.red(c)) + 0.7152 * lin(Color.green(c)) + 0.0722 * lin(Color.blue(c)); }

    private static double lin(int v) { double s = v / 255.0; return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4); }

    /** The volume bar: the theme's slider colour, ccNC's blue, or the text colour when that wouldn't show on the panel. */
    int level(int own) {
        int c = Palette.or(slider, own);
        return (fill != 0 || slider != 0) && contrast(c, Palette.or(fill, PANEL)) < 2 ? text : c;
    }

    /** The bar's groove, 0 to leave ccNC's: on a coloured panel without its own, a wash of the text colour. */
    int track() { return track != 0 ? track : fill != 0 ? (text & 0x00FFFFFF) | 0x40000000 : 0; }

    private final Map<Integer, Paint> tints = new HashMap<Integer, Paint>();

    /** A paint that draws art in one colour; {@code own} for 0. */
    Paint tint(int color, Paint own) {
        if (color == 0) return own;
        Paint p = tints.get(color);
        if (p == null) {
            p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            p.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
            tints.put(color, p);
        }
        return p;
    }

    /** Recoloured art of this look: panels and icons. */
    private final Map<Bitmap, Bitmap> panels = new HashMap<Bitmap, Bitmap>(), icons = new HashMap<Bitmap, Bitmap>();

    /** An icon in the text colour on a coloured panel; red parts (the mute stroke) stay red. */
    Bitmap icon(Bitmap art) {
        if (fill == 0) return art;
        Bitmap b = icons.get(art);
        if (b != null) return b;
        int w = art.getWidth(), h = art.getHeight();
        int[] px = new int[w * h];
        art.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int v = px[i];
            if (Color.red(v) - Math.max(Color.green(v), Color.blue(v)) < 60) px[i] = (v & 0xFF000000) | (text & 0x00FFFFFF);
        }
        b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        icons.put(art, b);
        return b;
    }

    /** ccNC's panel art (a 9-patch with its border) in the theme's colour: the shadow stays black, the edge a shade off the panel. */
    Bitmap panel(Bitmap art) {
        if (fill == 0) return art;
        Bitmap b = panels.get(art);
        if (b != null) return b;
        int w = art.getWidth(), h = art.getHeight();
        int[] px = new int[w * h];
        art.getPixels(px, 0, w, 0, 0, w, h);
        for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
            int v = px[y * w + x];
            float k = Color.blue(v) / (float) Color.blue(PANEL);   // 0 shadow, 1 panel, above 1 its lighter edge
            int c = k <= 1f ? mix(0xFF000000, fill, k) : mix(fill, text, Math.min(0.12f, (k - 1f) / 2f));
            px[y * w + x] = (v & 0xFF000000) | (c & 0x00FFFFFF);
        }
        b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        panels.put(art, b);
        return b;
    }

    private static int mix(int a, int b, float f) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }
}
