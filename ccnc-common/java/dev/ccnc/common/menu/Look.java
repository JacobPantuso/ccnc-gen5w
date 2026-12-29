package dev.ccnc.common.menu;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/**
 * The ccNC Setup look for menu screens: sizes from ccNC's setup QML (screen px on the 1920 x 720 unit), colours from
 * the current theme ({@link Palette}). Everything is painted, never taken from fixed artwork, so the owner's theme,
 * accent colour, light/dark mode and font apply to every menu without extra work.
 *
 * Read colours when a view is built (not into static fields): the theme can change while the app runs.
 */
public final class Look {
    private Look() {}

    // ---- geometry (ccNC Setup, screen px) -------------------------------------------------------------------------
    /** Left menu column: 512 wide, the tab buttons 472 inside it. */
    public static final int RAIL_W = 512, TAB_W = 472;
    /** Right-hand list (ccNC HListView): 896 on the 1920 unit, narrower on the 8" unit (see {@link #fit}). */
    public static int LIST_W = 896;
    /** Guide picture area right of the list (452 x 508 picture inside it). */
    public static final int GUIDE_W = 512;
    /** False on the 8" unit: the guide area doesn't fit next to a readable list there, so it isn't shown. */
    public static boolean GUIDE = true;

    /**
     * Sizes the list to the screen; {@link MenuActivity} calls it before building anything. On the 1920 unit nothing
     * changes (896 list, guide shown); on a narrower one the guide area is dropped and the list takes the rest of the
     * width, less a 44 px margin on the right, up to its 896 design width.
     */
    public static void fit(Context c) {
        boolean narrow = dev.ccnc.common.Screen.narrow(c);
        GUIDE = !narrow;
        LIST_W = narrow ? Math.min(896, dev.ccnc.common.Screen.width(c) - RAIL_W - 44) : 896;
    }
    /** Minimum height of a list row and of a tab button. */
    public static final int ROW_H = 124, TAB_H = 96;
    /** Text sizes: tab 42, row title 32, sub text / heading / notes 28. */
    public static final int TAB_PX = 42, TITLE_PX = 32, SUB_PX = 28;

