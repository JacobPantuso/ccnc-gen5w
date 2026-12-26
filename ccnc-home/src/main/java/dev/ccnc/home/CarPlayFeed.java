package dev.ccnc.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Log;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the connected iPhone tells the unit over CarPlay: route guidance (Apple Maps, Google Maps), calls, the phone's
 * signal, battery and name. The unit's iAP2 server ({@code com.tcc.iap2server.Iap2Service}) hands every notification to
 * each registered listener whose type mask asks for it; DiPO (the CarPlay app) and stock Settings are two such listeners
 * already. This is a third one, under its own name: registering again with the same name replaces the old entry, a
 * listener that dies is dropped by the server, and a late listener is sent the phone's name and transport at once. It
 * only listens: route guidance is started by DiPO, and nothing here sends anything to the phone.
 *
 * The iAP2 classes come from the unit's shared library com.tcc.iap2 (see the manifest) and are used by reflection. The
 * listener is a plain Binder that reads the IIap2Listener transactions itself, so no stub class is needed at build time.
 * Off the car (no iAP2 server) it stays idle.
 */
final class CarPlayFeed {

    static final String TAG = "ccncCarPlayFeed";
    private static final String NAME = "dev.ccnc.home";
    private static final ComponentName SERVER = new ComponentName("com.tcc.iap2server", "com.tcc.iap2server.Iap2Service");
    private static final String LISTENER = "com.tcc.iap2.IIap2Listener";

    // listener type bits (Iap2Const.ListenerType): Iap2, Power, Telephony, Notifications (device info), RouteGuidance
    private static final int MASK = 0x1 | 0x2 | 0x8 | 0x20 | 0x1000;

    // notification ids (Iap2Const.NotiType)
    private static final int POWER = 0x14, DEVICE_INFO = 0x19, DEVICE_TIME = 0x1b, CALL_STATE = 0x1e, TELEPHONY = 0x1f,
            ROUTE = 0x78, MANEUVER = 0x79, LANES = 0x7a;

    // item types (Iap2NotiMsg): 3 and 7 are longs, 10 strings, 13 groups, 11 12 14 carry nothing read here, the rest ints
    private static final int T_NUM64 = 3, T_U32 = 6, T_U64 = 7, T_STRING = 10, T_GROUP = 13;

    /** Route guidance as the phone last described it. Distances in metres, times in seconds; -1 when not sent. */
    static final class Route {
        /** RouteGuidanceState: 0 no route, 1 route set, 2 arrived, 3 loading, 4 locating, 5 rerouting, 6 proceed to route */
        int state = 0;
        /** ManeuverState: 0 continue, 1 initial, 2 prepare, 3 execute */
        int maneuverState = -1;
        String road, destination, source;
        /** arrival time, ms since 1970, or 0 */
        long eta;
        long timeLeft = -1, distanceLeft = -1, toNext = -1;
        String distanceLeftText, toNextText;
        /** DistanceDisplayUnits: 0 km, 1 mi, 2 m, 3 yd, 4 ft */
        int distanceLeftUnits = -1, toNextUnits = -1;
        /** indexes of the maneuvers being shown now, first is next */
        int[] current = new int[0];
        int maneuverCount = -1;
        /** maneuvers by index */
        final TreeMap<Integer, Maneuver> maneuvers = new TreeMap<>();
        Lanes lanes;
        long updated;

        boolean active() { return state == 1 || state == 3 || state == 4 || state == 5 || state == 6; }

        /** the next maneuver, or null */
        Maneuver next() { return current.length > 0 ? maneuvers.get(current[0]) : null; }
    }

    static final class Maneuver {
        int index;
        String description, afterRoad, distanceText;
        /** ManeuverType (Iap2Const.ManeuverType): 1 left, 2 right, 3 straight, 4 U-turn, 6 enter roundabout, ... */
        int type = -1;
        long distance = -1;
        int units = -1;
        /** 0 right-hand traffic, 1 left-hand */
        int drivingSide = -1;
        int junction = -1;
    }

    static final class Lanes {
        int index = -1;
        String instruction;
        /** per lane, left to right: 0 not good, 1 good, 2 preferred */
        int[] status = new int[0];
    }

