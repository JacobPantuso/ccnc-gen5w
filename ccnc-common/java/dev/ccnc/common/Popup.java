package dev.ccnc.common;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;


/** ccNC-style popup (like the developer menu): a title, then a list of options or a grid of pictures. Outside taps close it after 3 s. */
public final class Popup extends Dialog {
    public interface Pick { void onPick(int index); }

    private final Context a;
    private final float dp;
    private final LinearLayout box;
    private final LinearLayout head;
    private final TextView titleView, close;
    private TextView sub;
    private final long shownAt = SystemClock.uptimeMillis();
    /** The last buttons() row's buttons, for countdown(). */
    private TextView[] btns;
    private android.animation.ValueAnimator timer;
    /** countdown()'s close, on the main thread; the last buttons() row's pick. */
    private Runnable autoClose;
    private Pick btnPick;

    public Popup(Activity activity, String title, String subtitle) { this((Context) activity, title, subtitle); }

    /** With an application context (no activity), call {@link #overlay} before show(). */
    public Popup(Context activity, String title, String subtitle) {
        super(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        a = activity;
        dp = a.getResources().getDisplayMetrics().density;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setBackgroundDrawable(new ColorDrawable(scrimColor()));
        FrameLayout root = new FrameLayout(a);
        root.setSoundEffectsEnabled(false);
        // An outside tap closes it once it has been open 3 s (fast taps behind it don't close it by accident).
        root.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (SystemClock.uptimeMillis() - shownAt >= 3000) dismiss();
        } });
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(panelColor());
        bg.setCornerRadius(24 * dp);
        bg.setStroke(Math.max(1, (int) dp), Palette.BORDER);
        box.setBackgroundDrawable(bg);
        box.setPadding(px(28), px(22), px(28), px(20));
        head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        titleView = text(title, 24, Palette.TEXT, Fonts.SEMIBOLD);
        head.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1f));
        close = text("✕", 24, Palette.TEXT, Fonts.REGULAR);
        close.setPadding(px(12), 0, px(4), 0);
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); dismiss(); } });
        head.addView(close);
        box.addView(head);
        if (subtitle != null) {
            sub = text(subtitle, 15, Palette.SUBTEXT, Fonts.REGULAR);
            sub.setPadding(0, px(6), 0, 0);
            box.addView(sub);
        }
        root.addView(box, new FrameLayout.LayoutParams(px(760), -2, Gravity.CENTER));
        setContentView(root);
    }

    int px(float v) { return Math.round(v * dp); }

    /**
     * Shown as a system alert window over whatever is on screen (CarPlay included) without starting an activity, like
     * ccNC Climate's seat popup: the app underneath stays in front and keeps its keys. Needs SYSTEM_ALERT_WINDOW.
     */
    public Popup overlay() {
        getWindow().setType(android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : android.view.WindowManager.LayoutParams.TYPE_SYSTEM_ALERT);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        return this;
    }

    /** A narrower panel than the usual 760 dp. */
    public Popup width(int dpWidth) {
        View panel = box;
        panel.setLayoutParams(new FrameLayout.LayoutParams(px(dpWidth), -2, Gravity.CENTER));
        return this;
    }

    /** No ✕ in the corner (the popup's own buttons close it). */
    public Popup noClose() { close.setVisibility(View.GONE); return this; }

    /** A picture (e.g. a gauge) at the left, with the title and subtitle stacked beside it. */
    public Popup lead(View v, int sizeDp) {
        box.removeView(head);
        if (sub != null) box.removeView(sub);
        head.removeView(titleView);
        head.removeView(close);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(titleView, new LinearLayout.LayoutParams(-1, -2));   // not the head's width-0 weight params
        if (sub != null) { sub.setPadding(0, px(2), 0, 0); col.addView(sub, new LinearLayout.LayoutParams(-1, -2)); }
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(px(sizeDp), px(sizeDp));
        vl.rightMargin = px(18);
        head.addView(v, vl);
        head.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(close);
        box.addView(head, 0);
        return this;
    }

    /**
     * Button {@code index} of the last buttons() row closes the popup by itself after {@code seconds}, as if picked (no beep): a
     * ring around it runs down and its label counts down ("OK (5)", "OK (4)" ...). Call before show().
     */
    public Popup countdown(final int index, final int seconds) {
        if (btns == null || index < 0 || index >= btns.length) return this;
        final TextView b = btns[index];
        final String label = b.getText().toString();
        // In the button's text colour, so it shows on the accent and on the quiet fill of light themes alike.
        final Ring ring = new Ring(Math.max(2, Math.round(2.5f * dp)), b.getCurrentTextColor());
        // API 19: a LayerDrawable background resets the view's padding to its own (zero).
        int pl = b.getPaddingLeft(), pt = b.getPaddingTop(), pr = b.getPaddingRight(), pb = b.getPaddingBottom();
        b.setBackgroundDrawable(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{b.getBackground(), ring}));
        b.setPadding(pl, pt, pr, pb);
        b.setText(label + " (" + seconds + ")");
        timer = android.animation.ValueAnimator.ofFloat(1f, 0f);
        timer.setDuration(seconds * 1000L);
        timer.setInterpolator(new android.view.animation.LinearInterpolator());
        timer.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            int last = seconds;
            @Override public void onAnimationUpdate(android.animation.ValueAnimator va) {
                float f = (Float) va.getAnimatedValue();
                ring.left = f;
                ring.invalidateSelf();
                int n = (int) Math.ceil(f * seconds - 1e-4);
                if (n != last && n > 0) { last = n; b.setText(label + " (" + n + ")"); }
            }
        });
        // The close runs on its own timer (the animator follows the system's animation scale; at 0 it would end at
        // once), and without the tap's beep: as if the button were picked.
        final Pick pick = btnPick;
        autoClose = new Runnable() { @Override public void run() {
            if (autoClose != this || !isShowing()) return;
            dismiss();
            if (pick != null) pick.onPick(index);
        } };
        final Runnable close = autoClose;
        setOnShowListener(new DialogInterface.OnShowListener() { @Override public void onShow(DialogInterface d) {
            if (autoClose != close) return;   // dismissed before it showed
            if (timer != null) timer.start();
            b.postDelayed(close, seconds * 1000L);
        } });
        return this;
    }

    @Override public void dismiss() {
        if (timer != null) { android.animation.ValueAnimator t = timer; timer = null; t.cancel(); }
        autoClose = null;   // a queued close sees it's no longer current
        super.dismiss();
    }

    /** An outline (the button's text colour) around a pill that runs down clockwise from the top centre as {@link #left} goes from 1 to 0. */
    static final class Ring extends android.graphics.drawable.Drawable {
        float left = 1f;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path = new android.graphics.Path(), seg = new android.graphics.Path();
        private final android.graphics.PathMeasure pm = new android.graphics.PathMeasure();
        private final int w;
        Ring(int strokePx, int color) { w = strokePx; p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(strokePx); p.setColor(color); p.setStrokeCap(android.graphics.Paint.Cap.ROUND); }
        @Override protected void onBoundsChange(android.graphics.Rect r) {
            float h = w / 2f, l = r.left + h, t = r.top + h, rr = r.right - h, bb = r.bottom - h, rad = (bb - t) / 2f, cx = (l + rr) / 2f;
            path.reset();   // from the top centre, clockwise
            path.moveTo(cx, t);
            path.lineTo(rr - rad, t);
            path.arcTo(new android.graphics.RectF(rr - 2 * rad, t, rr, bb), -90, 180);
            path.lineTo(l + rad, bb);
            path.arcTo(new android.graphics.RectF(l, t, l + 2 * rad, bb), 90, 180);
            path.lineTo(cx, t);
            pm.setPath(path, false);
        }
        @Override public void draw(android.graphics.Canvas c) {
            if (left <= 0f) return;
            float len = pm.getLength();
            seg.reset();
            pm.getSegment(len * (1f - left), len, seg, true);   // the used part disappears from the start
            c.drawPath(seg, p);
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** The subtitle's text now (e.g. a reading that changed while the popup is up). */
    public void subtitle(String s) { if (sub != null) sub.setText(Lang.part(s)); }

    /** Popup panel fill: near-black on dark themes, near-white on light ones (the text is Palette.TEXT), or the theme's own. */
    public static int panelColor() { return Palette.or(Palette.ALERT, Palette.LIGHT ? 0xFAF5F8FA : 0xFA17212C); }

    /** The main button and what's selected: the accent, or the theme's own colour for it. */
    public static int mainColor() { return Palette.or(Palette.ALERT_BUTTON, Palette.ACCENT); }

    /** Dim behind a popup: lighter on light themes so the screen doesn't go black. */
    public static int scrimColor() { return Palette.LIGHT ? 0x66101820 : 0x99000000; }

    /** Secondary button / chip fill over the panel. */
    public static int softFill() { return Palette.LIGHT ? 0x1A16212A : 0x26FFFFFF; }

    TextView text(String s, float size, int color, int face) {
        TextView t = new TextView(a);
        t.setText(Lang.part(s));
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Fonts.get(a, face));
        t.setSoundEffectsEnabled(false);
        return t;
    }

    /** A list of options; {@code selected} gets the accent highlight. */
    public Popup options(String[] labels, int selected, final Pick pick) {
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, px(14), 0, 0);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = text(labels[i], 20, Palette.TEXT, i == selected ? Fonts.SEMIBOLD : Fonts.REGULAR);
            t.setPadding(px(18), px(14), px(18), px(14));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(16 * dp);
            g.setColor(i == selected ? Palette.alpha(mainColor(), 0x40) : 0);
            t.setBackgroundDrawable(g);
            t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); dismiss(); pick.onPick(idx); } });
            list.addView(t, new LinearLayout.LayoutParams(-1, -2));
        }
        final ScrollView sc = new ScrollView(a);
        sc.addView(list);
        if (selected > 0 && selected < labels.length) {   // a long list opens at the current choice
            final View cur = list.getChildAt(selected);
            sc.post(new Runnable() { @Override public void run() { sc.scrollTo(0, cur.getBottom() - sc.getHeight() / 2); } });
        }
        box.addView(sc, new LinearLayout.LayoutParams(-1, Math.min(px(420), px(62) * labels.length + px(14))));
        return this;
    }

    /** Custom content under the title (e.g. a preview). */
    public Popup view(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(14);
        box.addView(v, lp);
        return this;
    }

    /** Short notes in a tinted card, each line with a small amber marker; an optional heading above them. */
    public Popup notes(String heading, String[] lines) {
        if (lines == null || lines.length == 0) return this;
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(18), px(10), px(18), px(10));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(16 * dp);
        g.setColor(Palette.LIGHT ? 0x1FE0A020 : 0x1FFFB43C);
        card.setBackgroundDrawable(g);
        if (heading != null) {
            TextView h = text(heading, 13, Palette.SUBTEXT, Fonts.SEMIBOLD);
            h.setPadding(0, 0, 0, px(2));
            card.addView(h);
        }
        for (String l : lines) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, px(3), 0, px(3));
            View dot = new View(a);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(Palette.LIGHT ? 0xFFC88A10 : 0xFFFFB43C);
            dot.setBackgroundDrawable(d);
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(px(8), px(8));
            dl.rightMargin = px(12);
            row.addView(dot, dl);
            row.addView(text(l, 15, Palette.TEXT, Fonts.REGULAR), new LinearLayout.LayoutParams(0, -2, 1f));
            card.addView(row);
        }
        return view(card);
    }

    /**
     * Buttons along the bottom, right-aligned, in order; the last one is the main action (accent fill), the others
     * are quiet. The index passed to pick is the button's position in labels.
     */
    public Popup buttons(String[] labels, final Pick pick) { return buttons(labels, false, pick); }

    /** As {@link #buttons(String[], Pick)}; with {@code fill} the buttons share the panel's width equally. */
    public Popup buttons(String[] labels, boolean fill, final Pick pick) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        row.setPadding(0, px(16), 0, 0);
        btns = new TextView[labels.length];
        btnPick = pick;
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean main = i == labels.length - 1;
            // On the main colour: dark text on light accents (mint, gold), white on the rest.
            TextView b = text(labels[i], 18, !main ? Palette.TEXT : Palette.on(mainColor()), Fonts.SEMIBOLD);
            b.setGravity(Gravity.CENTER);
            b.setMinWidth(px(150));
            b.setPadding(px(26), px(11), px(26), px(11));
            b.setSingleLine(true);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(26 * dp);
            g.setColor(main ? mainColor() : softFill());
            b.setBackgroundDrawable(g);
            b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); dismiss(); pick.onPick(idx); } });
            LinearLayout.LayoutParams lp = fill ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = fill && i == 0 ? 0 : px(12);
            if (fill) b.setMinWidth(0);
            btns[i] = b;
            row.addView(b, lp);
        }
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** A grid of round pictures, then optional text buttons below it (indexes after the pictures). */
    public Popup pictures(Bitmap[] pics, int selected, String[] buttons, final Pick pick) {
        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(6);
        grid.setPadding(0, px(16), 0, px(6));
        for (int i = 0; i < pics.length; i++) {
            final int idx = i;
            ImageView v = new ImageView(a);
            v.setImageBitmap(pics[i]);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            v.setPadding(px(6), px(6), px(6), px(6));
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(0);
            g.setStroke(px(3), i == selected ? mainColor() : 0);
            v.setBackgroundDrawable(g);
            v.setSoundEffectsEnabled(false);
            v.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { Chrome.beep(a); dismiss(); pick.onPick(idx); } });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = px(104); lp.height = px(104);
            lp.setMargins(px(4), px(4), px(4), px(4));
            grid.addView(v, lp);
        }
        box.addView(grid);
        if (buttons != null) {
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.RIGHT);
            for (int i = 0; i < buttons.length; i++) {
                final int idx = pics.length + i;
                TextView b = text(buttons[i], 18, Palette.TEXT, Fonts.SEMIBOLD);
                b.setGravity(Gravity.CENTER);
                b.setPadding(px(22), px(12), px(22), px(12));
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(24 * dp);
                g.setColor(softFill());
                b.setBackgroundDrawable(g);
                b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); dismiss(); pick.onPick(idx); } });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.leftMargin = px(12);
                row.addView(b, lp);
            }
            box.addView(row);
        }
        return this;
    }
}
