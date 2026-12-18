package dev.ccnc.settings.sections;

/** Creta 260902 EV3 ssearch.b, type 16. Never send a charge limit through SCONTROL. */
final class EvPolicy {
    static int percent(String raw) {
        try {
            double value = Double.parseDouble(raw);
            return value >= 50 && value <= 100 && value % 10 == 0 ? (int) value : -1;
        } catch (NumberFormatException | NullPointerException e) { return -1; }
    }

    static boolean choice(int key, int option) {
        switch (key) {
            case 10002: return option >= 20014 && option <= 20016; // AC current
            case 10007: return option >= 20017 && option <= 20019; // connector locking
            case 10008: return option >= 20020 && option <= 20023; // voice
            default: return false;
        }
    }
}
