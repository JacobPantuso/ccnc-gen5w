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
import dev.ccnc.common.Charge;
import dev.ccnc.common.ChargePage;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Screen;

/**
 * ccNC EV scene (evhmi): Home.Main with the car battery graph, plus the tab bar (Home, Energy Info, Charging, Setting).
 * While the car charges, Charging Now (full-screen live charging) comes first in the bar.
 */
final class EvView extends View {

    interface Actions { void openStock(); /** Row of the schedule card: 0 / 1 departure, 2 climate, 3 off-peak hours. */ void editSchedule(int row); }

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
    /** Tab id of Charging Now (ids 0-3 are TABS). */
    private static final int LIVE = 4;
    private static final int[] ORDER = {0, 1, 2, 3}, ORDER_LIVE = {LIVE, 0, 1, 2, 3};

    private final Actions actions;
    private EvData.Snapshot s = new EvData.Snapshot();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final HashMap<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private final RectF r = new RectF();
    private final RectF[] tabBox = new RectF[5];
    /** The schedule card's rows on the Charging tab (screen px); empty until drawn or while the car hasn't sent them. */
    private final RectF[] schedBox = {new RectF(), new RectF(), new RectF(), new RectF()};
    private int schedPressed = -1;
    private final Path bolt = new Path();
    private float k;
    /** Text scale: k raised to the text floor (Screen.textK); k itself at 1920. */
    private float tk;
    /** Design px the content sits lower than the top: on the 8" unit it is centred above the tab row (0 at 1920). */
    private float oy;
    /** The design's content band: its 626 height less the 96 px tab row. */
    private static final float CONTENT_H = 626f - 96f;
    /** tab: the tab id shown; pressed: index in the bar. picked: a tab was chosen since the app was opened. */
    private int tab = 0, pressed = -1, quiet;
    private boolean liveShown, picked, fresh = true;
    /** Last snapshot taken while charging: Charging Now keeps showing it during the two quiet polls before it goes. */
    private EvData.Snapshot lastCharging;
    /** DC: the charging screen's page in place of the ring. */
    private final ChargePage dcPage;
    /** DC: a swipe to the left brings the graphs of the charge. page: 0 the charging page, 1 the graphs, between while it moves. */
    private final ChargeGraphs graphs;
    private float page, pageDown, downX, downY;
    private boolean swiping;
    private android.animation.ValueAnimator settle;
    private android.view.VelocityTracker speed;

    EvView(Context c, Actions a) {
        super(c);
        actions = a;
        dcPage = new ChargePage(c);
        graphs = new ChargeGraphs(c);
        for (int i = 0; i < tabBox.length; i++) tabBox[i] = new RectF();
        setClickable(true);
    }

    private int[] order() { return liveShown ? ORDER_LIVE : ORDER; }

    /**
     * Charging Now comes in when charging starts (and opens unless a tab was picked) and goes two quiet polls after it
     * stops (back to Home if it was showing). Polls without car data change nothing.
     */
    void setSnapshot(EvData.Snapshot snap, dev.ccnc.common.ChargeLog log) {
        s = snap;
        if (s.live) {
            boolean first = fresh;
            fresh = false;
            if (s.charging()) {
                quiet = 0;
                lastCharging = s;
                if (s.fast > 0) { Charge g = charge(s); dcPage.set(g); graphs.set(log, g); if (!graphs.ready()) page(0); }
                if (!liveShown) { liveShown = true; pressed = -1; if (!picked) tab = LIVE; }
            } else if (liveShown && (first || ++quiet >= 2)) {
                // Just opened or back: no waiting, the charge ended while the app was away.
                quiet = 0;
                liveShown = false;
                page(0);
                pressed = -1;
                if (tab == LIVE) { tab = 0; picked = false; }
            }
        }
        invalidate();
    }

    /** Back in front: the first poll drops Charging Now at once if the charge ended meanwhile. */
    void resumed() { fresh = true; }

    /** Opened again from the launcher: no tab picked yet, so Charging Now shows while charging. */
    void reopened() {
        picked = false;
        fresh = true;
        page(0);
        if (liveShown) tab = LIVE;
        invalidate();
    }

    private void page(float to) { if (settle != null) settle.cancel(); page = to; swiping = false; }

    private boolean swipes() { return tab == LIVE && (s.charging() || lastCharging == null ? s : lastCharging).fast > 0 && graphs.ready(); }

