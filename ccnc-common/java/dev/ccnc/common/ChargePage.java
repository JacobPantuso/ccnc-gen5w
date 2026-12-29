package dev.ccnc.common;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;

/**
 * The DC charging page: "Charging...", the battery level, a bar with the charge limit, time left, range and power. Drawn
 * by the car-off charging screen (ccnc-charge) and by ccNC EV's Charging Now. The design is {@link #TOP} to {@link #BOTTOM}
 * high and as wide as {@link #width} says; the caller scales and places it. Everything a frame needs is made in
 * {@link #width} and {@link #layout}: drawing allocates nothing.
 */
public final class ChargePage {
    /** Where the letters begin and end in the design. */
    public static final float TOP = 120, BOTTOM = 662;
    private static final int DEEP = 0xFF0A4DFF, CYAN = 0xFF19D3FF, SWOOSH = 0xFF0A6CFF;
    private static final float M = 100, BAR_TOP = 312, BAR_H = 132, R = 28, TITLE_Y = 208, WAVE = 1.7f;
    /** The bar's own wave: from one glow to the next as a share of the filled part, and how light it is in the middle. */
    private static final float BAR_WAVE = 1.25f;
    private static final int BAR_LIGHT = 0x80, BAR_TINT = 0xA8E4FF;   // icy: white would turn the blue lavender
    private static final long SWEEP_MS = 3200, FILL_MS = 1200;

    private final Paint title, big, sign, value, label, mark, fill = new Paint(Paint.ANTI_ALIAS_FLAG),
            glow = new Paint(Paint.ANTI_ALIAS_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix titleM = new Matrix(), fillM = new Matrix(), glowM = new Matrix();
    private final RectF track = new RectF(), done = new RectF();
    private final Path bolt = new Path();
    private final boolean ko = Lang.korean();
    private final String charging = ko ? "충전 중..." : Lang.part("Charging...");

    private int ink = Color.WHITE, soft = 0xFF8FA3AD, trackColor = 0xFF14202A;
    private Charge now = new Charge();
    private String soc = "", limit = "";
    private final String[] values = new String[3], labels = new String[3];
    private int tiles;
    private float w, titleW, socW, signW, limitX, limitW;
    private final float[] tileX = new float[3];
    private LinearGradient titleG, fillG, glowG;
    /** The level the bar shows moves from one reading to the next. */
    private float from = -1, to = -1;
    private long since;

    public ChargePage(Context c) {
        title = paint(c, Fonts.BOLD, 116); big = paint(c, Fonts.BOLD, 116); sign = paint(c, Fonts.BOLD, 68);
        value = paint(c, Fonts.SEMIBOLD, 68); label = paint(c, Fonts.REGULAR, 34); mark = paint(c, Fonts.SEMIBOLD, 38);
        bolt.moveTo(30, 0); bolt.lineTo(0, 46); bolt.lineTo(21, 46); bolt.lineTo(13, 82); bolt.lineTo(46, 31); bolt.lineTo(25, 31); bolt.close();
    }

    private static Paint paint(Context c, int font, float size) {
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Fonts.get(c, font));
        t.setTextSize(size);
        t.setColor(Color.WHITE);
        return t;
    }

    /** For a themed background; white on black without it. Cheap when nothing changed. */
    public void colors(int ink, int soft, int track) {
        if (ink == this.ink && soft == this.soft && track == trackColor) return;
        this.ink = ink; this.soft = soft; trackColor = track;
        for (Paint t : new Paint[]{title, big, sign, value, mark}) t.setColor(ink);
        wave();
    }

    public void set(Charge c) {
        // A short gap in the readings keeps the last level; the script ends the screen after half a minute of it.
        if (c.soc < 0) c.soc = now.soc;
        now = c;
        if (c.soc >= 0 && c.soc != to) {
            from = to < 0 ? c.soc : shown(SystemClock.uptimeMillis());
            to = c.soc;
            since = SystemClock.uptimeMillis();
        }
        layout();
    }

    /** The design's width: the space there is, divided by the caller's scale. */
    public void width(float width) {
        if (width == w) return;
        w = width;
        track.set(M, BAR_TOP, w - M, BAR_TOP + BAR_H);
        // Both smaller where "100%" wouldn't fit next to the title (1280 wide), for every level alike.
        title.setTextSize(116); big.setTextSize(116); sign.setTextSize(68);
        float fit = Math.min(1, (w - 2 * M - 60) / (title.measureText(charging) + big.measureText("100") + 10 + sign.measureText("%")));
        title.setTextSize(116 * fit); big.setTextSize(116 * fit); sign.setTextSize(68 * fit);
        titleW = title.measureText(charging);
        wave();
        fillG = new LinearGradient(0, 0, 1, 0, new int[]{DEEP, 0xFF0C86FF, CYAN}, null, Shader.TileMode.CLAMP);
        fill.setShader(fillG);
        int[] light = new int[17];
        for (int i = 0; i < light.length; i++) light[i] = Math.round(BAR_LIGHT * bell(i / (light.length - 1f))) << 24 | BAR_TINT;
        glowG = new LinearGradient(0, 0, 1, 0, light, null, Shader.TileMode.REPEAT);
        glow.setShader(glowG);
        layout();
    }

