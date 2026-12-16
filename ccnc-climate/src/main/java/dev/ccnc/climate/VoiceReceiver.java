package dev.ccnc.climate;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.lang.reflect.Method;

import dev.ccnc.common.QuickCar;
import dev.ccnc.common.TempRange;

/**
 * ccNC Voice's climate commands (dev.ccnc.action.VOICE_COMMAND, only from ccNC apps: dev.ccnc.permission.VOICE), carried
 * out through the same paths as this app's own screen, and only while its Vehicle control switch is on:
 *  - seats and the steering wheel through USM (Usm), with the stock levels: a seat turned on without a level goes to
 *    its highest, as the stock seat button's first press does;
 *  - the front climate through DATC setFrontClimateControl, only on cars that allow it (supportFrontClimateControl).
 *    On cars that don't (the climate is set with the car's own buttons), "I'm cold" and "I'm hot" use the driver's seat.
 * Answers with the sentence to say (result data), a card (result extras: title, sub, big) and a code: 1 done, 0 failed,
 * 2 not on this car or not allowed. Runs off the main thread; Android gives it 10 s.
 */
public final class VoiceReceiver extends BroadcastReceiver {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND";
    static final String TAG = "ccncClimate";
    static final int DONE = 1, FAILED = 0, UNAVAILABLE = 2;

    /** Seat levels in the emulator (no car): driver, passenger, rear left, rear right; heat > 0, vent < 0. */
    private static final int[] demo = new int[4];
    private static boolean demoWheel;
    /** The wheel as ccNC last left it, for cars that don't report it (a fresh Usm per command would forget). */
    private static Boolean wheelPressed;

