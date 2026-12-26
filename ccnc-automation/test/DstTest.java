package dev.ccnc.automation;

import static dev.ccnc.common.Dst.*;

import java.time.Instant;

/** Off-car checks of the daylight saving rules and places: run test/dst-test.sh. Change times are from tz database 2026f. */
public final class DstTest {
    private static int n, bad;

    private static void eq(String what, int want, int got) {
        n++;
        if (want != got) { bad++; System.out.println("FAIL " + what + ": want " + want + ", got " + got); }
    }

    private static long at(String utc) { return Instant.parse(utc).toEpochMilli(); }

    /** The switch goes to {@code to} exactly at this instant, and has for a day before and after no other value. */
    private static void change(String what, int rule, int zone, String utc, int to) {
        long t = at(utc);
        eq(what + " a day before", 1 - to, wanted(rule, zone, t - 86400000));
        eq(what + " just before", 1 - to, wanted(rule, zone, t - 1));
        eq(what + " at the hour", to, wanted(rule, zone, t));
        eq(what + " a day after", to, wanted(rule, zone, t + 86400000));
    }

    /** A place with the car on its usual zone: the rule found, then the switch in January and July 2027. */
    private static void city(String name, double lat, double lon, int zone, int rule, int jan, int jul) {
        int r = place(lat, lon, zone);
        eq(name + " rule", rule, r);
        eq(name + " January", jan, wanted(r, zone, at("2027-01-15T12:00:00Z")));
        eq(name + " July", jul, wanted(r, zone, at("2027-07-15T12:00:00Z")));
    }

