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
public final class MainActivity extends Activity implements Climate.Source.Listener, Climate.Source.Refused, ClimateView.Callback {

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
        if (Climate.last != null) { state = Climate.last.copy(); panel.setState(state, true); }   // the car's last reading at once
        hold.show(state);   // what is on screen now: a tap is what differs from it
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
        // (Not after Back: this screen went to the back on purpose, and the button should bring it up again.)
        boolean inFront = resumed || !wentBack && android.os.SystemClock.uptimeMillis() - pausedAt < 500;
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

    @Override protected void onResume() { super.onResume(); resumed = true; wentBack = false; }

    /** Back sent this screen to the back (onBack); cleared when it is in front again. */
    private boolean wentBack;

    /**
     * Out of sight (another app in front, or home): the car's climate isn't read every 1.5 s for nothing. onStart starts
     * the source again, which reads the car's state at once. Not in onPause: a new intent for the screen in front
     * pauses it for a moment, and the panel would lose its readings each time.
     */
    private boolean sourceStopped;

    @Override protected void onStart() { super.onStart(); if (sourceStopped) { sourceStopped = false; source.start(this); } }

    @Override protected void onStop() {
        source.stop();
        sourceStopped = true;
        vehicleState = null;   // the car's reading is taken afresh when it comes back (a tap waits for it)
        dropQueued();          // a tap still waiting for the car isn't sent after the screen comes back
        render();
        super.onStop();
    }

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
            if (queued && vehicleState == null) { dropQueued(); render(); return; }   // the car never answered
            if (vehicleState != null && source.isVehicle()) { state = hold.show(vehicleState.copy()); render(); }
        }
    };

    /**
     * Taps made before the car's first whole reading (just after the screen opens or comes back): shown at once and
     * sent as soon as that reading comes in, instead of being let go (which felt like a button that didn't work).
     * {@link #beforeQueue} is what the screen showed before them, put back if the car never answers.
     */
    private boolean queued;
    private Climate.State beforeQueue;

    private void dropQueued() {
        if (!queued) return;
        queued = false;
        hold.clear();
        if (beforeQueue != null) state = beforeQueue;
        beforeQueue = null;
        hold.show(state);
    }

    /** The car's service refused a change: the car's reading goes back on screen now, not when the hold runs out. */
    @Override public void onRefused() {
        if (vehicleState == null || queued) return;   // from an earlier connection: nothing on screen came from it
        android.util.Log.i("ccncClimate", "the car refused a change: back to its reading");
        ui.removeCallbacks(resync);
        hold.clear();
        if (vehicleState != null && source.isVehicle()) { state = vehicleState.copy(); hold.show(state); render(); }
    }

    private void held(Climate.State s) {
        hold.tapped(s);
        ui.removeCallbacks(resync);
        ui.postDelayed(resync, Climate.Hold.HOLD_MS + 100);
    }

    /** onChanged is sending the taps made before the car's first reading: from that reading, not from the screen. */
    private boolean flush;

    /**
     * What a tap is counted from: the screen just before it (call before hold.tapped). Not the car's last reading: the
     * car confirms a seat about 0.45 s after a tap, so a quick second tap back to the level the car last reported (off,
     * high, off) looked like no change and was never sent.
     */
    private Climate.State tapBase() {
        Climate.State b = flush ? null : hold.lastShown();
        flush = false;
        return b != null ? b : vehicleState;
    }

    @Override public void onClimate(Climate.State s) {
        if (source.isVehicle()) {
            // Until the car's status, setpoints and seats are all in, the rest of a reading is defaults: nothing on
            // screen changes and nothing is sent from it.
            if (!s.complete) {
                // No earlier reading on screen: the seats as soon as they are read, for the eye only.
                if (s.seatsFresh && vehicleState == null && Climate.last == null) { state = hold.show(s); render(); }
                return;
            }
            vehicleState = s.copy();
            Climate.last = s.copy();   // for the seat popup's first frame
            // A tap the car hasn't applied yet stays on screen; the rest (the AUTO level included) is the car's.
            if (queued) hold.rebase(beforeQueue, s);   // taps made on a wrong value are let go
            state = hold.show(s);
            if (queued) {   // taps made while waiting for this reading: sent now, from it
                queued = false;
                beforeQueue = null;
                flush = true;
                onChanged();   // renders
                flush = false;
                return;
            }
            render();
            return;
        }
        state = s;
        render();
    }

    /** The panel changed {@link #state}. */
    @Override public void onChanged() {
        if (source.isVehicle()) {
            if (control && vehicleState == null) {
                // Before the car's first whole reading (about 0.1 s after opening): shown now, sent when it comes in.
                if (!queued) { beforeQueue = hold.lastShown(); queued = true; }
                held(state);
                android.util.Log.i("ccncClimate", "tap before the car's first reading: sent when it comes in");
            } else if (control && vehicleState != null && !datc.frontAllowed()) {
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
                    Climate.State seatBase = tapBase();
                    held(seats);
                    datc.sendChanges(seatBase, seats);
                }
                state = seats;
                // Creta fork: no "use the car instead" notice on the Creta (it answers true there in every drive log); the
                // tap just goes back to the car's reading, logged.
                if (frontTapped && HMG_API) dev.ccnc.common.Notice.show(this, "Use the car's climate controls.");
                else if (frontTapped && dev.ccnc.common.Creta.is()) android.util.Log.i("ccncClimate", "front control not supported: tap reverted (Creta, no notice)");
                else if (frontTapped) dev.ccnc.common.Notice.show(this, "Climate is set with the car's buttons. Hold Home for Screen Control.");
            } else if (control && vehicleState != null) {
                Climate.State base = tapBase();
                held(state);
                datc.sendChanges(base, state); // shown at once; the car's reading takes over once it matches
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
        // The middle choice is the other state this car had before Screen Control: View Only, or Seats Only (seats and
        // the steering wheel from the screen, the climate from the car's buttons).
        final boolean was = control;
        new dev.ccnc.common.Popup(this, "Use Screen Control?", "This car's climate is normally set with its own buttons. ccNC Climate will send changes anyway.")
                .buttons(new String[]{"Cancel", was ? "View Only" : "Seats Only", "Turn On"}, new dev.ccnc.common.Popup.Pick() {
                    @Override public void onPick(int i) {
                        if (i == 0) return;
                        setControl(i == 2 || !was);
                        setScreenControl(i == 2);
                    }
                }).show();
    }

    /** A front climate tap on a car set with its own buttons: asked once, then only said. */
    private void offerScreenControl() {
        final android.content.SharedPreferences p = getSharedPreferences("climate", MODE_PRIVATE);
        if (p.getBoolean("screen_control_asked", false)) {
            dev.ccnc.common.Notice.show(this, "Climate is set with the car's buttons. Hold the home icon at the top left to change this.");
            return;
        }
        p.edit().putBoolean("screen_control_asked", true).apply();
        new dev.ccnc.common.Popup(this, "Use Screen Control?", "This car's climate is normally set with its own buttons. ccNC Climate will send changes anyway.")
                .buttons(new String[]{"Not Now", "Turn On"}, new dev.ccnc.common.Popup.Pick() {
                    @Override public void onPick(int i) { if (i == 1) setScreenControl(true); }
                }).show();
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
        return new FrameLayout.LayoutParams(Palette.px(this, 56), Palette.px(this, 32), Gravity.TOP | Gravity.LEFT);
    }

    /** Invisible area over the home button: a tap goes Home as ever, holding it is the way to the vehicle-control switch. */
    private View sourceBar() {
        controlPill = Controls.label(this, "", 13f, Palette.SUBTEXT, Fonts.SEMIBOLD); // never attached; keeps state text
        View v = new View(this);
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) { Chrome.goHome(MainActivity.this); }
        });
        v.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View x) { if (source.isVehicle()) toggleControl(); return true; }
        });
        return v;
    }

    /**
     * Back: out of sight, not closed. The next climate button then only brings this screen back (no new screen built,
     * no new connection to the car); finishing it made every open build it again.
     */
    @Override public void onBack() {
        panel.hideSeats();   // comes back as the plain climate screen
        wentBack = true;
        if (!moveTaskToBack(true)) finish();
    }

    /** The car's back key too. */
    @Override public void onBackPressed() { onBack(); }
}
