package dev.ccnc.climate;

import dev.ccnc.common.TempRange;

/**
 * Climate state plus the source that feeds it. {@link DemoSource} simulates the
 * car off-unit; {@link DatcSource} talks to the HKMC DATC service on the bench unit.
 */
final class Climate {

    /** All temperatures are Celsius in the model; the UI converts for display. */
    /** Right-hand drive: the driver's temperature and seat controls on the right (see dev.ccnc.common.Drive). */
    static boolean rhd(android.content.Context c) { return dev.ccnc.common.Drive.rhd(c); }

    /**
     * Keeps what the driver just tapped on screen until the car reports it. The car confirms a seat or climate change
     * 0.4-0.8 s later, and a reading taken in between still carries the old value: shown as it is, the control would
     * jump back and then forward again, which feels slow. Each tapped control is held on its own, for at most HOLD_MS or SLOW_MS
     * (then the car's value wins, e.g. when it refused the change); everything else on screen keeps following the car.
     * (It used to hold the whole reading back until it matched every tap, so after one tap the rest of the screen,
     * the fan in AUTO say, stood still for up to 2.5 s.) Main thread only.
     */
    static final class Hold {
        static final long HOLD_MS = 2500;
        /**
         * Temperatures and air flow. A 2023 Sonata Hybrid's climate was seen to report five temperature steps only about
         * 4 s after they were sent: with 2.5 s the old number came back first, and the taps seemed to do nothing.
         */
        static final long SLOW_MS = 6000;
        private static long holdMs(int f) { return f == 0 || f == 1 || f == 6 ? SLOW_MS : HOLD_MS; }
        /** Held controls: 0 driver temp, 1 passenger temp, 2 SYNC, 3 power, 4 AUTO, 5 fan, 6 air flow, 7 A/C,
         *  8 intake, 9 front defrost, 10 rear defrost, 11-14 seats (driver, passenger, rear left, rear right),
         *  15 wheel, 16 Driver Only, 17 HEAT. */
        private static final int N = 18;
        private final long[] until = new long[N];
        /** What the driver chose last, and what was on screen last (a tap is what differs from it). */
        private State target, shown;

        void clear() { java.util.Arrays.fill(until, 0L); target = null; shown = null; }

        /** A copy of what was on screen last (show / tapped), or null. */
        State lastShown() { return shown == null ? null : shown.copy(); }

        /** The screen now shows {@code s} after a tap: the controls that changed are held until the car reports them. */
        void tapped(State s) {
            long now = android.os.SystemClock.uptimeMillis();
            for (int f = 0; f < N; f++) if (shown == null || !same(f, shown, s)) until[f] = now + holdMs(f);
            target = s.copy();
            shown = s.copy();
        }

        /**
         * Taps made before the car's first reading were made on {@code before}, what the screen showed then (an older
         * reading, or defaults). A control the car turns out to have somewhere else was tapped from a wrong value, so
         * it is let go rather than sent (a seat stepped from a stale level, a temperature counted from an old one).
         */
        void rebase(State before, State reading) {
            for (int f = 0; f < N; f++) if (before == null || !same(f, before, reading)) until[f] = 0L;
        }

        /** What to show for this car reading: the reading, with the controls still waiting for the car as tapped. */
        State show(State reading) {
            State out = reading;
            if (target != null && target.celsius != reading.celsius) clear();   // unit changed: the car's values as they are
            if (target != null) {
                long now = android.os.SystemClock.uptimeMillis();
                boolean any = false;
                for (int f = 0; f < N; f++) {
                    if (until[f] <= now) continue;
                    if (same(f, reading, target)) { until[f] = 0L; continue; }   // the car has it: follow the car again
                    if (out == reading) out = reading.copy();
                    put(f, target, out);
                    any = true;
                }
                if (!any) target = null;
            }
            shown = out.copy();
            return out;
        }

        /** The tap still held (after {@link #show}) picked a fan level: queued, it must be sent even if the reading has the same. */
        boolean fanPicked() { return target != null && target.fanSet && (until[3] > 0 || until[4] > 0 || until[5] > 0); }

        private static boolean same(int f, State a, State b) {
            switch (f) {
                case 0: return a.celsius == b.celsius && a.range.same(a.driverTemp, b.driverTemp, a.celsius);
                case 1: return a.celsius == b.celsius && a.range.same(a.passengerTemp, b.passengerTemp, a.celsius);
                case 2: return a.dual == b.dual;
                case 3: return a.power == b.power;
                case 4: return a.auto == b.auto;
                case 5: return a.blower == b.blower;
                case 6: return a.mode == b.mode;
                case 7: return a.ac == b.ac;
                case 8: return a.recirculated == b.recirculated;
                case 9: return a.frontDefrost == b.frontDefrost;
                case 10: return a.rearDefrost == b.rearDefrost;
                case 11: return a.driverSeatHeat == b.driverSeatHeat && a.driverSeatVent == b.driverSeatVent;
                case 12: return a.passengerSeatHeat == b.passengerSeatHeat && a.passengerSeatVent == b.passengerSeatVent;
                case 13: return a.rearLeftHeat == b.rearLeftHeat && a.rearLeftVent == b.rearLeftVent;
                case 14: return a.rearRightHeat == b.rearRightHeat && a.rearRightVent == b.rearRightVent;
                case 15: return a.wheelHeat == b.wheelHeat;
                case 16: return a.driverOnly == b.driverOnly;
                default: return a.heat == b.heat;
            }
        }

