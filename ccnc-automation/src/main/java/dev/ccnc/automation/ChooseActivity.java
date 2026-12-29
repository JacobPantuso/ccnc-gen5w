package dev.ccnc.automation;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Themes;
import dev.ccnc.common.menu.Look;

/**
 * A full page for choosing one of many (a trigger, a step): the groups on the left, the chosen group's choices as
 * cards with an icon on the right, two rows to the height of the group list (more scroll). The pick goes back as the
 * result extra "index" (into the lists it was given).
 */
public final class ChooseActivity extends Activity {
    static final String TITLE = "title", GROUPS = "groups", GROUP_ICONS = "groupIcons", LABELS = "labels", ICONS = "icons",
            GROUP_OF = "groupOf", SELECTED = "selected", INDEX = "index";
    private static final int GAP = 24, SIDE_W = 400;
    /** The least height of a group on the left; when they don't all fit, the list scrolls. */
    private static final int TAB_H = 66;
    /** Cards per row: 4 on the 10.25" unit, 3 on the 8" one so they keep their width beside the 400 px group list. */
    private int cols;

    private String[] groups, groupIcons, labels, icons;
    private int[] groupOf;
    private int selected, group, cardH;
    private LinearLayout side, grid;
    private ScrollView gridScroll, sideScroll;

