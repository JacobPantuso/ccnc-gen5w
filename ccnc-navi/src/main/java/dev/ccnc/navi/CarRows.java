package dev.ccnc.navi;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what Android's {@code content query} prints for the stock navigation's saved places. Plain Java (no Android),
 * tested off the car by ccnc-navi/test/CarRowsTest.java.
 *
 * RegistPnt_Special_Table: Info_ListType 1 = Home, 2 = Work, 3 to 5 = favourites (as the stock voice app reads it).
 * RegistPnt_G1/G2/G3_Table: the favourite groups, no type. Positions are degrees x 360000.
 */
final class CarRows {
    private CarRows() {}

    static final int HOME = 1, WORK = 2, FAVORITE = 3;

    static final class Row {
        int type;
        double lat, lon;
        String name, address;
    }

    /** The columns to ask for, in this order: the free text comes last, as it may hold ", " itself. */
    static final String SPECIAL = "Info_ListType:Info_Latitude:Info_Longitude:Info_Name:Info_Address",
            GROUP = "Info_Latitude:Info_Longitude:Info_Name:Info_Address";

    private static final Pattern ROW = Pattern.compile(
            "^Row: \\d+ (?:Info_ListType=(\\d+), )?Info_Latitude=([-+.0-9Ee]+), Info_Longitude=([-+.0-9Ee]+), Info_Name=(.*?), Info_Address=(.*)$");

    static List<Row> parse(String out) {
        List<Row> l = new ArrayList<Row>();
        for (String line : out.split("\n")) {
            Matcher m = ROW.matcher(line.trim());
            if (!m.matches()) continue;
            Row r = new Row();
            try {
                int t = m.group(1) == null ? FAVORITE : Integer.parseInt(m.group(1));
                if (t < 1 || t > 5) continue;                      // other kinds the stock app keeps here
                r.type = t > FAVORITE ? FAVORITE : t;
                r.lat = Double.parseDouble(m.group(2));
                r.lon = Double.parseDouble(m.group(3));
            } catch (NumberFormatException e) { continue; }
            if (Math.abs(r.lat) > 90 || Math.abs(r.lon) > 180) { r.lat /= 360000; r.lon /= 360000; }
            if (Math.abs(r.lat) > 90 || Math.abs(r.lon) > 180 || Math.abs(r.lat) < 0.01 && Math.abs(r.lon) < 0.01) continue;   // an empty slot
            r.name = text(m.group(4));
            r.address = text(m.group(5));
            l.add(r);
        }
        return l;
    }

    private static String text(String s) { s = s.trim(); return s.equals("NULL") || s.equals("null") ? "" : s; }
}
