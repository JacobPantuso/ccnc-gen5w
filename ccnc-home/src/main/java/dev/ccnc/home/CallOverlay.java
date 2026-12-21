package dev.ccnc.home;

import android.app.ActivityManager;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.ComponentName;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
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

import dev.ccnc.common.Art;
import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;
import dev.ccnc.common.SystemChanges;
import dev.ccnc.common.Themes;

/**
 * ccNC's incoming-call and in-call screens for Bluetooth calls, drawn over the stock ones (no system patch). The stock
 * screens keep running underneath, so taking this window away always leaves a working call screen; {@link CallLogic}
 * decides when that happens. Lives in ccNC Home's VolumeOsdService, the one ccNC process that always runs.
 *
 * Calls: com.broadcom.bt.hfdevice.BluetoothHfDevice (by reflection, as ccNC Phone dials): onMobisBTCallInfo tells
 * every registered app the call list; answer / hangup / sendDTMFcode / connectAudio / disconnectAudio need only the
 * BLUETOOTH permission. No Mute: the stock app keeps its own mute flag, and a mute it doesn't know of could outlive the call.
 *
 * Window: TYPE_SYSTEM_ALERT. On this car's PhoneWindowManager that is layer 17, the same as the stock incoming popup
 * (2008), so the later window is on top: ccNC's is added after it and once more a second later. The rear camera (20)
 * is above both; activities (2) are below.
 *
 * Threads: calls and checks on "ccncCall", drawing on the main thread. Each watches the other while the window is up.
 *
 * Layout from ccNC's phonehmi QML (PHONE_IncomingCommon, PHONE_Call_Form, the caller panel, DtmfButton, CallButton, EndButton).
 */
final class CallOverlay {
    static final String TAG = "ccncCall";
    private static final String HF = "com.broadcom.bt.hfdevice.BluetoothHfDevice";
    private static final String HF_EVENTS = "com.broadcom.bt.hfdevice.IBluetoothHfDeviceEventHandler";
    private static final String STOCK_PKG = "com.hkmc.bluetooth", STOCK_INCALL = "com.android.phone.InCallScreen";
    private static final int MODE_DIPO = 0x73, MODE_GPM = 0x74;
    /** BluetoothHfDevice.GET_BT_STATUS_CALL: 0 = BTCALL_IDLE. */
    private static final int STATUS_CALL = 0x0a, STATUS_ERROR = 0x64, AUDIO_CONNECTED = 2;
    private static final int TICK_MS = 300, STALE_MS = 2500, MAIN_STUCK_MS = 5000, RAISE_MS = 1000, NAME_MS = 1500;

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
    private long lookupAt;
    private int lastMode = -1;

