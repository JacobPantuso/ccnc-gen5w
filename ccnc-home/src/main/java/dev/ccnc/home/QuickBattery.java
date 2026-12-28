package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import dev.ccnc.common.Notice;

/**
 * Quick Control's Battery Conditioning widget. ccNC Setup owns conditioning (its ConditioningService, the start its
 * Battery Conditioning tab uses), so everything goes through Setup's ccNC command receiver (dev.ccnc.action.
 * VOICE_COMMAND, only between ccNC apps: dev.ccnc.permission.VOICE), the path ccNC Voice and Automation use:
 *  - ev.condition_status, every 3 s while the panel is open: the state (0 off, 1 sent and waiting for the car,
 *    2 conditioning), the pack temperature, and once per opening whether this car offers it (the tab's own check);
 *  - ev.condition_on / ev.condition_off on a tap, with the same checks as the tab's Activate (READY, the Mode on).
 * One state for both places: a start from the tab shows here and a start here shows in the tab.
 */
final class QuickBattery {
    interface Listener { void onBattery(); }

    private static final String TAG = "ccncQuick", COMMAND = "dev.ccnc.action.VOICE_COMMAND",
            PERMISSION = "dev.ccnc.permission.VOICE", SETUP = "dev.ccnc.settings", OFFERED = "quick_battcond_offered";
    static final int OFF = 0, QUEUED = 1, ACTIVE = 2, STOPPING = 3, UNKNOWN_C = Integer.MIN_VALUE;
    private static final int DONE = 1, NO_ANSWER = -1;
    /** Status asks wait ANSWER_MS; a tap waits TAP_MS (a cold Setup takes a while; Android gives a receiver 10 s). A
     *  start shows Queued for HOLD_MS until Setup agrees; a stop shows Off for STOP_HOLD_MS while the car drops its
     *  indicator (the tab shows Deactivate meanwhile). */
    private static final long POLL_MS = 3000, ANSWER_MS = 4000, TAP_MS = 10000, HOLD_MS = 6000, STOP_HOLD_MS = 15000;

    /** The car's state as Setup last said it; -1 while there is no answer (Setup missing or not answering). */
    volatile int state = -1;
    volatile int celsius = UNKNOWN_C;
    /** A tap was sent: what to show until Setup's state agrees (or HOLD_MS passes). -1 none. */
    private volatile int hold = -1;
    private volatile long holdUntil;
    /** Setup has been asked at least once (before that the tile shows nothing yet, not Unavailable). */
    private volatile boolean answered;
    /** A tap is on its way to Setup. */
    volatile boolean busy;

    private final Context ctx;
    private final Listener cb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private static Handler work;
    private boolean started, checked;

    QuickBattery(Context ctx, Listener cb) { this.ctx = ctx.getApplicationContext(); this.cb = cb; }

    /** Whether "Add Widgets" lists it: the last answer to Setup's check (none yet: not offered). */
    static boolean offered(Context c) { return HomePrefs.shared(c).getBoolean(OFFERED, false); }

    /** Asks Setup whether this car offers it (Home start-up and each panel opening), off the UI thread. */
    static void check(final Context c) {
        worker().post(new Runnable() { @Override public void run() {
            Bundle b = ask(c.getApplicationContext(), "ev.condition_status", true, false, ANSWER_MS);
            if (b == null || !b.containsKey("offered")) return;   // no answer: keep the last one
            boolean o = b.getBoolean("offered");
            if (o != offered(c)) Log.i(TAG, "battery conditioning widget " + (o ? "offered" : "not offered"));
            HomePrefs.shared(c).edit().putBoolean(OFFERED, o).apply();
        } });
    }

    void start() {
        if (started) return;
        started = true;
        checked = false;
        poll.run();
    }

    void stop() {
        started = false;
        ui.removeCallbacks(poll);
    }

    /** An ask of the poll is on the worker (UI thread only). */
    private boolean inFlight;

    /** The next status ask goes POLL_MS after the last answer, one at a time (never a backlog behind a slow Setup,
     *  even when the panel is closed and opened again while an ask is still out). */
    private final Runnable poll = new Runnable() { @Override public void run() {
        if (!started || inFlight) return;   // the ask that's out reschedules when it ends
        final boolean full = !checked;
        checked = true;
        inFlight = true;
        worker().post(new Runnable() { @Override public void run() {
            read(full);
            ui.post(new Runnable() { @Override public void run() {
                inFlight = false;
                ui.removeCallbacks(poll);
                if (started) ui.postDelayed(poll, POLL_MS);
            } });
        } });
    } };

    private void read(boolean full) {
        Bundle b = ask(ctx, "ev.condition_status", full, true, ANSWER_MS);
        answered = true;
        if (b == null || b.getInt("code") != DONE || !b.containsKey("state")) {   // no (or a failed) answer: Unavailable
            state = -1; celsius = UNKNOWN_C; changed(); return;
        }
        int s = b.getInt("state", OFF);
        state = s;
        celsius = b.containsKey("celsius") ? b.getInt("celsius") : UNKNOWN_C;
        if (full && b.containsKey("offered")) HomePrefs.shared(ctx).edit().putBoolean(OFFERED, b.getBoolean("offered")).apply();
        synchronized (this) {
            int h = hold;
            if (h >= 0 && (s == STOPPING || h == STOPPING && s == OFF || s == h || h == QUEUED && s == ACTIVE || SystemClock.elapsedRealtime() > holdUntil)) hold = -1;
        }
        changed();
    }

