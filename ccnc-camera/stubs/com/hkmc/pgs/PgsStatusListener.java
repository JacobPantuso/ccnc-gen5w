package com.hkmc.pgs;

/**
 * Compile-only stub of the car's com.hkmc.pgs.PgsStatusListener (framework automotive.jar, on the boot class path).
 * build.sh compiles against it and never puts it in the APK; the car's own class is used at run time. Only the
 * callbacks ccNC Camera overrides are here, with the signatures the stock camera app (HKMC_RearCamera) overrides.
 */
public abstract class PgsStatusListener {
    public PgsStatusListener() { }
    public void onDoorStatus(int status) { }
    public void onRspaInfoChanged(int info, int value) { }
    public void onVehicleWarningStatus(int type, int status) { }
    public void onRearViewStatusChanged(boolean on) { }
    public void onRVMViewStatusChanged(int mode) { }
}
