package com.hkmc.hev;

import java.io.BufferedReader;
import java.io.FileReader;

/** The made-up car's battery values for the emulator (run.sh), only ever in its test build. Files: one number each. */
public class HEVManager {
    public HEVManager(android.content.Context c) { }

    public int getHEVStatus(int flag) throws Exception {
        switch (flag) {
            case 0x19: return awake() ? read("soc") : 255;
            case 0x23: return 160;
            case 0x22: return 180;
            case 0x15: return read("left");
            case 0x9: return read("ig3") == 1 ? 272 : 0;   // the car gives no range until IG3 is on
            case 0xc: return 2;
            case 0x35: return 38700;
            case 0x28: return read("fast");
            case 0x1c: return read("ac");
            case 0x1b: return new java.io.File("/data/local/tmp/car/l1").exists() ? read("l1") : 0;
            default: return 0;
        }
    }

    private static boolean awake() throws Exception { return read("awake") == 1; }

    private static int read(String f) throws Exception {
        BufferedReader r = new BufferedReader(new FileReader("/data/local/tmp/car/" + f));
        try { return Integer.parseInt(r.readLine().trim()); } finally { r.close(); }
    }
}
