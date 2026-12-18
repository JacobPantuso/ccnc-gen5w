package dev.ccnc.common;

import hmgapi.client.HmgApi;

/** Only called by signed, ordered Voice commands, off the main thread. */
public final class VoiceVehicle {
    private VoiceVehicle() {}

    public static boolean parked() {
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
}
