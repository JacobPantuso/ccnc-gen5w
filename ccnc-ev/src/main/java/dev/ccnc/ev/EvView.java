package dev.ccnc.ev;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;

import dev.ccnc.common.Art;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/** ccNC EV scene (evhmi): Home.Main with the car battery graph, plus the tab bar (Home, Energy Info, Charging, Setting). */
final class EvView extends View {

    interface Actions { void openStock(); }

    private static final int HIGHLIGHT = 0xFF27A6D0, NORMAL = 0xFFDFEDFE, DIM = 0x80DFEDFE;
    /** Theme-aware colours, read at draw time: the dark-theme values above as before, ccNC's dark ink in light themes. */
    private static int normal() { return Palette.LIGHT ? Palette.TEXT : NORMAL; }
    private static int dim() { return Palette.LIGHT ? Palette.SUBTEXT : DIM; }
    /** Empty slider / ratio track and the charge-limit range on it. */
    private static int track() { return Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x1F) : 0xFF19242E; }
    private static int range() { return Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x3D) : 0xFF364350; }
    /** Coloured text (titles in the energy dot colours, highlight headings): darkened in light themes for contrast. */
    private static int ink(int color) {
        if (!Palette.LIGHT) return color;
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        return 0xFF000000 | (r * 62 / 100) << 16 | (g * 62 / 100) << 8 | b * 62 / 100;
    }

    private static final String[] TABS = {"ev_home", "energy_info", "charging", "setting"};

    private final Actions actions;
    private EvData.Snapshot s = new EvData.Snapshot();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final HashMap<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private final RectF r = new RectF();
    private final RectF[] tabBox = new RectF[4];
    private float k;
    private int tab = 0, pressed = -1;

    EvView(Context c, Actions a) {
        super(c);
        actions = a;
        for (int i = 0; i < 4; i++) tabBox[i] = new RectF();
        setClickable(true);
    }

    void setSnapshot(EvData.Snapshot snap) { s = snap; invalidate(); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int hit = -1;
        for (int i = 0; i < 4; i++) if (tabBox[i].contains(e.getX(), e.getY())) hit = i;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: pressed = hit; invalidate(); return true;
            case MotionEvent.ACTION_UP:
                int f = pressed;
                pressed = -1;
                if (f >= 0 && f == hit) {
                    if (f == 3) actions.openStock(); else tab = f;
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL: pressed = -1; invalidate(); return true;
            default: return true;
        }
    }

    private Bitmap bmp(String name, boolean ninePatch) {
        String key = name + (ninePatch ? "#9" : "");
        Bitmap b = cache.get(key);
        if (b != null) return b;
        try {
            InputStream in = getContext().getAssets().open("ccnc/ev/" + name + ".png");
            b = BitmapFactory.decodeStream(in);
            in.close();
            if (b != null && ninePatch) b = Bitmap.createBitmap(b, 1, 1, b.getWidth() - 2, b.getHeight() - 2);
        } catch (Throwable t) { b = null; }
        if (b != null) cache.put(key, b);
        return b;
    }

    private float X(float d) { return d * k; }

    /** List divider: the ccNC line art in dark themes, the theme divider colour in light ones. */
    private void line(Canvas c, float x, float y, float w) {
        if (!Palette.LIGHT) { img(c, "co_bg_list_line.9", x, y, w, 2f, true); return; }
        p.setColor(Palette.DIVIDER);
        c.drawRect(X(x), X(y), X(x + w), X(y + 2f), p);
    }

    private void img(Canvas c, String name, float x, float y, float w, float h, boolean nine) {
        draw(c, bmp(name, nine), x, y, w, h);
    }

    /** White icon art drawn straight on the background: redrawn in dark ink in light themes (unchanged in dark ones). */
    private void icon(Canvas c, String name, float x, float y, float w, float h) {
        draw(c, Art.ink(bmp(name, false)), x, y, w, h);
    }

    private void draw(Canvas c, Bitmap b, float x, float y, float w, float h) {
        if (b == null) return;
        r.set(X(x), X(y), X(x + w), X(y + h));
        c.drawBitmap(b, null, r, p);
    }

    /** ccNC card (ev_bg_main.9) drawn as a real 9-patch, so its rounded corners keep their shape at any size. */
    private void card(Canvas c, float x, float y, float w, float h) {
        if (Palette.LIGHT) {
            // The ccNC card art is a dark panel; light themes get the theme's card fill with a hairline border.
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
        if (d == null) { img(c, "ev_bg_main.9", x, y, w, h, true); return; }
        d.setBounds(Math.round(X(x)), Math.round(X(y)), Math.round(X(x + w)), Math.round(X(y + h)));
        d.draw(c);
    }

    private void txt(Canvas c, String t, float x, float y, float size, int color, int face, Paint.Align a) {
        p.setTypeface(Fonts.get(getContext(), face));
        p.setTextSize(X(size));
        p.setColor(color);
        p.setTextAlign(a);
        c.drawText(t, X(x), X(y), p);
    }

    private float width(String t, float size, int face) {
        p.setTypeface(Fonts.get(getContext(), face));
        p.setTextSize(X(size));
        return p.measureText(t) / k;
    }

    @Override protected void onDraw(Canvas c) {
        k = Math.min(getWidth() / 1920f, getHeight() / 626f);
        float ox = (getWidth() / k - 1920f) / 2f;
        c.save();
        c.translate(X(ox), 0);
        int soc = s.soc; // already in % (EvData.half)
        if (tab == 0) home(c, soc);
        else if (tab == 1) energy(c);
        else charging(c);
        tabs(c);
        c.restore();
    }

    private void home(Canvas c, int soc) {
        boolean chg = s.charging();
        // Left: CarBatteryGraph (524 x 230) centred in the left half, EVHomeBattery 254 x 48 at (144, 128) inside it.
        float gx = 62f + (860f - 524f) / 2f, gy = 132f;
        img(c, "ev_etc_electricityuse_sedan", gx, gy, 524f, 230f, false);
        img(c, "ev_etc_battery_bg", gx + 144f, gy + 128f, 254f, 48f, false);
        if (soc >= 0) {
            int idx = Math.max(0, Math.min(20, (100 - soc) / 5));
            String set = chg ? "charger" : soc <= 10 ? "r_charger" : soc <= 20 ? "o_charger" : "charger";
            img(c, "ev_etc_battery_" + set + "_" + (idx < 10 ? "0" : "") + idx, gx + 144f, gy + 128f, 254f, 48f, false);
        }
        if (chg && soc >= 0) sweep(c, gx + 144f, gy + 128f, soc);
        img(c, "ev_etc_battery_line", gx + 144f, gy + 128f, 254f, 48f, false);
        // Battery rate: 78 px SemiBold number + 56 px "%", centred above the battery.
        String rate = soc < 0 ? "--" : String.valueOf(soc);
        float w = width(rate, 78f, Fonts.SEMIBOLD) + 8f + width("%", 56f, Fonts.REGULAR) + (chg ? 54f : 0f);
        float x = gx + 262f - w / 2f, base = gy + 50f + 65f;
        if (chg) { img(c, "ev_ic_main_charging", x, gy + 50f, 32f, 62f, false); x += 54f; postInvalidateDelayed(40); }
        txt(c, rate, x, base, 78f, NORMAL, Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, "%", x + width(rate, 78f, Fonts.SEMIBOLD) + 8f, base, 56f, NORMAL, Fonts.REGULAR, Paint.Align.LEFT);
        if (chg) {
            // q037 realTimeChargingInfo: 40 px icon + "AC Charging" 32 px SemiBold, below the battery graph.
            String t = s.fast > 0 ? "DC Charging" : "AC Charging";
            float tw = width(t, 32f, Fonts.SEMIBOLD) + 49f, tx = gx + 262f - tw / 2f, ty = gy + 230f + 28f;
            icon(c, "ev_ic_main_charging_s", tx, ty, 40f, 40f);
            txt(c, t, tx + 49f, ty + 31f, 32f, ink(HIGHLIGHT), Fonts.SEMIBOLD, Paint.Align.LEFT);
        }

        // Right: range card with the battery bar, then three tiles.
        float rx = 946f, rw = 1857f - rx, ry = 40f, rh = 250f;
        card(c, rx, ry, rw, rh);
        String u = s.km() ? "km" : "mi";
        txt(c, "Range", rx + 36f, ry + 58f, 28f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        String d = s.dte < 0 ? "--" : String.valueOf(s.dte);
        txt(c, d, rx + 36f, ry + 168f, 104f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, u, rx + 50f + width(d, 104f, Fonts.SEMIBOLD), ry + 168f, 44f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        // Range at each charge limit, on the right (the car's estimate for a full AC / DC charge to its limit).
        if (okRange(s.dteSlow) || okRange(s.dteQuick)) {
            float vx = rx + rw - 36f;
            txt(c, "At Max. Charge", vx, ry + 58f, 28f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
            txt(c, "AC  " + (okRange(s.dteSlow) ? s.dteSlow + " " + u : "--"), vx, ry + 112f, 34f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
            txt(c, "DC  " + (okRange(s.dteQuick) ? s.dteQuick + " " + u : "--"), vx, ry + 162f, 34f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
        }
        // Battery bar: level now, the AC limit as a tick.
        float bx = rx + 36f, bw = rw - 72f, by = ry + 200f;
        r.set(X(bx), X(by), X(bx + bw), X(by + 12f));
        p.setColor(track());
        c.drawRoundRect(r, X(6f), X(6f), p);
        if (soc > 0) {
            r.set(X(bx), X(by), X(bx + bw * Math.min(100, soc) / 100f), X(by + 12f));
            p.setColor(chg ? HIGHLIGHT : soc <= 10 ? 0xFFE5484D : soc <= 20 ? 0xFFF08A24 : 0xFF2BBB46);
            c.drawRoundRect(r, X(6f), X(6f), p);
        }
        if (s.targetSlow > 0 && s.targetSlow < 100) {
            float tx = bx + bw * s.targetSlow / 100f;
            p.setColor(normal());
            c.drawRect(X(tx - 1.5f), X(by - 6f), X(tx + 1.5f), X(by + 18f), p);
        }

        String nd = nextDeparture();
        String[][] tiles = new String[3][];
        int n = 0;
        if (chg && s.remMin > 0) tiles[n++] = new String[]{"Charging Time", (s.remMin / 60) + " h " + (s.remMin % 60) + " m", chgTo()};
        tiles[n++] = new String[]{"Max. % Charge", "AC " + (s.targetSlow < 0 ? "--" : s.targetSlow + "%"), "DC " + (s.targetQuick < 0 ? "--" : s.targetQuick + "%")};
        String[] dep = s.depart == null ? new String[]{"--", ""} : nd == null ? new String[]{"None", ""} : nd.split(" ", 2);
        tiles[n++] = new String[]{"Next Departure", dep.length > 1 ? dep[1] : dep[0], dep.length > 1 ? dep[0] : ""};
        if (n < 3) {
            boolean set = s.offPeakKnown() && s.offMode() != 0;
            tiles[n++] = new String[]{"Off-peak Hours", s.offPeak == null ? "--" : set ? time(s.offStartH(), s.offStartM()) : "Not set",
                    set ? "to " + time(s.offEndH(), s.offEndM()) + (s.offMode() == 2 ? " (only)" : "") : ""};
        }
        float tw = (rw - 2 * 24f) / 3f, ty = ry + rh + 24f, th = 500f - ty;
        for (int i = 0; i < 3; i++) {
            float tx = rx + i * (tw + 24f);
            card(c, tx, ty, tw, th);
            txt(c, tiles[i][0], tx + 28f, ty + 48f, 26f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            txt(c, tiles[i][1], tx + 28f, ty + 112f, 44f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
            if (!tiles[i][2].isEmpty()) txt(c, tiles[i][2], tx + 28f, ty + 158f, 28f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        }
    }

    /** "to 90%": the limit of the charger in use, or "" when unknown. */
    private String chgTo() { int t = s.fast > 0 ? s.targetQuick : s.targetSlow; return t > 0 ? "to " + t + "%" : ""; }

    private static boolean okRange(int v) { return v > 0 && v < 1023; }

    /** Home info list under the range (ccNC Home.Main widgets: charge limit, schedule): label left, value right. */
    private void infoRows(Canvas c, float x, float y, float w, String[][] rows) {
        for (int i = 0; i < rows.length; i++) {
            float ry = y + i * 92f;
            txt(c, rows[i][0], x, ry + 52f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            txt(c, rows[i][1], x + w, ry + 52f, 32f, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
            if (i < rows.length - 1) line(c, x, ry + 91f, w);
        }
    }

    private String time(int h, int m) {
        if (android.text.format.DateFormat.is24HourFormat(getContext())) return String.format(Locale.US, "%02d:%02d", h, m);
        return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m, h < 12 ? "AM" : "PM");
    }

    private static final String[] DAY = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};

    private String days(int bits) {
        if (bits == 0x7F) return "Every day";
        if (bits == 0x3E) return "Weekdays";
        if (bits == 0x41) return "Weekends";
        if (bits == 0) return "Once";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 7; i++) if ((bits & 1 << i) != 0) b.append(b.length() > 0 ? " " : "").append(DAY[i]);
        return b.toString();
    }

    /** Next of the (up to two) set departures from now, as "Mon 7:30 AM", or null. */
    private String nextDeparture() {
        java.util.Calendar now = java.util.Calendar.getInstance(), best = null;
        for (int i = 0; i < 2; i++) {
            if (!s.departSet(i)) continue;
            int bits = s.departDays(i);
            for (int d = 0; d < 8; d++) {
                java.util.Calendar t = (java.util.Calendar) now.clone();
                t.add(java.util.Calendar.DAY_OF_YEAR, d);
                t.set(java.util.Calendar.HOUR_OF_DAY, s.departHour(i));
                t.set(java.util.Calendar.MINUTE, s.departMin(i));
                t.set(java.util.Calendar.SECOND, 0);
                int dow = t.get(java.util.Calendar.DAY_OF_WEEK) - 1;
                if (t.before(now) || bits != 0 && (bits & 1 << dow) == 0) continue;
                if (best == null || t.before(best)) best = t;
                break;
            }
        }
        if (best == null) return null;
        return DAY[best.get(java.util.Calendar.DAY_OF_WEEK) - 1] + " " + time(best.get(java.util.Calendar.HOUR_OF_DAY), best.get(java.util.Calendar.MINUTE));
    }

    private String offPeakText() {
        if (s.offPeak == null) return "--";
        if (!s.offPeakKnown() || s.offMode() == 0) return "Not set";
        return time(s.offStartH(), s.offStartM()) + " \u2013 " + time(s.offEndH(), s.offEndM());
    }

    private String limits() {
        String a = s.targetSlow < 0 ? "--" : s.targetSlow + "%", d = s.targetQuick < 0 ? "--" : s.targetQuick + "%";
        return "AC " + a + "  \u00b7  DC " + d;
    }

    /** Drivetrain, Climate, Electronics (the stock widget's order), Regeneration; battery care is the grey part of the bar. */
    private static final int[] DOT = {0xFF48AEC3, 0xFFE1BB31, 0xFFC6784D, 0xFF2BBB46};
    private static final String[] TITLE = {"Drivetrain", "Climate", "Electronics", "Regeneration"};

    private static String kwh(int wh) {
        return wh < 0 ? "--" : String.format(Locale.US, wh < 10000 ? "%.2f" : "%.1f", Math.max(0, wh) / 1000f);
    }

    private static String kw(float v, boolean whole) {
        return Float.isNaN(v) ? "-- kW" : String.format(Locale.US, whole ? "%.0f kW" : "%.2f kW", v) ;
    }

    /** Energy Info: total used, a ratio bar and four cards (energy, share, power right now). Values as the stock EV app scales them (EvData.energy). */
    private void energy(Canvas c) {
        int[] wh = {s.whDrive, s.whClimate, s.whElec};
        long total = 0;
        for (int w : wh) if (w > 0) total += w;
        if (s.whBatt > 0) total += s.whBatt;
        float L = 62f, W = 1795f;

        // Total used, with battery care on the right when it used anything.
        txt(c, "Energy Used", L, 62f, 28f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        String t = total > 0 || s.whDrive >= 0 ? kwh((int) total) : "--";
        txt(c, t, L, 122f, 56f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, "kWh", L + width(t, 56f, Fonts.SEMIBOLD) + 10f, 122f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        if (s.whBatt > 0) {
            String b = "Battery Care  " + kwh(s.whBatt) + " kWh";
            txt(c, b, L + W, 122f, 28f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
        }

        // Ratio bar: one segment per use, 4 px apart; battery care in grey.
        float by = 146f, bh = 26f;
        r.set(X(L), X(by), X(L + W), X(by + bh));
        if (total <= 0) { p.setColor(track()); c.drawRoundRect(r, X(bh / 2f), X(bh / 2f), p); }
        else {
            int sv = c.save();
            Path clip = new Path();
            clip.addRoundRect(r, X(bh / 2f), X(bh / 2f), Path.Direction.CW);
            c.clipPath(clip);
            float x = L;
            int[] parts = {s.whDrive, s.whClimate, s.whElec, s.whBatt};
            for (int i = 0; i < 4; i++) {
                if (parts[i] <= 0) continue;
                float w = W * parts[i] / total;
                boolean last = x + w >= L + W - 1f;
                p.setColor(i < 3 ? DOT[i] : dim());
                c.drawRect(X(x), X(by), X(last ? x + w : Math.max(x, x + w - 4f)), X(by + bh), p);
                x += w;
            }
            c.restoreToCount(sv);
        }

        // Cards.
        boolean regen = !Float.isNaN(s.kwDrive) && s.kwDrive < 0;
        float[] now = {regen ? 0f : s.kwDrive, s.kwClimate, s.kwElec, Float.isNaN(s.kwDrive) ? Float.NaN : regen ? -s.kwDrive : 0f};
        int[] amt = {s.whDrive, s.whClimate, s.whElec, s.whRegen};
        float cw = (W - 3 * 24f) / 4f, cy = 204f, ch = 296f;
        for (int i = 0; i < 4; i++) {
            float x = L + i * (cw + 24f);
            card(c, x, cy, cw, ch);
            if (Palette.LIGHT) { p.setColor(DOT[i]); c.drawCircle(X(x + 36f), X(cy + 42f), X(8f), p); }
            else img(c, "ev_ic_widget_dot_0" + (new int[]{1, 3, 2, 4})[i], x + 28f, cy + 34f, 16f, 16f, false);
            txt(c, TITLE[i], x + 56f, cy + 53f, 30f, ink(DOT[i]), Fonts.SEMIBOLD, Paint.Align.LEFT);
            txt(c, kw(now[i], i == 0 || i == 3), x + cw - 28f, cy + 53f, 26f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);

            String a = kwh(amt[i]);
            txt(c, a, x + 28f, cy + 150f, 64f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
            txt(c, "kWh", x + 38f + width(a, 64f, Fonts.SEMIBOLD), cy + 150f, 32f, dim(), Fonts.REGULAR, Paint.Align.LEFT);

            // Share of the total used; for regeneration, how much came back compared with what was used.
            float share = total > 0 && amt[i] >= 0 ? Math.max(0f, amt[i]) / total : -1f;
            float mx = x + 28f, mw = cw - 56f, my = cy + 186f;
            r.set(X(mx), X(my), X(mx + mw), X(my + 8f));
            p.setColor(track());
            c.drawRoundRect(r, X(4f), X(4f), p);
            if (share > 0) {
                r.set(X(mx), X(my), X(mx + mw * Math.min(1f, share)), X(my + 8f));
                p.setColor(DOT[i]);
                c.drawRoundRect(r, X(4f), X(4f), p);
            }
            String pc = share < 0 ? "--" : String.valueOf(Math.round(100f * share));
            txt(c, pc, x + 28f, cy + 262f, 44f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
            float px = x + 34f + width(pc, 44f, Fonts.SEMIBOLD);
            txt(c, "%", px, cy + 262f, 28f, normal(), Fonts.REGULAR, Paint.Align.LEFT);
            if (i == 3) txt(c, "recovered", px + width("%", 28f, Fonts.REGULAR) + 12f, cy + 262f, 26f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        }
    }

    /** q056 slider rows: 1080 x 40 bar (track #19242e, target #364350, current = highlight), title, current % and "(About N km)". */
    private void charging(Canvas c) {
        int soc = s.soc; // already in % (EvData.half)
        String[] title = {"AC Charger", "DC Charger"};
        int[] target = {s.targetSlow, s.targetQuick};
        int[] dte = {s.dteSlow, s.dteQuick};
        for (int i = 0; i < 2; i++) {
            float x = 90f, y = 40f + i * 250f;
            txt(c, title[i], x, y + 32f, 32f, normal(), Fonts.REGULAR, Paint.Align.LEFT);
            float by = y + 70f;
            r.set(X(x), X(by), X(x + 860f), X(by + 40f));
            p.setColor(track());
            c.drawRoundRect(r, X(20f), X(20f), p);
            if (target[i] >= 0) {
                r.set(X(x), X(by), X(x + 860f * target[i] / 100f), X(by + 40f));
                p.setColor(range());
                c.drawRoundRect(r, X(20f), X(20f), p);
            }
            if (soc >= 0) {
                float cw = 860f * soc / 100f;
                r.set(X(x), X(by), X(x + cw), X(by + 40f));
                p.setColor(HIGHLIGHT);
                c.drawRoundRect(r, X(20f), X(20f), p);
                String t = soc + "%";
                float tw = width(t, 28f, Fonts.REGULAR);
                float lx = Math.max(10f, cw - tw - 20f); // label's left edge, from the bar's start
                if (target[i] >= 0) {
                    // Keep the label clear of the target handle (a 94 px circle): when the two are close, the
                    // label moves beside the handle, to the left while the battery is below the limit, else right.
                    float hc = 860f * target[i] / 100f, gap = 12f;
                    if (lx < hc + 47f + gap && lx + tw > hc - 47f - gap) {
                        float left = hc - 47f - gap - tw, right = hc + 47f + gap;
                        lx = soc <= target[i] && left >= 10f ? left : right + tw <= 850f ? right : Math.max(10f, left);
                    }
                }
                // On the highlight fill (light text there in every theme) when it fits inside it, else on the track.
                int tc = Palette.LIGHT && lx + tw > cw - 10f ? Palette.TEXT : NORMAL;
                txt(c, t, x + lx, by + 30f, 28f, tc, Fonts.REGULAR, Paint.Align.LEFT);
            } else {
                txt(c, "--%", x + 10f, by + 30f, 28f, normal(), Fonts.REGULAR, Paint.Align.LEFT);
            }
            // Handle at the target: circle with the target value.
            if (target[i] >= 0) {
                float hx = x + 860f * target[i] / 100f - 47f;
                p.setColor(Palette.LIGHT ? Palette.TEXT : 0xFFDFEDFE); // light themes: dark handle, light value
                c.drawCircle(X(hx + 47f), X(by + 20f), X(47f), p);
                txt(c, target[i] + "%", hx + 47f, by + 31f, 28f, Palette.LIGHT ? 0xFFFFFFFF : 0xFF0B1117, Fonts.SEMIBOLD, Paint.Align.CENTER);
            }
            if (dte[i] > 0) txt(c, "(About " + dte[i] + " " + (s.km() ? "km" : "mi") + ")", x, by + 90f, 28f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        }
        schedule(c, 1080f, 30f, 1830f - 1080f);
    }

    /** Scheduled Charging and Climate (stock EV3 Charge Management), read-only: both departures and off-peak hours. */
    private void schedule(Canvas c, float x, float y, float w) {
        card(c, x - 30f, y, w + 60f, 370f);
        txt(c, "Scheduled Charging and Climate", x, y + 54f, 30f, ink(HIGHLIGHT), Fonts.SEMIBOLD, Paint.Align.LEFT);
        String[][] rows = new String[3][];
        for (int i = 0; i < 2; i++) {
            String v;
            if (s.depart == null) v = "--";
            else if (!s.departSet(i)) v = "Off";
            else {
                v = time(s.departHour(i), s.departMin(i)) + "  " + days(s.departDays(i));
                if (s.climateOn(i)) v += "  \u00b7  " + (s.climateF(i) ? String.valueOf((int) s.climateTemp(i)) + "\u00b0F"
                        : String.format(Locale.US, "%.1f\u00b0C", s.climateTemp(i))) + (s.climateDefrost(i) ? " + Defog" : "");
            }
            rows[i] = new String[]{"Departure " + (i + 1), v};
        }
        String op = offPeakText();
        if (s.offPeakKnown() && s.offMode() == 2) op += " (only)";
        rows[2] = new String[]{"Off-peak Hours", s.offPeak == null ? "--" : op};
        infoRows(c, x, y + 80f, w, rows);
    }

    /** EVEllipseEffect stand-in: a soft light ellipse sweeping across the filled part of the battery art while charging. */
    private void sweep(Canvas c, float bx, float by, int soc) {
        Bitmap mask = bmp("ev_etc_battery_charger_" + (Math.max(0, Math.min(20, (100 - soc) / 5)) < 10 ? "0" : "") + Math.max(0, Math.min(20, (100 - soc) / 5)), false);
        if (mask == null) return;
        r.set(X(bx), X(by), X(bx + 254f), X(by + 48f));
        int sv = c.saveLayer(r, null, Canvas.ALL_SAVE_FLAG);
        float t = (SystemClock.uptimeMillis() % 1600) / 1600f;
        float cx = bx + 254f * t;
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
        g.setShader(new RadialGradient(X(cx), X(by + 24f), X(70f), 0xCC27A6D0 | 0x00000000, 0x0027A6D0, Shader.TileMode.CLAMP));
        c.drawRect(r, g);
        Paint m = new Paint(Paint.ANTI_ALIAS_FLAG);
        m.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        c.drawBitmap(mask, null, r, m);
        c.restoreToCount(sv);
    }

    private void tabs(Canvas c) {
        // HButton 126 x 66, spacing 74, row centred in the 96 px bottom bar.
        float rowW = 4 * 126f + 3 * 74f, x0 = (1920f - rowW) / 2f, y = 626f / 1f - 96f + 15f + 530f - 530f;
        y = getHeight() / k - 96f + 15f;
        for (int i = 0; i < 4; i++) {
            float x = x0 + i * 200f;
            boolean sel = tab == i;
            String st = pressed == i ? "p" : sel ? "s" : "n";
            // No pill: selected = bright icon + short accent underline (follows the ccNC theme), others dimmed.
            p.setAlpha(sel || pressed == i ? 255 : 150);
            icon(c, "ev_ic_tabbar_" + TABS[i] + "_" + (sel ? "s" : pressed == i ? "p" : "n"), x + 3f, y, 120f, 66f); // art is 120 x 66
            p.setAlpha(255);
            if (sel) {
                r.set(X(x + 63f - 24f), X(y + 66f + 4f), X(x + 63f + 24f), X(y + 66f + 9f));
                p.setColor(Palette.ACCENT);
                c.drawRoundRect(r, X(2.5f), X(2.5f), p);
            }
            tabBox[i].set(X(x0 + i * 200f - 37f + 0f) + X(0), X(y - 15f), X(x + 163f), X(y + 81f));
            tabBox[i].offset(X(ox()), 0);
        }
    }

    private float ox() { return (getWidth() / k - 1920f) / 2f; }
}
