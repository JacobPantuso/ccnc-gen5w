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
    /** The release these are from; its fixes (2.1.2.1) show them too. */
    static final String RELEASE = "2.1.2";
    static final int MAX = 6;
    static final int PAW = 0, BOLT = 1, PHONE = 2, CLOCK = 3, CONTRAST = 4, STAR = 5, FAN = 6, SUN = 7;

    final String title, text;
    final int icon, from, to;
    final boolean ev;   // only on a car with the stock EV app, as the features themselves

    private Highlights(int icon, int from, int to, boolean ev, String title, String text) {
        this.icon = icon; this.from = from; this.to = to; this.ev = ev; this.title = title; this.text = text;
    }

    /** Most important first; the first {@link #MAX} that fit the car show. */
    private static final Highlights[] ALL = {
            new Highlights(PAW, 0xFFE0A35C, 0xFFB9702F, true, "Dog Mode", "Keeps the climate on while parked"),
            new Highlights(BOLT, 0xFF34D27B, 0xFF139E55, true, "Charging Screen", "Battery, time, and power at a glance"),
            new Highlights(PHONE, 0xFF5CC3FF, 0xFF1F7BF0, false, "Redesigned Calling", "New incoming and in-call screens"),
            new Highlights(CLOCK, 0xFFFFB63D, 0xFFFF8A00, false, "Improved Automation", "60+ new actions and live weather"),
            new Highlights(CONTRAST, 0xFFA98BFA, 0xFF6D4BE0, false, "Enhanced Themes", "New color schemes, hooks, and styles"),
            new Highlights(STAR, 0xFF6B7280, 0xFF3A404A, false, "Smarter Buttons", "Star shortcuts and a new hold action"),
            new Highlights(FAN, 0xFFFF8A5C, 0xFFF0442E, false, "Faster Climate", "Quicker popup, more reliable taps"),
            new Highlights(SUN, 0xFFFF6B8F, 0xFFF0315F, false, "Auto Daylight Saving", "Turn it on in Date & Time"),
    };

    static List<Highlights> of(String version, boolean ev) {
        List<Highlights> out = new ArrayList<Highlights>();
        if (version == null || !(version.equals(RELEASE) || version.startsWith(RELEASE + "."))) return out;
        for (Highlights h : ALL) if ((ev || !h.ev) && out.size() < MAX) out.add(h);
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
                case PAW:
                    oval(c, 4.4f, 10.5f, 2.1f, 2.8f); oval(c, 9f, 5.6f, 2.2f, 3f);
                    oval(c, 15f, 5.6f, 2.2f, 3f); oval(c, 19.6f, 10.5f, 2.1f, 2.8f);
                    path.moveTo(12, 11);
                    path.cubicTo(15.5f, 11, 18.5f, 15, 18.5f, 18);
                    path.cubicTo(18.5f, 21, 15.5f, 21.5f, 12, 20.6f);
                    path.cubicTo(8.5f, 21.5f, 5.5f, 21, 5.5f, 18);
                    path.cubicTo(5.5f, 15, 8.5f, 11, 12, 11);
                    c.drawPath(path, p);
                    break;
                case BOLT:
                    path.moveTo(13.5f, 1.5f); path.lineTo(4.5f, 13.5f); path.lineTo(11, 13.5f);
                    path.lineTo(10, 22.5f); path.lineTo(19.5f, 10); path.lineTo(12.7f, 10);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case PHONE:
                    path.moveTo(6.6f, 10.8f);
                    path.rCubicTo(1.4f, 2.8f, 3.8f, 5.1f, 6.6f, 6.6f);
                    path.rLineTo(2.2f, -2.2f);
                    path.rCubicTo(.3f, -.3f, .7f, -.4f, 1f, -.2f);
                    path.rCubicTo(1.1f, .4f, 2.3f, .6f, 3.6f, .6f);
                    path.rCubicTo(.6f, 0, 1, .4f, 1, 1);
                    path.lineTo(21, 20);
                    path.rCubicTo(0, .6f, -.4f, 1, -1, 1);
                    path.cubicTo(10.6f, 21, 3, 13.4f, 3, 4);
                    path.rCubicTo(0, -.6f, .4f, -1, 1, -1);
                    path.rLineTo(3.5f, 0);
                    path.rCubicTo(.6f, 0, 1, .4f, 1, 1);
                    path.rCubicTo(0, 1.2f, .2f, 2.4f, .6f, 3.6f);
                    path.rCubicTo(.1f, .3f, 0, .7f, -.2f, 1);
                    path.close();
                    c.drawPath(path, p);
                    break;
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
                case SUN:
                    c.drawCircle(12, 12, 4.6f, p);
                    p.setStyle(Paint.Style.STROKE);
                    for (int i = 0; i < 8; i++) {
                        c.save();
                        c.rotate(i * 45, 12, 12);
                        c.drawLine(12, 1.5f, 12, 4, p);
                        c.restore();
                    }
                    break;
            }
            c.restore();
        }

        private void oval(Canvas c, float x, float y, float rx, float ry) {
            r.set(x - rx, y - ry, x + rx, y + ry);
            c.drawOval(r, p);
        }
    }
}