    // ---- colours -------------------------------------------------------------------------------------------------
    /** Row titles: ccNC's light grey on dark themes, the theme's ink on light ones. */
    public static int fg() { return Palette.LIGHT ? Palette.TEXT : 0xFFD1D1D1; }
    /** Disabled row title. */
    public static int fgOff() { return Palette.alpha(fg(), 0x4D); }
    /** Sub text (current value, captions). */
    public static int sub() { return Palette.LIGHT ? Palette.SUBTEXT : 0x80DFEDFE; }
    public static int subOff() { return Palette.alpha(sub(), Palette.LIGHT ? 0x4D : 0x26); }
    /** Section headings and their bar. */
    public static int head() { return Palette.LIGHT ? 0xFF4E6378 : 0xFF788CA1; }
    /** Thin separator under each row. */
    public static int line() { return Palette.LIGHT ? Palette.DIVIDER : 0x26FFFFFF; }
    /** Pressed row fill. */
    public static int press() { return Palette.PRESS; }
    /** Selected tab fill. */
    public static int selected() { return Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x14) : 0x1FFFFFFF; }
    /** Text drawn on the accent colour: dark on light accents, white on the rest. */
    public static int onAccent() { return Palette.lum(Palette.ACCENT) > 0.55f ? 0xFF0B1117 : 0xFFFFFFFF; }

    static final int EN = android.R.attr.state_enabled, PR = android.R.attr.state_pressed, SEL = android.R.attr.state_selected;

    /** Row / tab background: pressed fill, selected fill (when selectable), otherwise clear. */
    public static Drawable rowBg(boolean selectable) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{EN, PR}, new ColorDrawable(press()));
        if (selectable) s.addState(new int[]{SEL}, new ColorDrawable(selected()));
        s.addState(new int[]{}, new ColorDrawable(0));
        return s;
    }

    /** ccNC HText: px size, colour, SemiBold or Regular, fixed line height, max lines, ellipsized. */
    public static TextView text(Context c, String s, int px, int color, boolean semibold, int lineH, int maxLines) {
        TextView v = new TextView(c);
        v.setText(dev.ccnc.common.Lang.part(s));
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        v.setTextColor(color);
        v.setTypeface(Fonts.get(c, semibold ? Fonts.SEMIBOLD : Fonts.REGULAR));
        // Keep the font padding: without it descenders (g, y, p) are clipped on the car.
        v.setIncludeFontPadding(true);
        if (lineH > 0) {
            int extra = lineH - v.getPaint().getFontMetricsInt(null);
            if (extra > 0) {
                if (maxLines > 1) v.setLineSpacing(extra, 1f);
                v.setPadding(0, extra / 2, 0, extra - extra / 2);
            }
        }
        if (maxLines <= 1) v.setSingleLine(true); else v.setMaxLines(maxLines);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setDuplicateParentStateEnabled(true);
        return v;
    }

    // ---- painted indicators ----------------------------------------------------------------------------------------

    /** ccNC check box (42 x 42) or radio button; "on" is the view's selected state, greyed out when disabled. */
    public static final class Indicator extends View {
        private final boolean radio;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final android.graphics.Path tick = new android.graphics.Path();

        public Indicator(Context c, boolean radio) {
            super(c);
            this.radio = radio;
            setDuplicateParentStateEnabled(true);
        }

        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), s = Math.min(w, h), x = (w - s) / 2, y = (h - s) / 2;
            boolean on = isSelected();
            int alpha = isEnabled() ? 0xFF : 0x4D;
            p.setStrokeWidth(3);
            if (radio) {
                p.setStyle(Paint.Style.STROKE);
                p.setColor(Palette.alpha(on ? Palette.ACCENT : fg(), on ? alpha : alpha * 0x99 / 0xFF));
                cv.drawCircle(w / 2, h / 2, s / 2 - 2, p);
                if (on) { p.setStyle(Paint.Style.FILL); p.setColor(Palette.alpha(Palette.ACCENT, alpha)); cv.drawCircle(w / 2, h / 2, s * 0.24f, p); }
                return;
            }
            r.set(x + 2, y + 2, x + s - 2, y + s - 2);
            if (on) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Palette.alpha(Palette.ACCENT, alpha));
                cv.drawRoundRect(r, 8, 8, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(4);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setColor(Palette.alpha(onAccent(), alpha));
                tick.reset();
                tick.moveTo(x + s * 0.26f, y + s * 0.52f);
                tick.lineTo(x + s * 0.43f, y + s * 0.68f);
                tick.lineTo(x + s * 0.75f, y + s * 0.34f);
                cv.drawPath(tick, p);
            } else {
                p.setStyle(Paint.Style.STROKE);
                p.setColor(Palette.alpha(fg(), alpha * 0x99 / 0xFF));
                cv.drawRoundRect(r, 8, 8, p);
            }
        }
    }

    /** Right-pointing list arrow (40 x 40), in the row's text colour. */
    public static final class Arrow extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        public Arrow(Context c) { super(c); setDuplicateParentStateEnabled(true); }
        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3.5f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(isEnabled() ? Palette.alpha(fg(), 0xCC) : fgOff());
            cv.drawLine(w * 0.38f, h * 0.22f, w * 0.66f, h * 0.5f, p);
            cv.drawLine(w * 0.66f, h * 0.5f, w * 0.38f, h * 0.78f, p);
        }
    }

    /** A vertical list scroller with ccNC's thin scroll handle at the right edge (shown only when it scrolls). */
    public static final class Scroll extends ScrollView {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        public Scroll(Context c) {
            super(c);
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(View.OVER_SCROLL_NEVER);
        }
        @Override public void draw(Canvas cv) {
            super.draw(cv);
            View k = getChildCount() > 0 ? getChildAt(0) : null;
            if (k == null) return;
            int h = getHeight(), ch = k.getHeight();
            if (ch <= h) return;
            int th = Math.max(48, h * h / ch);
            int top = getScrollY() + (int) ((long) (h - th) * getScrollY() / (ch - h));
            int w = getWidth();
            paint.setColor(Palette.alpha(Palette.LIGHT ? Palette.TEXT : 0xFFDFEDFE, 0x59));
            r.set(w - 12, top, w - 7, top + th);
            cv.drawRoundRect(r, 2.5f, 2.5f, paint);
        }
    }
}
