package com.hkmc.bcm;

/** The made-up car's ignition (glow.sh). */
public class BCMManager {
    public BCMManager(android.content.Context c) { }
    public boolean getIGNStatus() throws Exception {
        java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/data/local/tmp/car/ign"));
        try { return r.readLine().trim().equals("true"); } finally { r.close(); }
    }
}
