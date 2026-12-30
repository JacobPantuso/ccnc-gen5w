package dev.ccnc.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * The feature cards on Welcome and What's New ({@link Intro}). They belong to one release: change {@link #RELEASE} and
 * {@link #ALL} together. Any other version shows no cards, so an old list can't pass for news.
 */
final class Highlights {
    /** The release these are from; its own fixes (2.1.2.2.x) would show them too. */
    static final String RELEASE = "2.1.2.2";
    static final int MAX = 6;
    static final int FAN = 0, WIDGETS = 1, GAUGE = 2, CONTRAST = 3, CLOCK = 4, GLOBE = 5, STAR = 6;

    final String title, text;
    final int icon, from, to;
    final boolean drive;   // only on a car with ccNC's drive mode popup

    private Highlights(int icon, int from, int to, boolean drive, String title, String text) {
        this.icon = icon; this.from = from; this.to = to; this.drive = drive; this.title = title; this.text = text;
    }

    /** Most important first; the first {@link #MAX} that fit the car show. */
    private static final Highlights[] ALL = {
            new Highlights(FAN, 0xFF5CC3FF, 0xFF1F7BF0, false, "New Climate Screen", "One-tap air flow and a fan slider"),
            new Highlights(WIDGETS, 0xFF34D27B, 0xFF139E55, false, "Bigger Widgets", "Two-column Map and Media"),
            new Highlights(GAUGE, 0xFFFF8A5C, 0xFFF0442E, true, "Drive Mode Popup", "A new animation for each mode"),
            new Highlights(CONTRAST, 0xFFA98BFA, 0xFF6D4BE0, false, "Kia Card Style", "Cut corners, pastel art, and line icons"),
            new Highlights(CLOCK, 0xFFFFB63D, 0xFFFF8A00, false, "Climate Automations", "New triggers, conditions, and actions"),
            new Highlights(GLOBE, 0xFFFF6B8F, 0xFFF0315F, false, "Spanish and French", "Now across much more of ccNC"),
            new Highlights(STAR, 0xFF6B7280, 0xFF3A404A, false, "Radio Favorites", "Keep them beside the current station"),
    };

    static List<Highlights> of(String version, boolean drive) {
        List<Highlights> out = new ArrayList<Highlights>();
        if (version == null || !(version.equals(RELEASE) || version.startsWith(RELEASE + "."))) return out;
        for (Highlights h : ALL) if ((drive || !h.drive) && out.size() < MAX) out.add(h);
        return out;
    }

    /** The card's icon: a white drawing on a coloured rounded square. */
    static final class Icon extends View {
        private final Highlights h;
        private final Paint tile = new Paint(Paint.ANTI_ALIAS_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path path = new Path();

        Icon(Context c, Highlights h) {
            super(c);
            this.h = h;
            p.setColor(0xFFFFFFFF);
            p.setStrokeWidth(2f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onSizeChanged(int w, int ht, int ow, int oh) {
            tile.setShader(new LinearGradient(0, 0, 0, ht, h.from, h.to, Shader.TileMode.CLAMP));
        }

        @Override protected void onDraw(Canvas c) {
            float s = getWidth();
            r.set(0, 0, s, s);
            c.drawRoundRect(r, s * 0.27f, s * 0.27f, tile);
            c.save();
            c.translate(s * 0.2f, s * 0.2f);
            c.scale(s * 0.6f / 24, s * 0.6f / 24);   // the drawings are on a 24 x 24 grid
            path.reset();
            p.setStyle(Paint.Style.FILL);
            switch (h.icon) {
                case CLOCK:
                    p.setStyle(Paint.Style.STROKE);
                    c.drawCircle(12, 12, 10, p);
                    path.moveTo(12, 6); path.lineTo(12, 12.5f); path.lineTo(16, 15);
                    c.drawPath(path, p);
                    break;
                case CONTRAST:
                    r.set(2, 2, 22, 22);
                    c.drawArc(r, 90, 180, true, p);
                    p.setStyle(Paint.Style.STROKE);
                    c.drawCircle(12, 12, 10, p);
                    break;
                case STAR:
                    for (int i = 0; i < 10; i++) {
                        double a = Math.PI * i / 5 - Math.PI / 2;
                        float k = i % 2 == 0 ? 11.5f : 5f, x = 12 + k * (float) Math.cos(a), y = 12.8f + k * (float) Math.sin(a);
                        if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                    }
                    path.close();
                    c.drawPath(path, p);
                    break;
                case FAN:
                    for (int i = 0; i < 4; i++) {
                        c.save();
                        c.rotate(i * 90, 12, 12);
                        oval(c, 14.2f, 5.6f, 3.4f, 4.6f);
                        c.restore();
                    }
                    break;
                case WIDGETS:   // a two-column card over two small ones
                    round(c, 2, 3, 22, 12.5f); round(c, 2, 14.5f, 11, 21); round(c, 13, 14.5f, 22, 21);
                    break;
                case GAUGE:
                    p.setStyle(Paint.Style.STROKE);
                    r.set(2, 3.5f, 22, 23.5f);
                    c.drawArc(r, 160, 220, false, p);
                    c.drawLine(12, 14, 16.5f, 8.5f, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(12, 14, 2.2f, p);
                    break;
                case GLOBE:
                    p.setStyle(Paint.Style.STROKE);
                    c.drawCircle(12, 12, 10, p);
                    r.set(7.5f, 2, 16.5f, 22);
                    c.drawOval(r, p);
                    c.drawLine(2, 12, 22, 12, p);
                    break;
            }
            c.restore();
        }

        private void round(Canvas c, float l, float t, float rt, float b) {
            r.set(l, t, rt, b);
            c.drawRoundRect(r, 2.2f, 2.2f, p);
        }

        private void oval(Canvas c, float x, float y, float rx, float ry) {
            r.set(x - rx, y - ry, x + rx, y + ry);
            c.drawOval(r, p);
        }
    }
}
