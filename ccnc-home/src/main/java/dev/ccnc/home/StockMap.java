package dev.ccnc.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;
import android.view.Surface;

/**
 * The car's own navigation as a source for the Map card: the live map it draws for the stock home screen's widget. The
 * calls are the ones the stock launcher makes (InterfaceService: surfaceCreatedEx, surfaceChanged, surfaceDestroyedEx);
 * the engine only knows that launcher's package and class, so they are passed on its behalf. It draws 836 x 720, takes no
 * touches and shows no turn instructions. Without the LivePatch step "navimap" it draws nothing while ccNC Home is in
 * front, so it isn't even asked then.
 */
final class StockMap implements MapPane.Source {
    static final String TAG = "ccncStockMap", PKG = "com.mnsoft.navi";
    private static final String TOKEN = PKG + ".IInterfaceService";
    private static final String HOME = "com.android.launcher3", HOME_CLASS = HOME + ".view.Launcher";
    private static final int CHANGED = 0x02, CREATED_EX = 0x12, DESTROYED_EX = 0x13;

    private final Context ctx;
    private IBinder navi;
    private Surface surface;
    private boolean bound, given;
    private volatile boolean up;
    private final Runnable changed;

    /** @param changed run on the main thread when the navigation came or went */
    StockMap(Context c, Runnable changed) { ctx = c.getApplicationContext(); this.changed = changed; }

    static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    /** Installed, and patched to draw for ccNC Home (a debug build doesn't ask for the patch). */
    static boolean available(Context c) {
        return installed(c) && (dev.ccnc.common.SystemChanges.live("navimap")
                || (c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0);
    }

    @Override public int width() { return 836; }
    @Override public int height() { return 720; }
    /** It says nothing about the picture: the first frames uncover it, and it is covered when its app goes. */
    @Override public boolean showing() { return up; }
    @Override public int frames() { return 2; }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, final IBinder b) {
            up = true;
            MapPane.io().post(new Runnable() { @Override public void run() { navi = b; give(); } });
            changed.run();
        }
        @Override public void onServiceDisconnected(ComponentName n) {
            up = false;
            changed.run();
            MapPane.io().post(new Runnable() { @Override public void run() { navi = null; given = false; } });
        }
    };

    @Override public void attach(Surface s) {
        surface = s;
        try {
            bound = true;
            if (!ctx.bindService(new Intent().setClassName(PKG, PKG + ".InterfaceService"), conn, Context.BIND_AUTO_CREATE))
                Log.w(TAG, "can't reach the navigation");
        } catch (Throwable t) { Log.w(TAG, "bind", t); }
    }

    @Override public void detach() {
        if (given) {
            Parcel d = start();
            d.writeString(HOME); d.writeString(HOME_CLASS); d.writeString("");
            send(DESTROYED_EX, d);
        }
        given = false; surface = null; navi = null;
        if (bound) try { ctx.unbindService(conn); } catch (Throwable ignored) { }
        bound = false;
    }

    private void give() {
        if (given || surface == null || navi == null || !surface.isValid()) return;
        Parcel d = start();
        d.writeString(HOME); d.writeString(HOME_CLASS);
        d.writeInt(1); surface.writeToParcel(d, 0);
        given = send(CREATED_EX, d);
        if (!given) return;
        d = start();
        d.writeString("");
        d.writeInt(1);   // the pixel format; the engine only checks it isn't zero
        d.writeInt(width()); d.writeInt(height());
        send(CHANGED, d);
        Log.i(TAG, "surface given");
    }

    private static Parcel start() { Parcel d = Parcel.obtain(); d.writeInterfaceToken(TOKEN); return d; }

    private boolean send(int code, Parcel d) {
        Parcel r = Parcel.obtain();
        try { boolean ok = navi != null && navi.transact(code, d, r, 0); r.readException(); return ok; }
        catch (Throwable t) { Log.w(TAG, "call " + code, t); return false; }
        finally { d.recycle(); r.recycle(); }
    }
}
