package dev.ccnc.ev;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

import dev.ccnc.common.Charge;
import dev.ccnc.common.ChargeLog;
import dev.ccnc.common.ChargePage;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Lang;

/**
 * The second page of Charging Now on DC: power and battery level since the plug-in, side by side. In the design of
 * {@link ChargePage}, which it takes turns with: TOP to BOTTOM high, as wide as {@link #width} says. The caller draws
 * the cards ({@link #left}, {@link #right}). Everything is worked out in {@link #layout}, drawing allocates nothing.
 */
final class ChargeGraphs {
    private static final int POWER = 0xFF19C4F5, LEVEL = 0xFF35CF8E;
    private static final float M = 64, GAP = 36, PAD = 38, AXIS = 72;

    final RectF left = new RectF(), right = new RectF();
    private final Paint title, value, small, line = new Paint(Paint.ANTI_ALIAS_FLAG), area = new Paint(Paint.ANTI_ALIAS_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Plot power = new Plot(POWER), level = new Plot(LEVEL);
    private final boolean ko = Lang.korean();
    private int ink, soft, grid;
    private float w;
    private ChargeLog log;
    private Charge now = new Charge();

    private static final class Plot {
        final int colour;
        final Path path = new Path(), fill = new Path();
        final RectF box = new RectF();
        String head = "", value = "", peak = "", from = "", to = "";
        final String[] marks = new String[3];
        float endX, endY, peakX, peakY;
        boolean any;
        LinearGradient shade;
        Plot(int c) { colour = c; }
    }

    ChargeGraphs(Context c) {
        title = paint(c, Fonts.SEMIBOLD, 36); value = paint(c, Fonts.SEMIBOLD, 56); small = paint(c, Fonts.REGULAR, 28);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    private static Paint paint(Context c, int font, float size) {
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Fonts.get(c, font));
        t.setTextSize(size);
        return t;
    }

    void colors(int ink, int soft, int grid) { this.ink = ink; this.soft = soft; this.grid = grid; }

    void width(float width) { if (width != w) { w = width; layout(); } }

    void set(ChargeLog l, Charge c) { log = l; now = c; layout(); }

    /** Enough to draw a line of. */
    boolean ready() { return log != null && log.n >= 2; }

    private void layout() {
        if (w == 0 || !ready()) return;
        float cw = (w - 2 * M - GAP) / 2;
        left.set(M, ChargePage.TOP - 22, M + cw, ChargePage.BOTTOM + 8);
        right.set(left); right.offset(cw + GAP, 0);
        int peak = log.peak(), top = nice(peak < 0 ? 0 : log.power[peak] / 10f * 1.12f);
        plot(power, left, log.power, 10f, top, " kW");
        plot(level, right, log.level, 2f, 100, "%");
        power.head = ko ? "충전 출력" : Lang.part("Power");
        level.head = ko ? "배터리 잔량" : Lang.part("Battery Level");
        power.value = now.kw > 0 ? Charge.power(now.kw) : "";
        level.value = now.soc >= 0 ? now.soc + "%" : "";
        // The peak is worth a mark once the line has come down from it.
        power.peak = "";
        if (peak >= 0) {
            power.peakX = x(power.box, log.at[peak]); power.peakY = y(power.box, log.power[peak] / 10f, top);
            if (power.endX - power.peakX > 90) power.peak = Charge.power(log.power[peak] / 10f);
        }
    }

    /** The axis' end: a round number with a round half. */
    static int nice(float v) {
        for (int n : new int[]{20, 40, 60, 80, 100, 120, 160, 200, 240, 300, 360}) if (v <= n) return n;
        return 400;
    }

    private float x(RectF b, int sec) { return b.left + b.width() * sec / Math.max(60, log.last()); }
    private static float y(RectF b, float v, float top) { return b.bottom - b.height() * Math.min(1, v / top); }

    private void plot(Plot g, RectF card, int[] v, float unit, int top, String sign) {
        g.box.set(card.left + PAD + AXIS, card.top + 124, card.right - PAD, card.bottom - 74);
        g.path.rewind(); g.fill.rewind();
        g.any = false;
        float fromX = 0, px = 0;
        boolean open = false;
        for (int i = 0; i < log.n; i++) {
            if (v[i] <= 0) { if (open) close(g, fromX, px); open = false; continue; }   // not known then
            float x = x(g.box, log.at[i]), y = y(g.box, v[i] / unit, top);
            // The level goes on over a break in the recording, the power isn't known there.
            if (open && g == power && !log.joined(i)) { close(g, fromX, px); open = false; }
            if (open) { g.path.lineTo(x, y); g.fill.lineTo(x, y); }
            else { g.path.moveTo(x, y); g.fill.moveTo(x, g.box.bottom); g.fill.lineTo(x, y); fromX = x; open = true; }
            px = x; g.endX = x; g.endY = y; g.any = true;
        }
        if (open) close(g, fromX, px);
        g.shade = new LinearGradient(0, g.box.top, 0, g.box.bottom, g.colour & 0xFFFFFF | 0x66000000, g.colour & 0xFFFFFF, Shader.TileMode.CLAMP);
        for (int i = 0; i < 3; i++) g.marks[i] = top * i / 2 + (sign.equals("%") ? "%" : "");
        g.from = Charge.time(0, ko);
        g.to = Charge.time(Math.max(1, Math.round(log.last() / 60f)), ko);
    }

    private static void close(Plot g, float from, float to) { g.fill.lineTo(to, g.box.bottom); g.fill.lineTo(from, g.box.bottom); g.fill.close(); }

    void draw(Canvas c) {
        if (w == 0 || !ready()) return;
        draw(c, power, left);
        draw(c, level, right);
    }

    private void draw(Canvas c, Plot g, RectF card) {
        RectF b = g.box;
        text(c, title, soft, g.head, card.left + PAD, card.top + 70, Paint.Align.LEFT);
        text(c, value, ink, g.value, card.right - PAD, card.top + 76, Paint.Align.RIGHT);
        p.setColor(grid);
        for (int i = 0; i < 3; i++) {
            float y = b.bottom - b.height() * i / 2;
            c.drawRect(b.left, y - 1, b.right, y + 1, p);
            text(c, small, soft, g.marks[i], b.left - 16, y + 10, Paint.Align.RIGHT);
        }
        text(c, small, soft, g.from, b.left, b.bottom + 46, Paint.Align.LEFT);
        text(c, small, soft, g.to, b.right, b.bottom + 46, Paint.Align.RIGHT);
        if (!g.any) return;
        area.setShader(g.shade);
        c.drawPath(g.fill, area);
        line.setColor(g.colour);
        line.setStrokeWidth(6);
        c.drawPath(g.path, line);
        p.setColor(g.colour);
        if (g.peak.length() > 0) {
            c.drawCircle(g.peakX, g.peakY, 8, p);
            float half = small.measureText(g.peak) / 2;
            text(c, small, ink, g.peak, Math.max(b.left + half, Math.min(b.right - half, g.peakX)), g.peakY - 18, Paint.Align.CENTER);
            p.setColor(g.colour);
        }
        c.drawCircle(g.endX, g.endY, 11, p);
    }

    private static void text(Canvas c, Paint t, int colour, String s, float x, float y, Paint.Align a) {
        t.setColor(colour);
        t.setTextAlign(a);
        c.drawText(s, x, y, t);
    }
}
