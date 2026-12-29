package dev.ccnc.radio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.ccnc.common.Art;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Screen;

/**
 * ccNC SiriusXM screen, on RadioView's 1920 x 620 grid: the same left column ({@link SideColumn}), then Now Playing
 * (channel art, channel number and name, category, artist and song, previous / next channel, favourite, channel
 * keypad) or Channels (categories on the left, their channels on the right; tap to tune).
 */
final class SxmView extends View {

    interface Actions {
        void tuneSxm(int channel);
        /** The star: keep the channel playing as a favourite, or remove it. */
        void favoriteSxm();
        boolean isFavoriteSxm(int channel);
    }

    private static final float DW = 1920f, DH = 620f;
    private static int text() { return Palette.LIGHT ? Palette.TEXT : 0xFFDFEDFE; }
    private static int sub() { return Palette.LIGHT ? Palette.SUBTEXT : 0x80DFEDFE; }
    private static int card() { return Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x10) : Palette.CARD; }

    private final Actions actions;
    private final SideColumn side;
    private Sxm.State s = new Sxm.State();
    private int page;               // 0 Now Playing, 1 Channels
    private boolean keypad;
    private String typed = "";
    private int category = -1;      // -1 All Channels
    private float catScroll, chScroll;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Map<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private float k;
    /** Text scale: k raised to the text floor (Screen.textK); k itself at 1920. */
    private float tk;
    /** Design px the page sits lower than the top ({@link #lift}). */
    private float oy;

    private static final class Hit {
        final RectF box; final Runnable run;
        Hit(RectF b, Runnable r) { box = b; run = r; }
    }
    private final List<Hit> hits = new ArrayList<Hit>();
    private Hit down;

    // Lists: drag to scroll (the category list or the channel list), a tap still tunes.
    private static final float LIST_TOP = 124f, CAT_ROW = 72f, CH_ROW = 92f;
    /** Below this the launcher's dock covers the screen: content stays above it, lists scroll their last row up to it. */
    static final float BOTTOM = 500f;
    /** Height in screen px of the bottom bars over the page (Chrome's BOTTOMBAR pills, 90 px on every screen). */
    private static final int DOCK_PX = 90;

    /**
     * Design px the radio pages sit lower than the top. The 8" unit scales the 1920-wide page by width and has height
     * over: the content (0 to BOTTOM) is centred between the top and the bottom bars instead of leaving a blank band
     * above them. 0 on the 10.25" unit, so it stays as it was.
     */
    static float lift(Context c, int height, float k) {
        if (!Screen.narrow(c)) return 0f;
        return Math.max(0f, ((height - DOCK_PX) / k - BOTTOM) / 2f);
    }

    /** Where a list in the left column ends, in the page's design px: a little above the bottom bars, never under them. */
    static float barsTop(int height, float k, float oy) { return (height - DOCK_PX) / k - oy - 8f; }

    /**
     * Pixel size for a design text size: the text floor (Screen.textK); the big display numbers (56 and up) stay on k,
     * as they are already large.
     */
    static float ts(float size, float k, float tk) { return size >= 56f ? size * k : size * tk; }

    /**
     * Fits {@code t} into {@code maxPx} with {@code p} already at its floor size: text the floor pushes past it shrinks
     * back toward its plain scaled size {@code basePx} to fit; text too long even at that is cut with an ellipsis at the
     * floor size. At 1920 (floor = plain size) only the ellipsis applies, as before.
     */
    static String fit(Paint p, String t, float maxPx, float basePx) {
        p.setTextSize(p.getTextSize() * dev.ccnc.common.Lang.squeeze(p.measureText(t), maxPx));
        float w = p.measureText(t);
        if (w <= maxPx) return t;
        float size = p.getTextSize();
        if (size > basePx && w * basePx / size <= maxPx) { p.setTextSize(size * maxPx / w); return t; }
        return TextUtils.ellipsize(t, new TextPaint(p), maxPx, TextUtils.TruncateAt.END).toString();
    }
    private int dragList;           // 0 none, 1 categories, 2 channels
    private boolean dragged;
    private float y0, scroll0;

    SxmView(Context c, Actions a, SideColumn left) {
        super(c);
        actions = a;
        side = left;
        setClickable(true);
    }

    void setState(Sxm.State st) { s = st; invalidate(); }

    /** Back to Now Playing (the SiriusXM tab was opened again). */
    void reset() { page = 0; keypad = false; typed = ""; invalidate(); }

    private float X(float d) { return d * k; }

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
        Bitmap b = Art.ink(img(name));
        if (b == null) return;
        c.drawBitmap(b, null, new RectF(X(l), X(t), X(l + w), X(t + h)), bmp);
    }

    private void txt(Canvas c, String t, float x, float y, float size, int color, int face, Paint.Align a, float maxW) {
        t = dev.ccnc.common.Lang.part(t);
        if (t == null) return;
        text.setTypeface(Fonts.get(getContext(), face));
        text.setTextSize(ts(size, k, tk));
        text.setColor(color);
        text.setTextAlign(a);
        if (maxW > 0) t = fit(text, t, X(maxW), X(size));
        c.drawText(t, X(x), X(y), text);
    }

    private Hit hit(float l, float t, float w, float h, Runnable r) {
        Hit x = new Hit(new RectF(X(l), X(t), X(l + w), X(t + h)), r);
        hits.add(x);
        return x;
    }

    private boolean pressed(Hit h) { return down == h; }

    private void button(Canvas c, Hit h, float radius) {
        fill.setColor(pressed(h) ? Palette.PRESS : card());
        c.drawRoundRect(h.box, X(radius), X(radius), fill);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float ex = e.getX(), ey = e.getY() - X(oy);   // in the page's own (lifted) coordinates
        if (side.touch(e, ex, ey)) { invalidate(); return true; }
        float x = ex / k, y = ey / k;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = null;
                for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).box.contains(ex, ey)) { down = hits.get(i); break; }
                dragList = 0; dragged = false; y0 = y;
                if (page == 1 && !keypad && y > LIST_TOP - 8f) {
                    if (x >= 540f && x < 900f) { dragList = 1; scroll0 = catScroll; }
                    else if (x >= 920f) { dragList = 2; scroll0 = chScroll; }
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragList != 0 && (dragged || Math.abs(y - y0) > 12f)) {
                    dragged = true;
                    down = null;
                    if (dragList == 1) catScroll = clamp(scroll0 - (y - y0), s.categories.size() + 1, CAT_ROW);
                    else chScroll = clamp(scroll0 - (y - y0), Sxm.inCategory(s, category).size(), CH_ROW);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                Hit h = dragged ? null : down;
                down = null; dragList = 0;
                invalidate();
                if (h != null && h.box.contains(ex, ey)) h.run.run();
                return true;
            case MotionEvent.ACTION_CANCEL:
                down = null; dragList = 0;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    private static float clamp(float v, int rows, float row) {
        float max = Math.max(0f, LIST_TOP + rows * row + 8f - BOTTOM);
        return Math.max(0f, Math.min(max, v));
    }

    @Override protected void onDraw(Canvas c) {
        hits.clear();
        k = Math.min(getWidth() / DW, getHeight() / DH);
        tk = Screen.textK(k);
        oy = lift(getContext(), getHeight(), k);
        c.save();
        c.translate(0, X(oy));
        page(c);
        c.restore();
    }

    private void page(Canvas c) {
        side.draw(c, k, tk, barsTop(getHeight(), k, oy), SideColumn.SXM, Art.ink(img("ra_ic_favorite_on")));

        if (s.error != null) {
            txt(c, s.error, 1216f, 300f, 32f, sub(), Fonts.REGULAR, Paint.Align.CENTER, 1300f);
            return;
        }

        // Page switch: Now Playing | Channels, and the SiriusXM wordmark on the right.
        String[] pages = {"Now Playing", "Channels"};
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            Hit h = hit(540f + i * 250f, 24f, 236f, 76f, new Runnable() { @Override public void run() {
                page = idx; keypad = false; invalidate();
            } });
            boolean on = page == i && !keypad;
            fill.setColor(on ? Palette.ACCENT_DIM : pressed(h) ? Palette.PRESS : card());
            c.drawRoundRect(h.box, X(38f), X(38f), fill);
            txt(c, pages[i], 540f + i * 250f + 118f, 72f, 28f, on ? text() : sub(), on ? Fonts.SEMIBOLD : Fonts.REGULAR, Paint.Align.CENTER, 220f);
        }
        draw(c, "ra_ic_sxm_n", 1660f, 39f, 210f, 66f);

        if (keypad) drawKeypad(c);
        else if (page == 1) drawChannels(c);
        else drawNowPlaying(c);
    }

    private Bitmap art(int ch) { return s.art.get(ch); }

    private void artOrTile(Canvas c, RectF box, int ch, String name) {
        Bitmap b = art(ch);
        if (b != null) StationArt.image(c, box, b, bmp, 0xFF15212C);
        else StationArt.tile(c, box, ch > 0 ? String.valueOf(ch) : "--", ch == Sxm.PREVIEW ? "Preview" : "SiriusXM", getContext(), k);
    }

    private void drawNowPlaying(Canvas c) {
        RectF box = new RectF(X(560f), X(124f), X(800f), X(364f));
        if (s.album != null && s.albumChannel == s.current) StationArt.image(c, box, s.album, bmp, 0xFF15212C);
        else artOrTile(c, box, s.current, s.name);   // no album art: the channel's logo

        float x = 840f;
        boolean preview = s.current == Sxm.PREVIEW;
        String line = s.current > 0 ? dev.ccnc.common.Lang.f("Channel {}", s.current) : "SiriusXM";
        if (!s.categoryName.isEmpty() && !preview) line += "  ·  " + s.categoryName;
        txt(c, line, x, 156f, 28f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 1040f);
        String name = !s.name.isEmpty() ? dev.ccnc.common.Lang.asIs(s.name) : preview ? "SiriusXM Preview" : s.current > 0 ? dev.ccnc.common.Lang.f("Channel {}", s.current) : "";
        txt(c, name, x, 216f, 52f, text(), Fonts.SEMIBOLD, Paint.Align.LEFT, 1040f);
        txt(c, dev.ccnc.common.Lang.asIs(s.artist), x, 272f, 34f, text(), Fonts.REGULAR, Paint.Align.LEFT, 1040f);
        txt(c, dev.ccnc.common.Lang.asIs(s.title), x, 314f, 30f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 1040f);

        String problem = Sxm.problem(s);
        if (problem == null && preview && s.subscription == 0) problem = "You're listening to the free SiriusXM Preview. Subscribe to hear every channel.";
        if (problem == null && s.subscription == 0) problem = "Your radio isn't subscribed to SiriusXM. SiriusXM Preview is on channel 1.";
        if (problem != null) txt(c, problem, x, 358f, 26f, Palette.ACCENT, Fonts.REGULAR, Paint.Align.LEFT, 1040f);

        // Controls: previous / next channel, favourite, channel keypad.
        float ry = 392f;
        Hit prev = hit(x, ry, 120f, 100f, new Runnable() { @Override public void run() { int n = Sxm.step(s, false); if (n > 0) actions.tuneSxm(n); } });
        Hit next = hit(x + 136f, ry, 120f, 100f, new Runnable() { @Override public void run() { int n = Sxm.step(s, true); if (n > 0) actions.tuneSxm(n); } });
        Hit fav = hit(x + 300f, ry, 120f, 100f, new Runnable() { @Override public void run() { actions.favoriteSxm(); } });
        Hit key = hit(x + 436f, ry, 240f, 100f, new Runnable() { @Override public void run() { keypad = true; typed = ""; invalidate(); } });
        button(c, prev, 24f); button(c, next, 24f); button(c, fav, 24f); button(c, key, 24f);
        draw(c, pressed(prev) ? "ra_ic_tune_prev_01_p" : "ra_ic_tune_prev_01_n", x + 25f, ry + 15f, 70f, 70f);
        draw(c, pressed(next) ? "ra_ic_tune_next_01_p" : "ra_ic_tune_next_01_n", x + 161f, ry + 15f, 70f, 70f);
        draw(c, actions.isFavoriteSxm(s.current) ? "ra_ic_favorite_on" : "ra_ic_favorite_off", x + 330f, ry + 20f, 60f, 60f);
        drawDialpad(c, x + 466f, ry + 26f, 48f);
        txt(c, "Channel", x + 532f, ry + 61f, 28f, text(), Fonts.SEMIBOLD, Paint.Align.LEFT, 140f);
    }

    /** A 3 x 3 dot grid (keypad) in the theme's ink. */
    private void drawDialpad(Canvas c, float l, float t, float size) {
        fill.setColor(text());
        float g = size / 3f;
        for (int r = 0; r < 3; r++) for (int q = 0; q < 3; q++)
            c.drawCircle(X(l + g * q + g / 2f), X(t + g * r + g / 2f), X(g * 0.2f), fill);
    }

    private void drawChannels(Canvas c) {
        // Categories (All Channels first).
        catScroll = clamp(catScroll, s.categories.size() + 1, CAT_ROW);
        c.save();
        c.clipRect(X(530f), X(LIST_TOP - 8f), X(910f), getHeight());
        for (int i = -1; i < s.categories.size(); i++) {
            final int id = i < 0 ? -1 : s.categories.get(i).id;
            String name = i < 0 ? "All Channels" : s.categories.get(i).name;
            float t = LIST_TOP + (i + 1) * CAT_ROW - catScroll;
            if (t + CAT_ROW < LIST_TOP - 8f || t > (oy > 0f ? getHeight() / k - oy : DH)) continue;   // lifted: rows run on to the bars
            Hit h = hit(540f, t, 360f, CAT_ROW - 8f, new Runnable() { @Override public void run() {
                category = id; chScroll = 0; invalidate();
            } });
            boolean on = category == id;
            fill.setColor(on ? Palette.ACCENT_DIM : pressed(h) ? Palette.PRESS : 0x00000000);
            c.drawRoundRect(h.box, X(12f), X(12f), fill);
            txt(c, name, 564f, t + 46f, 28f, on ? text() : sub(), on ? Fonts.SEMIBOLD : Fonts.REGULAR, Paint.Align.LEFT, 320f);
        }
        c.restore();

        // Channels of the category.
        List<Sxm.Channel> list = Sxm.inCategory(s, category);
        chScroll = clamp(chScroll, list.size(), CH_ROW);
        c.save();
        c.clipRect(X(916f), X(LIST_TOP - 8f), getWidth(), getHeight());
        for (int i = 0; i < list.size(); i++) {
            final Sxm.Channel ch = list.get(i);
            float t = LIST_TOP + i * CH_ROW - chScroll;
            if (t + CH_ROW < LIST_TOP - 8f || t > (oy > 0f ? getHeight() / k - oy : DH)) continue;
            Hit h = hit(920f, t, 972f, CH_ROW - 8f, new Runnable() { @Override public void run() { actions.tuneSxm(ch.number); } });
            boolean on = ch.number == s.current;
            fill.setColor(on ? Palette.ACCENT_DIM : pressed(h) ? Palette.PRESS : 0x00000000);
            c.drawRoundRect(h.box, X(12f), X(12f), fill);
            artOrTile(c, new RectF(X(932f), X(t + 8f), X(1004f), X(t + 80f)), ch.number, ch.name);
            txt(c, String.valueOf(ch.number), 1030f, t + 42f, 30f, text(), Fonts.NUMERIC_SEMIBOLD, Paint.Align.LEFT, 90f);
            txt(c, dev.ccnc.common.Lang.asIs(ch.name), 1110f, t + 42f, 30f, text(), Fonts.SEMIBOLD, Paint.Align.LEFT, 640f);
            String song = ch.artist.isEmpty() ? ch.title : ch.title.isEmpty() ? ch.artist : ch.artist + " – " + ch.title;
            boolean out = !ch.subscribed && ch.number != Sxm.PREVIEW;
            txt(c, out ? "Not in your subscription" : dev.ccnc.common.Lang.asIs(song), 1030f, t + 76f, 24f, sub(), Fonts.REGULAR, Paint.Align.LEFT, 820f);
            if (actions.isFavoriteSxm(ch.number)) draw(c, "ra_ic_favorite_on", 1820f, t + 22f, 44f, 44f);
        }
        c.restore();
        if (list.isEmpty()) txt(c, s.live ? "Loading the channel lineup…" : "Connecting to SiriusXM…", 1400f, 280f, 30f, sub(), Fonts.REGULAR, Paint.Align.CENTER, 900f);
    }

    private void drawKeypad(Canvas c) {
        // Typed channel and what it is.
        RectF shown = new RectF(X(560f), X(124f), X(1060f), X(236f));
        fill.setColor(card());
        c.drawRoundRect(shown, X(20f), X(20f), fill);
        txt(c, typed.isEmpty() ? "Channel" : typed, 810f, 202f, typed.isEmpty() ? 40f : 64f, typed.isEmpty() ? sub() : text(),
                typed.isEmpty() ? Fonts.REGULAR : Fonts.NUMERIC_SEMIBOLD, Paint.Align.CENTER, 460f);
        String what = "";
        Sxm.Channel ch = typed.isEmpty() ? null : Sxm.find(s, Integer.parseInt(typed));
        if (!typed.isEmpty()) what = ch != null ? ch.name : s.channels.isEmpty() ? "" : "No such channel.";
        txt(c, what, 810f, 280f, 30f, ch != null ? text() : sub(), Fonts.REGULAR, Paint.Align.CENTER, 480f);
        if (ch != null) artOrTile(c, new RectF(X(745f), X(306f), X(875f), X(436f)), ch.number, ch.name);

        // 3 x 4 keys.
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "Clear", "0", "Go"};
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            float l = 1120f + (i % 3) * 196f, t = 120f + (i / 3) * 96f;
            Hit h = hit(l, t, 184f, 88f, new Runnable() { @Override public void run() { press(key); } });
            boolean go = key.equals("Go");
            boolean dim = go && (typed.isEmpty() || (!s.channels.isEmpty() && Sxm.find(s, Integer.parseInt(typed)) == null));
            fill.setColor(pressed(h) ? Palette.PRESS : go && !dim ? Palette.ACCENT_DIM : card());
            c.drawRoundRect(h.box, X(20f), X(20f), fill);
            boolean digit = key.length() == 1;
            txt(c, key.equals("Clear") ? "Clear Number" : key, l + 92f, t + (digit ? 60f : 55f), digit ? 44f : 30f, dim ? sub() : text(),
                    digit ? Fonts.NUMERIC_SEMIBOLD : Fonts.SEMIBOLD, Paint.Align.CENTER, 170f);
        }
    }

    private void press(String key) {
        if (key.equals("Clear")) typed = "";
        else if (key.equals("Go")) {
            if (typed.isEmpty()) return;
            int n = Integer.parseInt(typed);
            if (!s.channels.isEmpty() && Sxm.find(s, n) == null) return;
            actions.tuneSxm(n);
            keypad = false; typed = ""; page = 0;
        } else if (typed.length() < 3 && !(typed.isEmpty() && key.equals("0"))) typed += key;
        invalidate();
    }
}
