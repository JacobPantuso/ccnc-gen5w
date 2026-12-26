package com.hkmc.micom;

/**
 * Compile-only stub of the car's com.hkmc.micom.SystemListener (framework automotive.jar, on the boot class path; it
 * extends ISystemListener.Stub there). build.sh compiles against it and never puts it in the APK; the car's own class
 * is used at run time. Only the callback ccNC Camera overrides is here, with the signature the stock camera app's
 * AvmMode overrides (its "isGearR").
 */
public class SystemListener {
    public SystemListener() { }
    public void onReverseStatus(boolean on) { }
}
