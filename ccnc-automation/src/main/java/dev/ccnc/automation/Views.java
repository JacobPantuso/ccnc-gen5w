package dev.ccnc.automation;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.ccnc.common.Art;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Lang;
import dev.ccnc.common.Palette;
import dev.ccnc.common.menu.Look;

/**
 * The pieces the screens are made of, painted with the theme's colours and font read at draw time (so a theme change
 * applies at once): a panel (the theme's card), a row (icon, label, value, chevron or switch) and a stepper.
 * Sizes are screen pixels for the 1920 x 720 display, as the other ccNC apps draw.
 */
final class Views {
    private Views() {}

    static final int ROW_H = 92;

    // ---- icons ----

    /** CarPlay and Android Auto: the unit's own logos (as ccNC Home shows them), or ccNC's icon where it has none. */
    private static final String[][] LOGOS = {
            {"carplay", "com.daudio.app.dipo", "pro_ic_cp", "carplay"},
            {"aa", "com.google.android.projection.sink", "pro_ic_aa", "pp"},
    };
    private static final java.util.HashMap<String, Bitmap> logos = new java.util.HashMap<String, Bitmap>();

    /** A logo in its own colours (not inked), or null for an ordinary icon. */
    static synchronized Bitmap logo(Context c, String name) {
        for (String[] l : LOGOS) {
            if (!l[0].equals(name)) continue;
            if (logos.containsKey(name)) return logos.get(name);
            Bitmap out = null;
            try {
                android.content.res.Resources res = c.createPackageContext(l[1], 0).getResources();
                int id = res.getIdentifier(l[2], "drawable", l[1]);
                android.graphics.drawable.Drawable d = id == 0 ? null : res.getDrawable(id);
                if (d != null) {
                    // fitted into a square, keeping its shape
                    int iw = Math.max(1, d.getIntrinsicWidth()), ih = Math.max(1, d.getIntrinsicHeight());
                    float k = 128f / Math.max(iw, ih);
                    int w = Math.round(iw * k), hh = Math.round(ih * k);
                    out = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
                    d.setBounds((128 - w) / 2, (128 - hh) / 2, (128 - w) / 2 + w, (128 - hh) / 2 + hh);
                    d.draw(new Canvas(out));
                }
            } catch (Throwable t) { /* not on this unit: ccNC's icon */ }
            logos.put(name, out);
            return out;
        }
        return null;
    }

    /**
     * Draws the icon {@code name} into {@code r}: a logo as it is, otherwise ccNC's icon in the theme's ink, or in
     * {@code tint} when it isn't 0.
     */
    static void drawIcon(Context c, Canvas cv, String name, RectF r, Paint bmp, int tint) {
        if (name == null) return;
        if (name.equals("light")) { bulb(cv, r, tint != 0 ? tint : Look.fg()); return; }
        if (tint == 0 && name.equals("set_cluster_hud")) tint = Look.fg();   // its own colour is Setup's purple
        Bitmap b = logo(c, name);
        if (b != null) { bmp.setColorFilter(null); cv.drawBitmap(b, null, r, bmp); return; }
        for (String[] l : LOGOS) if (l[0].equals(name)) name = l[3];
        b = Art.icon(c, name);
        if (b == null) return;
        if (tint != 0) {
            bmp.setColorFilter(new android.graphics.PorterDuffColorFilter(tint, android.graphics.PorterDuff.Mode.SRC_IN));
            cv.drawBitmap(b, null, r, bmp);
            bmp.setColorFilter(null);
        } else cv.drawBitmap(Art.ink(b), null, r, bmp);
    }

