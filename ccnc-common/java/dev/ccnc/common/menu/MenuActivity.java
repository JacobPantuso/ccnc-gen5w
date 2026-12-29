package dev.ccnc.common.menu;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Themes;

/**
 * A ccNC Setup-style menu screen: the theme background, the ccNC top bar, a column of menus (tabs) on the left, the
 * chosen menu's list in the middle and a guide picture on the right. Sub-pages ({@link Page#drill}) open in place of
 * the list; the top bar then shows "Menu > Sub-page" and Back (the bar's back button or the car's key) returns.
 *
 * <pre>
 * public final class MainActivity extends MenuActivity {
 *     &#64;Override protected String title() { return "My App"; }
 *     &#64;Override protected void menus(Menus m) {
 *         m.add("General", p -&gt; {
 *             p.heading("Display");
 *             p.toggle("Show Clock", () -&gt; prefs.clock(), v -&gt; prefs.clock(v));
 *         });
 *     }
 * }
 * </pre>
 *
 * The app's Application must be {@code dev.ccnc.common.CcncApp}: it re-reads the owner's theme when the screen comes
 * back and rebuilds the screen when the theme changed. Pages are rebuilt on every resume, so values are fresh.
 */
public abstract class MenuActivity extends Activity {
    static final String TAG = "ccncMenu";
    /** ccNC content area: from y 94 to 630 (the bottom bar starts at 630). */
    public static final int TOP = 94, BODY_H = 720 - 94 - 90;

    /** The left column being built. */
    public static final class Menus {
        static final class Item {
            final String title; final Fn.Build page; final Intent activity;
            Item(String title, Fn.Build page, Intent activity) { this.title = title; this.page = page; this.activity = activity; }
        }
        final List<Item> items = new ArrayList<Item>();
        /** A menu whose list is built by {@code page}. */
        public Menus add(String title, Fn.Build page) { items.add(new Item(title, page, null)); return this; }
        /** A menu that opens another screen instead of a list. */
        public Menus add(String title, Intent activity) { items.add(new Item(title, null, activity)); return this; }
    }

    /** Screen title in the top bar (a label: Title Case). */
    protected abstract String title();

    /** Adds the left-column menus. Called once when the screen is created and again after {@link #rebuildMenus()}. */
    protected abstract void menus(Menus m);

