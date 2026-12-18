package dev.ccnc.common;

public final class VoiceVehicle {
    public static final boolean HMG_API = false;
    private VoiceVehicle() {}
    public static boolean parked() { return false; }
    public static boolean ambient(int colour) { return false; }

    public static boolean seat(String seat, int state, int option) { return false; }
    public static boolean wheel(boolean on) { return false; }
}
