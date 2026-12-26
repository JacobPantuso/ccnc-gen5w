package dev.ccnc.settings.sections;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import dev.ccnc.common.Notice;
import dev.ccnc.settings.api.Car;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Host;
import dev.ccnc.settings.api.Page;

/**
 * Utility Mode (the high-voltage battery runs climate and power while parked). The EV3 settings table lists it (key 5) as
 * a menu with no rows, as its own screen is a single button, so ccNC draws the row itself.
 *
 * State: HEVManager.getHEVStatus(VCU_UTILMODUSMSTA 0x50): 1 off, 2 on, 0 not reported or not on this car. Turning on, as the
 * stock button does: HEVManager.setUtilModeSet(2) (EV3 l/1 -> a/a/c request 0x3d; 0x3d is EV3's own number, not a HEV flag).
 * VCU_UTILMODWRNMSGSTA 0x51 = 2 means the conditions aren't met (EV Ready and in P). Only the car's Start button ends it:
 * the stock button is disabled while it's on.
 */
final class EvUtility {
    private EvUtility() { }

    /** The setting's key in the EV3 table. */
    static final int KEY = 5;
    private static final String TAG = "ccncSetup", HEV = "com.hkmc.hev.HEVManager";
    private static final int STATE = 0x50, WARNING = 0x51, OFF = 1, ON = 2;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    /** Until when the switch shows on while the car hasn't answered yet; the latest request's number. */
    private static long askedUntil;
    private static int asks;

    private static int flag(Context x, int f) { return Car.getInt(Car.manager(x, HEV), "getHEVStatus", f, -1); }

    /** The car has it: it reports 1 or 2 now, or did before (0 comes and goes while the car starts). */
    static boolean has(Context x) {
        Object m = Car.manager(x, HEV);
        if (m == null || !Car.hasMethod(m, "setUtilModeSet")) return false;
        int v = flag(x, STATE);
        SharedPreferences p = x.getSharedPreferences("ev_utility", Context.MODE_PRIVATE);
        if (v == OFF || v == ON) {
            if (!p.getBoolean("seen", false)) p.edit().putBoolean("seen", true).apply();
            return true;
        }
        return p.getBoolean("seen", false);
    }

    private static boolean on(Context x) { return flag(x, STATE) == ON || android.os.SystemClock.uptimeMillis() < askedUntil; }

    static void row(Page p, final String title) {
        final Context x = p.context();
        p.drill(title, new Fn.Str() { @Override public String get() { return on(x) ? "On" : "Off"; } }, new Fn.Build() {
            @Override public void build(final Page q) {
                q.toggle(title, "Keeps climate and power on while parked.",
                        new Fn.Bool() { @Override public boolean get() { return on(x); } },
                        new Fn.SetBool() { @Override public void set(boolean want) {
                            if (want) turnOn(x, q.host());
                            else Notice.show(x, "Press the car's Start button to turn off Utility Mode.");
                        } });
            }
        });
    }

    private static void turnOn(final Context x, final Host host) {
        // The warning stays at 2 after a refused try: one that was there before this try says nothing about it.
        final boolean[] stale = {flag(x, WARNING) == 2};
        boolean ok = Car.invoke(Car.manager(x, HEV), "setUtilModeSet", new Class<?>[] { int.class }, ON);
        Log.i(TAG, "ev: utility mode on: setUtilModeSet(2) " + (ok ? "sent" : "failed") + ", state " + flag(x, STATE));
        if (!ok) { Notice.warn(x, "Couldn't turn on Utility Mode."); return; }
        askedUntil = android.os.SystemClock.uptimeMillis() + 5000;
        final int n = ++asks;
        final long[] waited = {0};
        ui.postDelayed(new Runnable() { @Override public void run() {
            if (n != asks) return;
            waited[0] += 500;
            int st = flag(x, STATE), w = flag(x, WARNING);
            if (w != 2) stale[0] = false;
            if (st != ON && (w != 2 || stale[0]) && waited[0] < 5000) { ui.postDelayed(this, 500); return; }
            Log.i(TAG, "ev: utility mode state " + st + ", warning " + w + " after " + waited[0] + " ms");
            askedUntil = 0;
            if (st != ON) Notice.warn(x, "Utility Mode didn't turn on. The car must be on and in Park.");
            try { host.refresh(); } catch (Throwable ignored) { }
        } }, 500);
    }
}
