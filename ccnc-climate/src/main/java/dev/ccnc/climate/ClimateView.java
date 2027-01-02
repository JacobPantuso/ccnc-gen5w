package dev.ccnc.climate;

import dev.ccnc.common.TempRange;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import dev.ccnc.common.Art;
import dev.ccnc.common.CardStyle;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Screen;

/**
 * The ccNC climate screen on ccNC's 1920 x 720 grid: a card for the driver and one for the passenger (temperature, seat
 * heat and vent, the driver's wheel heat), the cabin card between them (fan, the seat with the air flowing at it, the
 * air-flow modes), and a row of buttons below (back, AUTO, OFF, seats, A/C, HEAT, SYNC, DRIVER ONLY, REAR DEFOG). The art is ccNC's
 * own (climatehmi, seathmi). The seat popup is drawn here too, also alone over other apps ({@link SeatOverlay}).
 *
 * <p>Not on this screen in ccNC, so not here: recirculation and power (physical buttons).
 * All touch targets are rebuilt on every draw.
 *
 * <p>Controls the car doesn't have are left out and the rest closes up ({@link Equipment}): a card's seat buttons share
 * its width, a passenger side with nothing has no card and the cabin takes its place, a single-zone car has one
 * temperature and no SYNC, a manual climate has no AUTO, and the bottom buttons share the row.
 */
final class ClimateView extends View {

    interface Callback { void onChanged(); void onBack(); }

    private static final float DW = 1920f, DH = 720f;
    /** The air-flow buttons, ccNC mode numbers: 1 vent, 2 vent+floor, 3 floor, 4 defog+floor, 10 defog. */
    private static final int[] MODES = {1, 2, 3, 4, 10};

    private final Callback cb;
    private Climate.State s = new Climate.State();
    /** What this car has; controls it doesn't have aren't drawn. Everything until the car has been read. */
    private Equipment eq = Equipment.detect(s);
    private boolean seatPopup;

    /** Opens the ccNC seat heat/vent popup (also what the car's seat buttons open). */
    void showSeats() { seatPopup = true; down = null; fanDrag = -1; invalidate(); }   // (a touch cut off by a close is gone)

    void hideSeats() { seatPopup = false; invalidate(); }

    /** The popup was dismissed (tap outside or the close button). In overlay mode the window goes too. */
    private void closeSeats() { seatPopup = false; if (overlay) cb.onBack(); }

    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private static final class Hit {
        final RectF box; final Runnable run; final boolean change;
        Hit(RectF box, Runnable run, boolean change) { this.box = box; this.run = run; this.change = change; }
    }
    private final List<Hit> hits = new ArrayList<Hit>();
    private Hit down;
    private float k, ox, oy; // design px -> view px, and the letterbox offset
    /** Text scale: k raised to the text floor (Screen.textK), so labels stay readable on the 8" unit. Same as k at 1920. */
    private float tk;

    /**
     * Overlay mode: only the seat popup, drawn over a transparent window that sits above whatever app is on
     * screen (see {@link SeatOverlay}). Tapping outside the popup calls {@link Callback#onBack()}.
     */
    private final boolean overlay;

    ClimateView(Context c, Callback cb) { this(c, cb, false); }

    ClimateView(Context c, Callback cb, boolean overlay) {
        super(c);
        this.cb = cb;
        this.overlay = overlay;
        if (overlay) seatPopup = true;
        line.setStyle(Paint.Style.STROKE);
        setClickable(true);
        warmSeatArt(c.getApplicationContext());
    }

    /** Loads the climate screen's and seat popup's pictures and fonts ahead of time (KeepWarm), in the background. */
    static void warm(Context c) { warmSeatArt(c.getApplicationContext()); }

    /** Palette.VERSION the art was last warmed for (null = not yet). */
    private static Integer warmed;

    /**
     * Decodes the seat popup's art on a background thread as soon as a climate screen is made. Each seat level has its
     * own seat picture, and the first time one was drawn it was decoded from PNG (and recoloured for light themes) on
     * the UI thread, inside onDraw: the first tap to each level stalled until that was done, so the popup felt slow
     * to answer. Art.load and Art.ink are synchronized, and so is {@link #lightSeat}.
     */
    private static void warmSeatArt(final Context app) {
        final int version = Palette.VERSION;
        if (warmed != null && warmed == version) return;
        final boolean again = warmed != null;
        warmed = version;
        new Thread(new Runnable() { @Override public void run() {
            long t0 = android.os.SystemClock.uptimeMillis();
            // The theme changed: this process now stays running (KeepWarm), so the old theme's pictures (its wallpaper,
            // the recoloured copies) are let go instead of piling up. The climate pictures themselves stay loaded.
            if (again) { Art.flushExcept("ccnc/climate/"); synchronized (lightSeats) { lightSeats.clear(); } }
            String[] who = {"driver", "passenger"};
            for (String w : who) {
                artFor(app, "set_bg_" + w + "_seat");
                for (int i = 1; i <= 3; i++) { artFor(app, "set_bg_" + w + "_heat_0" + i); artFor(app, "set_bg_" + w + "_vent_0" + i); }
            }
            for (String n : new String[] {"set_btn_bg_seat_n", "set_btn_bg_seat_s", "set_btn_bg_seat_p",
                    "clm_ic_seat_heat_l", "clm_ic_seat_heat_r", "clm_ic_seat_vent_l", "clm_ic_seat_vent_r",
                    "clm_ic_toggle_01", "clm_ic_toggle_01_s", "clm_ic_toggle_02", "clm_ic_toggle_02_s",
                    "clm_ic_toggle_03", "clm_ic_toggle_03_s", "clm_ic_toggle_02_r", "clm_ic_toggle_02_r_s",
                    "clm_ic_toggle_03_r", "clm_ic_toggle_03_r_s", "cli_bg_seat", "clm_ic_close",
                    // the climate screen's own
                    "clm_bg_wind_top", "clm_bg_wind_mid", "clm_bg_wind_bot", "clm_ic_divider_h",
                    "clm_ic_pop_fan_02_off", "clm_ic_pop_fan_02_down", "clm_ic_pop_fan_02_up",
                    "clm_ic_up_red", "clm_ic_down_blue", "clm_ic_seat_off", "clm_ic_defog_off", "clm_ic_air_mid_off",
                    "clm_ic_air_bot_off"}) artFor(app, n);
            Art.ink(Art.chrome(app, "back"));
            Fonts.get(app, Fonts.REGULAR);
            Fonts.get(app, Fonts.SEMIBOLD);
            android.util.Log.i("ccncSeats", "climate art ready in " + (android.os.SystemClock.uptimeMillis() - t0) + " ms");
        } }, "ccncSeatArt").start();
    }

