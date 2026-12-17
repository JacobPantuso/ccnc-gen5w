package dev.ccnc.automation;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import dev.ccnc.common.Art;
import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Themes;
import dev.ccnc.common.menu.Look;

/**
 * A full page for choosing one of many (a trigger, a step): the groups on the left, the chosen group's choices as
 * cards with an icon on the right. The pick goes back as the result extra "index" (into the lists it was given).
 */
public final class ChooseActivity extends Activity {
    static final String TITLE = "title", GROUPS = "groups", LABELS = "labels", ICONS = "icons", GROUP_OF = "groupOf",
            SELECTED = "selected", INDEX = "index";
    private static final int COLS = 4, CARD_H = 190, GAP = 24, SIDE_W = 400, TAB_H = 60;

    private String[] groups, labels, icons;
    private int[] groupOf;
    private int selected, group;
    private LinearLayout side, grid;
    private ScrollView gridScroll;

    /** Opens the page for {@code a}; the answer comes to its onActivityResult under {@code request}. */
    static void open(Activity a, int request, String title, String[] groups, String[] labels, String[] icons, int[] groupOf, int selected) {
        a.startActivityForResult(new Intent(a, ChooseActivity.class).putExtra(TITLE, title).putExtra(GROUPS, groups)
                .putExtra(LABELS, labels).putExtra(ICONS, icons).putExtra(GROUP_OF, groupOf).putExtra(SELECTED, selected), request);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        App.init(this);
        Themes.apply(this);
        Intent i = getIntent();
        groups = i.getStringArrayExtra(GROUPS);
        labels = i.getStringArrayExtra(LABELS);
        icons = i.getStringArrayExtra(ICONS);
        groupOf = i.getIntArrayExtra(GROUP_OF);
        selected = i.getIntExtra(SELECTED, -1);
        if (groups == null || labels == null || icons == null || groupOf == null || groupOf.length != labels.length) { finish(); return; }
        group = selected >= 0 && selected < groupOf.length ? groupOf[selected] : 0;
        if (b != null) group = b.getInt("group", group);

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        String title = i.getStringExtra(TITLE);
        col.addView(Chrome.topBar(this, title == null ? "Choose" : title));

        LinearLayout body = new LinearLayout(this);
        body.setPadding(64, 30, 64, 120);
        col.addView(body, new LinearLayout.LayoutParams(-1, -1));

        ScrollView sideScroll = new ScrollView(this);
        sideScroll.setVerticalScrollBarEnabled(false);
        sideScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sideScroll.setBackgroundDrawable(Views.panel());
        side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(0, 12, 0, 12);
        sideScroll.addView(side);
        body.addView(sideScroll, new LinearLayout.LayoutParams(SIDE_W, -1));

        gridScroll = new ScrollView(this);
        gridScroll.setVerticalScrollBarEnabled(false);
        gridScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        gridScroll.addView(grid);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(0, -1, 1);
        gp.leftMargin = GAP;
        body.addView(gridScroll, gp);
        setContentView(root);
        fill();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("group", group); }

    private void fill() {
        side.removeAllViews();
        for (int g = 0; g < groups.length; g++) {
            if (count(g) == 0) continue;
            final int gg = g;
            side.addView(new Tab(this, groups[g], g == group, new Runnable() { @Override public void run() { group = gg; fill(); gridScroll.scrollTo(0, 0); } }),
                    new LinearLayout.LayoutParams(-1, TAB_H));
        }
        grid.removeAllViews();
        LinearLayout row = null;
        int n = 0;
        for (int k = 0; k < labels.length; k++) {
            if (groupOf[k] != group) continue;
            if (n % COLS == 0) {
                row = new LinearLayout(this);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, CARD_H);
                if (n > 0) rp.topMargin = GAP;
                grid.addView(row, rp);
            }
            final int idx = k;
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -1, 1);
            if (n % COLS > 0) cp.leftMargin = GAP;
            row.addView(new Choice(this, icons[k], labels[k], k == selected, new Runnable() { @Override public void run() {
                setResult(RESULT_OK, new Intent().putExtra(INDEX, idx));
                finish();
            } }), cp);
            n++;
        }
        // an unfinished last row keeps its cards the same width
        while (row != null && n % COLS != 0) {
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -1, 1);
            cp.leftMargin = GAP;
            row.addView(new View(this), cp);
            n++;
        }
    }

    private int count(int g) {
        int n = 0;
        for (int x : groupOf) if (x == g) n++;
        return n;
    }

    /** A group on the left: its name, the chosen one marked with the accent bar. */
    private static final class Tab extends View {
        private final String label;
        private final boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Tab(Context c, String label, boolean on, final Runnable click) {
            super(c);
            this.label = label;
            this.on = on;
            setClickable(true);
            setSoundEffectsEnabled(false);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { Chrome.beep(getContext()); click.run(); } });
        }

        @Override public boolean onTouchEvent(MotionEvent e) { boolean h = super.onTouchEvent(e); invalidate(); return h; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setStyle(Paint.Style.FILL);
            if (on || isPressed()) {
                p.setColor(on ? Palette.alpha(Palette.ACCENT, 0x33) : Look.press());
                r.set(14, 3, w - 14, h - 3);
                c.drawRoundRect(r, 18, 18, p);
            }
            if (on) { p.setColor(Palette.ACCENT); r.set(14, 16, 20, h - 16); c.drawRoundRect(r, 3, 3, p); }
            p.setTypeface(Fonts.get(getContext(), on ? Fonts.SEMIBOLD : Fonts.REGULAR));
            p.setTextSize(29);
            p.setColor(on ? Look.fg() : Look.sub());
            c.drawText(Views.fit(p, label, w - 90), 44, h / 2 + 10, p);
        }
    }

    /** A choice: the theme's card with the icon at the top and the name under it (two lines at most). */
    private static final class Choice extends View {
        private final String icon, label;
        private final boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Choice(Context c, String icon, String label, boolean on, final Runnable click) {
            super(c);
            this.icon = icon;
            this.label = label;
            this.on = on;
            setClickable(true);
            setSoundEffectsEnabled(false);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { Chrome.beep(getContext()); click.run(); } });
        }

        @Override public boolean onTouchEvent(MotionEvent e) { boolean h = super.onTouchEvent(e); invalidate(); return h; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            r.set(1, 1, w - 1, h - 1);
            p.setStyle(Paint.Style.FILL);
            p.setColor(isPressed() ? Look.press() : Palette.CARD);
            c.drawRoundRect(r, 24, 24, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(on ? 4 : 2);
            p.setColor(on ? Palette.ACCENT : Palette.BORDER);
            c.drawRoundRect(r, 24, 24, p);
            float x = 30;
            Bitmap b = icon == null ? null : Art.icon(getContext(), icon);
            if (b != null) c.drawBitmap(on ? Art.ink(b, Palette.ACCENT) : Art.ink(b), null, new RectF(x - 6, 18, x + 62, 86), bmp);
            tp.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
            tp.setTextSize(28);
            tp.setColor(Look.fg());
            int tw = (int) (w - 2 * x);
            StaticLayout l = new StaticLayout(label, tp, tw, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
            if (l.getLineCount() > 2) {
                // too long for two lines: the second one ends in "…"
                int end = l.getLineEnd(0);
                String rest = Views.fit(tp, label.substring(end).trim(), tw);
                l = new StaticLayout(label.substring(0, end) + rest, tp, tw, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
            }
            c.save();
            c.translate(x, h - 24 - l.getHeight());
            l.draw(c);
            c.restore();
        }
    }
}
