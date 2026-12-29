package dev.ccnc.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Profiles;
import dev.ccnc.common.QuickCar;
import dev.ccnc.common.WeatherFeed;

/**
 * ccNC's Quick Control: swipe down from the top edge of the screen, over any app (CarPlay and Android Auto
 * included), and a panel slides down with widgets, in pages (swipe left / right). Long-press a widget, or tap
 * the pencil, to edit: "-" removes a widget, dragging moves it (held at the panel's left or right edge, the page
 * flips, past the last page a new one starts), "Add Widgets" lists the ones not in use, Done saves. The layout is
 * per profile (HomePrefs). Widgets fill the three columns top to bottom in order: small ones take one row, tall
 * ones two, four rows a column, so the first page is ccNC's own Quick Control (without its Split Screen).
 *
 * Two system-alert windows owned by ccNC Home (which always runs): a thin strip along the top edge that only
 * looks for the downward swipe, and the panel while it's open. Both sit under the rear camera.
 *
 * Other apps' widgets (dev.ccnc.common.Extensions, contents in ExtWidgets) go by their key, "ext/package/id".
 */
final class QuickControl {
    static final String TAG = "ccncQuick";
    private static QuickControl sInstance;

    /** Previous (0), play / pause (1) or next (2) on the source whose feed is {@code action}. Off the UI thread. */
    static void mediaKey(Context ctx, String action, int which) {
        if (which == 1 && action.contains("dipoaudio") && dev.ccnc.common.CarMedia.carPlayPlayPause(ctx)) return;
        if (which != 1) { if (dev.ccnc.common.CarMedia.seek(ctx, which == 2)) return; }
        else if (dev.ccnc.common.CarMedia.currentMode(ctx) == dev.ccnc.common.CarMedia.MODE_BLUETOOTH && dev.ccnc.common.CarMedia.btPlayPause(ctx)) return;
        android.media.AudioManager am = (android.media.AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        int code = which == 0 ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : which == 2 ? KeyEvent.KEYCODE_MEDIA_NEXT : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    /** Adds the top-edge swipe strip (main thread, once per process). */
    static void install(Context c) {
        if (sInstance != null) return;
        sInstance = new QuickControl(c.getApplicationContext());
        sInstance.addPanelWindow();
        sInstance.addStrip();
        QuickBattery.check(sInstance.ctx);   // whether "Add Widgets" lists Battery Conditioning (EVs that can start it)
    }

    /** "Add Widgets" lists it: Battery Conditioning only on a car whose Setup has its tab and can start it. */
    private boolean offered(String w) { return !W_BATTERY.equals(w) || QuickBattery.offered(ctx); }

    private static boolean ext(String w) { return w != null && w.startsWith("ext/"); }

    /** Every widget "Add Widgets" can list: ccNC's own, then other apps'. */
    private List<String> all = Arrays.asList(ALL);

    private void loadAll() {
        List<String> l = new ArrayList<String>(Arrays.asList(ALL));
        for (dev.ccnc.common.Extensions.Item x : dev.ccnc.common.Extensions.items(ctx, dev.ccnc.common.Extensions.T_WIDGET)) if (x.quick) l.add(x.key());
        all = l;
    }

    /** Whether a saved widget still exists: another app's stays while that app is installed, answering or not. */
    private boolean known(String w) {
        return Arrays.asList(ALL).contains(w) || dev.ccnc.common.Extensions.is(w) && dev.ccnc.common.Extensions.installed(ctx, w);
    }

    // ---- widgets ----

    static final String W_DISPLAY = "display_off", W_ILLUM = "illumination", W_GUIDE = "navi_guidance",
            W_BEEPS = "navi_beeps", W_MEMO = "voice_memo", W_QUIET = "quiet_mode", W_MEDIA = "media",
            W_PROFILES = "profiles", W_DAYNIGHT = "day_night", W_WEATHER = "weather", W_CLIMATE = "climate",
            W_AMBIENT = "ambient_light", W_BATTERY = "battery_conditioning";
    /** Every widget, in the order "Add Widgets" lists them. */
    static final String[] ALL = {W_DISPLAY, W_ILLUM, W_GUIDE, W_BEEPS, W_MEMO, W_QUIET, W_MEDIA, W_PROFILES, W_DAYNIGHT, W_WEATHER, W_CLIMATE, W_AMBIENT, W_BATTERY};

    static int defaultRows(String w) {
        return W_DISPLAY.equals(w) || W_QUIET.equals(w) || W_DAYNIGHT.equals(w) || W_WEATHER.equals(w) || W_CLIMATE.equals(w) ? 1 : 2;
    }

    /** Heights picked in edit mode (rows: 1 Small, 2 Medium, 4 Large), saved with the pages as "id:rows". */
    private static final java.util.Map<String, Integer> size = new java.util.HashMap<String, Integer>();

    /** The heights a widget can take; one entry = not resizable. */
    static int[] sizes(String w) {
        if (ext(w)) return new int[]{1, 2};
        if (W_MEDIA.equals(w) || W_WEATHER.equals(w) || W_CLIMATE.equals(w) || W_AMBIENT.equals(w)) return new int[]{1, 2, 4};
        return new int[]{defaultRows(w)};
    }

    static int rows(String w) {
        Integer r = size.get(w);
        if (r != null) for (int v : sizes(w)) if (v == r) return v;
        return defaultRows(w);
    }

    static String title(String w) {
        if (W_DISPLAY.equals(w)) return "Display Off";
        if (W_ILLUM.equals(w)) return "Illumination";
        if (W_GUIDE.equals(w)) return "Navigation Guidance";
        if (W_BEEPS.equals(w)) return "Navigation Beeps/Sounds";
        if (W_MEMO.equals(w)) return "Voice Memo";
        if (W_QUIET.equals(w)) return "Quiet Mode";
        if (W_MEDIA.equals(w)) return "Now Playing";
        if (W_PROFILES.equals(w)) return "Profiles";
        if (W_DAYNIGHT.equals(w)) return "Day/Night";
        if (W_WEATHER.equals(w)) return "Weather";
        if (W_CLIMATE.equals(w)) return "Climate";
        if (W_AMBIENT.equals(w)) return "Ambient Light";
        if (W_BATTERY.equals(w)) return "Battery Conditioning";
        if (ext(w)) return sInstance == null ? "" : ExtWidgets.title(sInstance.ctx, w);
        return w;
    }

    static final int COLS = 3, ROWS = 4, MAX_PAGES = 4;
    private static final String DEFAULT = W_DISPLAY + "," + W_ILLUM + "," + W_GUIDE + "," + W_BEEPS + "," + W_MEMO + "," + W_QUIET
            + "|" + W_MEDIA + "," + W_PROFILES + "," + W_DAYNIGHT + "," + W_WEATHER + "," + W_CLIMATE;

    private List<List<String>> pages = new ArrayList<List<String>>();
    /** Saved widgets of apps that aren't installed now: saved again where they were, for when the app is back. */
    private final List<QuickPages.Gone> gone = new ArrayList<QuickPages.Gone>();

    private void loadPages() {
        pages = new ArrayList<List<String>>();
        size.clear();
        gone.clear();
        loadAll();
        int from = 0;
        String s = HomePrefs.get(ctx).getString("quick_pages", DEFAULT);
        for (String p : s.split("\\|")) {
            List<String> l = new ArrayList<String>();
            List<QuickPages.Gone> away = new ArrayList<QuickPages.Gone>();
            for (String item : p.split(",")) {
                String[] kv = item.split(":");
                String w = kv[0];
                if (!known(w) || used(w)) {
                    if (!known(w) && dev.ccnc.common.Extensions.is(w)) away.add(new QuickPages.Gone(from, pages.size(), l.size() + away.size(), item));
                    continue;
                }
                if (kv.length > 1) try { size.put(w, Integer.parseInt(kv[1])); } catch (NumberFormatException ignored) {}
                l.add(w);
            }
            for (QuickPages.Gone g : away) g.alone = l.isEmpty();
            gone.addAll(away);
            if (!l.isEmpty()) pages.add(l);
            from++;
        }
        if (pages.isEmpty()) pages.add(new ArrayList<String>(Arrays.asList(W_DISPLAY, W_ILLUM)));
        // An app that came back may find its place taken: what no longer fits moves on, or goes back to Add Widgets.
        for (int i = 0; i < pages.size(); i++) reflow(i);
        for (List<String> p : pages) for (int i = p.size() - 1; i >= 0 && !fits(p); i--) if (ext(p.get(i))) p.remove(i);
    }

    private boolean used(String w) { for (List<String> p : pages) if (p.contains(w)) return true; return false; }

    private void savePages() {
        List<List<String>> l = new ArrayList<List<String>>();
        for (List<String> p : pages) {
            List<String> items = new ArrayList<String>();
            for (String w : p) items.add(rows(w) != defaultRows(w) ? w + ":" + rows(w) : w);
            l.add(items);
        }
        List<QuickPages.Gone> away = new ArrayList<QuickPages.Gone>();
        for (QuickPages.Gone g : gone) if (!used(g.item.split(":")[0])) away.add(g);   // back, and added again meanwhile
        HomePrefs.get(ctx).edit().putString("quick_pages", QuickPages.save(l, away, MAX_PAGES)).apply();
    }

    /** Where each widget of a page goes: columns of ROWS rows. Null at i when it doesn't fit. */
    static int[][] layout(List<String> page) {
        // In order, each widget goes under the last one in the first column with room for it, so a tall widget that
        // moves on to the next column leaves no gap that a smaller one after it could have used.
        int[][] at = new int[page.size()][];
        int[] used = new int[COLS];
        for (int i = 0; i < page.size(); i++) {
            int r = rows(page.get(i));
            for (int col = 0; col < COLS; col++) {
                if (used[col] + r <= ROWS) { at[i] = new int[]{col, used[col]}; used[col] += r; break; }
            }
        }
        return at;
    }

    /** Widgets that no longer fit on page p move to the start of the next one (a new page if needed, up to MAX_PAGES). */
    private void reflow(int p) {
        while (p < pages.size() && !fits(pages.get(p))) {
            List<String> pg = pages.get(p);
            if (pg.size() <= 1) return;
            String over = pg.remove(pg.size() - 1);
            if (p + 1 >= pages.size()) {
                if (pages.size() >= MAX_PAGES) { pg.add(over); return; }
                pages.add(new ArrayList<String>());
            }
            pages.get(p + 1).add(0, over);
            p++;
        }
    }

    static boolean fits(List<String> page) {
        int[][] at = layout(page);
        for (int[] a : at) if (a == null) return false;
        return true;
    }

    // ---- windows ----

    private final Context ctx;
    private final WindowManager wm;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final float dp;
    private Panel panel;

    private QuickControl(Context ctx) {
        this.ctx = ctx;
        this.wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        this.dp = ctx.getResources().getDisplayMetrics().density;
    }

    private static int alertType() { return android.os.Build.VERSION.SDK_INT >= 26 ? 2038 : WindowManager.LayoutParams.TYPE_SYSTEM_ALERT; }

    private void addStrip() {
        View strip = new View(ctx) {
            private float y0;
            private boolean dragging;
            @Override public boolean onTouchEvent(MotionEvent e) {
                float dy = e.getRawY() - y0;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: y0 = e.getRawY(); dragging = false; return true;
                    case MotionEvent.ACTION_MOVE:
                        // The panel comes down under the finger from the first few millimetres, not after a threshold.
                        if (!dragging && dy > 8 * dp) dragging = beginDrag();
                        if (dragging) dragTo(dy);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragging) endDrag(dy);
                        dragging = false;
                        return true;
                    default: return true;
                }
            }
        };
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, Math.round(10 * dp), alertType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.setTitle("ccNC Quick Control strip");
        lp.windowAnimations = 0;
        try { wm.addView(strip, lp); Log.i(TAG, "top-edge swipe ready"); }
        catch (Throwable t) { Log.w(TAG, "strip not added", t); }
    }