        private static void put(int f, State from, State to) {
            switch (f) {
                case 0: to.driverTemp = from.driverTemp; break;
                case 1: to.passengerTemp = from.passengerTemp; break;
                case 2: to.dual = from.dual; break;
                case 3: to.power = from.power; break;
                case 4: to.auto = from.auto; break;
                case 5: to.blower = from.blower; break;
                case 6: to.mode = from.mode; to.ccMode = from.ccMode; break;
                case 7: to.ac = from.ac; break;
                case 8: to.recirculated = from.recirculated; break;
                case 9: to.frontDefrost = from.frontDefrost; break;
                case 10: to.rearDefrost = from.rearDefrost; break;
                case 11: to.driverSeatHeat = from.driverSeatHeat; to.driverSeatVent = from.driverSeatVent; break;
                case 12: to.passengerSeatHeat = from.passengerSeatHeat; to.passengerSeatVent = from.passengerSeatVent; break;
                case 13: to.rearLeftHeat = from.rearLeftHeat; to.rearLeftVent = from.rearLeftVent; break;
                case 14: to.rearRightHeat = from.rearRightHeat; to.rearRightVent = from.rearRightVent; break;
                case 15: to.wheelHeat = from.wheelHeat; break;
                case 16: to.driverOnly = from.driverOnly; break;
                default: to.heat = from.heat; break;
            }
        }
    }

    /**
     * The car's last complete reading in this process (null until one came): the seat popup draws it at once when it
     * opens, so its first frame already has this car's seats and levels instead of an empty layout that re-flows a
     * moment later. Main thread only.
     */
    static State last;

    static final class State implements Cloneable {
        /** The settings a tap can change: equal means the car now shows what the driver chose. */
        boolean sameControls(State o) {
            // Temperatures compare as shown (on the car's step, any LO the same LO): the car's echo of a tap to LO
            // may carry a different number for LO, and it still confirms the tap.
            return o != null && celsius == o.celsius && range.same(driverTemp, o.driverTemp, celsius)
                    && range.same(passengerTemp, o.passengerTemp, celsius)
                    && dual == o.dual && power == o.power && auto == o.auto && blower == o.blower && mode == o.mode
                    && ac == o.ac && recirculated == o.recirculated && frontDefrost == o.frontDefrost && rearDefrost == o.rearDefrost
                    && driverSeatHeat == o.driverSeatHeat && passengerSeatHeat == o.passengerSeatHeat
                    && driverSeatVent == o.driverSeatVent && passengerSeatVent == o.passengerSeatVent
                    && rearLeftHeat == o.rearLeftHeat && rearLeftVent == o.rearLeftVent
                    && rearRightHeat == o.rearRightHeat && rearRightVent == o.rearRightVent && wheelHeat == o.wheelHeat
                    && driverOnly == o.driverOnly && heat == o.heat;   // (the AUTO level isn't held: ccNC never guesses the car's next one)
        }