    void setState(Climate.State s, boolean readOnly) {
        this.s = s;
        eq = Equipment.of(getContext(), s);
        invalidate();
    }

    // ---- touch ----

    @Override public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        if (fanTouch(e)) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = null;
                for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).box.contains(x, y)) { down = hits.get(i); break; }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                Hit h = down;
                down = null;
                invalidate();
                if (h != null && h.change && h.box.contains(x, y)) tapAt = e.getEventTime();
                if (h != null && h.box.contains(x, y)) { h.run.run(); if (h.change) cb.onChanged(); else invalidate(); s.autoCycle = false; }
                return true;
            case MotionEvent.ACTION_CANCEL:
                down = null;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    // ---- helpers (design units in, view px out) ----

    private RectF box(float l, float t, float w, float h) { return new RectF(ox + l * k, oy + t * k, ox + (l + w) * k, oy + (t + h) * k); }

    private RectF grow(RectF b, float d) { return new RectF(b.left - d * k, b.top - d * k, b.right + d * k, b.bottom + d * k); }

    /** Draws at the bitmap's own size (the QML images have no explicit size), or scaled to {@code w}. */
    private void img(Canvas c, String name, float l, float t, float w, int alpha) {
        Bitmap b = art(name);
        if (b == null) return;
        float width = w > 0 ? w : b.getWidth();
        r.set(ox + l * k, oy + t * k, ox + (l + width) * k, oy + (t + width * b.getHeight() / b.getWidth()) * k);
        bmp.setAlpha(alpha);
        c.drawBitmap(b, null, r, bmp);
        bmp.setAlpha(255);
    }

    private void imgChrome(Canvas c, String name, float l, float t, float size) {
        Bitmap b = Art.ink(Art.chrome(getContext(), name));
        if (b == null) return;
        r.set(ox + l * k, oy + t * k, ox + (l + size) * k, oy + (t + size) * k);
        c.drawBitmap(b, null, r, bmp);
    }

    // ---- light themes ----

    /**
     * Climate art for the current theme. Dark themes: as it is. Light themes: the white line art redrawn in dark ink
     * ({@link Art#ink}), and the filled seat renders (dark seat, light outline) turned light ({@link #lightSeat}).
     */
    private Bitmap art(String name) { return artFor(getContext(), name); }

    private static Bitmap artFor(Context c, String name) {
        Bitmap b = Art.climate(c, name);
        if (b == null || !Palette.LIGHT) return b;
        if (name.equals("cli_bg_seat") || name.startsWith("set_bg_")) return lightSeat(b);
        return Art.ink(b);
    }

    private static final java.util.HashMap<Bitmap, Bitmap> lightSeats = new java.util.HashMap<Bitmap, Bitmap>();

    /** A seat render with its grey pixels' brightness inverted (dark fill -> light, light outline -> dark); heat/vent glow kept. */
    private static Bitmap lightSeat(Bitmap b) {
        synchronized (lightSeats) { return lightSeatLocked(b); }
    }

    private static Bitmap lightSeatLocked(Bitmap b) {
        Bitmap done = lightSeats.get(b);
        if (done != null) return done;
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int p = px[i], a = p >>> 24;
            if (a == 0) continue;
            int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, bl = p & 0xFF;
            int max = Math.max(r, Math.max(g, bl)), min = Math.min(r, Math.min(g, bl));
            if (max - min > 40) continue;   // the coloured glow: keep
            // 255 - v, pulled into a soft 0x30..0xF2 range so the light seat isn't paper-white and its lines aren't black
            int nr = 0x30 + (255 - r) * (0xF2 - 0x30) / 255, ng = 0x30 + (255 - g) * (0xF2 - 0x30) / 255, nb = 0x34 + (255 - bl) * (0xF6 - 0x34) / 255;
            px[i] = (a << 24) | (nr << 16) | (ng << 8) | nb;
        }
        done = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        lightSeats.put(b, done);
        return done;
    }

    /** Off gauges and level bars: a faint white on dark, a faint ink on light. */
    private static int gaugeOff() { return Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x30) : GAUGE_OFF; }

    /**
     * ccNC seat button background (set_btn_bg_seat_n / _s / _p, a dark tile). Light themes: the same shape drawn as a
     * faint ink tile with a border, so it sits on the light popup panel.
     */
    private void tileBg(Canvas c, String name, float x, float y, float w) {
        if (!Palette.LIGHT) { img(c, name, x, y, w, 255); return; }
        RectF t = box(x, y, w, w * 146f / 280f);
        fill.setColor(Palette.alpha(Palette.TEXT, name.endsWith("_p") ? 0x24 : name.endsWith("_s") ? 0x14 : 0x0A));
        c.drawRoundRect(t, 22f * k, 22f * k, fill);
        line.setColor(Palette.alpha(Palette.TEXT, 0x1E));
        line.setStrokeWidth(Math.max(1f, 2f * k));
        c.drawRoundRect(t, 22f * k, 22f * k, line);
    }

    /**
     * Text centred on (cx, cy) at the text floor. {@code maxW} (design px, 0 = no limit): text the floor would push past
     * it shrinks back to fit, never below its plain scaled size (so at 1920, where tk is k, nothing changes).
     */
    private void label(Canvas c, String t, float cx, float cy, float size, float maxW, int color, int face) {
        String en = t;
        t = dev.ccnc.common.Lang.part(t);
        text.setTypeface(Fonts.get(getContext(), face));
        text.setTextSize(size * tk);
        if (maxW > 0f && tk > k) {
            float w = text.measureText(t);
            if (w > maxW * k) text.setTextSize(Math.max(size * k, size * tk * maxW * k / w));
        }
        if (maxW > 0f && !t.equals(en)) {   // a longer translation gives up size before it runs into its neighbour
            float w = text.measureText(t);
            if (w > maxW * k) text.setTextSize(text.getTextSize() * maxW * k / w);
        }
        text.setColor(color);
        text.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = text.getFontMetrics();
        c.drawText(t, ox + cx * k, oy + cy * k - (fm.ascent + fm.descent) / 2f, text);
    }

    private void hit(RectF b, boolean change, Runnable run) { hits.add(new Hit(b, run, change)); }

    private boolean pressed(RectF b) {
        boolean p = down != null && down.box.equals(b);
        if (p) pressDrawn = true;
        return p;
    }

    /** This frame's control drew its own pressed look (pressed()); else {@link #drawPress} draws one over it. */
    private boolean pressDrawn;

    /**
     * Pressed feedback for every control, the moment the finger is down. Only a few had a pressed look of their own
     * (back, close, the seat popup's tiles); the rest (fan, temperatures, A/C, AUTO, OFF, SYNC...)
     * showed nothing until the finger was lifted, so a tap felt late. The dim layer and the popup panel (taps that do
     * nothing or close) get none.
     */
    private void drawPress(Canvas c) {
        Hit h = down;
        if (h == null || pressDrawn || h.box.width() > getWidth() * 0.5f) return;
        fill.setColor(Palette.PRESS);
        c.drawRoundRect(h.box, 20f * k, 20f * k, fill);
    }

    // ---- ccNC air-flow mode numbers <-> our mode ----

    private int ccMode() {
        if (s.ccMode > 0) return s.ccMode;
        switch (s.mode) {
            case Climate.State.MODE_FACE: return 1;
            case Climate.State.MODE_FACE_FEET: return 2;
            case Climate.State.MODE_FEET: return 3;
            case Climate.State.MODE_FEET_DEFOG: return 4;
            default: return 10;
        }
    }

    private static boolean top(int m) { return m == 4 || m == 5 || m == 7 || (m >= 9 && m <= 14); }
    private static boolean mid(int m) { return m == 1 || m == 2 || m == 7 || m == 9 || m == 11 || m == 13; }
    private static boolean bottom(int m) { return (m >= 2 && m <= 4) || m == 9 || m == 12 || m == 13; }

    private void setCcMode(int m) {
        s.power = true;
        s.ccMode = m;
        switch (m) {
            case 1: s.mode = Climate.State.MODE_FACE; break;
            case 2: s.mode = Climate.State.MODE_FACE_FEET; break;
            case 3: s.mode = Climate.State.MODE_FEET; break;
            case 4: s.mode = Climate.State.MODE_FEET_DEFOG; break;
            default: s.mode = Climate.State.MODE_DEFOG; break;
        }
    }

    // ---- the screen ----

    @Override protected void onDraw(Canvas c) {
        pressDrawn = false;
        drawScreen(c);
        drawPress(c);
        Runnable r = afterDraw;
        if (r != null) { afterDraw = null; post(r); }
        if (tapAt != 0) { final long t = tapAt; tapAt = 0; post(new Runnable() { @Override public void run() {
            android.util.Log.i("ccncClimate", "tap on screen after " + (android.os.SystemClock.uptimeMillis() - t) + " ms, gpu=" + isHardwareAccelerated());
        } }); }
    }

    /** When the finger was lifted for the tap not drawn yet (0 = none): logged once its frame is drawn. */
    private long tapAt;

    private Runnable afterDraw;

    /**
     * Runs {@code r} once this view has really been drawn (posted from its next onDraw). A frame callback is too early on
     * Android 4.4: a new window's first layout pass draws nothing, the drawing comes a pass later.
     */
    void afterNextDraw(Runnable r) { afterDraw = r; invalidate(); }

    private void drawScreen(Canvas c) {
        hits.clear();
        fanBars.setEmpty();
        k = Math.min(getWidth() / DW, getHeight() / DH);
        tk = Screen.textK(k);
        ox = (getWidth() - DW * k) / 2f;
        float centred = (getHeight() - DH * k) / 2f;
        oy = centred;

        if (overlay) { // the seat popup alone, over whatever is on screen
            if (seatPopup) seatPopup(c);
            return;
        }

        // A screen narrower than 1920 x 720 (the 8" unit) leaves height over: the bottom row keeps to the real bottom edge
        // and the cards grow into the rest, from just under the status strip (32 dp, so taller in design units there).
        oy = 0f;
        cardTop = Math.max(62f, Palette.px(getContext(), 32) / k + 14f);
        cardBottom = getHeight() / k - 114f;
        boolean passenger = eq.dual || eq.passengerSeat();   // nothing for the passenger to set: no card
        side(c, true, passenger);
        if (passenger) side(c, false, true);
        if (passenger) cabin(c, 560f, 800f); else cabin(c, mx(560f, 1320f), 1320f);

        oy = getHeight() - DH * k;
        bottomBar(c);
        oy = centred;   // the seat popup: centred on the screen, as in overlay mode
        if (seatPopup) seatPopup(c);
    }

    /** The cards' top and bottom edge, design units. */
    private float cardTop, cardBottom;
    /** Kia's card outlines (driver, cabin, passenger), kept while they don't change: a new path each frame is slow to draw. */
    private final android.graphics.Path[] cutCards = new android.graphics.Path[3];
    private final RectF[] cutBounds = new RectF[3];

    /** Card {@code i} in the theme's colours and the owner's card style (Kia's: two cut corners), as on Home and in Setup. */
    private void card(Canvas c, int i, float x, float w) {
        RectF b = box(x, cardTop, w, cardBottom - cardTop);
        boolean kia = CardStyle.kia();
        fill.setColor(!kia || Palette.OWN_CARD ? Palette.CARD : CardStyle.panel(Palette.CARD, Palette.LIGHT));
        line.setColor(Palette.BORDER);
        line.setStrokeWidth(Math.max(1f, 2f * k));
        if (!kia) {
            c.drawRoundRect(b, 28f * k, 28f * k, fill);
            c.drawRoundRect(b, 28f * k, 28f * k, line);
            return;
        }
        if (!b.equals(cutBounds[i])) {
            cutBounds[i] = b;
            cutCards[i] = new android.graphics.Path();
            CardStyle.shape(cutCards[i], b, 44f * k);
        }
        c.drawPath(cutCards[i], fill);
        c.drawPath(cutCards[i], line);
    }

    /** A button's plate: faint, or in {@code color} while it's on; pressed while the finger is on it. */
    private void plate(Canvas c, RectF b, float radius, boolean on, int color) {
        fill.setColor(on ? Palette.alpha(color, 0x40) : Palette.alpha(Palette.TEXT, 0x0D));
        c.drawRoundRect(b, radius * k, radius * k, fill);
        line.setColor(on ? Palette.alpha(color, 0xB0) : Palette.BORDER);
        line.setStrokeWidth(Math.max(1f, 2f * k));
        c.drawRoundRect(b, radius * k, radius * k, line);
        // (A round button's touch area is larger than its plate; the dim layer behind the seat popup covers them all.)
        if (down != null && down.box.contains(b) && down.box.width() <= getWidth() * 0.5f) { pressDrawn = true; fill.setColor(Palette.PRESS); c.drawRoundRect(b, radius * k, radius * k, fill); }
    }

    /** The cabin card: fan, the seat with the air flowing at it, and the air-flow modes (when the car reports them). */
    private void cabin(Canvas c, float x, float w) {
        card(c, 1, x, w);
        float cx = x + w / 2f;
        fan(c, cx, cardTop + 22f);
        float modes = s.modeKnown ? cardBottom - 114f : cardBottom;
        if (s.modeKnown) modes(c, x + 20f, modes, w - 40f);

        // The art: seat 280 x 310, the air's 280 x 310 starting 192 to its left.
        float t = cardTop + 140f, h = Math.min(400f, modes - t - 12f), f = h / 310f;
        float l = cx - 236f * f, y = t + (modes - 12f - t - h) / 2f;
        img(c, "cli_bg_seat", l + 192f * f, y, 280f * f, 255);
        if (!s.power || s.blower <= 0 && !s.auto || !s.modeKnown) return;
        int m = ccMode();
        if (airTint == null || airColor != Palette.ACCENT) {
            airColor = Palette.ACCENT;
            airTint = new android.graphics.PorterDuffColorFilter(airColor, android.graphics.PorterDuff.Mode.SRC_IN);
        }
        bmp.setColorFilter(airTint);
        if (top(m)) img(c, "clm_bg_wind_top", l, y, 280f * f, 255);
        if (mid(m)) img(c, "clm_bg_wind_mid", l, y, 280f * f, 255);
        if (bottom(m)) img(c, "clm_bg_wind_bot", l, y, 280f * f, 255);
        bmp.setColorFilter(null);
    }

    /** The air's colour, the theme's accent. */
    private android.graphics.ColorFilter airTint;
    private int airColor;

    /** The air-flow modes in a row; the car's own is lit (none while it's off, or in a mode without a button). */
    private void modes(Canvas c, float x, float y, float w) {
        float gap = 8f, bw = (w - gap * (MODES.length - 1)) / MODES.length;
        for (int i = 0; i < MODES.length; i++) {
            final int m = MODES[i];
            RectF b = box(x + i * (bw + gap), y, bw, 92f);
            plate(c, b, 22f, s.power && m == ccMode(), Palette.ACCENT);
            float ix = x + i * (bw + gap) + bw / 2f - 81f, iy = y + 6f;   // 186 x 92 art with wide margins
            img(c, "clm_ic_seat_off", ix, iy, 162f, 255);
            if (top(m)) img(c, "clm_ic_defog_off", ix, iy, 162f, 255);
            if (mid(m)) img(c, "clm_ic_air_mid_off", ix, iy, 162f, 255);
            if (bottom(m)) img(c, "clm_ic_air_bot_off", ix, iy, 162f, 255);
            hit(b, true, new Runnable() { @Override public void run() { setCcMode(m); } });
        }
    }

    /**
     * The fan: down, the level (AUTO under it when automatic), a bar per level rising to the full one, up. The bars are a
     * slider: they follow the finger, and the level is sent once, when it lifts ({@link #fanTouch}).
     */
    private void fan(Canvas c, float cx, float t) {
        final float w = 760f, l = cx - w / 2f;
        plate(c, box(l, t, w, 104f), 52f, false, 0);
        boolean off = fanDrag >= 0 ? fanDrag == 0 : !s.power || (s.blower == 0 && !s.auto), auto = s.auto && !off && fanDrag < 0;
        int level = fanDrag >= 0 ? fanDrag : shownFan();
        moveFan(level);

        img(c, off ? "clm_ic_pop_fan_02_off" : "clm_ic_pop_fan_02_down", l + 8f, t + 7f, 89f, 255);
        c.save();
        c.rotate(fanAngle, ox + (l + w - 52f) * k, oy + (t + 52f) * k);
        img(c, "clm_ic_pop_fan_02_up", l + w - 96.5f, t + 7.5f, 89f, 255);
        c.restore();
        label(c, String.valueOf(off ? 0 : level), l + 146f, t + (auto ? 42f : 52f), 56f, 92f, off ? Palette.HINT : Palette.TEXT, Fonts.SEMIBOLD);
        if (auto) label(c, "AUTO", l + 146f, t + 80f, 20f, 92f, Palette.SUBTEXT, Fonts.REGULAR);

        int n = eq.fanMax;
        float bl = l + 208f, bw = 436f, gap = 10f, one = (bw - gap * (n - 1)) / n, foot = t + 82f;
        for (int i = 0; i < n; i++) {
            float h = 14f + 46f * i / (n - 1), on = Math.max(0f, Math.min(1f, fanAt - i));
            if (fanDrag == i + 1) h += 6f;   // the one under the finger
            r.set(ox + (bl + i * (one + gap)) * k, oy + (foot - h) * k, ox + (bl + i * (one + gap) + one) * k, oy + foot * k);
            float rad = 7f * k;
            fill.setColor(gaugeOff());
            c.drawRoundRect(r, rad, rad, fill);
            if (on <= 0f) continue;
            fill.setColor(Palette.alpha(Palette.ACCENT, Math.round(on * (0x99 + 0x66 * i / (n - 1)))));   // brighter with every level
            c.drawRoundRect(r, rad, rad, fill);
        }
        fanBars.set(ox + bl * k, oy + (t - 8f) * k, ox + (bl + bw) * k, oy + (t + 112f) * k);

        hit(box(l - 10f, t - 10f, 114f, 124f), true, new Runnable() { @Override public void run() {
            s.auto = false; s.blower = Math.max(0, s.blower - 1); s.power = s.blower > 0; } });   // down from 1 = climate off
        hit(box(l + w - 104f, t - 10f, 114f, 124f), true, new Runnable() { @Override public void run() {
            s.auto = false; s.power = true; s.blower = Math.min(eq.fanMax, s.blower + 1); } });
    }

    /** The fan level on screen: 0 off, else 1..8. */
    private int shownFan() { return !s.power || s.blower == 0 && !s.auto ? 0 : Math.max(1, s.blower); }

    /** The bars on the view (empty: not on screen), and the level under the finger while they're dragged (-1: they aren't). */
    private final RectF fanBars = new RectF();
    private int fanDrag = -1;

    /** The finger on the bars: another one (a passenger's hand on the screen) never moves the level. */
    private int fanFinger;

    /** The bars' touches: any level at once, left of the first bar off. True when the touch was theirs. */
    private boolean fanTouch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            fanDrag = -1;   // a drag that was cut off is gone
            if (seatPopup || !fanBars.contains(e.getX(), e.getY())) return false;
            fanFinger = e.getPointerId(0);
        } else if (fanDrag < 0) return false;
        int finger = e.findPointerIndex(fanFinger);
        if (action == MotionEvent.ACTION_CANCEL || finger < 0) { fanDrag = -1; invalidate(); return true; }
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            if (fanBars.isEmpty()) return true;
            float x = e.getX(finger), step = fanBars.width() / eq.fanMax;
            int to = x < fanBars.left - step * 0.3f ? 0 : Math.max(1, Math.min(eq.fanMax, (int) ((x - fanBars.left) / step) + 1));
            if (to != fanDrag) { fanDrag = to; invalidate(); }
            return true;
        }
        if (action != MotionEvent.ACTION_UP && (action != MotionEvent.ACTION_POINTER_UP || e.getActionIndex() != finger)) return true;
        int to = Math.min(eq.fanMax, fanDrag);
        fanDrag = -1;
        if (to != shownFan() || s.auto && s.power) {   // on AUTO, its own level too: that holds it there
            tapAt = e.getEventTime();
            s.auto = false; s.blower = to; s.power = to > 0;
            Climate.State sent = s;   // onChanged may put another one on screen
            sent.fanSet = true;
            cb.onChanged();
            sent.fanSet = false;
        }
        invalidate();
        return true;
    }

    /** The bars' fill (levels, runs after the real one) and the fan's angle and speed (degrees, degrees a second). */
    private float fanAt = -1f, fanAngle, fanSpeed;
    private long fanTime;
    /** The bars show the car's level (not the one before its first reading). */
    private boolean fanCar;

    /** One frame of the bars and the fan: the fan spins while the level is dragged or changes, then runs down and stops. */
    private void moveFan(int level) {
        long now = android.os.SystemClock.uptimeMillis();
        float dt = Math.min(0.05f, (now - fanTime) / 1000f);
        fanTime = now;
        if (fanAt < 0f || fanCar != s.fromVehicle) { fanCar = s.fromVehicle; fanAt = level; }   // the first look at the car: nothing has changed
        boolean moving = fanDrag >= 0 || Math.abs(level - fanAt) > 0.02f;
        fanAt = Math.abs(level - fanAt) > 0.02f ? fanAt + (level - fanAt) * Math.min(1f, dt * 14f) : level;
        float want = moving ? 120f * level : 0f;
        fanSpeed += (want - fanSpeed) * Math.min(1f, dt * (want > fanSpeed ? 8f : 4f));
        if (!moving && fanSpeed < 8f) { fanSpeed = 0f; return; }
        fanAngle = (fanAngle + fanSpeed * dt) % 360f;
        postInvalidateOnAnimation();
    }

    /** Right-hand drive: the driver's controls on the right (Climate.rhd()). */
    private final boolean rhd = Climate.rhd(getContext());

    /**
     * The driver's or the passenger's card: the temperature (a single-zone car has only the driver's) over the wheel,
     * seat heat and seat vent buttons this side has.
     */
    private void side(Canvas c, boolean driver, boolean named) {
        float x = driver != rhd ? 40f : 1380f;
        final float w = 500f;
        card(c, driver ? 0 : 2, x, w);
        if (named) label(c, driver ? "Driver" : "Passenger", x + w / 2f, cardTop + 42f, 28f, w - 60f, Palette.SUBTEXT, Fonts.REGULAR);
        boolean wheel = driver && eq.wheel, heat = driver ? eq.drvHeat : eq.astHeat, vent = driver ? eq.drvVent : eq.astVent;
        boolean temp = driver || eq.dual;
        int n = (wheel ? 1 : 0) + (heat ? 1 : 0) + (vent ? 1 : 0);
        float head = cardTop + (named ? 70f : 24f), ty = temp ? cardBottom - 184f : (head + cardBottom - 160f) / 2f;
        if (temp) temp(c, driver, x, w, (head + (n > 0 ? ty : cardBottom)) / 2f);
        if (n == 0) return;
        float tw = (w - 48f - 14f * (n - 1)) / n, tx = x + 24f;
        if (wheel) { wheel(c, tx, ty, tw); tx += tw + 14f; }
        if (heat) { seat(c, tx, ty, tw, true, driver); tx += tw + 14f; }
        if (vent) seat(c, tx, ty, tw, false, driver);
    }

    /** A temperature centred on {@code cy} between its down and up buttons. */
    private void temp(Canvas c, final boolean driver, float x, float w, float cy) {
        boolean enabled = driver || s.dual;
        int a = enabled ? 255 : 110;
        float v = driver ? s.driverTemp : (s.dual ? s.passengerTemp : s.driverTemp);
        String txt;
        if (!driver && s.driverOnly && s.power) txt = "OFF";   // Driver Only: the passenger side is off
        else {
            txt = s.range.text(v, s.celsius);   // LO / HI past the setpoints this car accepts (TempRange)
            if (Character.isDigit(txt.charAt(0))) txt += "\u00B0";
        }
        label(c, txt, x + w / 2f, cy, 88f, 252f, enabled ? Palette.TEXT : Palette.HINT, Fonts.SEMIBOLD);
        // One step of the car's own scale (0.5 C, or 1 F on a Fahrenheit car), never past LO or HI.
        for (int i = 0; i < 2; i++) {
            final int dir = i == 0 ? -1 : 1;
            float bx = i == 0 ? x + 24f : x + w - 112f;
            RectF b = box(bx, cy - 44f, 88f, 88f);
            plate(c, b, 44f, false, 0);
            img(c, dir > 0 ? "clm_ic_up_red" : "clm_ic_down_blue", bx + 14f, cy - 30f, 60f, a);
            hit(grow(b, 20f), true, new Runnable() { @Override public void run() { step(driver, dir); } });
        }
    }

    private void step(boolean driver, int dir) {
        if (!driver && !s.dual) s.dual = true; // touching the passenger side unlinks it
        // The passenger's temperature ends Driver Only: the car does that itself (the stock screen sends no Driver
        // Only request for it), so it's only shown here.
        if (!driver && s.driverOnly) s.driverOnly = false;
        float v = s.range.next(driver ? s.driverTemp : s.passengerTemp, s.celsius, dir);
        if (driver) { s.driverTemp = v; if (!s.dual) s.passengerTemp = v; }
        else s.passengerTemp = v;
    }

    /** Level bars to light for a level 0..3: with 2 levels (low / high, levels 1 and 3) that is 0, 1 or 2 bars. */
    private static int lit(int level, int steps) { return steps == 2 ? (level >= 3 ? 2 : level >= 1 ? 1 : 0) : level; }

    /** A card's button: icon over its level bars, lit in {@code color} while on. */
    private RectF tile(Canvas c, String icon, float x, float y, float w, int lit, int steps, int color) {
        RectF b = box(x, y, w, 160f);
        plate(c, b, 22f, lit > 0, color);
        img(c, lit > 0 ? icon + "_s" : icon, x + w / 2f - 38f, y + 30f, 76f, 255);
        bars(c, x + w / 2f, y + 130f, steps, lit, color, 26f, 8f);
        return b;
    }

    /** {@code n} level bars centred on {@code cx}, the first {@code lit} in {@code color}. */
    private void bars(Canvas c, float cx, float y, int n, int lit, int color, float w, float gap) {
        float l = cx - (n * w + (n - 1) * gap) / 2f;
        for (int i = 0; i < n; i++) {
            r.set(ox + (l + i * (w + gap)) * k, oy + y * k, ox + (l + i * (w + gap) + w) * k, oy + (y + 6f) * k);
            fill.setColor(i < lit ? color : gaugeOff());
            c.drawRoundRect(r, 3f * k, 3f * k, fill);
        }
    }

    /** Steering-wheel warmer: on or off. */
    private void wheel(Canvas c, float x, float y, float w) {
        hit(tile(c, "clm_ic_toggle_01", x, y, w, s.wheelHeat ? 1 : 0, 1, HEAT), true, new Runnable() { @Override public void run() {
            s.wheelHeat = !s.wheelHeat; } });
    }

    private int level(int seat, boolean heat) {
        switch (seat) {
            case 0: return heat ? s.driverSeatHeat : s.driverSeatVent;
            case 1: return heat ? s.passengerSeatHeat : s.passengerSeatVent;
            case 2: return heat ? s.rearLeftHeat : s.rearLeftVent;
            default: return heat ? s.rearRightHeat : s.rearRightVent;
        }
    }

    private void setLevel(int seat, int heat, int vent) {
        switch (seat) {
            case 0: s.driverSeatHeat = heat; s.driverSeatVent = vent; break;
            case 1: s.passengerSeatHeat = heat; s.passengerSeatVent = vent; break;
            case 2: s.rearLeftHeat = heat; s.rearLeftVent = vent; break;
            default: s.rearRightHeat = heat; s.rearRightVent = vent; break;
        }
    }

    /** Seat heating (orange) or ventilation (blue) of a front seat. */
    private void seat(Canvas c, float x, float y, float w, final boolean heat, final boolean driver) {
        final int steps = driver ? eq.drvSteps : eq.astSteps;
        RectF b = tile(c, heat ? "clm_ic_toggle_02" : "clm_ic_toggle_03", x, y, w, lit(level(driver ? 0 : 1, heat), steps), steps, heat ? HEAT : VENT);
        hit(b, true, new Runnable() { @Override public void run() {
            // Stock cycle (SeatHeatVentPopup): heat 8,7,6,2 / vent 5,4,3,2 on the SEAT_STATES values (8,6,2 / 5,3,2 with 2 levels).
            int cur = driver ? (s.driverSeatHeat > 0 ? Usm.stateOf(true, s.driverSeatHeat) : Usm.stateOf(false, s.driverSeatVent))
                    : (s.passengerSeatHeat > 0 ? Usm.stateOf(true, s.passengerSeatHeat) : Usm.stateOf(false, s.passengerSeatVent));
            int nx = Usm.nextState(cur, heat, steps);
            if (driver) { s.driverSeatHeat = Usm.heatLevel(nx); s.driverSeatVent = Usm.ventLevel(nx); }
            else { s.passengerSeatHeat = Usm.heatLevel(nx); s.passengerSeatVent = Usm.ventLevel(nx); }
        } });
    }

    private static final int HEAT = 0xFFFF6B2C, VENT = 0xFF4C9BFF, GAUGE_OFF = 0x33FFFFFF;

    /**
     * ccNC seat popup (seathmi art): a wide panel with the driver and passenger seats drawn with their heat (orange)
     * or vent (blue) glow for the current level, ccNC seat buttons with level gauges beside each seat, and the rear
     * seats and steering-wheel warmer in the middle. Seats the car doesn't have are left out; tap outside to close.
     */
    private void seatPopup(Canvas c) {
        hits.clear();
        fanBars.setEmpty();
        fill.setColor(Palette.LIGHT ? 0x80000000 : 0xD9000000);
        c.drawRect(0, 0, getWidth(), getHeight(), fill);
        hit(new RectF(0, 0, getWidth(), getHeight()), false, new Runnable() { @Override public void run() { closeSeats(); } });

        RectF panel = box(70f, 66f, 1780f, 548f);
        fill.setColor(Palette.or(Palette.ALERT, Palette.LIGHT ? 0xF7F2F5F8 : 0xF5121A23));
        c.drawRoundRect(panel, 32f * k, 32f * k, fill);
        line.setColor(Palette.BORDER);
        line.setStrokeWidth(Math.max(1f, 2f * k));
        c.drawRoundRect(panel, 32f * k, 32f * k, line);
        hit(panel, false, new Runnable() { @Override public void run() { } }); // taps on the panel stay in it

        // Close (top right).
        RectF close = box(1762f, 82f, 72f, 72f);
        if (pressed(close)) { fill.setColor(Palette.PRESS); c.drawOval(close, fill); }
        img(c, "clm_ic_close", 1778f, 98f, 40f, 255);
        hit(close, false, new Runnable() { @Override public void run() { closeSeats(); } });

        // Only what the car has (Equipment): a front seat without heating or ventilation, the rear seats and the
        // wheel warmer are left out, and the rest closes up.
        boolean rl = eq.rearLeft(), rr = eq.rearRight();
        boolean middle = rl || rr || eq.wheel;
        // Right-hand drive: the passenger on the left, the driver on the right.
        boolean leftSeat = rhd ? eq.passengerSeat() : eq.driverSeat(), rightSeat = rhd ? eq.driverSeat() : eq.passengerSeat();

        if (!leftSeat && !rightSeat && !middle) {
            label(c, "This car has no seat heating or ventilation", 960f, 340f, 34f, 1700f, Palette.SUBTEXT, Fonts.REGULAR);
            return;
        }

        // Left seat: seat art, then its buttons; the right seat mirrored.
        if (leftSeat) frontSeat(c, rhd ? 1 : 0, 110f, 430f, true, !rhd);
        if (rightSeat) frontSeat(c, rhd ? 0 : 1, middle ? 1240f : 1010f, 1510f, false, rhd);

        if (middle) {
            if (leftSeat) img(c, "clm_ic_divider_h", 700f, 120f, 1f, 160);
            if (rightSeat) img(c, "clm_ic_divider_h", 1200f, 120f, 1f, 160);
            float cx = 950f;
            // Rear seats: a heat row and / or a vent row. With both rows and the wheel below, everything is a size smaller.
            boolean rowHeat = eq.rlHeat || eq.rrHeat, rowVent = eq.rlVent || eq.rrVent;
            boolean tight = rowHeat && rowVent && eq.wheel;
            float tw = tight ? 180f : 220f, th = tw * 146f / 280f;
            if (rl || rr) {
                label(c, "Rear Seats", cx, 140f, 32f, 480f, Palette.TEXT, Fonts.SEMIBOLD);
                float lx = rr ? 955f - tw : 960f - tw / 2f, rx = rl ? 965f : 960f - tw / 2f;
                float y = tight ? 180f : 200f;
                if (rowHeat) {
                    if (eq.rlHeat) seatTile(c, lx, y, tw, 150f, 2, true, null);
                    if (eq.rrHeat) seatTile(c, rx, y, tw, 150f, 3, true, null);
                    y += th + 10f;
                }
                if (rowVent) {
                    if (eq.rlVent) seatTile(c, lx, y, tw, 150f, 2, false, null);
                    if (eq.rrVent) seatTile(c, rx, y, tw, 150f, 3, false, null);
                    y += th + 10f;
                }
                if (rl) label(c, "Left", lx + tw / 2f, y + 16f, 26f, tw, Palette.SUBTEXT, Fonts.REGULAR);
                if (rr) label(c, "Right", rx + tw / 2f, y + 16f, 26f, tw, Palette.SUBTEXT, Fonts.REGULAR);
            }
            if (eq.wheel) {
                float wy = !(rl || rr) ? 200f : tight ? 486f : 440f;
                label(c, "Steering Wheel", cx, wy - 42f, 32f, 480f, Palette.TEXT, Fonts.SEMIBOLD);
                wheelTile(c, cx - tw / 2f, wy, tw, 150f);
            }
        }
    }

    /** One front seat: caption, the seat art with its glow, and heat/vent buttons beside it. */
    /** {@code left}: on the left half of the popup (art, then buttons); {@code driver}: the driver's seat. */
    private void frontSeat(Canvas c, final int seat, float artX, float btnX, boolean left, boolean driver) {
        int h = level(seat, true), v = level(seat, false);
        boolean heat = eq.heat(seat), vent = eq.vent(seat);
        String who = left ? "driver" : "passenger";   // seat art drawn for that side of the screen
        String art = h > 0 ? "set_bg_" + who + "_heat_0" + Math.min(3, h) : v > 0 ? "set_bg_" + who + "_vent_0" + Math.min(3, v) : "set_bg_" + who + "_seat";
        float ax = left ? artX : btnX;   // right half: art right of its buttons
        float bx = left ? btnX : artX;
        img(c, art, ax, 190f, 300f, 255);
        label(c, driver ? "Driver" : "Passenger", ax + 150f, 140f, 32f, 300f, Palette.TEXT, Fonts.SEMIBOLD);
        if (heat && vent) {
            seatTile(c, bx, 200f, 240f, 150f, seat, true, null);
            seatTile(c, bx, 360f, 240f, 150f, seat, false, null);
        } else {
            seatTile(c, bx, 280f, 240f, 150f, seat, heat, null);   // heating only (or ventilation only): one button, centred
        }
    }

    /** ccNC seat button (set_btn_bg_seat): icon, three level gauges (orange heat / blue vent), optional caption. */
    private void seatTile(Canvas c, float x, float y, float w, float h, final int seat, final boolean heat, String caption) {
        int lv = level(seat, heat);
        RectF b = box(x, y, w, h);
        tileBg(c, pressed(b) ? "set_btn_bg_seat_p" : lv > 0 ? "set_btn_bg_seat_s" : "set_btn_bg_seat_n", x, y, w);
        if (lv > 0) { // lit edge in the level colour
            line.setColor((heat ? HEAT : VENT) & 0x99FFFFFF);
            line.setStrokeWidth(Math.max(1f, 2f * k));
            RectF e = box(x + 2f, y + 2f, w - 4f, w * 146f / 280f - 4f);
            c.drawRoundRect(e, 22f * k, 22f * k, line);
        }
        float bh = w * 146f / 280f;
        String icon = seat >= 2 ? "clm_ic_toggle_0" + (heat ? "2" : "3") + "_r" + (lv > 0 ? "_s" : "")
                : "clm_ic_seat_" + (heat ? "heat" : "vent") + (seat == 0 ? "_l" : "_r");
        float is = (seat >= 2 ? 64f : 70f) * Math.min(1f, w / 220f);   // smaller on the tight rear tiles
        img(c, icon, x + (w - is) / 2f, y + bh * 0.16f, is, lv > 0 || seat < 2 ? 255 : 200);
        final int steps = eq.steps(seat);
        bars(c, x + w / 2f, y + bh * 0.78f, steps, lit(lv, steps), heat ? HEAT : VENT, 34f, 8f);
        if (caption != null) label(c, caption, x + w / 2f, y + bh + 26f, 26f, w, Palette.SUBTEXT, Fonts.REGULAR);
        hit(b, true, new Runnable() { @Override public void run() {
            int hh = level(seat, true), vv = level(seat, false);
            int nx = Usm.nextState(hh > 0 ? Usm.stateOf(true, hh) : Usm.stateOf(false, vv), heat, steps);
            setLevel(seat, Usm.heatLevel(nx), Usm.ventLevel(nx));
        } });
    }

    /** Steering-wheel warmer tile: on/off, one gauge. */
    private void wheelTile(Canvas c, float x, float y, float w, float h) {
        RectF b = box(x, y, w, w * 146f / 280f);
        boolean on = s.wheelHeat;
        tileBg(c, pressed(b) ? "set_btn_bg_seat_p" : on ? "set_btn_bg_seat_s" : "set_btn_bg_seat_n", x, y, w);
        float bh = w * 146f / 280f;
        if (on) {
            line.setColor(HEAT & 0x99FFFFFF);
            line.setStrokeWidth(Math.max(1f, 2f * k));
            c.drawRoundRect(box(x + 2f, y + 2f, w - 4f, bh - 4f), 22f * k, 22f * k, line);
        }
        float is = 64f * Math.min(1f, w / 220f);
        img(c, on ? "clm_ic_toggle_01_s" : "clm_ic_toggle_01", x + (w - is) / 2f, y + bh * 0.16f, is, 255);
        r.set(ox + (x + w / 2f - 30f) * k, oy + (y + bh * 0.78f) * k, ox + (x + w / 2f + 30f) * k, oy + (y + bh * 0.78f + 6f) * k);
        fill.setColor(on ? HEAT : gaugeOff());
        c.drawRoundRect(r, 3f * k, 3f * k, fill);
        hit(b, true, new Runnable() { @Override public void run() { s.wheelHeat = !s.wheelHeat; } });
    }

    /** Left edge of something {@code w} wide at {@code x}, mirrored for right-hand drive (the driver's end on the right). */
    private float mx(float x, float w) { return rhd ? 1920f - x - w : x; }

    /** The row below the cards: back, then the buttons this car has, sharing the width; mirrored for right-hand drive. */
    private void bottomBar(Canvas c) {
        float bx = mx(20f, 122f);
        RectF back = box(bx, 631f, 122f, 74f);
        if (pressed(back)) { fill.setColor(Palette.PRESS); c.drawRoundRect(back, 20f * k, 20f * k, fill); }
        imgChrome(c, "back", bx + 21f, 628f, 80f);
        hit(grow(back, 6f), false, new Runnable() { @Override public void run() { cb.onBack(); } });

        // OFF and A/C are on every car; the rest only where the car has them.
        boolean seatPop = eq.anySeatControl();
        boolean drvOnly = eq.dual && s.driverOnlyAvail;
        int n = 2 + (eq.auto ? 1 : 0) + (seatPop ? 1 : 0) + (eq.dual ? 1 : 0) + (drvOnly ? 1 : 0) + (s.heatAvail ? 1 : 0) + (s.rearAvail ? 1 : 0), i = 0;
        final float gap = 14f, x0 = 160f, w = (1880f - x0 - gap * (n - 1)) / n, st = w + gap;

        // AUTO: on cars with AUTO levels, three bars like the seat buttons show the level (low 1, medium 2, high 3),
        // and a tap while AUTO is on asks the car for its next level (the stock button's same request). The bars
        // follow what the car reports; nothing is guessed here.
        if (eq.auto) {
            boolean on = s.auto && s.power;
            button(c, mx(x0 + st * i++, w), w, "AUTO", on, Palette.ACCENT, s.autoLevels ? (on ? s.autoStep : 0) : -1, new Runnable() { @Override public void run() {
                if (s.auto && s.power && s.autoLevels) { s.autoCycle = true; return; }
                // AUTO alone: a fan level sent with it is a manual setting, and the car drops AUTO again at once.
                s.auto = !s.auto; s.power = true; } });
        }
        button(c, mx(x0 + st * i++, w), w, "OFF", false, 0, -1, new Runnable() { @Override public void run() {
            s.auto = false; s.blower = 0; s.power = false; } });

        // Seats: opens the seat popup (rear seats and wheel included).
        if (seatPop) {
            float sx = mx(x0 + st * i++, w);
            RectF seats = box(sx, 630f, w, 76f);
            plate(c, seats, 22f, false, 0);
            boolean anySeat = s.rearLeftHeat + s.rearLeftVent + s.rearRightHeat + s.rearRightVent > 0;
            img(c, anySeat ? "clm_ic_toggle_02_r_s" : "clm_ic_toggle_02_r", sx + w / 2f - 33f, 635f, 66f, 255);
            hit(seats, false, new Runnable() { @Override public void run() { seatPopup = true; } });
        }

        button(c, mx(x0 + st * i++, w), w, "A/C", s.ac && s.power, Palette.ACCENT, -1, new Runnable() { @Override public void run() { s.ac = !s.ac; } });
        // HEAT (EVs, the stock screen's rule): lit while the car reports heating, like the stock button.
        if (s.heatAvail) button(c, mx(x0 + st * i++, w), w, "HEAT", s.heat, HEAT, -1, new Runnable() { @Override public void run() {
            s.heat = !s.heat; } });
        if (eq.dual) button(c, mx(x0 + st * i++, w), w, "SYNC", !s.dual, Palette.ACCENT, -1, new Runnable() { @Override public void run() {
            s.dual = !s.dual; if (!s.dual) s.passengerTemp = s.driverTemp; } });
        // The defogger's button is narrower, and the long DRIVER ONLY gets the room.
        final float dw = drvOnly && s.rearAvail ? w * 1.25f : w, rw = drvOnly ? w * 0.75f : w, rx = x0 + st * i + (drvOnly ? dw + gap : 0f);
        if (drvOnly) button(c, mx(x0 + st * i, dw), dw, "DRIVER ONLY", s.driverOnly && s.power, Palette.ACCENT, -1, new Runnable() { @Override public void run() {
            s.driverOnly = !s.driverOnly; } });
        // Works with the climate off too, like the car's own button.
        if (s.rearAvail) {
            float x = mx(rx, rw);
            RectF b = box(x, 630f, rw, 76f);
            plate(c, b, 22f, s.rearDefrost, HEAT);
            // ccNC has no rear defogger picture: its defog symbol with a word under it, as its AUTO defog and REAR OFF are.
            // (In the 186 x 92 picture the symbol is centred at 73.5, 23.)
            img(c, "clm_ic_defog_off", x + rw / 2f - 73.5f * 1.25f, 654f - 23f * 1.25f, 186f * 1.25f, 255);
            label(c, "REAR", x + rw / 2f, 687f, 20f, rw - 24f, Palette.TEXT, Fonts.SEMIBOLD);
            hit(b, true, new Runnable() { @Override public void run() { s.rearDefrost = !s.rearDefrost; } });
        }
    }

    /** A bottom-row button, lit in {@code color} while on, with three level bars when {@code lit} is 0..3 (-1: none). */
    private void button(Canvas c, float x, float w, String caption, boolean on, int color, int lit, Runnable run) {
        RectF b = box(x, 630f, w, 76f);
        plate(c, b, 22f, on, color);
        label(c, caption, x + w / 2f, lit >= 0 ? 660f : 668f, 30f, w - 24f, Palette.TEXT, on ? Fonts.SEMIBOLD : Fonts.REGULAR);
        if (lit >= 0) bars(c, x + w / 2f, 688f, 3, lit, color, 24f, 8f);
        hit(b, true, run);
    }
}
