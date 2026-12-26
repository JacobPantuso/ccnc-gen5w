package dev.ccnc.climate;

/**
 * Relative front-panel protocol on SU2IEV 260902. A tap is measured against the displayed state
 * immediately before the edit, never the vehicle's possibly delayed echo of an earlier tap.
 * Kept independent of Android and the transport so other vehicles can test a profile first.
 */
final class FrontPanel {
    private FrontPanel() {}

    private static final int[] BASIC = {1, 2};
    private static final int[] FOUR = {1, 2, 3, 4};
    private static final int[] SIX = {1, 2, 3, 4, 10, 7};
    private static final int[] SEVEN = {1, 2, 3, 4, 10, 7, 9};

    static int[] modes(int type) {
        return type == 0 ? FOUR : type == 1 ? SIX : type == 2 ? SEVEN : BASIC;
    }

    static void decode(Climate.State state, int[] parcel) {
        state.frontReady = parcel.length >= 61 && parcel[0] == 1 && binary(parcel[7]);
        state.autoKnown = state.frontReady && binary(parcel[6]);
        state.heatKnown = state.frontReady && binary(parcel[60]);
        // ArClnIND uses 1 for off. Commands use 1 for on.
        state.airCleanKnown = state.frontReady && parcel.length > 75 && (parcel[75] == 1 || parcel[75] == 2);
        state.airClean = state.airCleanKnown && parcel[75] == 2;
    }

    private static boolean binary(int value) { return value == 0 || value == 1; }

    static boolean automatic(Climate.State s) {
        return s.frontMtc == 0 && s.autoKnown;
    }

    static final class Request {
        final int control, value;
        Request(int control, int value) { this.control = control; this.value = value; }
    }

    static Request change(Climate.State a, Climate.State b) {
        if (!a.fromVehicle || !b.fromVehicle || !a.frontReady || !b.frontReady) return null;
        if (a.power && !b.power) return new Request(0x33, 1);
        if (b.autoCycle || (!a.auto && b.auto))
            return automatic(a) ? new Request(8, 1) : null;
        if (a.blower != b.blower && b.blower >= 1 && b.blower <= 8)
            return new Request(4, b.blower > a.blower ? 1 : 2);
        if (a.ccMode != b.ccMode && a.modeKnown) {
            for (int m : modes(a.modeType)) if (b.ccMode == m) return new Request(6, m);
            return null;
        }
        if (a.heat != b.heat)
            return a.heatAvail && a.heatKnown ? new Request(0x30, b.heat ? 1 : 0) : null;
        if (a.airClean != b.airClean)
            return a.airCleanSupported && a.airCleanKnown ? new Request(7, b.airClean ? 1 : 0) : null;
        if (a.ac != b.ac) return new Request(9, b.ac ? 1 : 0);
        // A passenger temperature tap unlinks SYNC and ends Driver Only in the vehicle.
        // Sending those side effects separately interferes with the stock controller.
        if (a.driverTemp != b.driverTemp) return new Request(0x32, b.driverTemp > a.driverTemp ? 1 : 2);
        if (b.dual && a.passengerTemp != b.passengerTemp)
            return new Request(0x31, b.passengerTemp > a.passengerTemp ? 1 : 2);
        if (a.dual != b.dual) return new Request(0x16, b.dual ? 1 : 2);
        if (a.driverOnlyAvail && a.driverOnly != b.driverOnly)
            return new Request(0x18, b.driverOnly ? 1 : 0);
        return null;
    }
}
