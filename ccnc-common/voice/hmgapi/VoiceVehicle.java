package dev.ccnc.common;

import hmgapi.client.HmgApi;

/** Build-selected vehicle adapter. Commands run on the caller’s worker thread. */
public final class VoiceVehicle {
    public static final boolean HMG_API = true;
    private VoiceVehicle() {}

    private static boolean parked() {
        try { return "1".equals(HmgApi.connect().vehicle("gear.park").get("gear.park")); }
        catch (Exception e) { return false; }
    }

    public static boolean ambient(int colour) {
        try {
            HmgApi api = HmgApi.connect();
            if (!parked() || !api.command("ambient_light", "owner_change", "release").startsWith("ok owner_change release")) return false;
            String hex = String.format(java.util.Locale.US, "%06x", colour & 0xffffff);
            if (!parked()) return false;
            String reply = api.command("ambient_light", "color", hex);
            // The service can quantize a voice swatch to the car's palette. This confirms dispatch only.
            return ("ok color " + hex).equals(reply)
                    || reply.matches("ok color [0-9a-f]{6} " + java.util.regex.Pattern.quote("(the car's nearest to " + hex + ")"));
        } catch (Exception e) { return false; }
    }

    // Seat steps use the car's reported state. Both HMG commands share step 2 (off).
    public static boolean seat(String seat, int state, int option) {
        boolean rear = "rear_left".equals(seat) || "rear_right".equals(seat);
        if (!rear && !"driver".equals(seat) && !"passenger".equals(seat)) return false;
        if (state < 2 || state > 8 || option < 1 || option > 6) return false;
        boolean heat = state >= 6 || (state == 2 && option != 3 && option != 4);
        if (heat ? (option == 3 || option == 4) : (rear || option < 3)) return false;
        int level = state == 2 ? 0 : state - (heat ? 5 : 2);
        if (level == 2 && (option & 1) != 0) return false;
        String value = level == 0 ? "off" : level == 1 ? "low" : level == 2 ? "medium" : "high";
        try {
            String result = HmgApi.connect().command(heat ? "seat_heat" : "seat_vent", seat, value);
            return ("ok " + seat + " seat " + (heat ? "heat " : "ventilation ") + value).equals(result);
        } catch (Exception unavailable) { return false; }
    }

    public static boolean wheel(boolean on) {
        String value = on ? "on" : "off";
        try {
            return ("ok wheel heat " + value).equals(HmgApi.connect().command("wheel_heat", value));
        } catch (Exception unavailable) { return false; }
    }
}
