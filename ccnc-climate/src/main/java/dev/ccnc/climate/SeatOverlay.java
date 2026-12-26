package dev.ccnc.climate;

import android.content.Context;
import android.graphics.PixelFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;

/**
 * The seat heat/vent popup as a system overlay window. It is drawn over whatever is on screen, CarPlay
 * included, without starting an activity, so the app underneath stays in front. Opened and closed by the
 * car's seat buttons through {@link SeatOverlayActivity}: pressing the seat button again, or tapping outside
 * the popup, closes it. Climate source and control rules match {@link MainActivity}.
 *
 * <p>Needs android.permission.SYSTEM_ALERT_WINDOW (declared in the manifest; granted at install for an app
 * targeting below API 23). If the window can't be added, {@link #toggle} returns false and the caller falls
 * back to the full climate screen.
 */
final class SeatOverlay implements Climate.Source.Listener, Climate.Source.Refused, ClimateView.Callback {

    static final String TAG = "ccncSeats";

    /** The overlay that is up now, or null. Only touched on the main thread. */
    private static SeatOverlay shown;

    private final Context app;
    private final WindowManager wm;
    private final DatcSource datc = new DatcSource();
    private final ClimateView view;
    private Climate.Source source = datc;
    private Climate.State state = new Climate.State();
    private Climate.State vehicleState;
    private boolean control;
    private boolean attached;
    /** Opened by the activity: the stock app told CarPlay to give up its screen, so closing has to hand it back. */
    private boolean carPlayLent;

    private SeatOverlay(Context app) {
        this.app = app;
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        view = new ClimateView(app, this, true);
        view.setOnTouchListener(new android.view.View.OnTouchListener() {   // any touch keeps it open another 10 s
            @Override public boolean onTouch(android.view.View v, android.view.MotionEvent e) { bumpIdle(); return false; }
        });
    }

    /** Opens the popup, or closes it when it is already up. False only if it could not be shown. */
    static boolean toggle(Context c, boolean launched) {
        long now = android.os.SystemClock.uptimeMillis();
        if (shown != null) {
            // Over CarPlay one press of the seat button arrives twice (the car's own event, then again as CarPlay
            // hands the screen back): the popup opened and shut at once and only Home was left. A toggle this soon
            // after opening is that echo, not a second press.
            if (now - openedAt < (launched ? 1000 : 300)) { Log.i(TAG, "seat button again " + (now - openedAt) + " ms after opening: kept open"); return true; }
            shown.hide();
            return true;
        }
        openedAt = now;
        Log.i(TAG, "seat button: opening");
        Context app = c.getApplicationContext();
        dev.ccnc.common.Themes.apply(app); // shared ccNC theme, as MainActivity does
        // One popup per process, made again only when the theme or font changed: each press used to build a new view
        // (and decode its pictures again) before anything was drawn.
        SeatOverlay o = made;
        if (o == null || madeFor != dev.ccnc.common.Palette.VERSION) {
            o = new SeatOverlay(app);
            made = o;
            madeFor = dev.ccnc.common.Palette.VERSION;
        }
        o.carPlayLent = launched;
        return o.show();
    }

    private static long openedAt;
    private static SeatOverlay made;
    private static int madeFor;

    /** Makes the popup ahead of the first seat press (KeepWarm), on the main thread. */
    static void prepare(Context c) {
        if (made != null && madeFor == dev.ccnc.common.Palette.VERSION) return;
        made = new SeatOverlay(c.getApplicationContext());
        madeFor = dev.ccnc.common.Palette.VERSION;
    }

    /**
     * Draws one invisible, untouchable copy of the popup for a frame, then removes it (KeepWarm, at start-up). A
     * process's first window sets up its drawing (OpenGL, the pictures' textures): measured on the emulator, the first
     * seat popup of a process took 150 ms to come up and the next ones 25-30 ms. A copy of its own, so a real seat
     * press meanwhile is never in its way.
     */
    static void prime(Context c) {
        final Context app = c.getApplicationContext();
        final WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        final ClimateView v = new ClimateView(app, new ClimateView.Callback() {
            @Override public void onChanged() { }
            @Override public void onBack() { }
        }, true);
        Climate.State last = Climate.last;
        v.setState(last != null ? last.copy() : new Climate.State(), last != null);
        WindowManager.LayoutParams lp = params();
        lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        lp.alpha = 0f;
        try { wm.addView(v, lp); } catch (Throwable t) { Log.w(TAG, "prime", t); return; }
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable remove = new Runnable() {
            @Override public void run() {
                h.removeCallbacks(this);
                try { if (v.getParent() != null) wm.removeView(v); } catch (Throwable ignored) { }
            }
        };
        v.afterNextDraw(remove);       // once its first frame is drawn
        h.postDelayed(remove, 2000);   // in any case
    }

