package dev.ccnc.automation;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import dev.ccnc.common.CarMedia;
import dev.ccnc.common.Extensions;
import dev.ccnc.common.Notice;

/**
 * Carries out one step, through what ccNC already does; nothing here talks to the car's climate or battery itself:
 *  - the front windows: the one exception, the body control module's window command as ccNC Voice sends it
 *    (Windows); the car doesn't answer, so a sent command counts as done.
 *  - climate, seats and the wheel: ccNC Climate's command receiver (dev.ccnc.action.VOICE_COMMAND, ordered, only
 *    between ccNC apps: dev.ccnc.permission.VOICE), the path ccNC Voice uses. Climate checks its Vehicle control
 *    switch and whether the car takes climate changes from the screen, and answers 1 done / 0 failed / 2 not here.
 *  - battery conditioning: ccNC Setup's same receiver (ev.condition_on / _off), which needs READY and the Mode on.
 *  - media: dev.ccnc.common.CarMedia (the mode manager's launch, CarPlay's and Bluetooth's own play / pause), as
 *    ccNC Media and Voice. Volume: MicomAudioManager.setVolume on the source's channel (getCurrentStreamType), as
 *    ccNC Home's volume popup reads it and Voice sets its own.
 *  - another app's action: that app does it (dev.ccnc.common.Extensions); its reason for a failure is only logged.
 *  - an app: only in P (other apps may not be usable while driving), except CarPlay and Android Auto.
 * Never anything about keys, secure storage or the TEE. Runs on the routine's own thread; each step returns whether
 * it worked and a short reason when not.
 */
final class Actions {
    private Actions() {}

    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND", PERMISSION = "dev.ccnc.permission.VOICE";
    static final int DONE = 1, FAILED = 0, UNAVAILABLE = 2, NO_ANSWER = -1;
    private static final int UI_NOSHOW = 0xd;   // MicomAudioManagerConstant VOLUME_SET_UI_OPTION_NOSHOW

    private static Handler replies;

    private static synchronized Handler replies() {
        if (replies == null) {
            HandlerThread t = new HandlerThread("ccncAutoReplies");
            t.start();
            replies = new Handler(t.getLooper());
        }
        return replies;
    }

    /** What a step did: ok, and the app's answer (logged; shown when a routine has failures). */
    static final class Result {
        final boolean ok;
        final String why;
        /** The answering app's result extras, if any. */
        Bundle extras;
        /** True when {@code why} isn't one of this app's own sentences (a spoken reply, an exception): log it only. */
        boolean quiet;
        Result(boolean ok, String why) { this.ok = ok; this.why = why == null ? "" : why; }
        Result quiet() { quiet = true; return this; }
        @Override public String toString() { return (ok ? "done" : "failed") + (why.isEmpty() ? "" : ": " + why); }
    }

