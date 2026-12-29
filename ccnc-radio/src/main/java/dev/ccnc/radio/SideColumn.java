package dev.ccnc.radio;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/**
 * The left column (512 of the 1920 grid) of the FM / AM and SiriusXM screens: a Sources | Favorites switch over the
 * source menu or the favourites list, so the station playing stays on screen beside the list, as in the stock radio.
 * Both screens draw the same instance. The side last used is kept for next time.
 */
final class SideColumn {

    interface Actions {
        /** A source: {@link #FM}, {@link #AM} or {@link #SXM}. */
        void source(int source);
        void preset(Radio.Preset p);
        /** The star on a favourites row: remove that favourite. */
        void removeFavorite(Radio.Preset p);
    }

    static final int FM = 0, AM = 1, SXM = 2;
    private static final float W = 512f, TOP = 124f, ROW = 92f;

    private final Context ctx;
    private final Actions actions;
    private final SharedPreferences prefs;
    private boolean favorites;

    private List<Radio.Preset> favs = new ArrayList<Radio.Preset>();
    private StationArt art;
    private boolean hasSxm;
    private Map<Integer, Bitmap> sxmArt = new HashMap<Integer, Bitmap>();
    /** What plays: a favourite kind (Radio.KIND_*) and its value, as {@link Radio.Preset}; 0 = not known. */
    private int kindNow = Radio.KIND_FM, valueNow;

    private float k, tk, bottom = SxmView.BOTTOM, scroll;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private static final class Hit {
        final RectF box; final Runnable run;
        Hit(RectF b, Runnable r) { box = b; run = r; }
    }
    private final List<Hit> hits = new ArrayList<Hit>();
    /** The box touched. Hits are made anew on every draw, so it is matched by position. */
    private RectF down;
    private boolean touching, listDown, dragged;
    private float y0, scroll0;

    SideColumn(Context c, Actions a) {
        ctx = c;
        actions = a;
        prefs = c.getSharedPreferences("radio", Context.MODE_PRIVATE);
        favorites = prefs.getBoolean("side_favorites", false);
    }

    /** The favourites (FM, AM and SiriusXM, up to {@link Favorites#MAX}) and where their station logos come from. */
    void setFavorites(List<Radio.Preset> l, StationArt a) { favs = l; art = a; }

    /** This car has SiriusXM. */
    void setSiriusXm(boolean on) { hasSxm = on; }

    void setSxmArt(Map<Integer, Bitmap> a) { sxmArt = a; }

    void setPlaying(int kind, int value) { kindNow = kind; valueNow = value; }

    private void show(boolean favs) {
        if (favs == favorites) return;
        favorites = favs;
        scroll = 0;
        prefs.edit().putBoolean("side_favorites", favs).apply();
    }