    /** A light bulb in the icons' line style (ccNC's artwork has none). */
    private static void bulb(Canvas cv, RectF r, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(r.width() * 0.032f);
        p.setColor(color);
        float u = r.width() / 100, x = r.centerX(), y = r.centerY() - 8 * u, k = 21 * u;
        cv.drawArc(new RectF(x - k, y - k, x + k, y + k), 125, 290, false, p);
        float dx = k * 0.574f, dy = k * 0.819f;   // the arc's ends
        cv.drawLine(x - dx, y + dy, x - 9 * u, y + 25 * u, p);
        cv.drawLine(x + dx, y + dy, x + 9 * u, y + 25 * u, p);
        cv.drawLine(x - 9 * u, y + 25 * u, x + 9 * u, y + 25 * u, p);
        cv.drawLine(x - 6 * u, y + 32 * u, x + 6 * u, y + 32 * u, p);
    }

    /** The theme's card: translucent fill, hairline border, rounded. */
    static GradientDrawable panel() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Palette.CARD);
        g.setCornerRadius(28);
        g.setStroke(2, Palette.BORDER);
        return g;
    }

    static TextView text(Context c, String s, float px, int color, int font) {
        TextView t = new TextView(c);
        t.setText(Lang.part(s));
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setTypeface(Fonts.get(c, font));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** A column heading inside a panel ("When", "Do"). */
    static TextView heading(Context c, String s) {
        TextView t = text(c, s, 26, Look.head(), Fonts.SEMIBOLD);
        t.setPadding(36, 26, 36, 10);
        return t;
    }

    /** One tappable row: optional icon, a label, an optional value on the right, then a chevron or a switch. */
    static final class Row extends View {
        String icon, label, value;
        /** null: a chevron (opens something); true / false: a switch. */
        Boolean toggle;
        boolean warn, divider = true, chevron = true;
        /** Nesting level inside If blocks: shifts the row's content right. */
        int indent;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();

        Row(Context c, String icon, String label, String value) {
            super(c);
            this.icon = icon; this.label = label; this.value = value;
            setClickable(true);
            setSoundEffectsEnabled(false);
        }

        void set(String label, String value) { this.label = label; this.value = value; invalidate(); }

        @Override public boolean onTouchEvent(MotionEvent e) { boolean h = super.onTouchEvent(e); invalidate(); return h; }

        @Override public boolean performClick() { Chrome.beep(getContext()); return super.performClick(); }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), x = 36 + Math.min(indent, 3) * 56;
            if (isPressed()) { p.setStyle(Paint.Style.FILL); p.setColor(Look.press()); c.drawRect(0, 0, w, h, p); }
            if (icon != null) {
                r.set(x - 8, h / 2 - 34, x + 60, h / 2 + 34);
                drawIcon(getContext(), c, icon, r, bmp, 0);
                x += 84;
            }
            float right = w - 36;
            if (toggle != null) {
                drawSwitch(c, p, right - 92, h / 2 - 24, toggle);
                right -= 120;
            } else if (chevron) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(Look.sub());
                c.drawLine(right - 14, h / 2 - 14, right, h / 2, p);
                c.drawLine(right, h / 2, right - 14, h / 2 + 14, p);
                right -= 40;
            }
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(30);
            float vw = 0;
            if (value != null && !value.isEmpty()) {
                p.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
                p.setColor(Look.sub());
                String v = fit(p, Lang.part(value), (right - x) * 0.55f);
                vw = p.measureText(v);
                c.drawText(v, right - vw, h / 2 + 11, p);
                vw += 28;
            }
            p.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
            p.setTextSize(32);
            p.setColor(warn ? 0xFFFF6B5E : Look.fg());
            c.drawText(fit(p, Lang.part(label), right - vw - x), x, h / 2 + 11, p);
            if (divider) { p.setColor(Look.line()); c.drawRect(36, h - 2, w - 36, h, p); }
        }
    }

    /** "Long text…" cut to {@code max} pixels. */
    static String fit(Paint p, String s, float max) {
        if (s == null) return "";
        if (p.measureText(s) <= max) return s;
        String e = "…";
        int n = s.length();
        while (n > 0 && p.measureText(s, 0, n) + p.measureText(e) > max) n--;
        return s.substring(0, n).trim() + e;
    }

    /** A switch 92 x 48 at (x, y): accent track when on, the off colour when not. */
    static void drawSwitch(Canvas c, Paint p, float x, float y, boolean on) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(on ? Palette.ACCENT : Palette.OFF);
        c.drawRoundRect(new RectF(x, y, x + 92, y + 48), 24, 24, p);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(on ? x + 68 : x + 24, y + 24, 19, p);
    }

    /** − value + with a press-and-hold repeat; {@code show} formats the value. */
    static final class Stepper extends LinearLayout {
        interface Show { String text(int v); }
        int value;
        private final int min, max, step;
        private final Show show;
        private final TextView label;

        Stepper(Context c, int min, int max, int step, int value, Show show) {
            super(c);
            this.min = min; this.max = max; this.step = step; this.show = show;
            this.value = Math.max(min, Math.min(max, value));
            setGravity(Gravity.CENTER);
            addView(button(c, false), new LayoutParams(96, 96));
            label = text(c, "", 48, Palette.TEXT, Fonts.NUMERIC_SEMIBOLD);
            label.setGravity(Gravity.CENTER);
            addView(label, new LayoutParams(300, -2));
            addView(button(c, true), new LayoutParams(96, 96));
            update();
        }

        private void update() { label.setText(show.text(value)); }

        private void move(boolean up) {
            int v = Math.max(min, Math.min(max, value + (up ? step : -step)));
            if (v != value) { value = v; update(); }
        }

        private View button(Context c, final boolean up) {
            return Views.button(c, up, new Runnable() { @Override public void run() { move(up); } });
        }
    }

    /** A round − or +: once on a press, again and again while held. */
    static View button(final Context c, boolean up, final Runnable move) {
        final Handler h = new Handler(Looper.getMainLooper());
        final TextView b = text(c, up ? "+" : "−", 48, Palette.TEXT, Fonts.REGULAR);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(dev.ccnc.common.Popup.softFill());
        b.setBackgroundDrawable(g);
        final Runnable repeat = new Runnable() { @Override public void run() { move.run(); h.postDelayed(this, 90); } };
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) { Chrome.beep(c); move.run(); h.postDelayed(repeat, 450); b.setAlpha(0.6f); }
                else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) { h.removeCallbacks(repeat); b.setAlpha(1f); }
                return true;
            }
        });
        return b;
    }

    /** A value with a bar to drag between − and +. {@code heat}: the bar runs from blue to red. */
    static final class Slider extends LinearLayout {
        int value;
        private final int min, max, step;
        private final Stepper.Show show;
        private final TextView label;
        private final Bar bar;

        Slider(Context c, int min, int max, int step, int value, boolean heat, Stepper.Show show) {
            super(c);
            this.min = min; this.max = max; this.step = step; this.show = show;
            this.value = Math.max(min, Math.min(max, value));
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            label = text(c, "", 64, Palette.TEXT, Fonts.NUMERIC_SEMIBOLD);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, 22, 0, 14);   // clear of the title or buttons above and the bar below
            addView(label, new LayoutParams(-1, -2));
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(button(c, false, new Runnable() { @Override public void run() { to(Slider.this.value - Slider.this.step); } }), new LayoutParams(96, 96));
            bar = new Bar(c, heat);
            LayoutParams lp = new LayoutParams(0, 120, 1);
            lp.leftMargin = lp.rightMargin = 14;
            row.addView(bar, lp);
            row.addView(button(c, true, new Runnable() { @Override public void run() { to(Slider.this.value + Slider.this.step); } }), new LayoutParams(96, 96));
            LayoutParams rp = new LayoutParams(-1, -2);
            rp.topMargin = 10;
            addView(row, rp);
            write();
        }

        /** A word ("Medium") isn't in the numbers' font. */
        private void write() {
            String s = Lang.part(show.text(value));
            label.setTypeface(Fonts.get(getContext(), !s.isEmpty() && Character.isLetter(s.charAt(0)) ? Fonts.SEMIBOLD : Fonts.NUMERIC_SEMIBOLD));
            label.setText(s);
        }

        private void to(int v) {
            v = Math.max(min, Math.min(max, v));
            if (v == value) return;
            value = v;
            write();
            bar.invalidate();
        }

        private final class Bar extends View {
            private static final float EDGE = 34, R = 26, T = 9;
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();
            private final boolean heat;
            private android.graphics.LinearGradient warm;

            Bar(Context c, boolean heat) { super(c); this.heat = heat; }

            @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
                warm = new android.graphics.LinearGradient(EDGE, 0, w - EDGE, 0, new int[]{0xFF3FA9F5, 0xFFB98BD0, 0xFFFF6B4A}, null, android.graphics.Shader.TileMode.CLAMP);
            }

            @Override public boolean onTouchEvent(MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) { getParent().requestDisallowInterceptTouchEvent(true); Chrome.beep(getContext()); }
                if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
                    float f = Math.max(0, Math.min(1, (e.getX() - EDGE) / (getWidth() - 2 * EDGE)));
                    to(f >= 1 ? max : min + Math.round(f * (max - min) / step) * step);
                }
                return true;
            }

            @Override protected void onDraw(Canvas c) {
                float w = getWidth() - 2 * EDGE, y = getHeight() / 2f, x = EDGE + w * (value - min) / (max - min);
                p.setShader(null);
                p.setColor(dev.ccnc.common.Popup.softFill());
                r.set(EDGE - T, y - T, EDGE + w + T, y + T);
                c.drawRoundRect(r, T, T, p);
                int n = (max - min) / step;
                if (n <= 8) {
                    p.setColor(Palette.alpha(Palette.TEXT, 0x66));
                    for (int i = 0; i <= n; i++) c.drawCircle(EDGE + w * i / n, y, 4, p);
                }
                p.setColor(heat ? 0xFFFFFFFF : dev.ccnc.common.Popup.mainColor());
                if (heat) p.setShader(warm);
                r.right = x;
                c.drawRoundRect(r, T, T, p);
                p.setShader(null);
                p.setColor(0x40000000);
                c.drawCircle(x, y + 2, R + 2, p);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(x, y, R, p);
            }
        }
    }

    /** One choice of a few, side by side; the chosen one is filled. */
    static final class Segments extends LinearLayout {
        int value;
        private final TextView[] t;

        Segments(Context c, String[] labels, int selected) {
            super(c);
            value = Math.max(0, Math.min(labels.length - 1, selected));
            setPadding(6, 6, 6, 6);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(42);
            g.setColor(dev.ccnc.common.Popup.softFill());
            setBackgroundDrawable(g);
            t = new TextView[labels.length];
            for (int i = 0; i < t.length; i++) {
                final int at = i;
                t[i] = text(c, labels[i], 28, Palette.TEXT, Fonts.SEMIBOLD);
                t[i].setGravity(Gravity.CENTER);
                t[i].setPadding(10, 0, 10, 0);
                t[i].setSoundEffectsEnabled(false);
                t[i].setOnClickListener(new OnClickListener() { @Override public void onClick(View v) {
                    Chrome.beep(getContext());
                    value = at;
                    paint();
                } });
                addView(t[i], new LayoutParams(0, 72, 1));
            }
            paint();
        }

        private void paint() {
            int main = dev.ccnc.common.Popup.mainColor();
            for (int i = 0; i < t.length; i++) {
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(36);
                g.setColor(i == value ? main : 0);
                t[i].setBackgroundDrawable(g);
                t[i].setPadding(10, 0, 10, 0);
                t[i].setTextColor(i == value ? Palette.on(main) : Palette.TEXT);
            }
        }
    }
}
