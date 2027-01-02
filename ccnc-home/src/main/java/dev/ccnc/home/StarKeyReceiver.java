package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import dev.ccnc.common.Notice;
import dev.ccnc.common.StarKey;

/**
 * A press of a star button (☆ on the head unit, ★ on the steering wheel) set to a ccNC app in ccNC Setup: the mode
 * service broadcasts the action the button is set to, and this opens the app. In Home because Home is never a "stopped"
 * package (those don't get the broadcast).
 *
 * On some firmware, holding a star button sends its None action whatever it is set to, and the stock Button settings app then opens its
 * own page for it, which sets an action it doesn't know back to None. So while the button opens a ccNC app, the hold
 * opens ccNC Setup's page for it instead: ordered broadcasts, this receiver at 1000 and the stock one at 0.
 */
public final class StarKeyReceiver extends BroadcastReceiver {
    /** Other receivers of a held star button; they still get a copy after the broadcast is stopped. */
    private static final String[] HOLD_WATCHERS = {"com.nemesis.manager", "com.daudio.app.voicememo"};

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (StarKey.RESET.equals(a)) { reset(c); return; }
        if (StarKey.HEAD_NONE.equals(a) || StarKey.WHEEL_NONE.equals(a)) { held(c, i, StarKey.WHEEL_NONE.equals(a)); return; }
        String pkg = StarKey.pkg(a);
        if (pkg == null) return;
        String top = HardKeyReceiver.top(c);
        android.content.SharedPreferences before = c.getSharedPreferences("star", Context.MODE_PRIVATE);
        if (pkg.equals(top)) { again(c, StarKey.again(c, a), before.getString(a, "")); return; }
        before.edit().putString(a, top).apply();
        try {
            Intent open = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (open == null) { Notice.warn(c.getApplicationContext(), "That app isn't installed."); return; }
            c.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Log.i(HardKeyReceiver.TAG, "star button -> " + pkg);
        } catch (Throwable t) { Log.w(HardKeyReceiver.TAG, "star button: can't open " + pkg, t); }
    }

    /** Pressed with the button's app already on screen: what ccNC Setup says to do then. {@code last}: what it was opened over. */
    private static void again(Context c, int what, String last) {
        Log.i(HardKeyReceiver.TAG, "star button again: " + what + " last=" + last);
        try {
            if (what == StarKey.AGAIN_HOME) home(c);
            else if (what == StarKey.AGAIN_PHONE) {
                Projection.State s = Projection.read(c);
                if (s.none()) Notice.warn(c.getApplicationContext(), "No phone is connected.");
                else if (s.carplay) carPlay(c);
                else Projection.openAndroidAuto(c);
            } else if (what == StarKey.AGAIN_LAST) {
                // A phone that has disconnected since has no screen to go back to.
                Intent i = null;
                if (Projection.CARPLAY_PKG.equals(last)) { if (Projection.read(c).carplay) { carPlay(c); return; } }
                else if (Projection.ANDROID_AUTO_PKG.equals(last)) { if (Projection.read(c).androidAuto && Projection.openAndroidAuto(c)) return; }
                else if (!last.isEmpty() && !last.equals(c.getPackageName())) i = c.getPackageManager().getLaunchIntentForPackage(last);
                if (i == null) home(c); else c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        } catch (Throwable t) { Log.w(HardKeyReceiver.TAG, "star button again", t); }
    }

    private static void carPlay(Context c) {
        c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(Projection.CARPLAY_PKG, Projection.CARPLAY_PKG + ".ui.DipoActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static void home(Context c) {
        c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void held(Context c, Intent i, boolean wheel) {
        try {
            if (!isOrderedBroadcast() || !StarKey.ours(prop(wheel ? StarKey.WHEEL_PROP : StarKey.HEAD_PROP))) return;
            c.startActivity(new Intent().setClassName(HardKeyReceiver.SETTINGS_PKG, HardKeyReceiver.SETTINGS_PKG + ".MainActivity")
                    .putExtra("open", "com.android.ButtonSettings").putExtra("star", wheel ? "wheel" : "head")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            abortBroadcast();
            for (String p : HOLD_WATCHERS) {
                try { c.sendBroadcast(new Intent(i).setComponent(null).setPackage(p)); } catch (Throwable ignored) { }
            }
            Log.i(HardKeyReceiver.TAG, "star button held -> ccNC Setup");
        } catch (Throwable t) { Log.w(HardKeyReceiver.TAG, "star button held: left to the stock page", t); }
    }

    /**
     * Uninstall (preun.sh): a button that opens a ccNC app goes back to the stock None. Through the mode service, which
     * keeps the action in memory and would go on sending ours if only the property were changed.
     */
    private static void reset(Context c) {
        try {
            Class<?> k = Class.forName("com.hkmc.mode.ModeManager");
            Object mm = k.getConstructor(Context.class).newInstance(c.getApplicationContext());
            if (StarKey.ours(prop(StarKey.HEAD_PROP))) {
                k.getMethod("setCustomKey", String.class).invoke(mm, StarKey.HEAD_NONE);
                Log.i(HardKeyReceiver.TAG, "star button (head unit) set to None");
            }
            if (StarKey.ours(prop(StarKey.WHEEL_PROP))) {
                k.getMethod("setKey", int.class, String.class).invoke(mm, StarKey.WHEEL_KEY, StarKey.WHEEL_NONE);
                Log.i(HardKeyReceiver.TAG, "star button (steering wheel) set to None");
            }
        } catch (Throwable t) { Log.w(HardKeyReceiver.TAG, "star button reset", t); }
    }

    private static String prop(String key) throws Exception {
        return (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, key);
    }
}