    static final int UNAVAILABLE = -1, WAITING = -2;

    /** What the tile shows: OFF, QUEUED, ACTIVE, UNAVAILABLE (Setup didn't answer) or WAITING (not asked yet). */
    synchronized int shown() {
        if (!answered) return WAITING;
        int h = hold;
        if (h >= 0 && SystemClock.elapsedRealtime() <= holdUntil) return h;
        return state;
    }

    /** The tile's tap: start when off, cancel while queued, stop while conditioning. */
    void tap() {
        if (busy) return;
        final int now = shown();
        if (now == WAITING || now == STOPPING) return;
        if (now < 0) { Notice.warn(ctx, "Setup didn't answer."); poll(); return; }
        final boolean on = now == OFF;
        busy = true;
        setHold(on ? QUEUED : dev.ccnc.common.Creta.is() ? STOPPING : OFF);   // shown at once; Setup's answer follows
        worker().post(new Runnable() { @Override public void run() {
            Bundle b = ask(ctx, on ? "ev.condition_on" : "ev.condition_off", false, false, TAP_MS);
            int code = b == null ? NO_ANSWER : b.getInt("code", NO_ANSWER);
            String why = b == null ? "" : String.valueOf(b.getString("why"));
            Log.i(TAG, "battery conditioning " + (on ? "start" : "stop") + " -> " + code + " " + why);
            busy = false;
            if (code == NO_ANSWER) { clearHold(); Notice.warn(ctx, "Setup didn't answer."); }
            else if ("started".equals(why)) Notice.show(ctx, "Request sent to the car.");
            else if ("stopped".equals(why)) {
                if (dev.ccnc.common.Creta.is()) Notice.show(ctx, "Cancellation requested.");
                else Notice.show(ctx, now == ACTIVE ? "Conditioning stopped." : "Request cancelled.");
            }
            else {
                clearHold();
                String explanation = b == null ? null : b.getString("reply");
                if (explanation != null && !explanation.isEmpty())
                    Notice.warn(ctx, explanation);
                else if ("mode_off".equals(why)) Notice.warn(ctx, "Turn on Battery Conditioning Mode in Setup first.");
                else if ("not_ready".equals(why)) Notice.warn(ctx, "Turn the car on first.");
                else if ("unsupported".equals(why)) Notice.warn(ctx, "This car can't start conditioning.");
                else if ("running".equals(why)) Notice.show(ctx, "Conditioning is already on.");
                else if ("not_running".equals(why)) Notice.show(ctx, "Conditioning is already off.");
                else Notice.warn(ctx, "That didn't work.");
            }
            read(false);
        } });
    }

    private void setHold(int s) {
        synchronized (this) {
            holdUntil = SystemClock.elapsedRealtime() + (s == OFF ? STOP_HOLD_MS : HOLD_MS);
            hold = s;
        }
        changed();
    }

    private synchronized void clearHold() { hold = -1; }

    private void poll() { worker().post(new Runnable() { @Override public void run() { read(false); } }); }

    private void changed() { ui.post(new Runnable() { @Override public void run() { cb.onBattery(); } }); }

    private static synchronized Handler worker() {
        if (work == null) {
            HandlerThread t = new HandlerThread("ccncQuickBattery");
            t.start();
            work = new Handler(t.getLooper());
        }
        return work;
    }

    /** An ordered broadcast to Setup, waiting up to wait ms: its extras with "code" added, or null with no answer (a late
     *  answer counts as none). temp: Setup keeps the pack temperature coming (not for the Add Widgets check alone). */
    private static Bundle ask(Context c, String cmd, boolean check, boolean temp, long wait) {
        Intent i = new Intent(COMMAND).setPackage(SETUP).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("cmd", cmd).putExtra("lang", "en").putExtra("text", "").putExtra("from", "quick").putExtra("check", check).putExtra("temp", temp);
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final int[] code = {NO_ANSWER};
        final Bundle[] out = {null};
        boolean answered = false;
        try {
            c.sendOrderedBroadcast(i, PERMISSION, new BroadcastReceiver() {
                @Override public void onReceive(Context x, Intent r) {
                    code[0] = getResultCode();
                    out[0] = getResultExtras(false);
                    done.countDown();
                }
            }, replies(), NO_ANSWER, null, null);
            answered = done.await(wait, java.util.concurrent.TimeUnit.MILLISECONDS);   // happens-before: the reply's writes
        } catch (Throwable t) { Log.w(TAG, "battery conditioning " + cmd, t); }
        if (!answered || code[0] == NO_ANSWER) return null;
        Bundle b = out[0] != null ? new Bundle(out[0]) : new Bundle();
        b.putInt("code", code[0]);
        return b;
    }

    /** The answers arrive here, not on the worker that is waiting for them. */
    private static Handler replies;
    private static synchronized Handler replies() {
        if (replies == null) {
            HandlerThread t = new HandlerThread("ccncQuickBatteryReply");
            t.start();
            replies = new Handler(t.getLooper());
        }
        return replies;
    }
}
