package dev.ccnc.home;

import android.app.ActivityManager;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;
import dev.ccnc.common.SystemChanges;
import dev.ccnc.common.Themes;

/**
 * ccNC's incoming-call and in-call screens for Bluetooth calls, drawn over the stock ones. The stock
 * screens keep running underneath, so taking this window away always leaves a working call screen; {@link CallLogic}
 * decides when that happens. Lives in ccNC Home's VolumeOsdService, the one ccNC process that always runs.
 *
 * Calls: com.broadcom.bt.hfdevice.BluetoothHfDevice (by reflection, as ccNC Phone dials): onMobisBTCallInfo tells
 * every registered app the call list; answer / hangup / sendDTMFcode / connectAudio / disconnectAudio need only the
 * BLUETOOTH permission. No Mute: the stock app keeps its own mute flag, and a mute it doesn't know of could outlive the call.
 *
 * Window: TYPE_SYSTEM_ALERT. On this car's PhoneWindowManager that is layer 17, the same as the stock incoming popup
 * (2008), so the later window is on top. The LivePatch step "callpopup" gives the stock popup type 2002 (layer 3: over
 * every activity, under ccNC's window); without it (left stock on another firmware) ccNC's window is added after the
 * popup and once more a second later. The rear camera (20) is above both; activities (2) are below.
 *
 * Threads: calls and checks on "ccncCall", drawing on the main thread. Each watches the other while the window is up.
 *
 * The icons are ccNC's (assets/call); the layout is ccNC for Gen5W's own.
 */
final class CallOverlay {
    static final String TAG = "ccncCall";
    private static final String HF = "com.broadcom.bt.hfdevice.BluetoothHfDevice";
    private static final String HF_EVENTS = "com.broadcom.bt.hfdevice.IBluetoothHfDeviceEventHandler";
    private static final String STOCK_PKG = "com.hkmc.bluetooth", STOCK_INCALL = "com.android.phone.InCallScreen";
    private static final int MODE_GPM = 0x74;
    /** BluetoothHfDevice.GET_BT_STATUS_CALL: 0 = BTCALL_IDLE. */
    private static final int STATUS_CALL = 0x0a, STATUS_ERROR = 0x64, AUDIO_CONNECTED = 2;
    private static final int TICK_MS = 300, STALE_MS = 2500, MAIN_STUCK_MS = 5000, RAISE_MS = 1000;

    private static CallOverlay instance;

    /** Main thread, once per process. Never throws: without it the stock call screens are simply what shows. */
    static void install(Context c) {
        if (instance != null) return;
        try { instance = new CallOverlay(c.getApplicationContext()); instance.connect(); }
        catch (Throwable t) { Log.w(TAG, "call screen off", t); }
    }

    private final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler work;

    // ---- worker thread only ----
    private final CallLogic logic = new CallLogic();
    private volatile Object hf;
    private Object modes, dipo;
    private CallLogic.Call call;
    private long activeSince;
    private String lookedUp;
    private int lastMode = -1;

    /** What the window draws; handed over whole, never changed after. */
    static final class Shown {
        int mode;
        String name = "", number = "", device = "";
        long activeSince;
        boolean audioKnown, onCar;
        /** The name is still being looked up. */
        boolean looking;
        /** ENDED: it never got past ringing. */
        boolean rang;
    }
    /** The last thing shown, for the moment after the call. */
    private Shown kept;
    /** The callpopup patch is in: the stock popup can't cover ccNC's window. */
    private volatile boolean popupUnder;
    /** An SOS call is on; the stock phone app keeps its popup away then too. */
    private static volatile boolean sos;
    static boolean sos() { return sos; }
    private static final String SOS = "com.hkmc.telematics.safety.action.EMERGENCY", SOS_X = "com.hkmc.telematics.safety.extra.";
    private static final int SOS_NONE = 5;

    // ---- shared ----
    /** Results of the name lookup: null while it runs. */
    private volatile String[] who;
    private volatile long workBeat, mainBeat;
    private volatile boolean up;

    private CallOverlay(Context c) {
        ctx = c;
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        HandlerThread t = new HandlerThread("ccncCall");
        t.start();
        work = new Handler(t.getLooper());
    }

    // ---------------------------------------------------------------- hands-free