    @Override public void onReceive(Context c, final Intent i) {
        if (!COMMAND.equals(i.getAction())) return;
        final PendingResult r = goAsync();
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            Reply out;
            try { out = handle(app, i); }
            catch (Throwable t) { Log.w(TAG, "voice command failed", t); out = new Reply(FAILED, "That didn't work."); }
            try { r.setResult(out.code, out.say, out.card); } finally { r.finish(); }
        } }, "ccncClimateVoice").start();
    }

    static final class Reply {
        final int code; final String say; Bundle card;
        Reply(int code, String say) { this.code = code; this.say = say; }
        Reply card(String title, String sub, String big) { return card("climate", title, sub, big); }
        /** icon: a ccNC icon name, or "climate/" + this app's artwork names joined by "+" (drawn one over another, as the
         *  air flow popup does: the seat, then its arrows). */
        Reply card(String icon, String title, String sub, String big) {
            card = new Bundle();
            card.putString("icon", icon); card.putString("title", title); card.putString("sub", sub); card.putString("big", big);
            return this;
        }
    }

    private static Reply handle(Context c, Intent i) {
        String cmd = String.valueOf(i.getStringExtra("cmd"));
        Log.i(TAG, "voice: " + cmd + " side=" + i.getStringExtra("side") + " level=" + i.getIntExtra("level", 0)
                + " step=" + i.getIntExtra("step", 0) + (i.hasExtra("on") ? " on=" + i.getBooleanExtra("on", true) : ""));
        boolean car = QuickCar.onCar(c);
        if (car && !c.getSharedPreferences("climate", Context.MODE_PRIVATE).getBoolean("vehicle_control", true))
            return new Reply(UNAVAILABLE, "Vehicle control is off in ccNC Climate.");
        Usm usm = car ? new Usm() : null;
        if (usm != null) usm.read();

        if (cmd.equals("seat.heat") || cmd.equals("seat.vent")) return seats(c, usm, i, cmd.equals("seat.heat"));
        if (cmd.equals("wheel.heat")) return wheel(usm, i);

        Front front = car ? Front.connect() : null;
        boolean frontOk = car ? front != null && front.allowed : true;   // the emulator acts as a car that allows it
        if (cmd.equals("climate.warmer") || cmd.equals("climate.cooler")) {
            boolean up = cmd.equals("climate.warmer");
            if (!frontOk) return seatComfort(c, usm, up);
            String side = tempSide(i);
            if (side == null) return new Reply(UNAVAILABLE, "I can't change the rear temperature.");
            Climate.State now = live(front);   // null if the car didn't say: the steps are still sent, the card has no number
            boolean cel = now == null || now.celsius;
            int steps = Math.max(1, Math.min(4, amount(i))) * (cel ? 2 : 1);   // one degree: two 0.5 C steps, or one 1 F step
            int dr = side.equals("passenger") ? 0 : up ? steps : -steps;
            // with SYNC on (not dual) the driver's steps move the passenger too, as DatcSource.send counts them
            int ps = side.equals("passenger") || side.equals("both") && (now == null || now.dual) ? (up ? steps : -steps) : 0;
            String shown = "";
            boolean pass = side.equals("passenger");
            if (front != null && now == null) { if (!temperatureSteps(front, dr, ps)) return failed(); }   // blind: no reading to follow
            else if (front != null) {
                Climate.State got = stepTo(front, now, dr == 0 ? Float.NaN : now.range.moved(now.driverTemp, dr, cel),
                        ps == 0 ? Float.NaN : now.range.moved(now.passengerTemp, ps, cel));
                if (got == null) return failed();
                shown = degrees(now.range, pass ? got.passengerTemp : got.driverTemp, 0, cel);
            } else {
                demoState.driverTemp = now.range.moved(now.driverTemp, dr, cel); demoState.passengerTemp = now.range.moved(now.passengerTemp, ps, cel);
                shown = degrees(now.range, pass ? now.passengerTemp : now.driverTemp, pass ? ps : dr, cel);
            }
            return new Reply(DONE, "I've turned the " + whose(side) + "temperature " + (up ? "up" : "down") + (shown.isEmpty() ? "." : " to " + shown + "."))
                    .card(up ? "climate/clm_ic_up_red" : "climate/clm_ic_down_blue", up ? "Warmer" : "Cooler", sideName(c, side, now), shown);
        }
        if (!frontOk) return new Reply(UNAVAILABLE, "This car's climate is set with its own buttons.");
        boolean on = !i.hasExtra("on") || i.getBooleanExtra("on", true);
        if (cmd.equals("climate.temp_set")) {
            float n = i.getFloatExtra("number", Float.NaN);
            if (Float.isNaN(n)) return new Reply(UNAVAILABLE, "What temperature would you like?");
            float toC = n >= 50 ? TempRange.celsius(n, false) : n;   // "72" is Fahrenheit, "22" Celsius, whatever the car shows
            Climate.State now = live(front);
            if (now == null) return new Reply(FAILED, "I couldn't read the car's temperature, so I didn't change it.");
            String side = tempSide(i);
            if (side == null) return new Reply(UNAVAILABLE, "I can't change the rear temperature.");
            boolean cel = now.celsius;
            TempRange r = now.range;
            float target = r.normalize(toC, cel);
            int dr = side.equals("passenger") ? 0 : clampSteps(r.steps(now.driverTemp, target, cel));
            int ps = side.equals("passenger") || side.equals("both") && now.dual ? clampSteps(r.steps(now.passengerTemp, target, cel)) : 0;
            String shown;
            if (front != null) {
                // the temperature the car reached, which is what's said
                Climate.State got = stepTo(front, now, side.equals("passenger") ? Float.NaN : target, ps == 0 && !side.equals("passenger") ? Float.NaN : target);
                if (got == null) return failed();
                shown = degrees(r, side.equals("passenger") ? got.passengerTemp : got.driverTemp, 0, cel);
            } else {
                demoState.driverTemp = r.moved(now.driverTemp, dr, cel); demoState.passengerTemp = r.moved(now.passengerTemp, ps, cel);
                shown = degrees(r, side.equals("passenger") ? now.passengerTemp : now.driverTemp, side.equals("passenger") ? ps : dr, cel);
            }
            return new Reply(DONE, "I've set the " + whose(side) + "temperature to " + shown + ".").card("climate/clm_ic_" + ((side.equals("passenger") ? ps : dr) >= 0 ? "up_red" : "down_blue"),
                    "Temperature", sideName(c, side, now), shown);
        }
        if (cmd.equals("climate.ac")) {
            if (front != null && !front.control(DatcSource.C_AC, on ? 1 : 0)) return failed();
            return new Reply(DONE, on ? "I've turned the A/C on." : "I've turned the A/C off.").card("A/C", "", on ? "On" : "Off");
        }
        if (cmd.equals("climate.sync")) {
            // SYNC: the passenger side follows the driver's temperature (stock onClickSyncButton: 2 on, 1 off)
            Climate.State now = front != null ? live(front) : null;
            if (now != null && !Equipment.of(c, now).dual) return new Reply(UNAVAILABLE, "This car has one temperature for everyone.");
            if (front != null && !front.control(DatcSource.C_SYNC, on ? 2 : 1)) return failed();
            return new Reply(DONE, on ? "I've turned on Sync. The passenger side follows yours." : "I've turned off Sync.")
                    .card("Sync", "", on ? "On" : "Off");
        }
        if (cmd.equals("climate.driver_only")) {
            // Driver Only: the air goes to the driver alone (stock onClickDriverOnlyButton: 1 on, 0 off)
            Climate.State now = front != null ? live(front) : null;
            if (now != null && !now.driverOnlyAvail) return new Reply(UNAVAILABLE, "This car doesn't have Driver Only.");
            if (front != null && !front.control(DatcSource.C_DRV_ONLY, on ? 1 : 0)) return failed();
            return new Reply(DONE, on ? "I've set the climate to the driver only." : "I've turned off Driver Only.")
                    .card("Driver Only", "", on ? "On" : "Off");
        }
        if (cmd.equals("climate.power")) {
            if (front != null && !front.control(on ? DatcSource.C_AUTO : DatcSource.C_OFF_REQ, 1)) return failed();
            return new Reply(DONE, on ? "I've turned the climate on, in Auto." : "I've turned the climate off.").card("Climate", "", on ? "Auto" : "Off");
        }
        if (cmd.equals("climate.defrost")) {
            String t = String.valueOf(i.getStringExtra("text")).toLowerCase(java.util.Locale.US);
            if (t.contains("rear") || t.contains("back")) return new Reply(UNAVAILABLE, "I can't change the rear defroster.");
            if (front != null && !front.control(DatcSource.C_FRONT_DEFOG, on ? 1 : 0)) return failed();
            return new Reply(DONE, on ? "I've turned on the front defrost." : "I've turned off the front defrost.").card(on ? "climate/clm_ic_defog_on" : "climate/clm_ic_defog_off", "Front Defrost", "", on ? "On" : "Off");
        }
        if (cmd.equals("climate.mode")) {
            // the air flow, as this app's popup sets it: 1 face, 2 face and feet, 3 feet, 4 feet and windshield; the
            // windshield alone is the defrost button (DatcSource.apply)
            String m = String.valueOf(i.getStringExtra("mode"));
            int mode = m.equals("face") ? 1 : m.equals("face_feet") ? 2 : m.equals("feet") ? 3 : m.equals("feet_windshield") ? 4
                    : m.equals("windshield") ? 5 : 0;
            if (mode == 0) return new Reply(UNAVAILABLE, "Where would you like the air: face, feet or both?");
            if (!on) {   // "stop blowing on my feet": no way to know where to; the windshield alone is the defrost button
                if (mode != 5) return new Reply(UNAVAILABLE, "Where would you like the air instead?");
                if (front != null && !front.control(DatcSource.C_FRONT_DEFOG, 0)) return failed();
                return new Reply(DONE, "I've turned off the front defrost.").card("climate/clm_ic_defog_off", "Front Defrost", "", "Off");
            }
            if (front != null) {
                // leaving the windshield: its defrost button off first, as the screen does (DatcSource.send)
                Climate.State now = mode == 5 ? null : live(front);
                if (now != null && (now.frontDefrost || DatcSource.isDefrost(now.ccMode)) && !front.control(DatcSource.C_FRONT_DEFOG, 0)) return failed();
                if (!(mode == 5 ? front.control(DatcSource.C_FRONT_DEFOG, 1) : front.control(DatcSource.C_BLOWER_MODE, mode))) return failed();
            }
            String name = mode == 1 ? "Face" : mode == 2 ? "Face and Feet" : mode == 3 ? "Feet" : mode == 4 ? "Feet and Windshield" : "Windshield";
            String icon = "climate/clm_ic_seat_on" + (mode >= 4 ? "+clm_ic_defog_on" : "") + (mode <= 2 ? "+clm_ic_air_mid_on" : "")
                    + (mode >= 2 && mode <= 4 ? "+clm_ic_air_bot_on" : "");
            return new Reply(DONE, "I've set the air to " + (mode == 2 ? "your face and feet" : mode == 4 ? "your feet and the windshield"
                    : mode == 5 ? "the windshield" : "your " + name.toLowerCase(java.util.Locale.US)) + ".").card(icon, "Air Flow", "", name);
        }
        if (cmd.equals("climate.fan_up") || cmd.equals("climate.fan_down")) {
            boolean up = cmd.equals("climate.fan_up");
            Climate.State now = live(front);
            if (now == null) {
                // ASSUMPTION: BLOWER_UP_DN takes 1 up / 2 down like the temperature ids (unconfirmed, as in DatcSource)
                if (front != null && !front.control(DatcSource.C_BLOWER_UP_DN, up ? 1 : 2)) return failed();
                return new Reply(DONE, up ? "I've turned the fan up." : "I've turned the fan down.").card("climate/clm_ic_pop_fan_up", "Fan", "", up ? "Up" : "Down");
            }
            // the level said ("fan to 5"), else one step from the car's own (AUTO or off counts from 1 or 0)
            float said = i.getFloatExtra("number", Float.NaN);
            int cur = now.power ? now.blower : 0;
            boolean level = !Float.isNaN(said) && said >= 1 && said <= 8;
            if (!level && !up && cur == 0) return new Reply(DONE, "The fan is already off.").card("climate/clm_ic_pop_fan_up", "Fan Speed", "", "Off");
            int to = level ? Math.round(said) : Math.max(1, Math.min(8, cur + (up ? 1 : -1)));
            // the screen's own fan control: levels 1..8 are sent as 2..9 (DatcSource.send). A level set by hand ends
            // AUTO, as the car's own fan button does.
            boolean endsAuto = now.auto && to != cur;
            if (front != null && to != cur && !front.control(DatcSource.C_BLOWER_LEVEL, to + 1)) return failed();
            if (front == null) { demoState.blower = to; demoState.power = true; demoState.auto = false; }
            return new Reply(DONE, "I've set the fan speed to " + to + (endsAuto ? ", and turned off Auto." : ".")).card("climate/clm_ic_pop_fan_up", "Fan Speed", "", to + " of 8");
        }
        return new Reply(UNAVAILABLE, "I can't do that with the climate yet.");
    }

    /** The emulator's front climate (no car): what live() reports there. */
    private static final Climate.State demoState = demo();
    private static Climate.State demo() { Climate.State s = new Climate.State(); s.celsius = false; s.driverTemp = TempRange.celsius(70, false); s.passengerTemp = s.driverTemp; s.power = true; return s; }

    /** One listener on the car's climate for every voice command: registered once, at the first command, and left
     *  registered (idle between commands, decoding what the car sends) so later readings are current at once.
     *  Commands take turns. */
    private static final DatcSource liveSource = new DatcSource();
    private static final Climate.Source.Listener IGNORE = new Climate.Source.Listener() { @Override public void onClimate(Climate.State s) { } };

    /**
     * The front climate as the car reports it now, or null if it didn't within 2 s. The DATC service only reports to
     * a registered listener, so the first command registers one (as the climate screen does) and waits for the status
     * and setpoints; each command takes a copy on the source's own thread once they're decoded.
     */
    private static Climate.State live(Front front) {
        if (front == null) return demoState.copy();
        synchronized (liveSource) {
            if (!liveSource.running()) liveSource.start(IGNORE);
            try {
                long end = android.os.SystemClock.uptimeMillis() + 2000;
                while (!liveSource.heard() && android.os.SystemClock.uptimeMillis() < end) Thread.sleep(50);
                if (!liveSource.heard()) { Log.i(TAG, "voice: no climate reading from the car"); return null; }
                return liveSource.snapshot();
            } catch (InterruptedException e) {
                return null;
            } finally {
                liveSource.idle();
            }
        }
    }

    /** At most LO to HI on any car's scale (TempRange.steps already counts between them): only a guard. */
    private static int clampSteps(int n) { return Math.max(-32, Math.min(32, n)); }

    /**
     * Steps each side's setpoint to its target (NaN: that side isn't sent) one request at a time, each once the car
     * shows the last: it drops requests that come faster than it takes them (3 of 6 sent 120 ms apart). A request it
     * doesn't show within 700 ms is sent again; 3 misses in a row, or 8 s, end it (a broadcast has 10 s to answer).
     * The car's climate as it ended up, or null when a request couldn't be sent.
     */
    private static Climate.State stepTo(Front front, Climate.State now, float drTo, float psTo) {
        synchronized (liveSource) {
            if (!liveSource.running()) liveSource.start(IGNORE);
            try {
                TempRange r = now.range;
                boolean cel = now.celsius;
                Climate.State s = now;
                long end = android.os.SystemClock.uptimeMillis() + 8000;
                int misses = 0, sent = 0;
                while (android.os.SystemClock.uptimeMillis() < end) {
                    int dr = Float.isNaN(drTo) ? 0 : r.steps(s.driverTemp, drTo, cel);
                    int ps = Float.isNaN(psTo) ? 0 : r.steps(s.passengerTemp, psTo, cel);
                    if (dr == 0 && ps == 0) break;
                    if (dr != 0 && !front.control(DatcSource.C_TEMP_DR_UPDN, dr > 0 ? 1 : 2)) return null;
                    if (ps != 0 && !front.control(DatcSource.C_TEMP_PS_UPDN, ps > 0 ? 1 : 2)) return null;
                    sent++;
                    Climate.State before = s;
                    long wait = android.os.SystemClock.uptimeMillis() + 700;
                    boolean moved = false;
                    while (!moved && android.os.SystemClock.uptimeMillis() < wait) {
                        Thread.sleep(60);
                        Climate.State n = liveSource.snapshot();
                        if (n == null) continue;
                        s = n;
                        moved = !r.same(before.driverTemp, n.driverTemp, cel) || !r.same(before.passengerTemp, n.passengerTemp, cel);
                    }
                    if (moved) misses = 0;
                    else if (++misses >= 3) { Log.w(TAG, "voice: the car stopped taking temperature steps"); break; }
                }
                Log.i(TAG, "voice: temperature steps sent " + sent + ", now driver " + s.driverTemp + " passenger " + s.passengerTemp);
                return s;
            } catch (InterruptedException e) {
                return now;
            } finally {
                liveSource.idle();
            }
        }
    }

    /** Up (+) or down (-) requests for each side, one at a time, when the car's reading isn't known: the car may drop
     *  a burst. */
    private static boolean temperatureSteps(Front front, int dr, int ps) {
        for (int n = 0; n < Math.max(Math.abs(dr), Math.abs(ps)); n++) {
            if (n > 0) try { Thread.sleep(120); } catch (InterruptedException ignored) { }
            if (n < Math.abs(dr) && !front.control(DatcSource.C_TEMP_DR_UPDN, dr > 0 ? 1 : 2)) return false;
            if (n < Math.abs(ps) && !front.control(DatcSource.C_TEMP_PS_UPDN, ps > 0 ? 1 : 2)) return false;
        }
        return true;
    }

    /** The setpoint n steps from this one, as the climate screen shows it: "72°", "21.5°", LO or HI. */
    private static String degrees(TempRange r, float fromC, int n, boolean c) {
        String t = r.text(r.moved(fromC, n, c), c);
        return t.equals("LO") || t.equals("HI") ? t : t + "\u00b0";
    }

    /** The seat heat or ventilation icon, lit when on (this app's own seat buttons). */
    private static String seatIcon(boolean heat, boolean on) { return "climate/clm_ic_toggle_0" + (heat ? "2" : "3") + (on ? "_s" : ""); }

    private static Reply failed() { return new Reply(FAILED, "The car didn't take that."); }

    private static String side(Intent i) { String s = i.getStringExtra("side"); return s == null ? "driver" : s; }

    /** The side for the front temperature: "rear" said as the rear seats is null (not set here); "back" in "turn the
     *  heat back up" is the driver's. */
    private static String tempSide(Intent i) {
        String s = side(i);
        if (!s.equals("rear")) return s;
        String t = " " + String.valueOf(i.getStringExtra("text")).toLowerCase(java.util.Locale.US) + " ";
        return t.contains(" rear ") || t.contains(" back seat") || t.contains(" back here ") ? null : "driver";
    }

    private static int amount(Intent i) {
        float n = i.getFloatExtra("number", Float.NaN);
        return Float.isNaN(n) || n < 1 || n > 5 ? 1 : Math.round(n);
    }

    // ---- seats ----

    /** Which seats a side means: 0 driver, 1 passenger, 2 rear left, 3 rear right. */
    private static int[] seatsOf(String side) {
        if (side.equals("passenger")) return new int[] {1};
        if (side.equals("both")) return new int[] {0, 1};
        if (side.equals("rear")) return new int[] {2, 3};
        return new int[] {0};
    }

    private static int option(Usm u, int seat) { return seat == 0 ? u.drvOpt : seat == 1 ? u.astOpt : seat == 2 ? u.rlOpt : u.rrOpt; }
    private static int stateOf(Usm u, int seat) { return seat == 0 ? u.drv : seat == 1 ? u.ast : seat == 2 ? u.rl : u.rr; }

    /** Seat option (USM *_Option): 0 none, 1/2 heat, 3/4 vent, 5/6 both; odd = low / high only. Unread (-1): assume both, 3 levels. */
    private static boolean has(int opt, boolean heat) {
        if (opt == 0) return false;
        if (opt < 1 || opt > 6) return true;
        return heat ? (opt <= 2 || opt >= 5) : opt >= 3;
    }
    private static int steps(int opt) { return opt >= 1 && opt <= 6 && opt % 2 == 1 ? 2 : 3; }

    private static boolean write(Usm u, int seat, int state) {
        return seat == 0 ? u.setDriver(state) : seat == 1 ? u.setPassenger(state) : seat == 2 ? u.setRearLeft(state) : u.setRearRight(state);
    }

    private static Reply seats(Context c, Usm u, Intent i, boolean heat) {
        String side = side(i);
        int[] which = seatsOf(side);
        int level = i.getIntExtra("level", 0), step = i.getIntExtra("step", 0);
        Boolean on = i.hasExtra("on") ? i.getBooleanExtra("on", true) : null;
        int done = 0, last = 0, tried = 0;
        for (int s : which) {
            int opt = u == null ? 6 : option(u, s);
            if (!has(opt, heat)) continue;
            int max = steps(opt);
            int cur = u == null ? (heat ? Math.max(0, demo[s]) : Math.max(0, -demo[s]))
                    : (heat ? Usm.heatLevel(stateOf(u, s)) : Usm.ventLevel(stateOf(u, s)));
            int target = target(cur, max, level, step, on);
            tried++;
            boolean ok = u == null || write(u, s, Usm.stateOf(heat, target));
            if (u == null) demo[s] = heat ? target : -target;
            if (ok) { done++; last = target; }
        }
        String what = heat ? "heat" : "ventilation";
        if (done == 0 && tried > 0) return failed();
        if (done == 0) return new Reply(UNAVAILABLE, (which.length > 1 ? "These seats don't" : "That seat doesn't") + " have " + what + ".");
        String seatName = side.equals("both") ? "Front seat" : side.equals("rear") ? "Rear seat" : side.equals("passenger") ? "Passenger seat" : "Driver seat";
        String lv = levelName(last);
        String whose = side.equals("both") ? "front seat" : side.equals("rear") ? "rear seat" : side.equals("passenger") ? "passenger seat" : "seat";
        String say = last == 0 ? "I've turned off the " + whose + " " + what + "." : "I've set the " + whose + " " + what + " to " + lv.toLowerCase(java.util.Locale.US) + ".";
        return new Reply(DONE, say).card(seatIcon(heat, last > 0), seatName.replace(" seat", " Seat"), heat ? "Heat" : "Ventilation", last == 0 ? "Off" : lv);
    }

    /** The level to set: off, a level said, one up or down, or on (the highest, as the stock first press). */
    static int target(int cur, int max, int level, int step, Boolean on) {
        if (on != null && !on) return 0;
        if (level > 0) return max == 2 ? (level >= 2 ? 3 : 1) : Math.min(3, level);
        if (step > 0) return cur == 0 ? (max == 2 ? 1 : 1) : max == 2 ? 3 : Math.min(3, cur + 1);
        if (step < 0) return max == 2 ? (cur == 3 ? 1 : 0) : Math.max(0, cur - 1);
        return cur > 0 ? cur : 3;
    }

    static String levelName(int l) { return l >= 3 ? "High" : l == 2 ? "Medium" : l == 1 ? "Low" : "Off"; }

    /** "I'm cold" / "I'm hot" on a car whose climate only its own buttons set: the driver's seat instead. */
    private static Reply seatComfort(Context c, Usm u, boolean warmer) {
        int opt = u == null ? 6 : u.drvOpt;
        int st = u == null ? (demo[0] > 0 ? Usm.stateOf(true, demo[0]) : Usm.stateOf(false, -demo[0])) : u.drv;
        int heat = Usm.heatLevel(st), vent = Usm.ventLevel(st), max = steps(opt);
        int state;
        String say;
        if (warmer) {
            if (vent > 0) { state = 2; say = "I've turned off your seat ventilation."; }
            else if (has(opt, true)) { int t = target(heat, max, 0, heat > 0 ? 1 : 0, null); state = Usm.stateOf(true, t); say = "I've set your seat heat to " + levelName(t).toLowerCase(java.util.Locale.US) + "."; }
            else return new Reply(UNAVAILABLE, "This car's climate is set with its own buttons.");
        } else {
            if (heat > 0) { int t = target(heat, max, 0, -1, null); state = Usm.stateOf(true, t); say = t == 0 ? "I've turned off your seat heat." : "I've turned your seat heat down to " + levelName(t).toLowerCase(java.util.Locale.US) + "."; }
            else if (has(opt, false)) { int t = target(vent, max, 0, vent > 0 ? 1 : 0, null); state = Usm.stateOf(false, t); say = "I've set your seat ventilation to " + levelName(t).toLowerCase(java.util.Locale.US) + "."; }
            else return new Reply(UNAVAILABLE, "This car's climate is set with its own buttons.");
        }
        if (u != null && !u.setDriver(state)) return failed();
        if (u == null) demo[0] = Usm.heatLevel(state) > 0 ? Usm.heatLevel(state) : -Usm.ventLevel(state);
        int h = Usm.heatLevel(state), v = Usm.ventLevel(state);
        return new Reply(DONE, say).card(seatIcon(v == 0, h > 0 || v > 0), "Driver Seat", h > 0 ? "Heat" : v > 0 ? "Ventilation" : "", h > 0 ? levelName(h) : v > 0 ? levelName(v) : "Off");
    }

    private static Reply wheel(Usm u, Intent i) {
        boolean on = !i.hasExtra("on") || i.getBooleanExtra("on", true);
        if (u != null) {
            if (!u.wheelAvailable()) return new Reply(UNAVAILABLE, "This car doesn't have a heated steering wheel.");
            boolean reported = u.swStep2 >= 0;
            boolean now = reported ? u.wheelOn() : wheelPressed != null && wheelPressed;
            if (now != on && !u.setWheel(on)) return failed();
            wheelPressed = on;
        } else demoWheel = on;
        return new Reply(DONE, on ? "I've turned on the heated steering wheel." : "I've turned off the heated steering wheel.").card("climate/clm_ic_toggle_01", "Steering Wheel", "Heat", on ? "On" : "Off");
    }

    /** "passenger " / "" for a reply: "I've set the passenger temperature to 72°." */
    private static String whose(String side) { return side.equals("passenger") ? "passenger " : ""; }

    /** The temperature card's caption: with Sync on, the driver's temperature is the passenger's too. */
    private static String sideName(Context c, String side, Climate.State now) {
        if (!side.equals("passenger") && now != null && !now.dual && Equipment.of(c, now).dual) return "Driver & Passenger";
        return sideName(side);
    }

    private static String sideName(String side) {
        return side.equals("passenger") ? "Passenger" : side.equals("both") ? "Both Sides" : "Driver";
    }

    // ---- front climate (DATC): commands sent directly; readings through liveSource's listener (live()) ----

    static final class Front {
        IBinder svc;
        boolean allowed;

        static Front connect() {
            try {
                Method get = Class.forName("android.os.ServiceManager").getMethod("getService", String.class);
                IBinder b = (IBinder) get.invoke(null, DatcSource.serviceName());
                if (b == null) return null;
                Front f = new Front();
                f.svc = b;
                Parcel d = Parcel.obtain(), r = Parcel.obtain();
                try {
                    d.writeInterfaceToken(DatcSource.IFACE);
                    b.transact(DatcSource.T_SUPPORT_FRONT_CONTROL, d, r, 0);
                    r.readException();
                    f.allowed = r.readInt() != 0;
                } finally { d.recycle(); r.recycle(); }
                Log.i(TAG, "voice: supportFrontClimateControl=" + f.allowed);
                return f;
            } catch (Throwable t) {
                Log.w(TAG, "voice: no DATC", t);
                return null;
            }
        }

        boolean control(int id, int value) {
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            try {
                d.writeInterfaceToken(DatcSource.IFACE);
                d.writeInt(id);
                d.writeInt(value);
                svc.transact(DatcSource.T_SET_FRONT_CONTROL, d, r, 0);
                r.readException();
                Log.i(TAG, "voice: SENT setFrontClimateControl(0x" + Integer.toHexString(id) + ", " + value + ")");
                return true;
            } catch (Throwable t) {
                Log.w(TAG, "voice: setFrontClimateControl refused", t);
                return false;
            } finally { d.recycle(); r.recycle(); }
        }
    }
}