    private static int text() { return Palette.LIGHT ? Palette.TEXT : 0xFFDFEDFE; }
    private static int sub() { return Palette.LIGHT ? Palette.SUBTEXT : 0x80DFEDFE; }
    private static int card() { return Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x10) : Palette.CARD; }

    private float X(float d) { return d * k; }

    private float clamp(float v) {
        float max = Math.max(0f, TOP + favs.size() * ROW - bottom);
        return Math.max(0f, Math.min(max, v));
    }

    /** A touch in the page's own (lifted) pixels; true when it is this column's (the caller redraws and does no more). */
    boolean touch(MotionEvent e, float ex, float ey) {
        float y = ey / k;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touching = ex < X(W);
                if (!touching) return false;
                Hit d = at(ex, ey);
                down = d == null ? null : d.box;
                listDown = favorites && y > TOP - 8f;
                dragged = false; y0 = y; scroll0 = scroll;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (touching && listDown && (dragged || Math.abs(y - y0) > 12f)) {
                    dragged = true;
                    down = null;
                    scroll = clamp(scroll0 - (y - y0));
                }
                return touching;
            case MotionEvent.ACTION_UP:
                if (!touching) return false;
                touching = false;
                Hit h = down == null ? null : at(ex, ey);
                boolean same = h != null && h.box.equals(down);
                down = null;
                if (same) h.run.run();
                return true;
            case MotionEvent.ACTION_CANCEL:
                boolean was = touching;
                touching = false; down = null;
                return was;
            default:
                return touching;
        }
    }

    private Hit at(float ex, float ey) {
        if (favorites && ey > X(bottom)) return null;   // rows end above the bottom bars
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).box.contains(ex, ey)) return hits.get(i);
        return null;
    }

    private Hit hit(float l, float t, float w, float h, Runnable r) {
        Hit x = new Hit(new RectF(X(l), X(t), X(l + w), X(t + h)), r);
        hits.add(x);
        return x;
    }

    private boolean pressed(Hit h) { return down != null && down.equals(h.box); }

    private void txt(Canvas c, String t, float x, float y, float size, int color, int face, Paint.Align a, float maxW) {
        t = dev.ccnc.common.Lang.part(t);
        text.setTypeface(Fonts.get(ctx, face));
        text.setTextSize(SxmView.ts(size, k, tk));
        text.setColor(color);
        text.setTextAlign(a);
        c.drawText(SxmView.fit(text, t, X(maxW), X(size)), X(x), X(y), text);
    }

    /**
     * Draws the column. {@code source}: the one on screen; {@code bottom}: where the list ends, above the bottom bars
     * ({@link SxmView#barsTop}); {@code star}: the filled star (each screen keeps its own artwork cache).
     */
    void draw(Canvas c, float k, float tk, float bottom, int source, Bitmap star) {
        this.k = k; this.tk = tk; this.bottom = bottom;
        hits.clear();
        if (favorites) drawFavorites(c, star); else drawSources(c, source);

        String[] sides = {"Sources", "Favorites"};
        for (int i = 0; i < 2; i++) {
            final boolean f = i == 1;
            float l = 24f + i * 236f;
            Hit h = hit(l, 24f, 228f, 76f, new Runnable() { @Override public void run() { show(f); } });
            boolean on = f == favorites;
            fill.setColor(on ? Palette.ACCENT_DIM : pressed(h) ? Palette.PRESS : card());
            c.drawRoundRect(h.box, X(38f), X(38f), fill);
            txt(c, sides[i], l + 114f, 72f, 28f, on ? text() : sub(), on ? Fonts.SEMIBOLD : Fonts.REGULAR, Paint.Align.CENTER, 204f);
        }
    }

    private void drawSources(Canvas c, int source) {
        String[] names = {"FM", "AM", "SiriusXM"};
        for (int i = 0; i < (hasSxm ? 3 : 2); i++) {
            final int idx = i;
            boolean on = i == source;
            float t = TOP + i * 110f;
            Hit h = hit(24f, t, 464f, 96f, new Runnable() { @Override public void run() { actions.source(idx); } });
            fill.setColor(on ? Palette.ACCENT_DIM : pressed(h) ? Palette.PRESS : 0x00000000);
            c.drawRoundRect(h.box, X(16f), X(16f), fill);
            txt(c, names[i], 60f, t + 62f, 36f, on ? text() : sub(), on ? Fonts.SEMIBOLD : Fonts.REGULAR, Paint.Align.LEFT, 400f);
        }
    }

    private void drawFavorites(Canvas c, Bitmap star) {
        if (favs.isEmpty()) {
            txt(c, "No favorites saved yet.", 256f, 250f, 28f, sub(), Fonts.REGULAR, Paint.Align.CENTER, 464f);
            return;
        }
        scroll = clamp(scroll);
        float clip = TOP - 8f;
        c.save();
        c.clipRect(0, X(clip), X(W), X(bottom));
        for (int i = 0; i < favs.size(); i++) {
            final Radio.Preset p = favs.get(i);
            float t = TOP + i * ROW - scroll;
            if (t + ROW < clip || t > bottom) continue;
            boolean cur = p.kind == kindNow && p.value == valueNow;
            Hit h = hit(24f, t, 464f, ROW - 8f, new Runnable() { @Override public void run() { actions.preset(p); } });
            fill.setColor(cur ? Palette.ACCENT_DIM : pressed(h) ? Palette.PRESS : 0x00000000);
            c.drawRoundRect(h.box, X(12f), X(12f), fill);
            RectF box = new RectF(X(34f), X(t + 8f), X(102f), X(t + 76f));
            Bitmap b = p.isSxm() ? sxmArt.get(p.value) : art == null ? null : art.get(p.kind, p.value);
            if (b != null) StationArt.image(c, box, b, bmp, p.isSxm() ? 0xFF15212C : 0xFFFFFFFF);
            else StationArt.tile(c, box, p.isSxm() ? String.valueOf(p.value) : p.name.isEmpty() ? Radio.label(p).split(" ")[0] : p.name,
                    p.isSxm() ? "SXM" : null, ctx, k);
            txt(c, Radio.label(p), 120f, t + 38f, 30f, text(), Fonts.NUMERIC, Paint.Align.LEFT, 270f);
            txt(c, p.name.isEmpty() ? (p.isSxm() ? "SiriusXM" : p.isAm() ? "AM Radio" : "FM Radio") : dev.ccnc.common.Lang.asIs(p.name), 120f, t + 70f, 24f, sub(),
                    Fonts.REGULAR, Paint.Align.LEFT, 270f);
            Hit x = hit(400f, t, 88f, ROW - 8f, new Runnable() { @Override public void run() { actions.removeFavorite(p); } });
            if (pressed(x)) { fill.setColor(Palette.PRESS); c.drawRoundRect(x.box, X(42f), X(42f), fill); }
            if (star != null) c.drawBitmap(star, null, new RectF(X(420f), X(t + 18f), X(468f), X(t + 66f)), bmp);
        }
        c.restore();
    }
}
