package dev.ccnc.ev;

public final class RegenTest {
    public static void main(String[] args) {
        EvData.Snapshot s = new EvData.Snapshot();
        // Creta Electric, CAN generation 0, braking sample.
        for (int recovered : new int[]{1503, 1506, 1509, 1519, 1532}) {
            s.readMotorHistory(new int[]{3759, recovered, 150, 0});
            assert s.whDrive == 3759 - recovered && s.whRegen == recovered;
            assert s.regenShare(s.whDrive + 150) == recovered / 3909f;
        }
        s.readMotorHistory(new int[]{1000, 1300, 100, 5});
        s.whClimate = 100;
        s.whElec = 50;
        s.whBatt = 50;
        TripEnergy trip = new TripEnergy(s);
        assert trip.drive.equals("-0.30") && trip.usedWh == 200;
        assert trip.title.equals("Energy Gained") && trip.amount.equals("0.10");
        assert Math.round(100 * s.regenShare(trip.usedWh)) == 108;
        s.whBatt = -1;
        assert new TripEnergy(s).title.equals("Reported Gain");
        s.whBatt = 150;
        trip = new TripEnergy(s);
        assert trip.netWh == 0 && trip.amount.equals("0.00") && s.regenShare(trip.usedWh) == 1;
        s.whBatt = 200;
        trip = new TripEnergy(s);
        assert trip.title.equals("Energy Used") && trip.amount.equals("0.05");
        s.whClimate = s.whElec = s.whBatt = 0;
        s.readMotorHistory(new int[]{0, 1, 0, 0});
        trip = new TripEnergy(s);
        assert trip.drive.equals("-0.001") && trip.amount.equals("0.001");
        assert s.regenShare(trip.usedWh) < 0;
        s.readMotorHistory(new int[]{100, 120, 0, 0});
        assert s.whDrive == -20 && s.regenShare(0) == 1.2f;
        s.readMotorHistory(new int[]{100, 0, 0, 0});
        assert s.whRegen == 0 && s.regenShare(100) == 0;
        s.readMotorHistory(new int[4]);
        assert s.whRegen == 0 && s.regenShare(0) < 0;
        for (int[] invalid : new int[][]{null, {}, {1,2}, {1,-1,0,0}, {65535,1,0,0}, {1,65535,0,0}}) {
            s.readMotorHistory(invalid);
            trip = new TripEnergy(s);
            assert trip.drive.equals("--") && trip.amount.equals("--");
            assert s.whDrive == -1 && s.whRegen == -1 && s.regenShare(150) < 0;
        }
        s.whRegen = 50;
        assert s.regenShare(100) == .5f; // Other CAN generations retain their denominator.
    }
}