    // The panel's window is made once, when Home starts, and kept hidden and untouchable: opening it is then only a
    // matter of showing it (adding a window and drawing every widget for the first time was most of the delay).
    private android.widget.FrameLayout box;
    private WindowManager.LayoutParams boxLp;
    private boolean showing;

    private void addPanelWindow() {
        panel = new Panel(ctx);
        // Only as tall as the panel (edit mode's "Add Widgets" row included), and no full-screen dim: a see-through
        // window over the whole screen made the car blend a full-screen layer over CarPlay on every frame of the
        // slide, which is what felt sluggish. A touch outside it still closes it (FLAG_WATCH_OUTSIDE_TOUCH).
        View dim = new View(ctx);
        dim.setVisibility(View.GONE);
        panel.dim = dim;
        box = new android.widget.FrameLayout(ctx);
        box.addView(panel, new android.widget.FrameLayout.LayoutParams(-1, -1));
        box.setVisibility(View.GONE);
        float kk = ctx.getResources().getDisplayMetrics().widthPixels / 1920f;
        boxLp = new WindowManager.LayoutParams(-1, Math.round((Panel.PH + 150 + 40) * kk), alertType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        // drawn by the GPU: a window added outside an activity is drawn by the CPU without this, and
                        // the car then redrew the whole panel on every frame of the slide (~20 fps)
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN, PixelFormat.TRANSLUCENT);
        boxLp.gravity = Gravity.TOP | Gravity.LEFT;
        boxLp.setTitle("ccNC Quick Control");
        boxLp.windowAnimations = 0;
        try { wm.addView(box, boxLp); } catch (Throwable t) { Log.w(TAG, "panel window not added", t); box = null; }
    }

    private void setTouchable(boolean on) {
        if (box == null) return;
        if (on) boxLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else boxLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        try { wm.updateViewLayout(box, boxLp); } catch (Throwable t) { Log.w(TAG, "panel window", t); }
    }

    /** Shows the (hidden) panel, fresh: false when it can't open now. */
    private boolean prepareOpen() {
        if (box == null || showing) return false;
        if (dev.ccnc.common.StartupChooser.running() || dev.ccnc.common.StartupScreen.pending()) return false;   // start-up screen first
        showing = true;
        dev.ccnc.common.Themes.apply(ctx);
        loadPages();
        panel.reset();
        setTouchable(true);
        box.setVisibility(View.VISIBLE);
        panel.load();
        panel.invalidate();
        Log.i(TAG, "opened");
        return true;
    }

    void open() { if (prepareOpen()) panel.slide(true, null); }

    // ---- following the finger from the top edge ----
    private int dragFrames, dragLate;
    private long lastFrameNs;
    private boolean measuring;
    private final android.view.Choreographer.FrameCallback frameMeter = new android.view.Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            if (!measuring) return;
            if (lastFrameNs != 0) { dragFrames++; if (ns - lastFrameNs > 34000000L) dragLate++; }
            lastFrameNs = ns;
            android.view.Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private boolean beginDrag() {
        if (!prepareOpen()) return false;
        panel.frameT0 = android.os.SystemClock.uptimeMillis();
        dragFrames = dragLate = 0; lastFrameNs = 0; measuring = true;
        android.view.Choreographer.getInstance().postFrameCallback(frameMeter);
        panel.setTranslationY(panel.offset());
        panel.dim.setAlpha(0f);
        return true;
    }

    private void dragTo(float dy) {
        float off = panel.offset(), t = Math.min(0f, off + dy);
        panel.setTranslationY(t);
        panel.dim.setAlpha(1f - t / off);
    }

    /** Let go: past about a third it settles open, otherwise it goes back up. */
    private void endDrag(float dy) {
        measuring = false;
        Log.i(TAG, "drag: " + dragFrames + " frames, " + dragLate + " late");
        float off = panel.offset();
        if (dy > -off * 0.35f) panel.slide(true, null); else close();
    }

    void close() {
        final Panel p = panel;
        if (p == null || !showing || p.closing) return;
        p.closing = true;
        if (p.editing) { p.editing = false; savePages(); }
        p.stopFeeds();
        p.slide(false, new Runnable() { @Override public void run() {
            box.setVisibility(View.GONE);
            setTouchable(false);
            showing = false;
        } });
    }

    private void closeThen(final Runnable r) {
        close();
        ui.postDelayed(r, 260);
    }