    /** {@code pressed}: the driver started it with a star button, which opens apps in any gear by itself, too. */
    static Result run(Context c, Model.Step s, boolean pressed) {
        String y = s.type;
        try {
            if (y.equals("climate")) return command(c, "dev.ccnc.climate", "climate.power", on(s.a), null, Float.NaN, 0);
            if (y.equals("temp")) return command(c, "dev.ccnc.climate", "climate.temp_set", null, side(s.s, false), s.a / 10f, 0);
            if (y.equals("fan")) return command(c, "dev.ccnc.climate", "climate.fan_up", null, null, Math.max(1, Math.min(8, s.a)), 0);
            if (y.equals("auto")) return command(c, "dev.ccnc.climate", "climate.auto", on(s.a), null, Float.NaN, 0);
            if (y.equals("recirc")) return command(c, "dev.ccnc.climate", "climate.recirc", on(s.a), null, Float.NaN, 0);
            if (y.equals("heat_mode")) return command(c, "dev.ccnc.climate", "climate.heat", on(s.a), null, Float.NaN, 0);
            if (y.equals("ac")) return command(c, "dev.ccnc.climate", "climate.ac", on(s.a), null, Float.NaN, 0);
            if (y.equals("defrost")) return command(c, "dev.ccnc.climate", "climate.defrost", on(s.a), null, Float.NaN, 0);
            if (y.equals("rear_defog")) return command(c, "dev.ccnc.climate", "climate.rear_defog", on(s.a), null, Float.NaN, 0);
            if (y.equals("sync")) return command(c, "dev.ccnc.climate", "climate.sync", on(s.a), null, Float.NaN, 0);
            if (y.equals("driver_only")) return command(c, "dev.ccnc.climate", "climate.driver_only", on(s.a), null, Float.NaN, 0);
            if (y.equals("airflow")) return airflow(c, s.a);
            if (y.equals("seat_heat") || y.equals("seat_vent")) {
                int lv = Math.max(0, Math.min(3, s.a));
                return command(c, "dev.ccnc.climate", y.equals("seat_heat") ? "seat.heat" : "seat.vent", lv > 0, side(s.s, true), Float.NaN, lv);
            }
            if (y.equals("wheel")) return command(c, "dev.ccnc.climate", "wheel.heat", on(s.a), null, Float.NaN, 0);
            if (y.equals("battery")) return command(c, "dev.ccnc.settings", s.a != 0 ? "ev.condition_on" : "ev.condition_off", null, null, Float.NaN, 0);
            if (y.equals("set")) return set(c, s);
            if (y.equals("ext")) return ext(c, s);
            if (y.equals("window")) return window(c, s);
            if (y.equals("source")) return source(c, s.a);
            if (y.equals("play")) return play(c, s.a != 0);
            if (y.equals("volume")) return volume(c, s.a);
            if (y.equals("app")) return app(c, s.s, pressed);
            if (y.equals("notice")) { if (!s.s.trim().isEmpty()) Notice.show(c, dev.ccnc.common.Lang.asIs(s.s.trim())); return new Result(true, null); }
            if (y.equals("wait")) { SystemClock.sleep(Math.max(1, Math.min(Model.MAX_WAIT, s.a)) * 1000L); return new Result(true, null); }
        } catch (Throwable t) {
            Log.w(Store.TAG, "step " + y, t);
            return new Result(false, t.toString()).quiet();
        }
        return new Result(false, "unknown step " + y).quiet();
    }

    /** An "if" step: true / false, or null when it can't be told (no temperature reading). */
    static Boolean test(Context c, Model.Step s) {
        boolean not = s.s.startsWith("!");
        String k = not ? s.s.substring(1) : s.s;
        Boolean b = check(c, k, s.a, s.t);
        return b == null ? null : b != not;
    }

