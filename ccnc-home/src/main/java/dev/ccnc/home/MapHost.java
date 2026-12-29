package dev.ccnc.home;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import android.view.Surface;

/**
 * Home's side of the phone's map: a second CarPlay display (HomeRoute) drawn into Home's Map card. The renderer lives in
 * the CarPlay app, binds this service and offers itself; Home then hands it a surface while the card is on screen. Only
 * map pictures go through here: no keys, no route, nothing Home sends about the phone. The protocol is in
 * ccnc-home/MAP-HOST.md; the rules are MapLink's.
 */
public final class MapHost extends Service {
    static final String TAG = "ccncMapHost";
    static final String HOST = "dev.ccnc.home.IMapHost", SINK = "dev.ccnc.home.IMapSink", OWNER = "dev.ccnc.home.IMapOwner";
    static final int OFFER = IBinder.FIRST_CALL_TRANSACTION;
    static final int ATTACH = IBinder.FIRST_CALL_TRANSACTION, DETACH = ATTACH + 1;
    static final int STATE = IBinder.FIRST_CALL_TRANSACTION;

    static final MapLink link = new MapLink();
    private static final Handler ui = new Handler(Looper.getMainLooper());
    /** Told (main thread) when a renderer came, went or changed what it shows: set by HomeActivity. */
    static Runnable changed;

    private static final Runnable tell = new Runnable() { @Override public void run() { if (changed != null) changed.run(); } };
    private static void changed() { ui.removeCallbacks(tell); ui.post(tell); }

    private boolean debuggable;

    @Override public void onCreate() {
        super.onCreate();
        debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    private final Binder host = new Binder() {
        @Override protected boolean onTransact(int code, Parcel d, Parcel r, int flags) throws RemoteException {
            if (code != OFFER) return super.onTransact(code, d, r, flags);
            if (!MapLink.trusted(getCallingUid(), debuggable)) throw new SecurityException("system callers only");
            d.enforceInterface(HOST);
            int version = d.readInt();
            final IBinder sink = d.readStrongBinder();
            boolean ok = link.offer(version, sink);
            Log.i(TAG, "offer, version " + version + (ok ? "" : ": not taken"));
            if (ok) {
                try {
                    sink.linkToDeath(new DeathRecipient() { @Override public void binderDied() {
                        if (link.lost(sink)) { Log.i(TAG, "renderer gone"); changed(); }
                    } }, 0);
                } catch (RemoteException e) { link.lost(sink); ok = false; }
                changed();
            }
            if (r != null) { r.writeNoException(); r.writeInt(ok ? MapLink.VERSION : 0); }
            return true;
        }
    };

    @Override public IBinder onBind(Intent i) { return host; }

    /** The phone's map as a source for the Map card (MapPane). */
    static final class Source implements MapPane.Source {
        private final boolean debuggable;
        /** The renderer this source belongs to: a new one gets a new source. */
        final IBinder sink;
        private IBinder owner;
        private int generation;

        Source(IBinder sink, boolean debuggable) { this.sink = sink; this.debuggable = debuggable; }

        @Override public int width() { return 832; }
        @Override public int height() { return 720; }
        @Override public boolean showing() { return link.visible(); }
        @Override public int frames() { return 1; }

        @Override public void attach(Surface s) {
            if (sink != link.sink()) return;
            generation = link.attach();
            owner = new Binder() {
                @Override protected boolean onTransact(int code, Parcel d, Parcel r, int flags) throws RemoteException {
                    if (code != STATE) return super.onTransact(code, d, r, flags);
                    if (!MapLink.trusted(getCallingUid(), debuggable)) throw new SecurityException("system callers only");
                    d.enforceInterface(OWNER);
                    int gen = d.readInt(), result = d.readInt();
                    if (link.state(gen, result)) { Log.i(TAG, "surface " + gen + ": state " + result); changed(); }
                    if (r != null) r.writeNoException();
                    return true;
                }
            };
            Parcel d = Parcel.obtain();
            try {
                d.writeInterfaceToken(SINK);
                d.writeStrongBinder(owner);
                d.writeInt(generation);
                d.writeInt(1);
                s.writeToParcel(d, 0);
                d.writeInt(width());
                d.writeInt(height());
                sink.transact(ATTACH, d, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable t) {
                Log.w(TAG, "attach", t);
                if (link.lost(sink)) changed();
            } finally { d.recycle(); }
        }

        @Override public void detach() {
            link.detach();
            if (owner == null) return;
            Parcel d = Parcel.obtain();
            try {
                d.writeInterfaceToken(SINK);
                d.writeStrongBinder(owner);
                d.writeInt(generation);
                sink.transact(DETACH, d, null, IBinder.FLAG_ONEWAY);
            } catch (Throwable t) { Log.w(TAG, "detach", t); } finally { d.recycle(); owner = null; }
        }
    }
}
