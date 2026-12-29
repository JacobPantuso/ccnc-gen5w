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
        is(true, DriveKind.terrain("split_bg_trmode_mud_n_suv") && DriveKind.terrain("split_bg_mode_terrain_snow") && !DriveKind.terrain("split_bg_mode_snow_sedan_ev") && !DriveKind.terrain(null), "terrain");
        String[][] names = {{"NORMAL", "Normal"}, {"SPORT+", "Sport+"}, {"N", "N"}, {"GT", "GT"}, {"DEEP SNOW", "Deep Snow"}, {"Comfort", "Comfort"}, {" ECO ", "Eco"}, {"", ""}, {"\uC5D0\uCF54", "\uC5D0\uCF54"}};
        for (String[] n : names) is(n[1], DriveKind.title(n[0]), n[0]);
        is("", DriveKind.title(null), "no name");
        System.out.println(bad == 0 ? "drive kinds ok" : bad + " failed");
        if (bad > 0) System.exit(1);
    }
}
