package dev.ccnc.climate;

import dev.ccnc.climate.Climate.State;

/** Exercise the production request selector with delayed echoes and incomplete DATC readings. */
public final class FrontPanelTest {
    static int checks;
    static void expect(State a, State b, int flag, int value) {
        FrontPanel.Request r = FrontPanel.change(a, b);
        if (flag == 0 ? r != null : r == null || r.control != flag || r.value != value)
            throw new AssertionError("case " + checks + " expected " + flag + "/" + value);
        checks++;
    }

    public static void main(String[] args) {
        State a = new State();
        a.fromVehicle = true;
        a.frontMtc = 0;
        a.ccMode = 1;
        a.modeType = 0;
        a.driverOnlyAvail = true;
        for (int n = 0; n <= 60; n++) {
            FrontPanel.decode(a, new int[n]);
            assert !a.frontReady && !a.autoKnown && !a.heatKnown && !a.airCleanKnown;
        }
        int[] status = new int[76];
        status[0] = status[7] = 1;
        status[60] = 2;
        FrontPanel.decode(a, status);
        assert a.frontReady && FrontPanel.automatic(a) && !a.heatKnown;
        State b = a.copy();
        expect(a, b, 0, 0);
        b.auto = true;
        expect(a, b, 8, 1);
        expect(b, a, 0, 0);
        State c = b.copy();
        c.autoCycle = true;
        expect(b, c, 8, 1);
        a.frontMtc = 1;
        expect(a, b, 0, 0);
        a.frontMtc = 0;
        b = a.copy();
        b.auto = false; b.power = false; b.blower = 0;
        expect(a, b, 51, 1);
        c = b.copy(); c.power = true; c.blower = 1;
        expect(b, c, 4, 1);
        b = a.copy(); b.blower++;
        expect(a, b, 4, 1);
        c = b.copy(); c.blower++;
        expect(b, c, 4, 1);
        expect(c, b, 4, 2);
        c = b.copy(); c.ac = false;
        expect(b, c, 9, 0);
        expect(c, b, 9, 1);
        b = a.copy(); b.driverTemp += .5f; b.passengerTemp = b.driverTemp;
        expect(a, b, 50, 1);
        expect(b, a, 50, 2);
        a.driverOnly = true;
        b = a.copy(); b.dual = true; b.driverOnly = false; b.passengerTemp -= .5f;
        expect(a, b, 49, 2);
        c = b.copy(); c.passengerTemp += .5f;
        expect(b, c, 49, 1);
        b = a.copy(); b.dual = true;
        expect(a, b, 22, 1);
        b.passengerTemp += 2;
        expect(b, a, 22, 2);
        b = a.copy(); b.driverOnly = false;
        expect(a, b, 24, 0);
        expect(b, a, 24, 1);
        for (int mode = 0; mode <= 15; mode++) {
            b = a.copy(); b.ccMode = mode;
            expect(a, b, mode >= 2 && mode <= 4 ? 6 : 0, mode);
        }
        assert FrontPanel.modes(255).length == 2;
        assert FrontPanel.modes(1).length == 6 && FrontPanel.modes(2).length == 7;
        a.heatAvail = true;
        b = a.copy(); b.heat = true;
        expect(a, b, 0, 0);
        status[60] = 0; status[75] = 1;
        FrontPanel.decode(a, status);
        expect(a, b, 48, 1);
        b = a.copy(); b.airClean = true;
        expect(a, b, 0, 0);
        a.airCleanSupported = true;
        expect(a, b, 7, 1);
        status[75] = 2;
        FrontPanel.decode(a, status);
        b = a.copy(); b.airClean = false;
        expect(a, b, 7, 0);
        b = a.copy(); b.frontDefrost = true; b.recirculated = true; b.driverSeatVent = 3;
        expect(a, b, 0, 0);
        status[7] = 255;
        FrontPanel.decode(a, status);
        b.ac = false;
        expect(a, b, 0, 0);
        System.out.println("PASS " + checks + " tap cases plus parcel length, readback and variant checks");
    }
}