    /** Opens the page for {@code a}; the answer comes to its onActivityResult under {@code request}. */
    static void open(Activity a, int request, String title, String[] groups, String[] groupIcons, String[] labels, String[] icons,
                     int[] groupOf, int selected) {
        a.startActivityForResult(new Intent(a, ChooseActivity.class).putExtra(TITLE, title).putExtra(GROUPS, groups)
                .putExtra(GROUP_ICONS, groupIcons).putExtra(LABELS, labels).putExtra(ICONS, icons).putExtra(GROUP_OF, groupOf)
                .putExtra(SELECTED, selected), request);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        App.init(this);
        Themes.apply(this);
        Intent i = getIntent();
        groups = i.getStringArrayExtra(GROUPS);
        groupIcons = i.getStringArrayExtra(GROUP_ICONS);
        labels = i.getStringArrayExtra(LABELS);
        icons = i.getStringArrayExtra(ICONS);
        groupOf = i.getIntArrayExtra(GROUP_OF);
        selected = i.getIntExtra(SELECTED, -1);
        if (groups == null || labels == null || icons == null || groupOf == null || groupOf.length != labels.length) { finish(); return; }
        group = selected >= 0 && selected < groupOf.length ? groupOf[selected] : first();
        if (b != null) group = b.getInt("group", group);
        cols = dev.ccnc.common.Screen.narrow(this) ? 3 : 4;

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        String title = i.getStringExtra(TITLE);
        col.addView(Chrome.topBar(this, title == null ? "Choose" : title));

        LinearLayout body = new LinearLayout(this);
        body.setPadding(24, 30, 24, 120);   // 24 from both edges; the routine list starts 24 in too
        col.addView(body, new LinearLayout.LayoutParams(-1, -1));

        side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setPadding(0, 14, 0, 14);
        sideScroll = new ScrollView(this);
        sideScroll.setFillViewport(true);
        sideScroll.setVerticalScrollBarEnabled(false);
        sideScroll.setVerticalFadingEdgeEnabled(true);
        sideScroll.setFadingEdgeLength(60);
        sideScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sideScroll.setBackgroundDrawable(Views.panel());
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
        // two rows of cards fill the group list's height: known once laid out
        gridScroll.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                int h = (gridScroll.getHeight() - GAP) / 2;
                if (h > 0 && h != cardH) { cardH = h; showGroup(); fillGrid(); }
            }
        });
        setContentView(root);
        fill();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("group", group); }

    /** Scrolls the group list to the chosen group (apps' groups come last, below what fits). */
    private void showGroup() {
        int at = 0;
        for (int g = 0; g < group; g++) if (count(g) > 0) at++;
        View tab = side.getChildAt(at);
        if (tab != null && tab.getBottom() > sideScroll.getHeight()) sideScroll.scrollTo(0, side.getHeight() - sideScroll.getHeight());
    }

    private int first() {
        for (int g = 0; g < groups.length; g++) if (count(g) > 0) return g;
        return 0;
    }

    private void fill() {
        side.removeAllViews();
        for (int g = 0; g < groups.length; g++) {
            if (count(g) == 0) continue;
            final int gg = g;
            String icon = groupIcons != null && g < groupIcons.length ? groupIcons[g] : null;
            Tab tab = new Tab(this, icon, groups[g], g == group, new Runnable() { @Override public void run() {
                if (group == gg) return;
                group = gg; fill(); gridScroll.scrollTo(0, 0);
            } });
            tab.setMinimumHeight(TAB_H);
            side.addView(tab, new LinearLayout.LayoutParams(-1, TAB_H, 1));
        }
        fillGrid();
    }

    private void fillGrid() {
        grid.removeAllViews();
        int h = cardH > 0 ? cardH : 200;
        LinearLayout row = null;
        int n = 0;
        for (int k = 0; k < labels.length; k++) {
            if (groupOf[k] != group) continue;
            if (n % cols == 0) {
                row = new LinearLayout(this);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, h);
                if (n > 0) rp.topMargin = GAP;
                grid.addView(row, rp);
            }
            final int idx = k;
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -1, 1);
            if (n % cols > 0) cp.leftMargin = GAP;
            row.addView(new Choice(this, icons[k], labels[k], k == selected, new Runnable() { @Override public void run() {
                setResult(RESULT_OK, new Intent().putExtra(INDEX, idx));
                finish();
            } }), cp);
            n++;
        }
        // an unfinished last row keeps its cards the same width
        while (row != null && n % cols != 0) {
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

    /** A group on the left: icon and name; the chosen one is a pill in the accent colour. */
    private static final class Tab extends View {
        private final String icon, label;
        private final boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();

        Tab(Context c, String icon, String label, boolean on, final Runnable click) {
            super(c);
            this.icon = icon;
            this.label = dev.ccnc.common.Lang.part(label);
            this.on = on;
            setClickable(true);
            setSoundEffectsEnabled(false);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { Chrome.beep(getContext()); click.run(); } });
        }

        @Override public boolean onTouchEvent(MotionEvent e) { boolean h = super.onTouchEvent(e); invalidate(); return h; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float pill = Math.min(h - 8, 72), top = (h - pill) / 2;
            p.setStyle(Paint.Style.FILL);
            if (on || isPressed()) {
                p.setColor(on ? Palette.ACCENT : Look.press());
                r.set(14, top, w - 14, top + pill);
                c.drawRoundRect(r, pill / 2, pill / 2, p);
            }
            int ink = on ? Look.onAccent() : Look.fg();
            float x = 34, s = 42;
            if (icon != null) {
                r.set(x, h / 2 - s / 2, x + s, h / 2 + s / 2);
                Views.drawIcon(getContext(), c, icon, r, bmp, ink);
                x += s + 22;
            }
            p.setTypeface(Fonts.get(getContext(), on ? Fonts.SEMIBOLD : Fonts.REGULAR));
            p.setTextSize(29);
            float room = w - x - 30, tw = p.measureText(label);
            if (tw > room) p.setTextSize(Math.max(25, 29 * room / tw));   // a long group name shrinks a little before it's cut
            p.setColor(on ? Look.onAccent() : Look.fg());
            c.drawText(Views.fit(p, label, room), x, h / 2 + 10, p);
        }
    }

    /** A choice: the theme's card with the icon at the top and the name under it (two lines at most). */
    private static final class Choice extends View {
        private final String icon, label;
        private final boolean on;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private StaticLayout text;

        Choice(Context c, String icon, String label, boolean on, final Runnable click) {
            super(c);
            this.icon = icon;
            this.label = dev.ccnc.common.Lang.part(label);
            this.on = on;
            setClickable(true);
            setSoundEffectsEnabled(false);
            setOnClickListener(new OnClickListener() { @Override public void onClick(View v) { Chrome.beep(getContext()); click.run(); } });
        }

        @Override public boolean onTouchEvent(MotionEvent e) { boolean h = super.onTouchEvent(e); invalidate(); return h; }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            tp.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
            tp.setTextSize(28);
            int tw = Math.max(1, w - 60);
            StaticLayout l = new StaticLayout(label, tp, tw, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
            if (l.getLineCount() > 2) {
                // too long for two lines: the second one ends in "…"
                int end = l.getLineEnd(0);
                String rest = Views.fit(tp, label.substring(end).trim(), tw);
                l = new StaticLayout(label.substring(0, end) + rest, tp, tw, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false);
            }
            text = l;
        }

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
            r.set(x - 4, 26, x + 68, 98);
            Views.drawIcon(getContext(), c, icon, r, bmp, on ? Palette.ACCENT : 0);
            if (text == null) return;
            tp.setColor(Look.fg());
            c.save();
            c.translate(x, h - 26 - text.getHeight());
            text.draw(c);
            c.restore();
        }
    }
}
