package dev.ccnc.climate;

import static dev.ccnc.common.VoiceVehicle.HMG_API;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/**
 * ccNC-style climate screen ({@link ClimateView}). On the car it shows what the vehicle
 * reports and controls it (Vehicle control is on by default; long-press over the home button turns it off);
 * off the car it is an interactive demo.
 */
public final class MainActivity extends Activity implements Climate.Source.Listener, ClimateView.Callback {

    private Climate.Source source;
    private Climate.State state = new Climate.State();
    private Climate.State vehicleState;
    private ClimateView panel;
    private TextView controlPill;
    private DatcSource datc;
    private boolean control; // vehicle control (saved; on unless the owner turned it off)
    /** Screen Control (saved, off by default): front climate sent anyway on a car that says it uses its own buttons. */
    private boolean screenControl;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dev.ccnc.common.Themes.apply(this); // shared ccNC theme
        datc = new DatcSource();
        source = datc;
        control = getSharedPreferences("climate", MODE_PRIVATE).getBoolean("vehicle_control", true);
        screenControl = getSharedPreferences("climate", MODE_PRIVATE).getBoolean("screen_control", false);
        datc.setScreenControl(screenControl);

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        // ccNC's climate page fills the whole 1920 x 720 screen and draws its own bottom bar,
        // so it gets a slim status strip (home, date, clock) instead of the usual title bar.
        panel = new ClimateView(this, this);
        root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        root.addView(Chrome.statusStrip(this), new FrameLayout.LayoutParams(-1, Palette.px(this, 32), Gravity.TOP));
        root.addView(sourceBar(), lpLongPress());