    private static Boolean check(Context c, String k, int a, String from) {
        if (k.equals("night") || k.equals("day")) return (Signals.night(c) == 1) == k.equals("night");
        if (k.equals("above") || k.equals("below")) {
            Integer t = Runner.outsideNow(c, from);
            if (t == null) return null;
            return k.equals("below") ? t < a : t > a;
        }
        if (k.equals("soc_above") || k.equals("soc_below")) {
            int v = Signals.soc(c);
            if (v <= 0) return null;   // asleep, the car reports 0
            return k.equals("soc_below") ? v < a : v > a;
        }
        if (k.startsWith("range")) {
            int v = Signals.range(c);
            if (v <= 0 || v > 1022) return null;   // 0 with the car off; above 1022 isn't a range (ccnc-common Charge)
            return k.equals("range_below") ? v < a : v > a;
        }
        if (k.equals("time") || k.equals("days")) {
            java.util.Calendar now = java.util.Calendar.getInstance();
            if (k.equals("time")) return Model.within(a, now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE));
            return (a & 0x7f) == 0 || (a & (1 << (now.get(java.util.Calendar.DAY_OF_WEEK) - 1))) != 0;
        }
        if (k.startsWith(Model.FRONT)) {
            String top = topPackage(c), key = k.substring(Model.FRONT.length());
            return top == null ? null : top.equals(key.indexOf('/') < 0 ? key : key.substring(0, key.indexOf('/')));
        }
        if (Hvac.is(k)) return ClimateRead.check(c, k, a, from);
        String[] ext = Extensions.parse(k);
        if (ext != null) {
            Bundle b = Extensions.call(c, ext[0], Extensions.CHECK, ext[1], null, EXT_CHECK_MS);
            Object v = b == null ? null : b.get("state");
            return v instanceof Boolean ? (Boolean) v : null;
        }
        if (k.equals("navi")) return Runner.navigating;
        if (k.equals("wifi")) { int v = Runner.wifiNow(c); return v < 0 ? null : v == 1; }
        int v = k.equals("parked") ? Signals.parked(c) : k.equals("charging") ? Signals.charging(c) : k.equals("call") ? Signals.call(c)
                : k.equals("carplay") ? Signals.projection(c)[0] : k.equals("aa") ? Signals.projection(c)[1]
                : k.startsWith("belt_") ? beltNow(c, k.equals("belt_driver")) : -1;
        return v < 0 ? null : v == 1;
    }

    /**
     * A seatbelt for an "if" step. "Car Turned On" can run before the ignition is on, when belts can't be read yet, so
     * this waits for them while the car is starting (Belt.Now has the rules).
     */
    private static int beltNow(Context c, boolean driver) {
        Belt.Now now = new Belt.Now();
        while (true) {
            int v = Signals.belt(c, driver);
            int r = now.step(v, Runner.carOnFor(c), SystemClock.elapsedRealtime());
            if (r != Belt.Now.WAIT) return r;
            SystemClock.sleep(500);
        }
    }

    private static Boolean on(int a) { return a != 0; }

    /** The climate's sides: "both" for the temperature means both front zones; seats also have "rear". */
    private static String side(String s, boolean seat) {
        if (s == null || s.isEmpty()) return "driver";
        if (!seat && s.equals("rear")) return "both";
        return s;
    }

    private static Result airflow(Context c, int a) {
        String m = a == 2 ? "face_feet" : a == 3 ? "feet" : a == 4 ? "feet_windshield" : "face";
        Intent extra = new Intent().putExtra("mode", m);
        return command(c, "dev.ccnc.climate", "climate.mode", true, null, Float.NaN, 0, extra);
    }

    static Result command(Context c, String pkg, String cmd, Boolean on, String side, float number, int level) {
        return command(c, pkg, cmd, on, side, number, level, null);
    }

    /** An ordered broadcast to the ccNC app that owns it, waiting for its answer (Android gives it 10 s). */
    static Result command(Context c, String pkg, String cmd, Boolean on, String side, float number, int level, Intent extra) {
        Intent i = new Intent(COMMAND).setPackage(pkg).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("cmd", cmd).putExtra("lang", "en").putExtra("text", "").putExtra("from", "automation");
        if (on != null) i.putExtra("on", on.booleanValue());
        if (side != null) i.putExtra("side", side);
        if (!Float.isNaN(number)) i.putExtra("number", number);
        if (level > 0) i.putExtra("level", level);
        if (extra != null && extra.getExtras() != null) i.putExtras(extra.getExtras());
        final CountDownLatch done = new CountDownLatch(1);
        final int[] code = {NO_ANSWER};
        final String[] said = {null};
        final Bundle[] out = {null};
        c.getApplicationContext().sendOrderedBroadcast(i, PERMISSION, new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent r) {
                code[0] = getResultCode();
                said[0] = getResultData();
                out[0] = getResultExtras(false);
                done.countDown();
            }
        }, replies(), NO_ANSWER, null, null);
        try { done.await(12, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        Log.i(Store.TAG, pkg + " " + cmd + " -> " + code[0] + " " + said[0]);
        if (code[0] == NO_ANSWER) return new Result(false, pkg.equals("dev.ccnc.settings") ? "Setup didn't answer." : pkg.equals("dev.ccnc.navi") ? "Navigation didn't answer." : "Climate didn't answer.");
        Result r = new Result(code[0] == DONE, said[0]).quiet();   // said: the app's spoken reply, written for Voice
        r.extras = out[0];
        return r;
    }

    /**
     * A command to ccNC Settings that can take seconds (auto.list, auto.set). Its receiver ends at once, so the unit's
     * other broadcasts don't wait, and the answer comes to a ResultReceiver: extras, and ok when the code is DONE.
     */
    static Result ask(Context c, String cmd, Intent extra, int seconds) {
        final CountDownLatch done = new CountDownLatch(1);
        final int[] code = {NO_ANSWER};
        final Bundle[] out = {null};
        Intent i = new Intent(COMMAND).setPackage("dev.ccnc.settings").addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("cmd", cmd).putExtra("from", "automation")
                .putExtra("answer", plain(new android.os.ResultReceiver(replies()) {
                    @Override protected void onReceiveResult(int r, Bundle b) {
                        if (b != null) b.setClassLoader(Bundle.class.getClassLoader());
                        out[0] = b;
                        code[0] = r;
                        done.countDown();
                    }
                }));
        if (extra != null && extra.getExtras() != null) i.putExtras(extra.getExtras());
        c.getApplicationContext().sendBroadcast(i, PERMISSION);
        try { done.await(seconds, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        Log.i(Store.TAG, "settings " + cmd + " -> " + code[0]);
        if (code[0] == NO_ANSWER) return new Result(false, "Setup didn't answer.");
        Result r = new Result(code[0] == DONE, null);
        r.extras = out[0];
        return r;
    }

    /** The same receiver as Android's own class: ours (a subclass) is unknown to the other app, which would crash on it. */
    private static android.os.ResultReceiver plain(android.os.ResultReceiver r) {
        android.os.Parcel p = android.os.Parcel.obtain();
        try {
            r.writeToParcel(p, 0);
            p.setDataPosition(0);
            return android.os.ResultReceiver.CREATOR.createFromParcel(p);
        } finally { p.recycle(); }
    }

    private static final long SET_AGAIN_MS = 5000;

    /** A car setting. Right after start-up the stock app that owns it may not be up yet: asked up to three times. */
    private static Result set(Context c, Model.Step s) {
        for (int tries = 1; ; tries++) {
            if (s.s.equals("disp:off") && Runner.reversing) return new Result(false, "Not while the camera is showing.");
            Result r = ask(c, "auto.set", new Intent().putExtra("id", s.s).putExtra("value", s.a), 15);
            if (r.ok) return r;
            String why = r.extras == null ? "silent" : String.valueOf(r.extras.getString("why"));
            boolean early = why.equals("silent") || why.equals("car_off");
            if (s.s.equals("disp:off")) early = false;   // not again: the owner may have turned it back on
            if (early && tries < 3) { SystemClock.sleep(SET_AGAIN_MS); continue; }
            return new Result(false, why.equals("missing") ? "This car doesn't have that setting." : why.equals("car_off") ? "The car must be on."
                    : why.equals("silent") ? "The car didn't answer." : "The car didn't accept it.");
        }
    }

    private static final long EXT_CHECK_MS = 8000, EXT_RUN_MS = 15000;

    /** Another app's action. Not asked again when it doesn't answer: it may have done it. */
    private static Result ext(Context c, Model.Step s) {
        String[] k = Extensions.parse(s.s);
        if (k == null || !Extensions.installed(c, s.s)) return new Result(false, "That app isn't installed.");
        Bundle x = new Bundle();
        x.putInt("value", s.a);
        Bundle b = Extensions.call(c, k[0], Extensions.RUN, k[1], x, EXT_RUN_MS);
        if (b == null) return new Result(false, "The app didn't answer.");
        return b.getBoolean("ok") ? new Result(true, null) : new Result(false, b.getString("why")).quiet();
    }

    /** Front windows: sent as is; the car decides (it may not move them with the car off). */
    private static Result window(Context c, Model.Step s) throws Exception {
        if (!Signals.onCar(c)) return new Result(true, "demo");
        int cmd = Windows.cmd(s.a);
        boolean d = !s.s.equals("passenger"), p = !s.s.equals("driver");
        Windows.move(d, p, cmd);
        return new Result(true, "sent");
    }

    private static Result source(Context c, int mode) {
        if (mode == Model.SCREEN_CARPLAY) return start(c, new ComponentName("com.daudio.app.dipo", "com.daudio.app.dipo.ui.DipoActivity"));
        if (mode == Model.SCREEN_AA) return androidAuto(c);
        if (mode == Model.USB_APP) return start(c, new ComponentName("com.daudio.av.app.usbmusic", "com.daudio.av.app.usbmusic.ui.MusicActivity"));
        if (!Signals.onCar(c)) return new Result(true, "demo");
        int r = CarMedia.selectMode(c, mode);
        if (r == CarMedia.LAUNCHED) { CarMedia.sourceChanged(); return new Result(true, null); }
        return new Result(false, r == CarMedia.NOT_AVAILABLE ? "That source isn't available now." : "The source didn't change.");
    }

    private static Result start(Context c, ComponentName cn) {
        if (Runner.reversing) return new Result(false, "Not while the camera is showing.");
        try {
            c.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return new Result(true, null);
        } catch (Throwable t) { return new Result(false, "That screen isn't available."); }
    }

    /**
     * Play or pause what the car plays. CarPlay and Bluetooth only have a toggle, so the now-playing feed (Runner
     * follows it, as ccNC Voice does) decides whether to press it: already as asked, nothing is sent.
     */
    private static Result play(Context c, boolean play) {
        if (!Signals.onCar(c)) return new Result(true, "demo");
        Boolean now = Runner.playing();
        int mode = CarMedia.currentMode(c);
        boolean toggle = mode == 0x73 || mode == CarMedia.MODE_BLUETOOTH;
        if (toggle && now == null) return new Result(false, "Couldn't tell if media is playing.");   // a toggle could do the opposite
        if (toggle && now == play) return new Result(true, "already");
        if (mode == 0x73 && CarMedia.carPlayPlayPause(c)) return new Result(true, null);
        if (mode == CarMedia.MODE_BLUETOOTH && CarMedia.btPlayPause(c)) return new Result(true, null);
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            int k = play ? KeyEvent.KEYCODE_MEDIA_PLAY : KeyEvent.KEYCODE_MEDIA_PAUSE;
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, k));
            am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, k));
            return new Result(true, null);
        } catch (Throwable t) { return new Result(false, "Play / pause didn't work."); }
    }

    /** Media volume 0..45 on the channel of the source playing now. */
    private static Result volume(Context c, int level) {
        level = Math.max(0, Math.min(Model.MAX_VOLUME, level));
        if (!Signals.onCar(c)) return new Result(true, "demo");
        try {
            Class<?> k = Class.forName("com.hkmc.media.MicomAudioManager");
            Object m = k.getConstructor(Context.class).newInstance(c.getApplicationContext());
            int stream = (Integer) k.getMethod("getCurrentStreamType").invoke(m);
            if (stream <= 0) return new Result(false, "No source is playing.");
            Method set = k.getMethod("setVolume", int.class, int.class, int.class);
            set.invoke(m, stream, level, UI_NOSHOW);
            return new Result(true, "stream " + stream);
        } catch (Throwable t) {
            Log.w(Store.TAG, "volume", t);
            return new Result(false, "The volume didn't change.");
        }
    }

    /**
     * Android Auto's screen, as ccNC Home opens it (Projection.openAndroidAuto): its MainActivity isn't exported. While
     * a phone is connected, its GPM_CUSTOM_SHORTCUT broadcast shows the screen and leaves the audio alone; if the
     * connection can't be read, the mode manager's launch (which also makes Android Auto the audio source).
     */
    private static Result androidAuto(Context c) {
        if (Runner.reversing) return new Result(false, "Not while the camera is showing.");
        if (!Signals.onCar(c)) return new Result(true, "demo");
        int aa = Signals.projection(c)[1];
        if (aa == 0) return new Result(false, "Android Auto isn't connected.");
        if (aa == 1) {
            try {
                c.sendBroadcast(new Intent("com.hkmc.intent.action.GPM_CUSTOM_SHORTCUT").setPackage(Apps.AA_PKG));
                return new Result(true, "shortcut");
            } catch (Throwable t) { Log.w(Store.TAG, "GPM_CUSTOM_SHORTCUT", t); }
        }
        int r = CarMedia.launchMode(c, 0x74);
        if (r == CarMedia.LAUNCHED) return new Result(true, null);
        return new Result(false, r == CarMedia.NOT_AVAILABLE ? "Android Auto isn't connected." : "Android Auto didn't open.");
    }

    private static Result app(Context c, String pkg, boolean pressed) {
        if (pkg == null || pkg.isEmpty()) return new Result(false, "No app chosen.");
        // CarPlay and Android Auto are made for driving: they open in any gear. Other apps only in P (unknown counts as driving).
        if (!pressed && !Apps.projection(pkg) && Signals.parked(c) != 1) return new Result(false, "Apps open only in P.");
        if (Runner.reversing) return new Result(false, "Not while the camera is showing.");
        if (Apps.androidAuto(pkg)) return androidAuto(c);
        Intent i = Apps.launch(c, pkg);
        if (i == null) return new Result(false, "That app isn't installed.");
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            if (pkg.startsWith(DIPO)) keepCarPlay(c.getApplicationContext(), i);
            return new Result(true, null);
        } catch (Throwable t) { return new Result(false, "That app didn't open."); }
    }

    private static final String DIPO = "com.daudio.app.dipo";
    private static final long KEEP_MS = 8000, KEEP_MAX_MS = 12000, KEEP_TICK_MS = 500;

    /**
     * CarPlay opened by a routine: when CarPlay has just connected, the stock CarPlay service opens it itself and then
     * sends the head unit Home (on the car, 1.6 to 3.5 s after the routine opened it), which covered the routine's
     * CarPlay; at start-up CarPlay may also not reach the top at first. So for 8 s (longer while CarPlay keeps coming up,
     * at most 12 s), whenever the home screen is on top and CarPlay is connected, CarPlay is opened again: up to 3 times
     * since CarPlay was last on top, 1 s apart, 6 in all. Each change of the top screen meanwhile is logged.
     */
    private static void keepCarPlay(final Context c, final Intent i) {
        final Handler h = new Handler(android.os.Looper.getMainLooper());
        final long start = SystemClock.elapsedRealtime();
        h.postDelayed(new Runnable() {
            private String last;
            private int again, total;
            private long againAt, until = start + KEEP_MS;
            @Override public void run() {
                String top = topPackage(c);
                long now = SystemClock.elapsedRealtime();
                if (top != null && !top.equals(last)) { last = top; Log.i(Store.TAG, "  on top: " + top); }
                if (DIPO.equals(top)) { again = 0; until = Math.min(Math.max(until, now + 4000), start + KEEP_MAX_MS); }
                else if (top != null && isHome(c, top) && !Runner.reversing && again < 3 && total < 6 && now - againAt >= 1000
                        && Signals.projection(c)[0] != 0) {   // unknown counts as connected: early in a boot it can't be read
                    again++;
                    total++;
                    againAt = now;
                    Log.i(Store.TAG, "  CarPlay was covered by the home screen: opened again");
                    try { c.startActivity(i); } catch (Throwable t) { Log.w(Store.TAG, "CarPlay again", t); }
                }
                if (now < until) h.postDelayed(this, KEEP_TICK_MS);
            }
        }, KEEP_TICK_MS);
    }

    /** The package on top of the screen, or null. */
    private static String topPackage(Context c) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            java.util.List<android.app.ActivityManager.RunningTaskInfo> t = am.getRunningTasks(1);
            return t == null || t.isEmpty() || t.get(0).topActivity == null ? null : t.get(0).topActivity.getPackageName();
        } catch (Throwable t) { return null; }
    }

    /** Whether the package is a home screen (ccNC Home or the stock one). */
    private static boolean isHome(Context c, String pkg) {
        try {
            for (android.content.pm.ResolveInfo r : c.getPackageManager().queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0))
                if (r.activityInfo != null && pkg.equals(r.activityInfo.packageName)) return true;
        } catch (Throwable ignored) { }
        return false;
    }
}
