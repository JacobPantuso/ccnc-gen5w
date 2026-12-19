package dev.ccnc.home;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import dev.ccnc.common.SystemChanges;

/**
 * Binds to ccNC Climate's KeepWarm service while the climate step is applied (the car's climate and seat buttons open
 * ccNC Climate), as CamLaunch does for ccNC Camera. Climate's process then ranks with Home's and stays loaded, so a
 * climate or seat button doesn't wait for a cold start: 1.2-1.6 s to the climate screen on an Ioniq 6, against 0.2 s warm
 * (logs 2026-12-06 and 2026-12-17). If Climate's process dies, the binding (BIND_AUTO_CREATE) brings it back; after an
 * update or reinstall (which force-stops it, and a binding never comes back from that) it is made again.
 */
final class ClimateWarm {
    private static final String TAG = "ccncClimateWarm";
    private static final String PKG = "dev.ccnc.climate";
    private static boolean on;
    private static ServiceConnection conn;

    private ClimateWarm() { }

    static void install(Context c) {
        if (on) return;
        on = true;
        final Context app = c.getApplicationContext();
        keepWarm(app);
        IntentFilter pf = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pf.addDataScheme("package");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                if (i.getData() == null || !PKG.equals(i.getData().getSchemeSpecificPart())) return;
                Log.i(TAG, "ccNC Climate installed or updated: binding again");
                keepWarm(app);
            }
        }, pf);
    }

    private static void keepWarm(Context app) {
        if (!"applied".equals(SystemChanges.record("climate"))) return;
        if (conn != null) {
            try { app.unbindService(conn); } catch (Throwable ignored) { }
            conn = null;
        }
        try {
            ServiceConnection c = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName n, IBinder b) { Log.i(TAG, "ccNC Climate kept warm"); }
                @Override public void onServiceDisconnected(ComponentName n) { Log.w(TAG, "ccNC Climate process gone"); }
            };
            boolean ok = app.bindService(new Intent().setComponent(new ComponentName(PKG, PKG + ".KeepWarm")),
                    c, Context.BIND_AUTO_CREATE);
            if (ok) conn = c;
            else {
                try { app.unbindService(c); } catch (Throwable ignored) { }
                Log.w(TAG, "ccNC Climate's KeepWarm not found");
            }
        } catch (Throwable t) {
            Log.w(TAG, "ccNC Climate not kept warm: " + t);
        }
    }
}
