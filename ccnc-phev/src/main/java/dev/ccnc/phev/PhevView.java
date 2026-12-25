package dev.ccnc.phev;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;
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
 * Home (range, charging and economy cards + a see-through car with the Energy Flow), Energy Information,
 * Charge Management and ECO Driving (Fuel Economy graph + History), with the tab bar at the bottom. Drawn on a 1920 x 626 canvas scaled to fit.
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
    private static final int ENGINE = 0xFFF29A38, ELECTRIC = 0xFF35B3DE, CHARGE = 0xFF45D183;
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
    private static final String[] TABS = {"Home", "Energy", "Charging", "ECO Driving"};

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
    private static final int T_TAB = 0, T_CARD = 10, T_PAGE = 20, T_RESET = 30, T_DELETE = 31, T_STOCK = 32;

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
                    if (f < T_CARD) tab = f - T_TAB;
                    else if (f < T_PAGE) {
                        tab = f - T_CARD;
                        if (tab == ECO) ecoPage = 0; // the Average Economy card opens its graph, not the page seen last
                    }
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
        return value(c, v, unit, x, y, size, Math.max(22f, size * 0.5f), color, a);
    }

    private float value(Canvas c, String v, String unit, float x, float y, float size, float us, int color, Paint.Align a) {
        float w = width(v, size, Fonts.SEMIBOLD) + (unit.length() > 0 ? 10f + width(unit, us, Fonts.REGULAR) : 0f);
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
        // Left: the stock widgets' values on three cards, each opens its screen. Right: the car and its energy flow.
        rangeCard(c, 70f, 20f, 664f, 236f);
        chargeCard(c, 70f, 272f, 324f, 228f);
        economyCard(c, 410f, 272f, 324f, 228f);
        flow(c, 776f, 1074f);
    }

    /** A home card that opens a screen: background, pressed state, touch target. */
    private void homeCard(Canvas c, float x, float y, float w, float h, int screen) {
        card(c, x, y, w, h);
        press(c, x, y, w, h, T_CARD + screen, 16f);
        target(x, y, w, h, T_CARD + screen);
    }

    /** {@code size}, made smaller when {@code t} would be wider than {@code maxW} (design px). */
    private float fit(String t, float size, float maxW) {
        float w = width(t, size, Fonts.SEMIBOLD);
        return w <= maxW ? size : size * maxW / w;
    }

    /** Electric and total range, with the battery as a bar. */
    private void rangeCard(Canvas c, float x, float y, float w, float h) {
        homeCard(c, x, y, w, h, ENERGY);
        float l = x + 28f, r2 = x + w - 28f;
        txt(c, "Electric Range", l, y + 50f, 27f, 300f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        value(c, num(s.ev()), unit(), l, y + 148f, 96f, 36f, normal(), Paint.Align.LEFT);
        txt(c, "Total Range", r2, y + 78f, 27f, 240f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
        value(c, num(s.total()), unit(), r2, y + 148f, 62f, 30f, normal(), Paint.Align.RIGHT);
        String soc = s.soc < 0 ? "--" : s.soc + "%";
        txt(c, soc, r2, y + 205f, 30f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
        float bw = w - 56f - 20f - width("100%", 30f, Fonts.SEMIBOLD), by = y + 186f;
        r.set(X(l), X(by), X(l + bw), X(by + 16f));
        p.setColor(track());
        c.drawRoundRect(r, X(8f), X(8f), p);
        if (s.soc > 0) {
            r.set(X(l), X(by), X(l + Math.max(16f, bw * Math.min(100, s.soc) / 100f)), X(by + 16f));
            p.setColor(batteryCharging() ? CHARGE : s.soc <= 15 ? LOW : ELECTRIC);
            c.drawRoundRect(r, X(8f), X(8f), p);
        }
    }

    /** Plugged in: time left. Otherwise the next departure and whether scheduled charging is on. */
    private void chargeCard(Canvas c, float x, float y, float w, float h) {
        homeCard(c, x, y, w, h, CHARGE_MGMT);
        float l = x + 28f, tw = w - 56f;
        txt(c, "Charging", l, y + 50f, 27f, tw, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        if (s.charging()) {
            String left = dur(s.remCharging);
            // at most 56 design px tall: the text floor would push it into the lines above and below on the 8" unit
            txt(c, left, l, y + 116f, fit(left, Math.min(52f, 56f * k / tk), tw), ink(CHARGE), Fonts.SEMIBOLD, Paint.Align.LEFT);
            txt(c, "Until Fully Charged", l, y + 156f, 25f, tw, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        } else {
            String next = nextDeparture();
            if (!s.departKnown()) next = "--";
            else if (next == null) next = "None";
            txt(c, next, l, y + 110f, fit(next, 38f, tw), normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
            txt(c, "Next Departure", l, y + 151f, 25f, tw, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        }
        String on = !s.departKnown() ? "--" : s.scheduled() ? "On" : "Off";
        txt(c, "Schedule", l, y + 198f, 25f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        txt(c, on, l + width("Schedule", 25f, Fonts.REGULAR) + 8f, y + 198f, 25f, s.scheduled() ? ink(ELECTRIC) : normal(),
                Fonts.SEMIBOLD, Paint.Align.LEFT);
    }

    /** Average fuel economy over the newest bars of the graph. */
    private void economyCard(Canvas c, float x, float y, float w, float h) {
        homeCard(c, x, y, w, h, ECO);
        float l = x + 28f, tw = w - 56f, avg = s.avgFuel();
        txt(c, "Average Economy", l, y + 50f, 27f, tw, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        value(c, avg < 0 ? "--.-" : String.format(Locale.US, "%.1f", avg), s.fuelUnit(), l, y + 130f, 56f, 28f, normal(), Paint.Align.LEFT);
        spark(c, l, y + 161f, tw, 44f);
    }

    /** Mini fuel-economy bars (newest right), scaled to the tallest one shown: the full graph has the axis. */
    private void spark(Canvas c, float x, float y, float w, float h) {
        final int n = 16;
        float max = 0f, step = w / n;
        for (int i = 0; i < n; i++) max = Math.max(max, s.fuelBars[i]);
        for (int i = 0; i < n; i++) {
            float v = s.fuelBars[n - 1 - i], bh = v < 0 || max <= 0 ? 4f : Math.max(4f, h * v / max);
            r.set(X(x + i * step), X(y + h - bh), X(x + i * step + step * 0.6f), X(y + h));
            p.setColor(v < 0 ? track() : i == n - 1 ? ELECTRIC : Palette.alpha(ELECTRIC, 0x80));
            c.drawRoundRect(r, X(3f), X(3f), p);
        }
    }

    // ---------------------------------------------------------------- Energy Flow (stock ui/d/a + ui/define/b)

    /** Battery at or below this charge is drawn in red. */
    private static final int LOW = 0xFFE5484D;

    /** Title and sentence per HEV_SYSTEM_MODE (PhevData.FLOW). */
    private static final String[][] MODE = {
            {"Ready", "Ready to drive"},
            {"Idle", "No energy is moving"},
            {"Electric", "Battery is driving the wheels"},
            {"Hybrid", "Engine and motor are driving together"},
            {"Engine", "Engine is driving the wheels"},
            {"Charging", "Engine is charging the battery"},
            {"Regenerating", "Slowing down is charging the battery"},
            {"Engine Braking", "Engine is slowing the car"},
            {"Charging", "Engine is driving and charging the battery"},
            {"Charging", "Engine is charging while the motor drives"},
            {"Charging", "Engine and wheels are charging the battery"},
            {"Regenerating", "Slowing down is charging the battery"},
    };

    /**
     * The see-through car (front to the left), 930 x 440, in layers cut to their content: the shell over the powertrain,
     * and each part again as it looks when it works. ccNC's own art (ccnc-phev/art/car), not from the unit.
     */
    private static final float CAR_X = 848f, CAR_Y = 58f;
    /** The battery on the car art, and the opacity of its empty part. */
    private static final float BATT_X = 385f, BATT_Y = 107f, BATT_W = 220f, BATT_H = 226f;
    private static final int EMPTY = 0x50;

    // Energy paths on the car art (x, y pairs), each in the direction named.
    private static final float[]
            FUEL = {655.7f, 160.8f, 637.8f, 107.4f, 634.6f, 101.4f, 629.8f, 97.7f, 623.3f, 96.2f, 351.6f, 96f, 336.7f, 96.6f,
                    322.9f, 100.3f, 220.8f, 141.1f},                                             // tank -> engine
            ENGINE_MOTOR = {202f, 189.4f, 202f, 238.8f},
            MOTOR_BATTERY = {218.2f, 242.5f, 259.7f, 242.4f, 274.2f, 240.5f, 309.3f, 231f, 346.5f, 224.8f, 380.5f, 220f},
            PLUG_BATTERY = {767.5f, 391.3f, 742.1f, 370.5f, 732.4f, 364.7f, 670.3f, 339.7f, 652.8f, 331.6f, 600.3f, 304.5f},
            SHAFT_BOTTOM = {205.7f, 295.2f, 205.7f, 381.6f}, SHAFT_TOP = {205.7f, 253.8f, 205.7f, 58.4f}, // -> wheel
            SHAFT_TOP_END = {205.7f, 96f, 205.7f, 58.4f};                                        // only past the engine

    private final Path route = new Path();

    /** A column of the energy-flow table; nothing flows from the engine or motor while plugged in. */
    private int f(int col) { return s.charging() ? 0 : s.flow(col); }

    /** The battery is taking energy: plugged in, or from the motor. */
    private boolean batteryCharging() { return s.charging() || s.flow(3) == 2; }

    private void flow(Canvas c, float x, float w) {
        boolean known = s.mode >= 0 && s.mode < MODE.length;
        String title = s.charging() ? "Charging" : known ? MODE[s.mode][0] : "--";
        String line = s.charging() ? s.std120 == 1 ? portableName() : stationName() : known ? MODE[s.mode][1] : "";
        txt(c, title, x, 48f, 36f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, line, x + w, 48f, 27f, w - width(title, 36f, Fonts.SEMIBOLD) - 40f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);

        boolean engine = f(4) == 2, drive = f(5) == 2, regen = f(5) == 1, charge = batteryCharging();
        // The battery is filled up to its charge, from the left as the range card's bar; the empty rest is dimmed.
        int full = Math.round(X(CAR_X + BATT_X + BATT_W * (s.soc < 0 ? 1f : Math.min(100, s.soc) / 100f)));
        int bl = Math.round(X(CAR_X + BATT_X)), br = Math.round(X(CAR_X + BATT_X + BATT_W));
        int bt = Math.round(X(CAR_Y + BATT_Y)), bb = Math.round(X(CAR_Y + BATT_Y + BATT_H));
        c.save();
        c.clipRect(full, bt, br, bb, Region.Op.DIFFERENCE);
        layer(c, "parts", 141f, 69f);
        c.restore();
        if (full < br) {
            c.save();
            c.clipRect(full, bt, br, bb);
            bp.setAlpha(EMPTY);
            layer(c, "parts", 141f, 69f);
            bp.setAlpha(0xFF);
            c.restore();
        }
        if (engine) {
            layer(c, "engine_on", 141f, 98f);
            layer(c, "tank_on", 625f, 122f);
        } else if (f(4) == 1) layer(c, "engine_turning", 141f, 98f);
        if (drive || regen) layer(c, drive ? "motor_drive" : "motor_charge", 166f, 215f);
        if (charge || f(3) == 3) {
            c.save();
            c.clipRect(bl, bt, full, bb);
            layer(c, charge ? "battery_charge" : "battery_drive", BATT_X, BATT_Y);
            c.restore();
        }
        Bitmap shell = carArt("shell");
        if (shell != null) draw(c, Art.ink(shell, Palette.SUBTEXT), CAR_X + 41f, CAR_Y + 18f, shell.getWidth(), shell.getHeight());

        if (engine) route(c, FUEL, ENGINE, true, 6f);
        if (f(2) == 2) route(c, ENGINE_MOTOR, ENGINE, true, 8f);
        if (f(3) >= 2) route(c, MOTOR_BATTERY, charge ? CHARGE : ELECTRIC, f(3) == 2, 8f);
        if (s.charging()) route(c, PLUG_BATTERY, CHARGE, true, 9f);
        // Front wheels: the motor's side and the engine's side; both take the one colour when only one of them works.
        if (f(0) >= 2 || f(1) >= 2) {
            int byMotor = f(1) == 2 ? CHARGE : ELECTRIC, byEngine = f(0) == 3 ? braking() : ENGINE;
            int top = f(0) >= 2 ? byEngine : byMotor, bottom = f(1) >= 2 ? byMotor : byEngine;
            boolean out = f(0) != 3 && f(1) != 2; // to the wheels, or from them (regeneration, engine braking)
            route(c, f(0) >= 2 ? SHAFT_TOP : SHAFT_TOP_END, top, out, 7f); // the motor's power doesn't cross the engine
            route(c, SHAFT_BOTTOM, bottom, out, 7f);
            wheel(c, 50.9f, top);
            wheel(c, 389.1f, bottom);
        }

        txt(c, "Engine", CAR_X + 252f, CAR_Y + 162f, 25f, 122f, engine ? ink(ENGINE) : normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, "Motor", CAR_X + 252f, CAR_Y + 275f, 25f, 122f, drive ? ink(ELECTRIC) : regen ? ink(CHARGE) : normal(),
                Fonts.SEMIBOLD, Paint.Align.LEFT);
        if (s.soc >= 0) { // dark on the filled part, the theme's text colour on the empty one: the edge can cross the number
            c.save();
            c.clipRect(bl, bt, full, bb);
            txt(c, s.soc + "%", CAR_X + 495f, CAR_Y + 240f, 56f, 0xFF04202C, Fonts.SEMIBOLD, Paint.Align.CENTER);
            c.restore();
            c.save();
            c.clipRect(full, bt, br, bb);
            txt(c, s.soc + "%", CAR_X + 495f, CAR_Y + 240f, 56f, normal(), Fonts.SEMIBOLD, Paint.Align.CENTER);
            c.restore();
        }
        if (s.charging() || s.flow(4) == 2 || s.flow(5) >= 1 || s.flow(0) >= 2) {
            removeCallbacks(flowTick);
            postDelayed(flowTick, 40);
        }
    }

    /** One layer of the car, where it was cut from the 930 x 440 art. */
    private void layer(Canvas c, String name, float x, float y) {
        Bitmap b = carArt(name);
        if (b != null) draw(c, b, CAR_X + x, CAR_Y + y, b.getWidth(), b.getHeight());
    }

    private Bitmap carArt(String name) {
        String key = "car/" + name;
        Bitmap b = cache.get(key);
        if (b != null) return b;
        try {
            InputStream in = getContext().getAssets().open("ccnc/phev/car/" + name + ".webp");
            b = BitmapFactory.decodeStream(in);
            in.close();
        } catch (Throwable t) { b = null; }
        if (b != null) cache.put(key, b);
        return b;
    }

    /** The flow's next frame: one pending at a time (a delayed redraw per onDraw piled up to every frame). */
    private final Runnable flowTick = new Runnable() { @Override public void run() { invalidate(); } };

    @Override protected void onDetachedFromWindow() { removeCallbacks(flowTick); super.onDetachedFromWindow(); }

    /** Engine braking (wheels -> engine): neutral grey, darker in light themes. */
    private static int braking() { return Palette.LIGHT ? 0xFF6E7B87 : 0xFFB8C2CC; }

    /** One energy path: a soft line with dots moving along it, forward (first point to last) or back. */
    private void route(Canvas c, float[] pt, int color, boolean forward, float size) {
        route.rewind();
        route.moveTo(X(CAR_X + pt[0]), X(CAR_Y + pt[1]));
        float len = 0f;
        for (int i = 2; i < pt.length; i += 2) {
            route.lineTo(X(CAR_X + pt[i]), X(CAR_Y + pt[i + 1]));
            len += (float) Math.hypot(pt[i] - pt[i - 2], pt[i + 1] - pt[i - 1]);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(X(size - 2f));
        p.setColor(Palette.alpha(color, 0x52));
        c.drawPath(route, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeJoin(Paint.Join.MITER);
        p.setColor(color);
        final float step = 18f;
        float phase = (SystemClock.uptimeMillis() % 800) / 800f * step;
        if (!forward) phase = step - phase;
        float start = 0f;                       // distance along the path where the current segment starts
        for (int i = 2; i < pt.length; i += 2) {
            float dx = pt[i] - pt[i - 2], dy = pt[i + 1] - pt[i - 1], seg = (float) Math.hypot(dx, dy);
            for (float d = phase + (float) Math.ceil(Math.max(0f, start - phase) / step) * step; d < start + seg && d <= len; d += step) {
                float t = (d - start) / seg;
                c.drawCircle(X(CAR_X + pt[i - 2] + dx * t), X(CAR_Y + pt[i - 1] + dy * t), X(size / 2f), p);
            }
            start += seg;
        }
    }

    /** A front wheel's outer edge, lit in the colour of what drives it. */
    private void wheel(Canvas c, float y, int color) {
        p.setColor(color);
        c.drawRect(X(CAR_X + 135.3f), X(CAR_Y + y - 2f), X(CAR_X + 276.2f), X(CAR_Y + y + 2f), p);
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
        float grow = tk / k - 1f; // how much the text floor enlarges text (0 at 1920): the plot starts lower to clear the title
        txt(c, title, x + 30f, y + 44f - 14f * grow, 28f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, unit, x + w - 30f, y + 44f - 14f * grow, 24f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
        float gx = x + 90f, gy = y + 64f + 44f * grow, gw = w - 130f, gh = h - 110f - 44f * grow;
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

    // ---------------------------------------------------------------- tab bar

    /** Icon + name per screen, between the bottom row's pills; icons only where the names don't fit (the 8" unit). */
    private void tabs(Canvas c) {
        final float ic = 30f, gap = 14f, pad = 30f, size = 27f;
        int[] free = dev.ccnc.common.Chrome.bottomGap(getWidth());
        float y = getHeight() / k - 96f, total = 0f;
        float[] w = new float[4];
        for (int i = 0; i < 4; i++) total += w[i] = pad + ic + gap + width(TABS[i], size, Fonts.SEMIBOLD) + pad;
        boolean names = total <= (free[1] - free[0]) / k;
        if (!names) for (int i = 0; i < 4; i++) w[i] = Math.min(200f, (free[1] - free[0]) / k / 4f);
        float x = 960f;
        for (int i = 0; i < 4; i++) x -= w[i] / 2f;
        for (int i = 0; i < 4; i++) {
            boolean sel = tab == i;
            int col = sel || pressed == T_TAB + i ? normal() : dim();
            if (names) {
                tabIcon(c, i, x + pad, y + 33f, ic, col);
                txt(c, TABS[i], x + pad + ic + gap, y + 57f, size, col, sel ? Fonts.SEMIBOLD : Fonts.REGULAR, Paint.Align.LEFT);
            } else tabIcon(c, i, x + w[i] / 2f - 23f, y + 25f, 46f, col);
            if (sel) {
                float cx = x + w[i] / 2f;
                r.set(X(cx - 24f), X(y + 80f), X(cx + 24f), X(y + 85f));
                p.setColor(Palette.ACCENT);
                c.drawRoundRect(r, X(2.5f), X(2.5f), p);
            }
            target(x, y, w[i], 96f, T_TAB + i);
            x += w[i];
        }
    }

    private final Path glyph = new Path();

    /** Tab icons in one stroke weight, drawn on a 32 x 32 grid: house, bars, plug, leaf. */
    private void tabIcon(Canvas c, int i, float x, float y, float size, int color) {
        glyph.rewind();
        if (i == HOME) {
            glyph.moveTo(4f, 26f); glyph.lineTo(4f, 13.5f); glyph.lineTo(16f, 4f); glyph.lineTo(28f, 13.5f); glyph.lineTo(28f, 26f);
            glyph.lineTo(20f, 26f); glyph.lineTo(20f, 18f); glyph.lineTo(12f, 18f); glyph.lineTo(12f, 26f); glyph.close();
        } else if (i == ENERGY) {
            float[] top = {18f, 11f, 15f, 5f};
            for (int b = 0; b < 4; b++) { glyph.moveTo(5f + b * 7.33f, 27f); glyph.lineTo(5f + b * 7.33f, top[b]); }
        } else if (i == CHARGE_MGMT) {
            glyph.moveTo(11f, 4f); glyph.lineTo(11f, 11f);
            glyph.moveTo(21f, 4f); glyph.lineTo(21f, 11f);
            glyph.moveTo(7f, 11f); glyph.lineTo(25f, 11f); glyph.lineTo(25f, 15f);
            glyph.cubicTo(25f, 27f, 7f, 27f, 7f, 15f); glyph.close();
            glyph.moveTo(16f, 24f); glyph.lineTo(16f, 29f);
        } else {
            glyph.moveTo(6f, 26f); glyph.cubicTo(3f, 12f, 13f, 5f, 27f, 6f); glyph.cubicTo(28f, 19f, 19f, 28f, 6f, 26f);
            glyph.lineTo(18f, 14f);
        }
        c.save();
        c.translate(X(x), X(y));
        c.scale(X(size) / 32f, X(size) / 32f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.4f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        c.drawPath(glyph, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeJoin(Paint.Join.MITER);
        c.restore();
    }
}
