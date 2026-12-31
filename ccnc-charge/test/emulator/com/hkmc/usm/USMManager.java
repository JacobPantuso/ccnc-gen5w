package com.hkmc.usm;

import android.content.Context;
import android.content.Intent;

/** The made-up car's lower light zone (glow.sh): always aa,bb,cc when asked, as the test's owner has it. */
public class USMManager {
    private final Context c;
    public USMManager(Context c) { this.c = c; }
    public int getDualLight_BottomRed() { return 0xaa; }
    public int getDualLight_BottomGreen() { return 0xbb; }
    public int getDualLight_BottomBlue() { return 0xcc; }
    public void setDualLightALL(int mode, int r, int g, int b) {
        c.sendBroadcast(new Intent("test.LIGHT").setPackage("com.android.vehiclesettings").putExtra("what", "lower")
                .putExtra("rgb", Integer.toHexString(r) + "," + Integer.toHexString(g) + "," + Integer.toHexString(b)));
    }
}
