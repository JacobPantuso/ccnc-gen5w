package com.android.vehiclesettings;

import android.content.*;
import android.database.*;
import android.net.Uri;

/** The rows of the stock settings table that matter here, with an Ioniq 6's keys. */
public class Table extends ContentProvider {
    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        MatrixCursor c = new MatrixCursor(new String[]{"_id", "keyid", "parentid", "type", "major", "en_US"});
        Object[][] r = {{10478, 4, "Speed Color"}, {20484, 10478, "Green"}, {10753, 8, "Color"}, {20755, 10753, "Peaceful Forest"}, {20762, 10753, "Polar White"},
                {20766, 10753, "Jade Green"}, {20767, 10753, "Orchid Green"}, {20769, 10753, "Sunrise Red"}, {761, 10753, "Custom Color"}};
        if (getContext().getSharedPreferences("light", 0).getBoolean("empty", false)) return c;
        for (int i = 0; i < r.length; i++) c.addRow(new Object[]{i, r[i][0], r[i][1], 678, 3319, r[i][2]});
        return c;
    }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
