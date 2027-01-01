package dev.ccnc.home;

import java.util.Locale;

/** A drive mode as the popup draws it. Told apart by the picture stock would have shown, the same in every language. */
enum DriveKind {
    NORMAL("Normal", 0, 5f), ECO("Eco", 0xFF3DDC84, 3f), SPORT("Sport", 0xFFFF3B3B, 15f), SPORT_PLUS("Sport+", 0xFFFF6A1F, 20f),
    SMART("Smart", 0xFF35D6C3, 5f), CUSTOM("Custom", 0xFFA48BFF, 6f), N("N", 0xFF6FB7FF, 20f), GT("GT", 0xFFB6E32B, 20f),
    SNOW("Snow", 0xFFBFE6FF, 2.5f), MUD("Mud", 0xFFB8824F, 4f), SAND("Sand", 0xFFF2C063, 5f);

    /** Shown when the car sends no name. */
    final String label;
    /** 0: the theme's accent. */
    final int color;
    /** How fast the road runs, metres a second. */
    final float speed;

    DriveKind(String label, int color, float speed) { this.label = label; this.color = color; this.speed = speed; }

    /** {@code img}: stock's picture name, such as split_bg_mode_eco_n_sedan_ev or split_bg_trmode_deepsnow_suv. Unknown: NORMAL. */
    static DriveKind of(String img) {
        String s = img == null ? "" : img.toLowerCase(Locale.US);
        if (s.contains("gtmode")) return GT;
        if (s.contains("mode_nmode")) return N;
        if (s.contains("snow")) return SNOW;
        if (s.contains("_mud")) return MUD;
        if (s.contains("_sand")) return SAND;
        if (s.contains("mode_sportplus") || s.contains("mode_sportsplus")) return SPORT_PLUS;
        if (s.contains("mode_sport")) return SPORT;
        if (s.contains("mode_eco")) return ECO;
        if (s.contains("mode_smart")) return SMART;
        if (s.contains("mode_custom")) return CUSTOM;
        return NORMAL;
    }

    /** An N mode the car names without the N: "Standard", or Custom with a number, which only N cars have. {@code title}: from {@link #title}. */
    boolean logo(String title) { return title.length() > 0 && !title.startsWith("N") && (this == N || this == CUSTOM && title.matches(".* [12]")); }

    /** A terrain mode, which stock titles apart from the drive modes. */
    static boolean terrain(String img) { return img != null && (img.contains("_trmode_") || img.contains("_terrain_")); }

    /** The car's own name for the mode ("NORMAL", "COMFORT", "SPORT+"), with ccNC's capitals; one or two letters (N, GT) stay. */
    static String title(String car) {
        String s = car == null ? "" : car.trim();
        if (!s.equals(s.toUpperCase(Locale.getDefault()))) return s;
        StringBuilder b = new StringBuilder();
        for (String w : s.split(" ")) {
            if (b.length() > 0) b.append(' ');
            b.append(w.length() < 3 ? w : w.substring(0, 1) + w.substring(1).toLowerCase(Locale.getDefault()));
        }
        return b.toString();
    }
}