    /** 0 at both ends, 1 in the middle, without edges. */
    private static float bell(float f) { return 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * f); }

    private void wave() {
        if (w == 0) return;
        // One wide, soft wave of blue in the letters, moved across by its matrix.
        int[] wave = new int[17];
        for (int i = 0; i < wave.length; i++) wave[i] = mix(ink, SWOOSH, bell(i / (wave.length - 1f)));
        titleG = new LinearGradient(0, 0, titleW * WAVE, 0, wave, null, Shader.TileMode.REPEAT);
        title.setShader(titleG);
    }

    private static int mix(int a, int b, float f) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f), Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    /** Texts and positions that change with a reading only. */
    private void layout() {
        if (w == 0) return;
        soc = now.soc < 0 ? "" : String.valueOf(now.soc);
        socW = big.measureText(soc);
        signW = sign.measureText("%");
        limit = now.limit < 0 ? "" : now.limit + "%";
        limitX = M + (w - 2 * M) * now.limit / 100f;
        limitW = mark.measureText(limit);
        tiles = 0;
        if (now.minutes > 0) tile(ko ? "남은 시간" : Lang.part("Remaining Time"), Charge.time(now.minutes, ko));
        if (now.range > 0) tile(ko ? "주행 가능 거리" : Lang.part("Range"), now.range + (now.miles ? " mi" : " km"));
        if (now.kw > 0) tile(ko ? "충전 출력" : Lang.part("Power"), Charge.power(now.kw));
        for (int i = 0; i < tiles; i++) tileX[i] = M + i * (w - 2 * M) / 3;
    }

    private void tile(String l, String v) { labels[tiles] = l; values[tiles++] = v; }

    private float shown(long t) {
        float f = Math.min(1, (t - since) / (float) FILL_MS);
        return from + (to - from) * (1 - (1 - f) * (1 - f) * (1 - f));
    }

    public void draw(Canvas c) {
        if (w == 0) return;
        long t = SystemClock.uptimeMillis();

        // Both waves repeat and move on by one length each time: one steady speed, no pause and no jump.
        float s = t % SWEEP_MS / (float) SWEEP_MS;
        titleM.setTranslate(M + titleW * WAVE * s, 0);
        titleG.setLocalMatrix(titleM);
        c.drawText(charging, M, TITLE_Y, title);

        if (soc.length() > 0) {
            c.drawText("%", w - M - signW, TITLE_Y, sign);
            c.drawText(soc, w - M - signW - 10 - socW, TITLE_Y, big);
        }

        p.setColor(trackColor);
        c.drawRoundRect(track, R, R, p);
        if (to >= 0) {
            float x = M + track.width() * Math.max(shown(t), 5.5f) / 100;   // never narrower than its round ends
            done.set(M, BAR_TOP, x, BAR_TOP + BAR_H);
            fillM.setScale(done.width(), 1); fillM.postTranslate(M, 0);
            fillG.setLocalMatrix(fillM);
            c.drawRoundRect(done, R, R, fill);
            float len = done.width() * BAR_WAVE;
            glowM.setScale(len, 1); glowM.postTranslate(M + len * s, 0);
            glowG.setLocalMatrix(glowM);
            c.drawRoundRect(done, R, R, glow);
            if (done.width() > 130) {
                p.setColor(Color.WHITE);
                c.save();
                c.translate(M + 42, BAR_TOP + (BAR_H - 82) / 2);
                c.drawPath(bolt, p);
                c.restore();
            }
        }
        if (limit.length() > 0) {
            p.setColor(now.soc >= now.limit ? ink & 0xFFFFFF | 0xB0000000 : ink);
            c.drawRect(limitX - 2.5f, BAR_TOP - 12, limitX + 2.5f, BAR_TOP + BAR_H + 12, p);
            c.drawText(limit, Math.min(limitX - limitW / 2, w - M - limitW), BAR_TOP + BAR_H + 56, mark);
        }

        label.setColor(soft);
        for (int i = 0; i < tiles; i++) {
            c.drawText(labels[i], tileX[i], 572, label);
            c.drawText(values[i], tileX[i], 646, value);
        }
    }
}
