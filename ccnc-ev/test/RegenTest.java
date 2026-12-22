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
        s.readMotorHistory(new int[]{100, 120, 0, 0});
        assert s.whDrive == -20 && s.regenShare(0) == 1.2f;
        s.readMotorHistory(new int[]{100, 0, 0, 0});
        assert s.whRegen == 0 && s.regenShare(100) == 0;
        s.readMotorHistory(new int[4]);
        assert s.whRegen == 0 && s.regenShare(0) < 0;
        for (int[] invalid : new int[][]{null, {}, {1,2}, {1,-1,0,0}, {65535,1,0,0}, {1,65535,0,0}}) {
            s.readMotorHistory(invalid);
            assert s.whDrive == -1 && s.whRegen == -1 && s.regenShare(150) < 0;
        }
        s.whRegen = 50;
        assert s.regenShare(100) == .5f; // Other CAN generations retain their denominator.
    }
}
