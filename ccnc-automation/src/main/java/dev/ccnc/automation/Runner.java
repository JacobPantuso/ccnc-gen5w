package dev.ccnc.automation;

import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.ccnc.common.Lang;
import dev.ccnc.common.Notice;
import dev.ccnc.common.NowPlayingArt;
import dev.ccnc.common.Profiles;
import dev.ccnc.common.StarKey;
import dev.ccnc.common.WeatherFeed;

/**
 * Listens for the triggers and runs the routines of the active profile. A started service (START_STICKY), started at
 * boot, power-on, ignition and Valet broadcasts (Wake) and by the screens. All its state lives on one thread
 * ("ccncAuto"); each routine runs on its own thread, one run per routine at a time.
 *
 * Readings that are polled (every 2 s: gear P, READY, charging, seatbelts, CarPlay / Android Auto, day / night) count only once
 * two polls in a row agree, so a single failed read can't fire anything; the first value after start is the baseline,
 * except READY, CarPlay and Android Auto already on at the runner's first known reading, which count as a start /
 * connect once per boot, and seatbelts (Belt).
 * Broadcast triggers: Bluetooth (ACL), Valet Mode (VALET_ON / OFF), the car's position (stock navigation's
 * NAVI_GPS_CHANGED), the car's weather (weather_update). Times are checked once a minute.
 *
 * Other apps' events come through EventProvider.
 *
 * Conditions (only in P, only by day / night) are checked when the steps are about to start, after any delay.
 */
public final class Runner extends Service {
    static final String RELOAD = "dev.ccnc.automation.RELOAD", RUN = "dev.ccnc.automation.RUN", DEMO = "dev.ccnc.automation.DEMO",
            EVENT = "dev.ccnc.automation.EVENT", EXT = "dev.ccnc.automation.EXT";
    static final String VALET_ON = "com.hkmc.intent.action.VALET_ON", VALET_OFF = "com.hkmc.intent.action.VALET_OFF";
    static final String POWER_ON = "com.hkmc.intent.action.SYSTEM_POWERON", ACC = "com.hkmc.intent.action.ACTION_ACC_STATUS_CHANGED";
    static final String CONSENT_DONE = "com.mobis.intent.action.HIDE_CONSENT_SCREEN";
    static final String GPS = "com.hkmc.telematics.gis.action.NAVI_GPS_CHANGED", GIS = "com.hkmc.telematics.gis.extra.";
    static final String MEDIA_MODES = "com.hkmc.intent.action.MEDIA_MODE_AVAILABLE";
    static final String REVERSE_ON = "com.hkmc.intent.action.REVERSE_ON", REVERSE_OFF = "com.hkmc.intent.action.REVERSE_OFF";
    /** Stock navigation's guidance (sticky): ROUTE_GUIDE_STATE 0 no destination, 1 on route, 2 arrived, 3 choosing a route. */
    static final String ROUTE = "com.mnsoft.navi.action.Route_Guide_Status";
    private static final long REVERSE_GAP_MS = 10000;
    private static final long POLL_MS = 2000, CAR_ON_GAP_MS = 120000, BT_GAP_MS = 30000, WEATHER_MS = 20 * 60000, PLACES_MS = 10 * 60000;
    private static final double ARRIVE_M = 150, LEAVE_M = 300;

    // ---- for the screens (same process) ----

    /** Starts the runner (or tells it to reload the routines). */
    static void start(Context c) { send(c, new Intent(c, Runner.class)); }
    static void changed(Context c) { send(c, new Intent(c, Runner.class).setAction(RELOAD)); }
    static void runNow(Context c, long id) { send(c, new Intent(c, Runner.class).setAction(RUN).putExtra("id", id)); }
    static void demo(Context c, String type, int a) { send(c, new Intent(c, Runner.class).setAction(DEMO).putExtra("type", type).putExtra("a", a)); }

    static void ext(Context c, String key) { send(c, new Intent(c, Runner.class).setAction(EXT).putExtra("key", key)); }

    private static void send(Context c, Intent i) {
        try { c.getApplicationContext().startService(i); } catch (Throwable t) { Log.w(Store.TAG, "runner", t); }
    }

    /** Last position from the stock navigation {lat, lon}, or null. */
    static volatile double[] position;
    /** The last outside temperature of each source ("", SENSOR, WEATHER) since this process started: {tenths of C, elapsedRealtime}. */
    private static final java.util.Map<String, long[]> OUTSIDE = new java.util.concurrent.ConcurrentHashMap<String, long[]>();
    /** The weather report last taken into account (WeatherFeed sends one again when the car's sensor changes). */
    private long weatherReportAt;

    private static volatile long movedAt;
    private static volatile long lastPos = -1;
    private static volatile String lastFeed;

    /** True playing, false paused, null can't tell (the now-playing feed's position moves while it plays). */
    static Boolean playing() {
        if (lastFeed == null) return null;
        return SystemClock.uptimeMillis() - movedAt < 2000;
    }

    /** Each routine's last run, for the list: uptime-independent wall time and how many steps failed. */
    static String lastRun(Context c, long id) {
        long at = Store.misc(c).getLong("ran_" + id, 0);
        if (at == 0) return null;
        int failed = Store.misc(c).getInt("failed_" + id, 0);
        java.text.DateFormat f = android.text.format.DateFormat.getTimeFormat(c);
        boolean today = android.text.format.DateUtils.isToday(at);
        String when = today ? f.format(new java.util.Date(at)) : android.text.format.DateFormat.format(Lang.korean() ? "M월 d일" : Lang.french() || Lang.spanish() ? "d MMM" : "MMM d", at).toString();
        return Lang.f("Ran {}", when) + (failed > 0 ? " · " + (failed == 1 ? Lang.part("1 Step Failed") : Lang.f("{} Steps Failed", failed)) : "");
    }

    // ---- the service ----

