package dev.ccnc.navi;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/** ccNC POI categories: each one is a search for its name, listed by {@link SearchActivity}. */
public final class CategoriesActivity extends Activity {

    private static final String[][] CATS = {
            // label, keyword for the map's search, icon
            {"Charging Stations", null, "navi_station"},
            {"Gas Stations", "Gas Station", "navi_poi"},
            {"Parking", "Parking", "navi_poi"},
            {"Restaurants", "Restaurant", "navi_poi"},
            {"Coffee", "Coffee", "navi_poi"},
            {"Hotels", "Hotel", "navi_poi"},
            {"Hospitals", "Hospital", "navi_poi"},
            {"Pharmacies", "Pharmacy", "navi_poi"},
            {"Grocery Stores", "Grocery", "navi_poi"},
            {"Banks & ATMs", "ATM", "navi_poi"},
            {"Car Wash", "Car Wash", "navi_poi"},
            {"Dealers", null, "navi_poi"},
    };

    private Grid grid;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        dev.ccnc.common.Themes.apply(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        content.addView(Chrome.topBar(this, "Categories"));
        grid = new Grid(this);
        content.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    private void tap(int i) {
        String[] cat = CATS[i];
        if (i == 0) { search("Charging Station"); return; }
        String keyword = cat[1] != null ? cat[1] : Fonts.kia() ? "Kia" : "Hyundai";
        search(keyword);
    }

    /** Listed in ccNC's search; the map's own search when the bridge isn't on (SearchActivity decides). */
    private void search(String keyword) {
        startActivity(new android.content.Intent(this, SearchActivity.class).putExtra(SearchActivity.EXTRA_QUERY, keyword));
    }

    private final class Grid extends Board {
        Grid(Context c) { super(c); }

        @Override protected void paint(Canvas c) {
            int cols = 4, rows = 3;
            float gap = 24, top = 24, side = 60, bottom = 90 + 24; // clear of ccNC's 90 px bottom bar
            float w = (W() - side * 2 - gap * (cols - 1)) / cols, h = (H() - top - bottom - gap * (rows - 1)) / rows;
            for (int i = 0; i < CATS.length; i++) {
                final int idx = i;
                float l = mx(side + (i % cols) * (w + gap), w), t = top + (i / cols) * (h + gap);
                String title = CATS[i][0];
                int b = box(l, t, w, h, new Runnable() { @Override public void run() { tap(idx); } }, null);
                card(c, l, t, w, h, 20, isDown(b), Palette.CARD);
                float s = Math.min(64, h - 70);
                icon(c, CATS[i][2], l + 24, t + (h - s) / 2f, s);
                float tx = l + 24 + s + 20, maxW = w - (tx - l) - 20;
                txtMid(c, title, tx, t + h / 2f, 28, Palette.TEXT, Fonts.SEMIBOLD, Paint.Align.LEFT, maxW);
            }
        }
    }
}
