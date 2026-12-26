package dev.ccnc.radio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.ccnc.common.Art;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Screen;

/**
 * ccNC NA radio scene (naradiohmi QML) on a 1920 x 620 grid: 512 tab menu | 896 tuner (dial bar,
 * 96px frequency, 40px unit, favorite star, tune -/+) | 512 channel info. Favorites list screen.
 */
final class RadioView extends View {

    interface Actions {
        void seek(boolean up);
        void band(int band);
        void preset(Radio.Preset p);
        void tune(int raw);
        /** FM/AM tab on the band already tuned: make sure radio (not SiriusXM) is the car's source. */
        void radioSource();
        /** The SiriusXM tab: ccNC's own SiriusXM screen. */
        void siriusXm();
        /** The star: keep the station playing as a favourite, or (filled) remove it. */
        void favorite();
        /** The star on a favourites row: remove that favourite. */
        void removeFavorite(Radio.Preset p);
    }

    private boolean siriusXm;

    /** Show the SiriusXM tab: this car has SiriusXM. */
    void setSiriusXm(boolean on) { if (on != siriusXm) { siriusXm = on; invalidate(); } }

    private List<Radio.Preset> favs = new ArrayList<Radio.Preset>();
    private StationArt art;
    private float favScroll;

    /** The favourites (FM, AM and SiriusXM, up to {@link Favorites#MAX}) and where their station logos come from. */
    void setFavorites(List<Radio.Preset> l, StationArt a) { favs = l; art = a; invalidate(); }

    /** The Favorites tab (true) or the tuner of the band playing (false). */
    void showFavorites(boolean on) { if (on != favorites) { favorites = on; favScroll = 0; invalidate(); } }

