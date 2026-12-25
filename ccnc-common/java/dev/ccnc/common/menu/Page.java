package dev.ccnc.common.menu;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.ccnc.common.Palette;

/**
 * One right-hand list of a {@link MenuActivity} and its row builders, laid out like ccNC Setup's delegates:
 * check / radio rows (indicator 42 x 42 at x 63, text at x 142), item rows (text at x 44, sub text below, arrow at
 * right 50), section headings (84 high, 2 px bar at x 44), the slider row (-/+ buttons and a bar) and the sliding
 * switch (segments 278 x 78).
 *
 * The page is rebuilt every time it is shown or {@link MenuActivity#refresh()} is called, so build rows from your
 * current state each time; never keep row views between builds.
 */
public final class Page {
    public final String title;
    private final MenuActivity menu;
    private final Context c;
    private final LinearLayout list;
    private Bitmap guide;

    Page(MenuActivity menu, String title, LinearLayout list) {
        this.menu = menu; this.title = title; this.list = list; this.c = menu;
    }

    public Context context() { return c; }
    public MenuActivity menu() { return menu; }

    /** A picture for the guide area right of the list (ccNC guideImg, 452 x 508), e.g. an illustration of the setting. */
    public Page guide(Bitmap b) { guide = b; return this; }
    Bitmap guide() { return guide; }

    // ---- heading ---------------------------------------------------------------------------------------------------