    private Menus menus;
    private int tab = -1;
    private final List<String> depthNames = new ArrayList<String>();
    private final List<Fn.Build> depthPages = new ArrayList<Fn.Build>();
    private LinearLayout tabList, list, crumb;
    private Look.Scroll listScroll;
    private ImageView guide;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Themes.apply(this);   // the owner's theme, accent and font, before any view is built
        Look.fit(this);       // list width for this screen (narrower on the 8" unit), also before any view

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = Chrome.topBar(this, title());
        crumb = new LinearLayout(this);
        crumb.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -1);
        cl.leftMargin = 30;
        bar.addView(crumb, cl);
        col.addView(bar);

        LinearLayout scene = new LinearLayout(this);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, BODY_H);
        sl.topMargin = Math.max(0, TOP - Palette.px(this, 56));
        col.addView(scene, sl);

        // Left: the menus. Ends 44 px early so the last one scrolls up from under the back/home bar.
        FrameLayout left = new FrameLayout(this);
        Look.Scroll ls = new Look.Scroll(this);
        ls.setVerticalFadingEdgeEnabled(true);
        ls.setFadingEdgeLength(36);
        tabList = new LinearLayout(this);
        tabList.setOrientation(LinearLayout.VERTICAL);
        ls.addView(tabList, new FrameLayout.LayoutParams(Look.TAB_W + 20, -2));
        FrameLayout.LayoutParams lsl = new FrameLayout.LayoutParams(Look.TAB_W + 20, -1);
        lsl.bottomMargin = 44;
        left.addView(ls, lsl);
        scene.addView(left, new LinearLayout.LayoutParams(Look.RAIL_W, -1));

        // Middle: the list.
        listScroll = new Look.Scroll(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(list, new FrameLayout.LayoutParams(Look.LIST_W, -2));
        scene.addView(listScroll, new LinearLayout.LayoutParams(Look.LIST_W, -1));

        // Right: the guide picture (1920 unit only).
        FrameLayout g = new FrameLayout(this);
        guide = new ImageView(this);
        guide.setScaleType(ImageView.ScaleType.FIT_START);
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(452, 508, Gravity.RIGHT | Gravity.TOP);
        gl.rightMargin = 20;
        g.addView(guide, gl);
        // On the 8" unit there is no room for it: the picture is still set but never shown, so callers need no checks.
        if (Look.GUIDE) scene.addView(g, new LinearLayout.LayoutParams(Look.GUIDE_W, -1));

        setContentView(root);
        rebuildMenus();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();   // values may have changed while another screen was in front
    }

    /** Back: leave the sub-page first, then the screen. */
    @Override public void onBackPressed() {
        if (!depthPages.isEmpty()) {
            depthPages.remove(depthPages.size() - 1);
            depthNames.remove(depthNames.size() - 1);
            updateCrumb();
            render(true);
            return;
        }
        super.onBackPressed();
    }

    // ---- what pages and rows can ask for ---------------------------------------------------------------------------

    /** Opens a sub-page in place of the list. */
    public void push(String title, Fn.Build page) {
        depthNames.add(title);
        depthPages.add(page);
        updateCrumb();
        render(true);
    }

    /** Rebuilds the current page, keeping its scroll position (getters are read again). */
    public void refresh() { render(false); }

    /** How far the list is scrolled, px; while a page is being rebuilt, still where it was before. */
    protected int scrollY() { return listScroll == null ? 0 : listScroll.getScrollY(); }

    /** Leaves the current sub-page, like Back. */
    public void back() { if (!depthPages.isEmpty()) onBackPressed(); }

    /** startActivity with NEW_TASK; a missing app is logged, never a crash. */
    public void start(Intent i) {
        try { startActivity(new Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Throwable t) { Log.w(TAG, "can't start " + i, t); }
    }

    /** Re-runs {@link #menus} (e.g. a menu appears once a device is found) and shows the first menu. */
    public void rebuildMenus() {
        menus = new Menus();
        try { menus(menus); } catch (Throwable t) { Log.w(TAG, "menus failed", t); }
        tabList.removeAllViews();
        tab = -1;
        for (int i = 0; i < menus.items.size(); i++) if (menus.items.get(i).page != null) { tab = i; break; }
        for (int i = 0; i < menus.items.size(); i++) tabList.addView(tabButton(i), new LinearLayout.LayoutParams(Look.TAB_W, -2));
        depthNames.clear(); depthPages.clear();
        updateCrumb();
        render(true);
    }

    /** Selects a left-column menu by position. */
    public void select(int i) {
        if (i < 0 || i >= menus.items.size()) return;
        Menus.Item m = menus.items.get(i);
        if (m.activity != null) { start(m.activity); return; }
        tab = i;
        depthNames.clear(); depthPages.clear();
        updateCrumb();
        for (int k = 0; k < tabList.getChildCount(); k++) mark(tabList.getChildAt(k), k == tab);
        render(true);
    }

    // ---- views -----------------------------------------------------------------------------------------------------

    /** ccNC HTabButton: 42 px Regular, text at x 50, selected fill and an accent bar at the left. */
    private View tabButton(final int i) {
        FrameLayout b = new FrameLayout(this);
        b.setBackground(Look.rowBg(true));
        b.setMinimumHeight(Look.TAB_H);
        TextView t = Look.text(this, menus.items.get(i).title, Look.TAB_PX, Look.fg(), false, 48, 3);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL);
        tl.leftMargin = 50; tl.rightMargin = 12; tl.topMargin = 24; tl.bottomMargin = 24;
        b.addView(t, tl);
        View ind = new View(this);
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setCornerRadius(5);
        d.setColor(Palette.ACCENT);
        ind.setBackground(d);
        ind.setTag("ind");
        b.addView(ind, new FrameLayout.LayoutParams(10, 44, Gravity.LEFT | Gravity.CENTER_VERTICAL));
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { select(i); } });
        mark(b, i == tab);
        return b;
    }

    private static void mark(View b, boolean on) {
        b.setSelected(on);
        View ind = b.findViewWithTag("ind");
        if (ind != null) ind.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
    }

    private void render(final boolean toTop) {
        if (list == null || menus == null) return;
        final int y = listScroll.getScrollY();
        list.removeAllViews();
        guide.setImageDrawable(null);
        Fn.Build b = null;
        String title = null;
        if (!depthPages.isEmpty()) { b = depthPages.get(depthPages.size() - 1); title = depthNames.get(depthNames.size() - 1); }
        else if (tab >= 0) { b = menus.items.get(tab).page; title = menus.items.get(tab).title; }
        if (b == null) return;
        Page p = new Page(this, title, list);
        try { b.build(p); }
        catch (Throwable t) { Log.w(TAG, "page " + title + " failed", t); p.note("This page couldn't be shown."); }
        Bitmap gi = p.guide();
        if (gi != null) guide.setImageBitmap(gi);
        listScroll.post(new Runnable() { @Override public void run() { listScroll.scrollTo(0, toTop ? 0 : y); } });
    }

    /** The depth text after the title: "Menu > Sub", or "Menu > ... > Last" when deeper. */
    private void updateCrumb() {
        crumb.removeAllViews();
        int n = depthNames.size();
        if (n == 0) return;
        crumbText(depthNames.get(0));
        if (n > 1) { crumbArrow(); crumbText(n > 2 ? "..." : depthNames.get(1)); }
        if (n > 2) { crumbArrow(); crumbText(depthNames.get(n - 1)); }
    }

    private void crumbText(String s) {
        TextView t = Look.text(this, s, Look.TITLE_PX, Look.fg(), false, 0, 1);
        t.setMaxWidth(560);
        crumb.addView(t, new LinearLayout.LayoutParams(-2, -2));
    }

    private void crumbArrow() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(32, 32);
        p.leftMargin = 8; p.rightMargin = 8;
        crumb.addView(new Look.Arrow(this), p);
    }
}