    private HandlerThread thread;
    private Handler h;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int profile = -1;
    private List<Model.Routine> routines = new ArrayList<Model.Routine>();
    private final Set<Long> running = new HashSet<Long>();
    private final Map<Long, Runnable> pending = new HashMap<Long, Runnable>();
    private final Map<Long, Boolean> inside = new HashMap<Long, Boolean>();
    /** Polled readings: accepted value and the candidate seen on the last poll. */
    private final int[] value = {-2, -2, -2, -2, -2, -2, -2, -2, -2, -2, -2, -2}, seen = {-2, -2, -2, -2, -2, -2, -2, -2, -2, -2, -2, -2};
    private static final int GEAR = 0, READY = 1, CHARGE = 2, CARPLAY = 3, AA = 4, NIGHT = 5, SOC = 6, RANGE = 7, CALL = 8, SOURCE = 9,
            DRIVER_BELT = 10, PASSENGER_BELT = 11;
    /** The climate, asked for on a thread of its own (ccNC Climate's process answers), only while a routine waits for it. */
    private final Hvac.Watch climate = new Hvac.Watch();
    private final Hvac.Limit climateRuns = new Hvac.Limit();
    private boolean climateAsked;
    private final Belt driverBelt = new Belt(), passengerBelt = new Belt();
    private boolean beltsRead;
    private long beltsAt;
    /** The car has been on this long before a seatbelt counts as engaged: "Car Turned On" routines go first. */
    private static final long BELT_MS = 10000;
    /** Pushed states (navigation guidance, Wi-Fi): -2 until the first report, which is the baseline. */
    private int route = -2, wifi = -2;
    private boolean guiding;
    private long reverseAt, usbAt, mediaPollAt;
    private final long startedAt = SystemClock.elapsedRealtime();
    /** Battery / range routines: false after firing until the reading moves back past the mark (no repeats at the edge). */
    private final Map<Long, Boolean> armed = new HashMap<Long, Boolean>();
    /** Bluetooth: last connect / disconnect per device address (one phone sends an ACL event per profile). */
    private final Map<String, Long> btSeen = new HashMap<String, Long>();
    /** Bluetooth devices by address: Long.MAX_VALUE while connected, else when they disconnected (elapsedRealtime). */
    private final Map<String, Long> btAt = new HashMap<String, Long>();
    /** Their names, by address (two phones can share a name). */
    private final Map<String, String> btName = new HashMap<String, String>();
    /** CarPlay, Android Auto, a call: the phones there when it started, so the end matches the same phone. */
    private final Map<String, Set<String>> startedWith = new HashMap<String, Set<String>>();
    /** The Wi-Fi network the unit is on, or was on last ("" unknown). */
    private String ssid = "";
    /** A phone that dropped Bluetooth this recently still counts (wired CarPlay takes over from Bluetooth). */
    private static final long PHONE_GRACE_MS = 120000;
    /** Between REVERSE_ON and REVERSE_OFF: no step changes the screen (the camera is up). */
    static volatile boolean reversing;
    /** The stock navigation is guiding to a destination (its sticky broadcast; none since start-up: it isn't). */
    static volatile boolean navigating;
    private static final long SETTLE_MS = 60000;
    private static final int[] SOURCES = {0x2, 0x4, 0xd, 0x36, 0x73, 0x74};
    private long carOnAt, weatherAt, placesAt, profileAt;
    private int lastMinute = -1;
    private double[] home, work;
    private WeatherFeed weather;
    private Object profileWatch;
    private final List<BroadcastReceiver> receivers = new ArrayList<BroadcastReceiver>();

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        App.init(this);
        thread = new HandlerThread("ccncAuto");
        thread.start();
        h = new Handler(thread.getLooper());
        h.post(new Runnable() { @Override public void run() { reload(false); } });
        listen();
        h.postDelayed(poll, POLL_MS);
        Log.i(Store.TAG, "runner started");
    }

    @Override public int onStartCommand(final Intent i, int flags, int id) {
        final String a = i == null ? null : i.getAction();
        h.post(new Runnable() { @Override public void run() { command(a, i); } });
        return START_STICKY;
    }

    @Override public void onDestroy() {
        for (BroadcastReceiver r : receivers) try { unregisterReceiver(r); } catch (Throwable ignored) { }
        if (weather != null) weather.stop();
        if (profileWatch != null) Profiles.unwatch(this, profileWatch);
        h.removeCallbacksAndMessages(null);
        thread.quit();
        super.onDestroy();
    }

    private void command(String a, Intent i) {
        if (a == null) return;
        if (a.equals(RELOAD)) { reload(false); return; }
        if (a.equals(RUN)) {
            Model.Routine r = find(i.getLongExtra("id", 0));
            if (r != null) run(r, true);
            return;
        }
        if (a.equals(DEMO)) { demo(i.getStringExtra("type"), i.getIntExtra("a", 0)); return; }
        if (a.equals(EXT)) { ext(i.getStringExtra("key")); return; }
        if (a.equals(EVENT)) event(i.getStringExtra("event"), i.getBundleExtra("extras"));
    }

    private Model.Routine find(long id) {
        for (Model.Routine r : routines) if (r.id == id) return r;
        return null;
    }

    /** Reads the active profile's routines; {@code chosen}: the profile just changed, so "Profile Chosen" fires. */
    /** The active profile; a failed read keeps the one in use (another driver's routines would run). */
    private int activeProfile() {
        int p = Profiles.active(this);
        if (p >= 0 && p < Profiles.COUNT) return p;
        return profile >= 0 ? profile : Profiles.DRIVER1;
    }

    private void reload(boolean chosen) {
        int p = activeProfile();
        boolean changed = profile >= 0 && p != profile;
        profile = p;
        Map<Long, String> before = new HashMap<Long, String>();
        for (Model.Routine r : routines) before.put(r.id, whenKey(r));
        routines = Store.visible(this, p);
        Set<Long> keep = new HashSet<Long>();
        // every profile's routines keep their state when the profile changes; a profile's own don't
        for (Model.Routine r : routines) if ((!changed || r.all) && whenKey(r).equals(before.get(r.id))) keep.add(r.id);
        inside.keySet().retainAll(keep);
        armed.keySet().retainAll(keep);
        for (Long id : new ArrayList<Long>(pending.keySet()))
            if (!keep.contains(id)) h.removeCallbacks(pending.remove(id));   // deleted, other trigger or other profile
        Log.i(Store.TAG, "profile " + p + ": " + routines.size() + " routines (with every profile's)");
        if (chosen || changed) profileChosen();
    }

    /** What a routine waits for: a change drops its place state and a delayed run of the old trigger. */
    private static String whenKey(Model.Routine r) {
        Model.Trigger w = r.when;
        return w.type + "/" + w.a + "/" + w.b + "/" + w.lat + "/" + w.lon + "/" + w.delay + "/" + w.label + "/" + w.key;
    }

    private void profileChosen() {
        long now = SystemClock.elapsedRealtime();
        if (profileAt != 0 && now - profileAt < 30000) return;   // the start-up screen and the profile change both say it
        profileAt = now;
        fire("profile", 1);
    }

    // ---- listening ----

    private void listen() {
        register(new BroadcastReceiver() { @Override public void onReceive(Context c, final Intent i) {
            final double lat = deg(i.getDoubleExtra(GIS + "LAT", Double.NaN), 90), lon = deg(i.getDoubleExtra(GIS + "LON", Double.NaN), 180);
            if (Double.isNaN(lat) || Double.isNaN(lon) || lat == 0 && lon == 0) return;
            h.post(new Runnable() { @Override public void run() { moved(lat, lon); } });
        } }, new IntentFilter(GPS));
        IntentFilter np = new IntentFilter();
        for (String x : NowPlayingArt.ACTIONS) np.addAction(x);
        register(new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
            Object pos = i.getExtras() == null ? null : i.getExtras().get("audio_current_time");
            if (!(pos instanceof Number)) return;
            long p = ((Number) pos).longValue();
            if (!i.getAction().equals(lastFeed)) { lastFeed = i.getAction(); lastPos = -1; }
            if (lastPos >= 0 && p != lastPos) movedAt = SystemClock.uptimeMillis();
            lastPos = p;
        } }, np);
        IntentFilter ev = new IntentFilter();
        // boot, power-on, ignition and Valet Mode come through Wake (the manifest's receiver) even while this runs
        for (String x : new String[]{BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED, CONSENT_DONE, MEDIA_MODES,
                android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED, android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                REVERSE_ON, REVERSE_OFF, ROUTE, android.net.ConnectivityManager.CONNECTIVITY_ACTION})
            ev.addAction(x);
        register(new BroadcastReceiver() { @Override public void onReceive(Context c, final Intent i) {
            final String a = i.getAction();
            final Bundle x = i.getExtras();
            final boolean sticky = isInitialStickyBroadcast();   // where things stand at registration, not a change
            h.post(new Runnable() { @Override public void run() { event(a, x, sticky); } });
        } }, ev);
        IntentFilter usb = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        usb.addDataScheme("file");
        register(new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
            String path = i.getData() == null ? null : i.getData().getPath();
            if (path == null || !path.startsWith("/storage/usb")) return;
            h.post(new Runnable() { @Override public void run() {
                long now = SystemClock.elapsedRealtime();
                if (settling() || now - usbAt < 10000) return;   // mounted at start-up, or a second partition
                usbAt = now;
                fire("usb", 1);
            } });
        } }, usb);
        weather = new WeatherFeed(this, new WeatherFeed.Listener() { @Override public void onReport(final WeatherFeed.Report r) {
            h.post(new Runnable() { @Override public void run() { weather(r); } });
        } });
        connectedPhones();
        if (wifiNow() == 1) ssid = ssidNow();
        profileWatch = Profiles.watch(this, new Profiles.Listener() { @Override public void onProfilesChanged() {
            h.post(new Runnable() { @Override public void run() { if (activeProfile() != profile) reload(true); } });
        } });
    }

    private void register(BroadcastReceiver r, IntentFilter f) {
        try { registerReceiver(r, f, null, h); receivers.add(r); } catch (Throwable t) { Log.w(Store.TAG, "listen " + f.getAction(0), t); }
    }

    /** The engine's units aren't confirmed (ccNC Navigation's StockNavi.deg): out of the degree range = 1/360000 degree. */
    static double deg(double v, double limit) { return Double.isNaN(v) ? v : Math.abs(v) > limit ? v / 360000.0 : v; }

    /** A broadcast (here or through Wake, while the runner wasn't running). */
    private void event(String a, Bundle x) { event(a, x, false); }

    private void event(String a, Bundle x, boolean sticky) {
        if (StarKey.RUN_HEAD.equals(a) || StarKey.RUN_WHEEL.equals(a)) { star(StarKey.RUN_WHEEL.equals(a) ? 1 : 0); return; }
        if (a == null) return;
        long now = SystemClock.elapsedRealtime();
        if (a.equals(ACC) && accOff(x)) carOffSeen("ACC " + accDesc(x));
        if (a.equals(Intent.ACTION_BOOT_COMPLETED) || a.equals(POWER_ON) || a.equals(ACC) && accOn(x))
            carOn("broadcast " + a + (a.equals(ACC) ? " " + accDesc(x) : ""));
        else if (a.equals(VALET_ON)) { if (x == null || !x.containsKey("VALET_IS_RESTART")) fire("valet", 1); }   // not again after a reboot
        else if (a.equals(VALET_OFF)) fire("valet", 0);
        else if (a.equals(CONSENT_DONE)) { if (activeProfile() != profile) reload(true); else profileChosen(); }
        else if (a.equals(BluetoothDevice.ACTION_ACL_CONNECTED) || a.equals(BluetoothDevice.ACTION_ACL_DISCONNECTED)) {
            int on = a.equals(BluetoothDevice.ACTION_ACL_CONNECTED) ? 1 : 0;
            String name = "", addr = "";
            try {
                BluetoothDevice d = x == null ? null : (BluetoothDevice) x.getParcelable(BluetoothDevice.EXTRA_DEVICE);
                if (d != null) { addr = String.valueOf(d.getAddress()); if (d.getName() != null) name = d.getName().trim(); }
            } catch (Throwable t) { Log.w(Store.TAG, "bt name", t); }
            if (!addr.isEmpty()) { btAt.put(addr, on == 1 ? Long.MAX_VALUE : now); if (!name.isEmpty()) btName.put(addr, name); }
            String key = on + addr;   // one phone connects several profiles, each an ACL event
            Long last = btSeen.get(key);
            if (last != null && now - last < BT_GAP_MS) return;
            btSeen.put(key, now);
            phone(on, name);
        } else if (a.equals(android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                || a.equals(android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)) {
            // Handsfree / audio connected: the phone is on Bluetooth, even when its ACL broadcast came before the runner
            // was listening (a cold boot with wireless CarPlay). Only names it: "bt" triggers stay with the ACL events.
            try {
                if (x == null || x.getInt(android.bluetooth.BluetoothProfile.EXTRA_STATE, -1) != android.bluetooth.BluetoothProfile.STATE_CONNECTED) return;
                BluetoothDevice d = (BluetoothDevice) x.getParcelable(BluetoothDevice.EXTRA_DEVICE);
                if (d == null) return;
                String addr = String.valueOf(d.getAddress());
                btAt.put(addr, Long.MAX_VALUE);
                if (d.getName() != null && !d.getName().trim().isEmpty()) btName.put(addr, d.getName().trim());
            } catch (Throwable t) { Log.w(Store.TAG, "bt profile", t); }
        } else if (a.equals(MEDIA_MODES)) {
            if (now - mediaPollAt < 1000) return;   // a burst would make "two polls agree" meaningless
            mediaPollAt = now;
            h.post(poll);
        } else if (a.equals(REVERSE_OFF)) reversing = false;
        else if (a.equals(REVERSE_ON)) {
            if (sticky) return;
            reversing = true;
            if (now - reverseAt < REVERSE_GAP_MS) return;   // the car can repeat it
            reverseAt = now;
            fire("reverse", 1);
        } else if (a.equals(ROUTE)) {
            int s = x == null ? -1 : x.getInt("ROUTE_GUIDE_STATE", -1);
            if (s < 0) return;
            int was = route;
            route = s;
            navigating = s == 1;
            if (sticky) { guiding = s == 1; return; }   // where guidance stands at registration, not a change
            if (was == s) return;
            if (s == 1 && !guiding) { guiding = true; fire("navi", 1); }   // not again after a waypoint or a reroute
            else if (s == 2) fire("navi", 2);
            else if (s == 0) guiding = false;
        } else if (a.equals(android.net.ConnectivityManager.CONNECTIVITY_ACTION)) {
            int w = wifiNow();
            if (w < 0) return;
            if (w == 1) ssid = ssidNow();   // unreadable: "", so no named network matches by mistake
            int was = wifi;
            wifi = w;
            if (!sticky && was >= 0 && was != w) fire("wifi", w);
        }
    }

    /** The first minute after the runner or the car starts: sources and USB drives come up then on their own. */
    private boolean settling() {
        long now = SystemClock.elapsedRealtime();
        if (!Signals.onCar(this)) return false;   // the demo
        return now - startedAt < SETTLE_MS || carOnAt != 0 && now - carOnAt < SETTLE_MS;
    }

    /** The Wi-Fi network's name, or "". */
    private String ssidNow() {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            return Text.ssid(wm.getConnectionInfo() == null ? null : wm.getConnectionInfo().getSSID());
        } catch (Throwable t) { return ""; }
    }

    private long askedAt;

    /**
     * Asks Bluetooth which phones are connected (handsfree or audio): at start-up, and when a CarPlay / Android Auto
     * routine's phone isn't known (at most every 5 s). Later ones come with their ACL and profile broadcasts.
     */
    private void connectedPhones() {
        final long asked = SystemClock.elapsedRealtime();
        if (askedAt != 0 && asked - askedAt < 5000) return;
        askedAt = asked;
        try {
            final android.bluetooth.BluetoothAdapter ad = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (ad == null) return;
            for (final int profile : new int[]{android.bluetooth.BluetoothProfile.HEADSET, android.bluetooth.BluetoothProfile.A2DP}) {
                ad.getProfileProxy(this, new android.bluetooth.BluetoothProfile.ServiceListener() {
                    @Override public void onServiceConnected(int p, android.bluetooth.BluetoothProfile proxy) {
                        try {
                            for (BluetoothDevice d : proxy.getConnectedDevices()) {
                                final String n = d.getName() == null ? "" : d.getName().trim(), a = String.valueOf(d.getAddress());
                                h.post(new Runnable() { @Override public void run() {
                                    Long was = btAt.get(a);   // connected now, unless it left after the question
                                    if (was == null || was == Long.MAX_VALUE || was < asked) btAt.put(a, Long.MAX_VALUE);
                                    if (!n.isEmpty()) btName.put(a, n);
                                } });
                            }
                        } catch (Throwable t) { Log.w(Store.TAG, "bt proxy", t); }
                        try { ad.closeProfileProxy(p, proxy); } catch (Throwable ignored) { }
                    }
                    @Override public void onServiceDisconnected(int p) { }
                }, profile);
            }
        } catch (Throwable t) { Log.w(Store.TAG, "bt phones", t); }
    }

    /** The names of the phones connected now; none: those that dropped a moment ago (wired CarPlay takes over). */
    private Set<String> phonesNow() {
        Set<String> on = new HashSet<String>(), recent = new HashSet<String>();
        long now = SystemClock.elapsedRealtime();
        for (Map.Entry<String, Long> e : btAt.entrySet()) {
            String n = btName.get(e.getKey());
            if (n == null) continue;
            if (e.getValue() == Long.MAX_VALUE) on.add(n);
            else if (now - e.getValue() < PHONE_GRACE_MS) recent.add(n);
        }
        return on.isEmpty() ? recent : on;
    }

    /** Whether the routine's trigger is for this phone, network or profile (none named: any). */
    private boolean matches(Model.Trigger w, Set<String> phones) {
        if (w.type.equals("profile")) return w.b <= 0 || w.b - 1 == profile;
        String want = w.label == null ? "" : w.label.trim();
        if (want.isEmpty() || !Signals.onCar(this)) return true;   // the demo has no phones or networks
        if (w.type.equals("wifi")) return want.equals(ssid);
        if (phones != null) return phones.contains(want);
        return true;
    }

    private int wifiNow() { return wifiNow(this); }

    /** 1 the head unit is on Wi-Fi, 0 not, -1 unknown. */
    static int wifiNow(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(CONNECTIVITY_SERVICE);
            android.net.NetworkInfo n = cm.getActiveNetworkInfo();
            return n != null && n.isConnected() && n.getType() == android.net.ConnectivityManager.TYPE_WIFI ? 1 : 0;
        } catch (Throwable t) { return -1; }
    }

    /**
     * The head unit's power state, as the stock WifiService reads it (android.ibox.mode.EXTRA_ACC_STATUS and
     * EXTRA_PREVIOUS_ACC_STATUS, ints): OFF 255, ACC on 0, LOGINCON 1, ADM 2, SYSTEMREADY 5, ACC_OFF_DELAY_MODE 6
     * (the car is off but the head unit stays up for a while), PRESYSTEMOFF 7. -1 when the broadcast doesn't carry it.
     * Switching off goes 0 -> 2 -> 6 -> 7 -> 255; a cold boot 5 -> 0; turning back on while the unit is up 6 (or 2, 7) -> 0.
     */
    static final String ACC_STATUS = "android.ibox.mode.EXTRA_ACC_STATUS", ACC_PREVIOUS = "android.ibox.mode.EXTRA_PREVIOUS_ACC_STATUS";
    static final int ACC_OFF = 255, ACC_ON = 0, ACC_LOGIN = 1, ACC_ADM = 2, ACC_OFF_DELAY = 6, ACC_PRE_OFF = 7;

    private static int accInt(Bundle x, String k) {
        if (x == null) return -1;
        Object v = x.get(k);
        return v instanceof Integer ? (Integer) v : -1;
    }

    private static boolean accIsOff(int v) { return v == ACC_OFF || v == ACC_OFF_DELAY || v == ACC_ADM || v == ACC_PRE_OFF; }
    private static boolean accIsOn(int v) { return v == ACC_ON || v == ACC_LOGIN; }

    private static String accDesc(Bundle x) { return accInt(x, ACC_PREVIOUS) + "->" + accInt(x, ACC_STATUS); }

    /** The car was switched off (the head unit may stay up, ACC_OFF_DELAY_MODE): the next start is a new one. */
    private static boolean accOff(Bundle x) { return accIsOff(accInt(x, ACC_STATUS)); }

    /**
     * A start: the power state comes to on (0 or 1) from anything else (a boot phase, a switch-off step, or not known).
     * Turning the car back on while the head unit was still up after switching off is 6 -> 0, which the old reading (any
     * "acc" extra equal to 1) never took for a start. 0 <-> 1 isn't a new start; the 2-minute gap keeps a boot's
     * BOOT_COMPLETED, power-on and ACC from firing twice. Without these extras, the old reading.
     */
    private static boolean accOn(Bundle x) {
        if (x == null) return false;
        int now = accInt(x, ACC_STATUS), prev = accInt(x, ACC_PREVIOUS);
        if (now >= 0) return accIsOn(now) && !accIsOn(prev);
        for (String k : x.keySet()) {
            if (!k.toLowerCase(java.util.Locale.US).contains("acc")) continue;
            Object v = x.get(k);
            if (v instanceof Boolean) return (Boolean) v;
            if (v instanceof Integer) return (Integer) v == 1;
        }
        return false;
    }

    private String bootId;
    private boolean bootIdTried;

    /** This boot's id from the kernel (a new one every boot), or null if it can't be read. */
    private String bootId() {
        if (bootId != null || bootIdTried) return bootId;
        bootIdTried = true;
        java.io.BufferedReader in = null;
        try {
            in = new java.io.BufferedReader(new java.io.FileReader("/proc/sys/kernel/random/boot_id"));
            String s = in.readLine();
            if (s != null && !s.trim().isEmpty()) bootId = s.trim();
        } catch (Throwable t) { Log.w(Store.TAG, "boot id", t); }
        finally { if (in != null) try { in.close(); } catch (Throwable ignored) { } }
        return bootId;
    }

    /** A time stored for this boot (elapsedRealtime), or 0: one from before a reboot is later than now. */
    private long since(String key) {
        long t = Store.misc(this).getLong(key, 0), now = SystemClock.elapsedRealtime();
        return t > 0 && t <= now ? t : 0;
    }

    /** How long the car has been on, or -1 with it off. Any thread. */
    static long carOnFor(Context c) {
        long t = Store.misc(c).getLong("car_on_at", 0), now = SystemClock.elapsedRealtime();
        return t > 0 && t <= now ? now - t : -1;
    }

    /**
     * The car went off: the gap that keeps one start's several signals from firing twice no longer applies, so turning
     * it back on a minute later is a start (it used to be ignored for 2 minutes).
     */
    private void carOffSeen(String why) {
        beltsOff();
        if (carOnAt == 0 && since("car_on_at") == 0) return;
        carOnAt = 0;
        Store.misc(this).edit().remove("car_on_at").apply();
        Log.i(Store.TAG, "car off: " + why);
    }

    /** The head unit starting isn't the car being switched on: it doesn't end what Dog Mode left behind. */
    private static boolean unitOnly(String why) { return why.contains(Intent.ACTION_BOOT_COMPLETED) || why.contains(POWER_ON); }

    private void carOn(String why) {
        if (unitOnly(why) && dogMode(this)) { Log.i(Store.TAG, "Dog Mode was on before: waiting for the car (" + why + ")"); return; }
        String dog = DogMode.status();
        if (DogMode.state(dog) == DogMode.LEFT) Store.misc(this).edit().putString("dog_left", dog).apply();   // the owner is back
        long now = SystemClock.elapsedRealtime();
        if (carOnAt == 0) carOnAt = since("car_on_at");   // the runner was restarted: the last start still counts
        if (carOnAt != 0 && now - carOnAt < CAR_ON_GAP_MS) return;
        carOnAt = now;
        Store.misc(this).edit().putLong("car_on_at", now).apply();
        Log.i(Store.TAG, "car on: " + why);
        fire("car_on", 1);
    }

    private final Runnable poll = new Runnable() { @Override public void run() {
        h.removeCallbacks(this);
        Context c = Runner.this;
        int[] p = Signals.projection(c);
        int ready = Signals.ready(c), charging = Signals.charging(c);
        // battery and range only while the EV system is awake (READY or charging): asleep it can read 0. Always on a PHEV
        boolean awake = ready == 1 || charging == 1 || Signals.phev(c);
        int soc = awake ? Signals.soc(c) : -1, range = awake ? Signals.range(c) : -1;
        // 0 or above 1022 isn't a range (a PHEV that's off says 0, then 1023): the last one stays, so the next is compared
        // with a real one
        if (awake && (range <= 0 || range > 1022)) range = value[RANGE];
        int src = Signals.source(c);
        boolean audio = false;
        for (int m : SOURCES) if (m == src) audio = true;   // a call, standby or a screen mode isn't a source change
        int[] now = {Signals.parked(c), ready, charging, p[0], p[1], Signals.night(c),
                soc > 0 ? soc : -1, range > 0 ? range : -1, Signals.call(c), audio ? src : -1,
                Signals.belt(c, true), Signals.belt(c, false)};
        long t = SystemClock.elapsedRealtime();
        // an extra poll (event()) can come right after another: a belt's two have to be apart, or a 0 while the car is
        // being switched off could count as disengaged
        boolean apart = t - beltsAt >= POLL_MS / 2;
        if (apart) beltsAt = t;
        for (int k = 0; k < now.length; k++) if (apart || k != DRIVER_BELT && k != PASSENGER_BELT) accept(k, now[k]);
        belts();
        climate();
        if (weatherAt == 0 || t - weatherAt > WEATHER_MS) { weatherAt = t; try { weather.start(); } catch (Throwable e) { Log.w(Store.TAG, "weather", e); } }
        if (needsPlaces() && (placesAt == 0 || t - placesAt > PLACES_MS)) { placesAt = t; places(); }
        Calendar cal = Calendar.getInstance();
        int minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        if (minute != lastMinute) {
            boolean first = lastMinute < 0;
            lastMinute = minute;
            if (!first) time(minute, cal.get(Calendar.DAY_OF_WEEK) - 1);
        }
        AutoDst.check(c);
        h.postDelayed(this, POLL_MS);
    } };

    /** A polled reading: accepted once two polls agree; a change from a known value fires. Unknown (-1) never does. */
    private void accept(int k, int v) {
        int was = seen[k];
        seen[k] = v;
        if (v != was || v == value[k]) return;
        int old = value[k];
        value[k] = v;
        if (k == READY && v >= 0) {
            // READY kept for this boot: a runner restarted mid-drive (low memory) doesn't take it for a new start
            boolean seenOn = since("ready_at") != 0;
            if (v == 1 && !seenOn) Store.misc(this).edit().putLong("ready_at", SystemClock.elapsedRealtime()).apply();
            if (v == 0) Store.misc(this).edit().remove("ready_at").apply();
            if (v == 1 && old == -2 && !seenOn) { carOn("READY at start"); return; }   // the runner started with the car
        }
        if ((k == CARPLAY || k == AA) && v >= 0) {
            // On a cold boot the car's media modes can't be read yet when the runner starts, and wired CarPlay is often
            // up by the time they can: the first known reading is already "on". That is a connect, once per boot (kept
            // with the boot's id), so a runner restarted mid-drive doesn't take a running session for a new one.
            String key = k == CARPLAY ? "carplay_boot" : "aa_boot", boot = bootId();
            boolean fresh = v == 1 && old < 0 && boot != null && !boot.equals(Store.misc(this).getString(key, null));
            if (v == 1 && boot != null) Store.misc(this).edit().putString(key, boot).apply();
            if (v == 0) Store.misc(this).edit().remove(key).apply();
            if (fresh) { fire(k == CARPLAY ? "carplay" : "aa", 1); return; }
        }
        if (v < 0 || old < 0) return;
        switch (k) {
            case GEAR: fire("gear", v); break;            // 1 into P, 0 out of P
            case READY: if (v == 1) carOn("READY"); else { carOffSeen("READY off"); fire("car_off", 0); } break;
            case CHARGE: charge(v); break;
            case SOC: crossed("soc", old, v); break;
            case RANGE: crossed("range", old, v); break;
            case CALL: fire("call", v); break;
            case SOURCE: source(v); break;
            case CARPLAY: fire("carplay", v); break;
            case AA: fire("aa", v); break;
            case NIGHT: fire("daynight", v); break;
            default: break;
        }
    }

    private boolean needsClimate() {
        for (Model.Routine r : routines) if (r.on && Hvac.is(r.when.type)) return true;
        return false;
    }

    private void climate() {
        if (!needsClimate()) { climate.reset(); return; }
        if (climateAsked) return;
        climateAsked = true;
        new Thread(new Runnable() { @Override public void run() {
            final int[] r = ClimateRead.now(Runner.this);
            final boolean on = Signals.ignition(Runner.this) == 1;   // asked last: a climate off because the car was just switched off doesn't count
            h.post(new Runnable() { @Override public void run() {
                climateAsked = false;
                long t = SystemClock.elapsedRealtime();
                int[] now = climate.step(r, on, t);
                for (Model.Routine x : new ArrayList<Model.Routine>(routines)) {
                    Model.Trigger w = x.when;
                    if (!x.on || !Hvac.is(w.type) || !Hvac.fires(climate.was, now, w.type, w.a, w.b, w.label)) continue;
                    Log.i(Store.TAG, "trigger " + Text.trigger(w));
                    if (climateRuns.allow(x.id, t)) trigger(x);
                    else Log.i(Store.TAG, "\"" + x.title() + "\": started " + Hvac.Limit.MOST + " times in a minute, not again yet");
                }
            } });
        } }, "ccncAutoClimate").start();
    }

    /** The seatbelts' triggers, from their accepted readings. */
    private void belts() {
        readBelts();
        if (value[DRIVER_BELT] < 0 && value[PASSENGER_BELT] < 0 && Signals.ignition(this) == 0) beltsOff();
        long on = carOnAt != 0 ? carOnAt : since("car_on_at");
        boolean started = on != 0 && SystemClock.elapsedRealtime() - on >= BELT_MS;
        belt("belt_driver", driverBelt, value[DRIVER_BELT], started);
        belt("belt_passenger", passengerBelt, value[PASSENGER_BELT], started);
    }

    /** A runner restarted mid-drive doesn't take an engaged belt for a new one: what had fired is kept for this boot. */
    private void readBelts() {
        if (beltsRead) return;
        beltsRead = true;
        String boot = bootId();
        if (boot == null) return;
        driverBelt.on = boot.equals(Store.misc(this).getString("belt_driver", null));
        passengerBelt.on = boot.equals(Store.misc(this).getString("belt_passenger", null));
    }

    private void belt(String type, Belt b, int v, boolean started) {
        int a = b.step(v, started);
        if (a == Belt.NOTHING) return;
        keep(type, a == 1);
        fire(type, a);
    }

    /** The car went off: a belt still engaged at the next start counts again. */
    private void beltsOff() {
        readBelts();
        if (driverBelt.on) { driverBelt.on = false; keep("belt_driver", false); }
        if (passengerBelt.on) { passengerBelt.on = false; keep("belt_passenger", false); }
    }

    private void keep(String key, boolean on) {
        String boot = bootId();
        if (on && boot != null) Store.misc(this).edit().putString(key, boot).apply();
        else Store.misc(this).edit().remove(key).apply();
    }

    /** Charging started (of the kind a routine asks for: any, AC or DC) or stopped. */
    private void charge(int on) {
        int kind = on == 1 ? Signals.chargeKind(this) : 0;
        Log.i(Store.TAG, "trigger charge " + on + " kind " + kind);
        for (Model.Routine r : new ArrayList<Model.Routine>(routines)) {
            if (!r.on || !r.when.type.equals("charge") || r.when.a != on) continue;
            if (on == 1 && r.when.b != 0 && r.when.b != kind) continue;
            trigger(r);
        }
    }

    /** Battery % or range moved past a routine's mark: "reaches" going up to it, "falls below" going under it. */
    private void crossed(String type, int was, int now) {
        for (Model.Routine r : new ArrayList<Model.Routine>(routines)) {
            if (!r.on || !r.when.type.equals(type)) continue;
            int mark = r.when.b, back = type.equals("soc") ? 2 : 5;
            boolean up = type.equals("soc") && r.when.a == 1;
            Boolean arm = armed.get(r.id);
            if (arm != null && !arm) {
                if (up ? now <= mark - back : now >= mark + back) armed.put(r.id, true);   // moved back: ready again
                continue;
            }
            if (up ? was < mark && now >= mark : was >= mark && now < mark) {
                Log.i(Store.TAG, "trigger " + type + " " + was + " -> " + now);
                armed.put(r.id, false);
                trigger(r);
            }
        }
    }

    /** The audio source changed: routines waiting for this one. */
    private void source(int mode) {
        if (settling()) { Log.i(Store.TAG, "source " + mode + " at start-up: not a change"); return; }
        Log.i(Store.TAG, "trigger source " + mode);
        for (Model.Routine r : new ArrayList<Model.Routine>(routines))
            if (r.on && r.when.type.equals("source") && r.when.a == mode) trigger(r);
    }

    /** Another app's event ({@link EventProvider} has checked who sent it). */
    private void ext(String key) {
        if (key == null) return;
        Log.i(Store.TAG, "trigger " + key);
        for (Model.Routine r : new ArrayList<Model.Routine>(routines))
            if (r.on && r.when.type.equals("ext") && key.equals(r.when.key)) trigger(r);
    }

    /** A phone connected or disconnected; a routine can name the phone (its Bluetooth name). */
    private void phone(int on, String name) {
        Log.i(Store.TAG, "trigger bt " + on + " " + name);
        for (Model.Routine r : new ArrayList<Model.Routine>(routines)) {
            if (!r.on || !r.when.type.equals("bt") || r.when.a != on) continue;
            String want = r.when.label == null ? "" : r.when.label.trim();
            if (!want.isEmpty() && !want.equals(name)) continue;
            trigger(r);
        }
    }

    private void time(int minute, int weekday) {
        for (Model.Routine r : new ArrayList<Model.Routine>(routines)) {
            if (!r.on || !r.when.type.equals("time") || r.when.a != minute) continue;
            int mask = r.when.b & 0x7f;
            if (mask != 0 && (mask & (1 << weekday)) == 0) continue;
            trigger(r);
        }
    }

    private void weather(WeatherFeed.Report r) {
        if (r.fahrenheit != Text.fahrenheit) { Text.fahrenheit = r.fahrenheit; Store.misc(this).edit().putBoolean("fahrenheit", r.fahrenheit).apply(); }
        if (!r.hasTemp()) return;
        if (r.fromCar) outside(Model.SENSOR, (int) Math.round(r.tempC * 10));
        if (!Double.isNaN(r.weatherC) && r.weatherAt != weatherReportAt) {
            weatherReportAt = r.weatherAt;
            outside(Model.WEATHER, (int) Math.round(r.weatherC * 10));
        }
        outside("", (int) Math.round(r.tempC * 10));
    }

    /**
     * A new outside temperature from {@code from} ("" automatic: the car's sensor, else the weather): the "below" /
     * "above" routines set to that source fire when it crosses, and on the first reading.
     */
    private void outside(String from, int tenths) {
        String key = outsideKey(from);
        android.content.SharedPreferences m = Store.misc(this);
        long[] kept = OUTSIDE.get(from);
        String boot = bootId();
        // none in memory: the runner restarted (this boot's last reading), or the car did (none: a first reading)
        boolean thisBoot = boot == null ? since(key + "_at") != 0 : boot.equals(m.getString(key + "_boot", null));
        int was = kept != null ? (int) kept[0] : thisBoot ? m.getInt(key, Integer.MIN_VALUE) : Integer.MIN_VALUE;
        long at = SystemClock.elapsedRealtime();
        OUTSIDE.put(from, new long[]{tenths, at});
        m.edit().putInt(key, tenths).putLong(key + "_at", at).putLong(key + "_wall", System.currentTimeMillis())
                .putString(key + "_boot", boot).apply();
        for (Model.Routine r : new ArrayList<Model.Routine>(routines)) {
            if (!r.on || !r.when.type.equals("outside") || !Text.TEMP_FROM_KEYS[Text.tempFrom(r.when.label)].equals(from)) continue;
            int limit = r.when.b * 10;
            boolean above = r.when.a == 1;
            boolean now = above ? tenths > limit : tenths < limit;
            boolean before = was != Integer.MIN_VALUE && (above ? was > limit : was < limit);
            if (now && !before) trigger(r);
        }
    }

    /** Where a source's last reading is kept: "outside" (automatic), "outside_car", "outside_weather"; + _at, _wall, _boot. */
    private static String outsideKey(String from) { return from.isEmpty() ? "outside" : "outside_" + from; }

    /** A reading this recent is used as it is by an "if" step; with an older one it waits FRESH_WAIT_MS for a new one. */
    private static final long FRESH_MS = 30 * 60000L, FRESH_WAIT_MS = 15000, FIRST_WAIT_MS = 45000, KEPT_MS = 3 * 3600000L;

    /**
     * The outside temperature (tenths C) from {@code from} for an "if" step: a recent reading; else a new one asked for
     * (at start-up the weather comes a little after the car), waiting 15 s before one from the last 3 h is used, or
     * 45 s with none kept; null if none. Off the runner thread.
     */
    static Integer outsideNow(Context c, String choice) {
        String from = Text.TEMP_FROM_KEYS[Text.tempFrom(choice)], key = outsideKey(from);
        long start = SystemClock.elapsedRealtime();
        boolean asked = false;
        while (true) {
            Integer t = freshOutside(c, from);
            if (t != null) return t;
            if (!asked && !from.equals(Model.SENSOR)) c.sendBroadcast(new Intent("com.hkmc.intent.action.request_weather_update"));
            asked = true;
            long waited = SystemClock.elapsedRealtime() - start;
            if (waited >= FRESH_WAIT_MS) {
                android.content.SharedPreferences m = Store.misc(c);
                long at = m.getLong(key + "_wall", 0);
                if (at > 0 && Math.abs(System.currentTimeMillis() - at) < KEPT_MS) return m.getInt(key, 0);
            }
            if (waited >= FIRST_WAIT_MS) return null;
            SystemClock.sleep(500);
        }
    }

    private static Integer freshOutside(Context c, String from) {
        if (!from.equals(Model.WEATHER)) {
            double car = dev.ccnc.common.CarTemp.now();   // the runner's WeatherFeed listens to the sensor
            if (!Double.isNaN(car)) return (int) Math.round(car * 10);
            if (from.equals(Model.SENSOR) && Signals.onCar(c)) return null;   // kept ones are the demo's off the car
        }
        long[] kept = OUTSIDE.get(from.isEmpty() ? Model.WEATHER : from);
        return kept != null && SystemClock.elapsedRealtime() - kept[1] < FRESH_MS ? Integer.valueOf((int) kept[0]) : null;
    }

    private boolean needsPlaces() {
        for (Model.Routine r : routines) if (r.on && r.when.type.equals("place") && r.when.b < 2) return true;
        return false;
    }

    /** Home and Work from ccNC Navigation (its "nav.places" answer), on a thread of its own: it waits up to 12 s. */
    private void places() {
        new Thread(new Runnable() { @Override public void run() {
            final double[][] hw = navPlaces(Runner.this);
            if (hw != null) h.post(new Runnable() { @Override public void run() { home = hw[0]; work = hw[1]; } });
        } }, "ccncAutoPlaces").start();
    }

    /** {home, work} as {lat, lon} or null each; null if ccNC Navigation didn't answer. Off the UI thread. */
    static double[][] navPlaces(Context c) {
        Actions.Result r = Actions.command(c, "dev.ccnc.navi", "nav.places", null, null, Float.NaN, 0);
        if (r.extras == null) return null;
        Bundle b = r.extras;
        double[] home = b.containsKey("home_lat") ? new double[]{b.getDouble("home_lat"), b.getDouble("home_lon")} : null;
        double[] work = b.containsKey("work_lat") ? new double[]{b.getDouble("work_lat"), b.getDouble("work_lon")} : null;
        return new double[][]{home, work};
    }

    private void moved(double lat, double lon) {
        position = new double[]{lat, lon};
        for (Model.Routine r : new ArrayList<Model.Routine>(routines)) {
            if (!r.on || !r.when.type.equals("place")) continue;
            double[] at = r.when.b == 0 ? home : r.when.b == 1 ? work : Double.isNaN(r.when.lat) ? null : new double[]{r.when.lat, r.when.lon};
            if (at == null) continue;
            double d = meters(lat, lon, at[0], at[1]);
            Boolean was = inside.get(r.id);
            boolean in = was == null ? d < ARRIVE_M : was ? d < LEAVE_M : d < ARRIVE_M;   // hysteresis: no flapping at the edge
            inside.put(r.id, in);
            if (was == null || was == in) continue;   // the first position is where the car is, not an arrival
            if (in == (r.when.a == 1)) trigger(r);
        }
    }

    static double meters(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000, p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2), dp = p2 - p1, dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    // ---- demo (emulator only) ----

    /** A star button set to Run Automations was pressed. */
    private void star(int wheel) {
        for (Model.Routine r : routines) if (r.on && r.when.type.equals("star") && r.when.a == wheel) { fire("star", wheel); return; }
        Notice.show(this, "No routine uses this button yet.");
    }

    private void demo(String type, int a) {
        if (Signals.onCar(this) || type == null) return;
        Log.i(Store.TAG, "demo " + type + " " + a);
        if (type.equals("gear")) Signals.demoParked = a;
        else if (type.equals("charge")) Signals.demoCharging = a;   // 1 AC, 2 DC
        else if (type.equals("soc")) Signals.demoSoc = a;
        else if (type.equals("range")) Signals.demoRange = a;
        else if (type.equals("call")) Signals.demoCall = a;
        else if (type.equals("belt_driver")) Signals.demoDriverBelt = a;
        else if (type.equals("belt_passenger")) Signals.demoPassengerBelt = a;
        else if (type.equals("source")) Signals.demoSource = a;
        else if (type.equals("bt")) phone(a, "");
        else if (type.equals("star")) star(a);
        else if (type.equals("car_off")) { if (Signals.demoReady == 1) Signals.demoReady = 0; else fire("car_off", 0); }   // READY off: the poll fires it
        else if (type.equals("navi")) { navigating = a == 1; fire("navi", a); }
        else if (type.equals("carplay")) Signals.demoCarPlay = a;
        else if (type.equals("aa")) Signals.demoAa = a;
        else if (type.equals("daynight")) Signals.demoNight = a;
        else if (type.equals("car_on")) { carOnAt = 0; Store.misc(this).edit().remove("car_on_at").apply(); Signals.demoReady = 1; carOn("demo"); }
        else if (type.equals("profile")) { profileAt = 0; profileChosen(); }
        else if (type.equals("outside")) for (String from : Text.TEMP_FROM_KEYS) outside(from, a * 10);
        else if (type.equals("place")) {
            // a: 1 arrive, 0 leave, at each place routine's own spot
            for (Model.Routine r : new ArrayList<Model.Routine>(routines))
                if (r.on && r.when.type.equals("place") && r.when.a == a) trigger(r);
        } else if (type.equals("time")) {
            for (Model.Routine r : new ArrayList<Model.Routine>(routines)) if (r.on && r.when.type.equals("time")) trigger(r);
        } else fire(type, a);
        h.post(poll);
    }

    // ---- running ----

    /** A trigger happened: every routine of this profile that it starts. */
    private void fire(String type, int a) {
        Set<String> phones = null;
        if (type.equals("carplay") || type.equals("aa") || type.equals("call")) {
            // the phone it started with: CarPlay can take over from Bluetooth, so the end may not see it any more
            phones = phonesNow();
            if (type.equals("call")) {
                // during CarPlay or Android Auto the phone may be off Bluetooth: the one it started with counts
                for (String k : new String[]{"carplay", "aa"}) { Set<String> p = startedWith.get(k); if (p != null) phones.addAll(p); }
            }
            if (a == 1) startedWith.put(type, phones);
            else { Set<String> was = startedWith.remove(type); if (was != null) phones.addAll(was); }
        }
        Log.i(Store.TAG, "trigger " + type + " " + a + (phones == null ? "" : " phones " + phones) + (type.equals("wifi") ? " " + ssid : ""));
        boolean projection = a == 1 && (type.equals("carplay") || type.equals("aa")), asked = false;
        for (Model.Routine r : new ArrayList<Model.Routine>(routines)) {
            if (!r.on || !r.when.type.equals(type) || !(r.when.a == a || type.equals("car_on") || type.equals("profile"))) continue;
            if (matches(r.when, phones)) trigger(r);
            else if (projection) {
                // its phone isn't known: Bluetooth may have connected it before the runner was listening (a cold
                // boot with wireless CarPlay), so ask Bluetooth which phones are connected now, then wait for it
                if (!asked) { asked = true; connectedPhones(); }
                waitForPhone(r, type);
            }
        }
    }

    private static final long PHONE_WAIT_MS = 120000;
    /** Routines waiting for their phone (waitForPhone): one wait each. */
    private final Set<Long> waitingPhone = new HashSet<Long>();

    /**
     * A routine for a named phone, when CarPlay or Android Auto came up and that phone wasn't known on Bluetooth (not
     * yet connected, or connected before the runner was listening, which the Bluetooth query catches): it runs once the
     * phone shows up, within two minutes and while the connection lasts, if the routine is still on and for this connect.
     */
    private void waitForPhone(final Model.Routine r, final String type) {
        if (!waitingPhone.add(r.id)) return;
        final int k = type.equals("carplay") ? CARPLAY : AA;
        final long until = SystemClock.elapsedRealtime() + PHONE_WAIT_MS;
        final int[] ticks = {0};
        Log.i(Store.TAG, "\"" + r.title() + "\": waiting for " + r.when.label + " on Bluetooth");
        h.postDelayed(new Runnable() { @Override public void run() {
            if (value[k] != 1) { waitingPhone.remove(r.id); return; }   // disconnected meanwhile
            Model.Routine cur = find(r.id);   // edited, switched off or removed meanwhile: the current version, or none
            if (cur == null || !cur.on || !cur.when.type.equals(type) || cur.when.a != 1) { waitingPhone.remove(r.id); return; }
            Set<String> now = phonesNow();
            if (matches(cur.when, now)) {
                waitingPhone.remove(r.id);
                Set<String> with = startedWith.get(type);
                if (with != null) with.addAll(now);   // so the matching "disconnected" finds this phone
                trigger(cur);
            } else if (SystemClock.elapsedRealtime() < until) {
                if (++ticks[0] % 5 == 0) connectedPhones();   // ask Bluetooth again every 10 s
                h.postDelayed(this, POLL_MS);
            }
            else { waitingPhone.remove(r.id); Log.i(Store.TAG, "\"" + r.title() + "\": " + r.when.label + " didn't show up on Bluetooth"); }
        } }, POLL_MS);
    }

    private void trigger(final Model.Routine r) {
        if (pending.containsKey(r.id)) return;   // already waiting out its delay
        if (r.when.delay <= 0) { Runner.this.run(r, false); return; }
        Runnable later = new Runnable() { @Override public void run() {
            pending.remove(r.id);
            Model.Routine now = find(r.id);   // edited or switched off meanwhile: the current version, or nothing
            if (now != null && now.on) Runner.this.run(now, false);
        } };
        pending.put(r.id, later);
        h.postDelayed(later, r.when.delay * 60000L);
        Log.i(Store.TAG, "\"" + r.title() + "\" in " + r.when.delay + " min");
    }

    /** car_on routines waiting for Dog Mode to notice that the car is on (once each). */
    private final Set<Long> dogRetry = new HashSet<Long>();

    /** Dog Mode has the car, or was left behind and the car hasn't been switched on since ("dog_left": that one is done). */
    private static boolean dogMode(Context c) {
        String s = DogMode.status();
        int st = DogMode.state(s);
        return st == DogMode.ON || st == DogMode.LEFT && Signals.ready(c) != 1 && !s.equals(Store.misc(c).getString("dog_left", null));
    }

    /** Starts the steps on their own thread, unless this routine is running already or a condition says no. */
    private void run(final Model.Routine r, final boolean now) {
        if (dogMode(this)) {
            Log.i(Store.TAG, "\"" + r.title() + "\": not while Dog Mode is on");
            if (now) Notice.warn(this, "Routines don\u2019t run during Dog Mode.");
            // The car was just switched on: Dog Mode takes a second or two to notice.
            if (r.when.type.equals("car_on") && dogRetry.add(r.id)) h.postDelayed(new Runnable() { @Override public void run() {
                Model.Routine cur = find(r.id);
                if (cur != null && cur.on) Runner.this.run(cur, now);
                dogRetry.remove(r.id);
            } }, 5000);
            return;
        }
        if (running.contains(r.id)) { Log.i(Store.TAG, "\"" + r.title() + "\" is already running"); return; }
        if (!now) {
            if (r.onlyParked && Signals.parked(this) != 1) { Log.i(Store.TAG, "\"" + r.title() + "\": not in P"); return; }
            if (r.light != 0 && Signals.night(this) != (r.light == 2 ? 1 : 0)) { Log.i(Store.TAG, "\"" + r.title() + "\": day / night"); return; }
        }
        running.add(r.id);
        final Context c = getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            int failed = 0;
            String what = null, why = "";   // the first failed step and its reason, shown in the warning
            Log.i(Store.TAG, "running \"" + r.title() + "\"");
            // If blocks: per level, the condition (1 true, 0 false, -1 not tested: run neither side) and which side we're on
            int[] cond = new int[r.steps.size() + 1];
            boolean[] otherwise = new boolean[cond.length];
            int depth = 0;
            for (Model.Step s : r.steps) {
                boolean active = true;
                for (int k = 0; k < depth; k++) if (cond[k] < 0 || (cond[k] == 1) == otherwise[k]) { active = false; break; }
                if (s.type.equals("if")) {
                    int v = -1;
                    if (active) {
                        Boolean b = Actions.test(c, s);
                        if (b == null) {
                            failed++;
                            if (what == null) what = Lang.part("A condition couldn't be read.");
                            Log.i(Store.TAG, "  " + Text.step(s) + ": failed: couldn't be read");
                        }
                        else { v = b ? 1 : 0; Log.i(Store.TAG, "  " + Text.step(s) + ": " + b); }
                    }
                    cond[depth] = v; otherwise[depth] = false; depth++;
                    continue;
                }
                if (s.type.equals("else")) { if (depth > 0) otherwise[depth - 1] = true; continue; }
                if (s.type.equals("end")) { if (depth > 0) depth--; continue; }
                if (!active) continue;
                if (dogMode(c)) { Log.i(Store.TAG, "  stopped: Dog Mode is on"); break; }   // started during a wait
                Actions.Result res = Actions.run(c, s, !now && r.when.type.equals("star"));
                Log.i(Store.TAG, "  " + Text.step(s) + ": " + res);
                if (!res.ok) {
                    failed++;
                    if (what == null) {
                        // The step's own label when it reads as a name ("Open Apple CarPlay"), not one with a value or
                        // the driver's own text in it. Only our own reasons: a spoken reply or exception is logged only.
                        String label = Text.step(s);
                        what = label.length() <= 32 && label.indexOf('\u00b7') < 0 && label.indexOf('\u201c') < 0
                                ? Lang.f("{} didn't work.", label) : Lang.part("1 step didn't work.");
                        why = res.quiet || res.why.isEmpty() ? "" : " " + Lang.part(res.why);
                    }
                }
            }
            Store.misc(c).edit().putLong("ran_" + r.id, System.currentTimeMillis()).putInt("failed_" + r.id, failed).apply();
            // "Leave Home: Open Apple CarPlay didn't work. Apps open only in P." / "Leave Home: 2 steps didn't work. ..."
            if (failed == 1) Notice.warn(c, r.title() + ": " + what + why);
            else if (failed > 1) Notice.warn(c, r.title() + ": " + Lang.f("{} steps didn't work.", failed) + why);
            h.post(new Runnable() { @Override public void run() { running.remove(r.id); } });
            main.post(new Runnable() { @Override public void run() { MainActivity.refreshAll(); } });
        } }, "ccncAutoRun").start();
    }

    /**
     * Starts the runner for the car's own broadcasts while it isn't running (boot, power-on, ignition, Valet Mode),
     * handing the broadcast on.
     */
    public static final class Wake extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (i == null || i.getAction() == null) return;
            send(c, new Intent(c, Runner.class).setAction(EVENT).putExtra("event", i.getAction())
                    .putExtra("extras", i.getExtras() == null ? new Bundle() : i.getExtras()));
        }
    }
}
