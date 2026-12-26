package dev.ccnc.navi;

import java.util.List;

/** Off-car test of CarRows. See car-rows-test.sh. All places are made up. */
public final class CarRowsTest {
    static int n, bad;
    static void eq(String what, Object want, Object got) {
        n++;
        if (!String.valueOf(want).equals(String.valueOf(got))) { bad++; System.out.println("FAIL " + what + ": want " + want + ", got " + got); }
    }
    public static void main(String[] a) {
        List<CarRows.Row> l = CarRows.parse("Row: 0 Info_ListType=1, Info_Latitude=13500000, Info_Longitude=45720000, Info_Name=우리집, Info_Address=1 Example-ro, Example-gu, Seoul\r\n"
                + "Row: 1 Info_ListType=2, Info_Latitude=1.35036E7, Info_Longitude=4.5720036E7, Info_Name=NULL, Info_Address=NULL\n"
                + "Row: 2 Info_ListType=4, Info_Latitude=37.5, Info_Longitude=127.0, Info_Name=Cafe, Seoul, Info_Address=\n"
                + "Row: 3 Info_ListType=1, Info_Latitude=0, Info_Longitude=0, Info_Name=, Info_Address=\n"
                + "Row: 4 Info_ListType=7, Info_Latitude=37.5, Info_Longitude=127.0, Info_Name=x, Info_Address=y\n"
                + "Error while accessing provider:com.mnsoft.navi\nNo result found.\n"
                + "Row: 0 Info_Latitude=15624000, Info_Longitude=-28620000, Info_Name=Park, Info_Address=2 Example St\nend\n");
        eq("rows", 4, l.size());
        eq("home", 1, l.get(0).type); eq("home lat", 37.5, l.get(0).lat); eq("home lon", 127.0, l.get(0).lon);
        eq("home name", "우리집", l.get(0).name); eq("address with commas", "1 Example-ro, Example-gu, Seoul", l.get(0).address);
        eq("work", 2, l.get(1).type); eq("work lat", 37.51, l.get(1).lat); eq("no name", "", l.get(1).name); eq("no address", "", l.get(1).address);
        eq("degrees as they are", 37.5, l.get(2).lat); eq("favourite", 3, l.get(2).type);
        eq("group favourite", 3, l.get(3).type); eq("west", -79.5, l.get(3).lon); eq("north", 43.4, l.get(3).lat);
        eq("nothing", 0, CarRows.parse("No result found.\nend\n").size());
        System.out.println("car rows: " + (n - bad) + " passed, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }
}
