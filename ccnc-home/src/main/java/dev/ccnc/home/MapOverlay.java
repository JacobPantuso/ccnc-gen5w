package dev.ccnc.home;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.List;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;
import dev.ccnc.common.SystemChanges;
import dev.ccnc.common.Themes;

/**
 * ccNC's bottom bar over the stock navigation's full map (com.mnsoft.navi), in place of the Gen5W Menu / search /
 * address bar: Menu opens ccNC Navigation, the rest its pages. The map above it stays the engine's, touches included.
 * Nothing in the stock app is changed; without this window its own bar is there.
 *
 * {@link MapLogic} decides when: the plain map only. The state comes from the engine's InterfaceService (read-only calls)
 * and its broadcasts. A touch on the map (it can be scrolled then, and the engine puts its own buttons in that bar)
 * takes the bar away until the map was left. 1920 x 720 only: the bar's place is measured there.
 */
final class MapOverlay {
    private static final String TAG = "ccncMap", TOKEN = "com.mnsoft.navi.IInterfaceService", NAVI = "com.mnsoft.navi";
    private static final String GUIDE = "com.mnsoft.navi.action.Route_Guide_Status", GUIDE_STATE = "ROUTE_GUIDE_STATE";
    private static final String SCREEN = "com.mnsoft.navi.action.Navi_Screen_Changed";
    private static final String SEARCH_START = "android.intent.action.VIT_START_ROUTESEARCH";
    private static final int GET_VIEW = 0x0d, GET_STATE = 0x17, ROUTE_STATE = 0x387;
    private static final int TOP = 632, HEIGHT = 720 - TOP;      // the stock bar starts at y 635
    private static final int IDLE_MS = 1000, TICK_MS = 250, STALE_MS = 2000;

    private static MapOverlay instance;

    /** Main thread, once per process. Never throws: without it the stock bar is simply what shows. */
    static void install(Context c) {
        if (instance != null) return;
        try { instance = new MapOverlay(c.getApplicationContext()); instance.start(); }
        catch (Throwable t) { Log.w(TAG, "map bar off", t); }
    }

    private final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler work;
    private final MapLogic logic = new MapLogic();     // worker thread only
    private volatile IBinder navi;
    private volatile boolean touched;
    private volatile long beat;
    private boolean bound, shown;                      // worker thread only
    private Bar bar;                                   // main thread only

    private MapOverlay(Context c) {
        ctx = c;
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        HandlerThread t = new HandlerThread("ccncMap");
        t.start();
        work = new Handler(t.getLooper());
    }

