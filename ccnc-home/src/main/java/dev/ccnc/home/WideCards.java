package dev.ccnc.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;

/**
 * The two-column cards of the app pages: Map (a live map with Home and Work; the picture is MapPane's) and Media (what is
 * playing from any source, its cover, and previous / play / next).
 */
final class WideCards {
    static final String MAP = Slots.MAP, MEDIA = Slots.MEDIA;
    /** What a point on a card is. */
    static final int CARD = 0, LEFT = 1, MIDDLE = 2, RIGHT = 3;
    static final int HOME = LEFT, WORK = RIGHT, PREVIOUS = LEFT, PLAY = MIDDLE, NEXT = RIGHT;

    static boolean is(String kind) { return MAP.equals(kind) || MEDIA.equals(kind); }
    static int span(AppRepo.Entry e) { return is(e.widget) ? 2 : 1; }

    private final Context ctx;
    private final float dp;
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG), sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            pic = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF tmp = new RectF();
    private final Path path = new Path(), clip = new Path();
    private final Matrix m = new Matrix();

    // Media
    private String mTitle, mArtist, mSource = "";
    private Bitmap art, wash;
    private boolean playing, live, off;
    private long position = -1, duration = -1, overrideUntil;
    private boolean playOverride;
    // Map
    private String place = "", heading;
    private boolean places;

    WideCards(Context c, Typeface bold, Typeface regular) {
        ctx = c;
        dp = c.getResources().getDisplayMetrics().density;
        title.setTypeface(bold);
        sub.setTypeface(regular);
        line.setStyle(Paint.Style.STROKE);
    }

    /** True when the Media card looks different now. */
    boolean setMedia(NowPlaying n) {
        boolean has = n != null && n.valid && n.title != null;
        String t = has ? n.title : null, a = has ? n.artist : null, s = has ? VolumeOsdService.sourceName(n.action) : "";
        Bitmap b = has ? n.art : null;
        boolean l = has && n.action.contains("radio"), p = has && n.playing(), o = l && !p;
        long pos = has && !l ? n.position : -1, dur = has && !l ? n.duration : -1;
        boolean same = TextUtils.equals(t, mTitle) && TextUtils.equals(a, mArtist) && s.equals(mSource) && b == art
                && l == live && p == playing && o == off && pos / 1000 == position / 1000 && dur == duration;
        if (b != art) { art = b; wash = b == null ? null : wash(b); }
        mTitle = t; mArtist = a; mSource = s; live = l; playing = p; off = o; position = pos; duration = dur;
        return !same;
    }

    /** @param heading where the phone's route goes, or null; @param places Home and Work can be used */
    boolean setMap(String place, String heading, boolean places) {
        boolean same = TextUtils.equals(place, this.place) && TextUtils.equals(heading, this.heading) && places == this.places;
        this.place = place == null ? "" : place; this.heading = heading; this.places = places;
        return !same;
    }

    /** Playing, as the button shows it: just after a tap, what the tap asked for (the feed takes a moment). */
    private boolean playingNow() { return SystemClock.uptimeMillis() < overrideUntil ? playOverride : playing; }
    void playTapped() { playOverride = !playingNow(); overrideUntil = SystemClock.uptimeMillis() + 2500; }

    boolean hasMedia() { return mTitle != null; }

    // ---- layout, shared by drawing and touch ----

    private float pad(RectF r) { return Math.min(24f * dp, r.width() * 0.07f); }
    private float radius(RectF r) { return Math.min(27f * dp, r.width() * 0.08f); }

    /** Middle of button {@code b} in {@code out}; false when the card has no such button now. */
    private boolean button(String kind, RectF r, int b, float[] out) {
        float p = pad(r), rad = radius(r);
        out[1] = r.bottom - p - rad;
        if (MAP.equals(kind)) {
            if (!places || b == MIDDLE) return false;
            out[0] = r.right - p - rad - (b == HOME ? 2 * rad + 12f * dp : 0);
            return true;
        }
        if (mTitle == null || b == PLAY && live) return false;
        out[0] = r.centerX() + (b == PREVIOUS ? -1 : b == NEXT ? 1 : 0) * (live ? 1.7f : 2.9f) * rad;
        return true;
    }

    private final float[] at = new float[2];

    /** What is under the point: CARD, or one of the card's buttons. */
    int hit(String kind, RectF r, float x, float y) {
        float rad = radius(r) * 1.25f;
        for (int b = LEFT; b <= RIGHT; b++)
            if (button(kind, r, b, at) && Math.hypot(x - at[0], y - at[1]) <= rad) return b;
        return CARD;
    }

    // ---- drawing ----

    /** @param pressed what is held down (a button or CARD), or -1 */
    void draw(Canvas c, RectF r, String kind, int pressed) {
        Theme t = Theme.current;
        fill.setShader(CardView.panel(t, r.top, r.bottom));
        fill.setColor(0xFFFFFFFF);
        CardView.box(c, r, 14f * dp, dp, fill);
        fill.setShader(null);
        if (MEDIA.equals(kind)) media(c, r, t, pressed);
        else { roads(c, r, t); mapText(c, r, t.title, t.subtitle, t.light, pressed); }
        frame(c, r, t, pressed);
    }

    /** The Map card's texts and buttons over the live picture. */
    void overMap(Canvas c, RectF r, int pressed) {
        CardView.box(clip, r, 14f * dp, dp);
        c.save();
        c.clipPath(clip);
        fill.setShader(new LinearGradient(0, r.top + r.height() * 0.55f, 0, r.bottom, 0x00000000, 0xD9000000, Shader.TileMode.CLAMP));
        c.drawRect(r.left, r.top + r.height() * 0.55f, r.right, r.bottom, fill);
        fill.setShader(null);
        c.restore();
        mapText(c, r, 0xFFFFFFFF, 0xD9FFFFFF, false, pressed);
        frame(c, r, Theme.current, pressed);
    }

    private void frame(Canvas c, RectF r, Theme t, int pressed) {
        if (pressed == CARD) { fill.setColor(t.press); CardView.box(c, r, 14f * dp, dp, fill); }
        line.setStrokeWidth(Math.max(1f, dp * 0.75f));
        line.setColor(t.border);
        tmp.set(r);
        tmp.inset(line.getStrokeWidth() / 2, line.getStrokeWidth() / 2);
        CardView.box(c, tmp, 14f * dp, dp, line);
    }

    private void media(Canvas c, RectF r, Theme t, int pressed) {
        float p = pad(r), rad = radius(r);
        int ink = t.title, dim = t.subtitle;
        boolean light = t.light;
        if (wash != null) {   // the cover's own colours, soft and darkened, behind everything
            CardView.box(clip, r, 14f * dp, dp);
            c.save();
            c.clipPath(clip);
            cover(c, wash, r);
            c.drawColor(0x80000000);
            c.restore();
            ink = 0xFFFFFFFF; dim = 0xD9FFFFFF; light = false;
        }
        title.setColor(ink);
        sub.setColor(dim);
        float size = Math.min(r.height() * 0.42f, r.width() * 0.38f);
        RectF a = new RectF(r.left + p, r.top + p, r.left + p + size, r.top + p + size);
        if (art != null) {
            clip.reset();
            clip.addRoundRect(a, 10f * dp, 10f * dp, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            cover(c, art, a);
            c.restore();
        } else {
            fill.setColor(light ? 0x14000000 : 0x1FFFFFFF);
            c.drawRoundRect(a, 10f * dp, 10f * dp, fill);
            Icons.draw(c, live ? Icons.Kind.RADIO : Icons.Kind.MEDIA, a.centerX(), a.centerY(), size * 0.5f, ink);
        }
        float x = a.right + 18f * dp, avail = r.right - p - x;
        sub.setTextSize(15f * dp);
        title.setTextSize(23f * dp);
        if (mTitle == null) {
            text(c, dev.ccnc.common.Lang.t("Media"), title, x, a.centerY() - 2f * dp, avail);
            text(c, dev.ccnc.common.Lang.t("Not Playing"), sub, x, a.centerY() + 22f * dp, avail);
            return;
        }
        text(c, dev.ccnc.common.Lang.t(mSource), sub, x, a.top + 15f * dp, avail);
        float y = a.top + 48f * dp;
        y = twoLines(c, mTitle, x, y, avail);
        sub.setTextSize(18f * dp);
        String second = !off ? mArtist : mSource.equals("SiriusXM") ? dev.ccnc.common.Lang.t("Radio Off") : dev.ccnc.common.Lang.f("{} Off", mSource);
        if (!TextUtils.isEmpty(second)) text(c, second, sub, x, y + 27f * dp, avail);

        float by = r.bottom - p - rad;
        if (duration > 0 && position >= 0) {
            float py = (a.bottom + by - rad) / 2f, w = r.width() - 2 * p, h = 2f * dp;
            fill.setColor(ink & 0x00FFFFFF | 0x40000000);
            tmp.set(r.left + p, py - h, r.left + p + w, py + h);
            c.drawRoundRect(tmp, h, h, fill);
            fill.setColor(ink);
            tmp.right = tmp.left + w * Math.min(1f, position / (float) duration);
            c.drawRoundRect(tmp, h, h, fill);
        }
        for (int b = PREVIOUS; b <= NEXT; b++) if (button(MEDIA, r, b, at)) {
            disc(c, at[0], at[1], rad, ink, pressed == b);
            float s = rad * 0.42f;
            fill.setColor(ink);
            if (b == PLAY && playingNow()) {
                c.drawRect(at[0] - s * 0.8f, at[1] - s, at[0] - s * 0.25f, at[1] + s, fill);
                c.drawRect(at[0] + s * 0.25f, at[1] - s, at[0] + s * 0.8f, at[1] + s, fill);
            } else if (b == PLAY) triangle(c, at[0] + s * 0.15f, at[1], s * 1.1f, 1);
            else {
                int d = b == NEXT ? 1 : -1;
                triangle(c, at[0] - d * s * 0.25f, at[1], s, d);
                c.drawRect(Math.min(at[0] + d * s * 0.7f, at[0] + d * s), at[1] - s, Math.max(at[0] + d * s * 0.7f, at[0] + d * s), at[1] + s, fill);
            }
        }
    }

    private void mapText(Canvas c, RectF r, int ink, int dim, boolean light, int pressed) {
        float p = pad(r), rad = radius(r), right = r.right - p;
        for (int b : new int[]{HOME, WORK}) if (button(MAP, r, b, at)) {
            disc(c, at[0], at[1], rad, ink, pressed == b);
            if (b == HOME) house(c, at[0], at[1], rad * 0.46f, ink); else office(c, at[0], at[1], rad * 0.46f, ink);
            right = Math.min(right, at[0] - rad - 14f * dp);
        }
        title.setColor(ink);
        sub.setColor(dim);
        title.setTextSize(23f * dp);
        sub.setTextSize(17f * dp);
        float x = r.left + p, avail = right - x, y = r.bottom - p - 6f * dp;
        String s = heading != null ? dev.ccnc.common.Lang.f("To {}", dev.ccnc.common.Lang.asIs(heading)) : place.isEmpty() ? "" : dev.ccnc.common.Lang.f("Near {}", dev.ccnc.common.Lang.asIs(place));
        if (!s.isEmpty()) { text(c, s, sub, x, y, avail); y -= 26f * dp; }
        text(c, dev.ccnc.common.Lang.t("Map"), title, x, y, avail);
    }

    /** The Map card without a picture: a few streets in the theme's ink, and where you are. */
    private void roads(Canvas c, RectF r, Theme t) {
        CardView.box(clip, r, 14f * dp, dp);
        c.save();
        c.clipPath(clip);
        float w = r.width(), h = r.height();
        line.setColor(t.title & 0x00FFFFFF | 0x1A000000);
        float[][] road = {{-0.1f, 0.30f, 0.45f, 0.22f, 1.1f, 0.38f, 12}, {0.22f, -0.1f, 0.30f, 0.45f, 0.18f, 1.1f, 9},
                {0.72f, -0.1f, 0.62f, 0.40f, 0.80f, 1.1f, 16}, {-0.1f, 0.66f, 0.50f, 0.52f, 1.1f, 0.62f, 9}, {0.45f, -0.1f, 0.48f, 0.3f, 0.42f, 0.6f, 5}};
        for (float[] q : road) {
            line.setStrokeWidth(q[6] * dp);
            path.reset();
            path.moveTo(r.left + q[0] * w, r.top + q[1] * h);
            path.quadTo(r.left + q[2] * w, r.top + q[3] * h, r.left + q[4] * w, r.top + q[5] * h);
            c.drawPath(path, line);
        }
        c.restore();
        float cx = r.centerX(), cy = r.top + h * 0.40f, s = Math.min(w, h) * 0.075f;
        fill.setColor(t.accent() & 0x00FFFFFF | 0x33000000);
        c.drawCircle(cx, cy, s * 2f, fill);
        fill.setColor(t.accent() | 0xFF000000);
        path.reset();
        path.moveTo(cx, cy - s);
        path.lineTo(cx + s * 0.8f, cy + s * 0.85f);
        path.lineTo(cx, cy + s * 0.45f);
        path.lineTo(cx - s * 0.8f, cy + s * 0.85f);
        path.close();
        c.drawPath(path, fill);
    }

    private void disc(Canvas c, float x, float y, float rad, int ink, boolean down) {
        fill.setColor(ink & 0x00FFFFFF | (down ? 0x66000000 : 0x2B000000));
        c.drawCircle(x, y, rad, fill);
    }

    private void triangle(Canvas c, float x, float y, float s, int dir) {
        path.reset();
        path.moveTo(x - dir * s * 0.8f, y - s);
        path.lineTo(x + dir * s * 0.8f, y);
        path.lineTo(x - dir * s * 0.8f, y + s);
        path.close();
        c.drawPath(path, fill);
    }

    private void house(Canvas c, float x, float y, float s, int ink) {
        line.setColor(ink);
        line.setStrokeWidth(2f * dp);
        path.reset();
        path.moveTo(x - s * 1.1f, y - s * 0.05f);
        path.lineTo(x, y - s);
        path.lineTo(x + s * 1.1f, y - s * 0.05f);
        path.moveTo(x - s * 0.75f, y - s * 0.3f);
        path.lineTo(x - s * 0.75f, y + s * 0.9f);
        path.lineTo(x + s * 0.75f, y + s * 0.9f);
        path.lineTo(x + s * 0.75f, y - s * 0.3f);
        c.drawPath(path, line);
    }

    private void office(Canvas c, float x, float y, float s, int ink) {
        line.setColor(ink);
        line.setStrokeWidth(2f * dp);
        tmp.set(x - s, y - s * 0.45f, x + s, y + s * 0.85f);
        c.drawRoundRect(tmp, 2.5f * dp, 2.5f * dp, line);
        path.reset();
        path.moveTo(x - s * 0.4f, y - s * 0.45f);
        path.lineTo(x - s * 0.4f, y - s * 0.9f);
        path.lineTo(x + s * 0.4f, y - s * 0.9f);
        path.lineTo(x + s * 0.4f, y - s * 0.45f);
        path.moveTo(x - s, y + s * 0.1f);
        path.lineTo(x + s, y + s * 0.1f);
        c.drawPath(path, line);
    }

    /** {@code b} filling {@code r}, its middle kept. */
    private void cover(Canvas c, Bitmap b, RectF r) {
        float s = Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
        m.setScale(s, s);
        m.postTranslate(r.centerX() - b.getWidth() * s / 2f, r.centerY() - b.getHeight() * s / 2f);
        c.drawBitmap(b, m, pic);
    }

    /** A cover reduced to a few soft colours (4.4 has no cheap blur): down to a handful of pixels and smoothly up again. */
    private static Bitmap wash(Bitmap b) {
        try {
            Bitmap s = Bitmap.createScaledBitmap(b, 5, 5, true);
            for (int n = 10; n <= 80; n *= 2) s = Bitmap.createScaledBitmap(s, n, n, true);
            return s;
        } catch (Throwable t) { return null; }
    }

    private static void text(Canvas c, String s, TextPaint p, float x, float y, float avail) {
        float size = p.getTextSize(), w = p.measureText(s);
        if (w > avail) p.setTextSize(size * Math.max(0.8f, avail / w * 0.98f));
        c.drawText(TextUtils.ellipsize(s, p, avail, TextUtils.TruncateAt.END).toString(), x, y, p);
        p.setTextSize(size);
    }

    /** The title on one or two lines; the baseline of the last. */
    private float twoLines(Canvas c, String s, float x, float y, float avail) {
        if (title.measureText(s) <= avail) { c.drawText(s, x, y, title); return y; }
        int cut = title.breakText(s, true, avail, null), space = s.lastIndexOf(' ', cut);
        if (space <= 0) { text(c, s, title, x, y, avail); return y; }
        c.drawText(s.substring(0, space), x, y, title);
        y += title.getTextSize() * 1.2f;
        c.drawText(TextUtils.ellipsize(s.substring(space + 1), title, avail, TextUtils.TruncateAt.END).toString(), x, y, title);
        return y;
    }
}
