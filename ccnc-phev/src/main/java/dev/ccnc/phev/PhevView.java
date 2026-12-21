package dev.ccnc.phev;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.Locale;

import dev.ccnc.common.Art;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Screen;

/**
 * ccNC PHEV scene, the stock PHEV app's screens in ccNC's EV look (sibling of ccnc-ev's EvView):
 * Home (the four stock widgets + Energy Flow), Energy Information, Charge Management and ECO Driving
 * (Fuel Economy graph + History), with the tab bar at the bottom. Drawn on a 1920 x 626 canvas scaled to fit.
 */
final class PhevView extends View {

    interface Actions {
        /** Opens the stock PHEV app (to change the schedule or the charging current: ccNC PHEV only shows them). */
        void openStock();
        /** Asks "Reset the Fuel Economy Graph?" and resets it on Yes. */
        void askReset();
        /** Asks "Delete the selected item(s)?" for ccNC's drive history. */
        void askDeleteHistory();
    }

    private static final int HIGHLIGHT = 0xFF27A6D0, NORMAL = 0xFFDFEDFE, DIM = 0x80DFEDFE;
    /** Energy flow colours: engine power, electric drive, charging / regeneration. */
    private static final int ENGINE = 0xFFF29A38, ELECTRIC = 0xFF27A6D0, CHARGE = 0xFF2FBF71;
    private static int normal() { return Palette.LIGHT ? Palette.TEXT : NORMAL; }
    private static int dim() { return Palette.LIGHT ? Palette.SUBTEXT : DIM; }
    private static int track() { return Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x1F) : 0xFF19242E; }
    /** Coloured text darkened in light themes for contrast (as EvView.ink). */
    private static int ink(int color) {
        if (!Palette.LIGHT) return color;
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        return 0xFF000000 | (r * 62 / 100) << 16 | (g * 62 / 100) << 8 | b * 62 / 100;
    }

    static final int HOME = 0, ENERGY = 1, CHARGE_MGMT = 2, ECO = 3;
    private static final String[] TABS = {"ev_home", "energy_info", "charging", null}; // ECO is drawn (leaf)

    private final Actions actions;
    private PhevData.Snapshot s = new PhevData.Snapshot();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    /** Bitmaps get their own paint, so a translucent shape colour set before never fades the art. */
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final HashMap<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private final RectF r = new RectF();
    private float k;
    /** Text scale: k raised to the text floor (Screen.textK); k itself at 1920. */
    private float tk;
    /** Design px the content sits lower than the top: on the 8" unit it is centred above the tab row (0 at 1920). */
    private float oy;
    /** The vertical offset in force while drawing: targets are kept in the view's own design coordinates. */
    private float ty;
    /** The design's content band: its 626 height less the 96 px tab row. */
    private static final float CONTENT_H = 626f - 96f;
    private int tab = HOME, pressed = -1, ecoPage = 0;

    /** Touch targets of the last frame (the view's design coordinates, content offset included): rect + action id. */
    private final ArrayList<RectF> hitBox = new ArrayList<RectF>();
    private final ArrayList<Integer> hitId = new ArrayList<Integer>();
    private static final int T_TAB = 0, T_TILE = 10, T_PAGE = 20, T_RESET = 30, T_DELETE = 31, T_STOCK = 32;

    PhevView(Context c, Actions a) {
        super(c);
        actions = a;
        setClickable(true);
    }

    void setSnapshot(PhevData.Snapshot snap) { s = snap; invalidate(); }
    void setTab(int t) { if (t >= 0 && t <= 3) { tab = t; invalidate(); } }
    void setEcoPage(int pg) { ecoPage = pg == 1 ? 1 : 0; invalidate(); }

    // ---------------------------------------------------------------- touch

    private int hit(float x, float y) {
        float cx = x / k - ox(), cy = y / k;
        for (int i = hitBox.size() - 1; i >= 0; i--) if (hitBox.get(i).contains(cx, cy)) return hitId.get(i);
        return -1;
    }

    private void target(float x, float y, float w, float h, int id) {
        hitBox.add(new RectF(x, y + ty, x + w, y + ty + h));
        hitId.add(id);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int h = hit(e.getX(), e.getY());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: pressed = h; invalidate(); return true;
            case MotionEvent.ACTION_UP:
                int f = pressed;
                pressed = -1;
                if (f >= 0 && f == h) {
                    dev.ccnc.common.Chrome.beep(getContext());
                    if (f < T_TILE) tab = f - T_TAB;
                    else if (f < T_PAGE) tab = f - T_TILE;
                    else if (f < T_RESET) ecoPage = f - T_PAGE;
                    else if (f == T_RESET) actions.askReset();
                    else if (f == T_DELETE) actions.askDeleteHistory();
                    else if (f == T_STOCK) actions.openStock();
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL: pressed = -1; invalidate(); return true;
            default: return true;
        }
    }

    // ---------------------------------------------------------------- drawing helpers

    private Bitmap bmp(String name, boolean ninePatch) {
        String key = name + (ninePatch ? "#9" : "");
        Bitmap b = cache.get(key);
        if (b != null) return b;
        try {
            InputStream in = getContext().getAssets().open("ccnc/phev/" + name + ".png");
            b = BitmapFactory.decodeStream(in);
            in.close();
            if (b != null && ninePatch) b = Bitmap.createBitmap(b, 1, 1, b.getWidth() - 2, b.getHeight() - 2);
        } catch (Throwable t) { b = null; }
        if (b != null) cache.put(key, b);
        return b;
    }

    private float X(float d) { return d * k; }
    private float ox() { return (getWidth() / k - 1920f) / 2f; }

    private void draw(Canvas c, Bitmap b, float x, float y, float w, float h) {
        if (b == null) return;
        r.set(X(x), X(y), X(x + w), X(y + h));
        c.drawBitmap(b, null, r, bp);
    }

    /** White icon art drawn straight on the background: redrawn in dark ink in light themes. */
    private void icon(Canvas c, String name, float x, float y, float w, float h) { draw(c, Art.ink(bmp(name, false)), x, y, w, h); }

    private void line(Canvas c, float x, float y, float w) {
        if (!Palette.LIGHT) { draw(c, bmp("co_bg_list_line.9", true), x, y, w, 2f); return; }
        p.setColor(Palette.DIVIDER);
        c.drawRect(X(x), X(y), X(x + w), X(y + 2f), p);
    }

    /** ccNC card (ev_bg_main.9 as a real 9-patch); light themes: card fill with a hairline border (as EvView). */
    private void card(Canvas c, float x, float y, float w, float h) {
        if (Palette.LIGHT) {
            r.set(X(x), X(y), X(x + w), X(y + h));
            p.setColor(Palette.CARD);
            c.drawRoundRect(r, X(16f), X(16f), p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, X(1.5f)));
            p.setColor(Palette.BORDER);
            c.drawRoundRect(r, X(16f), X(16f), p);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        android.graphics.drawable.Drawable d = dev.ccnc.common.NinePatchArt.patch(getContext(), "ev_bg_main.9");
        if (d == null) {
            r.set(X(x), X(y), X(x + w), X(y + h));
            p.setColor(Palette.CARD);
            c.drawRoundRect(r, X(16f), X(16f), p);
            return;
        }
        d.setBounds(Math.round(X(x)), Math.round(X(y)), Math.round(X(x + w)), Math.round(X(y + h)));
        d.draw(c);
    }

    /** Pressed feedback over a card or button. */
    private void press(Canvas c, float x, float y, float w, float h, int id, float radius) {
        if (pressed != id) return;
        r.set(X(x), X(y), X(x + w), X(y + h));
        p.setColor(Palette.PRESS);
        c.drawRoundRect(r, X(radius), X(radius), p);
    }

    /**
     * Pixel size for a design text size: the text floor (Screen.textK) for labels and values; the big display numbers
     * (56 and up) stay on k, as they are already large and sit in tight spots (as EvView).
     */
    private float ts(float size) { return size >= 56f ? X(size) : size * tk; }

    private void txt(Canvas c, String t, float x, float y, float size, int color, int face, Paint.Align a) {
        txt(c, t, x, y, size, 0f, color, face, a);
    }

    /**
     * Text at the floor size; {@code maxW} (design px, 0 = no limit): text the floor would push past it shrinks back to
     * fit, never below its plain scaled size (so at 1920, where tk is k, nothing changes).
     */
    private void txt(Canvas c, String t, float x, float y, float size, float maxW, int color, int face, Paint.Align a) {
        p.setTypeface(Fonts.get(getContext(), face));
        p.setTextSize(ts(size));
        if (maxW > 0f && ts(size) > X(size)) {
            float w = p.measureText(t);
            if (w > X(maxW)) p.setTextSize(Math.max(X(size), ts(size) * X(maxW) / w));
        }
        p.setColor(color);
        p.setTextAlign(a);
        c.drawText(t, X(x), X(y), p);
    }

    private float width(String t, float size, int face) {
        p.setTypeface(Fonts.get(getContext(), face));
        p.setTextSize(ts(size));
        return p.measureText(t) / k;
    }

    /** Number + unit on one baseline (the EV app's value style). */
    private float value(Canvas c, String v, String unit, float x, float y, float size, int color, Paint.Align a) {
        float us = Math.max(22f, size * 0.5f), w = width(v, size, Fonts.SEMIBOLD) + (unit.length() > 0 ? 10f + width(unit, us, Fonts.REGULAR) : 0f);
        float x0 = a == Paint.Align.RIGHT ? x - w : a == Paint.Align.CENTER ? x - w / 2f : x;
        txt(c, v, x0, y, size, color, Fonts.SEMIBOLD, Paint.Align.LEFT);
        if (unit.length() > 0) txt(c, unit, x0 + width(v, size, Fonts.SEMIBOLD) + 10f, y, us, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        return w;
    }

    /** Pill button (accent outline, theme text), registered as a touch target. */
    private void button(Canvas c, String label, float x, float y, float w, int id) {
        r.set(X(x), X(y), X(x + w), X(y + 64f));
        p.setColor(pressed == id ? Palette.alpha(Palette.ACCENT, 0x55) : Palette.alpha(Palette.ACCENT, 0x26));
        c.drawRoundRect(r, X(32f), X(32f), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(2f));
        p.setColor(Palette.alpha(Palette.ACCENT, 0xB0));
        c.drawRoundRect(r, X(32f), X(32f), p);
        p.setStyle(Paint.Style.FILL);
        txt(c, label, x + w / 2f, y + 43f, 28f, w - 32f, normal(), Fonts.SEMIBOLD, Paint.Align.CENTER);
        target(x, y, w, 64f, id);
    }

    private String unit() { return s.km() ? "km" : "mi"; }
    private static String num(int v) { return v < 0 ? "---" : String.valueOf(v); }

    /** Minutes as the stock app's "1 h 45 m" / "45 m". */
    private static String dur(int min) {
        if (min < 0) return "--";
        if (min < 60) return min + " m";
        return (min / 60) + " h " + (min % 60) + " m";
    }

    private String time(int h, int m) {
        if (android.text.format.DateFormat.is24HourFormat(getContext())) return String.format(Locale.US, "%02d:%02d", h, m);
        return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m, h < 12 ? "AM" : "PM");
    }

    private static final String[] DAY = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};

    private String days(int bits) {
        if (bits == 0x7F) return "Every Day";
        if (bits == 0x3E) return "Weekdays";
        if (bits == 0x41) return "Weekends";
        if (bits == 0) return "Once";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 7; i++) if ((bits & 1 << i) != 0) b.append(b.length() > 0 ? " " : "").append(DAY[i]);
        return b.toString();
    }

    /** The next of the (up to two) set departures from now, as "Mon 7:30 AM", or null. */
    private String nextDeparture() {
        Calendar now = Calendar.getInstance(), best = null;
        for (int i = 0; i < 2; i++) {
            if (!s.departSet(i)) continue;
            int bits = s.departDays(i);
            for (int d = 0; d < 8; d++) {
                Calendar t = (Calendar) now.clone();
                t.add(Calendar.DAY_OF_YEAR, d);
                t.set(Calendar.HOUR_OF_DAY, s.departHour(i));
                t.set(Calendar.MINUTE, s.departMin(i));
                t.set(Calendar.SECOND, 0);
                int dow = t.get(Calendar.DAY_OF_WEEK) - 1;
                if (t.before(now) || bits != 0 && (bits & 1 << dow) == 0) continue;
                if (best == null || t.before(best)) best = t;
                break;
            }
        }
        if (best == null) return null;
        return DAY[best.get(Calendar.DAY_OF_WEEK) - 1] + " " + time(best.get(Calendar.HOUR_OF_DAY), best.get(Calendar.MINUTE));
    }

    private boolean na() { return "na".equals(PhevData.region()); }
    private String stationName() { return na() ? "AC Charger 240V" : "AC (Station)"; }
    private String portableName() { return na() ? "AC Charger 120V" : "AC (Portable)"; }

    // ---------------------------------------------------------------- frame

    @Override protected void onDraw(Canvas c) {
        k = Math.min(getWidth() / 1920f, getHeight() / 626f);
        tk = Screen.textK(k);
        // The 8" unit scales by width and has height over: the content is centred between the top and the tab row
        // (which keeps to the bottom) instead of leaving a blank band above the tabs. The 10.25" unit: as before.
        oy = Screen.narrow(getContext()) ? Math.max(0f, (getHeight() / k - 96f - CONTENT_H) / 2f) : 0f;
        hitBox.clear();
        hitId.clear();
        c.save();
        c.translate(X(ox()), X(oy));
        ty = oy;
        if (tab == HOME) home(c);
        else if (tab == ENERGY) energy(c);
        else if (tab == CHARGE_MGMT) chargeMgmt(c);
        else eco(c);
        c.translate(0, -X(oy));
        ty = 0f;
        tabs(c);
        c.restore();
    }

    // ---------------------------------------------------------------- Home (stock phev_mainview)

    private void home(Canvas c) {
        // Four widgets (stock: EV Range, Energy Information, Charge Management, ECO Driving), each opens its screen.
        float x0 = 70f, y0 = 24f, w = 400f, h = 238f, gap = 22f;
        tile(c, x0, y0, w, h, "EV Range", 0);
        float vy = y0 + 150f;
        value(c, num(s.ev()), unit(), x0 + 30f, vy, 72f, normal(), Paint.Align.LEFT);
        txt(c, "Total Range  " + num(s.total()) + " " + unit(), x0 + 30f, y0 + 205f, 26f, w - 60f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        target(x0, y0, w, h, T_TILE + ENERGY);

        float x1 = x0 + w + gap;
        tile(c, x1, y0, w, h, "Energy Information", 1);
        value(c, s.soc < 0 ? "--" : String.valueOf(s.soc), "%", x1 + 30f, vy, 72f, normal(), Paint.Align.LEFT);
        battery(c, x1 + 238f, y0 + 92f, 132f, 64f, s.soc, s.charging());
        txt(c, s.charging() ? "Charging" : "Battery", x1 + 30f, y0 + 205f, 26f, w - 60f, s.charging() ? ink(CHARGE) : dim(), Fonts.REGULAR, Paint.Align.LEFT);
        target(x1, y0, w, h, T_TILE + ENERGY);

        float y1 = y0 + h + gap;
        tile(c, x0, y1, w, h, "Charge Management", 2);
        if (s.charging()) {
            txt(c, "Charging", x0 + 30f, y1 + 128f, 34f, ink(CHARGE), Fonts.SEMIBOLD, Paint.Align.LEFT);
            txt(c, "Done in " + dur(s.remCharging), x0 + 30f, y1 + 180f, 28f, w - 60f, normal(), Fonts.REGULAR, Paint.Align.LEFT);
        } else {
            String nd = nextDeparture();
            String on = !s.departKnown() ? "--" : s.scheduled() ? "On" : "Off";
            txt(c, "Scheduled Charging", x0 + 30f, y1 + 112f, 26f, w - 60f - width(on, 30f, Fonts.SEMIBOLD) - 16f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            txt(c, on, x0 + w - 30f, y1 + 112f, 30f,
                    s.scheduled() ? ink(HIGHLIGHT) : normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
            line(c, x0 + 30f, y1 + 134f, w - 60f);
            txt(c, "Next Departure", x0 + 30f, y1 + 172f, 24f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            txt(c, !s.departKnown() ? "--" : nd == null ? "None" : nd, x0 + 30f, y1 + 212f, 30f, w - 60f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        }
        target(x0, y1, w, h, T_TILE + CHARGE_MGMT);

        tile(c, x1, y1, w, h, "ECO Driving", 3);
        float avg = s.avgFuel();
        value(c, avg < 0 ? "--.-" : String.format(Locale.US, "%.1f", avg), s.fuelUnit(), x1 + 30f, y1 + 150f, 60f, normal(), Paint.Align.LEFT);
        txt(c, "Average Fuel Economy", x1 + 30f, y1 + 205f, 26f, w - 60f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        spark(c, x1 + 262f, y1 + 22f, 110f, 46f);
        target(x1, y1, w, h, T_TILE + ECO);

        flow(c, 930f, 10f, 950f, 515f);
    }

    /** A home widget: card, title, pressed state. */
    private void tile(Canvas c, float x, float y, float w, float h, String title, int idx) {
        card(c, x, y, w, h);
        int id = T_TILE + (idx == 0 || idx == 1 ? ENERGY : idx == 2 ? CHARGE_MGMT : ECO);
        press(c, x, y, w, h, id, 16f);
        txt(c, title, x + 30f, y + 56f, 30f, w - 60f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
    }

    /** Small battery glyph filled to soc (green + bolt while charging). */
    private void battery(Canvas c, float x, float y, float w, float h, int soc, boolean chg) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(3f));
        p.setColor(normal());
        r.set(X(x), X(y), X(x + w - 10f), X(y + h));
        c.drawRoundRect(r, X(10f), X(10f), p);
        p.setStyle(Paint.Style.FILL);
        r.set(X(x + w - 8f), X(y + h * 0.3f), X(x + w), X(y + h * 0.7f));
        c.drawRoundRect(r, X(3f), X(3f), p);
        if (soc > 0) {
            float fw = (w - 22f) * Math.min(100, soc) / 100f;
            r.set(X(x + 6f), X(y + 6f), X(x + 6f + fw), X(y + h - 6f));
            p.setColor(chg ? CHARGE : soc <= 15 ? 0xFFE5484D : HIGHLIGHT);
            c.drawRoundRect(r, X(6f), X(6f), p);
        }
        if (chg) bolt(c, x + (w - 10f) / 2f, y + h / 2f, h * 0.62f, Palette.LIGHT ? 0xFFFFFFFF : 0xFF0B1117);
    }

    private void bolt(Canvas c, float cx, float cy, float s, int color) {
        Path b = new Path();
        b.moveTo(X(cx + s * 0.12f), X(cy - s * 0.5f));
        b.lineTo(X(cx - s * 0.28f), X(cy + s * 0.08f));
        b.lineTo(X(cx - s * 0.02f), X(cy + s * 0.08f));
        b.lineTo(X(cx - s * 0.12f), X(cy + s * 0.5f));
        b.lineTo(X(cx + s * 0.28f), X(cy - s * 0.08f));
        b.lineTo(X(cx + s * 0.02f), X(cy - s * 0.08f));
        b.close();
        p.setColor(color);
        c.drawPath(b, p);
    }

    /** Mini fuel-economy bars on the ECO widget (newest right). */
    private void spark(Canvas c, float x, float y, float w, float h) {
        float max = s.fuelScale(), bw = w / 13f;
        for (int i = 0; i < 12; i++) {
            float v = s.fuelBars[11 - i];
            float bh = v < 0 ? 4f : Math.max(4f, h * Math.min(1f, v / max));
            r.set(X(x + i * bw + bw * 0.5f), X(y + h - bh), X(x + i * bw + bw * 1.3f), X(y + h));
            p.setColor(v < 0 ? track() : Palette.alpha(HIGHLIGHT, 0xD0));
            c.drawRoundRect(r, X(2f), X(2f), p);
        }
    }

    // ---------------------------------------------------------------- Energy Flow (stock ui/d/a + ui/define/b)

    /** Car art coordinates (hev_bg_flow_car_sedan, 896 x 508) of the flow nodes. The car faces left. */
    private static final float[] WHEEL = {236f, 304f}, ENG = {392f, 214f}, MOT = {392f, 394f}, BAT = {650f, 304f};

    private float ax, ay, as; // art origin and scale for the current frame

    private float PX(float[] pt) { return ax + pt[0] * as; }
    private float PY(float[] pt) { return ay + pt[1] * as; }

    private void flow(Canvas c, float x, float y, float w, float h) {
        txt(c, "Energy Flow", x + 10f, y + 44f, 32f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        String mode = s.charging() ? "Plugged In" : s.mode < 0 ? "--" : s.modeName();
        txt(c, mode, x + w - 10f, y + 44f, 30f, s.mode >= 5 && s.mode != 7 || s.charging() ? ink(CHARGE) : ink(HIGHLIGHT),
                Fonts.SEMIBOLD, Paint.Align.RIGHT);
        // Car art (light grey lines; dark ink in light themes), scaled into the area under the title.
        as = Math.min(w / 896f, (h - 60f) / 508f);
        ax = x + (w - 896f * as) / 2f;
        ay = y + 60f + (h - 60f - 508f * as) / 2f;
        Bitmap car = bmp("hev_bg_flow_car_sedan", false);
        bp.setAlpha(Palette.LIGHT ? 255 : 200);
        draw(c, Palette.LIGHT ? Art.ink(car, Palette.SUBTEXT) : car, ax, ay, 896f * as, 508f * as);
        bp.setAlpha(255);

        boolean anim = false;
        // Paths: [0] engine <-> wheels, [1] wheels <-> motor, [2] engine -> motor, [3] motor <-> battery.
        // 2 = forward (first named -> second), 3 = reverse, 1 = ready (idle line), 0 = off.
        anim |= path(c, ENG, WHEEL, s.flow(0), ENGINE, ENGINE, braking());        // 2 engine -> wheels, 3 wheels -> engine (braking)
        anim |= path(c, WHEEL, MOT, s.flow(1), CHARGE, ELECTRIC, 0);               // 2 wheels -> motor (regen), 3 motor -> wheels
        anim |= path(c, ENG, MOT, s.flow(2), ENGINE, ENGINE, 0);                   // 2 engine -> motor (generation)
        anim |= path(c, MOT, BAT, s.flow(3), CHARGE, ELECTRIC, 0);                 // 2 motor -> battery, 3 battery -> motor

        // Wheels: the two front wheels of the art glow when power reaches them.
        boolean wheels = s.flow(0) >= 2 || s.flow(1) >= 2;
        int wc = s.flow(1) == 2 ? CHARGE : s.flow(1) == 3 ? ELECTRIC : s.flow(0) == 3 ? braking() : ENGINE;
        for (float wy : new float[]{190f, 418f}) {
            p.setColor(wheels ? Palette.alpha(wc, 0x50) : Palette.alpha(dim(), 0x18));
            r.set(X(ax + 180f * as), X(ay + (wy - 30f) * as), X(ax + 292f * as), X(ay + (wy + 30f) * as));
            c.drawOval(r, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(4f));
        p.setColor(wheels ? wc : Palette.alpha(dim(), 0x40));
        c.drawLine(X(PX(WHEEL)), X(ay + 205f * as), X(PX(WHEEL)), X(ay + 403f * as), p);
        p.setStyle(Paint.Style.FILL);

        int engState = s.flow(4), motState = s.flow(5);
        node(c, ENG, "Engine", engState == 2 ? ENGINE : engState == 1 ? normal() : 0);
        node(c, MOT, "Motor", motState == 2 ? ELECTRIC : motState == 1 ? CHARGE : 0);
        batteryNode(c, s.flow(6) == 1 || s.charging());
        if (s.charging()) { // plugged in: show the charging link to the battery
            float bx = PX(BAT), by = PY(BAT);
            bolt(c, bx + 150f, by - 4f, 54f, ink(CHARGE));
        }
        if (anim) { removeCallbacks(flowTick); postDelayed(flowTick, 40); }
    }

    /** The flow's next frame: one pending at a time (a delayed redraw per onDraw piled up to every frame). */
    private final Runnable flowTick = new Runnable() { @Override public void run() { invalidate(); } };

    @Override protected void onDetachedFromWindow() { removeCallbacks(flowTick); super.onDetachedFromWindow(); }

    /** Engine braking (wheels -> engine): neutral grey, darker in light themes. */
    private static int braking() { return Palette.LIGHT ? 0xFF6E7B87 : 0xFFB8C2CC; }

    /** One energy path between two nodes; returns true when it animates. */
    private boolean path(Canvas c, float[] a, float[] b, int state, int fwdColor, int revColor, int revOverride) {
        float x1 = PX(a), y1 = PY(a), x2 = PX(b), y2 = PY(b);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(X(10f));
        p.setColor(state == 1 ? Palette.alpha(dim(), 0x70) : track());
        c.drawLine(X(x1), X(y1), X(x2), X(y2), p);
        p.setStyle(Paint.Style.FILL);
        if (state < 2) return false;
        boolean fwd = state == 2;
        int color = fwd ? fwdColor : revOverride != 0 ? revOverride : revColor;
        // Moving dots along the path, in the direction of the energy.
        float len = (float) Math.hypot(x2 - x1, y2 - y1), step = 34f;
        float phase = (SystemClock.uptimeMillis() % 900) / 900f * step;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(10f));
        p.setColor(Palette.alpha(color, 0x70));
        c.drawLine(X(x1), X(y1), X(x2), X(y2), p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        for (float d = phase; d < len; d += step) {
            float t = fwd ? d / len : 1f - d / len;
            c.drawCircle(X(x1 + (x2 - x1) * t), X(y1 + (y2 - y1) * t), X(6.5f), p);
        }
        p.setStrokeCap(Paint.Cap.BUTT);
        return true;
    }

    /** Engine / motor node: a filled circle, ringed in the state colour when active. */
    private void node(Canvas c, float[] pt, String label, int active) {
        float cx = PX(pt), cy = PY(pt), rad = 54f;
        p.setColor(Palette.LIGHT ? 0xFFF5F8FA : 0xFF17212C);
        c.drawCircle(X(cx), X(cy), X(rad), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(active != 0 ? 5f : 2.5f));
        p.setColor(active != 0 ? active : Palette.alpha(dim(), 0x90));
        c.drawCircle(X(cx), X(cy), X(rad), p);
        p.setStyle(Paint.Style.FILL);
        txt(c, label, cx, cy + 10f, 26f, 2f * rad - 12f, active != 0 && active != normal() ? ink(active) : normal(), Fonts.SEMIBOLD, Paint.Align.CENTER);
    }

    /** Battery node: 8 segments for CHARGE_STATE 0..8 (stock hev_flow_battery_*_00..08), green while charging. */
    private void batteryNode(Canvas c, boolean charging) {
        float cx = PX(BAT), cy = PY(BAT), w = 190f, h = 96f, x = cx - w / 2f, y = cy - h / 2f;
        r.set(X(x), X(y), X(x + w), X(y + h));
        p.setColor(Palette.LIGHT ? 0xFFF5F8FA : 0xFF17212C);
        c.drawRoundRect(r, X(16f), X(16f), p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(charging ? 5f : 2.5f));
        p.setColor(charging ? CHARGE : Palette.alpha(dim(), 0x90));
        c.drawRoundRect(r, X(16f), X(16f), p);
        p.setStyle(Paint.Style.FILL);
        int bars = s.chargeBars < 0 ? 0 : s.chargeBars;
        float sw = (w - 36f) / 8f;
        for (int i = 0; i < 8; i++) {
            r.set(X(x + 18f + i * sw + 2f), X(y + 18f), X(x + 18f + (i + 1) * sw - 2f), X(y + h - 40f));
            p.setColor(i < bars ? (charging ? CHARGE : HIGHLIGHT) : track());
            c.drawRoundRect(r, X(3f), X(3f), p);
        }
        txt(c, "Battery" + (s.soc >= 0 ? "  " + s.soc + "%" : ""), cx, y + h - 12f, 22f, w - 16f, normal(), Fonts.SEMIBOLD, Paint.Align.CENTER);
    }

    // ---------------------------------------------------------------- Energy Information (stock energy_information_view)

    private void energy(Canvas c) {
        float x = 70f, w = 1780f;
        card(c, x, 24f, w, 210f);
        String[] title = {"Total Range", "Electric", "Gasoline", "Battery"};
        String[] val = {num(s.total()), num(s.ev()), num(s.gas()), s.soc < 0 ? "--" : String.valueOf(s.soc)};
        String[] unit = {unit(), unit(), unit(), "%"};
        float cw = w / 4f;
        for (int i = 0; i < 4; i++) {
            float cx = x + i * cw + 50f;
            txt(c, title[i], cx, 24f + 66f, 30f, i == 1 ? ink(ELECTRIC) : i == 2 ? ink(ENGINE) : dim(), Fonts.REGULAR, Paint.Align.LEFT);
            value(c, val[i], unit[i], cx, 24f + 170f, 80f, normal(), Paint.Align.LEFT);
            if (i > 0) {
                p.setColor(Palette.DIVIDER);
                c.drawRect(X(x + i * cw), X(24f + 40f), X(x + i * cw + 2f), X(24f + 180f), p);
            }
        }
        // Electric share of the total range (ratio bar).
        int t = s.total(), e = s.ev();
        r.set(X(x + 50f), X(250f), X(x + w - 50f), X(266f));
        p.setColor(track());
        c.drawRoundRect(r, X(8f), X(8f), p);
        if (t > 0 && e >= 0) {
            float ew = (w - 100f) * Math.min(1f, e / (float) t);
            r.set(X(x + 50f), X(250f), X(x + 50f + ew), X(266f));
            p.setColor(ELECTRIC);
            c.drawRoundRect(r, X(8f), X(8f), p);
            r.set(X(x + 50f + ew + 4f), X(250f), X(x + w - 50f), X(266f));
            p.setColor(Palette.alpha(ENGINE, 0xC0));
            if (ew + 4f < w - 100f) c.drawRoundRect(r, X(8f), X(8f), p);
        }

        float cy = 282f;
        card(c, x, cy, w, 228f);
        if (s.charging()) {
            icon(c, "ev_ic_main_charging_s", x + 40f, cy + 34f, 48f, 48f);
            txt(c, "Charging...", x + 104f, cy + 70f, 34f, ink(CHARGE), Fonts.SEMIBOLD, Paint.Align.LEFT);
            txt(c, s.std120 == 1 ? portableName() : stationName(), x + w - 50f, cy + 70f, 30f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
            value(c, s.remCharging < 0 ? "--" : dur(s.remCharging), "", x + 104f, cy + 158f, 64f, normal(), Paint.Align.LEFT);
            txt(c, s.remCharging >= 0 ? "Charging will be completed in " + dur(s.remCharging) + "." : "Calculating...",
                    x + 104f, cy + 198f, 26f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        } else {
            txt(c, "Expected Charging Time", x + 50f, cy + 52f, 30f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
            String[][] rows = {{stationName(), dur(s.remStation)}, {portableName(), dur(PhevData.portable(s))}};
            for (int i = 0; i < 2; i++) {
                float ry = cy + 66f + i * 60f;
                icon(c, "ev_ic_main_charging_s", x + 50f, ry + 8f, 40f, 40f);
                txt(c, rows[i][0], x + 104f, ry + 40f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
                txt(c, rows[i][1], x + w - 50f, ry + 40f, 32f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
                if (i == 0) line(c, x + 50f, ry + 58f, w - 100f);
            }
            txt(c, "The charging time may vary depending on charging conditions.", x + 50f, cy + 210f, 24f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        }
    }

    // ---------------------------------------------------------------- Charge Management (stock charge_management_*)

    private static final String[] CURRENT = {"Maximum", "Reduced", "Minimum"};

    private void chargeMgmt(Canvas c) {
        float x = 70f, w = 1060f;
        card(c, x, 24f, w, 486f);
        txt(c, "Scheduled Charging", x + 40f, 24f + 58f, 32f, ink(HIGHLIGHT), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, !s.departKnown() ? "--" : s.scheduled() ? "On" : "Off", x + w - 40f, 24f + 58f, 32f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
        String[][] rows = new String[4][];
        for (int i = 0; i < 2; i++) {
            String v = !s.departKnown() ? "--" : time(s.departHour(i), s.departMin(i)) + "  " + days(s.departDays(i))
                    + (s.departSet(i) ? "" : "  (Off)");
            rows[i] = new String[]{"Departure " + (i + 1), v};
        }
        String op;
        if (!s.offPeakKnown()) op = "--";
        else if (!s.offPeakSet()) op = "Not Set";
        else op = time(s.offPeak[0], s.offPeak[1] * 10) + " – " + time(s.offPeak[2], s.offPeak[3] * 10);
        rows[2] = new String[]{"Off-peak Hours", op};
        int mode = s.offPeakMode();
        rows[3] = new String[]{"Off-peak Charging", mode == 2 ? "Prioritize Off-peak" : mode == 3 ? "Off-peak Only" : mode < 0 ? "--" : "Not Set"};
        for (int i = 0; i < rows.length; i++) {
            float ry = 24f + 84f + i * 80f;
            txt(c, rows[i][0], x + 40f, ry + 50f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            txt(c, rows[i][1], x + w - 40f, ry + 50f, 30f, w - 80f - width(rows[i][0], 30f, Fonts.REGULAR) - 24f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
            line(c, x + 40f, ry + 79f, w - 80f);
        }
        float ey = 24f + 84f + 4 * 80f;
        txt(c, "Expected Charging Time", x + 40f, ey + 50f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        String ex;
        if (!s.scheduled()) ex = s.departKnown() ? "Set Next Departure time first." : "--";
        else if (!s.schedKnown()) ex = "--";
        else ex = DAY[s.sched[0]] + " " + time(s.sched[1], Math.min(59, s.sched[5])) + "  ~  "
                + (s.sched[3] >= 0 && s.sched[3] < 7 ? DAY[s.sched[3]] + " " : "") + time(s.sched[4], Math.min(59, s.sched[2]));
        txt(c, ex, x + w - 40f, ey + 50f, 30f, w - 80f - width("Expected Charging Time", 30f, Fonts.REGULAR) - 24f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);

        float x2 = x + w + 30f, w2 = 1850f - x2;
        card(c, x2, 24f, w2, 330f);
        txt(c, "AC Charging Current", x2 + 40f, 24f + 58f, 32f, ink(HIGHLIGHT), Fonts.SEMIBOLD, Paint.Align.LEFT);
        int[] cur = {s.currentStation(), s.currentPortable()};
        String[] name = {stationName(), portableName()};
        for (int i = 0; i < 2; i++) {
            float ry = 24f + 84f + i * 80f;
            txt(c, name[i], x2 + 40f, ry + 50f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            txt(c, cur[i] < 0 ? "--" : CURRENT[cur[i]], x2 + w2 - 40f, ry + 50f, 30f, w2 - 80f - width(name[i], 30f, Fonts.REGULAR) - 24f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
            if (i == 0) line(c, x2 + 40f, ry + 79f, w2 - 80f);
        }
        txt(c, "Scheduled Charging will be activated", x2 + 40f, 24f + 270f, 24f, w2 - 80f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        txt(c, "based on departure time.", x2 + 40f, 24f + 302f, 24f, w2 - 80f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        button(c, "Change in Stock App", x2 + (w2 - 400f) / 2f, 400f, 400f, T_STOCK);
        txt(c, "ccNC shows these settings; the stock app changes them.", x2 + w2 / 2f, 500f, 22f, w2 - 40f, dim(), Fonts.REGULAR, Paint.Align.CENTER);
    }

    // ---------------------------------------------------------------- ECO Driving (stock eco_driving_*)

    private void eco(Canvas c) {
        // Page switch (Fuel Economy | History), as the stock ECO Driving sub-menu.
        String[] pages = {"Fuel Economy", "History"};
        float px = 70f;
        for (int i = 0; i < 2; i++) {
            float pw = width(pages[i], 28f, Fonts.SEMIBOLD) + 64f;
            r.set(X(px), X(20f), X(px + pw), X(76f));
            p.setColor(ecoPage == i ? Palette.alpha(Palette.ACCENT, 0x40) : pressed == T_PAGE + i ? Palette.PRESS : 0);
            if (ecoPage == i || pressed == T_PAGE + i) c.drawRoundRect(r, X(28f), X(28f), p);
            txt(c, pages[i], px + pw / 2f, 58f, 28f, ecoPage == i ? normal() : dim(), Fonts.SEMIBOLD, Paint.Align.CENTER);
            target(px, 20f, pw, 56f, T_PAGE + i);
            px += pw + 12f;
        }
        if (ecoPage == 0) fuelEconomy(c); else history(c);
    }

    private void fuelEconomy(Canvas c) {
        float x = 70f;
        card(c, x, 96f, 380f, 414f);
        txt(c, "Average", x + 36f, 96f + 62f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        float avg = s.avgFuel();
        txt(c, avg < 0 ? "--.-" : String.format(Locale.US, "%.1f", avg), x + 36f, 96f + 170f, 88f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, s.fuelUnit(), x + 36f, 96f + 220f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        button(c, "Reset", x + 36f, 96f + 316f, 308f, T_RESET);

        float gx = x + 410f, gw = 1850f - gx;
        graph(c, gx, 96f, gw, 196f, "Hybrid Fuel Economy", s.fuelUnit(), s.fuelBars, s.fuelScale(), HIGHLIGHT);
        graph(c, gx, 314f, gw, 196f, "Electric Motor Use", "kW", s.motorBars, 15f, CHARGE);
    }

    /** 26-bar history (stock GraphView): newest at the right ("Now"), 60 min span. */
    private void graph(Canvas c, float x, float y, float w, float h, String title, String unit, float[] bars, float max, int color) {
        card(c, x, y, w, h);
        txt(c, title, x + 30f, y + 44f, 28f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, unit, x + w - 30f, y + 44f, 24f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
        float gx = x + 90f, gy = y + 64f, gw = w - 130f, gh = h - 110f;
        for (int i = 0; i <= 2; i++) {
            float ly = gy + gh - gh * i / 2f;
            p.setColor(Palette.DIVIDER);
            c.drawRect(X(gx), X(ly), X(gx + gw), X(ly + 1.5f), p);
            float gv = max * i / 2f;
            txt(c, gv == Math.round(gv) ? String.valueOf(Math.round(gv)) : String.format(Locale.US, "%.1f", gv), gx - 14f, ly + 8f, 20f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
        }
        float bw = gw / 26f;
        boolean any = false;
        for (int i = 0; i < 26; i++) {
            float v = bars[25 - i];
            if (v < 0) continue;
            any = true;
            float bh = Math.max(3f, gh * Math.min(1f, v / max));
            r.set(X(gx + i * bw + bw * 0.2f), X(gy + gh - bh), X(gx + (i + 1) * bw - bw * 0.2f), X(gy + gh));
            p.setColor(i == 25 ? color : Palette.alpha(color, 0xA0));
            c.drawRoundRect(r, X(3f), X(3f), p);
        }
        txt(c, "60 min", gx, y + h - 14f, 20f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        txt(c, "Now", gx + gw, y + h - 14f, 20f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
        if (!any) txt(c, "No Information", gx + gw / 2f, gy + gh / 2f + 10f, 26f, dim(), Fonts.REGULAR, Paint.Align.CENTER);
    }

    private void history(Canvas c) {
        float x = 70f, w = 1780f;
        card(c, x, 96f, w, 414f);
        if (s.history.isEmpty()) {
            txt(c, "No Information", x + w / 2f, 96f + 190f, 32f, dim(), Fonts.REGULAR, Paint.Align.CENTER);
            txt(c, "ccNC records a drive when the car switches off while ccNC PHEV is running.", x + w / 2f, 96f + 240f, 24f, dim(),
                    Fonts.REGULAR, Paint.Align.CENTER);
            return;
        }
        txt(c, "Date", x + 40f, 96f + 46f, 24f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        txt(c, "Distance", x + 1000f, 96f + 46f, 24f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
        txt(c, "Fuel Economy", x + 1420f, 96f + 46f, 24f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
        java.text.DateFormat df = android.text.format.DateFormat.getMediumDateFormat(getContext());
        int n = Math.min(5, s.history.size());
        for (int i = 0; i < n; i++) {
            PhevData.Trip t = s.history.get(i);
            float ry = 96f + 60f + i * 64f;
            line(c, x + 40f, ry, w - 80f);
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(t.when);
            txt(c, df.format(cal.getTime()) + "  " + time(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)), x + 40f, ry + 44f, 28f,
                    normal(), Fonts.REGULAR, Paint.Align.LEFT);
            value(c, String.format(Locale.US, "%.1f", t.distance), unit(), x + 1000f, ry + 44f, 30f, normal(), Paint.Align.RIGHT);
            value(c, t.fuel <= 0 ? "--.-" : String.format(Locale.US, "%.1f", t.fuel), s.fuelUnit(), x + 1420f, ry + 44f, 30f, normal(), Paint.Align.RIGHT);
        }
        if (s.history.size() > n)
            txt(c, "+ " + (s.history.size() - n) + " more", x + 40f, 96f + 400f, 22f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        button(c, "Delete History", x + w - 300f, 16f, 300f, T_DELETE); // beside the page switch
    }

    // ---------------------------------------------------------------- tab bar (as EvView)

    private void tabs(Canvas c) {
        float rowW = 4 * 126f + 3 * 74f, x0 = (1920f - rowW) / 2f, y = getHeight() / k - 96f + 15f;
        for (int i = 0; i < 4; i++) {
            float x = x0 + i * 200f;
            boolean sel = tab == i;
            bp.setAlpha(sel || pressed == T_TAB + i ? 255 : 150);
            if (TABS[i] != null) icon(c, "ev_ic_tabbar_" + TABS[i] + "_" + (sel ? "s" : pressed == T_TAB + i ? "p" : "n"), x + 3f, y, 120f, 66f);
            else leaf(c, x + 63f, y + 33f, sel || pressed == T_TAB + i);
            bp.setAlpha(255);
            if (sel) {
                r.set(X(x + 63f - 24f), X(y + 66f + 4f), X(x + 63f + 24f), X(y + 66f + 9f));
                p.setColor(Palette.ACCENT);
                c.drawRoundRect(r, X(2.5f), X(2.5f), p);
            }
            target(x - 37f, y - 15f, 200f, 96f, T_TAB + i);
        }
    }

    /** ECO Driving tab icon: an outlined leaf in the tab-icon stroke weight (no ccNC art for it). */
    private void leaf(Canvas c, float cx, float cy, boolean on) {
        int col = Palette.LIGHT ? Palette.TEXT : 0xFFFFFFFF;
        p.setColor(on ? col : Palette.alpha(col, 150));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(2.6f));
        p.setStrokeCap(Paint.Cap.ROUND);
        Path l = new Path();
        l.moveTo(X(cx - 15f), X(cy + 15f));
        l.cubicTo(X(cx - 20f), X(cy - 8f), X(cx - 2f), X(cy - 20f), X(cx + 17f), X(cy - 18f));
        l.cubicTo(X(cx + 19f), X(cy + 2f), X(cx + 6f), X(cy + 20f), X(cx - 15f), X(cy + 15f));
        c.drawPath(l, p);
        c.drawLine(X(cx - 15f), X(cy + 15f), X(cx + 8f), X(cy - 8f), p);
        c.drawLine(X(cx - 15f), X(cy + 15f), X(cx - 21f), X(cy + 21f), p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }
}