    static final class Call {
        String id, number, name;
        /** CallStateStatus: 0 disconnected, 1 sending, 2 ringing, 3 connecting, 4 active, 5 held, 6 disconnecting */
        int status;
        /** 1 incoming, 2 outgoing */
        int direction;
        long start;
    }

    /** The phone itself. -1 when not sent. */
    static final class Phone {
        boolean connected;
        String name, operator;
        /** 0-5 bars */
        int signal = -1;
        /** percent */
        int battery = -1;
        /** BatteryChargingState: 0 disabled, 1 charging, 2 charged */
        int charging = -1;
        /** the phone's offset from UTC, minutes, daylight saving included; Integer.MIN_VALUE when not sent */
        int utcOffset = Integer.MIN_VALUE;
        int voicemail = -1, callCount = -1;
        boolean muted;
    }

    interface Listener { void changed(); }

    private static CarPlayFeed instance;

    static synchronized CarPlayFeed get(Context c) {
        if (instance == null) instance = new CarPlayFeed(c.getApplicationContext());
        return instance;
    }

    static final android.net.Uri URI = android.net.Uri.parse("content://dev.ccnc.home.carplay");

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** registration and parsing: the server calls listeners one by one on one thread, so a reply must go back at once */
    private final Handler work;
    private final List<Listener> listeners = new ArrayList<>();
    private final Object lock = new Object();
    private Route route = new Route();
    private final LinkedHashMap<String, Call> calls = new LinkedHashMap<>();
    private Phone phone = new Phone();

    private boolean started, bound, unavailable;
    private Object service;
    private Object listenerProxy;
    private final Binder binder = new ListenerBinder();
    private final Runnable changed = new Runnable() {
        @Override public void run() {
            for (Listener l : new ArrayList<>(listeners)) l.changed();
            try { ctx.getContentResolver().notifyChange(URI, null, false); } catch (Throwable ignored) { }
        }
    };

    private CarPlayFeed(Context ctx) {
        this.ctx = ctx;
        HandlerThread t = new HandlerThread("ccncCarPlayFeed");
        t.start();
        work = new Handler(t.getLooper());
    }

    /** Main thread. Binds once per process and registers; idempotent. */
    void start() {
        if (started || unavailable) return;
        started = true;
        bind();
    }

