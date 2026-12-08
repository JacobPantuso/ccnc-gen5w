package dev.ccnc.common;

import java.io.File;

/**
 * How ccNC was installed on this unit.
 *
 *   NEMESIS package (ccnc.gen5w)   the LivePatch steps change the car's own apps; root through the NEMESIS CLI.
 *   HMG-API mod (ccnc-gen5w)       the apps, the notification listener and ccNC's root service (RootServer). The
 *                                  changes to the car's own apps wait for HMG-API hook points, so those steps are
 *                                  off. The mod's root service writes {@link #MARK} = "hmgapi" at every start; the
 *                                  NEMESIS package removes it.
 */
public final class Backend {
    private Backend() {}

    public static final String MARK = "/data/ccnc/backend";
    static final String NEMESIS_CLI = "/system/xbin/nemesis";

    /** ccNC runs as an HMG-API mod. */
    public static boolean hmgapi() {
        String r = DevMenu.read(MARK);
        return r != null && r.trim().equals("hmgapi");
    }

    /** NEMESIS is on the unit (HMG-API can be installed without it). */
    public static boolean nemesis() { return new File(NEMESIS_CLI).exists(); }
}