    /** The graphs follow the finger. true: this touch is a swipe and nothing else. */
    private boolean swipe(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            swiping = false;
            downX = e.getX(); downY = e.getY();
            if (settle != null) settle.cancel();
            pageDown = page;
            if (speed != null) speed.recycle();
            speed = android.view.VelocityTracker.obtain();
        }
        if (speed == null) return false;
        speed.addMovement(e);
        if (a == MotionEvent.ACTION_MOVE) {
            float dx = e.getX() - downX, slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
            if (!swiping && swipes() && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(e.getY() - downY)) { swiping = true; downX += Math.signum(dx) * slop; dx = e.getX() - downX; }
            if (swiping) { page = Math.max(0, Math.min(1, pageDown - dx / getWidth())); invalidate(); }
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            speed.computeCurrentVelocity(1000);
            float v = speed.getXVelocity();
            speed.recycle(); speed = null;
            if (page != 0 && page != 1) {
                float moved = page - pageDown;
                // A flick, or a seventh of the screen, is enough.
                settle(a != MotionEvent.ACTION_UP ? Math.round(page) : Math.abs(v) > getWidth() * 0.25f ? v < 0 ? 1 : 0 : Math.abs(moved) > 0.14f ? moved > 0 ? 1 : 0 : Math.round(pageDown));
            }
        }
        return swiping;
    }

    private void settle(float to) {
        settle = android.animation.ValueAnimator.ofFloat(page, to);
        settle.setDuration(260);
        settle.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
        settle.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator a) { page = (Float) a.getAnimatedValue(); invalidate(); }
        });
        settle.start();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (swipe(e)) { pressed = -1; schedPressed = -1; invalidate(); return true; }
        int hit = -1;
        int[] o = order();
        for (int i = 0; i < o.length; i++) if (tabBox[i].contains(e.getX(), e.getY())) hit = i;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: pressed = hit; schedPressed = hit < 0 ? schedRow(e) : -1; invalidate(); return true;
            case MotionEvent.ACTION_UP:
                int f = pressed;
                pressed = -1;
                int row = schedPressed;
                schedPressed = -1;
                if (row >= 0 && row == schedRow(e)) { dev.ccnc.common.Chrome.beep(getContext()); actions.editSchedule(row); }
                if (f >= 0 && f == hit) {
                    int id = o[f];
                    if (id == 3) actions.openStock(); else { tab = id; picked = true; }
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL: pressed = -1; schedPressed = -1; invalidate(); return true;
            default: return true;
        }
    }

    private int schedRow(MotionEvent e) {
        if (tab != 2) return -1;
        for (int i = 0; i < schedBox.length; i++) if (schedBox[i].contains(e.getX(), e.getY())) return i;
        return -1;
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

    /**
     * Pixel size for a design text size: the text floor (Screen.textK) for labels and values; the big display numbers
     * (56 and up) stay on k, as they are already large and sit in tight spots (the ring, the card heads).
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
        t = dev.ccnc.common.Lang.part(t);
        p.setTypeface(Fonts.get(getContext(), face));
        p.setTextSize(ts(size));
        if (maxW > 0f && ts(size) > X(size)) {
            float w = p.measureText(t);
            if (w > X(maxW)) p.setTextSize(Math.max(X(size), ts(size) * X(maxW) / w));
        }
        p.setTextSize(p.getTextSize() * dev.ccnc.common.Lang.squeeze(p.measureText(t), X(maxW)));
        p.setColor(color);
        p.setTextAlign(a);
        c.drawText(t, X(x), X(y), p);
    }

    private float width(String t, float size, int face) {
        t = dev.ccnc.common.Lang.part(t);
        p.setTypeface(Fonts.get(getContext(), face));
        p.setTextSize(ts(size));
        return p.measureText(t) / k;
    }

    @Override protected void onDraw(Canvas c) {
        k = Math.min(getWidth() / 1920f, getHeight() / 626f);
        tk = Screen.textK(k);
        // The 8" unit scales by width and has height over: the content is centred between the top and the tab row
        // (which keeps to the bottom) instead of leaving a blank band above the tabs. The 10.25" unit: as before.
        oy = Screen.narrow(getContext()) ? Math.max(0f, (getHeight() / k - 96f - CONTENT_H) / 2f) : 0f;
        float ox = (getWidth() / k - 1920f) / 2f;
        EvData.Snapshot now = s.charging() || lastCharging == null ? s : lastCharging;
        if (tab == LIVE && now.fast > 0) dc(c);
        c.save();
        c.translate(X(ox), X(oy));
        int soc = s.soc; // already in % (EvData.half)
        if (tab == LIVE) { if (now.fast <= 0) live(c, now); }
        else if (tab == 0) home(c, soc);
        else if (tab == 1) energy(c);
        else charging(c);
        c.translate(0, -X(oy));
        tabs(c);
        c.restore();
    }

    private static Charge charge(EvData.Snapshot s) {
        Charge g = new Charge();
        g.soc = s.soc;
        g.limit = s.targetQuick > 0 && s.targetQuick < 100 ? s.targetQuick : Charge.NONE;
        g.minutes = Charge.minutes(s.remMin);
        g.range = s.dte;
        g.miles = !s.km();
        g.kw = Float.isNaN(s.chargeKw) ? 0 : s.chargeKw;
        return g;
    }

    /** Charging Now on DC: the car-off charging screen's page, in the theme's colours, centred above the tab row, and the graphs beside it. */
    private void dc(Canvas c) {
        float h = getHeight() - X(96f), f = h / (ChargePage.BOTTOM - ChargePage.TOP + 90f);
        dcPage.colors(normal(), dim(), track());
        dcPage.width(getWidth() / f);
        graphs.colors(normal(), dim(), track());
        graphs.width(getWidth() / f);
        float top = h / 2f - f * (ChargePage.TOP + ChargePage.BOTTOM) / 2f;
        if (page < 1) {
            c.save();
            c.translate(-page * getWidth(), top);
            c.scale(f, f);
            dcPage.draw(c);
            c.restore();
            // Only the page moves, not the tabs.
            postInvalidateOnAnimation(0, 0, getWidth(), (int) h);
        }
        if (!graphs.ready()) return;
        if (page > 0) {
            c.save();
            c.translate((1 - page) * getWidth(), top);
            for (RectF g : new RectF[]{graphs.left, graphs.right}) card(c, g.left * f / k, g.top * f / k, g.width() * f / k, g.height() * f / k);
            c.scale(f, f);
            graphs.draw(c);
            c.restore();
        }
        for (int i = 0; i < 2; i++) {
            float on = 1 - Math.abs(page - i);
            p.setColor(Palette.alpha(Palette.LIGHT ? Palette.TEXT : NORMAL, Math.round(70 + 185 * on)));
            c.drawCircle(getWidth() / 2f + X(i == 0 ? -12f : 12f), h - X(4f), X(5f), p);
        }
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
        if (chg) { img(c, "ev_ic_main_charging", x, gy + 50f, 32f, 62f, false); x += 54f; removeCallbacks(homeTick); postDelayed(homeTick, 40); }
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
        // Battery bar: level now, with the AC and DC charge limits as labelled ticks.
        float bx = rx + 36f, bw = rw - 72f, by = ry + 190f;
        r.set(X(bx), X(by), X(bx + bw), X(by + 12f));
        p.setColor(track());
        c.drawRoundRect(r, X(6f), X(6f), p);
        if (soc > 0) {
            r.set(X(bx), X(by), X(bx + bw * Math.min(100, soc) / 100f), X(by + 12f));
            p.setColor(chg ? HIGHLIGHT : soc <= 10 ? 0xFFE5484D : soc <= 20 ? 0xFFF08A24 : 0xFF2BBB46);
            c.drawRoundRect(r, X(6f), X(6f), p);
        }
        int[] lim = {s.targetSlow, s.targetQuick};
        String[] name = {"AC", "DC"};
        for (int i = 0; i < 2; i++) {
            if (lim[i] <= 0 || lim[i] > 100) continue;
            float tx = bx + bw * lim[i] / 100f;
            p.setColor(normal());
            c.drawRect(X(tx - 1.5f), X(by - 6f), X(tx + 1.5f), X(by + 18f), p);
            boolean same = lim[0] == lim[1];
            if (same && i == 1) continue;
            String t = same ? "AC/DC" : name[i];
            Paint.Align al = tx > bx + bw - 40f ? Paint.Align.RIGHT : Paint.Align.CENTER;
            txt(c, t, al == Paint.Align.RIGHT ? Math.min(tx + 4f, bx + bw) : tx, by + 46f, 22f, dim(), Fonts.SEMIBOLD, al);
        }

        String nd = nextDeparture();
        String[][] tiles = new String[3][];
        int n = 0;
        if (chg && s.remMin > 0) tiles[n++] = new String[]{"Charging Time", (s.remMin / 60) + " h " + (s.remMin % 60) + " m", chgTo()};
        tiles[n++] = new String[]{"Max. % Charge", dev.ccnc.common.Lang.part("AC") + " " + (s.targetSlow < 0 ? "--" : s.targetSlow + "%"), dev.ccnc.common.Lang.part("DC") + " " + (s.targetQuick < 0 ? "--" : s.targetQuick + "%")};
        String[] dep = s.depart == null ? new String[]{"--", ""} : nd == null ? new String[]{"None", ""} : nd.split(" ", 2);
        tiles[n++] = new String[]{"Next Departure", dep.length > 1 ? dep[1] : dep[0], dep.length > 1 ? dep[0] : ""};
        if (n < 3) {
            boolean set = s.offPeakKnown() && s.offMode() != 0;
            tiles[n++] = new String[]{"Off-peak Hours", s.offPeak == null ? "--" : set ? time(s.offStartH(), s.offStartM()) : "Not set",
                    set ? dev.ccnc.common.Lang.f(s.offOnly() ? "to {} (only)" : "to {}", time(s.offEndH(), s.offEndM())) : ""};
        }
        float tw = (rw - 2 * 24f) / 3f, ty = ry + rh + 24f, th = 500f - ty;
        for (int i = 0; i < 3; i++) {
            float tx = rx + i * (tw + 24f);
            card(c, tx, ty, tw, th);
            txt(c, tiles[i][0], tx + 28f, ty + 48f, 26f, tw - 56f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            txt(c, tiles[i][1], tx + 28f, ty + 112f, 44f, tw - 56f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
            if (!tiles[i][2].isEmpty()) txt(c, tiles[i][2], tx + 28f, ty + 158f, 28f, tw - 56f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        }
    }

    /** "to 90%": the limit of the charger in use, or "" when unknown. */
    private String chgTo() { int t = s.fast > 0 ? s.targetQuick : s.targetSlow; return t > 0 ? dev.ccnc.common.Lang.f("to {}%", t) : ""; }


    private String time(int h, int m) { return time(getContext(), h, m); }

    static String time(Context c, int h, int m) {
        if (android.text.format.DateFormat.is24HourFormat(c)) return String.format(Locale.US, "%02d:%02d", h, m);
        return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m, h < 12 ? "AM" : "PM");
    }

    /** In the order of the car's day bits. */
    static final String[] DAY = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};

    /** The day bit (0 = Monday) of a date. */
    private static int day(java.util.Calendar c) { return (c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7; }

    private String days(int bits) {
        if (bits == 0x7F) return "Every day";
        if (bits == 0x1F) return "Weekdays";
        if (bits == 0x60) return "Weekends";
        if (bits == 0) return "Once";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 7; i++) if ((bits & 1 << i) != 0) b.append(b.length() > 0 ? " " : "").append(dev.ccnc.common.Lang.part(DAY[i]));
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
                int dow = day(t);
                if (t.before(now) || bits != 0 && (bits & 1 << dow) == 0) continue;
                if (best == null || t.before(best)) best = t;
                break;
            }
        }
        if (best == null) return null;
        return dev.ccnc.common.Lang.part(DAY[day(best)]) + " " + time(best.get(java.util.Calendar.HOUR_OF_DAY), best.get(java.util.Calendar.MINUTE));
    }

    private String offPeakText() {
        if (s.offPeak == null) return "--";
        if (!s.offPeakKnown() || s.offMode() == 0) return "Not set";
        return time(s.offStartH(), s.offStartM()) + " \u2013 " + time(s.offEndH(), s.offEndM());
    }

    private String limits() {
        String a = s.targetSlow < 0 ? "--" : s.targetSlow + "%", d = s.targetQuick < 0 ? "--" : s.targetQuick + "%";
        return dev.ccnc.common.Lang.part("AC") + " " + a + "  \u00b7  " + dev.ccnc.common.Lang.part("DC") + " " + d;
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
            String b = dev.ccnc.common.Lang.f("Battery Care  {} kWh", kwh(s.whBatt));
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
            String kwNow = kw(now[i], i == 0 || i == 3);
            txt(c, TITLE[i], x + 56f, cy + 53f, 30f, cw - 56f - 28f - width(kwNow, 26f, Fonts.REGULAR) - 12f, ink(DOT[i]), Fonts.SEMIBOLD, Paint.Align.LEFT);
            txt(c, kwNow, x + cw - 28f, cy + 53f, 26f, dim(), Fonts.REGULAR, Paint.Align.RIGHT);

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

    /** q056 slider rows: 1080 x 40 bar (track #19242e, target #364350, current = highlight), title, and current %. */
    private void charging(Canvas c) {
        int soc = s.soc; // already in % (EvData.half)
        String[] title = {"AC Charger", "DC Charger"};
        int[] target = {s.targetSlow, s.targetQuick};
        for (int i = 0; i < 2; i++) {
            float x = 90f, y = 40f + i * 250f;
            txt(c, title[i], x, y + 32f, 32f, normal(), Fonts.REGULAR, Paint.Align.LEFT);
            float by = y + 70f;
            r.set(X(x), X(by), X(x + 860f), X(by + 40f));
            p.setColor(Palette.or(Palette.SLIDER_TRACK, track()));
            c.drawRoundRect(r, X(20f), X(20f), p);
            if (target[i] >= 0) {
                r.set(X(x), X(by), X(x + 860f * target[i] / 100f), X(by + 40f));
                p.setColor(Palette.SLIDER_TRACK != 0 ? Palette.alpha(Palette.on(Palette.SLIDER_TRACK), 0x26) : range());
                c.drawRoundRect(r, X(20f), X(20f), p);
            }
            if (soc >= 0) {
                float cw = 860f * soc / 100f;
                r.set(X(x), X(by), X(x + cw), X(by + 40f));
                p.setColor(Palette.or(Palette.SLIDER, HIGHLIGHT));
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
                boolean onFill = lx + tw <= cw - 10f;
                int tc = onFill ? (Palette.SLIDER != 0 ? Palette.on(Palette.SLIDER) : NORMAL)
                        : Palette.SLIDER_TRACK != 0 ? Palette.on(Palette.SLIDER_TRACK) : Palette.LIGHT ? Palette.TEXT : NORMAL;
                txt(c, t, x + lx, by + 30f, 28f, tc, Fonts.REGULAR, Paint.Align.LEFT);
            } else {
                txt(c, "--%", x + 10f, by + 30f, 28f, Palette.SLIDER_TRACK != 0 ? Palette.on(Palette.SLIDER_TRACK) : normal(), Fonts.REGULAR, Paint.Align.LEFT);
            }
            // Handle at the target: circle with the target value.
            if (target[i] >= 0) {
                float hx = x + 860f * target[i] / 100f - 47f;
                int knob = Palette.or(Palette.SLIDER_KNOB, Palette.LIGHT ? Palette.TEXT : 0xFFDFEDFE); // light themes: dark handle, light value
                p.setColor(knob);
                c.drawCircle(X(hx + 47f), X(by + 20f), X(47f), p);
                txt(c, target[i] + "%", hx + 47f, by + 31f, 28f, 86f, Palette.on(knob), Fonts.SEMIBOLD, Paint.Align.CENTER);
            }
        }
        schedule(c, 1080f, 30f, 1830f - 1080f);
    }

    /** Scheduled Charging and Climate (stock EV3 Charge Management): both departures, their climate and off-peak hours; a tap edits one (ScheduleEditor). */
    private void schedule(Canvas c, float x, float y, float w) {
        card(c, x - 30f, y, w + 60f, 462f);
        txt(c, "Scheduled Charging and Climate", x, y + 54f, 30f, ink(HIGHLIGHT), Fonts.SEMIBOLD, Paint.Align.LEFT);
        String[][] rows = new String[4][];
        boolean known = s.depart != null && s.depart.length == 28;
        for (int i = 0; i < 2; i++) rows[i] = new String[]{dev.ccnc.common.Lang.f("Departure {}", i + 1), !known ? "--" : !s.departSet(i) ? "Off"
                : time(s.departHour(i), s.departMin(i)) + "  " + dev.ccnc.common.Lang.part(days(s.departDays(i))), ""};
        rows[2] = new String[]{"Scheduled Climate", !known ? "--" : !s.climateOn() ? "Off" : (s.climateF()
                ? (int) s.climateTemp() + "\u00b0F" : String.format(Locale.US, "%.1f\u00b0C", s.climateTemp())) + (s.climateDefrost() ? " + " + dev.ccnc.common.Lang.part("Defog") : ""), ""};
        String op = offPeakText();
        rows[3] = new String[]{"Off-peak Hours", s.offPeak == null ? "--" : op,
                !s.offPeakKnown() || s.offMode() == EvData.OFF_NONE ? "" : s.offOnly() ? "Only charge off-peak" : "Prioritize off-peak"};
        float ox = ox();
        for (int i = 0; i < 4; i++) {
            float ry = y + 80f + i * 92f;
            boolean can = i < 3 ? known : s.offPeakKnown();
            if (can) schedBox[i].set(X(ox + x - 30f), X(oy + ry), X(ox + x + w + 30f), X(oy + ry + 92f)); else schedBox[i].setEmpty();
            if (can && schedPressed == i) {
                r.set(X(x - 16f), X(ry + 4f), X(x + w + 16f), X(ry + 88f));
                p.setColor(Palette.PRESS);
                c.drawRoundRect(r, X(14f), X(14f), p);
            }
            boolean two = !rows[i][2].isEmpty();
            float right = can ? x + w - 34f : x + w, room = right - x - width(rows[i][0], 30f, Fonts.REGULAR) - 24f;
            txt(c, rows[i][0], x, ry + 56f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            txt(c, rows[i][1], right, ry + (two ? 42f : 56f), 31f, room, normal(), Fonts.SEMIBOLD, Paint.Align.RIGHT);
            if (two) txt(c, rows[i][2], right, ry + 76f, 25f, room, dim(), Fonts.REGULAR, Paint.Align.RIGHT);
            if (can) {   // chevron: this row opens an editor
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(X(3.5f));
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(dim());
                float cx = x + w - 4f, cy = ry + 46f;
                c.drawLine(X(cx - 9f), X(cy - 10f), X(cx), X(cy), p);
                c.drawLine(X(cx), X(cy), X(cx - 9f), X(cy + 10f), p);
                p.setStyle(Paint.Style.FILL);
                p.setStrokeCap(Paint.Cap.BUTT);
            }
            if (i < 3) line(c, x, ry + 91f, w);
        }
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

    /** Charging Now ring animation: one comet run (RUN of the cycle), then a ripple at the tip. */
    private static final long CYCLE = 3000;
    private static final float RUN = 0.72f;
    /** Soft lead in front of the comet's brightest point, as a share of its length (no hard leading edge). */
    private static final float LEAD = 0.2f;
    /** Round ends below a full ring: they sit inside the angle (see arc), so the gap to 12 o'clock stays true. */
    private static final float ROUND_MAX = 360f;
    private final android.graphics.Matrix cometM = new android.graphics.Matrix();
    private android.graphics.SweepGradient comet;
    private float cometLen = -1f, cometK = -1f;
    /** One redraw chain for the ring animation (a data invalidate in between doesn't start a second one). */
    private final android.graphics.Rect ringDirty = new android.graphics.Rect();
    private final Runnable ringTick = new Runnable() { @Override public void run() { invalidate(ringDirty); } };
    /** Home's charging sweep: one pending redraw at a time, like ringTick. */
    private final Runnable homeTick = new Runnable() { @Override public void run() { invalidate(); } };
    /** Charging Now's right-hand texts, rebuilt only when the snapshot or the minute changes (not every frame). */
    private Object liveKey;
    private long liveMinute = -1;
    private String readyText;
    private String[][] liveTiles;
    private int liveTileCount;

    /** Degrees a round cap of a {@code w} wide stroke reaches past its end on a circle of radius {@code R}. */
    private static float capDeg(float w, float R) { return (float) Math.toDegrees(w / 2f / R); }

    /**
     * An arc whose ends sit exactly at {@code from} and {@code from + sweep}: round caps are drawn inside the angle
     * (pulled in by their own reach), so the fill's tip and its glow's tip line up at the level. Too short for that:
     * a dot.
     */
    private void arc(Canvas c, float cx, float cy, float R, float w, float from, float sweep, int color) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(w));
        p.setColor(color);
        r.set(X(cx - R), X(cy - R), X(cx + R), X(cy + R));
        if (sweep >= ROUND_MAX) { c.drawArc(r, from, sweep, false, p); return; }
        float cap = capDeg(w, R);
        if (sweep > 2f * cap) {
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawArc(r, from + cap, sweep - 2f * cap, false, p);
            p.setStrokeCap(Paint.Cap.BUTT);
        } else {
            double a = Math.toRadians(from + sweep / 2f);
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(X(cx + (float) Math.cos(a) * R), X(cy + (float) Math.sin(a) * R), X(w / 2f), p);
            p.setStyle(Paint.Style.STROKE);
        }
    }

    /** Comet shader: clear at angle 0, brightest at {@code len} degrees, clear again LEAD further; rotated into place per frame. */
    private android.graphics.SweepGradient comet(float cx, float cy, float len) {
        if (comet == null || len != cometLen || k != cometK) {
            float f = len / 360f;
            comet = new android.graphics.SweepGradient(X(cx), X(cy), new int[]{0x00FFFFFF, 0x22FFFFFF, 0x99FFFFFF, 0x00FFFFFF, 0x00FFFFFF},
                    new float[]{0f, f * 0.55f, f, f * (1f + LEAD), 1f});
            cometLen = len;
            cometK = k;
        }
        return comet;
    }

    /** Lightning bolt in a w x h box at (x, y), into {@link #bolt}. */
    private void boltPath(float x, float y, float w, float h) {
        float[] pt = {0.62f, 0f, 0.06f, 0.58f, 0.46f, 0.58f, 0.36f, 1f, 0.94f, 0.40f, 0.54f, 0.40f};
        bolt.reset();
        for (int i = 0; i < pt.length; i += 2) {
            float px = X(x + w * pt[i]), py = X(y + h * pt[i + 1]);
            if (i == 0) bolt.moveTo(px, py); else bolt.lineTo(px, py);
        }
        bolt.close();
    }

    /** One stat tile on Charging Now: {label, value, unit}. */
    private void tile(Canvas c, float x, float y, float w, float h, String[] t) {
        card(c, x, y, w, h);
        txt(c, t[0], x + 30f, y + 54f, 28f, w - 60f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        txt(c, t[1], x + 30f, y + 140f, 64f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, t[2], x + 40f + width(t[1], 64f, Fonts.SEMIBOLD), y + 140f, 32f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
    }

    /**
     * Charging Now on AC (DC: {@link #dc}): a ring with the battery level and a mark at the charge
     * limit, and range in it; time to the limit with the clock time it gets there; tiles for power, energy and range added, then range at the limit and the
     * limit itself to fill in. Tiles the car gives nothing for are left out.
     */
    private void live(Canvas c, EvData.Snapshot s) {
        int soc = s.soc, lim = s.targetSlow;
        if (lim <= 0 || lim > 100) lim = -1;
        String u = s.km() ? "km" : "mi";

        // Ring.
        float cx = 500f, cy = 268f, R = 204f, sw = 30f;
        r.set(X(cx - R), X(cy - R), X(cx + R), X(cy + R));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(X(sw));
        p.setColor(track());
        c.drawOval(r, p);
        float sweep = soc > 0 ? 360f * Math.min(100, soc) / 100f : 0f;
        float cyc = (SystemClock.uptimeMillis() % CYCLE) / (float) CYCLE;   // 0..1 over one comet run and the ripple after it
        // Still to come: the track up to the charge limit (ends under the limit tick) in a faint, slowly breathing tint.
        if (lim > 0) {
            float breathe = 0.5f + 0.5f * (float) Math.sin(cyc * 2 * Math.PI);
            int ta = (int) ((Palette.LIGHT ? 0x30 : 0x38) + breathe * 0x20);
            arc(c, cx, cy, R, sw, -90f, 3.6f * lim, Palette.alpha(HIGHLIGHT, ta));
        }
        if (sweep > 0) {
            float tip = -90f + sweep;
            arc(c, cx, cy, R, sw, -90f, sweep, HIGHLIGHT);

            // Comet: a light tail running from the start up to the tip, eased, fading into the tip.
            float run = Math.min(1f, cyc / RUN);
            if (cyc < RUN && sweep > 12f) {
                float e = run * run * (3f - 2f * run);             // smoothstep
                float len = Math.min(70f, sweep * 0.55f);
                float inset = sweep < ROUND_MAX ? capDeg(sw, R) : 0f;   // square comet ends stay off the round caps
                // The head stops where its soft lead fades out just before the tip's cap: no straight cut there.
                float head = -90f + e * Math.max(0f, sweep - inset - len * LEAD);
                float a0 = Math.max(-90f + inset, head - len), a1 = Math.min(head + len * LEAD, tip - inset);
                if (a1 > a0) {
                    float fade = Math.min(1f, run * 8f) * Math.min(1f, (1f - run) * 4f);
                    // While the tail is still cut at the start cap, keep it faint: no lit straight edge at 12 o'clock.
                    fade *= Math.max(0f, Math.min(1f, (head - len - a0) / (len * 0.45f) + 1f));
                    p.setShader(comet(cx, cy, len));
                    cometM.setRotate(head - len, X(cx), X(cy));
                    comet.setLocalMatrix(cometM);
                    p.setStrokeWidth(X(sw));
                    p.setColor(0xFFFFFFFF);
                    p.setAlpha((int) (255 * fade));
                    c.drawArc(r, a0, a1 - a0, false, p);
                    p.setShader(null);
                    p.setAlpha(255);
                }
            } else if (cyc >= RUN) {
                // Ripple out of the tip when the comet arrives.
                float q = (cyc - RUN) / (1f - RUN);
                // Centred on the round end's centre (pulled in by its reach), so the flash fills the cap exactly.
                float cap = capDeg(sw, R);
                double ta = Math.toRadians(sweep >= ROUND_MAX ? tip : sweep <= 2f * cap ? -90f + sweep / 2f : tip - cap);
                float tx = cx + (float) Math.cos(ta) * R, ty = cy + (float) Math.sin(ta) * R;
                p.setStrokeWidth(X(3f));
                p.setColor(Palette.alpha(HIGHLIGHT, (int) (0xB0 * (1f - q) * (1f - q))));
                c.drawCircle(X(tx), X(ty), X(sw / 2f + 6f + 22f * q), p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(Palette.alpha(0xFFFFFF, (int) (0x70 * (1f - q) * (1f - q))));
                c.drawCircle(X(tx), X(ty), X(sw / 2f), p);
                p.setStyle(Paint.Style.STROKE);
            }
            // Only the ring moves: redraw just its box.
            float ox = ox(), m = sw / 2f + 32f;   // ripple's widest ring, with a margin
            ringDirty.set((int) X(ox + cx - R - m), (int) X(oy + cy - R - m), (int) Math.ceil(X(ox + cx + R + m)), (int) Math.ceil(X(oy + cy + R + m)));
            removeCallbacks(ringTick);
            postDelayed(ringTick, 40);
        }
        // Charge limit: a tick across the ring and its value outside.
        if (lim > 0) {
            double ang = Math.toRadians(-90f + 3.6f * lim);
            float ca = (float) Math.cos(ang), sa = (float) Math.sin(ang);
            p.setStrokeWidth(X(6f));
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setColor(normal());
            c.drawLine(X(cx + ca * (R - 26f)), X(cy + sa * (R - 26f)), X(cx + ca * (R + 26f)), X(cy + sa * (R + 26f)), p);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStyle(Paint.Style.FILL);
            // Clear of the tick: further out where the label lies across the ring's radius (sides) than along it (top).
            String lt = lim + "%";
            float lr = R + 46f + width(lt, 28f, Fonts.SEMIBOLD) / 2f * Math.abs(ca), lx = cx + ca * lr, ly = cy + sa * (R + 50f) + 10f;
            txt(c, lt, lx, ly, 28f, normal(), Fonts.SEMIBOLD, Paint.Align.CENTER);
        }
        p.setStyle(Paint.Style.FILL);

        // In the ring: AC/DC, level, range.
        String type = "AC Charging";
        float tw = 24f + width(type, 30f, Fonts.SEMIBOLD), tx = cx - tw / 2f;
        boltPath(tx, cy - 122f, 18f, 30f);
        p.setColor(ink(HIGHLIGHT));
        c.drawPath(bolt, p);
        txt(c, type, tx + 24f, cy - 96f, 30f, ink(HIGHLIGHT), Fonts.SEMIBOLD, Paint.Align.LEFT);
        String lv = soc < 0 ? "--" : String.valueOf(soc);
        float nw = width(lv, 150f, Fonts.SEMIBOLD), pw = width("%", 64f, Fonts.REGULAR), nx = cx - (nw + 6f + pw) / 2f;
        txt(c, lv, nx, cy + 52f, 150f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        txt(c, "%", nx + nw + 6f, cy + 52f, 64f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        if (s.dte >= 0) txt(c, s.dte + " " + u, cx, cy + 112f, 34f, dim(), Fonts.REGULAR, Paint.Align.CENTER);

        // Time to the limit.
        float L = 930f, W = 1857f - L;
        if (s.remMin > 0) {
            txt(c, lim > 0 ? dev.ccnc.common.Lang.f("Time to {}%", lim) : "Time Left", L, 100f, 30f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            int h = s.remMin / 60, m = s.remMin % 60;
            float x = L;
            if (h > 0) {
                txt(c, String.valueOf(h), x, 220f, 124f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
                x += width(String.valueOf(h), 124f, Fonts.SEMIBOLD) + 10f;
                txt(c, "h", x, 220f, 56f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
                x += width("h", 56f, Fonts.REGULAR) + 30f;
            }
            txt(c, String.valueOf(m), x, 220f, 124f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
            x += width(String.valueOf(m), 124f, Fonts.SEMIBOLD) + 10f;
            txt(c, "m", x, 220f, 56f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
            liveTexts(s, lim, u);
            txt(c, readyText, L, 280f, 32f, dim(), Fonts.REGULAR, Paint.Align.LEFT);
        } else {
            txt(c, "Charging", L, 200f, 96f, normal(), Fonts.SEMIBOLD, Paint.Align.LEFT);
        }

        liveTexts(s, lim, u);
        String[][] tiles = liveTiles;
        int n = liveTileCount;
        float gap = 24f, ty = 318f, th = 182f, cw = n > 0 ? (W - (n - 1) * gap) / Math.max(n, 2) : 0f;
        for (int i = 0; i < n; i++) tile(c, L + i * (cw + gap), ty, cw, th, tiles[i]);
    }

    /** Builds the "Ready at" line and the tiles (what the car gives, at most three) once per snapshot and minute. */
    private void liveTexts(EvData.Snapshot s, int lim, String u) {
        long minute = System.currentTimeMillis() / 60000L;
        if (s == liveKey && minute == liveMinute) return;
        liveKey = s;
        liveMinute = minute;
        java.util.Calendar now = java.util.Calendar.getInstance(), done = (java.util.Calendar) now.clone();
        done.add(java.util.Calendar.MINUTE, Math.max(0, s.remMin));
        String day = done.get(java.util.Calendar.DAY_OF_YEAR) != now.get(java.util.Calendar.DAY_OF_YEAR)
                ? dev.ccnc.common.Lang.part(DAY[day(done)]) + " " : "";
        readyText = dev.ccnc.common.Lang.f("Ready at {}", day + time(done.get(java.util.Calendar.HOUR_OF_DAY), done.get(java.util.Calendar.MINUTE)));
        String[][] tiles = new String[3][];
        int n = 0;
        if (!Float.isNaN(s.chargeKw))
            tiles[n++] = new String[]{"Power", String.format(Locale.US, s.chargeKw < 10f ? "%.1f" : "%.0f", s.chargeKw), "kW"};
        if (s.addedWh > 0)
            tiles[n++] = new String[]{"Energy Added", String.format(Locale.US, "%.1f", s.addedWh / 1000f), "kWh"};
        if (s.addedDist > 0) tiles[n++] = new String[]{"Range Added", String.valueOf(s.addedDist), u};
        int atLim = s.dteSlow;
        if (n < 3 && atLim > 0 && lim > 0) tiles[n++] = new String[]{dev.ccnc.common.Lang.f("Range at {}%", lim), String.valueOf(atLim), u};
        liveTiles = tiles;
        liveTileCount = n;
    }

    @Override protected void onDetachedFromWindow() { removeCallbacks(ringTick); removeCallbacks(homeTick); super.onDetachedFromWindow(); }

    private void tabs(Canvas c) {
        // HButton 126 x 66, spacing 74, row centred in the 96 px bottom bar.
        int[] o = order();
        int n = o.length;
        float rowW = n * 126f + (n - 1) * 74f, x0 = (1920f - rowW) / 2f;
        float y = getHeight() / k - 96f + 15f;
        for (int i = 0; i < n; i++) {
            float x = x0 + i * 200f;
            boolean sel = tab == o[i];
            // No pill: selected = bright icon + short accent underline (follows the ccNC theme), others dimmed.
            p.setAlpha(sel || pressed == i ? 255 : 150);
            if (o[i] == LIVE) {
                // Charging Now: a lightning bolt in the icon colour (the art has no such tab icon).
                int a = sel || pressed == i ? 255 : Palette.LIGHT ? 150 : 110;
                boltPath(x + 63f - 15f, y + 33f - 24f, 30f, 48f);
                p.setColor(Palette.alpha(Palette.LIGHT ? Palette.TEXT : NORMAL, a));
                c.drawPath(bolt, p);
            } else {
                icon(c, "ev_ic_tabbar_" + TABS[o[i]] + "_" + (sel ? "s" : pressed == i ? "p" : "n"), x + 3f, y, 120f, 66f); // art is 120 x 66
            }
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
