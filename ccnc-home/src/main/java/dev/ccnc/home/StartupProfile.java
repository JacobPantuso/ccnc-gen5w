package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

import dev.ccnc.common.ProfileCache;
import dev.ccnc.common.Profiles;
import dev.ccnc.common.StartupChooser;
import dev.ccnc.common.StartupHold;
import dev.ccnc.common.StartupScreen;

/**
 * ccNC Profile's "Default Profile" and "Auto-Advance" on the stock start-up profile screen (SystemUI's ConsentScreen:
 * the agreement, the three profiles and Confirm), without changing SystemUI. Once per start, when that screen is
 * ready (sys.boot.enabled_screen=true), it:
 *   1. selects the default profile with the screen's own broadcast CHANGE_FOCUS_CONSENT (userType, fromWhere=0),
 *      unless it's "Last Used" or the profile has a password (the car asks for it after Confirm anyway);
 *   2. after the auto-advance time, confirms with HIDE_CONSENT_SCREEN, exactly what Confirm does.
 * Auto-advance only acts here once the owner chose a value in Setup (the stock screen keeps its own 10 s timer
 * otherwise), and only for values under 10 s; Off (-1) leaves it alone too. Runs from Home's start and from BOOT_COMPLETED,
 * whichever comes first, and only within the first minutes after the unit starts.
 *
 * With ccNC's SystemUI step (LivePatch "consent", see dev.ccnc.common.StartupScreen) it opens ccNC's start-up chooser
 * instead (dev.ccnc.common.StartupChooser), shown on top of the stock screen; it does both through the stock screen's
 * own checks. The chooser runs here in Home's process, which is already up, with Home's copy of ccNC Profile's photos
 * and settings (ProfileCache), so no other app has to start first; ccNC Profile's service is only the fallback.
 * While the start-up screen may still come, Home holds its background work (StartupHold) so the chooser gets the
 * head unit to itself. Without the SystemUI step everything below is as before.
 */
public final class StartupProfile extends BroadcastReceiver {
    static final String TAG = "ccncStartup";
    static final String FOCUS = "com.mobis.intent.action.CHANGE_FOCUS_CONSENT";
    static final String HIDE = "com.mobis.intent.action.HIDE_CONSENT_SCREEN";
    static final int STOCK_AUTO = 10;
    /**
     * Early confirm stays off until ccNC can check reverse gear / the rear camera itself: HIDE_CONSENT_SCREEN calls
     * ConsentScreen.confirm() directly, skipping the checks the stock 10 s timer makes (early camera, reverse, ACC,
     * valet, locale dialog). Until then only the default profile is selected; the stock timer or Confirm continues.
     */
    static final boolean EARLY_CONFIRM = false;
    private static boolean started;

    static final String ACC = "com.hkmc.intent.action.ACTION_ACC_STATUS_CHANGED";
    /** What makes SystemUI's ConsentScreen manager (consentscreen.D) create a new start-up screen after a soft start. */
    static final String SHOW_CONSENT = "com.mobis.user_profile.intent.action.SHOW_CONSENT",
            POWER_ON = "com.hkmc.intent.action.SYSTEM_POWERON";

    /** Emulator preview, debuggable builds only: am broadcast -n dev.ccnc.home/.StartupProfile -a dev.ccnc.home.STARTUP_PREVIEW */
    static final String PREVIEW = "dev.ccnc.home.STARTUP_PREVIEW";

    @Override public void onReceive(Context c, Intent i) {
        String a = i == null ? null : i.getAction();
        // Creta fork, HMG-API mod: the volume bar runs from boot (and after any start signal), not only once Home's screen
        // was opened: the mod's system_server hook leaves the stock strip on whenever the bar isn't running.
        if (dev.ccnc.common.Backend.hmgapi()) try { c.startService(new Intent(c, VolumeOsdService.class)); } catch (Throwable t) { }
        if (dev.ccnc.common.WelcomeVideo.ACTION.equals(a)) {
            String s = dev.ccnc.common.WelcomeVideo.note(i);
            if (s != null) StartupDiary.note(c, s);
            return;
        }
        StartupDiary.note(c, "signal " + (a == null ? "?" : a.substring(a.lastIndexOf('.') + 1))
                + (ACC.equals(a) && i.getExtras() != null ? " " + i.getExtras().toString().replace("Bundle", "") : ""));
        // A new start (cold boot, or waking from sleep): the Trip card counts from here.
        if (SHOW_CONSENT.equals(a) || POWER_ON.equals(a) || android.content.Intent.ACTION_BOOT_COMPLETED.equals(a)) {
            Trip.start(c);
            Week.started(c);
        }
        // The Weekly Trips card: a reading at every start and ignition change, so drives made away from Home count.
        if (ACC.equals(a) || SHOW_CONSENT.equals(a) || POWER_ON.equals(a)) Week.sample(c);
        if (ACC.equals(a) || SHOW_CONSENT.equals(a) || POWER_ON.equals(a)) again(c, a.substring(a.lastIndexOf('.') + 1));
        else if (PREVIEW.equals(a)) preview(c);
        else run(c);
    }

