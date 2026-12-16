package dev.ccnc.settings;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import dev.ccnc.settings.api.Car;
import dev.ccnc.settings.api.Demo;

/**
 * Battery Conditioning's Activate: starts conditioning now, as the car's own navigation does when it routes to a fast
 * charger. This Ioniq 6's stock EV app has no manual start: its Battery Conditioning Mode checkmark only allows the
 * feature (HEVManager.setBatteryConditioning, 2 on / 1 off). The start is the navigation's route signal to the BMS
 * (stock HKMC_Navi NativeCall): HEVManager.setBattCondRouteDis(km) and setBattCondRemainTime(min), then
 * setBattCondEvStation(2, 3) once (routed to a DC station). Only the distance and time are re-sent every 5 s while it
 * runs; re-sending the station event stops the car from starting. Stop: 2047 km / 1023 min ("no route") and
 * setBattCondEvStation(0, 0).
 *
 * Whether the car took it: the VCU's conditioning indicator, BCMManager.getBattCondIndSta() (1 on). It must come on
 * within 2 minutes, or the request is stopped. Once on, the car going back to 0 means the BMS finished, so the
 * request ends. The car only conditions when READY and with the Mode on. A pack at 20 C or more usually isn't heated.
 *
 * A started service, so it keeps running after Setup is closed; the page reads state(). Never started on its own.
 * Stop with nothing of ours running still sends the "no route" values, so Deactivate also ends a navigation start.
 */
public final class ConditioningService extends Service {
    private static final String TAG = "ccncSetup";
    static final String START = "dev.ccnc.settings.CONDITIONING_START", STOP = "dev.ccnc.settings.CONDITIONING_STOP";
    static final int ROUTE_KM = 9, ROUTE_MIN = 18, KM_OFF = 2047, MIN_OFF = 1023;
    static final long KEEP_MS = 5000, ACTIVATION_MS = 2 * 60000, MAX_MS = 60 * 60000;

    /** off, waiting (sent, the car hasn't confirmed), active (the car's indicator is on). */
    public static final int OFF = 0, WAITING = 1, ACTIVE = 2;
    private static volatile int state = OFF;

    public static int state() { return state; }

    public static void start(Context c) { c.startService(new Intent(c, ConditioningService.class).setAction(START)); }
    public static void stopIfRunning(Context c) { if (state != OFF) stop(c); }
    public static void stop(Context c) { c.startService(new Intent(c, ConditioningService.class).setAction(STOP)); }

    private Handler io;
    private HandlerThread thread;
    private long startedAt;
    private boolean lit;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        thread = new HandlerThread("ccncConditioning");
        thread.start();
        io = new Handler(thread.getLooper());
    }

    private volatile int lastId;

    @Override public int onStartCommand(Intent i, int flags, int id) {
        lastId = id;
        final String a = i == null ? null : i.getAction();
        io.post(new Runnable() { @Override public void run() {
            if (START.equals(a)) begin();
            else { if (state == OFF) send(KM_OFF, MIN_OFF, 0, 0); end("stop asked"); }   // also ends one the navigation started
        } });
        // Sticky: if the process is killed mid-run, Android restarts the service with no intent, which is a stop, so the
        // car isn't left with our route. A restart never starts conditioning by itself.
        return START_STICKY;
    }

    @Override public void onDestroy() {
        io.removeCallbacksAndMessages(null);
        if (state != OFF) send(KM_OFF, MIN_OFF, 0, 0);
        state = OFF;
        thread.quit();
        super.onDestroy();
    }

    private void begin() {
        if (state != OFF) return;
        Log.i(TAG, "ev: conditioning start");
        send(ROUTE_KM, ROUTE_MIN, 2, 3);
        startedAt = SystemClock.elapsedRealtime();
        lit = false;
        state = WAITING;
        if (Demo.on()) Demo.put("demo.battcond.at", startedAt);
        io.postDelayed(tick, KEEP_MS);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (state == OFF) return;
            long now = SystemClock.elapsedRealtime();
            int ind = indicator(ConditioningService.this);
            if (ind == 1 && !lit) { lit = true; state = ACTIVE; Log.i(TAG, "ev: conditioning on, " + (now - startedAt) / 1000 + " s"); }
            else if (ind == 0 && lit) { end("the car finished"); return; }
            else if (ind == 0 && !lit && now - startedAt >= ACTIVATION_MS) {   // unreadable: no deadline
                end("the car didn't start it");
                dev.ccnc.common.Notice.warn(ConditioningService.this, "The car didn't start conditioning.");
                return;
            }
            if (now - startedAt >= MAX_MS) { end("an hour passed"); return; }
            call("setBattCondRouteDis", ROUTE_KM);   // the keep-alive: route values only
            call("setBattCondRemainTime", ROUTE_MIN);
            io.postDelayed(this, KEEP_MS);
        }
    };


    private void end(String why) {
        io.removeCallbacks(tick);
        if (state != OFF) {
            send(KM_OFF, MIN_OFF, 0, 0);
            Log.i(TAG, "ev: conditioning stop (" + why + ")");
        }
        state = OFF;
        if (Demo.on()) Demo.put("demo.battcond.at", null);
        stopSelfResult(lastId);   // a START queued after this stop keeps the service
    }

    /** As the navigation sends it: distance, time, a short gap, then the station event. */
    private void send(int km, int min, int a, int b) {
        call("setBattCondRouteDis", km);
        call("setBattCondRemainTime", min);
        SystemClock.sleep(10);
        Object h = hev(this);
        if (h != null) Car.call(h, "setBattCondEvStation", new Class<?>[]{int.class, int.class}, a, b);
        SystemClock.sleep(130);
    }

    private void call(String m, int v) {
        Object h = hev(this);
        if (h != null) Car.call(h, m, new Class<?>[]{int.class}, v);
    }

    private static Object hev(Context c) { return Car.manager(c, "com.hkmc.hev.HEVManager"); }

    // ---- readings the page uses too -------------------------------------------------------------------

    private static volatile boolean noIndicator;

    /** The VCU's conditioning indicator: 1 conditioning, 0 not, -1 unreadable. Demo: on 3 s after a start. */
    public static int indicator(Context c) {
        if (Demo.on()) {
            Object at = Demo.get("demo.battcond.at");
            return at instanceof Long && SystemClock.elapsedRealtime() - (Long) at >= 3000 ? 1 : 0;
        }
        Object m = Car.manager(c, "com.hkmc.bcm.BCMManager");
        if (noIndicator) return -1;
        if (m == null || !Car.hasMethod(m, "getBattCondIndSta")) { noIndicator = m != null; return -1; }
        int v = Car.getInt(m, "getBattCondIndSta", -1);
        return v == 0 || v == 1 ? v : -1;
    }

    /** HEVManager.getHEVStatus(HEVFlag.name), -1 when unreadable. EV_RDY 1 ready; EV_BATTERYCONDITIONING 2 on, 1 off. */
    public static int hevFlag(Context c, String name) {
        if (Demo.on()) return "EV_RDY".equals(name) ? 1 : -1;
        try {
            int flag = Class.forName("com.hkmc.hev.HEVManager$HEVFlag").getField(name).getInt(null);
            return Car.getInt(hev(c), "getHEVStatus", flag, -1);
        } catch (Throwable t) { return -1; }
    }
}