    /** What the window draws; handed over whole, never changed after. */
    static final class Shown {
        int mode;
        String name = "", number = "", device = "";
        long activeSince;
        boolean audioKnown, onCar;
    }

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
                if (c.status != CallLogic.ST_ACTIVE) activeSince = 0;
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
            catch (Throwable t) { Log.w(TAG, "check failed, stock call screen", t); logic.handOver("check failed"); s.mode = CallLogic.NONE; }
            workBeat = SystemClock.elapsedRealtime();
            final Shown f = s;
            main.post(new Runnable() { @Override public void run() { apply(f); } });
            // The main thread hangs with the window up: nothing else can take it away. Home restarts by itself.
            if (up && workBeat - mainBeat > MAIN_STUCK_MS) {
                Log.e(TAG, "main thread stuck with the call screen up: restarting ccNC Home");
                android.os.Process.killProcess(android.os.Process.myPid());
            }
            if (call != null || up) work.postDelayed(this, TICK_MS);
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
            logic.update(null, null, now);
            who = null; lookedUp = null; lastMode = -1;
            return s;
        }
        CallLogic.Env e = new CallLogic.Env();
        BluetoothDevice dev = null;
        if (logic.stock == null) {                                                // once stock has the call, nothing to read
            e.enabled = SystemChanges.callScreenOn(ctx);
            if (p != null) {
                List<?> l = (List<?>) get(p, "getConnectedDevices");
                if (l != null && !l.isEmpty()) { e.handsFree = true; dev = (BluetoothDevice) l.get(0); }
            }
            readCar(e);
        }
        s.mode = logic.update(call, e, now);
        if (logic.stock != null) {
            if (lastMode != -2) Log.i(TAG, "stock call screen: " + logic.stock);
            lastMode = -2;
            return s;
        }
        lookUp(call.number, now);
        String[] w = who;
        if (w == null && now - lookupAt < NAME_MS) { s.mode = CallLogic.NONE; return s; }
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
        if (s.mode != lastMode) { Log.i(TAG, "show " + s.mode); lastMode = s.mode; }
        return s;
    }

    /** CarPlay / Android Auto, the rear camera and the activity in front. Whatever can't be read stays "unknown". */
    private void readCar(CallLogic.Env e) {
        try {
            if (modes == null) modes = Class.forName("com.hkmc.mode.ModeManager").getConstructor(Context.class).newInstance(ctx);
            int[] l = (int[]) modes.getClass().getMethod("getAvailableMediaModes").invoke(modes);
            if (l != null) {
                e.projectionKnown = true;
                for (int m : l) if (m == MODE_DIPO || m == MODE_GPM) e.projection = true;   // connected, wired or wireless
            }
            e.camera = (Boolean) get(modes, "isRearViewOn");
            e.cameraKnown = true;
        } catch (Throwable t) { modes = null; Log.w(TAG, "mode manager", t); }
        // The check the stock phone app makes itself.
        try {
            if (dipo == null) dipo = ctx.getSystemService("dipo");
            if (dipo == null) e.projectionKnown = false;             // can't rule CarPlay out: the stock screens show
            else if ((Boolean) get(dipo, "isDiPOActivated")) e.projection = true;
        } catch (Throwable t) { e.projectionKnown = false; Log.w(TAG, "CarPlay state", t); }
        List<ActivityManager.RunningTaskInfo> r =
                ((ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(1);
        ComponentName top = r == null || r.isEmpty() ? null : r.get(0).topActivity;
        if (top == null) { e.projectionKnown = false; return; }
        String pk = top.getPackageName();
        if (Projection.CARPLAY_PKG.equals(pk) || Projection.ANDROID_AUTO_PKG.equals(pk)) e.projection = true;
        e.stockInCallFront = STOCK_PKG.equals(pk) && STOCK_INCALL.equals(top.getClassName());
    }

    /**
     * Name from the car's own phonebook (the columns ccNC Phone reads), on its own thread. The provider answers null in
     * privacy mode (and while its database is closed): then neither name nor number is shown.
     */
    private void lookUp(final String number, long now) {
        if (number.equals(lookedUp)) return;
        lookedUp = number; lookupAt = now; who = null;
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
        if (view != null) view.invalidate();     // the timer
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
        main.removeCallbacks(raise); main.postDelayed(raise, RAISE_MS);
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
            if (n.mode != s.mode) { keypad = false; done = false; pressed = B_NONE; typed = ""; }
            s = n;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            try { draw0(c); }
            catch (Throwable e) {
                Log.w(TAG, "draw", e);
                main.post(new Runnable() { @Override public void run() { handOver("drawing"); } });
            }
        }

        private void draw0(Canvas c) {
            c.save();
            k = Math.min(getWidth() / 1920f, getHeight() / 720f);
            if (k <= 0) k = 1f;
            ox = (getWidth() - 1920f * k) / 2f;
            oy = (getHeight() - 720f * k) / 2f;
            c.translate(ox, oy);
            c.scale(k, k);
            hit.clear();
            if (s.mode == CallLogic.INCOMING) incoming(c); else inCall(c);
            c.restore();
        }

        private String title() {
            if (s.name.length() > 0) return s.name;
            if (s.number.length() > 0) return s.number;
            return s.mode == CallLogic.INCOMING ? "Incoming Call" : "Bluetooth Call";
        }

        /** PHONE_IncomingCommon: 896 wide pop_bg, 210 high caller row, 412 x 74 button cells (5 px margins), 28 below. */
        private void incoming(Canvas c) {
            int w = 896, h = 210 + 24 + 74 + 28, x = (1920 - w) / 2, y = (720 - h) / 2;
            Bitmap bg = Palette.LIGHT ? null : art("pop_bg.9.png");
            if (bg != null) VolumeOsdService.OsdView.nine(c, bg, new Rect(x, y, x + w, y + h), p);
            else box(c, new RectF(x, y, x + w, y + h), Popup.panelColor(), 24);
            pic(c, "bt_ic_thumbnail_bg_120.png", x + 46, y + 45, 120, false);
            pic(c, "bt_ic_thumbnail_default_120.png", x + 46, y + 45, 120, false);
            boolean two = s.name.length() > 0 && s.number.length() > 0;
            int tx = x + 46 + 120 + 48, cy = two ? y + 41 + 32 : y + 41 + 66;
            pic(c, "bt_ic_call_incoming_n.png", tx, cy - 20, 40, true);
            text(c, title(), tx + 60, cy, 576, 46, true, Palette.TEXT, Paint.Align.LEFT);
            if (two) text(c, s.number, tx, y + 41 + 72 + 30, 636, 26, false, Palette.SUBTEXT, Paint.Align.LEFT);
            p.setColor(Palette.DIVIDER);
            c.drawRect(x + 30, y + 209, x + 866, y + 210, p);
            int by = y + 210 + 24 + 5;
            button(c, B_ACCEPT, new RectF(x + 28 + 5, by, x + 28 + 407, by + 64), "bt_btn_bg_accept", 0xFF1F9D55, "bt_ic_call_connecting", "Accept", 32);
            button(c, B_DECLINE, new RectF(x + 440 + 5, by, x + 440 + 407, by + 64), "bt_btn_bg_reject", 0xFFC5303A, "bt_ic_call_end", "Decline", 32);
            close(c);
        }

        /** PHONE_Call_Form: buttons column at x=76, caller panel 896 x 508 at (512, 122), phone name on the right. */
        private void inCall(Canvas c) {
            boolean active = s.mode == CallLogic.ACTIVE;
            text(c, "Phone", 60, 60, 600, 36, true, Palette.TEXT, Paint.Align.LEFT);
            RectF k = new RectF(76, 122 + 16 + 168 * 2, 76 + 360, 122 + 16 + 168 * 2 + 140);
            if (active) {
                plate(c, k, "bt_btn_bg_3tab", pressed == B_KEYPAD || keypad, Popup.softFill());
                pic(c, "bt_ic_tab_dial_3tab_n.png", (int) k.centerX() - 40, (int) k.centerY() - 40, 80, true);
                if (art("bt_ic_tab_dial_3tab_n.png") == null) text(c, "Keypad", k.centerX(), k.centerY(), 300, 32, false, Palette.TEXT, Paint.Align.CENTER);
                hit.put(B_KEYPAD, k);
            }
            int x = 512, y = 122;
            if (active && keypad) keys(c);
            else {
                pic(c, "bt_ic_thumbnail_bg_220.png", x + 97, y + 73, 220, false);
                pic(c, "bt_ic_thumbnail_default_220.png", x + 97, y + 73, 220, false);
                int tx = x + 97 + 220 + 30;
                pic(c, active ? "bt_ic_call_connecting_n.png" : "bt_ic_call_calling_n.png", tx, y + 99, 40, true);
                String st = !active ? "Calling" : s.activeSince > 0 ? CallLogic.clock(SystemClock.elapsedRealtime() - s.activeSince) : "";
                text(c, st, tx + 46, y + 119, 400, 32, false, Palette.TEXT, Paint.Align.LEFT);
                text(c, title(), tx, y + 139 + 49, 471, 64, true, Palette.TEXT, Paint.Align.LEFT);
                if (s.name.length() > 0) text(c, s.number, tx, y + 139 + 98 + 24, 471, 32, false, Palette.SUBTEXT, Paint.Align.LEFT);
            }
            float by = active && keypad ? y + 420 : y + 345;
            boolean sw = active && s.audioKnown;
            if (sw) button(c, B_AUDIO, new RectF(x, by, x + 438, by + 84), "bt_btn_bg_call", Popup.softFill(),
                    s.onCar ? "bt_ic_useprivate" : "bt_ic_handsfree", s.onCar ? "Use Phone" : "Use Hands-Free", 40);
            button(c, B_END, sw ? new RectF(x + 458, by, x + 896, by + 84) : new RectF(x + 229, by, x + 667, by + 84),
                    "bt_btn_bg_end", 0xFFC5303A, "bt_ic_end", "End", 40);
            text(c, s.device, 1448 + 226, 409, 392, 40, false, Palette.TEXT, Paint.Align.CENTER);
            close(c);
        }

        /** Top right: gives the call to the stock screens. */
        private void close(Canvas c) {
            RectF cl = new RectF(1780, 20, 1880, 100);
            text(c, "✕", cl.centerX(), cl.centerY(), 80, 40, false, Palette.TEXT, Paint.Align.CENTER);
            hit.put(B_CLOSE, cl);
        }

        /** ccNC Phone's dial keys (190 x 96 every 194 x 101); what was typed above the buttons' column. */
        private void keys(Canvas c) {
            for (int i = 0; i < 12; i++) {
                float x = 512 + 159 + (i % 3) * 194, y = 126 + (i / 3) * 101;
                RectF r = new RectF(x, y, x + 190, y + 96);
                box(c, r, pressed == B_KEY0 + i ? Palette.alpha(Palette.ACCENT, 0x80) : Popup.softFill(), 14);
                boolean l = LETTERS[i].length() > 0;
                text(c, KEYS.substring(i, i + 1), r.centerX(), y + (l ? 38 : 48), 180, 52, false, Palette.TEXT, Paint.Align.CENTER);
                if (l) text(c, LETTERS[i], r.centerX(), y + 77, 180, 20, false, Palette.SUBTEXT, Paint.Align.CENTER);
                hit.put(B_KEY0 + i, r);
            }
            text(c, typed, 76 + 180, 200, 360, 40, false, Palette.TEXT, Paint.Align.CENTER);
        }

        private void button(Canvas c, int id, RectF r, String bg, int plain, String icon, String label, int size) {
            boolean art = plate(c, r, bg, pressed == id, plain);
            int ink = art && !Palette.LIGHT || id != B_AUDIO ? 0xFFFFFFFF : Palette.TEXT;
            face(size, false, ink);
            float w = t.measureText(label);
            Bitmap ic = art(icon + "_n.png");
            float x = r.centerX() - (w + (ic == null ? 0 : 58)) / 2f;
            if (ic != null) {
                if (ink != 0xFFFFFFFF) ic = Art.ink(ic);
                c.drawBitmap(ic, null, new RectF(x, r.centerY() - 20, x + 40, r.centerY() + 20), p);
                x += 58;
            }
            text(c, label, x, r.centerY(), r.width(), size, false, ink, Paint.Align.LEFT);
            if (done && (id == B_ACCEPT || id == B_DECLINE || id == B_END)) return;       // one tap is enough
            hit.put(id, r);
        }

        /** ccNC's button art; a plain rounded box when it isn't in the build, and for neutral buttons on light themes. */
        private boolean plate(Canvas c, RectF r, String bg, boolean down, int plain) {
            boolean neutral = bg.equals("bt_btn_bg_3tab") || bg.equals("bt_btn_bg_call");
            Bitmap b = neutral && Palette.LIGHT ? null : art(bg + (down ? "_p" : "_n") + ".9.png");
            if (b == null) { box(c, r, down ? Palette.alpha(Palette.ACCENT, 0x80) : plain, 16); return false; }
            Rect d = new Rect();
            r.round(d);
            p.setColor(0xFF000000);
            VolumeOsdService.OsdView.nine(c, b, d, p);
            return true;
        }

        private void box(Canvas c, RectF r, int color, float radius) {
            p.setColor(color);
            c.drawRoundRect(r, radius, radius, p);
            p.setColor(0xFF000000);
        }

        private void pic(Canvas c, String name, int x, int y, int size, boolean ink) {
            Bitmap b = art(name);
            if (b == null) return;
            p.setColor(0xFF000000);
            c.drawBitmap(ink ? Art.ink(b) : b, null, new Rect(x, y, x + size, y + size), p);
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
            if (a == MotionEvent.ACTION_DOWN) { pressed = id; invalidate(); }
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
