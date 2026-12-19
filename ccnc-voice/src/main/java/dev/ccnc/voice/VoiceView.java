package dev.ccnc.voice;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import dev.ccnc.common.Art;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/**
 * The voice layer, painted on the 1920 x 720 grid:
 *  - a scrim from the theme's background colours, darkest at the bottom, over the screen that was open;
 *  - the light: soft blobs in the accent colour and two neighbouring hues, added together along the bottom edge,
 *    drifting slowly and swelling with the voice (the microphone's level while listening, the reply while it's said);
 *  - the words as they're heard, centred above the light; then they move up, the reply appears under them and its
 *    card, if it has one, rises out of the light.
 * VoiceActivity drives it: listening(), heard(), thinking(), answer().
 */
final class VoiceView extends View {
    interface Tap { void tapped(); }

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG),
            glow = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG), icon = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private boolean running;
    private long openedAt;
    private volatile float micLevel;
    private float energy;          // smoothed level that drives the light
    private long lastFrame;
    private RadialGradient[] blobShaders;
    private static final PorterDuffXfermode ADD = new PorterDuffXfermode(PorterDuff.Mode.ADD);
    private LinearGradient scrim, low, edge;
    private int scrimFor, edgeFor;
    private float scrimH, edgeW;
    private float cover;           // 0 darkening at the bottom only, 1 over the whole screen (a card is up)
    private int shadersFor;
    private Tap tap;

    // the turn on screen (main thread only)
    private final List<String> said = new ArrayList<String>();
    private final List<Long> saidAt = new ArrayList<Long>();
    private boolean thinking, speaking;
    private long turnAt, answerAt;
    private Act.Answer answer;
    private String[] reply = new String[0];
    private String replyText = "";
    /** This open's language (VoiceOverlay; VoiceFiles.EN, FR, ES): the screen's own words in it. */
    String lang = VoiceFiles.EN;
    // the reply laid out for the screen (layoutReply): its size, each word's x and line, the number of lines
    private String laidOut;
    private float replySize = 44;
    private float[] wordX = new float[0];
    private int[] wordLine = new int[0];
    private int replyLines = 1;
    private String status;

    // blobs: centre (fraction of the width), drift speed, phase, width (fraction), colour (0 accent, 1 / 2 the neighbours, 3 white)
    private static final float[][] BLOBS = {
            {0.18f, 0.23f, 0.0f, 0.34f, 1}, {0.40f, 0.31f, 1.7f, 0.30f, 0}, {0.62f, 0.27f, 3.1f, 0.32f, 2},
            {0.84f, 0.21f, 4.4f, 0.34f, 0}, {0.50f, 0.17f, 2.3f, 0.46f, 3}, {0.30f, 0.37f, 5.2f, 0.22f, 2},
            {0.72f, 0.33f, 0.9f, 0.22f, 1},
    };

    VoiceView(Context c) {
        super(c);
    }

    void start() {
        running = true;
        if (openedAt == 0) openedAt = SystemClock.uptimeMillis();   // the scrim fades in once, not on every new request
        lastFrame = 0;
        postInvalidateOnAnimation();
    }

    void stop() { running = false; }

    void mic(float level) { micLevel = level; }

    void setOnTap(Tap t) { tap = t; }

    /** Listening for a follow-up: the last answer stays on screen and the light follows the microphone again. */
    void followUp() {
        follow = true;
        thinking = false; speaking = false;
        invalidate();
    }

    private boolean follow;   // the answer is still up, but the light is listening

    /** A new turn: nothing heard yet. status: shown above the words (null for the default). */
    void listening(String status) {
        follow = false;
        said.clear(); saidAt.clear();
        thinking = false; speaking = false;
        answer = null; reply = new String[0];
        this.status = status;
        turnAt = SystemClock.uptimeMillis();
        invalidate();
    }

    /** The words heard so far (a partial result replaces the last one). */
    void heard(String words) {
        long now = SystemClock.uptimeMillis();
        String[] w = words == null || words.trim().isEmpty() ? new String[0] : curly(words.trim()).split("\\s+");
        if (follow) {   // the follow-up's first words: the last answer makes way for them
            if (w.length == 0) return;
            listening(null);
        }
        // keep each word's arrival time while it stays the same, so only new words fade in
        int same = 0;
        while (same < w.length && same < said.size() && said.get(same).equals(w[same])) same++;
        while (said.size() > same) { said.remove(said.size() - 1); saidAt.remove(saidAt.size() - 1); }
        for (int i = same; i < w.length; i++) { said.add(w[i]); saidAt.add(now + (i - same) * 60L); }
        invalidate();
    }

    void thinking() { thinking = true; invalidate(); }

    void answer(Act.Answer a) {
        thinking = false;
        answer = a;
        replyText = curly(a.reply);
        reply = replyText.isEmpty() ? new String[0] : replyText.split(" ");
        answerAt = SystemClock.uptimeMillis();
        invalidate();
    }

    void speaking(boolean on) { speaking = on; }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP && tap != null) tap.tapped();
        return true;
    }

    // ---- drawing ----

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float w = getWidth(), h = getHeight();
        float open = ease(clamp((now - openedAt) / 550f));
        float t = now / 1000f;

        // what drives the light: the microphone while listening, a speech-like swell while the reply is said
        float synth;
        if (answer == null) synth = thinking ? 0.16f : 0.08f + 0.03f * (float) Math.sin(t * 1.3f);
        else synth = speaking ? speech(t * 0.9f, 0.5f) : 0.07f + 0.03f * (float) Math.sin(t * 1.3f);
        float target = (answer == null || follow) && !thinking ? Math.max(micLevel, synth) : synth;
        float dt = lastFrame == 0 ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1000f);
        lastFrame = now;
        energy += (target - energy) * (target > energy ? Math.min(1, dt * 18) : Math.min(1, dt * 4));

        drawScrim(c, w, h, open, dt);
        drawLight(c, w, h, t, open, thinking);
        drawWords(c, w, now, open);

        if (running) postInvalidateOnAnimation();
    }

    /** The darkening: only behind the words and the light at the bottom (the screen stays clear above them), and over
     *  the whole screen once a card comes up. */
    private void drawScrim(Canvas c, float w, float h, float open, float dt) {
        int base = Palette.LIGHT ? Palette.BG[1] : Palette.BG[3], deep = Palette.LIGHT ? base : 0xFF000000;
        if (scrim == null || scrimFor != base || scrimH != h) {
            scrim = new LinearGradient(0, 0, 0, h, new int[] { Palette.alpha(base, 0xC4), Palette.alpha(base, 0xDC), Palette.alpha(deep, 0xF0), deep },
                    new float[] { 0f, 0.5f, 0.78f, 1f }, Shader.TileMode.CLAMP);
            low = new LinearGradient(0, 0, 0, h, new int[] { Palette.alpha(base, 0), Palette.alpha(base, 0), Palette.alpha(base, 0xE8), Palette.alpha(deep, 0xF4), deep },
                    new float[] { 0f, 0.3f, 0.54f, 0.8f, 1f }, Shader.TileMode.CLAMP);
            scrimFor = base; scrimH = h;
        }
        // eases toward its target both ways, so asking again after a card doesn't cut the darkening off in one frame
        float target = answer != null && answer.hasCard() ? 1 : 0;
        cover += (target - cover) * Math.min(1, dt * 7);
        if (Math.abs(target - cover) < 0.004f) cover = target;
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFF000000);
        fill.setAlpha((int) (255 * open));   // the paint's alpha scales the gradient: the fade-in
        fill.setShader(low);
        c.drawRect(0, 0, w, h, fill);
        if (cover > 0) {
            fill.setAlpha((int) (255 * open * cover));
            fill.setShader(scrim);
            c.drawRect(0, 0, w, h, fill);
        }
        fill.setShader(null);
    }

    private void drawLight(Canvas c, float w, float h, float t, float open, boolean thinking) {
        int[] cols = lightColours();
        if (blobShaders == null || shadersFor != Palette.ACCENT) {
            blobShaders = new RadialGradient[cols.length];
            for (int i = 0; i < cols.length; i++)
                blobShaders[i] = new RadialGradient(0, 0, 100, new int[] { Palette.alpha(cols[i], 0xE6), Palette.alpha(cols[i], 0x70), Palette.alpha(cols[i], 0x1A), 0 },
                        new float[] { 0f, 0.35f, 0.7f, 1f }, Shader.TileMode.CLAMP);
            shadersFor = Palette.ACCENT;
        }
        glow.setXfermode(Palette.LIGHT ? null : ADD);
        float rise = ease(open);
        for (int i = 0; i < BLOBS.length; i++) {
            float[] b = BLOBS[i];
            float speed = b[1] * (thinking ? 3.2f : 1f);
            float drift = (float) Math.sin(t * speed + b[2]) * (thinking ? 0.20f : 0.07f);
            float cx = w * (b[0] + drift);
            // each blob takes the voice a little differently, so the bar ripples instead of pumping
            float own = energy * (0.65f + 0.35f * (float) Math.sin(t * 2.6f + b[2] * 1.9f));
            float pulse = thinking ? 0.55f + 0.25f * (float) Math.sin(t * 6f + b[2]) : 0f;
            float ry = (38 + 190 * Math.max(own, pulse * 0.6f)) * rise * (b[4] == 3 ? 0.55f : 1f);
            float rx = w * b[3] * (0.85f + 0.3f * own);
            glow.setShader(blobShaders[(int) b[4]]);
            glow.setAlpha((int) (255 * rise * (b[4] == 3 ? 0.35f + 0.5f * energy : 0.8f + 0.2f * energy)));
            c.save();
            c.translate(cx, h + 6);
            c.scale(rx / 100f, ry / 100f);
            c.drawCircle(0, 0, 100, glow);
            c.restore();
        }
        glow.setShader(null);
        // the edge: a thin bright line where the light comes out
        if (edge == null || edgeFor != Palette.ACCENT || edgeW != w) {
            edge = new LinearGradient(0, 0, w, 0, new int[] { 0, cols[1], Palette.LIGHT ? cols[0] : cols[3], cols[2], 0 },
                    new float[] { 0f, 0.22f, 0.5f, 0.78f, 1f }, Shader.TileMode.CLAMP);
            edgeFor = Palette.ACCENT; edgeW = w;
        }
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFF000000);
        fill.setAlpha((int) (255 * rise * (0.55f + 0.45f * energy)));
        fill.setShader(edge);
        c.drawRect(0, h - 3, w, h, fill);
        fill.setShader(null);
        glow.setXfermode(null);
    }

    private void drawWords(Canvas c, float w, long now, float open) {
        int fg = Palette.LIGHT ? Palette.TEXT : 0xFFFFFFFF, sub = Palette.LIGHT ? Palette.SUBTEXT : 0xFFB4C0CB;
        float up = answer == null || said.isEmpty() ? 0 : ease(clamp((now - answerAt) / 450f));   // 0 while listening, 1 once answered
        // no card: the words and the reply stay just above the light; with one they move up and the card goes under them
        boolean compact = answer == null || !answer.hasCard();
        // status above the words while listening / thinking
        // only while it works something out: listening shows in the light, and getting ready is over in a moment
        String st = answer != null ? null : thinking ? dev.ccnc.common.VoiceText.t(lang, "Thinking…", "Je réfléchis…", "Pensando…") : null;
        if (st != null) {
            long tt = now - turnAt;
            text.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
            text.setTextSize(30);
            text.setColor(Palette.alpha(Palette.ACCENT, (int) (255 * open * (0.65f + 0.35f * (float) Math.sin(tt / 260.0)))));
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText(st, w / 2, 410, text);
        }
        // the driver's words: big while heard, then small and up top
        if (!said.isEmpty()) {
            boolean two = answer != null && layoutReply(w) > 1;   // a two-line reply: the words go a little lower too
            float size = lerp(56, 34, up), y = lerp(500, compact ? (two ? 420 : 462) : two ? 190 : 150, up);
            text.setTypeface(Fonts.get(getContext(), up > 0.5f ? Fonts.REGULAR : Fonts.SEMIBOLD));
            text.setTextSize(size);
            text.setTextAlign(Paint.Align.LEFT);
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < said.size(); i++) all.append(i > 0 ? " " : "").append(said.get(i));
            String quote = up > 0 ? "“" : "";
            float total = text.measureText(quote + all + (up > 0 ? "”" : "")), x = (w - total) / 2;
            if (up > 0) { text.setColor(Palette.alpha(sub, (int) (255 * open))); c.drawText(quote, x, y, text); x += text.measureText(quote); }
            for (int i = 0; i < said.size(); i++) {
                long at = saidAt.get(i);
                float k = clamp((now - at) / 200f);
                boolean last = i == said.size() - 1 && answer == null && !thinking;
                int col = up > 0 || last ? sub : fg;
                text.setColor(Palette.alpha(col, (int) (255 * k * open)));
                String word = said.get(i) + (i < said.size() - 1 ? " " : "");
                c.drawText(word, x, y + (1 - ease(k)) * 14, text);
                x += text.measureText(word);
            }
            if (up > 0) { text.setColor(Palette.alpha(sub, (int) (255 * open))); c.drawText("”", x, y, text); }
        }
        if (answer == null) return;

        // the reply, word by word as it's said: one line, or two (a longer reply), each centred
        layoutReply(w);
        text.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
        text.setTextSize(replySize);
        text.setTextAlign(Paint.Align.LEFT);
        boolean two = replyLines > 1;
        float lineH = replySize * 1.25f;
        // two lines: the block sits lower, nearer the light (the screen above is the app behind, dimmed)
        float ry = compact ? (two ? 500 : 540) : two ? 272 : said.isEmpty() ? 250 : 232;
        for (int i = 0; i < reply.length; i++) {
            long at = answerAt + 120 + i * 190L;
            if (now < at) break;
            float k = clamp((now - at) / 220f);
            text.setColor(Palette.alpha(fg, (int) (255 * k)));
            c.drawText(reply[i], wordX[i], ry + wordLine[i] * lineH + (1 - ease(k)) * 10, text);
        }
        float cardTop = two ? ry + lineH + 68 : 300;
        if (answer.hasCard()) drawCard(c, w, answer, cardTop, clamp((now - answerAt - 420) / 560f), fg, sub);
    }

    /** The answer's card, rising out of the light with a little overshoot. */
    private void drawCard(Canvas c, float w, Act.Answer tn, float top, float k, int fg, int sub) {
        if (k <= 0) return;
        float cw = 1000, ch = 172, x = (w - cw) / 2;
        float y = top + (1 - back(k)) * 120;
        int a = (int) (255 * clamp(k * 1.6f));
        r.set(x, y, x + cw, y + ch);
        fill.setStyle(Paint.Style.FILL);
        // solid under the theme's card colour, so the screen behind doesn't show through the answer
        fill.setColor(Palette.alpha(Palette.BG[2], 0xF2 * a / 255));
        c.drawRoundRect(r, 30, 30, fill);
        fill.setColor(Palette.alpha(Palette.CARD_HIGHLIGHT, Color.alpha(Palette.CARD_HIGHLIGHT) * a / 255));
        c.drawRoundRect(r, 30, 30, fill);
        // a faint wash of the light on the card's lower edge
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFF000000);   // opaque: the paint's alpha would scale the gradient
        fill.setShader(new LinearGradient(0, y + ch * 0.4f, 0, y + ch, 0, Palette.alpha(Palette.ACCENT, 0x26 * a / 255), Shader.TileMode.CLAMP));
        c.drawRoundRect(r, 30, 30, fill);
        fill.setShader(null);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(2);
        fill.setColor(Palette.alpha(Palette.BORDER, Color.alpha(Palette.BORDER) * a / 255));
        r.inset(1, 1);
        c.drawRoundRect(r, 29, 29, fill);
        fill.setStyle(Paint.Style.FILL);

        Bitmap ic = "bulb".equals(tn.icon) ? null : cardIcon(tn.icon);
        float tx = x + 48;
        if ("bulb".equals(tn.icon)) {
            drawBulb(c, x + 89, y + 86, Palette.alpha(fg, a));
            tx = x + 166;
        } else if (ic != null) {
            icon.setAlpha(a);
            c.drawBitmap(Palette.LIGHT ? Art.ink(ic) : ic, null, new RectF(x + 44, y + 41, x + 134, y + 131), icon);
            tx = x + 166;
        }
        float bigW = 0;
        if (tn.swatch != null) {
            float rad = 40, sx = x + cw - 48 - rad, sy = y + ch / 2f;
            drawSwatch(c, sx, sy, rad, tn.swatch, a, fg);
            bigW = rad * 2 + 40;
        } else if (!tn.big.isEmpty()) {
            text.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));   // the numeric font has digits only: units too
            // a number (22°, 60%, 5 of 8, LO) big; a word (Requested, Off, Auto) a size down, on the same centre line
            boolean word = WORD_VALUE.matcher(tn.big).find();
            text.setTextSize(word ? 40 : 64);
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(Palette.alpha(fg, a));
            c.drawText(curly(tn.big), x + cw - 48, y + (word ? 103 : 112), text);
            bigW = text.measureText(curly(tn.big)) + 40;
        }
        float room = x + cw - 48 - bigW - tx;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
        text.setTextSize(38);
        text.setColor(Palette.alpha(fg, a));
        c.drawText(fit(curly(tn.title), room), tx, tn.sub.isEmpty() ? y + 100 : y + 80, text);
        if (!tn.sub.isEmpty()) {
            text.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
            text.setTextSize(28);
            text.setColor(Palette.alpha(sub, a));
            c.drawText(fit(curly(tn.sub), room), tx, y + 124, text);
        }
    }

    /** A light bulb with rays, in the card's text colour (the ambient light: no artwork for it is in ccNC's icons). */
    private void drawBulb(Canvas c, float cx, float cy, int col) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4.5f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(col);
        float r = 17, gy = cy - 6;   // the glass
        android.graphics.Path g = new android.graphics.Path();
        g.addArc(new RectF(cx - r, gy - r, cx + r, gy + r), 140, 260);
        g.lineTo(cx + 8, gy + r + 8);
        g.lineTo(cx - 8, gy + r + 8);
        g.close();
        c.drawPath(g, p);
        c.drawLine(cx - 8, gy + r + 15, cx + 8, gy + r + 15, p);   // the base
        c.drawLine(cx - 5, gy + r + 22, cx + 5, gy + r + 22, p);
        for (int i = -2; i <= 2; i++) {   // the rays, fanned over the top
            double t = Math.toRadians(-90 + i * 40);
            float c1 = (float) Math.cos(t), s1 = (float) Math.sin(t);
            c.drawLine(cx + c1 * (r + 9), gy + s1 * (r + 9), cx + c1 * (r + 17), gy + s1 * (r + 17), p);
        }
    }

    /** The colour set, as a circle: one colour, two halves (upper / lower), or a colour wheel for the custom colour. */
    private void drawSwatch(Canvas c, float x, float y, float rad, int[] cols, int a, int fg) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (cols.length == 0) {
            p.setColor(Palette.alpha(0xFFFFFFFF, a));
            p.setShader(new android.graphics.SweepGradient(x, y, new int[]{0xFFFF3B3B, 0xFFFFD43B, 0xFF3CC864, 0xFF2FD4D0,
                    0xFF2C7BFF, 0xFF8E5CFF, 0xFFFF3B3B}, null));
            c.drawCircle(x, y, rad, p);
            p.setShader(null);
        } else if (cols.length == 1) {
            p.setColor(Palette.alpha(cols[0] | 0xFF000000, a));
            c.drawCircle(x, y, rad, p);
        } else {
            RectF o = new RectF(x - rad, y - rad, x + rad, y + rad);
            p.setColor(Palette.alpha(cols[0] | 0xFF000000, a)); c.drawArc(o, 180f, 180f, true, p);
            p.setColor(Palette.alpha(cols[1] | 0xFF000000, a)); c.drawArc(o, 0f, 180f, true, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(Palette.alpha(fg, 0x40 * a / 255));
        c.drawCircle(x, y, rad, p);
    }

    private String iconFor;
    private Bitmap iconBmp;

    /** A card's icon: a ccNC icon by name, or "climate/" + climate artwork names joined by "+", drawn one over another
     *  (the seat, then its air flow arrows) and cut to what's drawn, since that artwork sits off-centre on a wide canvas. */
    private Bitmap cardIcon(String name) {
        if (name == null) return null;
        if (name.equals(iconFor)) return iconBmp;
        Bitmap out = null;
        try {
            if (!name.startsWith("climate/")) out = Art.icon(getContext(), name);
            else {
                Bitmap layered = null;
                Canvas lc = null;
                for (String part : name.substring("climate/".length()).split("\\+")) {
                    Bitmap b = Art.climate(getContext(), part);
                    if (b == null) continue;
                    if (layered == null) { layered = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888); lc = new Canvas(layered); }
                    lc.drawBitmap(b, 0, 0, null);
                }
                out = layered == null ? null : trim(layered);
            }
        } catch (Throwable t) {
            out = null;   // no picture: the card is drawn without one
        }
        iconFor = name; iconBmp = out;
        return out;
    }

    /** The bitmap cut to its visible pixels, as a square with them centred. */
    private static Bitmap trim(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), l = w, t = h, r = -1, bo = -1;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            b.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) if ((row[x] >>> 24) > 16) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; bo = y; }
        }
        if (r < 0) return null;
        int cw = r - l + 1, ch = bo - t + 1, side = Math.max(cw, ch);
        Bitmap sq = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        new Canvas(sq).drawBitmap(b, new android.graphics.Rect(l, t, r + 1, bo + 1),
                new android.graphics.Rect((side - cw) / 2, (side - ch) / 2, (side - cw) / 2 + cw, (side - ch) / 2 + ch), null);
        return sq;
    }

    /** The text, cut with an ellipsis to fit the width in the current paint. */
    private static final java.util.regex.Pattern WORD_VALUE = java.util.regex.Pattern.compile("[A-Za-z]{3,}");

    /**
     * Lays the reply out for a screen w wide, once per reply: one line if it fits, else two of about the same width,
     * broken after a sentence when that fits, a size or two smaller if it still doesn't. Returns the number of lines.
     */
    private int layoutReply(float w) {
        if (replyText.equals(laidOut)) return replyLines;
        laidOut = replyText;
        int n = reply.length;
        wordX = new float[n]; wordLine = new int[n]; replyLines = 1;
        if (n == 0) return 1;
        float max = w - 280;
        text.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
        float[] sizes = { 44, 38, 34 };
        float[] ww = new float[n];
        int brk = 0;   // the first word of line 2, 0: one line
        for (int s = 0; s < sizes.length; s++) {
            replySize = sizes[s];
            text.setTextSize(replySize);
            float sp = text.measureText(" "), total = -sp;
            for (int i = 0; i < n; i++) { ww[i] = text.measureText(reply[i]); total += ww[i] + sp; }
            if (total <= max) { brk = 0; break; }
            int best = 0, bestSentence = 0;
            float bestW = Float.MAX_VALUE, bestSentenceW = Float.MAX_VALUE, left = -sp;
            for (int k = 1; k < n; k++) {
                left += ww[k - 1] + sp;
                float right = total - left - sp, m = Math.max(left, right);
                boolean fits = left <= max && right <= max, last = s == sizes.length - 1;
                if ((fits || last) && m < bestW) { bestW = m; best = k; }
                if (fits && reply[k - 1].matches(".*[.?!][”\"]?") && m < bestSentenceW) { bestSentenceW = m; bestSentence = k; }
            }
            brk = bestSentence > 0 ? bestSentence : best;
            if (brk > 0 && (bestSentence > 0 || bestW <= max || s == sizes.length - 1)) break;
        }
        text.setTextSize(replySize);
        float sp = text.measureText(" ");
        for (int line = 0, from = 0; from < n; line++) {
            int to = line == 0 && brk > 0 ? brk : n;
            float lw = -sp;
            for (int i = from; i < to; i++) lw += text.measureText(reply[i]) + sp;
            float x = (w - lw) / 2;
            for (int i = from; i < to; i++) { wordX[i] = x; wordLine[i] = line; x += text.measureText(reply[i]) + sp; }
            from = to;
        }
        replyLines = brk > 0 ? 2 : 1;
        return replyLines;
    }

    private String fit(String s, float room) {
        if (s == null) return "";
        if (text.measureText(s) <= room) return s;
        int n = text.breakText(s, true, Math.max(0, room - text.measureText("…")), null);
        return s.substring(0, Math.max(0, n)).trim() + "…";
    }

    // ---- colour and motion helpers ----

    /** The accent, its two neighbours on the colour wheel, and a white tinted with it. */
    private static int[] lightColours() {
        int a = Palette.ACCENT | 0xFF000000;
        return new int[] { a, hue(a, -38), hue(a, 42), Palette.LIGHT ? a : mix(a, 0xFFFFFFFF, 0.75f) };
    }

    private static int hue(int c, float deg) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[0] = (hsv[0] + deg + 360) % 360;
        hsv[1] = Math.max(hsv[1], 0.55f);
        hsv[2] = Math.max(hsv[2], 0.85f);
        return Color.HSVToColor(hsv);
    }

    private static int mix(int a, int b, float k) {
        return Color.rgb((int) lerp(Color.red(a), Color.red(b), k), (int) lerp(Color.green(a), Color.green(b), k), (int) lerp(Color.blue(a), Color.blue(b), k));
    }

    /** A speech-like loudness: syllables on top of a slower phrase swell. */
    private static float speech(float t, float gain) {
        double syl = Math.abs(Math.sin(t * 9.3)) * 0.6 + Math.abs(Math.sin(t * 5.1 + 1.3)) * 0.4;
        double phrase = 0.6 + 0.4 * Math.sin(t * 1.7);
        return (float) (gain * (0.25 + 0.75 * syl * phrase));
    }

    /** Typographic apostrophes, as the rest of ccNC shows them (the replies are written with plain ones). */
    private static String curly(String s) { return s == null ? "" : s.replace('\'', '\u2019'); }

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    private static float lerp(float a, float b, float k) { return a + (b - a) * k; }
    private static float ease(float k) { return 1 - (1 - k) * (1 - k) * (1 - k); }
    /** Ease out with a small overshoot. */
    private static float back(float k) { float s = 1.4f, p = k - 1; return 1 + p * p * ((s + 1) * p + s); }
}