    public static void main(String[] a) {
        // ---- change days, to the millisecond ----
        change("Toronto March", US, -300, "2027-03-14T07:00:00Z", 1);
        change("Toronto November", US, -300, "2027-11-07T06:00:00Z", 0);
        change("Los Angeles March", US, -480, "2027-03-14T10:00:00Z", 1);
        change("Los Angeles November", US, -480, "2027-11-07T09:00:00Z", 0);
        change("St. John's March", US, -210, "2027-03-14T05:30:00Z", 1);
        change("St. John's November", US, -210, "2027-11-07T04:30:00Z", 0);
        change("Toronto March 2028", US, -300, "2028-03-12T07:00:00Z", 1);
        change("Toronto November 2026", US, -300, "2026-11-01T06:00:00Z", 0);
        change("London March", EU, 0, "2027-03-28T01:00:00Z", 1);
        change("London October", EU, 0, "2027-10-31T01:00:00Z", 0);
        change("Berlin March", EU, 60, "2027-03-28T01:00:00Z", 1);
        change("Helsinki October", EU, 120, "2027-10-31T01:00:00Z", 0);
        change("Sydney April", AU, 600, "2027-04-03T16:00:00Z", 0);
        change("Sydney October", AU, 600, "2027-10-02T16:00:00Z", 1);
        change("Adelaide April", AU, 570, "2027-04-03T16:30:00Z", 0);
        change("Adelaide October", AU, 570, "2027-10-02T16:30:00Z", 1);
        change("Auckland April", NZ, 720, "2027-04-03T14:00:00Z", 0);
        change("Auckland September", NZ, 720, "2027-09-25T14:00:00Z", 1);
        change("Toronto March 2026", US, -300, "2026-03-08T07:00:00Z", 1);
        change("Berlin March 2029", EU, 60, "2029-03-25T01:00:00Z", 1);
        change("Sydney October 2028", AU, 600, "2028-09-30T16:00:00Z", 1);
        change("Auckland September 2028", NZ, 720, "2028-09-23T14:00:00Z", 1);
        eq("Sydney new year", 1, wanted(AU, 600, at("2027-12-31T13:00:00Z")));
        eq("Auckland new year", 1, wanted(NZ, 720, at("2028-01-01T00:00:00Z")));

        // ---- where the clocks change ----
        city("Toronto", 43.65, -79.38, -300, US, 0, 1);
        city("Montreal", 45.50, -73.57, -300, US, 0, 1);
        city("Thunder Bay", 48.38, -89.25, -300, US, 0, 1);
        city("Halifax", 44.65, -63.57, -240, US, 0, 1);
        city("St. John's", 47.56, -52.71, -210, US, 0, 1);
        city("New York", 40.71, -74.01, -300, US, 0, 1);
        city("Miami", 25.76, -80.19, -300, US, 0, 1);
        city("Detroit", 42.33, -83.05, -300, US, 0, 1);
        city("Chicago", 41.88, -87.63, -360, US, 0, 1);
        city("Houston", 29.76, -95.37, -360, US, 0, 1);
        city("Grand Forks", 47.93, -97.03, -360, US, 0, 1);
        city("International Falls", 48.56, -93.41, -360, US, 0, 1);
        city("Denver", 39.74, -104.99, -420, US, 0, 1);
        city("El Paso", 31.76, -106.49, -420, US, 0, 1);
        city("Gallup", 35.53, -108.74, -420, US, 0, 1);
        city("St. George", 37.10, -113.58, -420, US, 0, 1);
        city("Seattle", 47.61, -122.33, -480, US, 0, 1);
        city("Bellingham", 48.75, -122.48, -480, US, 0, 1);
        city("Las Vegas", 36.17, -115.14, -480, US, 0, 1);
        city("San Diego", 32.72, -117.16, -480, US, 0, 1);
        city("Anchorage", 61.22, -149.90, -540, US, 0, 1);
        city("Window Rock, Navajo Nation", 35.68, -109.06, -420, US, 0, 1);
        city("Kayenta, Navajo Nation", 36.72, -110.25, -420, US, 0, 1);
        city("Chinle, Navajo Nation", 36.15, -109.55, -420, US, 0, 1);
        city("Tuba City, Navajo Nation", 36.135, -111.24, -420, US, 0, 1);
        city("Pinon, Navajo Nation", 36.10, -110.23, -420, US, 0, 1);
        city("Tijuana", 32.50, -117.00, -480, US, 0, 1);
        city("Ciudad Juarez", 31.69, -106.42, -420, US, 0, 1);
        city("Nuevo Laredo", 27.45, -99.53, -360, US, 0, 1);
        city("London", 51.51, -0.13, 0, EU, 0, 1);
        city("Dublin", 53.35, -6.26, 0, EU, 0, 1);
        city("Lisbon", 38.72, -9.14, 0, EU, 0, 1);
        city("Las Palmas", 28.12, -15.43, 0, EU, 0, 1);
        city("Madrid", 40.42, -3.70, 60, EU, 0, 1);
        city("Paris", 48.86, 2.35, 60, EU, 0, 1);
        city("Berlin", 52.52, 13.40, 60, EU, 0, 1);
        city("Oslo", 59.91, 10.75, 60, EU, 0, 1);
        city("Warsaw", 52.23, 21.01, 60, EU, 0, 1);
        city("Rome", 41.90, 12.50, 60, EU, 0, 1);
        city("Athens", 37.98, 23.73, 120, EU, 0, 1);
        city("Bucharest", 44.43, 26.10, 120, EU, 0, 1);
        city("Helsinki", 60.17, 24.94, 120, EU, 0, 1);
        city("Vilnius", 54.69, 25.28, 120, EU, 0, 1);
        city("Nicosia", 35.17, 33.36, 120, EU, 0, 1);
        city("Sydney", -33.87, 151.21, 600, AU, 1, 0);
        city("Port Macquarie", -31.43, 152.91, 600, AU, 1, 0);
        city("Melbourne", -37.81, 144.96, 600, AU, 1, 0);
        city("Hobart", -42.88, 147.33, 600, AU, 1, 0);
        city("Canberra", -35.28, 149.13, 600, AU, 1, 0);
        city("Adelaide", -34.93, 138.60, 570, AU, 1, 0);
        city("Auckland", -36.85, 174.76, 720, NZ, 1, 0);
        city("Dunedin", -45.87, 170.50, 720, NZ, 1, 0);

        // ---- one time all year: always on, or always off, by the zone the driver chose ----
        city("Vancouver", 49.28, -123.12, -480, FIXED - 420, 1, 1);
        city("Vancouver on Mountain", 49.28, -123.12, -420, FIXED - 420, 0, 0);
        city("Victoria", 48.43, -123.37, -480, FIXED - 420, 1, 1);
        city("Prince George", 53.92, -122.75, -480, FIXED - 420, 1, 1);
        city("Creston", 49.10, -116.51, -420, FIXED - 420, 0, 0);
        city("Dawson Creek", 55.76, -120.24, -420, FIXED - 420, 0, 0);
        city("Whitehorse", 60.72, -135.06, -420, FIXED - 420, 0, 0);
        city("Cranbrook", 49.51, -115.77, -420, FIXED - 360, 1, 1);
        city("Golden", 51.30, -116.97, -420, FIXED - 360, 1, 1);
        city("Calgary", 51.05, -114.07, -420, FIXED - 360, 1, 1);
        city("Edmonton on Central", 53.55, -113.49, -360, FIXED - 360, 0, 0);
        city("Yellowknife", 62.45, -114.37, -420, FIXED - 360, 1, 1);
        city("Regina", 50.45, -104.62, -360, FIXED - 360, 0, 0);
        city("Saskatoon on Mountain", 52.13, -106.67, -420, FIXED - 360, 1, 1);
        city("Winnipeg", 49.90, -97.14, -360, FIXED - 300, 1, 1);
        city("Kenora", 49.77, -94.49, -360, FIXED - 300, 1, 1);
        city("Fort Frances", 48.63, -93.42, -360, FIXED - 300, 1, 1);
        city("Atikokan on Eastern", 48.76, -91.62, -300, FIXED - 300, 0, 0);
        city("Phoenix", 33.45, -112.07, -420, FIXED - 420, 0, 0);
        city("Phoenix on Pacific", 33.45, -112.07, -480, FIXED - 420, 1, 1);
        city("Yuma", 32.67, -114.62, -420, FIXED - 420, 0, 0);
        city("Flagstaff", 35.20, -111.65, -420, FIXED - 420, 0, 0);
        city("Page", 36.93, -111.48, -420, FIXED - 420, 0, 0);
        city("Winslow", 35.02, -110.70, -420, FIXED - 420, 0, 0);
        city("Second Mesa, Hopi", 35.82, -110.50, -420, FIXED - 420, 0, 0);
        city("Hotevilla, Hopi", 35.92, -110.67, -420, FIXED - 420, 0, 0);
        city("Honolulu", 21.31, -157.86, -600, FIXED - 600, 0, 0);
        city("San Juan", 18.44, -66.07, -240, FIXED - 240, 0, 0);
        city("Mexico City", 19.43, -99.13, -360, FIXED - 360, 0, 0);
        city("Monterrey", 25.67, -100.31, -360, FIXED - 360, 0, 0);
        city("Chihuahua", 28.63, -106.07, -360, FIXED - 360, 0, 0);
        city("Merida", 20.97, -89.62, -360, FIXED - 360, 0, 0);
        city("Puerto Vallarta", 20.65, -105.22, -360, FIXED - 360, 0, 0);
        city("Cancun", 21.16, -86.85, -300, FIXED - 300, 0, 0);
        city("Hermosillo", 29.07, -110.96, -420, FIXED - 420, 0, 0);
        city("Mazatlan", 23.24, -106.42, -420, FIXED - 420, 0, 0);
        city("La Paz", 24.14, -110.31, -420, FIXED - 420, 0, 0);
        city("Brisbane", -27.47, 153.03, 600, FIXED + 600, 0, 0);
        city("Darwin", -12.46, 130.84, 570, FIXED + 570, 0, 0);
        city("Perth", -31.95, 115.86, 480, FIXED + 480, 0, 0);

        // ---- can't tell: no answer, so the last rule and the switch stay ----
        long t = at("2027-07-15T12:00:00Z");
        eq("no place yet", -1, wanted(NONE, -300, t));
        eq("Tokyo", NONE, place(35.68, 139.69, 540));
        eq("Istanbul", NONE, place(41.01, 28.98, 180));
        eq("Upsala", BORDER, place(49.05, -90.47, -300));
        eq("Shebandowan", BORDER, place(48.62, -90.07, -300));
        eq("Blaine border crossing", BORDER, place(49.002, -122.757, -480));
        eq("Bullhead City bridge", BORDER, place(35.165, -114.572, -480));
        eq("Coolangatta", BORDER, place(-28.17, 153.54, 600));
        eq("Phoenix car in Los Angeles", AWAY, place(34.05, -118.24, -420));
        eq("Toronto car in Regina", AWAY, place(50.45, -104.62, -300));
        eq("Phoenix rule on Eastern", -1, wanted(FIXED - 420, -300, t));
        eq("Phoenix rule on Hawaii", -1, wanted(FIXED - 420, -600, t));

        // ---- clock not set ----
        eq("1970", -1, wanted(US, -300, 0));
        eq("1970 year-round place", -1, wanted(FIXED - 360, -420, 5000));
        eq("factory date 2015", -1, wanted(EU, 0, at("2015-01-01T09:30:00Z")));
        eq("end of 2025", -1, wanted(AU, 600, at("2025-12-31T23:59:59Z")));
        eq("2026", 0, wanted(US, -300, at("2026-01-01T00:00:00Z")));

        System.out.println(n - bad + "/" + n + " daylight saving checks passed");
        if (bad > 0) System.exit(1);
    }
}