    private void start() {
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        if (m.widthPixels != 1920 || m.heightPixels != 720) { Log.i(TAG, "screen is " + m.widthPixels + " x " + m.heightPixels + ": map bar off"); return; }
        IntentFilter f = new IntentFilter(SEARCH_START);
        f.addAction(GUIDE);
        f.addAction(SCREEN);
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (isInitialStickyBroadcast()) return;
                if (SEARCH_START.equals(i.getAction())) logic.searchStarted();
                else if (GUIDE.equals(i.getAction())) logic.guide(i.getIntExtra(GUIDE_STATE, -1));
                work.removeCallbacks(tick);
                tick.run();
            }
        }, f, null, work);
        work.post(tick);
    }

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) { navi = b; }
        @Override public void onServiceDisconnected(ComponentName n) { navi = null; }
    };

    private final Runnable tick = new Runnable() { @Override public void run() {
        boolean front = false, show = false;
        try {
            front = inFront();
            if (!front) touched = false;
            boolean on = SystemChanges.mapBarOn(ctx);
            if (on && front && !bound) bound = ctx.bindService(new Intent().setClassName(NAVI, NAVI + ".InterfaceService"), conn, 0);
            Integer sticky = guide();
            show = logic.show(on, front, front && on && camera(), front ? ask(GET_VIEW) : null, screen(), ask(GET_STATE, ROUTE_STATE, 0), sticky, SystemClock.elapsedRealtime()) && !touched;
        } catch (Throwable t) { Log.w(TAG, "check", t); show = false; }
        beat = SystemClock.elapsedRealtime();
        if (show != shown) { shown = show; Log.i(TAG, show ? "bar shown" : "bar hidden"); }
        final boolean s = show;
        main.post(new Runnable() { @Override public void run() { if (s) up(); else down(); } });
        work.removeCallbacks(this);
        work.postDelayed(this, front ? TICK_MS : IDLE_MS);
    } };

    private boolean inFront() {
        List<ActivityManager.RunningTaskInfo> r =
                ((ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(1);
        ComponentName t = r == null || r.isEmpty() ? null : r.get(0).topActivity;
        return t != null && NAVI.equals(t.getPackageName()) && (NAVI + ".NaviApp").equals(t.getClassName());
    }

    private Object modes;   // worker thread only

    /** The rear camera is on; also true when that can't be read (the stock bar shows then). */
    private boolean camera() {
        try {
            if (modes == null) modes = Class.forName("com.hkmc.mode.ModeManager").getConstructor(Context.class).newInstance(ctx);
            return (Boolean) modes.getClass().getMethod("isRearViewOn").invoke(modes);
        } catch (Throwable t) { modes = null; return true; }
    }

    private Integer screen() {
        Intent i = ctx.registerReceiver(null, new IntentFilter(SCREEN));
        return i == null || !i.hasExtra("screen") ? null : (Integer) i.getIntExtra("screen", -1);
    }

    private Integer guide() {
        Intent i = ctx.registerReceiver(null, new IntentFilter(GUIDE));
        return i == null || !i.hasExtra(GUIDE_STATE) ? null : (Integer) i.getIntExtra(GUIDE_STATE, -1);
    }

    /** A read-only int call of the engine's service; null when it can't be read. */
    private Integer ask(int code, int... args) {
        IBinder b = navi;
        if (b == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(TOKEN);
            for (int a : args) d.writeInt(a);
            if (!b.transact(code, d, r, 0)) return null;
            r.readException();
            return r.readInt();
        } catch (Throwable t) { return null; }
        finally { d.recycle(); r.recycle(); }
    }

    // ---- main thread ----

    private final Runnable watch = new Runnable() { @Override public void run() {
        if (bar == null) return;
        if (SystemClock.elapsedRealtime() - beat > STALE_MS) { Log.w(TAG, "checks stopped"); down(); return; }
        main.postDelayed(this, 500);
    } };

    private void up() {
        if (bar != null) return;
        try {
            Themes.apply(ctx);
            Bar b = new Bar(ctx);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(1920, HEIGHT,
                    android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                            | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.y = TOP;
            lp.windowAnimations = R.style.OsdNoAnim;
            wm.addView(b, lp);
            bar = b;
            main.postDelayed(watch, 500);
        } catch (Throwable t) { Log.w(TAG, "bar", t); }
    }

    private void down() {
        Bar b = bar;
        bar = null;
        main.removeCallbacks(watch);
        if (b != null) try { wm.removeViewImmediate(b); } catch (Throwable t) { Log.w(TAG, "remove: " + t); }
    }

    /** ccNC Navigation, on one of its pages. */
    private void open(String page) {
        try {
            ctx.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName("dev.ccnc.navi", "dev.ccnc.navi.MainActivity"))
                    .putExtra("page", page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) { Log.w(TAG, "ccNC Navigation", t); touched = true; down(); }   // the stock bar does it
    }

    private static final String[] LABELS = {"Menu", "Search", "Home", "Work", "Saved Places", "Charging Station"};
    private static final String[] PAGES = {"menu", "search", "home", "work", "saved", "charger"};

    private final class Bar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int down = -1;
        Bar(Context c) { super(c); }

        private RectF cell(int i) { float w = 1912f / LABELS.length; return new RectF(8 + i * w, 6, i * w + w, HEIGHT - 6); }

        @Override protected void onDraw(Canvas c) {
            c.drawColor(Popup.panelColor() | 0xFF000000);
            for (int i = 0; i < LABELS.length; i++) {
                RectF r = cell(i);
                p.setColor(i == down ? Palette.alpha(Palette.ACCENT, 0x80) : Popup.softFill());
                c.drawRoundRect(r, 18, 18, p);
                p.setColor(Palette.TEXT);
                p.setTypeface(Fonts.get(ctx, Fonts.SEMIBOLD));
                p.setTextSize(30);
                p.setTextAlign(Paint.Align.CENTER);
                Paint.FontMetrics m = p.getFontMetrics();
                c.drawText(LABELS[i], r.centerX(), r.centerY() - (m.ascent + m.descent) / 2f, p);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_OUTSIDE) { touched = true; MapOverlay.this.down(); return false; }
            int at = -1;
            for (int i = 0; i < LABELS.length; i++) if (cell(i).contains(e.getX(), e.getY())) at = i;
            if (a == MotionEvent.ACTION_DOWN) down = at;
            else if (a == MotionEvent.ACTION_UP) {
                int was = down;
                down = -1;
                if (at >= 0 && at == was) { Chrome.beep(ctx); open(PAGES[at]); }
            } else if (a == MotionEvent.ACTION_CANCEL) down = -1;
            invalidate();
            return true;
        }
    }
}