    void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }

    void removeListener(Listener l) { listeners.remove(l); }

    // ---- snapshots (copies, safe to keep) ----

    Route route() {
        synchronized (lock) { return copy(route); }
    }

    List<Call> calls() {
        synchronized (lock) {
            List<Call> out = new ArrayList<>();
            for (Call c : calls.values()) out.add(copy(c));
            return out;
        }
    }

    Phone phone() {
        synchronized (lock) { return copy(phone); }
    }

    // ---- binding ----

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            try {
                Class<?> stub = Class.forName("com.tcc.iap2.IIap2Service$Stub");
                final Object svc = stub.getMethod("asInterface", IBinder.class).invoke(null, b);
                service = svc;
                // off the main thread: the server takes its listener lock, which its dispatch thread may be holding
                work.post(new Runnable() { @Override public void run() {
                    try {
                        register(svc);
                    } catch (Throwable t) {
                        Log.w(TAG, "iAP2 registration failed", t);
                    }
                } });
            } catch (Throwable t) {
                Log.w(TAG, "iAP2 interface not usable", t);
                unavailable = true;
            }
        }

        @Override public void onServiceDisconnected(ComponentName n) {
            // the server died: its listener list went with it; Android rebinds and onServiceConnected registers again
            Log.w(TAG, "iAP2 server gone");
            service = null;
            clear();
        }
    };

    private void bind() {
        try {
            // no BIND_AUTO_CREATE: attach when the system has started the server, leave its lifecycle alone
            bound = ctx.bindService(new Intent().setComponent(SERVER), conn, 0);
        } catch (Throwable t) {
            bound = false;
        }
        if (!bound) {
            try { ctx.unbindService(conn); } catch (Throwable ignored) { }
            unavailable = true;
            Log.i(TAG, "no iAP2 server on this unit");
        }
    }

    private void register(Object service) throws Exception {
        Class<?> li = Class.forName("com.tcc.iap2.IIap2Listener");
        if (listenerProxy == null) {
            listenerProxy = Proxy.newProxyInstance(li.getClassLoader(), new Class<?>[]{li}, new InvocationHandler() {
                @Override public Object invoke(Object proxy, Method m, Object[] args) {
                    String n = m.getName();
                    if ("asBinder".equals(n)) return binder;
                    if ("hashCode".equals(n)) return System.identityHashCode(proxy);
                    if ("equals".equals(n)) return proxy == args[0];
                    if ("toString".equals(n)) return "CarPlayFeed";
                    return null;   // connected / disconnected / notify arrive through the binder, never here
                }
            });
        }
        Class<?> infoClass = Class.forName("com.tcc.iap2.Iap2ListenerInfo");
        Object info = infoClass.newInstance();
        infoClass.getMethod("onSetListenerName", String.class).invoke(info, NAME);
        infoClass.getMethod("onSetSupportType", int.class).invoke(info, MASK);
        Object ok = Class.forName("com.tcc.iap2.IIap2Service").getMethod("Iap2SvcInit", li, infoClass)
                .invoke(service, listenerProxy, info);
        Log.i(TAG, "registered as " + NAME + " -> " + ok);
    }

    // ---- the listener ----

    /** IIap2Listener's transactions: 1 notify(int, int, int, Iap2NotiMsg), 2 connected(int, String), 3 disconnected(int). */
    private final class ListenerBinder extends Binder {
        ListenerBinder() { attachInterface(null, LISTENER); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            if (code < 1 || code > 3) {
                try { return super.onTransact(code, data, reply, flags); } catch (Throwable t) { return false; }
            }
            try {
                data.enforceInterface(LISTENER);
                if (code == 1) {
                    final int what = data.readInt();
                    data.readInt();
                    data.readInt();
                    if (wanted(what) && data.readInt() != 0) {
                        // unparcel here (the parcel is only valid now), read it on the worker
                        final Object msg = creator().createFromParcel(data);
                        if (msg != null) work.post(new Runnable() { @Override public void run() {
                            try { handle(what, msg); } catch (Throwable t) { Log.w(TAG, "notification " + what, t); }
                        } });
                    }
                } else if (code == 2) {
                    data.readInt();
                    data.readString();
                    work.post(new Runnable() { @Override public void run() { connected(true); } });
                } else {
                    data.readInt();
                    work.post(new Runnable() { @Override public void run() { connected(false); } });
                }
            } catch (Throwable t) {
                Log.w(TAG, "listener " + code, t);
            }
            if (reply != null) reply.writeNoException();
            return true;
        }
    }

    private static Parcelable.Creator<?> creatorCache;

    private static Parcelable.Creator<?> creator() throws Exception {
        if (creatorCache == null) {
            creatorCache = (Parcelable.Creator<?>) Class.forName("com.tcc.iap2.Iap2NotiMsg").getField("CREATOR").get(null);
        }
        return creatorCache;
    }

    private void connected(boolean on) {
        synchronized (lock) {
            phone.connected = on;
        }
        if (!on) clear();
        else main.post(changed);
    }

    /** The phone left (or the server died): forget everything it said. */
    private void clear() {
        synchronized (lock) {
            route = new Route();
            calls.clear();
            phone = new Phone();
        }
        main.post(changed);
    }

    // ---- notifications ----

    private static boolean wanted(int what) {
        return what == POWER || what == DEVICE_INFO || what == DEVICE_TIME || what == CALL_STATE || what == TELEPHONY
                || what == ROUTE || what == MANEUVER || what == LANES;
    }

    private static Method mGroup;

    /** worker thread */
    private void handle(int what, Object msg) throws Exception {
        if (mGroup == null) mGroup = msg.getClass().getMethod("getItemGroup");
        Object g = mGroup.invoke(msg);
        if (g == null) return;
        Items it = new Items(g);
        synchronized (lock) {
            switch (what) {
                case ROUTE: route(it); break;
                case MANEUVER: maneuver(it); break;
                case LANES: lanes(it); break;
                case CALL_STATE: call(it); break;
                case TELEPHONY: telephony(it); break;
                case POWER: power(it); break;
                case DEVICE_INFO: { String n = it.string(0); if (n != null) phone.name = n; break; }
                case DEVICE_TIME: {
                    long tz = it.num(1), dst = it.num(2);
                    if (tz != Long.MIN_VALUE) phone.utcOffset = (int) tz + (dst != Long.MIN_VALUE ? (int) dst : 0);
                    break;
                }
                default: break;
            }
        }
        main.removeCallbacks(changed);
        main.post(changed);
    }

    /** RouteGuidanceUpdate: the phone sends what changed, so only the items present are taken. */
    private void route(Items it) {
        Route r = route;
        int before = r.state;
        for (int i = 0; i < it.count; i++) {
            switch (it.id(i)) {
                case 1: r.state = (int) it.numAt(i); break;
                case 2: r.maneuverState = (int) it.numAt(i); break;
                case 3: r.road = it.stringAt(i); break;
                case 4: r.destination = it.stringAt(i); break;
                case 5: { long v = it.numAt(i); r.eta = v <= 0 ? 0 : v < 100000000000L ? v * 1000 : v; break; }
                case 6: r.timeLeft = it.numAt(i); break;
                case 7: r.distanceLeft = it.numAt(i); break;
                case 8: r.distanceLeftText = it.stringAt(i); break;
                case 9: r.distanceLeftUnits = (int) it.numAt(i); break;
                case 10: r.toNext = it.numAt(i); break;
                case 11: r.toNextText = it.stringAt(i); break;
                case 12: r.toNextUnits = (int) it.numAt(i); break;
                case 13: r.current = it.intsAt(i); break;
                case 14: r.maneuverCount = (int) it.numAt(i); break;
                case 19: r.source = it.stringAt(i); break;
                default: break;
            }
        }
        r.updated = System.currentTimeMillis();
        if (r.state == 0 || r.state == 2) {
            // the route ended: keep the state, where it came from and (arrived) where it went, nothing else
            Route e = new Route();
            e.state = r.state;
            e.source = r.source;
            if (r.state == 2) e.destination = r.destination;
            e.updated = r.updated;
            route = e;
            r = e;
        } else if (r.state == 5 && before != 5) {
            // rerouting: the new route numbers its maneuvers from 0 again
            r.maneuvers.clear();
            r.lanes = null;
        }
        if (r.maneuverCount >= 0) {
            while (!r.maneuvers.isEmpty() && r.maneuvers.lastKey() >= r.maneuverCount) r.maneuvers.pollLastEntry();
        }
        if (before != r.state) Log.i(TAG, "route state " + before + " -> " + r.state + (r.source != null ? " (" + r.source + ")" : ""));
    }

    private void maneuver(Items it) {
        long idx = it.num(1);
        if (idx == Long.MIN_VALUE) return;
        // each update describes the whole maneuver: nothing carries over from an older one with the same index
        Maneuver m = new Maneuver();
        m.index = (int) idx;
        route.maneuvers.put(m.index, m);
        for (int i = 0; i < it.count; i++) {
            switch (it.id(i)) {
                case 2: m.description = it.stringAt(i); break;
                case 3: m.type = (int) it.numAt(i); break;
                case 4: m.afterRoad = it.stringAt(i); break;
                case 5: m.distance = it.numAt(i); break;
                case 6: m.distanceText = it.stringAt(i); break;
                case 7: m.units = (int) it.numAt(i); break;
                case 8: m.drivingSide = (int) it.numAt(i); break;
                case 9: m.junction = (int) it.numAt(i); break;
                default: break;
            }
        }
        // a long route lists hundreds: drop the ones well behind, then the farthest ahead (the phone resends those later)
        int keepFrom = route.current.length > 0 ? route.current[0] - 2 : -1;
        while (route.maneuvers.size() > 64 && route.maneuvers.firstKey() < keepFrom) route.maneuvers.pollFirstEntry();
        while (route.maneuvers.size() > 256) route.maneuvers.pollLastEntry();
    }

    private void lanes(Items it) {
        Lanes l = new Lanes();
        // lanes come as one item of groups, or one item per lane: gather them all
        TreeMap<Integer, Integer> byIndex = new TreeMap<>();
        for (int i = 0; i < it.count; i++) {
            switch (it.id(i)) {
                case 1: l.index = (int) it.numAt(i); break;
                case 3: l.instruction = it.stringAt(i); break;
                case 2: {
                    Object[] lanes = it.groupsAt(i);
                    for (Object lg : lanes) {
                        try {
                            Items li = new Items(lg);
                            long idx = li.num(0), st = li.num(1);
                            if (idx != Long.MIN_VALUE) byIndex.put((int) idx, st == Long.MIN_VALUE ? 0 : (int) st);
                        } catch (Throwable ignored) { }
                    }
                    break;
                }
                default: break;
            }
        }
        l.status = new int[byIndex.size()];
        int k = 0;
        for (int st : byIndex.values()) l.status[k++] = st;
        route.lanes = l;
    }

    private void call(Items it) {
        String id = it.string(4);
        if (id == null) id = "";
        Call c = calls.get(id);
        if (c == null) {
            c = new Call();
            c.id = id;
        }
        for (int i = 0; i < it.count; i++) {
            switch (it.id(i)) {
                case 0: c.number = it.stringAt(i); break;
                case 1: c.name = it.stringAt(i); break;
                case 2: c.status = (int) it.numAt(i); break;
                case 3: c.direction = (int) it.numAt(i); break;
                case 12: c.start = it.numAt(i); break;
                default: break;
            }
        }
        if (c.status == 0) calls.remove(id);
        else calls.put(id, c);
    }

    private void telephony(Items it) {
        for (int i = 0; i < it.count; i++) {
            switch (it.id(i)) {
                case 0: phone.signal = (int) it.numAt(i); break;
                case 4: phone.operator = it.stringAt(i); break;
                case 9: phone.muted = it.numAt(i) != 0; break;
                case 10: phone.callCount = (int) it.numAt(i); break;
                case 11: phone.voicemail = (int) it.numAt(i); break;
                default: break;
            }
        }
    }

    private void power(Items it) {
        long level = it.num(6), state = it.num(5);
        // BatteryChargeLevel is 0-65535
        if (level != Long.MIN_VALUE) phone.battery = (int) Math.round(level * 100.0 / 65535);
        if (state != Long.MIN_VALUE) phone.charging = (int) state;
    }

    /** One Iap2NotiMsg.Iap2ObjGroup, read through reflection. */
    private static final class Items {
        private static volatile Method mCount;
        private static Method mId, mType, mInts, mLongs, mStrings, mGroups;
        final Object g;
        final int count;

        Items(Object g) throws Exception {
            this.g = g;
            init(g.getClass());
            count = (Integer) mCount.invoke(g);
        }

        private static synchronized void init(Class<?> c) throws Exception {
            if (mCount == null) {
                mId = c.getMethod("getItemId", int.class);
                mType = c.getMethod("getItemParamType", int.class);
                mInts = c.getMethod("getIntArrayByIndex", int.class);
                mLongs = c.getMethod("getLongArrayByIndex", int.class);
                mStrings = c.getMethod("getStringArrayByIndex", int.class);
                mGroups = c.getMethod("getGroupArrayByIndex", int.class);
                mCount = c.getMethod("getItemCnt");   // last: it says the rest are set
            }
        }

        int id(int i) {
            try { return (Integer) mId.invoke(g, i); } catch (Throwable t) { return -1; }
        }

        private int type(int i) {
            try { return (Integer) mType.invoke(g, i); } catch (Throwable t) { return -1; }
        }

        /** the item's first number; unsigned 32-bit kept positive; Long.MIN_VALUE when it has none */
        long numAt(int i) {
            try {
                int t = type(i);
                if (t == T_NUM64 || t == T_U64) {
                    long[] v = (long[]) mLongs.invoke(g, i);
                    return v != null && v.length > 0 ? v[0] : Long.MIN_VALUE;
                }
                if (t == T_STRING || t == T_GROUP || t > T_GROUP || t < 0 || t == 11 || t == 12) return Long.MIN_VALUE;
                int[] v = (int[]) mInts.invoke(g, i);
                if (v == null || v.length == 0) return Long.MIN_VALUE;
                switch (t) {
                    case 0: return (byte) v[0];
                    case 1: return (short) v[0];
                    case 4: return v[0] & 0xffL;
                    case 5: return v[0] & 0xffffL;
                    case T_U32: return v[0] & 0xffffffffL;
                    default: return v[0];
                }
            } catch (Throwable e) {
                return Long.MIN_VALUE;
            }
        }

        int[] intsAt(int i) {
            try {
                int[] v = (int[]) mInts.invoke(g, i);
                return v != null ? v.clone() : new int[0];
            } catch (Throwable e) {
                return new int[0];
            }
        }

        String stringAt(int i) {
            try {
                if (type(i) != T_STRING) return null;
                String[] v = (String[]) mStrings.invoke(g, i);
                return v != null && v.length > 0 ? v[0] : null;
            } catch (Throwable e) {
                return null;
            }
        }

        Object[] groupsAt(int i) {
            try {
                if (type(i) != T_GROUP) return new Object[0];
                Object[] v = (Object[]) mGroups.invoke(g, i);
                return v != null ? v : new Object[0];
            } catch (Throwable e) {
                return new Object[0];
            }
        }

        private int find(int id) {
            for (int i = 0; i < count; i++) if (id(i) == id) return i;
            return -1;
        }

        long num(int id) { int i = find(id); return i < 0 ? Long.MIN_VALUE : numAt(i); }

        String string(int id) { int i = find(id); return i < 0 ? null : stringAt(i); }
    }

    // ---- copies ----

    private static Route copy(Route r) {
        Route o = new Route();
        o.state = r.state; o.maneuverState = r.maneuverState; o.road = r.road; o.destination = r.destination; o.source = r.source;
        o.eta = r.eta; o.timeLeft = r.timeLeft; o.distanceLeft = r.distanceLeft; o.toNext = r.toNext;
        o.distanceLeftText = r.distanceLeftText; o.toNextText = r.toNextText;
        o.distanceLeftUnits = r.distanceLeftUnits; o.toNextUnits = r.toNextUnits;
        o.current = r.current.clone(); o.maneuverCount = r.maneuverCount; o.updated = r.updated;
        for (Map.Entry<Integer, Maneuver> e : r.maneuvers.entrySet()) o.maneuvers.put(e.getKey(), copy(e.getValue()));
        if (r.lanes != null) {
            Lanes l = new Lanes();
            l.index = r.lanes.index; l.instruction = r.lanes.instruction; l.status = r.lanes.status.clone();
            o.lanes = l;
        }
        return o;
    }

    private static Maneuver copy(Maneuver m) {
        Maneuver o = new Maneuver();
        o.index = m.index; o.description = m.description; o.afterRoad = m.afterRoad; o.distanceText = m.distanceText;
        o.type = m.type; o.distance = m.distance; o.units = m.units; o.drivingSide = m.drivingSide; o.junction = m.junction;
        return o;
    }

    private static Call copy(Call c) {
        Call o = new Call();
        o.id = c.id; o.number = c.number; o.name = c.name; o.status = c.status; o.direction = c.direction; o.start = c.start;
        return o;
    }

    private static Phone copy(Phone p) {
        Phone o = new Phone();
        o.connected = p.connected; o.name = p.name; o.operator = p.operator; o.signal = p.signal; o.battery = p.battery;
        o.charging = p.charging; o.utcOffset = p.utcOffset; o.voicemail = p.voicemail; o.callCount = p.callCount; o.muted = p.muted;
        return o;
    }

    /** "km", "mi", "m", "yd", "ft" for a DistanceDisplayUnits value, or "" */
    static String unit(int u) {
        switch (u) {
            case 0: return "km";
            case 1: return "mi";
            case 2: return "m";
            case 3: return "yd";
            case 4: return "ft";
            default: return "";
        }
    }
}