    private static WindowManager.LayoutParams params() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                // TYPE_SYSTEM_ALERT, not TYPE_SYSTEM_OVERLAY: on Android 4.4 a system overlay never receives touches,
                // so its close button and tap-outside did nothing and the popup could only go with the seat button.
                // (Android 8+, emulator tests only: TYPE_APPLICATION_OVERLAY, the same thing there.)
                android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                // Not focusable: the app underneath keeps focus, and its back/keys are not taken away.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        // Drawn by the GPU. A window added without an activity doesn't get this from the manifest on
                        // Android 4.4: the processor redrew the whole 1920x720 popup on every touch (2026-12-23, on
                        // the car: 264-362 ms to open, and taps lagged).
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        return lp;
    }

    private boolean show() {
        WindowManager.LayoutParams lp = params();
        // The first frame shows the car's last reading (its seats and their levels), not an empty layout that
        // re-flows once the first reading comes in.
        Climate.State last = Climate.last;
        state = last != null ? last.copy() : new Climate.State();
        view.setState(state, last != null);
        view.showSeats();   // (closing it hid the popup in the view)
        try {
            wm.addView(view, lp);
        } catch (Throwable t) {
            Log.w(TAG, "overlay not shown", t);
            return false;
        }
        attached = true;
        shown = this;
        source = datc;   // (an earlier open's demo was stopped when it closed)
        vehicleState = null;
        queued = false;
        beforeQueue = null;
        hold.clear();
        hold.show(state);   // what is on screen now: a tap is what differs from it
        started = false;

        control = app.getSharedPreferences("climate", Context.MODE_PRIVATE).getBoolean("vehicle_control", true);
        datc.setScreenControl(app.getSharedPreferences("climate", Context.MODE_PRIVATE).getBoolean("screen_control", false));
        // The car is asked once the popup's first frame is drawn: connecting and registering with the climate service
        // (four calls) ran before it and held the popup back. A tap before then connects first (onChanged).
        view.afterNextDraw(startSource);
        ui.postDelayed(startSource, 400);   // in any case
        bumpIdle();
        return true;
    }

    /** The car's climate service has been asked for this open (startSource). */
    private boolean started;
    private final Runnable startSource = new Runnable() { @Override public void run() { startSource(); } };

    private void startSource() {
        ui.removeCallbacks(startSource);
        if (started || !attached) return;
        started = true;
        long t0 = android.os.SystemClock.uptimeMillis();
        source.start(this);
        if (!source.isVehicle()) { // no DATC service (bench, emulator): interactive demo
            if (dev.ccnc.common.VoiceVehicle.HMG_API) {
                hide();
                return;
            }
            source.stop();
            source = new Climate.DemoSource();
            source.start(this);
        }
        long now = android.os.SystemClock.uptimeMillis();
        Log.i(TAG, "seat popup up " + (t0 - openedAt) + " ms after the press; car asked in " + (now - t0) + " ms");
        view.setState(state, source.isVehicle());
    }

    /** Closes by itself after this long without a touch, like the stock popup: it can never be left stuck on screen. */
    private static final long IDLE_MS = 10000;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable idle = new Runnable() { @Override public void run() { Log.i(TAG, "closed after " + IDLE_MS + " ms idle"); hide(); } };

    private void bumpIdle() { ui.removeCallbacks(idle); if (attached) ui.postDelayed(idle, IDLE_MS); }

    private void hide() {
        ui.removeCallbacks(idle);
        ui.removeCallbacks(resync);
        if (!attached) return;
        attached = false;
        if (shown == this) shown = null;
        try {
            wm.removeView(view);
        } catch (Throwable t) {
            Log.w(TAG, "remove", t);
        }
        ui.removeCallbacks(startSource);
        if (started) source.stop();
        started = false;
        dropQueued();   // closed before the car answered: those taps aren't sent on the next open
        // The stock climate service told CarPlay "car popup opening" (setoempopupstatus.ACTIVE) when the seat button
        // was pressed, so CarPlay lent the screen to the car and went Home. On DISMISS CarPlay only gives the screen
        // back if the popup is still in front, if the app in front is the STOCK launcher (it checks the class name
        // com.android.launcher3.view.Launcher), or if the DISMISS says isSSOSDType. With ccNC Home in front the first
        // two never match and CarPlay keeps the screen for the car; isSSOSDType makes it give the screen back.
        if (carPlayLent) SeatOverlayActivity.dismissCarPlay(app);
    }

    private final Climate.Hold hold = new Climate.Hold();

    /** As in MainActivity: when the hold runs out, the car's last reading goes back on screen without waiting. */
    private final Runnable resync = new Runnable() {
        @Override public void run() {
            if (queued && vehicleState == null) { dropQueued(); view.setState(state, true); return; }   // the car never answered
            if (vehicleState != null && source.isVehicle()) {
                state = hold.show(vehicleState.copy());
                view.setState(state, true);
            }
        }
    };

    /** As in MainActivity: taps before the car's first whole reading are shown now and sent when it comes in. */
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

    /** The car's service refused a change: its reading goes back on screen now, not when the hold runs out. */
    @Override public void onRefused() {
        if (!attached) return;
        if (vehicleState == null || queued) return;   // from an earlier connection: nothing on screen came from it
        Log.i(TAG, "the car refused a change: back to its reading");
        ui.removeCallbacks(resync);
        hold.clear();
        if (vehicleState != null && source.isVehicle()) { state = vehicleState.copy(); hold.show(state); view.setState(state, true); }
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
            // screen changes and nothing is sent from it (the last whole reading stays up).
            if (!s.complete) {
                // No earlier reading to show (the first press after start-up, before KeepWarm read the car): the seats
                // as soon as they are read, for the eye only, rather than every seat off until the rest comes in.
                if (s.seatsFresh && vehicleState == null && Climate.last == null) {
                    state = hold.show(s);
                    view.setState(state, true);
                }
                return;
            }
            vehicleState = s.copy();
            Climate.last = s.copy();
            if (queued) hold.rebase(beforeQueue, s);   // taps made on a wrong value are let go
            state = hold.show(s);   // a tap the car hasn't applied yet stays on screen; the rest is the car's
            if (queued) {   // taps made while waiting for this reading: sent now, from it
                queued = false;
                beforeQueue = null;
                flush = true;
                onChanged();   // draws
                flush = false;
                return;
            }
            view.setState(state, true);
            return;
        }
        state = s;
        view.setState(state, false);
    }

    /** The popup changed {@link #state}. Same rules as MainActivity: controls the car unless Vehicle control was turned off. */
    @Override public void onChanged() {
        bumpIdle();
        startSource(); if (!attached) return;   // tapped before the car was asked: ask it now
        if (source.isVehicle()) {
            if (control && vehicleState == null) {
                // Before the car's first whole reading (about 0.1 s after opening): shown now, sent when it comes in.
                if (!queued) { beforeQueue = hold.lastShown(); queued = true; }
                hold.tapped(state);
                ui.removeCallbacks(resync);
                ui.postDelayed(resync, Climate.Hold.HOLD_MS + 100);
                Log.i(TAG, "tap before the car's first reading: sent when it comes in");
            } else if (control && vehicleState != null) {
                Climate.State base = tapBase();
                hold.tapped(state);
                ui.removeCallbacks(resync);
                ui.postDelayed(resync, Climate.Hold.HOLD_MS + 100);
                datc.sendChanges(base, state); // shown at once; the car's reading takes over once it matches
            } else {
                if (vehicleState != null) state = vehicleState.copy();
                dev.ccnc.common.Notice.warn(app, control ? "This car doesn't allow climate control from the head unit"
                        : "View only: turn on Vehicle control in Climate to change settings");
            }
        } else {
            source.apply(state);
        }
        view.setState(state, source.isVehicle());
    }

    /** Tap outside the popup, or its close button. */
    @Override public void onBack() {
        hide();
    }
}