    /** Section heading: 28 px in the heading colour, with a 2 px bar at x 44. */
    public Row heading(String t) {
        FrameLayout r = new FrameLayout(c);
        View bar = new View(c);
        bar.setBackgroundColor(Look.head());
        r.addView(bar, lp(2, 36, 44, 24));
        TextView tv = Look.text(c, t, Look.SUB_PX, Look.head(), false, 32, 2);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Look.LIST_W - 92, -2, Gravity.CENTER_VERTICAL);
        tl.leftMargin = 62;
        r.addView(tv, tl);
        r.setMinimumHeight(84);
        add(r, -2);
        return new Row(r, null, null);
    }

    // ---- check / radio --------------------------------------------------------------------------------------------

    public Row toggle(String t, Fn.Bool get, Fn.SetBool set) { return toggle(t, null, get, set); }

    /** Check box row. A tap writes !get(), then shows what get() reads back (so a refused change shows as refused). */
    public Row toggle(String t, String sub, final Fn.Bool get, final Fn.SetBool set) {
        final FrameLayout[] holder = new FrameLayout[1];
        Row row = indicatorRow(t, sub, false, holder);
        final FrameLayout r = holder[0];
        r.setSelected(safe(get));
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean want = !safe(get);
                try { set.set(want); } catch (Throwable ignored) { }
                r.setSelected(safe(get));
            }
        });
        return row;
    }

    public void radios(String[] labels, Fn.Int get, Fn.SetInt set) { radios(labels, null, get, set); }

    /** One radio row per label, with an optional caption under each ({@code subs} may be null or hold nulls). */
    public void radios(String[] labels, String[] subs, final Fn.Int get, final Fn.SetInt set) {
        int cur = safe(get);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            FrameLayout[] holder = new FrameLayout[1];
            indicatorRow(labels[i], subs != null && i < subs.length ? subs[i] : null, true, holder);
            holder[0].setSelected(i == cur);
            holder[0].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { set.set(idx); } catch (Throwable ignored) { }
                    menu.refresh();
                }
            });
        }
    }

    private Row indicatorRow(String t, String sub, boolean radio, FrameLayout[] out) {
        boolean hasSub = sub != null && sub.length() > 0;
        FrameLayout r = shell();
        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(hasSub ? Gravity.TOP : Gravity.CENTER_VERTICAL);
        content.setDuplicateParentStateEnabled(true);
        content.setPadding(63, hasSub ? 43 : 18, 30, hasSub ? 33 : 18);
        content.setMinimumHeight(Look.ROW_H);
        content.addView(new Look.Indicator(c, radio), new LinearLayout.LayoutParams(42, 42));
        LinearLayout col = column();
        TextView tv = Look.text(c, t, Look.TITLE_PX, Look.fg(), true, 40, 3);
        col.addView(tv);
        TextView sv = null;
        if (hasSub) { sv = Look.text(c, sub, Look.SUB_PX, Look.sub(), false, 32, 5); col.addView(sv, top(10)); }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1f);
        cl.leftMargin = 37;
        content.addView(col, cl);
        r.addView(content, new FrameLayout.LayoutParams(-1, -2));
        line(r);
        add(r, -2);
        out[0] = r;
        return new Row(r, tv, sv);
    }

    // ---- item rows -------------------------------------------------------------------------------------------------

    /** Title with its current value under it; an arrow and a tap action when click != null. value may be null. */
    public Row value(String t, Fn.Str value, Fn.Act click) { return item(t, value, click, click != null); }

    /** Drills into a sub-page in place of this list; the top bar shows "Tab > Sub-page" and Back returns. */
    public Row drill(final String t, Fn.Str value, final Fn.Build sub) {
        return item(t, value, new Fn.Act() { @Override public void run(MenuActivity m) { m.push(t, sub); } }, true);
    }

    /** Drill row showing the chosen label; its sub-page is the radio list of labels. */
    public Row choice(final String t, final String[] labels, final Fn.Int get, final Fn.SetInt set) {
        return drill(t, new Fn.Str() {
            @Override public String get() { int i = safe(get); return i >= 0 && i < labels.length ? labels[i] : null; }
        }, new Fn.Build() { @Override public void build(Page p) { p.radios(labels, get, set); } });
    }

    /** Row that opens another screen (an Activity of your app, or another ccNC app). */
    public Row activity(String t, final Intent i) {
        return item(t, null, new Fn.Act() { @Override public void run(MenuActivity m) { m.start(i); } }, true);
    }

    /** Read-only row: title with its value under it; not tappable. */
    public Row info(String t, final String value) {
        return item(t, value == null ? null : new Fn.Str() { @Override public String get() { return value; } }, null, false);
    }

    /** Plain tappable row without an arrow, for actions (Reset, Delete All...). */
    public Row button(String t, Fn.Act click) { return item(t, null, click, false); }

    /** Explanatory text in sub-text style, wrapped. Write it as a sentence ("Not available on this unit."). */
    public Row note(String t) {
        FrameLayout r = new FrameLayout(c);
        TextView tv = Look.text(c, t, Look.SUB_PX, Look.sub(), false, 36, 8);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Look.LIST_W - 44 - 50, -2);
        tl.leftMargin = 44; tl.topMargin = 26; tl.bottomMargin = 26;
        r.addView(tv, tl);
        line(r);
        add(r, -2);
        return new Row(r, null, tv);
    }

    private Row item(String t, Fn.Str value, final Fn.Act click, boolean arrow) {
        String v = value == null ? null : safe(value);
        boolean hasSub = v != null && v.length() > 0;
        FrameLayout r = shell();
        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setDuplicateParentStateEnabled(true);
        content.setPadding(44, 18, 0, 18);
        content.setMinimumHeight(Look.ROW_H);
        LinearLayout col = column();
        TextView tv = Look.text(c, t, Look.TITLE_PX, Look.fg(), true, 40, 2);
        col.addView(tv);
        TextView sv = null;
        if (hasSub) { sv = Look.text(c, v, Look.SUB_PX, Look.sub(), false, 32, 2); col.addView(sv, top(10)); }
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1f);
        cl.rightMargin = arrow ? 20 : 30;
        content.addView(col, cl);
        if (arrow) {
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(40, 40);
            al.rightMargin = 50;
            content.addView(new Look.Arrow(c), al);
        }
        r.addView(content, new FrameLayout.LayoutParams(-1, -2));
        line(r);
        if (click != null) r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) { try { click.run(menu); } catch (Throwable ignored) { } }
        });
        else { r.setClickable(false); r.setBackground(null); }
        add(r, -2);
        return new Row(r, tv, sv);
    }

    // ---- slider ----------------------------------------------------------------------------------------------------

    /** Slider row: title, value at the right, -/+ buttons and a bar. set() runs on release and on each -/+ tap. */
    public Row slider(String t, int min, int max, Fn.Int get, final Fn.SetInt set) {
        FrameLayout r = new FrameLayout(c);
        TextView tv = Look.text(c, t, Look.TITLE_PX, Look.fg(), true, 40, 1);
        r.addView(tv, lp(Look.LIST_W - 44 - 160, -2, 44, 18));
        final TextView val = Look.text(c, String.valueOf(safe(get)), Look.SUB_PX, Look.sub(), false, 32, 1);
        FrameLayout.LayoutParams vl = new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.TOP);
        vl.rightMargin = 28; vl.topMargin = 26;
        r.addView(val, vl);
        final Bar bar = new Bar(c, min, max, safe(get));
        bar.moving = new Fn.SetInt() { @Override public void set(int v) { val.setText(String.valueOf(v)); } };
        bar.release = new Fn.SetInt() {
            @Override public void set(int v) { try { set.set(v); } catch (Throwable ignored) { } val.setText(String.valueOf(v)); }
        };
        r.addView(bar, lp(Look.LIST_W - 2 * 119, 60, 119, 113));
        r.addView(spin(false, bar), lp(60, 60, 54, 113));
        r.addView(spin(true, bar), lp(60, 60, Look.LIST_W - 54 - 60, 113));
        r.setMinimumHeight(229);
        line(r);
        add(r, 229);
        return new Row(r, tv, val);
    }

    private View spin(final boolean plus, final Bar bar) {
        View b = new View(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }
            @Override protected void onDraw(Canvas cv) {
                float w = getWidth(), h = getHeight();
                p.setStyle(Paint.Style.FILL);
                p.setColor(isPressed() ? Look.press() : Palette.alpha(Look.fg(), 0x14));
                cv.drawCircle(w / 2, h / 2, Math.min(w, h) / 2, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3.5f);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(isEnabled() ? Look.fg() : Look.fgOff());
                cv.drawLine(w * 0.32f, h / 2, w * 0.68f, h / 2, p);
                if (plus) cv.drawLine(w / 2, h * 0.32f, w / 2, h * 0.68f, p);
            }
        };
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { bar.step(plus ? 1 : -1); } });
        return b;
    }

    static final class Bar extends View {
        final int min, max;
        int value;
        Fn.SetInt moving, release;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Bar(Context c, int min, int max, int value) {
            super(c);
            this.min = min; this.max = Math.max(min + 1, max);
            this.value = Math.max(min, Math.min(this.max, value));
        }

        void step(int d) {
            value = Math.max(min, Math.min(max, value + d));
            invalidate();
            if (release != null) release.set(value);
        }

        private int knobX() { return (int) ((long) (getWidth() - 60) * (value - min) / (max - min)); }

        @Override protected void onDraw(Canvas cv) {
            int w = getWidth(), h = getHeight(), th = 8, ty = (h - th) / 2, kx = knobX();
            p.setStyle(Paint.Style.FILL);
            p.setColor(Palette.or(Palette.SLIDER_TRACK, Palette.alpha(Look.fg(), 0x26)));
            r.set(0, ty, w, ty + th);
            cv.drawRoundRect(r, th / 2f, th / 2f, p);
            p.setColor(Palette.or(Palette.SLIDER, Palette.ACCENT));
            r.set(0, ty, kx + 30, ty + th);
            cv.drawRoundRect(r, th / 2f, th / 2f, p);
            p.setColor(Palette.or(Palette.SLIDER_KNOB, Palette.LIGHT ? 0xFFFFFFFF : 0xFFE6ECF2));
            cv.drawCircle(kx + 30, h / 2f, 22, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2);
            p.setColor(Palette.alpha(Palette.TEXT, 0x33));
            cv.drawCircle(kx + 30, h / 2f, 22, p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!isEnabled()) return false;
            int a = e.getAction();
            if (a == MotionEvent.ACTION_DOWN && getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE || a == MotionEvent.ACTION_UP) {
                float f = (e.getX() - 30) / Math.max(1, getWidth() - 60);
                value = Math.max(min, Math.min(max, min + Math.round(f * (max - min))));
                invalidate();
                if (moving != null) moving.set(value);
                if (a == MotionEvent.ACTION_UP && release != null) release.set(value);
                return true;
            }
            return super.onTouchEvent(e);
        }
    }

    // ---- sliding switch (segmented) ---------------------------------------------------------------------------------

    /**
     * Sliding switch: title, then segments 278 x 78; the chosen one in the accent colour. A tap runs set(index). On
     * the 8" unit's narrower list the segments shrink so they all stay inside it.
     */
    public Row segmented(String t, String[] labels, final Fn.Int get, final Fn.SetInt set) {
        FrameLayout r = new FrameLayout(c);
        TextView tv = Look.text(c, t, Look.TITLE_PX, Look.fg(), true, 40, 1);
        r.addView(tv, lp(Look.LIST_W - 74, -2, 44, 18));
        LinearLayout sw = new LinearLayout(c);
        GradientDrawable sbg = new GradientDrawable();
        sbg.setCornerRadius(39);
        sbg.setColor(Palette.alpha(Look.fg(), 0x12));
        sbg.setStroke(2, Palette.alpha(Look.fg(), 0x26));
        sw.setBackground(sbg);
        int cur = safe(get);
        int segW = Look.LIST_W < 896 ? Math.min(278, (Look.LIST_W - 2 * 37) / Math.max(1, labels.length)) : 278;
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            FrameLayout seg = new FrameLayout(c);
            if (i == cur) {
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(39);
                g.setColor(Palette.ACCENT);
                seg.setBackground(g);
            }
            TextView l = Look.text(c, labels[i], Look.SUB_PX, i == cur ? Look.onAccent() : Look.fg(), i == cur, 0, 1);
            l.setGravity(Gravity.CENTER);
            seg.addView(l, new FrameLayout.LayoutParams(-1, -1));
            seg.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { try { set.set(idx); } catch (Throwable ignored) { } menu.refresh(); }
            });
            sw.addView(seg, new LinearLayout.LayoutParams(segW, 78));
        }
        r.addView(sw, lp(-2, 78, 37, 93));
        r.setMinimumHeight(201);
        line(r);
        add(r, 201);
        return new Row(r, tv, null);
    }

    // ---- anything else ---------------------------------------------------------------------------------------------

    /** Your own view as a full-width row (height in px, or -2 to wrap). Paint it from Palette / Look colours. */
    public Row custom(View v, int h) {
        add(v, h);
        return new Row(v, null, null);
    }

    // ---- plumbing --------------------------------------------------------------------------------------------------

    private FrameLayout shell() {
        FrameLayout r = new FrameLayout(c);
        r.setBackground(Look.rowBg(false));
        r.setClickable(true);
        return r;
    }

    private LinearLayout column() {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setDuplicateParentStateEnabled(true);
        return col;
    }

    private void line(FrameLayout r) {
        View l = new View(c);
        l.setBackgroundColor(Look.line());
        r.addView(l, new FrameLayout.LayoutParams(-1, 1, Gravity.BOTTOM));
    }

    private void add(View v, int h) { list.addView(v, new LinearLayout.LayoutParams(Look.LIST_W, h)); }

    private static FrameLayout.LayoutParams lp(int w, int h, int x, int y) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w, h);
        p.leftMargin = x; p.topMargin = y;
        return p;
    }

    private static LinearLayout.LayoutParams top(int m) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = m;
        return p;
    }

    static boolean safe(Fn.Bool f) { try { return f.get(); } catch (Throwable t) { return false; } }
    static int safe(Fn.Int f) { try { return f.get(); } catch (Throwable t) { return -1; } }
    static String safe(Fn.Str f) { try { return f.get(); } catch (Throwable t) { return null; } }
}