    private final class Panel extends View {
        boolean closing, editing;
        private float show = 1f;       // always drawn fully down: the slide is the view's translationY (slide())
        private int page;
        private float pageShift;       // horizontal offset while changing page, in design px
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), icon = new Paint(Paint.ANTI_ALIAS_FLAG),
                img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG),
                pack = new Paint(Paint.ANTI_ALIAS_FLAG);   // the battery icon: square line ends, as in the Setup tab
        private final Path path = new Path();

        // values, read off the UI thread in load()
        private boolean auto, quiet, loaded;
        private int bright = 50, brightMin = 10, navi = -1, naviFx = -1, naviMax = 45, fxMax = 45;
        private int naviBefore = 20, fxBefore = 20;
        private int activeProfile = -1;
        private final String[] profileNames = {"Guest", "Driver 1", "Driver 2"};
        private final Bitmap[] profilePhotos = new Bitmap[3];
        private String weather = "";
        private NowPlaying np;

        Panel(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            icon.setStrokeCap(Paint.Cap.ROUND);
            icon.setStrokeJoin(Paint.Join.ROUND);
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        void load() {
            new Thread(new Runnable() { @Override public void run() {
                final boolean a = QuickCar.brightnessAuto(ctx), q = QuickCar.quiet(ctx);
                final int b = QuickCar.brightness(ctx), bm = QuickCar.brightnessMin(ctx);
                final int n = QuickCar.volume(ctx, QuickCar.NAVI), f = QuickCar.volume(ctx, QuickCar.NAVI_FX);
                final int act = Profiles.active(ctx);
                final String[] names = new String[3];
                final Bitmap[] photos = new Bitmap[3];
                for (int i = 0; i < 3; i++) { names[i] = Profiles.name(ctx, i); photos[i] = dev.ccnc.common.ProfileCache.photo(ctx, i, false); }
                SharedPreferences hp = HomePrefs.shared(ctx);
                final String w = (hp.getString("weather_temp", "") + "  " + hp.getString("weather_cond", "")).trim();
                post(new Runnable() { @Override public void run() {
                    auto = a; quiet = q; bright = b; brightMin = bm; navi = n; naviFx = f; activeProfile = act;
                    naviMax = QuickCar.volumeMax(QuickCar.NAVI); fxMax = QuickCar.volumeMax(QuickCar.NAVI_FX);
                    if (n > 0) naviBefore = n;
                    if (f > 0) fxBefore = f;
                    for (int i = 0; i < 3; i++) { if (names[i] != null && !names[i].isEmpty()) profileNames[i] = names[i]; profilePhotos[i] = photos[i]; }
                    weather = w;
                    loaded = true;
                    invalidate();
                } });
            } }, "ccncQuickLoad").start();
            np = new NowPlaying(ctx, new NowPlaying.Listener() { @Override public void onNowPlaying(NowPlaying n) { invalidate(); } });
            np.start();
            if (used(W_WEATHER)) {
                if (wxFeed == null) wxFeed = new WeatherFeed(ctx, new WeatherFeed.Listener() {
                    @Override public void onReport(WeatherFeed.Report r) { wx = r; invalidate(); }
                });
                wxFeed.start();
                if (wx == null && !QuickCar.onCar(ctx)) wx = demoWeather();   // emulator preview
            }
            if (used(W_CLIMATE)) {
                if (climate == null) climate = new QuickClimate(new QuickClimate.Listener() { @Override public void onClimate() { invalidate(); } });
                climate.start();
            }
            if (used(W_AMBIENT)) startAmbient();
            if (used(W_BATTERY)) startBattery(); else QuickBattery.check(ctx);
            startExt();
        }

        /** Reads the other apps' widgets on the pages, and follows them until the panel closes. */
        private void startExt() {
            List<String> keys = new ArrayList<String>();
            for (List<String> p : pages) for (String w : p) if (ext(w)) keys.add(w);
            ExtWidgets.get(ctx).show("quick", keys, new Runnable() { @Override public void run() { invalidate(); } });
        }

        /** Edit mode: asks the other apps which widgets they have now. */
        private void refreshExt() {
            addScroll = 0;
            dev.ccnc.common.Extensions.refresh(ctx, true, new Runnable() { @Override public void run() { if (editing) { loadAll(); invalidate(); } } });
        }

        private void startBattery() {
            if (battery == null) battery = new QuickBattery(ctx, new QuickBattery.Listener() { @Override public void onBattery() { invalidate(); } });
            battery.start();
        }

        private void startAmbient() {
            if (ambient == null) ambient = new QuickAmbient(ctx, new QuickAmbient.Listener() { @Override public void onAmbient() { invalidate(); } });
            ambient.start();
        }

        private WeatherFeed.Report demoWeather() {
            WeatherFeed.Report r = new WeatherFeed.Report();
            r.place = "Toronto"; r.condition = "Few Clouds"; r.tempC = 4;
            String[] cond = {"Few Clouds", "Showers", "Clear", "Snow"};
            java.util.Calendar cal = java.util.Calendar.getInstance();
            for (int i = 0; i < 4; i++) {
                WeatherFeed.Day d = new WeatherFeed.Day();
                d.time = String.format(java.util.Locale.US, "%1$tY%1$tm%1$td", cal);
                d.condition = cond[i]; d.maxC = 6 - i; d.minC = -2 - i;
                r.days.add(d);
                cal.add(java.util.Calendar.DAY_OF_MONTH, 1);
            }
            return r;
        }

        private WeatherFeed wxFeed;
        private WeatherFeed.Report wx;
        private QuickClimate climate;
        private QuickAmbient ambient;
        private QuickBattery battery;

        void stopFeeds() {
            if (np != null) np.stop();
            if (wxFeed != null) wxFeed.stop();
            if (climate != null) climate.stop();
            if (ambient != null) ambient.stop();
            if (battery != null) battery.stop();
            ExtWidgets.get(ctx).show("quick", new ArrayList<String>(), null);
        }

        /** Fresh for each opening (the view itself lives as long as Home). */
        void reset() {
            closing = false; editing = false; page = 0; pageShift = 0; dragW = null; sliderW = null; loaded = false;
            ui.removeCallbacks(idle);
        }

        /** The translationY that hides the panel above the screen. */
        float offset() { return -(panelH() + 80) * getResources().getDisplayMetrics().widthPixels / 1920f; }

        View dim, window;

        /**
         * The panel is drawn once and slid as a GPU layer (translationY), the dim behind it fades as its own view:
         * nothing is redrawn while it moves (redrawing every tile on every frame was what made it lag on the car).
         */
        void slide(final boolean in, final Runnable end) {
            final float off = offset();
            if (in && getTranslationY() == 0f && dim != null && dim.getAlpha() == 0f) setTranslationY(off);   // (not when it's being dragged down)
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
            animate().translationY(in ? 0f : off).setDuration(in ? 200 : 160)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(2f))
                    .withEndAction(new Runnable() { @Override public void run() { if (end != null) end.run(); } }).start();
            if (dim != null) dim.animate().alpha(in ? 1f : 0f).setDuration(in ? 220 : 160).start();
            bumpIdle();
        }

        /** Slides to page {@code p} (from the side it's on). */
        void toPage(final int p) {
            if (p < 0 || p >= pages.size() || p == page) return;
            final int dir = p > page ? 1 : -1;
            page = p;
            ValueAnimator va = ValueAnimator.ofFloat(dir * PW, 0);
            va.setDuration(220);
            va.setInterpolator(new android.view.animation.DecelerateInterpolator(2f));
            va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator v) { pageShift = (Float) v.getAnimatedValue(); invalidate(); }
            });
            va.start();
        }

        private final Runnable idle = new Runnable() { @Override public void run() { close(); } };
        private void bumpIdle() { ui.removeCallbacks(idle); if (!editing) ui.postDelayed(idle, 10000); }

        // ---- geometry, in ccNC's 1920 x 720 pixels ----
        private float k() { return getWidth() / 1920f; }
        /** Text and touch scale: k on the 10.25" screen; on the 8" one text and small buttons keep at least 85 % of
         *  their design size, while positions still follow k. */
        private float tk() { return dev.ccnc.common.Screen.textK(k()); }

        /** A small control's touch area: on the 8" screen as tall as it would be at the text scale (same centre). */
        private RectF touch(RectF r) {
            float k = k(), grow = k > 0 ? (tk() / k - 1f) * r.height() / 2f : 0f;
            return grow > 0 ? new RectF(r.left, r.top - grow, r.right, r.bottom + grow) : r;
        }
        static final float PX = 72, PW = 1776, PH = 540, GAP = 24, UNIT = 86, VGAP = 18, TOP = 86;
        private float colW() { return (PW - 64 - 2 * GAP) / 3f; }
        private float offY() { return -PH * (1 - show); }
        private float panelH() { return editing && anyUnused() ? PH + 150 : PH; }

        /** A widget that isn't on any page (the one being moved counts as in use). */
        private boolean anyUnused() { for (String w : all) if (!used(w) && !w.equals(dragW) && offered(w)) return true; return false; }

        private RectF box(float x, float y, float w, float h) {
            float k = k();
            return new RectF(x * k, (y + offY()) * k, (x + w) * k, (y + h + offY()) * k);
        }

        /** Widget i of the current page, or null when it doesn't fit. */
        private RectF slot(List<String> pg, int i, float shift) {
            int[][] at = QuickControl.layout(pg);
            if (i >= at.length || at[i] == null) return null;
            int r = rows(pg.get(i));
            return box(PX + 32 + at[i][0] * (colW() + GAP) + shift, TOP + at[i][1] * (UNIT + VGAP), colW(), r * UNIT + (r - 1) * VGAP);
        }

        private RectF btn(RectF t) { float k = k(); return new RectF(t.left + 18 * k, t.top + 96 * k, t.left + 110 * k, t.top + 166 * k); }
        private RectF bar(RectF t) { float k = k(); return new RectF(t.left + 122 * k, t.top + 96 * k, t.right - 18 * k, t.top + 166 * k); }
        private RectF header() { return box(PX, 0, PW, 70); }
        private RectF gear() { return box(PX + PW - 84, 8, 64, 56); }
        private RectF pencil() { return box(PX + PW - 160, 8, 64, 56); }
        private RectF done() { return box(PX + PW - 190, 12, 160, 50); }
        private RectF panelR() { return box(PX, -40, PW, panelH() + 40); }
        private RectF badge(RectF t) { float k = k(); return new RectF(t.left - 12 * k, t.top - 12 * k, t.left + 28 * k, t.top + 28 * k); }
        /** Edit mode: the corner handle that steps a resizable widget through its sizes. */
        private RectF handle(RectF t) { float k = k(); return new RectF(t.right - 30 * k, t.bottom - 30 * k, t.right + 14 * k, t.bottom + 14 * k); }

        private void resizeHandle(Canvas c, RectF b) {
            float k = k(), x = b.centerX(), y = b.centerY(), a = 9 * k;
            fill.setColor(Palette.ACCENT);
            c.drawOval(b, fill);
            strokeIcon(Palette.on(Palette.ACCENT), 2.5f * k);
            c.drawLine(x - a, y + a, x + a, y - a, icon);
            path.reset();   // arrow heads at both ends of the diagonal
            path.moveTo(x + a - 7 * k, y - a); path.lineTo(x + a, y - a); path.lineTo(x + a, y - a + 7 * k);
            path.moveTo(x - a + 7 * k, y + a); path.lineTo(x - a, y + a); path.lineTo(x - a, y + a - 7 * k);
            c.drawPath(path, icon);
        }

        private boolean light() { return Palette.LIGHT; }
        private int tileFill() { return light() ? 0xFFFFFFFF : 0x2EFFFFFF; }
        private int ctlFill() { return light() ? 0x14000000 : 0x24FFFFFF; }
        private int ink() { return Palette.TEXT; }

        private List<String> cur() { return pages.get(Math.max(0, Math.min(page, pages.size() - 1))); }

        @Override protected void onDraw(Canvas c) {
            float k = k();
            RectF p = panelR();
            shadow.setShader(new android.graphics.LinearGradient(0, p.bottom - 6 * k, 0, p.bottom + 26 * k, 0x66000000, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(p.left + 20 * k, p.bottom - 6 * k, p.right - 20 * k, p.bottom + 26 * k, shadow);
            fill.setColor(Palette.or(Palette.ALERT, light() ? 0xFFEEF2F6 : 0xFF141B23));
            c.drawRoundRect(p, 28 * k, 28 * k, fill);
            if (frameT0 != 0) { Log.i(TAG, "GPU drawing " + c.isHardwareAccelerated()); Log.i(TAG, "first frame " + (android.os.SystemClock.uptimeMillis() - frameT0) + " ms after the swipe began"); frameT0 = 0; }
            stroke.setStrokeWidth(Math.max(1, k));
            stroke.setColor(Palette.BORDER);
            c.drawRoundRect(p, 28 * k, 28 * k, stroke);
            fill.setColor(Palette.alpha(ink(), 0x55));
            c.drawRoundRect(box(PX + PW / 2 - 50, panelH() - 20, 100, 6), 3 * k, 3 * k, fill);

            // header: ^ Quick Control ... page dots ... pencil gear (or Done)
            RectF h = header();
            strokeIcon(ink(), 3 * k);
            float cx = h.left + 50 * k, cy = h.top + 38 * k;
            path.reset(); path.moveTo(cx - 10 * k, cy + 5 * k); path.lineTo(cx, cy - 5 * k); path.lineTo(cx + 10 * k, cy + 5 * k);
            c.drawPath(path, icon);
            label(c, editing ? "Edit Quick Control" : "Quick Control", h.left + 76 * k, h.top + 48 * k, 32, ink(), Paint.Align.LEFT, 400 * k);
            if (pages.size() > 1 || editing) {
                int n = pages.size();
                for (int i = 0; i < n; i++) {
                    fill.setColor(i == page ? Palette.ACCENT : Palette.alpha(ink(), 0x44));
                    float dx = h.centerX() + (i - (n - 1) / 2f) * 34 * k;
                    c.drawRoundRect(new RectF(dx - 12 * k, h.top + 33 * k, dx + 12 * k, h.top + 39 * k), 3 * k, 3 * k, fill);
                }
            }
            if (editing) {
                RectF d = done();
                fill.setColor(Palette.ACCENT);
                c.drawRoundRect(d, 25 * k, 25 * k, fill);
                label(c, "Done", d.centerX(), d.centerY() + 10 * k, 26, Palette.on(Palette.ACCENT), Paint.Align.CENTER, d.width() - 16 * k);
            } else {
                pencilIcon(c, pencil().centerX(), pencil().centerY(), 13 * k);
                gearIcon(c, gear().centerX(), gear().centerY(), 15 * k);
            }

            // widgets of this page (the page being left slides out while the new one slides in)
            c.save();
            c.clipRect(box(PX, TOP - 20, PW, ROWS * (UNIT + VGAP) + 20));
            List<String> pg = cur();
            for (int i = 0; i < pg.size(); i++) {
                if (editing && pg.get(i).equals(dragW)) continue;
                RectF t = slot(pg, i, pageShift);
                if (t != null) widget(c, pg.get(i), t);
            }
            c.restore();
            if (editing) {
                for (int i = 0; i < pg.size(); i++) {
                    if (pg.get(i).equals(dragW)) continue;
                    RectF t = slot(pg, i, pageShift);
                    if (t == null) continue;
                    stroke.setColor(Palette.alpha(Palette.ACCENT, 0xAA)); stroke.setStrokeWidth(2 * k);
                    c.drawRoundRect(t, 12 * k, 12 * k, stroke);
                    RectF b = badge(t);
                    fill.setColor(light() ? 0xFFFFFFFF : Palette.ALERT != 0 ? Palette.lift(Palette.ALERT) : 0xFF2A333D);
                    c.drawOval(b, fill);
                    strokeIcon(ink(), 3 * k);
                    c.drawLine(b.centerX() - 8 * k, b.centerY(), b.centerX() + 8 * k, b.centerY(), icon);
                    if (sizes(pg.get(i)).length > 1) resizeHandle(c, handle(t));
                }
                if (anyUnused()) addStrip(c); else { addBoxes.clear(); addIds.clear(); }
                edgeGlow(c);
                if (dragW != null) {   // the widget being moved, under the finger
                    int r = rows(dragW);
                    float w = colW() * k, hh = (r * UNIT + (r - 1) * VGAP) * k;
                    RectF t = new RectF(dragX - grabX, dragY - grabY, dragX - grabX + w, dragY - grabY + hh);
                    fill.setColor(0x55000000);
                    c.drawRoundRect(new RectF(t.left + 6 * k, t.top + 10 * k, t.right + 6 * k, t.bottom + 10 * k), 12 * k, 12 * k, fill);
                    widget(c, dragW, t);
                    stroke.setColor(Palette.ACCENT); stroke.setStrokeWidth(3 * k);
                    c.drawRoundRect(t, 12 * k, 12 * k, stroke);
                }
            }
        }

        // ---- edit mode: "Add Widgets" and the edge glow ----

        private final List<RectF> addBoxes = new ArrayList<RectF>();
        private final List<String> addIds = new ArrayList<String>();

        /** How far the chips are scrolled to the left, in design px (they can be wider than the panel). */
        private float addScroll, addMax, addFrom;
        private boolean addDrag;

        private RectF addArea() { return box(PX + 220, PH - 14, PW - 240, 60); }

        private void addStrip(Canvas c) {
            float k = k();
            addScroll = Math.max(0, Math.min(addMax, addScroll));
            addBoxes.clear(); addIds.clear();
            float y = PH - 10;
            label(c, "Add Widgets", (PX + 36) * k, (y + offY()) * k + 30 * k, 24, Palette.SUBTEXT, Paint.Align.LEFT, (220 - 36 - 14) * k);
            float x = PX + 220 - addScroll;
            c.save();
            c.clipRect(addArea());
            for (String w : all) {
                if (used(w) || w.equals(dragW) || !offered(w)) continue;
                float tw = textPaint(24).measureText("+  " + dev.ccnc.common.Lang.part(title(w))) / k + 40;   // sized for the text scale
                // On the 8" screen a chip that would run past the panel at the text scale keeps the 1920 design's size.
                if (tk() > k && x + addScroll + tw > PX + PW - 20) { text.setTextSize(24 * k); tw = text.measureText("+  " + dev.ccnc.common.Lang.part(title(w))) / k + 40; }
                RectF b = box(x, y + 2, tw, 48);
                fill.setColor(ctlFill());
                c.drawRoundRect(b, 24 * k, 24 * k, fill);
                label(c, "+  " + dev.ccnc.common.Lang.part(title(w)), b.centerX(), b.centerY() + 9 * k, 24, ink(), Paint.Align.CENTER, b.width() - 40 * k);
                addBoxes.add(b); addIds.add(w);
                x += tw + 14;
            }
            c.restore();
            addMax = Math.max(0, x + addScroll - 14 - (PX + PW - 20));
            if (addScroll > addMax) { addScroll = addMax; invalidate(); }   // a chip went: no gap at the end
        }

        private void edgeGlow(Canvas c) {
            if (dragW == null || edgeDir == 0) return;
            float k = k();
            RectF p = panelR();
            float w = 40 * k;
            int a = Palette.ACCENT;
            fill.setShader(new android.graphics.LinearGradient(edgeDir < 0 ? p.left : p.right, 0, edgeDir < 0 ? p.left + w : p.right - w, 0,
                    (a & 0x00FFFFFF) | 0x99000000, a & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawRect(edgeDir < 0 ? p.left : p.right - w, p.top + 40 * k, edgeDir < 0 ? p.left + w : p.right, p.bottom, fill);
            fill.setShader(null);
        }

        // ---- widgets ----

        private void widget(Canvas c, String w, RectF t) {
            float k = k();
            int rw = rows(w);
            boolean bare = W_PROFILES.equals(w) || W_MEDIA.equals(w) || (W_WEATHER.equals(w) && rw > 1);   // these draw their own content
            tile(c, t, bare ? "" : ext(w) ? cut(title(w), 28, t.width() * (rw >= 2 ? 0.6f : 0.5f) - 22 * k) : title(w), rw >= 2 && !bare);
            if (W_DISPLAY.equals(w)) displayOffIcon(c, t.right - 44 * k, t.centerY(), 15 * k);
            else if (W_ILLUM.equals(w)) {
                RectF b = btn(t);
                fill.setColor(auto ? Palette.ACCENT : ctlFill());
                c.drawRoundRect(b, 10 * k, 10 * k, fill);
                label(c, "Auto", b.centerX(), b.centerY() + 10 * k, 26, auto ? Palette.on(Palette.ACCENT) : ink(), Paint.Align.CENTER, b.width() - 8 * k);
                slider(c, bar(t), loaded ? (bright - brightMin) / (float) Math.max(1, 100 - brightMin) : 0.5f, 0);
            } else if (W_GUIDE.equals(w)) {
                control(c, btn(t), navi == 0, 1);
                slider(c, bar(t), navi < 0 ? 0 : navi / (float) Math.max(1, naviMax), 2);
            } else if (W_BEEPS.equals(w)) {
                control(c, btn(t), naviFx == 0, 3);
                slider(c, bar(t), naviFx < 0 ? 0 : naviFx / (float) Math.max(1, fxMax), 2);
            } else if (W_MEMO.equals(w)) {
                RectF b = btn(t);
                fill.setColor(ctlFill());
                c.drawRoundRect(b, 10 * k, 10 * k, fill);
                fill.setColor(0xFFE5383B);
                c.drawCircle(b.centerX(), b.centerY(), 12 * k, fill);
                RectF s = bar(t);
                label(c, "Ready.", s.centerX(), s.centerY() + 10 * k, 26, Palette.SUBTEXT, Paint.Align.CENTER, s.width() - 24 * k);
            } else if (W_QUIET.equals(w)) {
                if (quiet) { stroke.setColor(Palette.ACCENT); stroke.setStrokeWidth(3 * k); c.drawRoundRect(t, 12 * k, 12 * k, stroke); }
                moonIcon(c, t.right - 44 * k, t.centerY(), 14 * k, quiet ? Palette.ACCENT : ink());
            } else if (W_MEDIA.equals(w)) {
                mediaWidget(c, t, rw);
            } else if (W_PROFILES.equals(w)) {
                for (int i = 0; i < 3; i++) {
                    RectF b = profileBtn(t, i);
                    float r = b.width() / 2f;
                    Bitmap ph = profilePhotos[i];
                    if (ph != null) {
                        BitmapShader sh = new BitmapShader(ph, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                        Matrix m = new Matrix();
                        float sc = b.width() / Math.min(ph.getWidth(), ph.getHeight());
                        m.setScale(sc, sc);
                        m.postTranslate(b.centerX() - ph.getWidth() * sc / 2f, b.centerY() - ph.getHeight() * sc / 2f);
                        sh.setLocalMatrix(m);
                        img.setShader(sh);
                        c.drawCircle(b.centerX(), b.centerY(), r, img);
                        img.setShader(null);
                    } else {
                        fill.setColor(ctlFill());
                        c.drawCircle(b.centerX(), b.centerY(), r, fill);
                    }
                    if (i == activeProfile) { stroke.setColor(Palette.ACCENT); stroke.setStrokeWidth(3 * k); c.drawCircle(b.centerX(), b.centerY(), r + 3 * k, stroke); }
                    label(c, dev.ccnc.common.Lang.asIs(TextUtils.ellipsize(dev.ccnc.common.Lang.part(dev.ccnc.common.Lang.driver(profileNames[i])), textPaint(24), t.width() / 3f - 10 * k, TextUtils.TruncateAt.END).toString()),
                            b.centerX(), b.bottom + 34 * k, 24, i == activeProfile ? ink() : Palette.SUBTEXT, Paint.Align.CENTER);
                }
            } else if (W_DAYNIGHT.equals(w)) {
                if (light()) sunIcon(c, t.right - 44 * k, t.centerY(), 13 * k, ink()); else moonIcon(c, t.right - 44 * k, t.centerY(), 14 * k, ink());
            } else if (W_WEATHER.equals(w)) {
                weatherWidget(c, t, rw);
            } else if (W_CLIMATE.equals(w)) {
                climateWidget(c, t, rw);
            } else if (W_AMBIENT.equals(w)) {
                ambientWidget(c, t, rw);
            } else if (W_BATTERY.equals(w)) {
                batteryWidget(c, t);
            } else if (ext(w)) {
                extWidget(c, w, t, rw);
            }
        }

        // ---- another app's widget: Small (its value; highlighted when on), Medium (the value at the top right, then its
        // buttons, or its lines and bar) ----

        private String cut(String s, float size, float avail) {
            return dev.ccnc.common.Lang.asIs(TextUtils.ellipsize(s, textPaint(size), Math.max(10, avail), TextUtils.TruncateAt.END).toString());   // another app's words
        }

        private void extWidget(Canvas c, String w, RectF t, int r) {
            float k = k();
            ExtWidgets x = ExtWidgets.get(ctx);
            dev.ccnc.common.Extensions.State s = x.state(w);
            boolean busy = x.busy(w);
            String value = s != null ? s.value : x.failed(w) ? dev.ccnc.common.Lang.part("Unavailable") : "";
            if (s != null && s.on) { stroke.setColor(Palette.ACCENT); stroke.setStrokeWidth(3 * k); c.drawRoundRect(t, 12 * k, 12 * k, stroke); }
            float y = r == 1 ? t.centerY() + 9 * k : t.top + 50 * k;
            int col = s != null && s.on && !busy ? ink() : Palette.SUBTEXT;
            label(c, cut(value, 24, t.width() * 0.4f - 22 * k), t.right - 22 * k, y, 24, col, Paint.Align.RIGHT);
            if (r == 1 || s == null) return;
            if (s.buttons.length > 0) {
                for (int i = 0; i < s.buttons.length; i++) {
                    RectF b = extBtn(t, i, s.buttons.length);
                    boolean on = s.buttonOn[i];
                    fill.setColor(on ? Palette.ACCENT : ctlFill());
                    c.drawRoundRect(b, 10 * k, 10 * k, fill);
                    label(c, cut(s.buttons[i], 26, b.width() - 16 * k), b.centerX(), b.centerY() + 9 * k, 26,
                            on ? Palette.on(Palette.ACCENT) : busy ? Palette.SUBTEXT : ink(), Paint.Align.CENTER);
                }
                return;
            }
            float left = t.left + 22 * k, avail = t.width() - 44 * k;
            boolean two = !s.line2.isEmpty(), bar = s.progress >= 0;
            float base = t.top + (two ? bar ? 112 : 122 : bar ? 124 : 142) * k;
            if (!s.line1.isEmpty()) label(c, cut(s.line1, 24, avail), left, base, 24, ink(), Paint.Align.LEFT);
            if (two) label(c, cut(s.line2, 22, avail), left, base + (bar ? 28 : 34) * k, 22, Palette.SUBTEXT, Paint.Align.LEFT);
            if (bar) {
                RectF p = new RectF(left, t.bottom - 28 * k, t.right - 22 * k, t.bottom - 20 * k);
                fill.setColor(Palette.or(Palette.SLIDER_TRACK, ctlFill()));
                c.drawRoundRect(p, 4 * k, 4 * k, fill);
                fill.setColor(Palette.or(Palette.SLIDER, Palette.ACCENT));
                c.drawRoundRect(new RectF(p.left, p.top, p.left + p.width() * s.progress / 100f, p.bottom), 4 * k, 4 * k, fill);
            }
        }

        private RectF extBtn(RectF t, int i, int n) {
            float k = k(), gap = 12 * k, w = (t.width() - 36 * k - (n - 1) * gap) / n, l = t.left + 18 * k + i * (w + gap);
            return new RectF(l, t.top + 96 * k, l + w, t.top + 166 * k);
        }

        private void tapExt(final String w, RectF t, float x, float y) {
            ExtWidgets e = ExtWidgets.get(ctx);
            dev.ccnc.common.Extensions.State s = e.state(w);
            if (s != null && rows(w) == 2) for (int i = 0; i < s.buttons.length; i++)
                if (touch(extBtn(t, i, s.buttons.length)).contains(x, y)) { e.tap(w, s.buttonIds[i]); return; }
            if (s != null && s.tap) { e.tap(w, null); return; }
            if (ctx.getPackageManager().getLaunchIntentForPackage(dev.ccnc.common.Extensions.parse(w)[0]) == null) return;   // nothing to open
            closeThen(new Runnable() { @Override public void run() { ExtWidgets.open(ctx, w); } });
        }

        // ---- Battery Conditioning: one size, not expandable. The pack temperature at the top right (as the Setup tab
        // shows it); below, the battery icon and the state with what a tap does: Off / Start, Queued / Cancel (sent,
        // waiting for the car), Conditioning / Stop. Unavailable when Setup doesn't answer. ----

        private void batteryWidget(Canvas c, RectF t) {
            float k = k();
            QuickBattery q = battery;
            int st = q == null ? QuickBattery.WAITING : q.shown(), cel = q == null ? QuickBattery.UNKNOWN_C : q.celsius;
            int band = cel == QuickBattery.UNKNOWN_C ? -1 : dev.ccnc.common.PackTemp.band(cel);
            int col = dev.ccnc.common.PackTemp.colour(band, Palette.SUBTEXT);
            String temp = band < 0 ? "--" : dev.ccnc.common.Lang.part(dev.ccnc.common.PackTemp.WORDS[band]) + "  " + cel + "\u00B0C";
            label(c, temp, t.right - 22 * k, t.top + 50 * k, 24, col, Paint.Align.RIGHT, t.width() * 0.4f - 22 * k);
            if (st == QuickBattery.ACTIVE) { stroke.setColor(Palette.ACCENT); stroke.setStrokeWidth(3 * k); c.drawRoundRect(t, 12 * k, 12 * k, stroke); }
            RectF b = btn(t);
            fill.setColor(ctlFill());
            c.drawRoundRect(b, 10 * k, 10 * k, fill);
            dev.ccnc.common.PackTemp.icon(c, pack, b.centerX() - 30 * k, b.centerY() - 22 * k, 60 * k, 44 * k, k, band, col,
                    st == QuickBattery.ACTIVE, st < 0 ? Palette.SUBTEXT : ink());
            RectF s = bar(t);
            fill.setColor(ctlFill());
            c.drawRoundRect(s, 10 * k, 10 * k, fill);
            if (st == QuickBattery.WAITING) return;
            if (st < 0) {
                label(c, "Unavailable", s.centerX(), s.centerY() + 9 * k, 26, Palette.SUBTEXT, Paint.Align.CENTER, s.width() - 24 * k);
                return;
            }
            String state = st == QuickBattery.ACTIVE ? "Conditioning" : st == QuickBattery.QUEUED ? "Queued" : "Off";
            String act = st == QuickBattery.ACTIVE ? "Stop" : st == QuickBattery.QUEUED ? "Cancel" : "Start";
            if (st == QuickBattery.QUEUED) { stroke.setColor(Palette.ACCENT); stroke.setStrokeWidth(2 * k); c.drawRoundRect(s, 10 * k, 10 * k, stroke); }
            RectF chip = new RectF(s.right - 138 * k, s.top + 8 * k, s.right - 8 * k, s.bottom - 8 * k);
            label(c, state, s.left + 22 * k, s.centerY() + 9 * k, 26, st == QuickBattery.OFF ? Palette.SUBTEXT : ink(), Paint.Align.LEFT,
                    chip.left - 10 * k - (s.left + 22 * k));
            boolean solid = st != QuickBattery.QUEUED;
            fill.setColor(solid ? Palette.ACCENT : ctlFill());
            c.drawRoundRect(chip, chip.height() / 2f, chip.height() / 2f, fill);
            label(c, act, chip.centerX(), chip.centerY() + 9 * k, 24, solid ? Palette.on(Palette.ACCENT) : ink(), Paint.Align.CENTER, chip.width() - 12 * k);
        }

        // ---- Ambient Light: Small (the colour; a tap steps to the next), Medium (a row of swatches), Large (swatches
        // with names) ----

        private void ambientWidget(Canvas c, RectF t, int r) {
            float k = k();
            QuickAmbient a = ambient;
            List<QuickAmbient.Option> opts = a == null ? null : a.options;
            QuickAmbient.Option cur = a == null ? null : a.current();
            String name = dev.ccnc.common.Lang.part(cur != null ? cur.text : a != null && a.read && opts.isEmpty() ? "Not available" : "--");
            if (r == 1) {
                float sx = t.right - 44 * k;
                if (cur != null) swatch(c, sx, t.centerY(), 17 * k, cur.swatch, false);
                float avail = t.width() * 0.5f;
                label(c, TextUtils.ellipsize(name, textPaint(24), avail, TextUtils.TruncateAt.END).toString(),
                        cur != null ? sx - 32 * k : t.right - 22 * k, t.centerY() + 9 * k, 24, Palette.SUBTEXT, Paint.Align.RIGHT);
                return;
            }
            if (opts == null || opts.isEmpty()) {
                label(c, name, t.centerX(), t.top + 80 * k + (t.height() - 80 * k) / 2f + 9 * k, 24, Palette.SUBTEXT, Paint.Align.CENTER, t.width() - 44 * k);
                return;
            }
            if (r == 2) label(c, TextUtils.ellipsize(name, textPaint(22), t.width() * 0.45f, TextUtils.TruncateAt.END).toString(),
                    t.right - 22 * k, t.top + 50 * k, 22, Palette.SUBTEXT, Paint.Align.RIGHT);
            for (int i = 0; i < opts.size(); i++) {
                QuickAmbient.Option o = opts.get(i);
                RectF b = ambientBtn(t, r, i, opts.size());
                boolean on = cur != null && o.key == cur.key;
                if (r == 2) { swatch(c, b.centerX(), b.centerY(), b.width() / 2f - 6 * k, o.swatch, on); continue; }
                fill.setColor(on ? Palette.ACCENT : ctlFill());
                c.drawRoundRect(b, b.height() / 2f, b.height() / 2f, fill);
                float sr = Math.max(4 * k, Math.min(15 * k, b.height() / 2f - 7 * k));
                swatch(c, b.left + 10 * k + sr, b.centerY(), sr, o.swatch, false);
                float tx = b.left + 22 * k + 2 * sr;
                label(c, TextUtils.ellipsize(dev.ccnc.common.Lang.part(o.text), textPaint(22), b.right - 12 * k - tx, TextUtils.TruncateAt.END).toString(),
                        tx, b.centerY() + 8 * k, 22, on ? Palette.on(Palette.ACCENT) : ink(), Paint.Align.LEFT);
            }
        }

        /** Option i of n: Medium, a swatch in one or two rows under the title; Large, a chip in two or three columns. */
        private RectF ambientBtn(RectF t, int r, int i, int n) {
            float k = k(), left = t.left + 18 * k, w = t.width() - 36 * k, top = t.top + 90 * k, h = t.bottom - 12 * k - top;
            if (r == 2) {
                int perRow = n <= 11 ? n : (n + 1) / 2, rows = (n + perRow - 1) / perRow;
                float cell = Math.min(w / perRow, h / rows), d = Math.min(cell, 64 * k);
                int row = i / perRow, col = i % perRow, inRow = Math.min(perRow, n - row * perRow);
                float x0 = t.centerX() - inRow * cell / 2f + col * cell + cell / 2f, y0 = top + (h - rows * cell) / 2f + row * cell + cell / 2f;
                return new RectF(x0 - d / 2f, y0 - d / 2f, x0 + d / 2f, y0 + d / 2f);
            }
            int cols = n <= 12 ? 2 : 3, rows = (n + cols - 1) / cols;
            float gap = 10 * k, cw = (w - (cols - 1) * gap) / cols, ch = Math.min(56 * k, (h - (rows - 1) * gap) / rows);
            int row = i / cols, col = i % cols;
            float x = left + col * (cw + gap), y = top + row * (ch + gap);
            return new RectF(x, y, x + cw, y + ch);
        }

        /** A colour dot: one colour, two halves (upper / lower), a colour wheel (custom) or an empty ring (unknown). */
        private void swatch(Canvas c, float x, float y, float rad, int[] cols, boolean selected) {
            float k = k();
            if (selected) { stroke.setColor(ink()); stroke.setStrokeWidth(3 * k); c.drawCircle(x, y, rad + 5 * k, stroke); }
            if (cols == null) {
                stroke.setColor(Palette.alpha(ink(), 0x66)); stroke.setStrokeWidth(2 * k);
                c.drawCircle(x, y, rad - k, stroke);
                return;
            }
            if (cols.length == 0) {
                fill.setColor(0xFFFFFFFF);   // opaque: the paint's alpha (a chip's fill) would dim the wheel
                fill.setShader(new android.graphics.SweepGradient(x, y, new int[]{0xFFFF3B3B, 0xFFFFD43B, 0xFF3CC864, 0xFF2FD4D0,
                        0xFF2C7BFF, 0xFF8E5CFF, 0xFFFF3B3B}, null));
                c.drawCircle(x, y, rad, fill);
                fill.setShader(null);
            } else if (cols.length == 1) {
                fill.setColor(cols[0]);
                c.drawCircle(x, y, rad, fill);
            } else {
                RectF o = new RectF(x - rad, y - rad, x + rad, y + rad);
                fill.setColor(cols[0]); c.drawArc(o, 180f, 180f, true, fill);
                fill.setColor(cols[1]); c.drawArc(o, 0f, 180f, true, fill);
            }
            stroke.setColor(Palette.alpha(ink(), 0x40)); stroke.setStrokeWidth(Math.max(1, k));
            c.drawCircle(x, y, rad, stroke);
        }

        // ---- Now Playing: Small (track + play/pause), Medium (cover, track, controls), Large (big cover, progress) ----

        private void mediaWidget(Canvas c, RectF t, int r) {
            float k = k();
            boolean has = np != null && np.valid && np.title != null;
            String ti = has ? np.title : dev.ccnc.common.Lang.part("Nothing playing");
            String ar = has && np.artist != null ? np.artist : "";
            Bitmap art = has ? np.art : null;
            RectF a;
            float x, avail, ty;
            if (r == 1) {
                a = new RectF(t.left + 12 * k, t.top + 12 * k, t.left + 74 * k, t.bottom - 12 * k);
                x = a.right + 16 * k; avail = mediaBtn(t, 1).left - 14 * k - x; ty = t.centerY() + (ar.isEmpty() ? 9 : -4) * k;
            } else if (r == 2) {
                a = new RectF(t.left + 18 * k, t.top + 18 * k, t.left + 172 * k, t.top + 172 * k);
                x = a.right + 18 * k; avail = t.right - 18 * k - x; ty = t.top + 58 * k;
            } else {
                a = new RectF(t.left + 18 * k, t.top + 18 * k, t.left + 258 * k, t.top + 258 * k);
                x = a.right + 20 * k; avail = t.right - 18 * k - x; ty = t.top + 64 * k;
            }
            cover(c, art, a);
            float ts = r == 4 ? 28 : r == 2 ? 26 : 24, as = r == 1 ? 20 : 22;
            label(c, dev.ccnc.common.Lang.asIs(TextUtils.ellipsize(ti, textPaint(ts), Math.max(10, avail), TextUtils.TruncateAt.END).toString()), x, ty, ts, has ? ink() : Palette.SUBTEXT, Paint.Align.LEFT);
            if (!ar.isEmpty()) label(c, dev.ccnc.common.Lang.asIs(TextUtils.ellipsize(ar, textPaint(as), Math.max(10, avail), TextUtils.TruncateAt.END).toString()),
                    x, ty + (r == 1 ? 26 : 34) * k, as, Palette.SUBTEXT, Paint.Align.LEFT);
            if (r == 4 && np != null && np.duration > 0 && np.position >= 0) {   // progress
                RectF bar = new RectF(t.left + 18 * k, t.top + 284 * k, t.right - 18 * k, t.top + 290 * k);
                fill.setColor(Palette.or(Palette.SLIDER_TRACK, ctlFill()));
                c.drawRoundRect(bar, 3 * k, 3 * k, fill);
                float f = Math.max(0f, Math.min(1f, np.position / (float) np.duration));
                fill.setColor(Palette.or(Palette.SLIDER, Palette.ACCENT));
                c.drawRoundRect(new RectF(bar.left, bar.top, bar.left + bar.width() * f, bar.bottom), 3 * k, 3 * k, fill);
            }
            for (int i = 0; i < 3; i++) {
                RectF b = mediaBtn(t, i);
                if (b.isEmpty()) continue;
                fill.setColor(ctlFill());
                c.drawRoundRect(b, 10 * k, 10 * k, fill);
                mediaIcon(c, b.centerX(), b.centerY(), (r == 4 ? 14 : 12) * k, i);
            }
        }

        /** The cover, centre-cropped into a rounded square; a note on a plain tile without one. */
        private void cover(Canvas c, Bitmap b, RectF a) {
            float k = k(), rad = 10 * k;
            if (b != null && b.getWidth() > 0 && b.getHeight() > 0) {
                BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Matrix m = new Matrix();
                float sc = Math.max(a.width() / b.getWidth(), a.height() / b.getHeight());
                m.setScale(sc, sc);
                m.postTranslate(a.centerX() - b.getWidth() * sc / 2f, a.centerY() - b.getHeight() * sc / 2f);
                sh.setLocalMatrix(m);
                img.setShader(sh);
                c.drawRoundRect(a, rad, rad, img);
                img.setShader(null);
                return;
            }
            fill.setColor(ctlFill());
            c.drawRoundRect(a, rad, rad, fill);
            float s = a.width() * 0.16f, x = a.centerX(), y = a.centerY();
            icon.setColor(Palette.SUBTEXT); icon.setStyle(Paint.Style.FILL);
            c.drawCircle(x - s * 0.5f, y + s * 0.9f, s * 0.55f, icon);
            strokeIcon(Palette.SUBTEXT, s * 0.22f);
            c.drawLine(x + s * 0.0f, y + s * 0.9f, x + s * 0.0f, y - s * 1.1f, icon);
            c.drawLine(x + s * 0.0f, y - s * 1.1f, x + s * 0.8f, y - s * 0.7f, icon);
        }

        // ---- Weather: Small (one line), Medium (icon, temperature, condition, place), Large (and the next days) ----

        private void weatherWidget(Canvas c, RectF t, int r) {
            float k = k();
            WeatherFeed.Report w = wx;
            if (r == 1) {
                String line = w != null && w.hasTemp() ? (w.temp(w.tempC) + "  " + w.condition).trim() : weather;
                label(c, line.isEmpty() ? "--" : line, t.right - 22 * k, t.centerY() + 10 * k, 24, Palette.SUBTEXT, Paint.Align.RIGHT, t.width() * 0.5f - 22 * k);
                return;
            }
            Bitmap ic = w == null ? null : wxIcon(w.condition, true);
            RectF ir = new RectF(t.left + 20 * k, t.top + 35 * k, t.left + 140 * k, t.top + 155 * k);
            if (ic != null) c.drawBitmap(ic, null, ir, img);
            float x = ic != null ? ir.right + 22 * k : t.left + 22 * k;
            if (w == null || !w.hasTemp()) {
                label(c, "Weather", x, t.top + 86 * k, 28, ink(), Paint.Align.LEFT, t.right - 22 * k - x);
                label(c, weather.isEmpty() ? "No weather data yet" : weather, x, t.top + 124 * k, 22, Palette.SUBTEXT, Paint.Align.LEFT, t.right - 22 * k - x);
                return;
            }
            float avail = t.right - 22 * k - x;
            label(c, w.temp(w.tempC), x, t.top + 92 * k, 52, ink(), Paint.Align.LEFT, avail);
            label(c, TextUtils.ellipsize(dev.ccnc.common.Lang.part(w.condition), textPaint(24), avail, TextUtils.TruncateAt.END).toString(), x, t.top + 130 * k, 24, ink(), Paint.Align.LEFT);
            label(c, dev.ccnc.common.Lang.asIs(TextUtils.ellipsize(w.place, textPaint(22), avail, TextUtils.TruncateAt.END).toString()), x, t.top + 162 * k, 22, Palette.SUBTEXT, Paint.Align.LEFT);
            if (!w.days.isEmpty()) {   // today's high / low, top right
                WeatherFeed.Day d = w.days.get(0);
                if (!Double.isNaN(d.maxC)) label(c, dev.ccnc.common.Lang.f("H {}  L {}", deg(w, d.maxC), deg(w, d.minC)), t.right - 22 * k, t.top + 50 * k, 22, Palette.SUBTEXT, Paint.Align.RIGHT, t.width() * 0.4f - 22 * k);
            }
            if (r < 4) return;
            fill.setColor(Palette.DIVIDER);
            c.drawRect(t.left + 18 * k, t.top + 192 * k, t.right - 18 * k, t.top + 192 * k + Math.max(1, k), fill);
            int start = w.days.size() > 3 ? 1 : 0;   // the next days (today is shown above)
            for (int i = 0; i < 3 && start + i < w.days.size(); i++) {
                WeatherFeed.Day d = w.days.get(start + i);
                float cy = t.top + (230 + i * 62) * k;
                label(c, dayName(d.time), t.left + 22 * k, cy + 9 * k, 24, ink(), Paint.Align.LEFT);
                Bitmap di = wxIcon(d.condition, false);
                if (di != null) c.drawBitmap(di, null, new RectF(t.centerX() - 26 * k, cy - 26 * k, t.centerX() + 26 * k, cy + 26 * k), img);
                label(c, deg(w, d.maxC) + " / " + deg(w, d.minC), t.right - 22 * k, cy + 9 * k, 24, Palette.SUBTEXT, Paint.Align.RIGHT);
            }
        }

        private String deg(WeatherFeed.Report w, double c) {
            if (Double.isNaN(c)) return "--";
            return (w.fahrenheit ? Math.round(c * 1.8 + 32) : Math.round(c)) + "\u00b0";
        }

        private Bitmap wxIcon(String condition, boolean now) {
            String n = WeatherFeed.iconName(condition);
            int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            boolean night = now && (h < 6 || h >= 19);
            Bitmap b = dev.ccnc.common.Art.weather(getContext(), n + (night ? "_night" : "_day"));
            return b != null ? b : dev.ccnc.common.Art.weather(getContext(), n + "_day");
        }

        private String dayName(String time) {
            if (time == null || time.length() < 8 || !time.substring(0, 8).matches("\\d{8}")) return "";
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.clear();
            cal.set(Integer.parseInt(time.substring(0, 4)), Integer.parseInt(time.substring(4, 6)) - 1, Integer.parseInt(time.substring(6, 8)));
            return new String[]{"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"}[cal.get(java.util.Calendar.DAY_OF_WEEK) - 1];
        }

        // ---- Climate: Small (both temperatures), Medium (driver and passenger, with on / AUTO / fan), Large (bigger,
        // with AUTO, fan and Sync / Driver Only chips) ----

        private void climateWidget(Canvas c, RectF t, int r) {
            float k = k();
            QuickClimate q = climate;
            if (q == null || !q.known) { fanIcon(c, t.right - 44 * k, t.centerY(), 14 * k); return; }
            String status = !q.power ? "Off" : q.auto ? "Auto" : q.fan > 0 ? dev.ccnc.common.Lang.f("Fan {}", q.fan) : "On";
            if (r == 1) {
                String txt = q.power ? q.text(true) + "   " + q.text(false) : "Off";
                label(c, txt, t.right - 22 * k, t.centerY() + 10 * k, 28, q.power ? ink() : Palette.SUBTEXT, Paint.Align.RIGHT, t.width() * 0.5f - 22 * k);
                return;
            }
            label(c, status, t.right - 22 * k, t.top + 50 * k, 22, Palette.SUBTEXT, Paint.Align.RIGHT, t.width() * 0.4f - 22 * k);
            int col = q.power ? ink() : Palette.SUBTEXT;
            float half = t.width() / 2f;
            String[] who = {"Driver", "Passenger"};
            boolean big = r >= 4;
            for (int i = 0; i < 2; i++) {
                float x = t.left + 22 * k + i * half;
                label(c, who[i], x, t.top + (big ? 130 : 114) * k, big ? 24 : 22, Palette.SUBTEXT, Paint.Align.LEFT, half - 30 * k);
                label(c, q.text(i == 0), x, t.top + (big ? 214 : 166) * k, big ? 72 : 44, col, Paint.Align.LEFT, half - 30 * k);
            }
            if (!big) return;
            // Large: what the climate is doing, as three read-only chips along the bottom
            String[] chips = {q.power ? (q.auto ? "Auto" : "Manual") : "Off",
                    q.power ? (q.fan > 0 ? dev.ccnc.common.Lang.f("Fan {}", q.fan) : "Fan Off") : "Fan Off",
                    q.driverOnly ? "Driver Only" : q.synced ? "Sync" : "Dual"};
            boolean[] on = {q.power && q.auto, q.power && q.fan > 0, q.driverOnly || q.synced};
            float gap = 12 * k, cw = (t.width() - 44 * k - 2 * gap) / 3f, cy = t.bottom - 86 * k;
            for (int i = 0; i < 3; i++) {
                RectF b = new RectF(t.left + 22 * k + i * (cw + gap), cy, t.left + 22 * k + i * (cw + gap) + cw, cy + 62 * k);
                fill.setColor(on[i] ? Palette.ACCENT : ctlFill());
                c.drawRoundRect(b, 31 * k, 31 * k, fill);
                label(c, chips[i], b.centerX(), b.centerY() + 9 * k, 24, on[i] ? Palette.on(Palette.ACCENT) : ink(), Paint.Align.CENTER, b.width() - 16 * k);
            }
        }

        /** 0 previous, 1 play/pause, 2 next; empty when this size has no such button (Small: play/pause only). */
        private RectF mediaBtn(RectF t, int i) {
            float k = k();
            int r = rows(W_MEDIA);
            if (r == 1) {
                if (i != 1) return new RectF();
                return new RectF(t.right - 80 * k, t.centerY() - 31 * k, t.right - 18 * k, t.centerY() + 31 * k);
            }
            if (r == 4) {
                float w = 110 * k, gap = 24 * k, l = t.centerX() - 1.5f * w - gap + i * (w + gap);
                return new RectF(l, t.bottom - 94 * k, l + w, t.bottom - 20 * k);
            }
            float s = 64 * k, gap = 10 * k, right = t.right - 18 * k;
            float l = right - (3 - i) * s - (2 - i) * gap;
            return new RectF(l, t.top + 108 * k, l + s, t.top + 172 * k);
        }

        private RectF profileBtn(RectF t, int i) {
            float k = k(), d = Math.min(104 * k, t.height() - 70 * k), cx = t.left + t.width() * (i + 0.5f) / 3f, cy = t.top + 16 * k + d / 2f;
            return new RectF(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2);
        }

        private final android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);

        private android.text.TextPaint textPaint(float size) {
            tp.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
            tp.setTextSize(size * tk());
            return tp;
        }

        private void tile(Canvas c, RectF t, String title, boolean tall) {
            float k = k();
            fill.setColor(tileFill());
            c.drawRoundRect(t, 12 * k, 12 * k, fill);
            stroke.setColor(Palette.BORDER); stroke.setStrokeWidth(Math.max(1, k));
            c.drawRoundRect(t, 12 * k, 12 * k, stroke);
            if (tall) {
                label(c, title, t.left + 22 * k, t.top + 50 * k, 28, ink(), Paint.Align.LEFT, t.width() * 0.6f - 22 * k);
                fill.setColor(Palette.DIVIDER);
                c.drawRect(t.left + 18 * k, t.top + 80 * k, t.right - 18 * k, t.top + 80 * k + Math.max(1, k), fill);
            } else {
                label(c, title, t.left + 22 * k, t.centerY() + 10 * k, 28, ink(), Paint.Align.LEFT, t.width() * 0.5f - 22 * k);
            }
        }

        private void control(Canvas c, RectF b, boolean muted, int kind) {
            float k = k();
            fill.setColor(muted ? Palette.ACCENT : ctlFill());
            c.drawRoundRect(b, 10 * k, 10 * k, fill);
            int col = muted ? Palette.on(Palette.ACCENT) : ink();
            if (kind == 1) voiceIcon(c, b.centerX(), b.centerY(), 13 * k, col); else bellIcon(c, b.centerX(), b.centerY(), 13 * k, col);
            if (muted) {
                strokeIcon(col, 3 * k);
                c.drawLine(b.centerX() - 16 * k, b.centerY() + 16 * k, b.centerX() + 16 * k, b.centerY() - 16 * k, icon);
            }
        }

        private void slider(Canvas c, RectF s, float f, int kind) {
            float k = k();
            f = f < 0 ? 0 : f > 1 ? 1 : f;
            fill.setColor(Palette.or(Palette.SLIDER_TRACK, ctlFill()));
            c.drawRoundRect(s, 10 * k, 10 * k, fill);
            float fw = 70 * k + (s.width() - 70 * k) * f;
            int own = Palette.SLIDER != 0 ? Palette.SLIDER : Palette.SLIDER_TRACK != 0 ? Palette.ACCENT : 0;   // ccNC's faint fill needs its own groove
            fill.setColor(Palette.or(own, light() ? Palette.alpha(Palette.ACCENT, 0xCC) : 0x40FFFFFF));
            c.drawRoundRect(new RectF(s.left, s.top, s.left + fw, s.bottom), 10 * k, 10 * k, fill);
            int col = own != 0 ? Palette.on(own) : light() ? 0xFFFFFFFF : ink();
            if (kind == 0) sunIcon(c, s.left + 34 * k, s.centerY(), 11 * k, col);
            else speakerIcon(c, s.left + 34 * k, s.centerY(), 11 * k, col);
        }

        private void label(Canvas c, String s, float x, float y, float size, int col, Paint.Align a) {
            label(c, s, x, y, size, col, a, Float.MAX_VALUE);
        }

        /**
         * Text at the text scale, made smaller (never below the layout scale k) when it would be wider than
         * {@code max} view px. On the 10.25" screen both scales are 1, so it is drawn exactly at its design size.
         */
        private void label(Canvas c, String s, float x, float y, float size, int col, Paint.Align a, float max) {
            s = dev.ccnc.common.Lang.part(s);
            text.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
            text.setTextSize(size * tk());
            if (max < Float.MAX_VALUE) {
                float w = text.measureText(s);
                if (w > max && tk() > k()) text.setTextSize(Math.max(size * k(), size * tk() * max / w));
                text.setTextSize(text.getTextSize() * dev.ccnc.common.Lang.squeeze(text.measureText(s), max));
            }
            text.setColor(col);
            text.setTextAlign(a);
            c.drawText(s, x, y, text);
        }

        // ---- icons, drawn so they follow the theme ----
        private void strokeIcon(int col, float w) { icon.setColor(col); icon.setStyle(Paint.Style.STROKE); icon.setStrokeWidth(w); }

        private void rays(Canvas c, float x, float y, float r0, float r1) {
            for (int i = 0; i < 8; i++) {
                double a = Math.PI * i / 4;
                c.drawLine(x + (float) Math.cos(a) * r0, y + (float) Math.sin(a) * r0, x + (float) Math.cos(a) * r1, y + (float) Math.sin(a) * r1, icon);
            }
        }

        private void gearIcon(Canvas c, float x, float y, float s) {
            strokeIcon(ink(), s * 0.22f);
            c.drawCircle(x, y, s * 0.62f, icon);
            rays(c, x, y, s * 0.75f, s * 1.05f);
            c.drawCircle(x, y, s * 0.22f, icon);
        }

        private void pencilIcon(Canvas c, float x, float y, float s) {
            c.save();
            c.rotate(-45, x, y);
            strokeIcon(ink(), s * 0.16f);
            c.drawRoundRect(new RectF(x - s * 0.7f, y - s * 0.28f, x + s * 0.75f, y + s * 0.28f), s * 0.08f, s * 0.08f, icon);
            c.drawLine(x + s * 0.45f, y - s * 0.28f, x + s * 0.45f, y + s * 0.28f, icon);
            path.reset();
            path.moveTo(x - s * 0.7f, y - s * 0.28f); path.lineTo(x - s * 1.15f, y); path.lineTo(x - s * 0.7f, y + s * 0.28f);
            c.drawPath(path, icon);
            c.restore();
        }

        private void displayOffIcon(Canvas c, float x, float y, float s) {
            strokeIcon(ink(), s * 0.16f);
            c.drawRect(x - s * 1.1f, y - s * 0.75f, x + s * 1.1f, y + s * 0.75f, icon);
            c.drawLine(x - s * 0.7f, y + s * 0.75f, x + s * 0.9f, y - s * 0.95f, icon);
        }

        private final Path cut = new Path();

        /** A crescent: the disc, with a second disc cut out through a clip (no Path.op work per frame). */
        private void moonIcon(Canvas c, float x, float y, float s, int col) {
            c.save();
            cut.reset();
            cut.addCircle(x + s * 0.55f, y - s * 0.45f, s * 0.85f, Path.Direction.CW);
            c.clipPath(cut, android.graphics.Region.Op.DIFFERENCE);
            icon.setColor(col); icon.setStyle(Paint.Style.FILL);
            c.drawCircle(x, y, s, icon);
            c.restore();
        }

        private void sunIcon(Canvas c, float x, float y, float s, int col) {
            strokeIcon(col, s * 0.2f);
            c.drawCircle(x, y, s * 0.45f, icon);
            rays(c, x, y, s * 0.75f, s * 1.05f);
        }

        private void fanIcon(Canvas c, float x, float y, float s) {
            icon.setColor(ink()); icon.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 3; i++) {
                c.save();
                c.rotate(i * 120, x, y);
                c.drawOval(new RectF(x - s * 0.3f, y - s * 1.05f, x + s * 0.3f, y - s * 0.15f), icon);
                c.restore();
            }
            c.drawCircle(x, y, s * 0.18f, icon);
        }

        private void speakerIcon(Canvas c, float x, float y, float s, int col) {
            icon.setColor(col); icon.setStyle(Paint.Style.FILL);
            path.reset();
            path.moveTo(x - s, y - s * 0.4f); path.lineTo(x - s * 0.45f, y - s * 0.4f); path.lineTo(x + s * 0.15f, y - s * 0.95f);
            path.lineTo(x + s * 0.15f, y + s * 0.95f); path.lineTo(x - s * 0.45f, y + s * 0.4f); path.lineTo(x - s, y + s * 0.4f); path.close();
            c.drawPath(path, icon);
            strokeIcon(col, s * 0.16f);
            c.drawArc(new RectF(x - s * 0.2f, y - s * 0.6f, x + s * 0.8f, y + s * 0.6f), -50, 100, false, icon);
        }

        private void voiceIcon(Canvas c, float x, float y, float s, int col) {
            icon.setColor(col); icon.setStyle(Paint.Style.FILL);
            c.drawCircle(x - s * 0.25f, y, s * 0.75f, icon);
            strokeIcon(col, s * 0.15f);
            c.drawArc(new RectF(x + s * 0.2f, y - s * 0.55f, x + s * 1.0f, y + s * 0.55f), -50, 100, false, icon);
            c.drawArc(new RectF(x + s * 0.35f, y - s * 0.9f, x + s * 1.35f, y + s * 0.9f), -50, 100, false, icon);
        }

        private void bellIcon(Canvas c, float x, float y, float s, int col) {
            icon.setColor(col); icon.setStyle(Paint.Style.FILL);
            path.reset();
            path.moveTo(x - s * 0.8f, y + s * 0.55f);
            path.quadTo(x - s * 0.6f, y + s * 0.3f, x - s * 0.6f, y - s * 0.1f);
            path.quadTo(x - s * 0.6f, y - s * 0.85f, x, y - s * 0.9f);
            path.quadTo(x + s * 0.6f, y - s * 0.85f, x + s * 0.6f, y - s * 0.1f);
            path.quadTo(x + s * 0.6f, y + s * 0.3f, x + s * 0.8f, y + s * 0.55f);
            path.close();
            c.drawPath(path, icon);
            c.drawCircle(x, y + s * 0.8f, s * 0.2f, icon);
        }

        /** 0 previous, 1 play/pause, 2 next. */
        private void mediaIcon(Canvas c, float x, float y, float s, int which) {
            icon.setColor(ink()); icon.setStyle(Paint.Style.FILL);
            path.reset();
            if (which == 1) {
                boolean playing = playingNow();
                if (playing) { c.drawRect(x - s * 0.6f, y - s * 0.7f, x - s * 0.2f, y + s * 0.7f, icon); c.drawRect(x + s * 0.2f, y - s * 0.7f, x + s * 0.6f, y + s * 0.7f, icon); return; }
                path.moveTo(x - s * 0.5f, y - s * 0.75f); path.lineTo(x + s * 0.7f, y); path.lineTo(x - s * 0.5f, y + s * 0.75f); path.close();
            } else {
                float d = which == 0 ? -1 : 1;
                path.moveTo(x - d * s * 0.6f, y - s * 0.7f); path.lineTo(x + d * s * 0.4f, y); path.lineTo(x - d * s * 0.6f, y + s * 0.7f); path.close();
                c.drawRect(x + d * s * 0.45f - s * 0.12f, y - s * 0.7f, x + d * s * 0.45f + s * 0.12f, y + s * 0.7f, icon);
            }
            c.drawPath(path, icon);
        }

        // ---- touch ----
        private int drag = -1;          // slider being dragged: index into the page; kind in dragKind
        private String sliderW;
        private float downX, downY;
        private long lastSend, downAt;
        private boolean moved;
        // edit mode: the widget being moved
        private String dragW;
        private float dragX, dragY, grabX, grabY;
        private int edgeDir;
        private final Runnable longPress = new Runnable() { @Override public void run() {
            if (closing || editing || moved) return;
            String w = widgetAt(downX, downY);
            if (w == null) return;
            editing = true;
            refreshExt();
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            startMove(w, downX, downY);
            invalidate();
        } };
        private final Runnable edgeFlip = new Runnable() { @Override public void run() {
            if (dragW == null || edgeDir == 0) return;
            int to = page + edgeDir;
            if (to >= pages.size() && pages.size() < MAX_PAGES && edgeDir > 0) pages.add(new ArrayList<String>());   // a new page past the last
            if (to >= 0 && to < pages.size()) { removeEverywhere(dragW); toPage(to); }
            ui.postDelayed(this, 1100);
        } };

        private String widgetAt(float x, float y) {
            List<String> pg = cur();
            for (int i = 0; i < pg.size(); i++) { RectF t = slot(pg, i, 0); if (t != null && t.contains(x, y)) return pg.get(i); }
            return null;
        }

        private void startMove(String w, float x, float y) {
            List<String> pg = cur();
            RectF t = slot(pg, pg.indexOf(w), 0);
            if (t == null) return;
            dragW = w; dragX = x; dragY = y; grabX = x - t.left; grabY = y - t.top;
        }

        private void removeEverywhere(String w) { for (List<String> p : pages) p.remove(w); }

        /** Where the moved widget lands on this page: before the widget under the finger, or at the end. */
        private void dropMove() {
            String w = dragW;
            dragW = null;
            setEdgeDir(0);
            if (w == null) return;
            removeEverywhere(w);
            List<String> pg = cur();
            int at = pg.size();
            for (int i = 0; i < pg.size(); i++) {
                RectF t = slot(pg, i, 0);
                if (t != null && t.contains(dragX, dragY)) { at = dragX < t.centerX() || dragY < t.centerY() ? i : i + 1; break; }
            }
            pg.add(at, w);
            reflow(page);   // too full: the last ones that don't fit go to the next page
            invalidate();
        }

        private void setEdgeDir(int d) {
            if (d == edgeDir) return;
            edgeDir = d;
            ui.removeCallbacks(edgeFlip);
            if (d != 0) ui.postDelayed(edgeFlip, 600);
            invalidate();
        }

        private void finishEdit() {
            editing = false;
            for (int i = pages.size() - 1; i >= 0; i--) if (pages.get(i).isEmpty() && pages.size() > 1) pages.remove(i);
            page = Math.min(page, pages.size() - 1);
            savePages();
            bumpIdle();
            invalidate();
        }

        private final Paint shadow = new Paint();
        long frameT0;

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (closing) return true;
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { if (!editing) close(); return true; }   // a touch below the panel
            bumpIdle();
            float x = e.getX(), y = e.getY(), k = k();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = x; downY = y; downAt = System.currentTimeMillis(); moved = false; drag = -1; sliderW = null;
                    addDrag = editing && anyUnused() && addArea().contains(x, y);
                    addFrom = addScroll;
                    if (editing) {
                        String w = widgetAt(x, y);
                        if (w != null && !touch(badge(slot(cur(), cur().indexOf(w), 0))).contains(x, y)) startMove(w, x, y);
                        return true;
                    }
                    for (String w : cur()) {
                        RectF t = slot(cur(), cur().indexOf(w), 0);
                        if (t != null && (W_ILLUM.equals(w) || W_GUIDE.equals(w) || W_BEEPS.equals(w)) && touch(bar(t)).contains(x, y)) { sliderW = w; dragTo(x, false); return true; }
                    }
                    ui.postDelayed(longPress, 600);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(x - downX) > 12 * dp || Math.abs(y - downY) > 12 * dp) { moved = true; ui.removeCallbacks(longPress); }
                    if (addDrag) { if (moved) { addScroll = addFrom + (downX - x) / k; invalidate(); } return true; }
                    if (dragW != null) {
                        dragX = x; dragY = y;
                        RectF p = panelR();
                        setEdgeDir(x > p.right - 60 * k ? 1 : x < p.left + 60 * k ? -1 : 0);
                        invalidate();
                        return true;
                    }
                    if (sliderW != null) { dragTo(x, false); return true; }
                    if (!editing && y - downY < -60 * dp && Math.abs(y - downY) > Math.abs(x - downX)) close();   // swipe up
                    return true;
                case MotionEvent.ACTION_UP:
                    ui.removeCallbacks(longPress);
                    if (dragW != null) { if (moved) dropMove(); else { dragW = null; setEdgeDir(0); tapEdit(x, y); } return true; }
                    if (sliderW != null) { dragTo(x, true); sliderW = null; return true; }
                    if (addDrag && moved) return true;   // the chips were scrolled
                    if (Math.abs(x - downX) > 80 * dp && Math.abs(x - downX) > Math.abs(y - downY)) { toPage(page + (x < downX ? 1 : -1)); return true; }
                    if (moved) return true;
                    if (editing) tapEdit(x, y); else tap(x, y);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    ui.removeCallbacks(longPress); dragW = null; sliderW = null; setEdgeDir(0); invalidate();
                    return true;
            }
            return true;
        }

        private void tapEdit(float x, float y) {
            if (touch(done()).contains(x, y)) { finishEdit(); return; }
            List<String> pg = cur();
            for (int i = 0; i < pg.size(); i++) {
                RectF t = slot(pg, i, 0);
                if (t != null && sizes(pg.get(i)).length > 1 && touch(handle(t)).contains(x, y)) { nextSize(pg.get(i)); return; }
            }
            for (int i = 0; i < pg.size(); i++) {
                RectF t = slot(pg, i, 0);
                if (t != null && touch(badge(t)).contains(x, y)) { pg.remove(i); invalidate(); return; }
            }
            for (int i = 0; i < addBoxes.size(); i++) {
                if (!touch(addBoxes.get(i)).contains(x, y) || !addArea().contains(x, y)) continue;
                String w = addIds.get(i);
                if (W_AMBIENT.equals(w)) startAmbient();   // added now: its feed wasn't started when the panel opened
                if (W_BATTERY.equals(w)) startBattery();
                List<String> into = cur();
                into.add(w);
                if (!fits(into)) {
                    into.remove(w);
                    boolean placed = false;
                    for (List<String> p : pages) { p.add(w); if (fits(p)) { placed = true; break; } p.remove(w); }
                    if (!placed && pages.size() < MAX_PAGES) { List<String> n = new ArrayList<String>(); n.add(w); pages.add(n); }
                }
                if (ext(w)) startExt();
                invalidate();
                return;
            }
        }

        /** Steps a widget to its next size; one that wouldn't fit even alone on a page keeps its size. */
        private void nextSize(String w) {
            int[] opts = sizes(w);
            int now = rows(w), next = opts[0];
            for (int i = 0; i < opts.length; i++) if (opts[i] == now) next = opts[(i + 1) % opts.length];
            size.put(w, next);
            // The resized widget stays here; the others make room, latest first, moving to the first later page
            // with space (a new one if needed). Only if nothing else can move does it keep its size.
            List<String> pg = cur();
            List<String[]> moved = new ArrayList<String[]>();
            while (!fits(pg)) {
                int j = pg.size() - 1;
                while (j >= 0 && pg.get(j).equals(w)) j--;
                if (j < 0) break;
                String o = pg.remove(j);
                int to = placeAfter(page, o);
                if (to < 0) { pg.add(j, o); break; }
                moved.add(new String[]{o, String.valueOf(to)});
            }
            if (!fits(pg)) {   // undo: back to the old size, the others back where they were
                size.put(w, now);
                for (int i = moved.size() - 1; i >= 0; i--) { pages.get(Integer.parseInt(moved.get(i)[1])).remove(moved.get(i)[0]); pg.add(moved.get(i)[0]); }
                reflow(page);
            }
            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            invalidate();
        }

        /** Puts o on the first page after p where it fits (at its start), or on a new page; its index, or -1. */
        private int placeAfter(int p, String o) {
            for (int q = p + 1; q < pages.size(); q++) {
                pages.get(q).add(0, o);
                if (fits(pages.get(q))) return q;
                pages.get(q).remove(0);
            }
            if (pages.size() >= MAX_PAGES) return -1;
            List<String> n = new ArrayList<String>();
            n.add(o);
            pages.add(n);
            return pages.size() - 1;
        }

        private void dragTo(float x, boolean done) {
            List<String> pg = cur();
            RectF t = slot(pg, pg.indexOf(sliderW), 0);
            if (t == null) return;
            RectF s = bar(t);
            float f = Math.max(0, Math.min(1, (x - s.left - 35 * k()) / Math.max(1, s.width() - 70 * k())));
            final String which = sliderW;
            final int v;
            if (W_ILLUM.equals(which)) { bright = Math.round(brightMin + f * (100 - brightMin)); v = bright; }
            else if (W_GUIDE.equals(which)) { navi = Math.round(f * naviMax); v = navi; if (v > 0) naviBefore = v; }
            else { naviFx = Math.round(f * fxMax); v = naviFx; if (v > 0) fxBefore = v; }
            invalidate();
            long now = System.currentTimeMillis();
            if (!done && now - lastSend < 150) return;    // the car is told while dragging, ~7 times a second
            lastSend = now;
            send(new Runnable() { @Override public void run() {
                if (W_ILLUM.equals(which)) QuickCar.setBrightness(ctx, v);
                else QuickCar.setVolume(ctx, W_GUIDE.equals(which) ? QuickCar.NAVI : QuickCar.NAVI_FX, v);
            } });
        }

        private void tap(float x, float y) {
            if (!panelR().contains(x, y)) { close(); return; }
            RectF h = header();
            if (touch(gear()).contains(x, y)) { closeThen(new Runnable() { @Override public void run() { launch("dev.ccnc.settings", null); } }); return; }
            if (touch(pencil()).contains(x, y)) { editing = true; ui.removeCallbacks(idle); refreshExt(); invalidate(); return; }
            if (h.contains(x, y) && x < h.left + 400 * k()) { close(); return; }
            List<String> pg = cur();
            for (int i = 0; i < pg.size(); i++) {
                RectF t = slot(pg, i, 0);
                if (t != null && t.contains(x, y)) { tapWidget(pg.get(i), t, x, y); return; }
            }
        }

        private void tapWidget(String w, RectF t, float x, float y) {
            if (W_DISPLAY.equals(w)) { closeThen(new Runnable() { @Override public void run() { send(new Runnable() { @Override public void run() { QuickCar.displayOff(ctx); } }); } }); }
            else if (W_ILLUM.equals(w) && touch(btn(t)).contains(x, y)) {
                auto = !auto; final boolean a = auto; invalidate();
                send(new Runnable() { @Override public void run() { QuickCar.setBrightnessAuto(ctx, a); } });
            } else if (W_GUIDE.equals(w) && touch(btn(t)).contains(x, y)) {
                navi = navi == 0 ? naviBefore : 0; final int v = navi; invalidate();
                send(new Runnable() { @Override public void run() { QuickCar.setVolume(ctx, QuickCar.NAVI, v); } });
            } else if (W_BEEPS.equals(w) && touch(btn(t)).contains(x, y)) {
                naviFx = naviFx == 0 ? fxBefore : 0; final int v = naviFx; invalidate();
                send(new Runnable() { @Override public void run() { QuickCar.setVolume(ctx, QuickCar.NAVI_FX, v); } });
            } else if (W_MEMO.equals(w)) { closeThen(new Runnable() { @Override public void run() { launch("dev.ccnc.voicememo", "record"); } }); }
            else if (W_QUIET.equals(w)) {
                quiet = !quiet; final boolean q = quiet; invalidate();
                send(new Runnable() { @Override public void run() { QuickCar.setQuiet(ctx, q); } });
            } else if (W_MEDIA.equals(w)) {
                for (int i = 0; i < 3; i++) if (touch(mediaBtn(t, i)).contains(x, y)) { media(i); return; }
                closeThen(new Runnable() { @Override public void run() { launch("dev.ccnc.media", null); } });
            } else if (W_PROFILES.equals(w)) {
                for (int i = 0; i < 3; i++) if (touch(profileBtn(t, i)).contains(x, y) && i != activeProfile) {
                    final int id = i;
                    closeThen(new Runnable() { @Override public void run() { Profiles.switchTo(ctx, id, null); } });
                    return;
                }
            } else if (W_DAYNIGHT.equals(w)) { dayNight(); }
            else if (W_WEATHER.equals(w)) { closeThen(new Runnable() { @Override public void run() { launch("dev.ccnc.weather", null); } }); }
            // Climate starts at once: it opens under the panel while the panel slides away (it waited the 260 ms after).
            else if (W_CLIMATE.equals(w)) { close(); launch("dev.ccnc.climate", null); }
            else if (ext(w)) tapExt(w, t, x, y);
            else if (W_BATTERY.equals(w)) { if (battery == null) startBattery(); battery.tap(); }
            else if (W_AMBIENT.equals(w) && ambient != null) {
                int r = rows(w);
                if (r == 1) { int next = ambient.nextKey(); if (next >= 0) ambient.select(next); return; }
                List<QuickAmbient.Option> opts = ambient.options;
                for (int i = 0; i < opts.size(); i++) {
                    RectF b = ambientBtn(t, r, i, opts.size());
                    if (r == 2) b.inset(-6 * k(), -6 * k());   // a little more than the dot itself
                    if (!b.contains(x, y)) continue;
                    // A custom colour: switch to the saved one, and open the settings, where it's chosen.
                    if (opts.get(i).custom()) {
                        ambient.select(opts.get(i).key);
                        closeThen(new Runnable() { @Override public void run() { openAmbientSettings(); } });
                        return;
                    }
                    ambient.select(opts.get(i).key);
                    return;
                }
            }
        }

        /** 0 previous, 1 play/pause, 2 next: the car's own seek keys; play/pause through Bluetooth or a media key. */
        private boolean playOverride;
        private long overrideUntil;

        /** Playing, as the button shows it: just after a tap, what the tap asked for (the feed takes a moment). */
        private boolean playingNow() {
            if (android.os.SystemClock.uptimeMillis() < overrideUntil) return playOverride;
            return np != null && np.playing();
        }

        private void media(final int which) {
            if (which == 1) {
                playOverride = !playingNow();
                overrideUntil = android.os.SystemClock.uptimeMillis() + 2500;
                invalidate();
                ui.postDelayed(new Runnable() { @Override public void run() { invalidate(); } }, 2600);
            }
            final String action = np == null || np.action == null ? "" : np.action;
            send(new Runnable() { @Override public void run() { mediaKey(ctx, action, which); } });
        }

        /** Day (the light theme) and back to this profile's dark theme. */
        private void dayNight() {
            SharedPreferences p = HomePrefs.get(ctx);
            String now = Theme.savedId(ctx);
            boolean isLight = Palette.LIGHT;
            String to;
            if (isLight) to = p.getString("quick_dark_theme", "nebula");
            else { p.edit().putString("quick_dark_theme", now).apply(); to = "day"; }
            Theme.save(ctx, to);
            dev.ccnc.common.Themes.apply(ctx);
            HomeActivity.themeChanged();
            invalidate();
        }
    }

    private static final java.util.concurrent.ExecutorService work = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Car calls, in order, off the UI thread. */
    private static void send(Runnable r) { work.execute(r); }

    /** ccNC Setup's Vehicle settings on the Lights tab, where the custom ambient colour is set. */
    private void openAmbientSettings() {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage("dev.ccnc.settings");
            if (i == null) return;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.putExtra("open", "com.android.vehiclesettings.VehicleSetting");
            i.putExtra("tab_title", "Lights");
            ctx.startActivity(i);
        } catch (Throwable t) { Log.w(TAG, "ambient settings", t); }
    }

    private void launch(String pkg, String flag) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (flag != null) i.putExtra(flag, true);
            ctx.startActivity(i);
        } catch (Throwable t) { Log.w(TAG, "launch " + pkg, t); }
    }
}
