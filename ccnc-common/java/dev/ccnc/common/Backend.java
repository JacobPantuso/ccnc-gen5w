package dev.ccnc.common;

import java.io.File;

/**
 * How ccNC was installed on this unit.
 *
 *   NEMESIS package (ccnc.gen5w)   the LivePatch steps change the car's own apps; root through the NEMESIS CLI.
 *   HMG-API mod (ccnc-creta)       hooks replace the LivePatch steps. The root service
 *                                  writes {@link #MARK} = "hmgapi" at every start.
 *                                  The NEMESIS package removes it.
 */
public final class Backend {
    private Backend() {}

    public static final String MARK = "/data/ccnc/backend";
    static final String NEMESIS_CLI = "/system/xbin/nemesis";

    // The package builder includes HmgMod in every HMG APK. It is present
    // before setup writes MARK, including while the root service restarts.
    private static final boolean MOD_BUILD = modBuild();
    private static boolean modBuild() {
        try {
            Class.forName("dev.ccnc.common.HmgMod", false, Backend.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException standalone) {
            return false;
        }
    }

    /** Older HMG builds used only the runtime marker. */
    public static boolean hmgapi() {
        if (MOD_BUILD) return true;
        String r = DevMenu.read(MARK);
        return r != null && r.trim().equals("hmgapi");
    }

    /** NEMESIS is on the unit (HMG-API can be installed without it). */
    public static boolean nemesis() { return new File(NEMESIS_CLI).exists(); }
}
