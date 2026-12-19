package dev.ccnc.climate;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * The car's seat button as a broadcast (DexPatch climate): opens or closes the popup over whatever is on screen. CarPlay
 * wasn't asked to give up its screen, so it isn't told to take it back either. A broadcast that only wakes the app (the
 * package's post.sh, so a fresh install isn't "stopped") has another action and does nothing.
 *
 * <p>Two copies: the manifest one, and one {@link KeepWarm} registers while it runs (served at once, before the manifest
 * receivers). While KeepWarm runs, the manifest copy does nothing, so one press is one toggle.
 */
public final class SeatKeyReceiver extends BroadcastReceiver {
    private static final String KEY = "com.hkmc.telematics.service.apps.climate.activities.SeatHeatVentPopup";

    private final boolean runtime;

    public SeatKeyReceiver() { this(false); }

    SeatKeyReceiver(boolean runtime) { this.runtime = runtime; }

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !KEY.equals(i.getAction())) return;
        if (!runtime && KeepWarm.live) return;   // the run-time copy has it
        boolean ok = false;
        try { ok = SeatOverlay.toggle(c, false); } catch (Throwable t) { Log.w(SeatOverlay.TAG, "toggle failed", t); }
        if (!ok) try {
            c.startActivity(new Intent(c, MainActivity.class).setAction(MainActivity.SEAT_POPUP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) { Log.w(SeatOverlay.TAG, "no popup", t); }
    }
}