        State copy() {
            try { return (State) clone(); } catch (CloneNotSupportedException e) { throw new AssertionError(e); }
        }
        /** Setpoints in Celsius, as the car reports them (a value outside {@link #range} is LO or HI). */
        float driverTemp = 21.5f;
        float passengerTemp = 21.5f;
        /** The setpoints this car accepts (DatcSource reads it; the narrow default until then). */
        TempRange range = TempRange.SAFE;
        boolean dual;
        boolean power = true;
        boolean auto;
        /**
         * AUTO level as lit bars (0..3), on cars that have AUTO levels (autoLevels). From DatcStatus AutoStep the way
         * the stock screen lights its three bars (InteriorClimateNew.aE, clm_btn_led_02_on/off): 2 = three bars
         * (high), 3 = two (medium), 4 = one (low), 1 = none.
         */
        int autoStep;
        boolean autoLevels;
        /** What the last read answered: 1 driver, 2 passenger, 4 both rear seats, 8 wheel. A failed read shows as off, so routines ask this first. */
        int seatsRead = 15;
        /** One-shot: AUTO was tapped while on, so the car goes to its next AUTO level. Not a setting; never compared. */
        boolean autoCycle;
        /** One-shot: the fan level was picked on its bars, so it is sent even if the car last reported the same (off, or on AUTO). */
        boolean fanSet;
        /** Driver Only (DatcStatus DriverOnly), and whether this car has it (the stock screen's rule). */
        boolean driverOnly, driverOnlyAvail;
        /** HEAT (DatcStatus HeatOnOff), and whether this car shows the button (the stock screen's rule, DatcSource). */
        boolean heat, heatAvail;
        int blower = 3; // 1..8 (0 = off when not AUTO)
        static final int MODE_FACE = 0, MODE_FACE_FEET = 1, MODE_FEET = 2, MODE_FEET_DEFOG = 3, MODE_DEFOG = 4;
        int mode = MODE_FACE;
        boolean ac = true;
        boolean recirculated;
        boolean frontDefrost;
        /** The rear window defogger ({@link RearDefog}); rearAvail: this firmware can set it. */
        boolean rearDefrost, rearAvail;
        int driverSeatHeat;   // 0..3
        int passengerSeatHeat;
        int driverSeatVent;
        int passengerSeatVent;
        boolean celsius = true;
        /** True while the values come from the vehicle rather than the demo. */
        boolean fromVehicle;
        /** False when the car doesn't report the air-flow mode (the screen then shows no flow, and no air-flow buttons). */
        boolean modeKnown = true;
        /** ccNC air-flow mode number read from the car (0 = not read). */
        int ccMode;
        /** USM seat/wheel (stock path): rear levels, wheel heat, raw option values, -1 = not read. */
        int rearLeftHeat, rearLeftVent, rearRightHeat, rearRightVent;
        boolean wheelAvail, wheelHeat;
        int drvOpt = -1, astOpt = -1, rlOpt = -1, rrOpt = -1;
        /**
         * More of what {@link Equipment} decides from, -1 / null = not read: the wheel-heat option and switch info
         * (USM), the stock front-seat property persist.sys.showSWRCFrontSeat, DATC getClimateType() (1 / 5 single
         * zone, 2 dual, 4 with rear climate), isFrontMTCType() (1 = manual climate), CLIMATE_MODE_TYPE (0 = 4
         * air-flow modes, 1 = 6, 2 = 7) and CLIMATE_CAN_SUPPORT (0xe0 once the DATC variant is known).
         */
        int swOpt = -1, swInf = -1, climateType = -1, frontMtc = -1, modeType = -1, canSupport = -1;
        String seatProp;
        /** True once the equipment values above have been read (or set up by the demo): only then are they logged. */
        boolean equipRead;
        /**
         * A whole reading of the car (DatcSource): its status, setpoints and seats have all come in since the source
         * started. Before that, the rest are defaults, and a screen neither shows them nor sends changes from them.
         */
        boolean complete;
        /** The seats and equipment in this reading were read since the source started (shown before {@link #complete}). */
        boolean seatsFresh;

        /**
         * Seat options as the stock app reads them (USM *_Option; SeatHeatVentPopup): 1/2 = heat, 3/4 = vent,
         * 5/6 = both, odd = 2 levels; this car reports front 6/6 (heat and vent) and rear 1/1 (heat only).
         */
        static boolean rearExists(int opt) { return opt >= 1 && opt <= 6; }
        static boolean rearHeat(int opt) { return opt == 1 || opt == 2 || opt == 5 || opt == 6; }
        static boolean rearVent(int opt) { return opt >= 3 && opt <= 6; }
        boolean anyRear() { return rearExists(rlOpt) || rearExists(rrOpt); }
    }

    interface Source {
        interface Listener { void onClimate(State s); }
        /** A Listener that also wants to know at once when the car's service refused a change it was sent. */
        interface Refused { void onRefused(); }
        void start(Listener l);
        void stop();
        boolean isVehicle();
        void apply(State s);
    }

    /** Interactive simulation used off the car (and as fallback). */
    static final class DemoSource implements Source {
        final State state = new State();
        { state.drvOpt = 6; state.astOpt = 6; state.rlOpt = 1; state.rrOpt = 1; state.wheelAvail = true; // like the car
          state.swOpt = 1; state.swInf = 1; state.equipRead = true;
          state.driverOnlyAvail = true; state.autoLevels = true; state.heatAvail = true; state.rearAvail = true; }   // the demo car: Driver Only, three AUTO levels, HEAT
        private Listener listener;

        @Override public void start(Listener l) {
            listener = l;
            emit();
        }

        @Override public void stop() { listener = null; }

        @Override public boolean isVehicle() { return false; }

        @Override public void apply(State s) {
            if (!s.power) { // power off clears the toggles, like the real panel
                s.auto = false;
                s.blower = 0;
                s.ac = false;
                s.frontDefrost = false;
            } else if (s.auto && s.blower == 0) {
                s.blower = 3;
            }
            s.autoLevels = true;
            if (s.autoCycle) { s.autoStep = s.autoStep >= 3 ? 1 : s.autoStep + 1; s.autoCycle = false; }
            if (s.auto && s.power && s.autoStep == 0) s.autoStep = 2;   // AUTO comes on at medium
            if (!s.auto) s.autoStep = 0;
            emit();
        }

        private void emit() {
            if (listener != null) listener.onClimate(state);
        }
    }
}
