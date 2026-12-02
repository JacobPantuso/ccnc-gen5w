package ccnc.hda;

import android.util.Log;

import java.lang.reflect.Method;

/**
 * ccNC HDA road profile for the stock Gen5W navigation (com.mnsoft.navi).
 *
 * The navigation engine tells the car's driver-assistance controller what kind of road the car is on through the
 * ADASIS v2 segment messages (functional road class and form of way) and, on NSCC cars, the road and link class in
 * SCC_HU_Navi_P. Highway Driving Assist only offers itself when that data says "controlled-access highway". These
 * hooks run on the data just before the navigation hands it to the cluster service, and in mode "on" replace the road
 * class fields with the configured highway values. Nothing else is changed: speed limits, curvature, lanes, the
 * driver's hands-on and attention checks, and every other ADAS input stay as the car and the map report them.
 *
 * Settings are system properties, re-read every 2 seconds, so they take effect without a restart:
 *   persist.ccnc.hda.mode      off | log | on       default on (log = watch only, change nothing)
 *   persist.ccnc.hda.frc       0..7                 functional road class to send in mode on, default 1
 *   persist.ccnc.hda.fow       0..15                form of way to send in mode on, default 1
 *   persist.ccnc.hda.v23       0 | 1                also rewrite ADASIS v2.3 segment frames, default 0
 *   persist.ccnc.hda.scc_road  -1 | 0..15           SCC_HU_Navi_P curRoadClass in mode on, default -1 (leave)
 *   persist.ccnc.hda.scc_link  -1 | 0..15           SCC_HU_Navi_P curLinkClass in mode on, default -1 (leave)
 *
 * Every method here swallows everything it throws: the navigation must never fail because of this class.
 */
public final class Hda {
    private Hda() {}

    static final String TAG = "ccncHDA";

    static final int OFF = 0, LOG = 1, ON = 2;

    // fnCodes of message.a.e([BI)V
    static final int STD_SEG = 0x6e, STD_SEG_SPEED5 = 0x7b, V23_SEG = 0x32, V23_SEG_SUB = 0x38;
    // types of message.a.a(I[I[D[String)V (ADAS 2.0, decoded ints)
    static final int V2_SEG = 0x17d5, V2_SEG_SUB = 0x17d8;

    static volatile long next;
    static volatile int mode = ON, frc = 1, fow = 1, v23 = 0, sccRoad = -1, sccLink = -1;
    static Method get;

    // last values logged per channel, so the log shows changes, not every frame
    static final int[] last = new int[8];
    // frames seen per channel (std, v2.3, v2, scc) and the last stock road class / form of way per channel, for the
    // heartbeat: change-only lines can all scroll out of a short logcat, the heartbeat lands in any 10 s window
    static final int[] seen = new int[4], lastFrc = new int[4], lastFow = new int[4];
    static long beat;
    static { for (int i = 0; i < last.length; i++) last[i] = Integer.MIN_VALUE; }

    static void load() {
        long now = System.currentTimeMillis();
        if (now < next) return;
        next = now + 2000;
        String m = prop("persist.ccnc.hda.mode", "on");
        mode = "log".equals(m) ? LOG : "off".equals(m) ? OFF : ON;
        frc = num("persist.ccnc.hda.frc", 1, 0, 7);
        fow = num("persist.ccnc.hda.fow", 1, 0, 15);
        v23 = num("persist.ccnc.hda.v23", 0, 0, 1);
        sccRoad = num("persist.ccnc.hda.scc_road", -1, -1, 15);
        sccLink = num("persist.ccnc.hda.scc_link", -1, -1, 15);
    }

    static String prop(String k, String d) {
        try {
            if (get == null) get = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            String v = (String) get.invoke(null, k, d);
            return v == null || v.length() == 0 ? d : v.trim();
        } catch (Throwable t) {
            return d;
        }
    }

    static int num(String k, int d, int lo, int hi) {
        try {
            int v = Integer.parseInt(prop(k, Integer.toString(d)));
            return v < lo || v > hi ? d : v;
        } catch (Throwable t) {
            return d;
        }
    }

    static void note(int slot, int key, String msg) {
        if (last[slot] == key) return;
        last[slot] = key;
        Log.i(TAG, msg);
    }

    static int frames; // every frame message.a.e([BI)V dispatches, segment or not

    static void count(int ch, int c, int w) {
        seen[ch]++;
        lastFrc[ch] = c;
        lastFow[ch] = w;
        tick();
    }