    private void connect() throws Exception {
        ctx.registerReceiver(new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
            // type SOS_NONE: not an emergency, as the stock phone app reads it
            sos = i.getBooleanExtra(SOS_X + "EMERGENCY_ON", false) && i.getIntExtra(SOS_X + "EMERGENCY_TYPE", -1) != SOS_NONE;
            Log.i(TAG, "SOS " + sos);
            work.post(tick);
        } }, new IntentFilter(SOS), null, main);
        Class.forName(HF).getMethod("getProxy", Context.class, BluetoothProfile.ServiceListener.class)
                .invoke(null, ctx, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, final BluetoothProfile p) {
                work.post(new Runnable() { @Override public void run() { listen(p); } });
            }
            @Override public void onServiceDisconnected(int profile) {
                hf = null;
                work.post(tick);
            }
        });
    }

    private void listen(Object proxy) {
        try {
            Class<?> ev = Class.forName(HF_EVENTS);
            Object h = Proxy.newProxyInstance(ev.getClassLoader(), new Class<?>[]{ev}, new InvocationHandler() {
                @Override public Object invoke(Object self, Method m, Object[] a) {
                    String n = m.getName();
                    if (n.equals("onMobisBTCallInfo")) {
                        final Object info = a == null ? null : a[0];
                        work.post(new Runnable() { @Override public void run() { onInfo(info); } });
                    } else if (n.equals("equals")) return self == a[0];
                    else if (n.equals("hashCode")) return System.identityHashCode(self);
                    else if (n.equals("toString")) return "ccncCall";
                    return null;
                }
            });
            proxy.getClass().getMethod("registerEventHandler", ev).invoke(proxy, h);
            hf = proxy;
            Log.i(TAG, "listening for calls");
        } catch (Throwable t) { hf = null; Log.w(TAG, "no call events, call screen off", t); }
    }

    private void onInfo(Object info) {
        try {
            CallLogic.Call c = new CallLogic.Call();
            c.count = info == null ? 0 : (Integer) get(info, "GetNumberOfCalls");
            if (c.count > 0) {
                c.status = (Integer) at(info, "GetCallStatus");
                c.direction = (Integer) at(info, "GetCallDirection");
                c.tmu = (Integer) at(info, "GetKIATMU");
                String num = (String) at(info, "GetCallerNumber");
                if (TextUtils.isEmpty(num)) num = (String) get(info, "GetIncomingNumber");
                c.number = num == null ? "" : num.trim();
                if (c.status == CallLogic.ST_NOCALL && call != null) {               // between two states: still that call
                    if (c.number.length() == 0) c.number = call.number;
                } else if (c.status != CallLogic.ST_ACTIVE) activeSince = 0;
                else if (activeSince == 0) activeSince = SystemClock.elapsedRealtime();
                // no numbers or names in the log
                Log.i(TAG, "calls=" + c.count + " status=" + c.status + " dir=" + c.direction + " tmu=" + c.tmu);
            } else activeSince = 0;
            call = c.count > 0 ? c : null;
        } catch (Throwable t) {
            Log.w(TAG, "call info unreadable", t);
            logic.handOver("call info unreadable");
        }
        work.removeCallbacks(tick);
        tick.run();
    }

    private static Object get(Object o, String m) throws Exception { return o.getClass().getMethod(m).invoke(o); }
    private static Object at(Object o, String m) throws Exception { return o.getClass().getMethod(m, int.class).invoke(o, 0); }

    // ---------------------------------------------------------------- worker: checks while there's a call

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            work.removeCallbacks(this);
            Shown s = new Shown();
            try { s = check(); }
            catch (Throwable t) { Log.w(TAG, "check failed, stock call screen", t); if (call == null) logic.reset(); else logic.handOver("check failed"); s = new Shown(); }
            workBeat = SystemClock.elapsedRealtime();
            final Shown f = s;
            main.post(new Runnable() { @Override public void run() { apply(f); } });
            // The main thread hangs with the window up: nothing else can take it away. Home restarts by itself.
            if (up && workBeat - mainBeat > MAIN_STUCK_MS) {
                Log.e(TAG, "main thread stuck with the call screen up: restarting ccNC Home");
                android.os.Process.killProcess(android.os.Process.myPid());
            }
            if (call != null || up || f.mode != CallLogic.NONE) work.postDelayed(this, TICK_MS);
        }
    };

    private Shown check() throws Exception {
        long now = SystemClock.elapsedRealtime();
        Shown s = new Shown();
        Object p = hf;
        if (p == null) { call = null; activeSince = 0; }                          // hands-free service gone: no call to follow
        if (call != null) {
            int st = (Integer) p.getClass().getMethod("getMobisBTStatus", int.class).invoke(p, STATUS_CALL);
            if (st == 0) { call = null; activeSince = 0; }                        // over, even if its event was missed
            else if (st == STATUS_ERROR) logic.handOver("call status unreadable");
        }
        if (call == null) {
            who = null; lookedUp = null;
            CallLogic.Env e = null;
            if (logic.showing()) try { e = new CallLogic.Env(); readCar(e); } catch (Throwable t) { e = null; Log.w(TAG, "after the call", t); }
            int m = logic.update(null, e, now);
            if (m == CallLogic.ENDED && kept != null) {
                s.mode = m;
                s.name = kept.name; s.number = kept.number; s.device = kept.device;
                s.rang = kept.mode == CallLogic.INCOMING;
                if (lastMode != m) Log.i(TAG, "show " + m);
                lastMode = m;
            } else { logic.reset(); kept = null; lastMode = -1; }
            return s;
        }
        if (lastMode == -1 || lastMode == CallLogic.ENDED) popupUnder = SystemChanges.live("callpopup");
        CallLogic.Env e = new CallLogic.Env();
        BluetoothDevice dev = null;
        if (logic.stock == null) {                                                // once stock has the call, nothing to read
            e.enabled = SystemChanges.callScreenOn(ctx);
            e.popupUnder = popupUnder;
            if (p != null) {
                List<?> l = (List<?>) get(p, "getConnectedDevices");
                if (l != null && !l.isEmpty()) { e.handsFree = true; dev = (BluetoothDevice) l.get(0); }
            }
            readCar(e);
        }
        s.mode = logic.update(call, e, now);
        if (logic.stock != null) {
            if (lastMode != -2) Log.i(TAG, "stock call screen: " + logic.stock + (projectionBy == null ? "" : " (" + projectionBy + ")"));
            lastMode = -2;
            return s;
        }
        lookUp(call.number);
        String[] w = who;                                                         // null while it runs: shown without, filled in after
        s.looking = w == null;
        s.name = w == null ? "" : w[0];
        s.number = w == null ? "" : w[1];
        s.activeSince = activeSince;
        if (dev != null) {
            String n = dev.getName();
            s.device = n == null ? "" : n;
            if (s.mode == CallLogic.ACTIVE) try {
                int as = (Integer) p.getClass().getMethod("getAudioState", BluetoothDevice.class).invoke(p, dev);
                s.audioKnown = true; s.onCar = as == AUDIO_CONNECTED;
            } catch (Throwable t) { Log.w(TAG, "audio state", t); }
        }
        if (s.mode != lastMode) { Log.i(TAG, "show " + s.mode + (logic.waiting == null ? "" : ": " + logic.waiting)); lastMode = s.mode; }
        if (s.mode != CallLogic.NONE) kept = s;
        return s;
    }

    /** What said CarPlay / Android Auto has the screen, for the log. */
    private String projectionBy;

    /** CarPlay / Android Auto, the rear camera and the activity in front. Whatever can't be read stays "unknown". */
    private void readCar(CallLogic.Env e) {
        e.sos = sos;
        projectionBy = null;
        try {
            if (modes == null) modes = Class.forName("com.hkmc.mode.ModeManager").getConstructor(Context.class).newInstance(ctx);
            int[] l = (int[]) modes.getClass().getMethod("getAvailableMediaModes").invoke(modes);
            if (l != null) {
                e.projectionKnown = true;
                // Android Auto keeps the phone on hands-free, so its calls come here too. CarPlay in this list doesn't mean it is
                // running (isDiPOActivated below does, as for the stock app): the stock popup would show, so ccNC's does.
                for (int m : l) if (m == MODE_GPM) { e.projection = true; projectionBy = "Android Auto connected"; }
            }
            e.camera = (Boolean) get(modes, "isRearViewOn");
            e.cameraKnown = true;
        } catch (Throwable t) { modes = null; Log.w(TAG, "mode manager", t); }
        // The check the stock phone app makes itself.
        try {
            if (dipo == null) dipo = ctx.getSystemService("dipo");
            if (dipo == null) e.projectionKnown = false;             // can't rule CarPlay out: the stock screens show
            else if ((Boolean) get(dipo, "isDiPOActivated")) { e.projection = true; projectionBy = "CarPlay running"; }
        } catch (Throwable t) { e.projectionKnown = false; Log.w(TAG, "CarPlay state", t); }
        List<ActivityManager.RunningTaskInfo> r =
                ((ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(1);
        ComponentName top = r == null || r.isEmpty() ? null : r.get(0).topActivity;
        if (top == null) { e.projectionKnown = false; return; }
        String pk = top.getPackageName();
        if (Projection.CARPLAY_PKG.equals(pk) || Projection.ANDROID_AUTO_PKG.equals(pk)) { e.projection = true; projectionBy = "in front"; }
        e.stockInCallFront = STOCK_PKG.equals(pk) && STOCK_INCALL.equals(top.getClassName());
    }

    /**
     * Name from the car's own phonebook (the columns ccNC Phone reads), on its own thread. The provider answers null in
     * privacy mode (and while its database is closed): then neither name nor number is shown.
     */
    private void lookUp(final String number) {
        if (number.equals(lookedUp)) return;
        lookedUp = number; who = null;
        new Thread(new Runnable() { @Override public void run() {
            String[] r = {"", ""};
            Cursor c = null;
            try {
                c = ctx.getContentResolver().query(Uri.parse("content://com.android.contacts_bt/contacts"),
                        new String[]{"display_name", "phone1_number", "phone2_number", "phone3_number", "phone4_number", "phone5_number"},
                        null, null, null);
                if (c != null) {
                    r[1] = number;
                    search:
                    while (c.moveToNext()) for (int i = 1; i <= 5; i++) if (CallLogic.sameNumber(number, c.getString(i))) {
                        String n = c.getString(0);
                        r[0] = n == null ? "" : n.trim();
                        break search;
                    }
                }
            } catch (Throwable t) { Log.w(TAG, "name lookup: " + t.getClass().getSimpleName()); }
            finally { if (c != null) c.close(); }
            final String[] f = r;
            work.post(new Runnable() { @Override public void run() { if (number.equals(lookedUp)) { who = f; tick.run(); } } });
        } }, "ccncCallName").start();
    }

    // ---------------------------------------------------------------- commands (from taps)

    /** @param cmd a CallLogic.CMD_*; a command the car refuses or that throws gives the call to the stock screen. */
    private void send(final String method, final int cmd, final Character key) {
        work.post(new Runnable() { @Override public void run() {
            try {
                Object p = hf;
                Object ok = p == null ? Boolean.FALSE : key == null ? get(p, method)
                        : p.getClass().getMethod(method, char.class).invoke(p, key);
                Log.i(TAG, method + " = " + ok);
                if (!Boolean.TRUE.equals(ok)) logic.handOver(method + " refused");
                else if (cmd != CallLogic.CMD_NONE) logic.sent(cmd, SystemClock.elapsedRealtime());
            } catch (Throwable t) { Log.w(TAG, method, t); logic.handOver(method + " failed"); }
            tick.run();
        } });
    }

    private void handOver(final String why) {
        hide();
        work.post(new Runnable() { @Override public void run() { logic.handOver(why); tick.run(); } });
    }

    // ---------------------------------------------------------------- main thread: the window

    private FrameLayout root;
    private CallView view;
    private WindowManager.LayoutParams lp;
    private boolean raised;

    private final Runnable watch = new Runnable() { @Override public void run() {
        mainBeat = SystemClock.elapsedRealtime();
        if (root == null) return;
        if (mainBeat - workBeat > STALE_MS) { Log.w(TAG, "checks stopped, stock call screen"); hide(); return; }
        if (view != null) view.tickClock();
        main.postDelayed(this, 500);
    } };

    /** A window added at the same layer after ours (the stock popup) covers it: put ours on top once more. */
    private final Runnable raise = new Runnable() { @Override public void run() {
        if (root == null || raised) return;
        raised = true;
        try { wm.removeViewImmediate(root); wm.addView(root, lp); }
        catch (Throwable t) { Log.w(TAG, "raise", t); handOver("window"); }
    } };

    private void apply(Shown s) {
        mainBeat = SystemClock.elapsedRealtime();
        if (mainBeat - workBeat > STALE_MS || s.mode == CallLogic.NONE) { hide(); return; }
        try {
            if (root == null) show();
            view.set(s);
        } catch (Throwable t) { Log.w(TAG, "call screen failed, stock one shows", t); handOver("drawing"); }
    }

    private void show() {
        Themes.apply(ctx);
        FrameLayout r = new FrameLayout(ctx);
        r.addView(new Bg(ctx), new FrameLayout.LayoutParams(-1, -1));
        view = new CallView(ctx);
        r.addView(view, new FrameLayout.LayoutParams(-1, -1));
        lp = new WindowManager.LayoutParams(-1, -1,
                android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.OPAQUE);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.windowAnimations = R.style.OsdNoAnim;
        mainBeat = SystemClock.elapsedRealtime();
        root = r;
        raised = false;
        wm.addView(r, lp);
        up = true;
        main.removeCallbacks(watch); main.post(watch);
        main.removeCallbacks(raise); if (!popupUnder) main.postDelayed(raise, RAISE_MS);
    }

    private void hide() {
        main.removeCallbacks(watch);
        main.removeCallbacks(raise);
        FrameLayout r = root;
        root = null; view = null;
        if (r != null) try { wm.removeViewImmediate(r); } catch (Throwable t) { Log.w(TAG, "remove: " + t); }
        up = false;
    }

    // ---------------------------------------------------------------- drawing (1920 x 720, ccNC pixels)

    private static final int B_NONE = -1, B_ACCEPT = 0, B_DECLINE = 1, B_END = 2, B_AUDIO = 3, B_KEYPAD = 4, B_CLOSE = 5, B_KEY0 = 10;
    private static final String KEYS = "123456789*0#";
    private static final String[] LETTERS = {"", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", ""};

    private final class CallView extends View {
        private Shown s = new Shown();
        private boolean keypad, done;
        private int pressed = B_NONE;
        private String typed = "";
        private final Map<Integer, RectF> hit = new HashMap<Integer, RectF>();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        /** ccNC px -> view px, and the letterbox offset: one scale for both axes, so an 8" screen doesn't squash it sideways. */
        private float k = 1f, ox, oy;

        CallView(Context c) { super(c); }

        void set(Shown n) {
            if (n.mode != s.mode) { changedAt = SystemClock.uptimeMillis(); keypad = false; done = false; pressed = B_NONE; typed = ""; }
            boolean same = n.mode == s.mode && n.looking == s.looking && n.rang == s.rang && n.activeSince == s.activeSince && n.audioKnown == s.audioKnown && n.onCar == s.onCar
                    && TextUtils.equals(n.name, s.name) && TextUtils.equals(n.number, s.number) && TextUtils.equals(n.device, s.device)
                    && drawnVersion == Palette.VERSION;
            s = n;
            if (same) tickClock(); else invalidate();
        }

        /** Buttons change places between states: a tap meant for the one before mustn't hit the one that took its place. */
        private static final int SETTLE_MS = 500;
        private long changedAt;
        private int drawnVersion = -1;
        private String drawnClock = "";

        /** The call's length as shown, or "" when it isn't (not active yet, or its start isn't known). */
        private String clock() {
            return s.mode == CallLogic.ACTIVE && s.activeSince > 0 ? CallLogic.clock(SystemClock.elapsedRealtime() - s.activeSince) : "";
        }

        /** Redraws when the timer shows another second. */
        void tickClock() { if (!clock().equals(drawnClock)) invalidate(); }

        @Override protected void onDraw(Canvas c) {
            try { draw0(c); }
            catch (Throwable e) {
                Log.w(TAG, "draw", e);
                main.post(new Runnable() { @Override public void run() { handOver("drawing"); } });
            }
        }

        private void draw0(Canvas c) {
            if (drawnVersion != -1 && drawnVersion != Palette.VERSION) {   // day / night during a call: the background too, and all of both
                postInvalidate();
                View bg = root == null ? null : root.getChildAt(0);
                if (bg != null) bg.postInvalidate();
            }
            drawnVersion = Palette.VERSION;
            drawnClock = clock();
            c.save();
            k = Math.min(getWidth() / 1920f, getHeight() / 720f);
            if (k <= 0) k = 1f;
            ox = (getWidth() - 1920f * k) / 2f;
            oy = (getHeight() - 720f * k) / 2f;
            c.translate(ox, oy);
            c.scale(k, k);
            hit.clear();
            screen(c);
            c.restore();
        }

        private String title() {
            if (s.name.length() > 0) return s.name;
            if (s.number.length() > 0) return s.number;
            return s.looking ? "" : dev.ccnc.common.Lang.part("Unknown Caller");
        }

        /**
         * One layout for every state, so nothing jumps from ringing to talking to the end: the contact's circle on the
         * left (the dial keys take its place), who and what on the right, the buttons under it.
         */
        private void screen(Canvas c) {
            boolean in = s.mode == CallLogic.INCOMING, active = s.mode == CallLogic.ACTIVE, ended = s.mode == CallLogic.ENDED;
            boolean ringing = !active && !ended, typing = active && keypad;
            glow(c, ended ? 0x18 : 0x40);
            text(c, dev.ccnc.common.Lang.part("Phone"), 60, 60, 600, 36, true, Palette.TEXT, Paint.Align.LEFT);
            if (typing) keys(c); else contact(c, ringing);

            int x = 760, y = 470, h = 120;
            String st = ended ? "Call Ended" : in ? "Incoming Call" : active ? drawnClock : "Calling";
            int tone = ended ? Palette.SUBTEXT : Palette.ACCENT;
            Bitmap ic = art(in || s.rang && ended ? "bt_ic_call_incoming_n.png" : ringing ? "bt_ic_call_calling_n.png" : "bt_ic_call_connecting_n.png");
            if (ic != null) {
                p.setColor(0xFF000000);
                p.setColorFilter(new PorterDuffColorFilter(tone, PorterDuff.Mode.SRC_IN));
                c.drawBitmap(ic, null, new Rect(x, 156, x + 44, 200), p);
                p.setColorFilter(null);
            }
            text(c, st == drawnClock ? st : dev.ccnc.common.Lang.part(st), ic == null ? x : x + 60, 178, 900, 38, true, tone, Paint.Align.LEFT);
            text(c, title(), x - 4, 272, 1080, 88, true, Palette.TEXT, Paint.Align.LEFT);
            String num = s.name.length() > 0 ? s.number : "";
            if (typing && typed.length() > 0) text(c, typed, x, 366, 1080, 48, true, Palette.TEXT, Paint.Align.LEFT);
            else text(c, num.length() > 0 && s.device.length() > 0 ? num + "  ·  " + s.device : num + s.device, x, 366, 1080, 40, false, Palette.SUBTEXT, Paint.Align.LEFT);
            if (ended) return;

            if (in) {
                button(c, B_ACCEPT, new RectF(x, y, x + 520, y + h), GREEN, "bt_ic_call_connecting", "Accept");
                button(c, B_DECLINE, new RectF(x + 540, y, x + 1060, y + h), RED, "bt_ic_call_end", "Decline");
            } else if (active) {
                if (s.audioKnown) {
                    button(c, B_AUDIO, new RectF(x, y, x + 420, y + h), 0, s.onCar ? "bt_ic_useprivate" : "bt_ic_handsfree", s.onCar ? "Use Phone" : "Use Hands-Free");
                    x += 440;
                }
                button(c, B_KEYPAD, new RectF(x, y, x + 270, y + h), 0, "bt_ic_tab_dial_3tab", "Keypad");
                button(c, B_END, new RectF(x + 290, y, x + 620, y + h), RED, "bt_ic_end", "End");
            } else button(c, B_END, new RectF(x, y, x + 520, y + h), RED, "bt_ic_end", "End");
            close(c);
        }

        private static final int CX = 400, CY = 350, R = 160, PULSE_MS = 2200;
        private static final int GREEN = 0xFF1F9D55, RED = 0xFFC5303A;

        /** A soft light behind the contact's circle. */
        private void glow(Canvas c, int alpha) {
            p.setColor(0xFF000000);
            p.setShader(new RadialGradient(CX, CY, 760, Palette.alpha(Palette.ACCENT, alpha), Palette.alpha(Palette.ACCENT, 0), Shader.TileMode.CLAMP));
            c.drawCircle(CX, CY, 760, p);
            p.setShader(null);
        }

        /** The contact's initials (a figure without a name) in a circle; rings go out from it while it rings. */
        private void contact(Canvas c, boolean ringing) {
            removeCallbacks(pulse);
            if (ringing) {
                float at = SystemClock.uptimeMillis() % PULSE_MS / (float) PULSE_MS;
                for (int i = 0; i < 2; i++) {
                    float f = (at + i * 0.5f) % 1f;
                    p.setColor(Palette.alpha(Palette.ACCENT, (int) (0x60 * (1 - f))));
                    c.drawCircle(CX, CY, R + 90 * f, p);
                }
                postDelayed(pulse, 40);
            } else {
                p.setColor(Palette.alpha(Palette.ACCENT, 0x24));
                c.drawCircle(CX, CY, R + 34, p);
            }
            float dim = Math.min(0.92f, 0.42f / Math.max(0.1f, Palette.lum(Palette.ACCENT)));   // white has to read on it, whatever the accent
            p.setColor(0xFF000000);
            p.setShader(new LinearGradient(CX, CY - R, CX, CY + R, shade(Palette.ACCENT, dim), shade(Palette.ACCENT, dim * 0.45f), Shader.TileMode.CLAMP));
            c.drawCircle(CX, CY, R, p);
            p.setShader(null);
            String i = CallLogic.initials(s.name);
            if (i.length() > 0) { text(c, i, CX, CY, 2 * R, 128, true, 0xFFFFFFFF, Paint.Align.CENTER); return; }
            c.save();
            Path clip = new Path();
            clip.addCircle(CX, CY, R, Path.Direction.CW);
            c.clipPath(clip);
            p.setColor(0xF2FFFFFF);
            c.drawCircle(CX, CY - 40, 54, p);
            c.drawOval(new RectF(CX - 104, CY + 34, CX + 104, CY + 230), p);
            p.setColor(0xFF000000);
            c.restore();
        }

        private final Runnable pulse = new Runnable() { @Override public void run() {
            int r = R + 95;
            invalidate((int) (ox + (CX - r) * k), (int) (oy + (CY - r) * k), (int) (ox + (CX + r) * k) + 1, (int) (oy + (CY + r) * k) + 1);
        } };

        private int shade(int color, float f) {
            return 0xFF000000 | (int) (Color.red(color) * f) << 16 | (int) (Color.green(color) * f) << 8 | (int) (Color.blue(color) * f);
        }

        /** Top right: gives the call to the stock screens. */
        private void close(Canvas c) {
            RectF cl = new RectF(1780, 20, 1880, 100);
            text(c, "✕", cl.centerX(), cl.centerY(), 80, 40, false, Palette.TEXT, Paint.Align.CENTER);
            hit.put(B_CLOSE, cl);
        }

        /** The dial keys, in the contact's place. */
        private void keys(Canvas c) {
            removeCallbacks(pulse);
            for (int i = 0; i < 12; i++) {
                float x = 104 + (i % 3) * 200, y = 124 + (i / 3) * 118;
                RectF r = new RectF(x, y, x + 186, y + 104);
                box(c, r, pressed == B_KEY0 + i ? Palette.alpha(Palette.ACCENT, 0x80) : Popup.softFill(), 22);
                boolean l = LETTERS[i].length() > 0;
                text(c, KEYS.substring(i, i + 1), r.centerX(), y + (l ? 42 : 52), 180, 52, false, Palette.TEXT, Paint.Align.CENTER);
                if (l) text(c, LETTERS[i], r.centerX(), y + 82, 180, 20, false, Palette.SUBTEXT, Paint.Align.CENTER);
                hit.put(B_KEY0 + i, r);
            }
        }

        /** {@code fill} 0: a neutral button in the theme's own colours. */
        private void button(Canvas c, int id, RectF r, int fill, String icon, String label) {
            boolean on = id == B_KEYPAD && keypad;
            int ink = fill != 0 ? 0xFFFFFFFF : Palette.TEXT, base = fill != 0 ? fill : Popup.softFill();
            box(c, r, fill != 0 ? pressed == id ? shade(fill, 0.75f) : base : pressed == id || on ? Palette.alpha(Palette.ACCENT, 0x80) : base, 30);
            label = dev.ccnc.common.Lang.part(label);
            float size = 42;
            face(size, true, ink);
            Bitmap ic = art(icon + "_n.png");
            float w = t.measureText(label), room = r.width() - (ic == null ? 30 : 90);
            if (w > room) { size *= room / w; w = room; }   // a longer translation
            float x = r.centerX() - (w + (ic == null ? 0 : 60)) / 2f;
            if (ic != null) {
                p.setColor(0xFF000000);
                p.setColorFilter(new PorterDuffColorFilter(ink, PorterDuff.Mode.SRC_IN));
                c.drawBitmap(ic, null, new RectF(x, r.centerY() - 22, x + 44, r.centerY() + 22), p);
                p.setColorFilter(null);
                x += 60;
            }
            text(c, label, x, r.centerY(), r.width(), size, true, ink, Paint.Align.LEFT);
            if (done && (id == B_ACCEPT || id == B_DECLINE || id == B_END)) return;       // one tap is enough
            hit.put(id, r);
        }

        private void box(Canvas c, RectF r, int color, float radius) {
            p.setColor(color);
            c.drawRoundRect(r, radius, radius, p);
            p.setColor(0xFF000000);
        }

        private void face(float size, boolean semi, int color) {
            t.setTypeface(Fonts.get(ctx, semi ? Fonts.SEMIBOLD : Fonts.REGULAR));
            t.setTextSize(size);
            t.setColor(color);
        }

        private void text(Canvas c, String v, float x, float cy, float max, float size, boolean semi, int color, Paint.Align al) {
            if (v == null || v.length() == 0) return;
            face(size, semi, color);
            t.setTextAlign(al);
            Paint.FontMetrics m = t.getFontMetrics();
            c.drawText(TextUtils.ellipsize(v, t, max, TextUtils.TruncateAt.END).toString(), x, cy - (m.ascent + m.descent) / 2f, t);
            t.setTextAlign(Paint.Align.LEFT);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getAction();
            if (a == MotionEvent.ACTION_CANCEL) { pressed = B_NONE; invalidate(); return true; }
            float x = (e.getX() - ox) / k, y = (e.getY() - oy) / k;   // the inverse of draw0's translate + scale
            int id = B_NONE;
            for (Map.Entry<Integer, RectF> h : hit.entrySet()) if (h.getValue().contains(x, y)) id = h.getKey();
            if (a == MotionEvent.ACTION_DOWN) { pressed = SystemClock.uptimeMillis() - changedAt < SETTLE_MS ? B_NONE : id; invalidate(); }
            else if (a == MotionEvent.ACTION_UP) {
                int was = pressed;
                pressed = B_NONE;
                if (id != B_NONE && id == was) tap(id);
                invalidate();
            }
            return true;
        }

        private void tap(int id) {
            Chrome.beep(ctx);
            if (id == B_ACCEPT) { done = true; send("answer", CallLogic.CMD_ANSWER, null); }
            else if (id == B_DECLINE || id == B_END) { done = true; send("hangup", CallLogic.CMD_END, null); }   // as the stock Reject / End
            else if (id == B_AUDIO) send(s.onCar ? "disconnectAudio" : "connectAudio", CallLogic.CMD_NONE, null);
            else if (id == B_KEYPAD) keypad = !keypad;
            else if (id == B_CLOSE) handOver("closed by the driver");
            else if (id >= B_KEY0) {
                char k = KEYS.charAt(id - B_KEY0);
                typed = (typed + k).substring(Math.max(0, typed.length() + 1 - 14));
                send("sendDTMFcode", CallLogic.CMD_NONE, k);
            }
        }
    }

    private final Map<String, Bitmap> arts = new HashMap<String, Bitmap>();

    /** ccNC artwork from assets/call (copied in by ccnc-home/build-callart.sh); null when the build doesn't have it. */
    private Bitmap art(String name) {
        if (arts.containsKey(name)) return arts.get(name);
        Bitmap b = null;
        try {
            InputStream in = ctx.getAssets().open("call/" + name);
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                b = BitmapFactory.decodeStream(in, null, o);
            } finally { in.close(); }
        } catch (Throwable ignored) { }
        arts.put(name, b);
        return b;
    }
}
