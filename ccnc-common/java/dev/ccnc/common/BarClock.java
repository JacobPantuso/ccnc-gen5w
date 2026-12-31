package dev.ccnc.common;

import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.view.View;

/**
 * Keeps a top bar's clock and Bluetooth glyph current while its window can be seen: redrawn when the minute, the time,
 * the time zone or Bluetooth changes, and not at all while hidden. UI thread.
 */
final class BarClock extends BroadcastReceiver {
    private final View bar;
    private boolean on;
    /** Bluetooth is on: read once when shown, then from the car's own broadcast, not on every draw. */
    boolean bt;

    BarClock(View bar) { this.bar = bar; }

    /** From the bar's onWindowVisibilityChanged (GONE also comes when it is detached). */
    void shown(boolean show) {
        if (show == on) return;
        on = show;
        Context app = bar.getContext().getApplicationContext();
        if (!show) {
            try { app.unregisterReceiver(this); } catch (Throwable ignored) { }
            return;
        }
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);   // also sent for the 12/24-hour setting
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        try { app.registerReceiver(this, f); } catch (Throwable ignored) { }
        bt = Chrome.btOn();   // after registering, so a change in between isn't missed
        bar.invalidate();
    }

    @Override public void onReceive(Context c, Intent i) {
        if (!on) return;
        if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(i.getAction()))
            bt = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_ON;
        bar.invalidate();
    }
}