        setContentView(root);
        seatsFrom(getIntent());
        source.start(this);
        refreshControlPill();
        if (!source.isVehicle()) { // no DATC service (bench, emulator): interactive demo
            if (HMG_API) {
                dev.ccnc.common.Notice.show(this, "Use the car's climate controls.");
                finish();
                return;
            }
            source.stop();
            source = new Climate.DemoSource();
            source.start(this);
        }
    }

    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        String a = i == null ? null : i.getAction();
        boolean inFront = resumed || android.os.SystemClock.uptimeMillis() - pausedAt < 500;
        if (inFront && (CLIMATE_BUTTON.equals(a) || CLIMATE_PANEL.equals(a))) {
            // The car's climate button again while this screen is showing: close, like the stock climate screen,
            // back to the app that was there before (CarPlay included: it gets its screen back).
            android.util.Log.i("ccncClimate", "climate button again: back to the previous app");
            moveTaskToBack(true);
            SeatOverlayActivity.dismissCarPlay(this);
            return;
        }
        seatsFrom(i);
    }

    /**
     * In front: resumed, or paused just now. A new intent for the screen in front comes right after a short pause
     * (that press should close it); one that brings the screen back from the background comes after onStart, long
     * after its last pause (that press should open it).
     */
    private boolean resumed;
    private long pausedAt;

    @Override protected void onResume() { super.onResume(); resumed = true; }

    /**
     * Out of sight (another app in front, or home): the car's climate isn't read every 1.5 s for nothing. onStart starts
     * the source again, which reads the car's state at once. Not in onPause: a new intent for the screen in front
     * pauses it for a moment, and the panel would lose its readings each time.
     */
    private boolean sourceStopped;

    @Override protected void onStart() { super.onStart(); if (sourceStopped) { sourceStopped = false; source.start(this); } }

    @Override protected void onStop() { source.stop(); sourceStopped = true; super.onStop(); }

    @Override protected void onPause() { resumed = false; pausedAt = android.os.SystemClock.uptimeMillis(); super.onPause(); }

    /** What the patched stock climate service sends for the car's seat and climate buttons (ccnc.climatebtn). */
    static final String SEAT_BUTTON = "com.hkmc.telematics.service.apps.climate.activities.SWRCFrontSeatHeatVentControl",
            CLIMATE_BUTTON = "com.hkmc.telematics.service.apps.climate.activities.InteriorClimateNew",
            // ClimateManager.mD() (seat key) and aa(Z) (climate panel/key), the launchers ccnc.climatebtn redirects:
            SEAT_POPUP = "com.hkmc.telematics.service.apps.climate.activities.SeatHeatVentPopup",
            CLIMATE_PANEL = "com.hkmc.telematics.service.apps.climate.activities.NewClimateControl";

    /** "seats" extra (or the stock popup's action): open the seat heat/vent popup, like the car's seat buttons do. */
    private void seatsFrom(android.content.Intent i) {
        if (i == null) return;
        String a = i.getAction();
        if (i.getBooleanExtra("seats", false) || SEAT_BUTTON.equals(a) || SEAT_POPUP.equals(a)) panel.showSeats();
        else if (CLIMATE_BUTTON.equals(a) || CLIMATE_PANEL.equals(a)) panel.hideSeats();
    }

    @Override protected void onDestroy() {
        ui.removeCallbacks(resync);
        source.stop();
        super.onDestroy();
    }

    private final Climate.Hold hold = new Climate.Hold();
    private final android.os.Handler ui = new android.os.Handler();

    /**
     * When the hold runs out, the car's last reading goes back on screen even if no new reading comes in: a setting
     * the car refused or never echoed (a temperature it doesn't accept, say) can't leave the screen stuck on it.
     */
    private final Runnable resync = new Runnable() {
        @Override public void run() {
            if (vehicleState != null && source.isVehicle() && hold.accept(vehicleState)) { state = vehicleState.copy(); render(); }
        }
    };

    private void held(Climate.State s) {
        hold.tapped(s);
        ui.removeCallbacks(resync);
        ui.postDelayed(resync, Climate.Hold.HOLD_MS + 100);
    }

    @Override public void onClimate(Climate.State s) {
        if (source.isVehicle()) vehicleState = s.copy();
        if (source.isVehicle() && !hold.accept(s)) {   // a tap the car hasn't applied yet stays on screen...
            // ...but the AUTO level is always the car's (ccNC never guesses its next one)
            if (state.autoStep != s.autoStep || state.autoLevels != s.autoLevels) {
                state.autoStep = s.autoStep; state.autoLevels = s.autoLevels;
                panel.setState(state, source.isVehicle());
            }
            return;
        }
        state = s;
        render();
    }

    /** The panel changed {@link #state}. */
    @Override public void onChanged(Climate.State before) {
        if (source.isVehicle()) {
            if (control && vehicleState != null && !datc.frontAllowed()) {
                // Front climate set with the car's own buttons only (supportFrontClimateControl false, e.g. a 2020
                // Grandeur IG): seats and the steering wheel still go through; the rest goes back to the car's reading.
                Climate.State seats = vehicleState.copy();
                seats.driverSeatHeat = state.driverSeatHeat; seats.driverSeatVent = state.driverSeatVent;
                seats.passengerSeatHeat = state.passengerSeatHeat; seats.passengerSeatVent = state.passengerSeatVent;
                seats.rearLeftHeat = state.rearLeftHeat; seats.rearLeftVent = state.rearLeftVent;
                seats.rearRightHeat = state.rearRightHeat; seats.rearRightVent = state.rearRightVent;
                seats.wheelHeat = state.wheelHeat;
                boolean frontTapped = !state.sameControls(seats);
                if (!HMG_API || !frontTapped) {
                    held(seats);
                    datc.sendChanges(HMG_API && before != null ? before : vehicleState, seats);
                }
                state = seats;
                // Creta fork: no "use the car instead" notice on the Creta (it answers true there in every drive log); the
                // tap just goes back to the car's reading, logged.
                if (frontTapped && HMG_API) dev.ccnc.common.Notice.show(this, "Use the car's climate controls.");
                else if (frontTapped && dev.ccnc.common.Creta.is()) android.util.Log.i("ccncClimate", "front control not supported: tap reverted (Creta, no notice)");
                else if (frontTapped) dev.ccnc.common.Notice.show(this, "Climate is set with the car's buttons. Hold Home for Screen Control.");
            } else if (control && vehicleState != null) {
                held(state);
                datc.sendChanges(before == null ? vehicleState : before, state); // shown at once; the car's reading takes over once it matches
            } else { // view only: put back what the car reports
                if (vehicleState != null) state = vehicleState.copy();
                dev.ccnc.common.Notice.warn(this, control ? "This car doesn't allow climate control from the head unit"
                        : "View only: turn on Vehicle control to change settings");
            }
        } else {
            source.apply(state);
        }
        render();
    }

    private void refreshControlPill() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Palette.px(this, 18));
        g.setColor(control ? Palette.ACCENT_DIM : Palette.CARD);
        controlPill.setBackground(g);
        controlPill.setText(control ? "Vehicle control: ON" : "Vehicle control: OFF");
        controlPill.setTextColor(control ? Palette.TEXT : Palette.SUBTEXT);
    }

    private void toggleControl() {
        // Creta requires a positive DATC capability read, including during service startup.
        if (!HMG_API && !datc.supportsControl()) {
            if (!dev.ccnc.common.Creta.is()) { toggleScreenControl(); return; }
            if (!control) {
                dev.ccnc.common.Notice.warn(this, "This car doesn't allow climate control from the head unit");
                return;
            }
        }
        if (control) { setControl(false); return; }
        new android.app.AlertDialog.Builder(this, android.app.AlertDialog.THEME_HOLO_DARK)
                .setTitle("Control the car's climate?")
                .setMessage(HMG_API ? "Use HMG-API for available seat and wheel controls." : "ccNC Climate will change the car's climate and seat settings when you tap them. "
                        + "Turn it off again from this switch.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Turn on", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { setControl(true); }
                }).show();
    }

    /**
     * The switch on a car that says its climate is set with its own buttons (supportFrontClimateControl 0). Seats
     * still go through while Vehicle control is on; Screen Control sends the front climate too. Some of these cars
     * carry the changes out (2022 Kona gas), some may ignore them: the screen then goes back to the car's reading.
     */
    private void toggleScreenControl() {
        if (control && screenControl) {
            setScreenControl(false);
            dev.ccnc.common.Notice.show(this, "Screen Control off");
            return;
        }
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this, android.app.AlertDialog.THEME_HOLO_DARK)
                .setTitle("Use Screen Control?")
                .setMessage("This car's climate is normally set with its own buttons. ccNC Climate will send changes anyway.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Turn On", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { setControl(true); setScreenControl(true); }
                });
        // The third choice is the other state this car had before Screen Control: View Only, or Seats Only (seats and
        // the steering wheel from the screen, the climate from the car's buttons).
        if (control) b.setNeutralButton("View Only", new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int w) { setControl(false); setScreenControl(false); }
        });
        else b.setNeutralButton("Seats Only", new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int w) { setControl(true); setScreenControl(false); }
        });
        b.show();
    }

    private void setScreenControl(boolean on) {
        screenControl = on;
        getSharedPreferences("climate", MODE_PRIVATE).edit().putBoolean("screen_control", on).apply();
        datc.setScreenControl(on);
    }

    private void setControl(boolean on) {
        control = on;
        getSharedPreferences("climate", MODE_PRIVATE).edit().putBoolean("vehicle_control", on).apply();
        refreshControlPill();
    }

    private void render() {
        panel.setState(state, source.isVehicle());
    }

    private FrameLayout.LayoutParams lpLongPress() {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Palette.px(this, 200), Palette.px(this, 32), Gravity.TOP | Gravity.LEFT);
        p.leftMargin = Palette.px(this, 60);
        return p;
    }

    /** Invisible long-press area over the home button: the only way to reach the vehicle-control switch. */
    private View sourceBar() {
        controlPill = Controls.label(this, "", 13f, Palette.SUBTEXT, Fonts.SEMIBOLD); // never attached; keeps state text
        View v = new View(this);
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View x) { if (source.isVehicle()) toggleControl(); return true; }
        });
        return v;
    }

    @Override public void onBack() { finish(); }
}