    private static void preview(final Context c) {
        StartupHold.hold();
        if (!StartupChooser.open(c, true, DATA, new Runnable() { @Override public void run() { StartupHold.release("preview closed"); } }))
            StartupHold.release("preview not opened");
    }

    private static final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Home's copy of ccNC Profile's photos and settings (ccNC Profile isn't woken at start-up). */
    static final StartupChooser.Data DATA = new StartupChooser.Data() {
        @Override public android.graphics.Bitmap photo(Context c, int id) { return ProfileCache.photo(c, id, false); }
        @Override public int defaultProfile(Context c) { return ProfileCache.setting(c, "default_profile", -1, false); }
        @Override public int autoAdvance(Context c) { return ProfileCache.setting(c, "auto_advance", 3, false); }
    };

    /** Opens the chooser in Home's process (from any thread); ccNC Profile's service if that can't be done. */
    static void openChooser(final Context c, final String how) {
        main.post(new Runnable() { @Override public void run() {
            if (StartupChooser.running()) { Log.i(TAG, "start-up chooser already open (" + how + ")"); StartupDiary.note(c, "chooser already open (" + how + ")"); return; }
            StartupHold.hold();
            boolean ok;
            try {
                ok = StartupChooser.open(c, false, DATA, new Runnable() { @Override public void run() {
                    StartupDiary.note(c, "chooser closed");
                    StartupHold.release("start-up chooser closed");
                    main.postDelayed(new Runnable() { @Override public void run() { ProfileCache.refresh(c); } }, 5000);
                } });
            } catch (Throwable t) {
                Log.w(TAG, "start-up chooser in Home", t);
                ok = false;
            }
            if (ok) { Log.i(TAG, "start-up chooser opened in Home (" + how + ")"); StartupDiary.note(c, "chooser opened (" + how + ")"); return; }
            StartupDiary.note(c, "chooser couldn't open in Home (" + how + ")");
            StartupHold.release("start-up chooser not opened here");
            main.postDelayed(new Runnable() { @Override public void run() { ProfileCache.refresh(c); } }, 5000);
            if (StartupScreen.startChooser(c)) Log.i(TAG, "start-up chooser started in ccNC Profile (" + how + ")");
        } });
    }

    private static boolean watching;
    private static long watchUntil;

    /**
     * A soft start (the car switched off and on while the head unit only slept): nothing restarts, but SystemUI makes
     * a new start-up screen when the user-profile service asks (SHOW_CONSENT), at power on, or on an ACC change (logic
     * off with a password set); the screen sets sys.boot.confirm_screen=false. Each of these starts, or extends, one
     * watcher that waits up to 30 s for such a screen and opens ccNC's chooser over it, as at a full start. There is no
     * lock-out: switching the car off (several ACC changes) used to block the next start for 15 s, and the screen
     * could come after the old 10 s wait. When the car makes no new screen (a short off), Home stays, as stock.
     * Only with ccNC's SystemUI step.
     */
    static void again(Context ctx, final String why) {
        final Context c = ctx.getApplicationContext();
        if (dev.ccnc.common.Backend.hmgapi()) return;   // the HMG-API mod's SystemUI hook opens the chooser itself (see run())
        synchronized (StartupProfile.class) {
            watchUntil = SystemClock.elapsedRealtime() + 30000;
            if (watching) { StartupDiary.note(c, "watch extended (" + why + ")"); return; }
            watching = true;
        }
        Log.i(TAG, "watching for the start-up screen (" + why + ")");
        StartupDiary.note(c, "watching 30 s (" + why + ")");
        new Thread(new Runnable() { @Override public void run() {
            try {
                if (!StartupScreen.patchActive()) { StartupDiary.note(c, "SystemUI step not active: stock screen only"); return; }
                while (true) {
                    StartupDiary.track(c, "watch");
                    if (StartupScreen.pending() && !dev.ccnc.common.StartupChooser.running()) {
                        StartupDiary.note(c, "screen pending: opening chooser (" + why + ")");
                        openChooser(c, "soft start, " + why);
                        return;
                    }
                    synchronized (StartupProfile.class) { if (SystemClock.elapsedRealtime() >= watchUntil) { StartupDiary.note(c, "watch ended, no pending screen"); return; } }
                    SystemClock.sleep(250);
                }
            } finally {
                synchronized (StartupProfile.class) { watching = false; }
            }
        } }, "ccncStartupAgain").start();
    }

    static synchronized void run(Context ctx) {
        if (started) return;
        started = true;
        final Context c = ctx.getApplicationContext();
        StartupDiary.note(c, "Home process started");
        if (dev.ccnc.common.Backend.hmgapi()) {
            // The HMG-API mod: ccNC's chooser is drawn by the mod's SystemUI hook inside the stock start-up screen, which
            // selects the default profile and continues itself. Nothing here: a second selection from Home could land
            // after the driver's own tap. Without the hook (a point missing on this car) the stock screen is left as it is.
            StartupDiary.note(c, "HMG-API mod: the start-up chooser is the SystemUI hook's");
            return;
        }
        if (SystemClock.elapsedRealtime() > 5 * 60 * 1000L) {         // not a fresh start (Home restarted later)
            ProfileCache.refresh(c);
            again(c, "Home started");   // Home's process can be restarted on a soft start: a start-up screen may be waiting
            return;
        }
        StartupHold.hold();   // (main thread) until it's known whether the start-up screen comes, then until it's gone
        new Thread(new Runnable() { @Override public void run() {
            if (StartupScreen.patchActive()) {
                // Home can be up before SystemUI has made its start-up screen: give it a moment to exist.
                long wait = SystemClock.elapsedRealtime() + 30000;
                while (!"true".equals(prop("sys.boot.show_screen")) && SystemClock.elapsedRealtime() < wait) { StartupDiary.track(c, "start-up"); SystemClock.sleep(300); }
                if (StartupScreen.pending()) {
                    StartupDiary.note(c, "fresh start, screen pending: opening chooser");
                    openChooser(c, "start-up");
                    return;
                }
                StartupDiary.note(c, "fresh start, no pending screen");
            } else {
                StartupDiary.note(c, "fresh start, SystemUI step not active");
            }
            main.post(new Runnable() { @Override public void run() { StartupHold.release("no ccNC start-up chooser"); } });
            main.postDelayed(new Runnable() { @Override public void run() { ProfileCache.refresh(c); } }, 5000);
            int def = Profiles.setting(c, "default_profile", -1);
            int auto = Profiles.setting(c, "auto_advance", 3);
            boolean early = EARLY_CONFIRM && Profiles.setting(c, "auto_advance_custom", 0) == 1 && auto >= 0 && auto < STOCK_AUTO;
            if (def < 0 && !early) return;                              // nothing to do: all stock
            long until = SystemClock.elapsedRealtime() + 120000;
            while (!"true".equals(prop("sys.boot.enabled_screen"))) {
                if (SystemClock.elapsedRealtime() > until) { Log.i(TAG, "start-up screen never became ready"); return; }
                SystemClock.sleep(400);
            }
            SystemClock.sleep(600);                                    // let the screen finish laying out its buttons
            if ("true".equals(prop("sys.boot.confirm_screen"))) { Log.i(TAG, "start-up screen already confirmed"); return; }
            if (def >= 0 && def < Profiles.COUNT) {
                if (Profiles.needsPassword(c, def)) Log.i(TAG, "default profile " + def + " has a password: left on the key's profile");
                else {
                    c.sendBroadcast(new Intent(FOCUS).putExtra("userType", def).putExtra("fromWhere", 0));
                    Log.i(TAG, "selected default profile " + def);
                }
            }
            if (early) {
                SystemClock.sleep(Math.max(0, auto) * 1000L + 300);
                c.sendBroadcast(new Intent(HIDE));
                Log.i(TAG, "confirmed the start-up screen after " + auto + " s");
            }
        } }, "ccncStartup").start();
    }

    static String prop(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return (String) sp.getMethod("get", String.class, String.class).invoke(null, key, "");
        } catch (Throwable t) { return ""; }
    }
}
