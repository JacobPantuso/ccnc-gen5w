package dev.ccnc.home;

/** Stock's picture names (vehicle settings app, 250818) and mode names as the drive mode popup reads them. */
public final class DriveKindTest {
    private static int bad;
    private static void is(Object want, Object got, String what) { if (!want.equals(got)) { bad++; System.out.println("FAIL " + what + ": " + got + ", not " + want); } }

    public static void main(String[] a) {
        String[][] img = {{"NORMAL", "split_bg_mode_comfort_n_sedan", "split_bg_mode_comport", "", "something_else"},
                {"ECO", "split_bg_mode_eco_sedan_ev", "split_bg_mode_eco_n_suv"}, {"SPORT", "split_bg_mode_sport_sedan", "split_bg_mode_sports_suv_ev"},
                {"SPORT_PLUS", "split_bg_mode_sportplus_sedan_ev", "split_bg_mode_sportsplus_hatch"}, {"SMART", "split_bg_mode_smart_n_sedan"},
                {"CUSTOM", "split_bg_mode_custom_n_1ttruck_ev"}, {"N", "split_bg_mode_nmode_n_suv_ev"}, {"GT", "split_bg_gtmode_suv"},
                {"SNOW", "split_bg_mode_snow_sedan_ev", "split_bg_trmode_snow_n_suv", "split_bg_trmode_deepsnow_n_hatch", "split_bg_mode_terrain_snow"},
                {"MUD", "split_bg_trmode_mud_n_mpv", "split_bg_mode_terrain_mud"}, {"SAND", "split_bg_trmode_sand_n_suv", "split_bg_mode_terrain_sand"}};
        for (String[] r : img) for (int i = 1; i < r.length; i++) is(r[0], DriveKind.of(r[i]).name(), r[i]);
        is("NORMAL", DriveKind.of(null).name(), "no picture");
        is(true, DriveKind.N.logo("Standard") && DriveKind.CUSTOM.logo("Custom 1") && DriveKind.CUSTOM.logo("Custom 2"), "N logo");
        is(false, DriveKind.N.logo("N") || DriveKind.N.logo("") || DriveKind.CUSTOM.logo("Custom") || DriveKind.SPORT.logo("Sport"), "no N logo");
        is(true, DriveKind.terrain("split_bg_trmode_mud_n_suv") && DriveKind.terrain("split_bg_mode_terrain_snow") && !DriveKind.terrain("split_bg_mode_snow_sedan_ev") && !DriveKind.terrain(null), "terrain");
        String[][] names = {{"NORMAL", "Normal"}, {"SPORT+", "Sport+"}, {"N", "N"}, {"GT", "GT"}, {"DEEP SNOW", "Deep Snow"}, {"Comfort", "Comfort"}, {" ECO ", "Eco"}, {"", ""}, {"\uC5D0\uCF54", "\uC5D0\uCF54"}};
        for (String[] n : names) is(n[1], DriveKind.title(n[0]), n[0]);
        is("", DriveKind.title(null), "no name");
        String[][] bodies = {{"SEDAN", "split_bg_mode_eco_n_sedan_ev", "split_bg_mode_nmode_n_sedan", "split_bg_trmode_mud_sedan"}, {"HATCH", "split_bg_mode_sport_n_hatch_ev", "split_bg_trmode_snow_hatch"},
                {"SUV", "split_bg_mode_comfort_suv", "split_bg_trmode_auto_n_suv", "split_bg_trmode_deepsnow_suv"}, {"WAGON", "split_bg_mode_snow_wagon", "split_bg_trmode_sand_wagon"},
                {"MPV", "split_bg_mode_smart_mpv_ev"}, {"TRUCK", "split_bg_mode_custom_n_1ttruck_ev", "split_bg_mode_snow_1ttruck"}, {"PICKUP", "split_bg_mode_eco_ptruck"}};
        for (String[] r : bodies) for (int i = 1; i < r.length; i++) is(r[0], DriveBody.of(r[i], "wp_daudioplus_ceev_us", 1).name(), r[i]);
        is(DriveBody.PICKUP, DriveBody.of("split_bg_mode_sport_n_sedan", "wp_daudioplus_nx4ob_us", 1), "Santa Cruz");
        is(DriveBody.SUV, DriveBody.of("split_bg_mode_sport_n_suv", "wp_daudioplus_nx4_us", 3), "Tucson");
        DriveBody[] types = {DriveBody.SUV, DriveBody.SUV, DriveBody.HATCH, DriveBody.SUV, DriveBody.MPV, DriveBody.WAGON, DriveBody.SUV};
        for (int i = 0; i < types.length; i++) is(types[i], DriveBody.of("split_bg_mode_terrain_mud", "", i), "no body in the name, type " + i);
        is(DriveBody.SEDAN, DriveBody.of(null, null, 0), "nothing known");
        for (DriveBody b : DriveBody.values()) {   // a shape the scene can draw: nose to tail, on its wheels, inside the picture
            is(true, b.nose() > b.front + b.wheel && b.end() < b.rear - b.wheel && b.nose() < 2.3f && b.end() > -2.4f && b.height() < 2, b + " fits");
            for (int i = 2; i < b.top.length - 1; i++) is(true, b.top[i][0] < b.top[i - 1][0] && b.top[i][1] > b.sill && b.top[i][2] <= b.half, b + " row " + i);
            is(true, Math.abs(b.at(b.top[4][0], 1) - b.top[4][1]) < 0.001f, b + " height at a corner");
        }
        System.out.println(bad == 0 ? "drive kinds ok" : bad + " failed");
        if (bad > 0) System.exit(1);
    }
}