    private static final float DW = 1920f, DH = 620f;
    // Dark themes keep the ccNC NA colours; light themes (Day) take the shared palette's dark ink.
    private static int text() { return Palette.LIGHT ? Palette.TEXT : 0xFFDFEDFE; }
    private static int sub() { return Palette.LIGHT ? Palette.SUBTEXT : 0x80DFEDFE; }
    private static int tick() { return Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x80) : 0xFF555454; }
    private static int label() { return Palette.LIGHT ? Palette.SUBTEXT : 0xFF999999; }
    private static final float CX = 960f; // centre of the 896 tuner column (512..1408)

    private final Actions actions;
    private Radio.State s = new Radio.State();
    private boolean favorites;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Map<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private float k;
    /** Text scale: k raised to the text floor (Screen.textK); k itself at 1920. */
    private float tk;
    /** Design px the page sits lower than the top (SxmView.lift: centred above the bottom bars on the 8" unit). */
    private float oy;

    private static final class Hit {
        final RectF box; final Runnable run;
        Hit(RectF b, Runnable r) { box = b; run = r; }
    }
    private final List<Hit> hits = new ArrayList<Hit>();
    private Hit down;
    private final RectF dial = new RectF();
    private boolean dialDown, dragged;
    private float dialX0, dialDx;
    private boolean listDown, listDragged;
    private float listY0, listScroll0;
    private static final float LIST_TOP = 30f, ROW = 96f;

    RadioView(Context c, Actions a) {
        super(c);
        actions = a;
        setClickable(true);
    }

    void setState(Radio.State st) { s = st; invalidate(); }

    private Bitmap img(String name) {
        Bitmap b = cache.get(name);
        if (b == null) {
            try {
                InputStream in = getContext().getAssets().open("ccnc/radio/" + name + ".png");
                b = BitmapFactory.decodeStream(in);
                in.close();
            } catch (Throwable t) { b = null; }
            if (b != null) cache.put(name, b);
        }
        return b;
    }

    private void draw(Canvas c, String name, float l, float t, float w, float h) {
        Bitmap b = Art.ink(img(name)); // white line art -> dark ink in light themes (coloured pixels kept)
        if (b == null) return;
        c.drawBitmap(b, null, new RectF(X(l), X(t), X(l + w), X(t + h)), bmp);
    }

    private float X(float d) { return d * k; }

    private boolean isAm() { return Radio.isAm(s.band); } // the car reports AM as band 1, the service takes AM1 0x71

    /** Frequency in ccNC dial units: FM 0.01 MHz (8750..10790), AM kHz (530..1710). */
    private int units(int raw) {
        if (raw <= 0) return 0;
        if (isAm()) return raw;
        return raw >= 70000 ? raw / 10 : raw >= 7000 ? raw : raw >= 700 ? raw * 10 : raw * 100;
    }

    private int minU() { return isAm() ? 530 : 8750; }
    private int maxU() { return isAm() ? 1710 : 10790; }
    private int stepU() { return isAm() ? 10 : 20; }

    private int rawFromUnits(int u) {
        if (isAm()) return u;
        return s.frequency >= 7000 ? u : u / 10; // car reports FM in 0.1 MHz (875..1080)
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float ex = e.getX(), ey = e.getY() - X(oy);   // in the page's own (lifted) coordinates
        float x = ex / k, y = ey / k;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = null;
                dialDown = false;
                for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).box.contains(ex, ey)) { down = hits.get(i); break; }
                if (down == null && !favorites && s.live && dial.contains(ex, ey)) { dialDown = true; dragged = false; dialX0 = x; dialDx = 0; }
                listDown = favorites && x > 512f;
                listDragged = false; listY0 = y; listScroll0 = favScroll;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dialDown) { dialDx = x - dialX0; if (Math.abs(dialDx) > 10) dragged = true; invalidate(); }
                if (listDown && (listDragged || Math.abs(y - listY0) > 12)) {
                    listDragged = true;
                    down = null;
                    favScroll = clampScroll(listScroll0 - (y - listY0));
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                Hit h = listDragged ? null : down;
                down = null;
                listDown = false;
                if (dialDown) {
                    dialDown = false;
                    int cur = units(s.frequency);
                    float du = dragged ? -dialDx / 1.5f : (x - CX) / 1.5f;
                    int u = Math.round(cur + du);
                    u = Math.max(minU(), Math.min(maxU(), u));
                    int rem = (u - minU()) % stepU();
                    u -= rem > stepU() / 2 ? rem - stepU() : rem;
                    u = Math.max(minU(), Math.min(maxU(), u));
                    actions.tune(rawFromUnits(u));
                }
                invalidate();
                if (h != null && h.box.contains(ex, ey)) h.run.run();
                return true;
            case MotionEvent.ACTION_CANCEL:
                down = null; dialDown = false; listDown = false;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private void txt(Canvas c, String t, float x, float y, float size, int color, int face, Paint.Align a, float maxW) {
        text.setTypeface(Fonts.get(getContext(), face));
        text.setTextSize(SxmView.ts(size, k, tk));
        text.setColor(color);
        text.setTextAlign(a);
        if (maxW > 0) t = SxmView.fit(text, t, X(maxW), X(size));
        c.drawText(t, X(x), X(y), text);
    }

    private Hit hit(float l, float t, float w, float h, Runnable r) {
        Hit x = new Hit(new RectF(X(l), X(t), X(l + w), X(t + h)), r);
        hits.add(x);
        return x;
    }

    private boolean pressed(Hit h) { return down == h; }

    private void tuneStep(boolean up) {
        int u = units(s.frequency);
        if (u <= 0) return;
        u += up ? stepU() : -stepU();
        if (u > maxU()) u = minU();
        if (u < minU()) u = maxU();
        actions.tune(rawFromUnits(u));
    }

    private boolean isPreset() {
        int kind = isAm() ? Radio.KIND_AM : Radio.KIND_FM, u = units(s.frequency);
        for (Radio.Preset p : favs) if (p.kind == kind && p.value == u) return true;
        return false;
    }

    private float clampScroll(float v) {
        float max = Math.max(0f, LIST_TOP + favs.size() * ROW + 8f - SxmView.BOTTOM); // the launcher dock covers the bottom
        return Math.max(0f, Math.min(max, v));
    }

    @Override protected void onDraw(Canvas c) {
        hits.clear();
        k = Math.min(getWidth() / DW, getHeight() / DH);
        tk = Screen.textK(k);
        oy = SxmView.lift(getContext(), getHeight(), k);
        c.save();
        c.translate(0, X(oy));
        page(c);
        c.restore();
    }

    private void page(Canvas c) {

        // Left tab menu (512 wide): FM, AM, Favorites, and SiriusXM where the car has it.
        String[] tabs = {"FM", "AM", "Favorites", "SiriusXM"};
        for (int i = 0; i < (siriusXm ? 4 : 3); i++) {
            final int idx = i;
            boolean on = i == 3 ? false : i == 2 ? favorites : (!favorites && (i == 1) == isAm());
            float t = 40f + i * 110f;
            Hit h = hit(24f, t, 464f, 96f, new Runnable() { @Override public void run() {
                if (idx == 3) { actions.siriusXm(); return; }
                if (idx == 2) { if (!favorites) favScroll = 0; favorites = true; }
                else { favorites = false; if ((idx == 1) != isAm()) actions.band(idx == 1 ? Radio.AM1 : Radio.FM1); else actions.radioSource(); }
                invalidate(); } });
            fill.setColor(on ? Palette.ACCENT_DIM : pressed(h) ? Palette.PRESS : 0x00000000);
            c.drawRoundRect(h.box, X(16f), X(16f), fill);
            txt(c, tabs[i], 60f, t + 62f, 36f, on ? text() : sub(), on ? Fonts.SEMIBOLD : Fonts.REGULAR, Paint.Align.LEFT, 400f);
        }

        if (s.error != null) {
            txt(c, s.error, 1000f, 300f, 30f, sub(), Fonts.REGULAR, Paint.Align.CENTER, 1300f);
            return;
        }
        if (favorites) { drawFavorites(c); return; }
        drawTuner(c);
        drawInfo(c);
    }

    private void drawTuner(Canvas c) {
        int cur = units(s.frequency);
        float shift = dialDown && dragged ? dialDx : 0f;
        float dl = 512f, dt = 34f;
        dial.set(X(dl), X(dt), X(dl + 896f), X(dt + 132f));
        draw(c, "ra_bg_base_wide", dl, dt, 896f, 132f);
        int ref = cur > 0 ? cur : minU();
        int shown = dialDown && dragged ? Math.max(minU(), Math.min(maxU(), Math.round(ref - dialDx / 1.5f))) : ref;
        c.save();
        c.clipRect(dial);
        fill.setColor(tick());
        int lo = Math.max(minU(), (int) Math.floor((ref - 310 - shift / 1.5f) / 10f) * 10);
        int hi = Math.min(maxU() + 10, ref + 310 - (int) (shift / 1.5f));
        for (int u = lo; u <= hi; u += 10) {
            float x = CX + (u - ref) * 1.5f + shift;
            boolean lng = u % 50 == 0;
            c.drawRect(X(x - 1f), X(dt), X(x + 1f), X(dt + (lng ? 30f : 15f)), fill);
            if (u % 100 == 0) txt(c, isAm() ? String.valueOf(u) : String.format(Locale.US, "%.1f", u / 100f), x, dt + 41f + 26f, 32f, label(), Fonts.NUMERIC, Paint.Align.CENTER, 0);
        }
        c.restore();
        draw(c, "ra_ic_dialpin", CX - 8f, dt + 132f - 24f, 16f, 24f);

        // Tune row: y = dial bottom + 135, 100 high.
        float ry = dt + 132f + 135f;
        String f = s.live ? (isAm() ? String.valueOf(shown) : String.format(Locale.US, "%.1f", shown / 100f)) : "--";
        if (s.live && cur <= 0) f = "--";
        // « ‹  97.7 MHz  › »: the single arrows step the frequency one notch, the double arrows beside them seek the
        // next station (backend seek). The whole group (number and unit together) is centred in the tuner column.
        String unit = isAm() ? "kHz" : "MHz";
        text.setTypeface(Fonts.get(getContext(), Fonts.NUMERIC));
        text.setTextSize(SxmView.ts(96f, k, tk));
        float fw = Math.min(420f, text.measureText(f) / k);
        text.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
        text.setTextSize(SxmView.ts(40f, k, tk));
        float uw = text.measureText(unit) / k;
        float mid = fw + 14f + uw;                         // number, gap, unit
        float group = 2 * (100f + 4f + 100f + 20f) + mid;  // seek, tune, gap on each side
        float lOut = CX - group / 2f, lIn = lOut + 104f, nx = lIn + 100f + 20f;
        float rIn = nx + mid + 20f, rOut = rIn + 104f;
        txt(c, f, nx + fw / 2f, ry + 76f, 96f, text(), Fonts.NUMERIC, Paint.Align.CENTER, 420f);
        txt(c, unit, nx + fw + 14f, ry + 76f, 40f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 0);
        Hit m = hit(lIn, ry, 100f, 100f, new Runnable() { @Override public void run() { tuneStep(false); } });
        Hit p = hit(rIn, ry, 100f, 100f, new Runnable() { @Override public void run() { tuneStep(true); } });
        Hit sm = hit(lOut, ry, 100f, 100f, new Runnable() { @Override public void run() { actions.seek(false); } });
        Hit sp = hit(rOut, ry, 100f, 100f, new Runnable() { @Override public void run() { actions.seek(true); } });
        for (Hit h : new Hit[]{m, p, sm, sp}) if (pressed(h)) { fill.setColor(Palette.PRESS); c.drawRoundRect(h.box, X(50f), X(50f), fill); }
        draw(c, pressed(m) ? "ra_ic_tune_prev_01_p" : "ra_ic_tune_prev_01_n", lIn + 20f, ry + 20f, 60f, 60f);
        draw(c, pressed(p) ? "ra_ic_tune_next_01_p" : "ra_ic_tune_next_01_n", rIn + 20f, ry + 20f, 60f, 60f);
        draw(c, pressed(sm) ? "ra_ic_nowplaying_prev_02_p" : "ra_ic_nowplaying_prev_02_n", lOut + 12f, ry + 12f, 76f, 76f);
        draw(c, pressed(sp) ? "ra_ic_nowplaying_next_02_p" : "ra_ic_nowplaying_next_02_n", rOut + 12f, ry + 12f, 76f, 76f);
        txt(c, "Seek", lOut + 50f, ry + 128f, 24f, label(), Fonts.REGULAR, Paint.Align.CENTER, 100f);
        txt(c, "Tune", lIn + 50f, ry + 128f, 24f, label(), Fonts.REGULAR, Paint.Align.CENTER, 100f);
        txt(c, "Tune", rIn + 50f, ry + 128f, 24f, label(), Fonts.REGULAR, Paint.Align.CENTER, 100f);
        txt(c, "Seek", rOut + 50f, ry + 128f, 24f, label(), Fonts.REGULAR, Paint.Align.CENTER, 100f);
    }

    /** The station's name: the tuner's RDS name, else the name the car's own now-playing feed gives for this frequency. */
    private String stationName() {
        if (s.station != null && !s.station.isEmpty()) return s.station;
        return s.feedFreq > 0 && s.feedFreq == units(s.frequency) || s.feedFreq == s.frequency ? s.feedName : "";
    }

    private String dialLabel() {
        int u = units(s.frequency);
        if (u <= 0) return "";
        return isAm() ? u + " AM" : String.format(Locale.US, "%.1f FM", u / 100f);
    }

    private void drawInfo(Canvas c) {
        float x = 1448f;
        int kind = isAm() ? Radio.KIND_AM : Radio.KIND_FM, u = units(s.frequency);
        String name = stationName();

        // Station image: HD album art for the song playing, else the HD Radio station logo, else a ccNC tile.
        RectF box = new RectF(X(x), X(40f), X(x + 150f), X(190f));
        Bitmap logo = s.albumArt != null && s.albumArtUnits == u ? s.albumArt : null;
        if (logo == null && art != null) logo = art.get(kind, u);
        if (logo != null) StationArt.image(c, box, logo, bmp, 0xFFFFFFFF);
        else StationArt.tile(c, box, name.isEmpty() ? (u > 0 ? (isAm() ? String.valueOf(u) : String.format(Locale.US, "%.1f", u / 100f)) : "--") : name,
                name.isEmpty() ? (isAm() ? "AM" : "FM") : null, getContext(), k);

        // This unit's tuner reports 0 even while a station plays: "No Signal" only where it has reported a real level.
        boolean none = s.live && s.signalSeen && s.signal <= 0;
        draw(c, none ? "ra_ic_nosignal" : "ra_ic_signal", x + 170f, 40f, 48f, 48f);
        if (none) txt(c, "No Signal", x + 228f, 74f, 28f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 210f);
        txt(c, name.isEmpty() ? dialLabel() : name, x + 170f, 146f, 40f, text(), Fonts.SEMIBOLD, Paint.Align.LEFT, 270f);
        if (!name.isEmpty()) txt(c, dialLabel(), x + 170f, 186f, 26f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 270f);
        txt(c, s.text, x, 250f, 28f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 440f);

        // The favourite button: adds the station playing, or removes it when it already is one.
        final boolean fav = isPreset();
        Hit f = hit(x, 300f, 440f, 96f, new Runnable() { @Override public void run() { actions.favorite(); } });
        fill.setColor(pressed(f) ? Palette.PRESS : Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x10) : Palette.CARD);
        c.drawRoundRect(f.box, X(48f), X(48f), fill);
        draw(c, fav ? "ra_ic_favorite_on" : "ra_ic_favorite_off", x + 24f, 318f, 60f, 60f);
        txt(c, fav ? "Remove Favorite" : "Add to Favorites", x + 100f, 360f, 30f, text(), Fonts.SEMIBOLD, Paint.Align.LEFT, 320f);
        if (s.live && u > 0) txt(c, favs.size() + " of " + Favorites.MAX + " favorites used", x + 24f, 440f, 24f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 420f);
    }

    private Map<Integer, Bitmap> sxmArt = new HashMap<Integer, Bitmap>();
    private int sxmPlaying;

    /** SiriusXM channel art for the favourites list, and the channel playing (0: SiriusXM isn't the source). */
    void setSxm(Map<Integer, Bitmap> art, int playing) { sxmArt = art; sxmPlaying = playing; invalidate(); }

    private void drawFavorites(Canvas c) {
        favScroll = clampScroll(favScroll);
        c.save();
        c.clipRect(X(512f), -X(oy), getWidth(), getHeight());   // the list may scroll up into the lift
        int kindNow = isAm() ? Radio.KIND_AM : Radio.KIND_FM, uNow = units(s.frequency);
        for (int i = 0; i < favs.size(); i++) {
            final Radio.Preset p = favs.get(i);
            float t = LIST_TOP + i * ROW - favScroll;
            if (t + ROW < -oy || t > (oy > 0f ? getHeight() / k - oy : DH)) continue;   // lifted: rows fill the room above and below too
            boolean cur = p.isSxm() ? sxmPlaying == p.value : sxmPlaying == 0 && p.kind == kindNow && p.value == uNow;
            Hit h = hit(540f, t, 1352f, 88f, new Runnable() { @Override public void run() { actions.preset(p); } });
            fill.setColor(cur ? Palette.ACCENT_DIM : pressed(h) ? Palette.PRESS : 0x00000000);
            c.drawRoundRect(h.box, X(12f), X(12f), fill);
            RectF box = new RectF(X(556f), X(t + 8f), X(628f), X(t + 80f));
            Bitmap b = p.isSxm() ? sxmArt.get(p.value) : art == null ? null : art.get(p.kind, p.value);
            if (b != null) StationArt.image(c, box, b, bmp, p.isSxm() ? 0xFF15212C : 0xFFFFFFFF);
            else StationArt.tile(c, box, p.isSxm() ? String.valueOf(p.value) : p.name.isEmpty() ? Radio.label(p).split(" ")[0] : p.name,
                    p.isSxm() ? "SXM" : null, getContext(), k);
            txt(c, Radio.label(p), 656f, t + 40f, 32f, text(), Fonts.NUMERIC, Paint.Align.LEFT, 500f);
            txt(c, p.name.isEmpty() ? (p.isSxm() ? "SiriusXM" : p.isAm() ? "AM Radio" : "FM Radio") : p.name, 656f, t + 74f, 26f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 1080f);
            Hit x = hit(1792f, t, 100f, 88f, new Runnable() { @Override public void run() { actions.removeFavorite(p); } });
            if (pressed(x)) { fill.setColor(Palette.PRESS); c.drawRoundRect(x.box, X(44f), X(44f), fill); }
            draw(c, "ra_ic_favorite_on", 1812f, t + 14f, 60f, 60f);
        }
        c.restore();
        if (favs.isEmpty()) {
            txt(c, "No favorites saved yet.", 1216f, 250f, 36f, sub(), Fonts.REGULAR, Paint.Align.CENTER, 1300f);
            txt(c, "Tap Add to Favorites while a station plays.", 1216f, 300f, 28f, sub(), Fonts.REGULAR, Paint.Align.CENTER, 1300f);
        }
    }
}
