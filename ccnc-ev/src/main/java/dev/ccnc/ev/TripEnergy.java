package dev.ccnc.ev;

import java.util.Locale;

/** Consumption bars partition positive loads. Only the trip balance includes a motor credit. */
final class TripEnergy {
    final long usedWh, netWh;
    final String drive, title, amount;

    TripEnergy(EvData.Snapshot s) {
        boolean known = s.hasMotorHistory() || s.whDrive >= 0;
        long aux = (long) Math.max(0, s.whClimate) + Math.max(0, s.whElec) + Math.max(0, s.whBatt);
        usedWh = aux + Math.max(0, s.whDrive);
        netWh = aux + (known ? s.whDrive : 0);
        drive = known ? format(s.whDrive) : "--";
        boolean complete = s.whClimate >= 0 && s.whElec >= 0 && s.whBatt >= 0;
        title = netWh >= 0 ? "Energy Used" : complete ? "Energy Gained" : "Reported Gain";
        amount = known || usedWh > 0 ? format(Math.abs(netWh)) : "--";
    }

    static String kwh(int wh) {
        return wh < 0 ? "--" : format(wh);
    }

    private static String format(long wh) {
        long size = Math.abs(wh);
        String pattern = size > 0 && size < 5 ? "%.3f" : size < 10000 ? "%.2f" : "%.1f";
        return String.format(Locale.US, pattern, wh / 1000.0);
    }
}