    static void tick() {
        long now = System.currentTimeMillis();
        if (now - beat < 10000) return;
        beat = now;
        String[] n = {"std", "v2.3", "v2", "scc"};
        StringBuilder b = new StringBuilder("beat frames=").append(frames).append(" mode=").append(mode == ON ? "on" : mode == LOG ? "log" : "off")
                .append(" frc=").append(frc).append(" fow=").append(fow).append(" v23=").append(v23);
        for (int i = 0; i < 4; i++) {
            b.append(' ').append(n[i]).append('=').append(seen[i]);
            if (seen[i] > 0) b.append('(').append(lastFrc[i]).append('/').append(lastFow[i]).append(')');
        }
        Log.i(TAG, b.toString());
    }

    static String hex(byte[] d) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < d.length && i < 16; i++) {
            int x = d[i] & 0xff;
            b.append(Character.forDigit(x >> 4, 16)).append(Character.forDigit(x & 15, 16));
        }
        return b.toString();
    }

    /**
     * Hook at the top of message.a.e([BI)V, the dispatcher for the standard and v2.3 ADASIS frames. The frame is
     * the 8-byte ADASIS v2 CAN segment: byte0 bits 0-2 message type (2 = segment), byte3 bits 2-4 functional road
     * class, byte3 bits 5-7 + byte4 bit 0 form of way (the layout message.a.p([B)V decodes).
     */
    public static void std(byte[] d, int fn) {
        try {
            frames++;
            boolean v23seg = fn == V23_SEG || fn == V23_SEG_SUB;
            load();
            if (mode == OFF) return;
            tick();
            if (!(fn == STD_SEG || fn == STD_SEG_SPEED5 || v23seg) || d == null || d.length < 8) return;
            int type = d[0] & 7;
            int c = (d[3] >> 2) & 7;
            int w = ((d[3] >> 5) & 7) | ((d[4] & 1) << 3);
            int built = (d[6] >> 4) & 3, div = (d[6] >> 2) & 3;
            int slot = v23seg ? 1 : 0;
            count(slot, c, w);
            note(slot, (fn << 16) | (type << 12) | (c << 8) | (w << 4) | (built << 2) | div,
                    (v23seg ? "v2.3" : "std") + " seg fn=0x" + Integer.toHexString(fn) + " type=" + type + " frc=" + c
                            + " fow=" + w + " builtUp=" + built + " divided=" + div + " raw=" + hex(d)
                            + (mode == ON && (!v23seg || v23 == 1) && type == 2 ? " -> frc=" + frc + " fow=" + fow : ""));
            if (mode != ON || type != 2) return;
            if (v23seg && (v23 != 1 || d.length != 8)) return;
            d[3] = (byte) ((d[3] & ~0xfc) | ((frc & 7) << 2) | ((fow & 7) << 5));
            d[4] = (byte) ((d[4] & ~1) | ((fow >> 3) & 1));
        } catch (Throwable t) {
            // never break the navigation
        }
    }

    /** Hook at the top of message.a.a(I[I[D[String)V (ADAS 2.0). Segment ints: [5] road class, [7] form of way. */
    public static void v2(int type, int[] a) {
        try {
            if ((type != V2_SEG && type != V2_SEG_SUB) || a == null || a.length < 8) return;
            load();
            if (mode == OFF) return;
            count(2, a[5], a[7]);
            note(2, (type << 16) | (a[5] << 8) | a[7], "v2 seg type=0x" + Integer.toHexString(type) + " frc=" + a[5]
                    + " fow=" + a[7] + " speedLimit=" + a[6] + (mode == ON ? " -> frc=" + frc + " fow=" + fow : ""));
            if (mode != ON) return;
            a[5] = frc;
            a[7] = fow;
        } catch (Throwable t) {
            // never break the navigation
        }
    }

    /** Hook in NativeCall.updateSCCData: returns the curRoadClass to send (link is logged with it). */
    public static int sccRoad(int road, int link) {
        try {
            load();
            if (mode == OFF) return road;
            int out = mode == ON && sccRoad >= 0 ? sccRoad : road;
            count(3, road, link);
            note(3, (road << 8) | link, "scc roadClass=" + road + " linkClass=" + link
                    + (out != road ? " -> roadClass=" + out : ""));
            return out;
        } catch (Throwable t) {
            return road;
        }
    }

    /** Hook in NativeCall.updateSCCData: returns the curLinkClass to send. */
    public static int sccLink(int link) {
        try {
            return mode == ON && sccLink >= 0 ? sccLink : link;
        } catch (Throwable t) {
            return link;
        }
    }
}
