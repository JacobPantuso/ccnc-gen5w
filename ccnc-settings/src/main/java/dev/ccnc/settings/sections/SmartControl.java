package dev.ccnc.settings.sections;

/**
 * Which stock-table settings ccNC changes through the stock app's smart-control receiver (SCONTROL_SET_REQ). Upstream
 * sends every item it lists ("not tested on car"); on the Creta Electric this fork sends only the items below and delegates other edits to the stock screen.
 *
 * <p>Each item is changed by the stock app itself: its receiver (com.android.vehiclesettings provider.l, SET for
 * type 678) maps the keyID and statusValue 0/1 to the same helper its own screen calls. For these items that is
 * ClusterUtils -> util.a.setCluster_* -> USMManager -> IUSMService.setCluster_*, with off = 1 and on = 2, plus the
 * stock profile broadcast. Plain Java: ccnc-settings/test checks every row against the car's own stock app and
 * framework (key -> stock helper -> USM method, and the must-fail controls).
 *
 * <ul>
 * <li>A: confirmed on the car. Cluster > Welcome sound: the stock screen's setCluster_WelcomeSound 1 off / 2 on, seen
 *     as USM_Cluster_SET_Content_Vol_C_REQ (read test 26 Nov, steps 16/17).</li>
 * <li>B: same stock helper family, USM message and encoding as the A item (cluster content on/off). The car reports
 *     each as fitted (USM Cluster_WiperLightsDisplay 2, Cluster_TrafficInfo 2, Cluster_IcyRoadWarning 2). Labelled
 *     guesses: the next drive log shows each as "[SND] FUNC : [USM_Cluster_SET_Content..." when changed.</li>
 * </ul>
 * The wireless charging pad switches also have a checked receiver path. Other table items are not
 * sent through this interface.
 */
final class SmartControl {
    private SmartControl() {}

    static final String VEHICLE = "com.android.vehiclesettings";

    /** {package, keyID, stock helper the receiver calls, the IUSMService method it ends in, class}. */
    static final String[][] WRITABLE = {
            {VEHICLE, "30533", "ClusterUtils.lH", "setCluster_WelcomeSound", "A"},
            {VEHICLE, "30527", "ClusterUtils.lC", "setCluster_WiperLightsDisplay", "B"},
            {VEHICLE, "30528", "ClusterUtils.lD", "setCluster_TrafficInfo", "B"},
            {VEHICLE, "30530", "ClusterUtils.lE", "setCluster_IcyRoadWarning", "B"},
    };

    /** True when ccNC may change this stock-table item (keyID of the stock app pkg). Other cars: upstream (all). */
    static boolean writable(String pkg, int key) {
        if (!dev.ccnc.common.Creta.is()) return true;
        // 260902 provider.l CONVENIENCE maps 0/1 to 1/2 via ConvenienceUtils.pG (front) or pH (rear).
        // The table has two front variants. Only switches with a live binary answer are offered.
        if (VEHICLE.equals(pkg) && (key == 30957 || key == 30968 || key == 30958)) return true;
        String k = String.valueOf(key);
        for (String[] w : WRITABLE) if (w[0].equals(pkg) && w[1].equals(k)) return true;
        return false;
    }
}
