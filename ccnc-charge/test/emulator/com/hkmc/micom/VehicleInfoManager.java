package com.hkmc.micom;

import android.content.Context;
import android.content.Intent;

/** The made-up car's ambient light (glow.sh): hands everything to the stand-in settings app, which is the light. */
public class VehicleInfoManager {
    private final Context c;
    public VehicleInfoManager(Context c) { this.c = c; }
    private Intent to(String what) { return new Intent("test.LIGHT").setPackage("com.android.vehiclesettings").putExtra("what", what); }
    public void requestSMLStatus() { c.sendBroadcast(to("status")); }
    public void setSMLConfiguration(int mode, int v) { c.sendBroadcast(to("bright").putExtra("mode", mode).putExtra("v", v)); }
    public void setSMLRGB(byte[] r, byte[] g, byte[] b) { c.sendBroadcast(to("rgb").putExtra("rgb", new byte[]{r[0], r[1], g[0], g[1], b[0], b[1]})); }
}
