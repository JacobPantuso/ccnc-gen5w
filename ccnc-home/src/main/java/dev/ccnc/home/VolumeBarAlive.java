package dev.ccnc.home;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/**
 * Creta fork (HMG-API mod): a marker, started by {@link VolumeOsdService} once it reads the car's volume and stopped when
 * it can't. The mod's system_server hook hides the stock volume strip only while this service is running, so a ccNC
 * bar that can't draw (Home not started yet, crashed, the car's audio manager unreachable) leaves the stock strip on.
 * Not sticky: after a crash it comes back only when VolumeOsdService (sticky) has the volume again.
 */
public final class VolumeBarAlive extends Service {
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int flags, int id) { return START_NOT_STICKY; }
}
