package dev.ccnc.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class HomeActivity extends Activity implements CardView.Listener, WelcomePage.Listener {

    private Typeface bold, regular;
    private float dp;
    private AppRepo repo;
    private WeatherClient weather;
    private PhoneInfo phone;
    private WelcomePage welcome;
    private ChromeViews.PageTray tray;
    private int dragChip = -1;     // page chip the dragged card is over, or -1
    private Projection.State proj = new Projection.State(false, false, false);
    private boolean demo;
    private List<AppRepo.Entry> entries = new ArrayList<AppRepo.Entry>();

    private FrameLayout root;
    /** The stock Valet Mode state and ccNC's valet face over Home while it is on. */
    private Valet valet;
    private ValetView valetView;
    private Intro intro;   // Restart / Welcome / What's New screens
    private ChromeViews.TopBar topBar;
    private Pager pager;
    private LinearLayout strip;
    private ChromeViews.PageIndicator indicator;
    private int builtW = -1, builtH = -1;
    private boolean builtKia;   // the card style the pages were built in
    private Object profileWatch;        // follows profile switches for the welcome greeting
    private boolean landing;            // page 0 is the welcome page
    private View profileChip;           // top-left profile chip, on every page
    /** Hidden apps: in edit mode their cards follow the other apps (greyed, crossed-out eye; tap to show again). */
    private List<AppRepo.Entry> hiddenEntries = new ArrayList<AppRepo.Entry>();
    private final List<CardView> hiddenCards = new ArrayList<CardView>();
    /** The welcome page's cards not on the app pages: offered by Add Widget in edit mode, not among the hidden apps. */
    private List<AppRepo.Entry> hiddenWidgets = new ArrayList<AppRepo.Entry>();
    private dev.ccnc.common.Popup widgetPopup;   // Add Widget's list, closed with edit mode and Home
    private CardChooser cardChooser;   // closed when Home is left: its widgets are read while it's open
    private boolean resumed;

    // Edit/drag state.
    private boolean editing, dragging;
    private String dragKey;
    private CardView dragCard;          // the view for dragKey (re-found if the pages are ever rebuilt mid-drag)
    private float grabDX, grabDY;       // finger offset from the dragged card's top-left
    private float lastRawX, lastRawY;   // last finger position: re-pins the card when the page scrolls under a still finger
    private boolean dragNeedsAnchor;    // long-press grab: anchor on the first MOVE
    private boolean orderDirty;         // the order changed during this drag: saved once, on drop
    private int cardSide, cardW, cardStep; // slot geometry: page side margin, card width, cardW + gap
    private int edgeDir;                // -1 / 1 while the finger rests in an edge zone, else 0
    private int aimIndex = -1;          // slot of the card the dragged one is held over the middle of, or -1
    private FrameLayout cardLayer;      // every card, on one wide layer spanning all the card pages
    private final Map<String, CardView> cardByKey = new HashMap<String, CardView>();
    private final int[] loc = new int[2];
    private final Handler handler = new Handler();
    private static final android.view.animation.Interpolator EASE = new android.view.animation.DecelerateInterpolator(1.6f);
    private View editChrome;            // "Done" pill + hint, shown in edit mode
    private TextView editHint, editDone, editWelcome, editReset, editWidget; // restyled by styleEditChrome() on a theme change
    private FrameLayout.LayoutParams pagerLp;

    private final BroadcastReceiver clock = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            topBar.refresh();
            if (welcome != null) welcome.invalidate();
            refreshTheme(); // Auto: the clock decides where the car can't (DayNight)
        }
    };

    /** KitKat can pause Home twice without a resume between (after a profile switch's recreate): unregister once. */
    private boolean clockOn;

    /**
     * Apps added or removed, a phone connecting or leaving. Behind another app: one reload when Home is seen again.
     * In front: one reload for a burst (the car sends the projection broadcasts in pairs).
     */
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (i.getData() != null && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false) || Intent.ACTION_PACKAGE_ADDED.equals(i.getAction())) refreshExt(false);
            if (!shown) { reloadOnShow = true; return; }
            handler.removeCallbacks(reloadSoon);
            handler.postDelayed(reloadSoon, 500);
        }
    };
    private final Runnable reloadSoon = new Runnable() {
        @Override public void run() { if (shown) reload(); else reloadOnShow = true; }
    };
    private boolean shown, reloadOnShow;

    @Override protected void onStart() {
        super.onStart();
        shown = true;
        if (reloadOnShow) { reloadOnShow = false; reload(); }
    }

    @Override protected void onStop() {
        shown = false;
        super.onStop();
    }

    private static java.lang.ref.WeakReference<HomeActivity> live;

    /** Quick Control changed the theme (Day/Night): Home redraws in it straight away. */
    static void themeChanged() {
        final HomeActivity a = live == null ? null : live.get();
        if (a != null) a.runOnUiThread(new Runnable() { @Override public void run() { a.refreshTheme(); } });
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        final android.content.Context tidy = getApplicationContext();
        new Thread(new Runnable() { @Override public void run() { try { ThemeVideo.tidy(tidy); } catch (Throwable ignored) { } } }, "ccncThemeTidy").start();
        live = new java.lang.ref.WeakReference<HomeActivity>(this);
        dev.ccnc.common.Fonts.refresh(this);   // Setup's Font choice, before any view is made
        dev.ccnc.common.DayNight.init(this);   // the Auto theme asks the car for day or night
        UninstallCleanup.run(this);   // after an uninstall + restart: removes Climate and Home (see the class)
        try { registerReceiver(popupActive, new android.content.IntentFilter(POPUP_ACTIVE)); } catch (Throwable ignored) { }
        StartupProfile.run(this);     // default profile / auto-advance on the start-up profile screen
        QuickControl.install(this);   // swipe down from the top edge, over any app
        CamLaunch.install(this);      // ccNC Camera at once when stock asks, even while broadcasts queue after start-up
        ClimateWarm.install(this);    // ccNC Climate loaded ahead of the climate and seat buttons
        CarPlayFeed.get(this).start();   // route guidance, calls and phone status from CarPlay
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        dp = getResources().getDisplayMetrics().density;
        repo = new AppRepo(this);
        String forced = getIntent().getStringExtra("theme"); // preview: am start ... --es theme ocean
        if (forced != null) Theme.save(this, forced);
        Theme.loadAccent(this);
        Theme.current = Theme.resolve(this, Theme.savedId(this));
        applySharedPalette(); // before the app list loads: a theme pack's icons replace the built-in ones
        demo = getIntent().getBooleanExtra("demo", false);
        weather = new WeatherClient(this, new WeatherClient.Listener() {
            @Override public void onWeather(String subtitle) { applyWeather(subtitle); }
        });
        phone = new PhoneInfo(this, new PhoneInfo.Listener() {
            @Override public void onPhoneChanged() { updatePhone(); }
        });
        loadFonts();
        welcome = new WelcomePage(this, bold, regular, this);
        wide = new WideCards(this, bold, regular);
        // The welcome page's cards on the app pages: drawn by the welcome page, redrawn with its data.
        welcome.onData = new Runnable() { @Override public void run() {
            for (CardView v : cardByKey.values()) if (v.entry.widget != null) v.invalidate();
        } };
        CardView.widgets = new CardView.WidgetDrawer() {
            @Override public void draw(android.graphics.Canvas c, android.graphics.RectF r, CardView v, boolean down) {
                if (WideCards.is(v.entry.widget)) wide.draw(c, r, v.entry.widget, down ? wide.hit(v.entry.widget, r, v.downX(), v.downY()) : -1);
                else welcome.drawCard(c, r, widgetShown(v.entry), -1, down);
            }
        };
        loadSlots();

        root = new FrameLayout(this);
        root.addView(new ChromeViews.Background(this), match());

        topBar = new ChromeViews.TopBar(this, bold, regular);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(64));
        root.addView(topBar, tp);
        // Top left: the active profile (photo + name), as in every ccNC top bar. Tap: ccNC Profile.
        FrameLayout.LayoutParams chip = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(64), Gravity.TOP | Gravity.LEFT);
        chip.leftMargin = px(20);
        // On every page, the welcome page included (the start-up chooser's profile lands here).
        profileChip = new dev.ccnc.common.ProfileChip(this);
        root.addView(profileChip, chip);

        pager = new Pager(this);
        strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        pager.addView(strip, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams pp = match();
        pp.topMargin = px(80);
        pp.bottomMargin = px(60);
        pagerLp = pp;
        root.addView(pager, pp);

        indicator = new ChromeViews.PageIndicator(this);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(20), Gravity.BOTTOM);
        ip.bottomMargin = px(22);
        root.addView(indicator, ip);

        // Edit-mode chrome: hint + Done pill, top right, hidden until long-press.
        TextView done = new TextView(this);
        done.setText(dev.ccnc.common.Lang.part("Done"));
        done.setTextSize(15f);
        done.setTypeface(bold);
        done.setTextColor(0xFF10161C);
        done.setGravity(Gravity.CENTER);
        int padH = px(20), padV = px(10);
        done.setPadding(padH, padV, padH, padV);
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(px(20));
        pill.setColor(Theme.current.accent());
        done.setBackground(pill);
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { exitEditMode(); }
        });

        TextView hint = new TextView(this);
        hint.setText(dev.ccnc.common.Lang.part("Drag to Rearrange"));
        hint.setTextSize(14f);
        hint.setTypeface(regular);
        editHint = hint;
        editDone = done;

        LinearLayout chrome = new LinearLayout(this);
        chrome.setOrientation(LinearLayout.HORIZONTAL);
        chrome.setGravity(Gravity.CENTER_VERTICAL);
        chrome.addView(hint, new LinearLayout.LayoutParams(-2, -2));
        // Page chips in the middle: tap to go to a page, drop a dragged card on one to move it there.
        chrome.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        tray = new ChromeViews.PageTray(this, bold, new ChromeViews.PageTray.Listener() {
            @Override public void onChip(int page) { pager.toPage(page + (landing ? 1 : 0), true); }
        });
        chrome.addView(tray, new LinearLayout.LayoutParams(-2, -2));
        // Spacer pushes Done to the right edge of the toolbar row.
        chrome.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        // Add Widget, Welcome Page and Reset Layout: the edit-mode toolbar (no long-press menus). Hidden apps show as
        // cards after the other apps while editing, so they need no button.
        final TextView widgetBtn = outlinePill("Add Widget");
        widgetBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { chooseWidget(); }
        });
        final TextView resetBtn = outlinePill("Reset Layout");
        resetBtn.setOnClickListener(new View.OnClickListener() {
            long armed;
            @Override public void onClick(View v) {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - armed > 3000) {       // first tap arms it for 3 s
                    armed = now;
                    resetBtn.setText(dev.ccnc.common.Lang.part("Tap Again to Reset"));
                    resetBtn.postDelayed(new Runnable() { @Override public void run() { resetBtn.setText(dev.ccnc.common.Lang.part("Reset Layout")); } }, 3000);
                    return;
                }
                armed = 0;
                resetBtn.setText(dev.ccnc.common.Lang.part("Reset Layout"));
                repo.reset();
                reload();
            }
        });
        final TextView welcomeBtn = outlinePill(welcomeEnabled() ? "Hide Welcome" : "Show Welcome");
        editReset = resetBtn;
        editWelcome = welcomeBtn;
        editWidget = widgetBtn;
        styleEditChrome();
        welcomeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = !welcomeEnabled();
                HomePrefs.get(HomeActivity.this).edit().putBoolean("welcome_page", on).apply();
                welcomeBtn.setText(dev.ccnc.common.Lang.part(on ? "Hide Welcome" : "Show Welcome"));
                builtW = -1;
                buildPages();
                pager.post(new Runnable() { @Override public void run() { pager.toPage(landing ? 1 : 0, false); } });
            }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.rightMargin = px(12);
        chrome.addView(widgetBtn, new LinearLayout.LayoutParams(bp));
        chrome.addView(welcomeBtn, bp);
        chrome.addView(resetBtn, new LinearLayout.LayoutParams(bp));
        chrome.addView(done, new LinearLayout.LayoutParams(-2, -2));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        cl.setMargins(px(28), px(76), px(28), 0);
        editChrome = chrome;
        editChrome.setVisibility(View.GONE);
        root.addView(editChrome, cl);

        pager.setListener(new Pager.Listener() {
            @Override public void onPagePosition(float p) {
                indicator.setPosition(p); updateTray(); topBar.setClockAlpha(landing ? p : 1f);
                if (dragging) onPagerMovedInDrag();
                if (pager.page() != mapPage) { mapPage = pager.page(); updateMap(); }   // not at every step of a swipe: it asks the package manager
            }
        });
        pager.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                // Only a new width needs new pages. The height changes whenever edit mode adds or removes its
                // toolbar row, and the cards (MATCH_PARENT) follow that by themselves: rebuilding there threw away
                // the card that had just been picked up.
                if (r - l != builtW) v.post(new Runnable() {
                    @Override public void run() { buildPages(); }
                });
                else builtH = b - t;
            }
        });

        setContentView(root);
        intro = new Intro(this, root, bold, regular);

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(packages, pf);
        // Phone connects / disconnects: swap the projection card.
        IntentFilter mf = new IntentFilter(Projection.ACTION_MODE_AVAILABLE);
        mf.addAction(Projection.ACTION_PP_STATUS);
        registerReceiver(packages, mf);

        reload();
        valet = new Valet(this, new Valet.Listener() {
            @Override public void onValet(Valet.Mode m) { showValet(m); }
        });
        valet.start();
        dev.ccnc.common.StartupHold.run("extList", new Runnable() { @Override public void run() { refreshExt(false); } });
        dev.ccnc.common.StartupHold.run("phone", new Runnable() { @Override public void run() { phone.start(); } });
        handleExtras(getIntent());
    }

    /** From ccNC Settings: {@code --ez themes true} opens the theme picker. */
    private void handleExtras(Intent i) {
        String st = i == null ? null : i.getStringExtra("stack"); // preview: --es stack "frontKey|backKey"
        if (st != null) {
            i.removeExtra("stack");
            List<String[]> l = repo.stacks();
            String[] k = st.split("\\|");
            if (k.length == 2) { l.add(k); repo.saveStacks(l); reload(); }
        }
        String th = i == null ? null : i.getStringExtra("theme"); // preview: am start ... --es theme day (Home already running)
        if (th != null) {
            i.removeExtra("theme");
            Theme.save(this, th);
            refreshTheme();
        }
        if (i != null && i.getBooleanExtra("themes", false)) {
            i.removeExtra("themes");
            root.post(new Runnable() { @Override public void run() { if (valetView == null) showThemes(); } });
        }
    }

    /**
     * Theme and Home layout are per profile (HomePrefs). When the car switched profile, Home is rebuilt with that
     * profile's; at start-up, once ccNC's chooser has gone (StartupHold), so its hand-over isn't interrupted.
     */
    private void checkProfile() {
        int before = HomePrefs.profile;
        int now = HomePrefs.refresh(this);
        if (before == -2 || before == now) return;
        android.util.Log.i("ccncHome", "profile " + before + " -> " + now + ": that profile's theme and layout");
        dev.ccnc.common.StartupHold.run("profileLayout", new Runnable() { @Override public void run() {
            if (!isFinishing()) recreate();
        } });
    }

    @Override protected void onResume() {
        super.onResume();
        if (valet != null) valet.refresh(null);   // a VALET_ON/OFF sent while Home wasn't running
        checkProfile();
        rescueSeatPopup();
        if (splitHider == null) splitHider = new SplitScreenHider(this);
        splitHider.apply();
        // Held while the car's start-up screen (and ccNC's chooser) is up: see dev.ccnc.common.StartupHold.
        dev.ccnc.common.StartupHold.run("volumeOsd", new Runnable() { @Override public void run() {
            startService(new android.content.Intent(HomeActivity.this, VolumeOsdService.class));
        } });
        // resumed first: StartupHold.run runs the work at once when nothing is held, and with resumed still false
        // the welcome card's now-playing reader never started again after Home was left (it showed only the phone).
        resumed = true;
        MapHost.changed = mapChanged;
        CarPlayFeed.get(this).addListener(routeChanged);
        dev.ccnc.common.StartupHold.run("map", new Runnable() { @Override public void run() { mapReady = true; updateMap(); } });
        if (nowPlaying == null) nowPlaying = new NowPlaying(this, new NowPlaying.Listener() {
            @Override public void onNowPlaying(NowPlaying n) { applyNowPlaying(n); }
        });
        dev.ccnc.common.StartupHold.run("nowPlaying", new Runnable() { @Override public void run() {
            if (resumed) nowPlaying.start();
        } });
        dev.ccnc.common.StartupHold.run("intro", new Runnable() { @Override public void run() {
            if (resumed && valetView == null) intro.resume();
        } });
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_LOCALE_CHANGED);
        f.addAction("android.bluetooth.adapter.action.STATE_CHANGED");
        if (!clockOn) { registerReceiver(clock, f); clockOn = true; }
        topBar.refresh();
        refreshTheme();
        handler.removeCallbacks(dayNightTick);
        handler.postDelayed(dayNightTick, DAY_NIGHT_MS);
        welcome.setDriver(demo ? "Jacob" : driverName());
        refreshSlots();
        if (profileWatch == null) profileWatch = dev.ccnc.common.Profiles.watch(this, new dev.ccnc.common.Profiles.Listener() {
            @Override public void onProfilesChanged() {
                checkProfile();
                welcome.setDriver(demo ? "Jacob" : driverName());
                if (!dev.ccnc.common.StartupHold.holding()) dev.ccnc.common.ProfileCache.refresh(HomeActivity.this);   // the start-up chooser's copy
            }
        });
        dev.ccnc.common.StartupHold.run("weather", new Runnable() { @Override public void run() { weather.start(); } });
        if (getIntent().getBooleanExtra("diag", false)) {
            getIntent().removeExtra("diag");
            weather.logDiagnostics();
            android.util.Log.i(WeatherClient.TAG, "diag: phone carplay=" + phone.name(true) + " other=" + phone.name(false));
            for (AppRepo.Entry e : repo.load(true)) {
                android.util.Log.i(WeatherClient.TAG, "diag: app " + e.component.flattenToShortString()
                        + " label=\"" + e.label + "\" kind=" + e.kind);
            }
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (dragging) onDragEnd(false); // the rest of the gesture may never arrive: put the card down and save
        evHandler.removeCallbacks(evTick);
        handler.removeCallbacks(dayNightTick);
        if (nowPlaying != null) nowPlaying.stop();
        resumed = false;
        CarPlayFeed.get(this).removeListener(routeChanged);
        updateMap();   // the surface goes back before another app is in front
        if (cardChooser != null) { cardChooser.dismiss(); cardChooser = null; }
        showExt();
        intro.pause();
        if (clockOn) { clockOn = false; try { unregisterReceiver(clock); } catch (IllegalArgumentException ignored) { } }
    }

    @Override protected void onDestroy() {
        if (valet != null) valet.stop();
        if (MapHost.changed == mapChanged) MapHost.changed = null;
        closeWidgetPopup();
        try { unregisterReceiver(popupActive); } catch (Throwable ignored) { }
        evHandler.removeCallbacksAndMessages(null);
        dev.ccnc.common.Profiles.unwatch(this, profileWatch);
        profileWatch = null;
        try { unregisterReceiver(packages); } catch (IllegalArgumentException ignored) { }
        weather.stop();
        phone.stop();
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleExtras(intent);
        // Home pressed while already home: leave edit mode and go back to the first page, as ccNC does.
        if (resumed && Intent.ACTION_MAIN.equals(intent.getAction())) {
            if (editing) exitEditMode();
            pager.toPage(0, true);
        }
    }

    /** Preview: --ez projection false shows the phone as not connected. */
    private boolean demoConnected() { return getIntent().getBooleanExtra("projection", true); }

    private void reload() {
        if (orderDirty) { repo.saveOrder(entries); orderDirty = false; } // mid-drag (package change): keep the order so far
        entries = demo ? AppRepo.demo(this, demoConnected()) : repo.load(false);
        repo.applyStacks(entries);
        hiddenEntries = new ArrayList<AppRepo.Entry>();
        hiddenWidgets = new ArrayList<AppRepo.Entry>();
        if (!demo) {
            java.util.Set<String> shown = new java.util.HashSet<String>();
            for (AppRepo.Entry e : entries) { shown.add(e.key()); if (e.stackBack != null) shown.add(e.stackBack.key()); }
            for (AppRepo.Entry e : repo.load(true)) {
                if (shown.contains(e.key())) continue;
                if (e.widget != null) { hiddenWidgets.add(e); continue; }
                if (stockReplaced(e.key())) continue;
                e.hiddenApp = true;
                hiddenEntries.add(e);
            }
        }
        if (editWidget != null) editWidget.setVisibility(hiddenWidgets.isEmpty() ? View.GONE : View.VISIBLE);
        proj = demo ? new Projection.State(true, demoConnected(), false) : Projection.read(this);
        setWeatherSubtitle(weather.cached());
        updateWelcomeWeather();
        updatePhone();
        if (nowPlaying != null) streamingCard(nowPlaying);
        builtW = -1;
        buildPages();
        refreshSlots();   // a battery or trip card on the app pages needs the car's data too
    }

    private boolean welcomeEnabled() {
        return HomePrefs.get(this).getBoolean("welcome_page", true);
    }

    private void updateWelcomeWeather() {
        String[] d = weather.details();
        android.graphics.Bitmap icon = weather.icon();
        if (demo && d[1].isEmpty()) {
            d = new String[]{"Few Clouds", "12\u00b0C", "Seoul"};
            icon = dev.ccnc.common.Art.weather(this, "few_clouds_day");
        }
        if (icon == null) icon = dev.ccnc.common.Art.icon(this, "weather"); // no condition yet: the app icon
        else icon = dev.ccnc.common.Art.ink(icon); // light themes: white line art in dark ink, like the Weather app
        welcome.setWeather(icon, d[0], d[1], d[2]);
        mapPlace = d[2];
        updateMapText();
    }

    /**
     * Connected phone: the CarPlay / Android Auto card shows its name (or "Connected"),
     * and the welcome page's phone widget follows.
     */
    /**
     * Name of the active user profile (UserProfileManager, by reflection) for the greeting; null when
     * the unit has no such service or the profile still has its default name ("Driver 1", "Guest"...).
     * Only the first word is used.
     */
    private String driverName() {
        try {
            Class<?> c = Class.forName("com.hkmc.userprofile.UserProfileManager");
            Object m = c.getConstructor(android.content.Context.class).newInstance(this);
            int active = ((Number) c.getMethod("getUserType").invoke(m)).intValue();
            String n = (String) c.getMethod("getUserName", int.class).invoke(m, active);
            android.util.Log.i("ccncHome", "profile " + active + " name=" + n);
            if (n == null) return null;
            n = n.trim();
            if (n.isEmpty() || n.matches("(?i)(guest|driver|user|profile)\\s*\\d*")) return null;
            int sp = n.indexOf(' ');
            return sp > 0 ? n.substring(0, sp) : n;
        } catch (Throwable t) {
            return null;
        }
    }

    private Iap2NowPlaying cpNowPlaying;
    private SplitScreenHider splitHider;
    private NowPlaying nowPlaying;

    /** The welcome page's phone widget shows what the connected phone is playing. */
    private void applyNowPlaying(NowPlaying n) {
        boolean show = n.valid && n.title != null && n.fromPhone();
        welcome.setNowPlaying(show ? n.title : null, show ? n.artist : null, show ? n.art : null, n.playing());
        streamingCard(n);
        if (wide.setMedia(n)) redrawWide(WideCards.MEDIA);
    }

    /** The music streaming app's own card names the Melon or Genie song under its label. */
    private void streamingCard(NowPlaying n) {
        final String line = n == null || !n.valid || n.title == null || !n.fromStreaming() ? null
                : n.artist == null ? n.title : n.title + "\n" + n.artist;
        for (AppRepo.Entry e : entries)
            if (STREAMING_PKG.equals(e.component.getPackageName())) {
                if (android.text.TextUtils.equals(e.subtitle, line)) return;
                e.subtitle = line;
                forEachCard(new CardOp() {
                    @Override public void apply(CardView c) { if (STREAMING_PKG.equals(c.entry.component.getPackageName())) c.invalidate(); }
                });
                return;
            }
    }
    private static final String STREAMING_PKG = "com.daudio.app.musicstreaming";

    private void updatePhone() {
        if (cpNowPlaying == null) cpNowPlaying = new Iap2NowPlaying(this);
        cpNowPlaying.carPlay(proj.carplay);
        String name;
        if (proj.carplay || proj.androidAuto) {
            boolean cp = proj.carplay;
            name = demo ? "Jacob's iPhone" : phone.name(cp);
            String key = cp ? CARPLAY_KEY : ANDROID_AUTO_KEY;
            welcome.setPhone(Projection.logo(this, key), null, cp ? "Apple CarPlay" : "Android Auto", "", name);
        } else {
            name = phone.name(false);
            if (name != null) {
                welcome.setPhone(null, dev.ccnc.common.Art.icon(this, "phone"), "Bluetooth", "", name);
            } else {
                welcome.setPhone(null, dev.ccnc.common.Art.icon(this, "pp"), "Phone", "", null);
            }
        }
        // Each projection card says who is connected through it: the phone's name, or "Connected".
        for (AppRepo.Entry e : entries) {
            String pkg = e.component.getPackageName();
            boolean isCp = Projection.CARPLAY_PKG.equals(pkg), isAa = Projection.ANDROID_AUTO_PKG.equals(pkg);
            if (!isCp && !isAa) continue;
            boolean on = isCp ? proj.carplay : proj.androidAuto;
            if (on) {
                String n = demo ? "Jacob's iPhone" : phone.name(isCp);
                e.subtitle = n != null ? n : "Connected";
            } else {
                e.subtitle = null;
            }
        }
        forEachCard(new CardOp() {
            @Override public void apply(CardView c) { if (c.entry.kind == Icons.Kind.PROJECTION) c.invalidate(); }
        });
    }

    private static final String CARPLAY_KEY = "com.daudio.app.dipo/.ui.DipoActivity";
    private static final String ANDROID_AUTO_KEY = "com.google.android.projection.sink/.ui.MainActivity";

    // ---- WelcomePage.Listener ----

    // ---- welcome page cards (long-press a card to choose what it shows) ----

    private static final String[] SLOT_DEFAULTS = {"weather", "phone"};

    private void loadSlots() {
        android.content.SharedPreferences p = HomePrefs.get(this);
        for (int i = 0; i < 2; i++) welcome.slots[i] = p.getString("welcome_slot" + i, SLOT_DEFAULTS[i]);
        refreshSlots();
    }

    /** App cards' pictures and names, and the EV card's data. */
    private void refreshSlots() {
        boolean ev = false;
        for (int i = 0; i < 2; i++) {
            String k = welcome.slots[i];
            if (k.equals("ev") || k.equals("trip") || k.equals("week") || k.equals("dynamic")) ev = true;
            if (k.startsWith("app:")) {
                AppRepo.Entry e = entryFor(k.substring(4));
                if (e != null) welcome.setApp(i, e, e.label);
                else welcome.setApp(i, null, "Not Installed");
            }
        }
        showExt();
        for (AppRepo.Entry e : entries)
            if ("ev".equals(e.widget) || "trip".equals(e.widget) || "week".equals(e.widget) || "dynamic".equals(e.widget)) ev = true;
        evHandler.removeCallbacks(evTick);
        if (ev) dev.ccnc.common.StartupHold.run("ev", new Runnable() { @Override public void run() {
            evHandler.removeCallbacks(evTick);
            if (resumed) evHandler.post(evTick);
        } });
    }

    /** Other apps' widgets are read while Home is in front: the welcome cards' and the app pages'. */
    private void showExt() {
        List<String> keys = new ArrayList<String>();
        if (resumed) {
            if (landing) for (String k : welcome.slots) keys.add(k);
            for (AppRepo.Entry e : entries) if (e.widget != null) keys.add(e.widget);
        }
        final List<String> show = keys;
        dev.ccnc.common.StartupHold.run("ext", new Runnable() { @Override public void run() {
            ExtWidgets.get(HomeActivity.this).show("home", resumed ? show : new ArrayList<String>(), redrawExt);
        } });
    }

    private final Runnable redrawExt = new Runnable() { @Override public void run() {
        welcome.invalidate();
        if (welcome.onData != null) welcome.onData.run();
    } };

    /** Asks other apps for their widgets ({@code all}: also those asked before); Home follows when the list changed. */
    private void refreshExt(boolean all) {
        final String before = extKeys();
        dev.ccnc.common.Extensions.refresh(this, all, new Runnable() { @Override public void run() {
            if (isFinishing()) return;
            ExtWidgets.get(HomeActivity.this).recheck();
            if (before.equals(extKeys())) return;
            if (dragging || !shown) reloadOnShow = true; else reload();
        } });
    }

    private String extKeys() {
        StringBuilder b = new StringBuilder();
        for (dev.ccnc.common.Extensions.Item x : dev.ccnc.common.Extensions.items(this, dev.ccnc.common.Extensions.T_WIDGET))
            if (x.home) b.append(x.key()).append('=').append(x.label).append('\n');
        return b.toString();
    }

    private AppRepo.Entry entryFor(String key) {
        for (AppRepo.Entry e : repo.load(true)) if (e.key().equals(key)) return e;
        return null;
    }

    /**
     * The EV card (battery, range, and while charging the time left and the limit) and the Trip card, read the way
     * ccNC EV does (HEVManager; 0.5 % steps), every 30 s. The trip counts from the car's last start ({@link Trip}).
     */
    private final Runnable evTick = new Runnable() { @Override public void run() {
        new Thread(new Runnable() { @Override public void run() {
            int soc = -1, range = -1, unit = -1, remMin = -1, limit = -1, odo = -1;
            boolean charging = false;
            try {
                Class<?> c = Class.forName("com.hkmc.hev.HEVManager");
                Object m = c.getConstructor(android.content.Context.class).newInstance(getApplicationContext());
                java.lang.reflect.Method g = c.getMethod("getHEVStatus", int.class);
                int raw = ((Number) g.invoke(m, 0x19)).intValue();
                soc = raw >= 0 && raw <= 200 ? raw / 2 : -1;   // whole percent, the half dropped, as the cluster shows it
                // Range as ccNC EV reads it: ELECTRIC_DTE 0x9, else TOTAL_DTE 0xb; 0xffff = not reported. Older cars
                // (first Kona EV) report neither: range is (byte 2 << 8) + byte 1 of 0x26, as the stock EV app reads it.
                int e = ((Number) g.invoke(m, 0x9)).intValue(), t = ((Number) g.invoke(m, 0xb)).intValue();
                range = e >= 0 && e < 0xffff ? e : t >= 0 && t < 0xffff ? t : -1;
                if (range < 0) {
                    int p = ((Number) g.invoke(m, 0x26)).intValue();
                    int r = p > 0 && p != 0xffff && p < 0xffffff ? ((p >> 16) & 0xff) << 8 | ((p >> 8) & 0xff) : -1;
                    range = r > 0 && r <= 0x3fe ? r : -1;   // over 1022 isn't a reading
                }
                unit = ((Number) g.invoke(m, 0xc)).intValue();
                // Charging: FAST_CHARGING 0x28 is 1 (255 = not reported, always so on a plug-in hybrid) or STD_CHA 0x1c;
                // time left 0x15 (min); the limit for that kind of charging, TARGET_SOC_QUICK 0x23 / _SLOW 0x22 (0.5 % steps).
                int fast = ((Number) g.invoke(m, 0x28)).intValue(), std = ((Number) g.invoke(m, 0x1c)).intValue();
                charging = fast == 1 || std > 0;
                if (charging) {
                    remMin = ((Number) g.invoke(m, 0x15)).intValue();
                    int lim = ((Number) g.invoke(m, fast == 1 ? 0x23 : 0x22)).intValue();
                    limit = lim > 0 && lim <= 200 ? lim / 2 : -1;
                    if (remMin > 6000) remMin = -1;
                }
                // ODOMETER in tenths of a km, whatever unit the car shows; 0 and 0xffffff = not reported.
                // Kept in tenths: Trip divides the difference, so a short trip isn't off by up to a whole unit.
                int o = ((Number) g.invoke(m, 0x1f)).intValue();
                odo = o > 0 && o != 0xffffff ? o : -1;
            } catch (Throwable ignored) { }
            int[] trip = Trip.now(getApplicationContext(), odo, soc, unit != 2);
            final int dist = trip[0], mins = trip[1], used = trip[2];
            Week.record(getApplicationContext(), odo, soc, charging);
            final Week.Summary week = Week.summary(getApplicationContext());
            final int fs = soc, fr = range, frm = remMin, fl = limit;
            final boolean km = unit != 2, fc = charging;
            runOnUiThread(new Runnable() { @Override public void run() {
                welcome.setEv(fs, fr, km, fc, frm, fl);
                welcome.setTrip(dist, km, mins, used);
                welcome.setWeek(week);
            } });
        } }, "ccncHomeEv").start();
        evHandler.postDelayed(this, 30000);
    } };

    private final Handler evHandler = new Handler();   // its own: drag-and-drop clears `handler`

    @Override public void onSlotTapped(int slot, String kind) {
        if (kind.equals("weather")) onWeatherTapped();
        else if (kind.startsWith("ext/")) {
            ExtWidgets x = ExtWidgets.get(this);
            if (x.takesTap(kind)) x.tap(kind, null);
            else if (!dev.ccnc.common.Extensions.installed(this, kind))
                dev.ccnc.common.Notice.warn(this, "That app isn't installed. Long-press the card to choose another.");
            else ExtWidgets.open(this, kind);
        }
        else if (kind.equals("ev") || kind.equals("trip") || kind.equals("week")) {
            // A PHEV (its firmware has the stock PHEV app) gets ccNC Plug-in Hybrid; other cars ccNC EV.
            Intent i = null;
            try {
                getPackageManager().getPackageInfo(AppRepo.STOCK_PHEV_PKG, 0);
                i = getPackageManager().getLaunchIntentForPackage(AppRepo.PHEV_PKG);
            } catch (Exception ignored) { }
            if (i == null) i = getPackageManager().getLaunchIntentForPackage("dev.ccnc.ev");
            if (i != null) launch(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "EV");
        } else if (kind.startsWith("app:")) {
            AppRepo.Entry e = entryFor(kind.substring(4));
            if (e != null) onOpen(e);
            else dev.ccnc.common.Notice.warn(this, "That app isn't installed. Long-press the card to choose another.");
        } else onPhoneTapped();
    }

    /**
     * Card chooser (CardChooser): the cards as previews to scroll through, then the apps. Dynamic only when the
     * other card on the page isn't Dynamic already.
     */
    @Override public void onSlotLongPressed(final int slot) {
        dev.ccnc.common.Chrome.beep(this);
        java.util.List<String[]> cards = new ArrayList<String[]>();
        if (!welcome.slots[1 - slot].equals("dynamic")) cards.add(new String[]{"dynamic", dev.ccnc.common.Lang.t("Dynamic")});
        cards.add(new String[]{"weather", dev.ccnc.common.Lang.t("Weather")});
        cards.add(new String[]{"phone", dev.ccnc.common.Lang.t("Phone & Now Playing")});
        cards.add(new String[]{"ev", dev.ccnc.common.Lang.t("EV Battery")});
        cards.add(new String[]{"trip", dev.ccnc.common.Lang.t("Trip")});
        if (demo || repo.isEv()) cards.add(new String[]{"week", dev.ccnc.common.Lang.t("Weekly Trips")});
        for (dev.ccnc.common.Extensions.Item x : dev.ccnc.common.Extensions.items(this, dev.ccnc.common.Extensions.T_WIDGET))
            if (x.home) cards.add(new String[]{x.key(), x.label});
        if (cardChooser != null) cardChooser.dismiss();
        cardChooser = new CardChooser(this, dev.ccnc.common.Lang.t(slot == 0 ? "Left Card" : "Right Card"), welcome, slot,
                cards.toArray(new String[0][]), repo.load(false), welcome.slots[slot], new CardChooser.Pick() {
                    @Override public void onPick(String key) {
                        welcome.slots[slot] = key;
                        HomePrefs.get(HomeActivity.this).edit().putString("welcome_slot" + slot, key).apply();
                        refreshSlots();
                        welcome.invalidate();
                    }
                });
        cardChooser.show();
    }

    private void onWeatherTapped() {
        // ccNC Weather when it's installed; the stock telematics weather screen only as a fallback.
        try {
            getPackageManager().getPackageInfo("dev.ccnc.weather", 0);
            startActivity(new Intent().setComponent(new ComponentName("dev.ccnc.weather", "dev.ccnc.weather.MainActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (PackageManager.NameNotFoundException e) {
            sendBroadcast(new Intent(Curated.WEATHER_SHORTCUT));
        }
    }

    private void onPhoneTapped() {
        if (openProjection()) return;
        // Playing from the phone over Bluetooth (the card shows the track): open ccNC Media.
        if (nowPlaying != null && nowPlaying.valid && nowPlaying.title != null && nowPlaying.fromPhone() && hasMediaApp()) {
            launch(new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName("dev.ccnc.media", "dev.ccnc.media.MainActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Media");
            return;
        }
        onGear(null);
    }

    /** Opens the connected CarPlay or Android Auto; false when there is none. */
    private boolean openProjection() {
        // The connected projection, whether or not its card is on the pages: hiding the CarPlay / Android Auto card
        // keeps the welcome page's phone button working (it looked only at the shown cards).
        java.util.List<AppRepo.Entry> all = new java.util.ArrayList<AppRepo.Entry>(entries);
        if (hiddenEntries != null) all.addAll(hiddenEntries);
        for (AppRepo.Entry e : all) {
            String pkg = e.component.getPackageName();
            if ((proj.carplay && Projection.CARPLAY_PKG.equals(pkg))
                    || (proj.androidAuto && Projection.ANDROID_AUTO_PKG.equals(pkg))) {
                onOpen(e);
                return true;
            }
        }
        return false;
    }

    private boolean hasMediaApp() { return installed("dev.ccnc.media"); }

    private void setWeatherSubtitle(String subtitle) {
        if (subtitle == null) return;
        for (AppRepo.Entry e : entries) if (e.kind == Icons.Kind.WEATHER) e.subtitle = subtitle;
    }

    private void applyWeather(String subtitle) {
        setWeatherSubtitle(subtitle);
        updateWelcomeWeather();
        for (int p = 0; p < strip.getChildCount(); p++) {
            if (!(strip.getChildAt(p) instanceof ViewGroup)) continue;
            ViewGroup page = (ViewGroup) strip.getChildAt(p);
            for (int i = 0; i < page.getChildCount(); i++) {
                View v = page.getChildAt(i);
                if (v instanceof CardView && ((CardView) v).entry.kind == Icons.Kind.WEATHER) v.invalidate();
            }
        }
    }

    private int cardsPerPage = 4;
    private AppRepo.Entry tapEntry;   // card a touch went down on in edit mode
    private float tapX, tapY;
    private long tapT;

    private void buildPages() {
        int w = pager.getWidth(), h = pager.getHeight();
        if (w == 0 || h == 0) return;
        int keepPage = pager.page();
        builtW = w;
        builtH = h;
        builtKia = dev.ccnc.common.CardStyle.kia();
        strip.removeAllViews();
        cardByKey.clear();

        int side = px(36), gap = px(14);
        int perPage = Math.round((w - 2f * side + gap) / (190f * dp + gap));
        perPage = Math.max(3, Math.min(7, perPage));
        cardsPerPage = perPage;
        if (dev.ccnc.common.CardStyle.kia()) gap = px(6);   // Kia's cards nearly touch; as many on a page
        cardSide = side;
        cardW = (w - 2 * side - (perPage - 1) * gap) / perPage;
        cardStep = cardW + gap;
        int cardPages = cardPages();
        landing = welcomeEnabled();
        if (landing) {
            if (welcome.getParent() != null) ((ViewGroup) welcome.getParent()).removeView(welcome);
            strip.addView(welcome, new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        int pages = cardPages + (landing ? 1 : 0);

        // One layer for all the card pages (a card's page is only its left margin), so a reorder moves the
        // existing views instead of rebuilding them, and a dragged card isn't clipped at its page's edge.
        cardLayer = new FrameLayout(this);
        cardLayer.setClipChildren(false);
        strip.setClipChildren(false);
        for (int idx = 0; idx < entries.size(); idx++) {
            CardView card = new CardView(this, entries.get(idx), bold, regular, this);
            card.setTag(entries.get(idx).key());
            card.setEditMode(editing);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(widthOf(entries.get(idx)), ViewGroup.LayoutParams.MATCH_PARENT);
            lp.leftMargin = slotLeft(idx);
            cardLayer.addView(card, lp);
            cardByKey.put(entries.get(idx).key(), card);
        }
        hiddenCards.clear();
        for (int i = 0; i < hiddenEntries.size(); i++) {
            CardView card = new CardView(this, hiddenEntries.get(i), bold, regular, this);
            card.setTag("hidden:" + hiddenEntries.get(i).key());
            card.setEditMode(true);
            card.setVisibility(editing ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cardW, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.leftMargin = slotLeft(entries.size() + i);
            cardLayer.addView(card, lp);
            hiddenCards.add(card);
        }
        addMapPane();
        strip.addView(cardLayer, new LinearLayout.LayoutParams(cardPages * w, ViewGroup.LayoutParams.MATCH_PARENT));
        indicator.setCount(pages);
        updateTray();
        topBar.setClockAlpha(landing && pager.page() == 0 ? 0f : 1f);
        showExt();   // at the first start the welcome page is known only now, after onResume
        if (dragKey != null) {
            // Rebuilt under a held card (an app was installed, the screen width changed): pick the new view up.
            dragCard = cardByKey.get(dragKey);
            if (dragCard == null) cancelDrag();
            else { lift(dragCard, false); if (!dragNeedsAnchor) pinDragCard(); }
        }
        final int target = Math.min(keepPage, pages - 1);
        pager.post(new Runnable() {
            @Override public void run() { pager.toPage(target, false); indicator.setPosition(target); updateMap(); }
        });
    }

    /** Left edge of list slot {@code idx} on the card layer. */
    private int slotLeft(int idx) {
        Slots s = slots();
        return s.page(idx) * builtW + cardSide + s.column(idx) * cardStep;
    }

    /** Where the cards go, the hidden apps' after the others. */
    private Slots slots() { return new Slots(spans(), cardsPerPage); }

    private int[] spans() {
        int n = entries.size();
        int[] span = new int[n + hiddenEntries.size()];
        for (int i = 0; i < span.length; i++) span[i] = i < n ? WideCards.span(entries.get(i)) : 1;
        return span;
    }

    private int widthOf(AppRepo.Entry e) { return cardW + (WideCards.span(e) - 1) * cardStep; }

    /**
     * Moves every card to the slot its place in {@link #entries} gives it, without rebuilding anything. A card
     * that changes slot is put there at once and slides in from where it was drawn; one that is already sliding
     * carries on from where it is, so quick back-and-forth reorders never jump.
     */
    private void relayoutCards() {
        for (int i = 0; i < entries.size(); i++) {
            CardView c = cardByKey.get(entries.get(i).key());
            if (c == null) continue;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) c.getLayoutParams();
            int left = slotLeft(i), delta = lp.leftMargin - left;
            if (delta == 0) continue;
            lp.leftMargin = left;
            // Moved directly rather than with a layout pass: this also runs from scroll callbacks, where a
            // requested layout would land a frame after the translation below.
            if (c.getWidth() > 0) c.offsetLeftAndRight(left - c.getLeft()); else c.requestLayout();
            if (c == dragCard && dragging) continue; // pinned to the finger below
            c.setTranslationX(c.getTranslationX() + delta);
            c.animate().translationX(0f).setDuration(200).setInterpolator(EASE).start();
        }
        // Wide cards can shift the ones after them by more than a place, the hidden apps' included.
        for (int i = 0; i < hiddenCards.size(); i++) {
            CardView c = hiddenCards.get(i);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) c.getLayoutParams();
            int left = slotLeft(entries.size() + i);
            if (lp.leftMargin == left) continue;
            lp.leftMargin = left;
            if (c.getWidth() > 0) c.offsetLeftAndRight(left - c.getLeft()); else c.requestLayout();
        }
        if (dragging && !dragNeedsAnchor) pinDragCard();
    }

    // ---- CardView.Listener ----

    /**
     * What a card on the app pages draws: its kind, or for Dynamic a pick that leaves out the other cards on its
     * page (only one Dynamic exists, so a page never has two).
     */
    private String widgetShown(AppRepo.Entry e) {
        if (!"dynamic".equals(e.widget)) return e.widget;
        java.util.Set<String> others = new java.util.HashSet<String>();
        int idx = entries.indexOf(e);
        if (idx >= 0) {
            Slots s = slots();
            for (int i = 0; i < entries.size(); i++) {
                String w = entries.get(i).widget;
                if (w != null && i != idx && s.page(i) == s.page(idx)) others.add(w.equals(WideCards.MEDIA) ? "phone" : w);
            }
        }
        return welcome.dynamic(others);
    }

    @Override public void onOpen(AppRepo.Entry e) {
        if (e.widget != null) { onSlotTapped(-1, WelcomePage.opens(widgetShown(e))); return; }
        if (e.broadcast != null) {
            sendBroadcast(new Intent(e.broadcast));
            return;
        }
        if (Projection.ANDROID_AUTO_PKG.equals(e.component.getPackageName())) {
            if (!Projection.openAndroidAuto(this)) dev.ccnc.common.Notice.warn(this, "Android Auto can't be opened right now");
            return;
        }
        // Bluetooth Audio's screen isn't exported either: the mode manager opens it, as the stock home does.
        if (dev.ccnc.common.CarMedia.BT_AUDIO_PKG.equals(e.component.getPackageName())) {
            int r = dev.ccnc.common.CarMedia.launchMode(this, dev.ccnc.common.CarMedia.MODE_BLUETOOTH);
            if (r == dev.ccnc.common.CarMedia.LAUNCHED) return;
            if (r == dev.ccnc.common.CarMedia.NOT_AVAILABLE) {
                dev.ccnc.common.Notice.show(this, "Connect a phone over Bluetooth to use Bluetooth Audio");
                return;
            }
            // No mode service (not on the car): the plain launch below, which reports its own failure.
        }
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        // The stock media app is replaced by ccNC Media wherever a card points at it.
        ComponentName cn = "com.hkmc.av.app.mediagate".equals(e.component.getPackageName()) && hasMediaApp()
                ? new ComponentName("dev.ccnc.media", "dev.ccnc.media.MainActivity") : e.component;
        i.setComponent(cn);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        launch(i, e.label);
    }

    @Override public void onGear(AppRepo.Entry e) {
        ComponentName ps = ComponentName.unflattenFromString(Curated.PROJECTION_SETTINGS);
        Intent pi = new Intent(Intent.ACTION_MAIN).setComponent(ps).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (getPackageManager().resolveActivity(pi, 0) != null) {
            launch(pi, "Phone projection settings");
            return;
        }
        for (AppRepo.Entry s : entries) {
            if (s.kind == Icons.Kind.SETTINGS && s.component.getPackageName().equals("com.android.settings")) {
                onOpen(s);
                return;
            }
        }
        launch(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Settings");
    }

    @Override public void onEdit(AppRepo.Entry e, CardView v) {
        // Long-press: enter edit mode and immediately grab this card.
        tapEntry = null;
        enterEditMode();
        startDrag(e, null);
        // From here the activity consumes the gesture, so the card would never see its UP and would stay drawn
        // pressed for the whole drag: end the touch for the view tree now.
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
    }

    // ---- the two-column cards (WideCards): Map with its live picture (MapPane), and Media ----

    private WideCards wide;
    private MapPane mapPane;
    private MapPane.Source mapSource;
    private int mapPage = -1;       // the page updateMap last ran for while swiping
    private boolean mapReady;       // not before the car's start-up screen has gone
    private String mapPlace = "";
    /** The phone's route started, changed or ended: the Map card's destination. */
    private final CarPlayFeed.Listener routeChanged = new CarPlayFeed.Listener() { @Override public void changed() { updateMapText(); } };
    private final Runnable mapChanged = new Runnable() { @Override public void run() { updateMap(); } };

    private CardView wideCard(String kind) {
        for (CardView v : cardByKey.values()) if (kind.equals(v.entry.widget)) return v;
        return null;
    }

    private void redrawWide(String kind) {
        CardView v = wideCard(kind);
        if (v == null) return;
        v.invalidate();
        if (v.over != null) v.over.invalidate();
    }

    /** Puts the live picture's view over the Map card (or takes it away with the card). */
    private void addMapPane() {
        if (mapPane != null) {
            mapPane.set(mapSource, false);
            if (mapPane.getParent() != null) ((ViewGroup) mapPane.getParent()).removeView(mapPane);
            mapPane = null;
        }
        final CardView v = wideCard(WideCards.MAP);
        if (v == null || cardLayer == null) return;
        mapPane = new MapPane(this, new MapPane.Overlay() {
            @Override public void draw(android.graphics.Canvas c, android.graphics.RectF r) {
                wide.overMap(c, r, v.isPressed() ? wide.hit(WideCards.MAP, r, v.downX(), v.downY()) : -1);
            }
        });
        v.over = mapPane;
        FrameLayout.LayoutParams at = (FrameLayout.LayoutParams) v.getLayoutParams();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(at.width, at.height);
        lp.leftMargin = at.leftMargin;
        cardLayer.addView(mapPane, lp);
    }

    /**
     * Whose map the card shows and whether it runs: only with Home in front, its page fully on screen, no cards being
     * moved and nothing private over it. The phone's map first, then the car's own navigation.
     */
    private void updateMap() {
        if (mapPane == null) return;
        boolean debug = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;   // off the car: a stand-in renderer, no phone
        android.os.IBinder sink = (proj.carplay || debug) && MapHost.link.usable() ? (android.os.IBinder) MapHost.link.sink() : null;
        if (sink != null) {
            if (!(mapSource instanceof MapHost.Source) || ((MapHost.Source) mapSource).sink != sink)
                mapSource = new MapHost.Source(sink, debug);
        } else if (StockMap.available(this)) {
            if (!(mapSource instanceof StockMap)) mapSource = new StockMap(this, mapChanged);
        } else mapSource = null;
        int at = indexOfKey(AppRepo.cardKey(WideCards.MAP));
        boolean here = at >= 0 && builtW > 0 && pager.page() == slots().page(at) + (landing ? 1 : 0);
        mapPane.set(mapSource, resumed && mapReady && !editing && valetView == null && here);
        updateMapText();
    }

    private void updateMapText() {
        if (wide == null) return;
        boolean phoneMap = mapSource instanceof MapHost.Source;
        CarPlayFeed.Route r = phoneMap ? CarPlayFeed.get(this).route() : null;
        String to = r != null && r.state > 0 && r.state != 2 && r.destination != null && !r.destination.isEmpty() ? r.destination : null;
        // Home and Work start a route in the car's navigation: not under the phone's map, which wouldn't show it.
        if (wide.setMap(mapPlace, to, !phoneMap && (demo || StockMap.installed(this) && installed("dev.ccnc.navi")))) redrawWide(WideCards.MAP);
    }

    private boolean installed(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; } catch (PackageManager.NameNotFoundException x) { return false; }
    }

    @Override public void onWide(AppRepo.Entry e, CardView v, float x, float y) {
        int hit = wide.hit(e.widget, new android.graphics.RectF(0, 0, v.getWidth(), v.getHeight()), x, y);
        if (e.widget.equals(WideCards.MEDIA)) {
            if (hit != WideCards.CARD) { mediaKey(hit); return; }
            if (hasMediaApp()) launch(new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName("dev.ccnc.media", "dev.ccnc.media.MainActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Media");
            else dev.ccnc.common.Notice.warn(this, "Media is not available");
            return;
        }
        if (hit != WideCards.CARD) { routeTo(hit == WideCards.HOME); return; }
        if (mapSource instanceof MapHost.Source && openProjection()) return;
        launch(new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(StockMap.PKG, StockMap.PKG + ".NaviApp"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "Navigation");
    }

    /** Home or Work as saved in ccNC Navigation, which starts the route and answers with what to say. */
    private void routeTo(boolean home) {
        sendOrderedBroadcast(new Intent("dev.ccnc.action.VOICE_COMMAND").setPackage("dev.ccnc.navi").putExtra("cmd", home ? "nav.home" : "nav.work"),
                null, new BroadcastReceiver() {
                    @Override public void onReceive(Context c, Intent i) {
                        String say = getResultData();
                        if (say == null || say.isEmpty()) return;
                        if (getResultCode() == 1) dev.ccnc.common.Notice.show(HomeActivity.this, say);
                        else dev.ccnc.common.Notice.warn(HomeActivity.this, say);
                    }
                }, handler, 0, null, null);
    }

    /** Previous, play / pause or next on whatever is playing, as Quick Control does it. */
    private void mediaKey(final int which) {
        if (which == WideCards.PLAY) {
            wide.playTapped();
            redrawWide(WideCards.MEDIA);
            evHandler.postDelayed(new Runnable() { @Override public void run() { redrawWide(WideCards.MEDIA); } }, 2600);
        }
        final String action = nowPlaying == null ? "" : nowPlaying.action;
        final Context app = getApplicationContext();
        new Thread(new Runnable() { @Override public void run() { QuickControl.mediaKey(app, action, which - WideCards.PREVIOUS); } }, "ccncMediaKey").start();
    }

    // ---- edit mode & drag-to-rearrange ----

    @Override public void onBackPressed() {
        if (intro.onBack()) return;
        if (editing) { exitEditMode(); return; }
        pager.toPage(0, true);
    }

    /** Consumes the gesture stream while dragging so the Pager can't steal it. */
    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        // A Restart / Welcome / What's New screen takes every touch: no edit-mode hit tests on the cards under it.
        if (intro != null && intro.showing() && !dragging) return super.dispatchTouchEvent(ev);
        if (dragging) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    if (tapEntry != null && Math.hypot(ev.getRawX() - tapX, ev.getRawY() - tapY) > px(18)) tapEntry = null;
                    onDragMove(ev.getRawX(), ev.getRawY());
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    tapEntry = null;
                    onDragEnd(ev.getActionMasked() == MotionEvent.ACTION_UP);
                    break;
                default:
                    break;
            }
            return true;
        }
        if (editing && pendingUnhide != null) {
            // A hidden app is unhidden by a tap: lifted where it went down. A swipe that starts on it turns the page.
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_MOVE && Math.hypot(ev.getRawX() - unhideX, ev.getRawY() - unhideY) > px(14)) pendingUnhide = null;
            else if (a == MotionEvent.ACTION_UP) {
                AppRepo.Entry e = pendingUnhide;
                pendingUnhide = null;
                dev.ccnc.common.Chrome.beep(this);
                unhideEntry(e);
                MotionEvent c = MotionEvent.obtain(ev);
                c.setAction(MotionEvent.ACTION_CANCEL);   // the pager doesn't also take it as a tap
                super.dispatchTouchEvent(c);
                c.recycle();
                return true;
            } else if (a == MotionEvent.ACTION_CANCEL) pendingUnhide = null;
        }
        if (editing && pendingPick != null) {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_MOVE) {
                if (Math.hypot(ev.getRawX() - pickX, ev.getRawY() - pickY) > px(14)) cancelPick();   // a swipe, not a hold
                else { pickNowX = ev.getRawX(); pickNowY = ev.getRawY(); }
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) cancelPick();
        }
        if (editing && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            // Chrome (Done/hint/guide) gets its touches first; it sits above cards.
            if (onChrome(ev.getRawX(), ev.getRawY())) {
                return super.dispatchTouchEvent(ev);
            }
            CardView hit = cardAt(ev.getRawX(), ev.getRawY());
            if (hit != null && hit.entry.hiddenApp) {
                pendingUnhide = hit.entry; unhideX = ev.getRawX(); unhideY = ev.getRawY();
                return super.dispatchTouchEvent(ev);   // the pager still sees it, so a swipe turns the page
            }
            if (hit != null) {
                float lx = ev.getRawX() - screenX(hit), ly = ev.getRawY() - screenY(hit);
                if (hit.inBadge(lx, ly)) {
                    hideEntry(hit.entry);
                } else if (hit.inUngroup(lx, ly)) {
                    unstack(hit.entry);
                } else {
                    // Press and hold picks the card up; a swipe that starts on it turns the page.
                    pendingPick = hit.entry; pickX = pickNowX = ev.getRawX(); pickY = pickNowY = ev.getRawY();
                    handler.postDelayed(pickUp, 450);
                    return super.dispatchTouchEvent(ev);
                }
                return true;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    // ---- the seat popup over CarPlay ----
    // The seat button: the stock climate service tells CarPlay a car popup is opening (setoempopupstatus.ACTIVE) and
    // starts ccNC's seat popup (SeatOverlayActivity); CarPlay then hands the screen to Home. When CarPlay's Home start
    // comes before the popup's activity has resumed (40 ms apart on a car), the popup is left behind Home, never
    // created, and nothing shows. Home, resumed just after the ACTIVE, brings that waiting popup to the front.
    static final String POPUP_ACTIVE = "com.daudio.app.dipo.setoempopupstatus.ACTIVE";
    private static final String SEAT_POPUP = "dev.ccnc.climate.SeatOverlayActivity";
    private long popupActiveAt;
    private final android.content.BroadcastReceiver popupActive = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) { popupActiveAt = android.os.SystemClock.uptimeMillis(); }
    };

    private void rescueSeatPopup() {
        if (android.os.SystemClock.uptimeMillis() - popupActiveAt > 2000) return;
        handler.postDelayed(new Runnable() { @Override public void run() {
            try {
                java.util.List<android.app.ActivityManager.RunningTaskInfo> tasks =
                        ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).getRunningTasks(5);
                for (int i = 1; i < tasks.size(); i++) {   // behind Home (0 is Home itself)
                    android.app.ActivityManager.RunningTaskInfo t = tasks.get(i);
                    if (t.topActivity != null && SEAT_POPUP.equals(t.topActivity.getClassName()) && t.numRunning == 0) {
                        android.util.Log.i("ccncHome", "seat popup left behind Home: bringing it up");
                        startActivity(new Intent().setComponent(t.topActivity)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                        return;
                    }
                }
            } catch (Throwable t) { android.util.Log.w("ccncHome", "seat popup check", t); }
        } }, 250);
    }

    private AppRepo.Entry pendingPick, pendingUnhide;
    private float unhideX, unhideY;
    private float pickX, pickY, pickNowX, pickNowY;

    private void cancelPick() { pendingPick = null; handler.removeCallbacks(pickUp); }

    /** Held still on a card long enough: it lifts and follows the finger; the pager lets go of the gesture. */
    private final Runnable pickUp = new Runnable() { @Override public void run() {
        AppRepo.Entry e = pendingPick;
        pendingPick = null;
        if (e == null || !editing || dragging) return;
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
        HomeActivity.super.dispatchTouchEvent(cancel);
        cancel.recycle();
        pager.toPage(pager.page(), true);   // settle any half-started swipe
        tapEntry = e; tapX = pickNowX; tapY = pickNowY;
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        startDrag(e, null);
        dragNeedsAnchor = false;
        anchor(pickNowX, pickNowY);
    } };

    /** True when the point lands on edit chrome (Done/hint) or the guide overlay. */
    private boolean onChrome(float rawX, float rawY) {
        if (editChrome.getVisibility() == View.VISIBLE
                && rawX >= screenX(editChrome) && rawX <= screenX(editChrome) + editChrome.getWidth()
                && rawY >= screenY(editChrome) && rawY <= screenY(editChrome) + editChrome.getHeight()) {
            return true;
        }
        View guide = root.findViewWithTag("edit_guide");
        return guide != null;
    }

    private void updateTray() {
        if (tray == null) return;
        int cardPages = cardPages();
        int cur = pager.page() - (landing ? 1 : 0);
        tray.set(cardPages, cur >= 0 && cur < cardPages ? cur : -1);
    }

    /** Pages of cards: the apps, plus the hidden ones while editing. */
    private int cardPages() {
        return slots().pages(entries.size() + (editing ? hiddenEntries.size() : 0));
    }

    /**
     * Shows or hides the hidden-app cards and resizes the card pages to match, without rebuilding the other cards
     * (edit mode starts with a long-press that has just picked one of them up).
     */
    private void applyHiddenCards() {
        if (cardLayer == null || builtW <= 0) return;
        for (CardView c : hiddenCards) c.setVisibility(editing ? View.VISIBLE : View.GONE);
        int cardPages = cardPages(), pages = cardPages + (landing ? 1 : 0);
        ViewGroup.LayoutParams lp = cardLayer.getLayoutParams();
        if (lp.width != cardPages * builtW) { lp.width = cardPages * builtW; cardLayer.setLayoutParams(lp); }
        indicator.setCount(pages);
        if (pager.page() > pages - 1) { final int last = pages - 1; pager.post(new Runnable() { @Override public void run() { pager.toPage(last, true); } }); }
        updateTray();
    }

    /**
     * Stock apps ccNC stands in for are left out of the hidden apps: the ones a ccNC app replaces (while it's
     * installed) and the stock settings and tools hidden by default. One the owner hid themselves still shows.
     */
    private boolean stockReplaced(String key) {
        if (repo.ownerHid(key)) return false;
        if (Curated.DEFAULT_HIDDEN.contains(key)) return true;
        String ccnc = Curated.REPLACED.get(key);
        if (ccnc == null) return false;
        try { getPackageManager().getPackageInfo(ccnc, 0); return true; } catch (Exception e) { return false; }
    }

    /** Add Widget: the welcome page's cards that aren't on the app pages yet; the one picked goes after the apps. */
    private void chooseWidget() {
        if (hiddenWidgets.isEmpty()) return;
        final List<AppRepo.Entry> list = new ArrayList<AppRepo.Entry>(hiddenWidgets);
        String[] labels = new String[list.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = list.get(i).label;
        if (widgetPopup != null) widgetPopup.dismiss();
        widgetPopup = new dev.ccnc.common.Popup(this, "Add Widget", null).options(labels, -1, new dev.ccnc.common.Popup.Pick() {
            @Override public void onPick(int i) {
                final String key = list.get(i).key();
                unhideEntry(list.get(i));
                pager.post(new Runnable() { @Override public void run() {
                    int at = indexOfKey(key);
                    if (at >= 0) pager.toPage(slots().page(at) + (landing ? 1 : 0), true);
                } });
            }
        });
        widgetPopup.show();
    }

    private void closeWidgetPopup() {
        if (widgetPopup != null && widgetPopup.isShowing()) widgetPopup.dismiss();
        widgetPopup = null;
    }

    /** Shows a hidden app again, at the end of the other apps (where its card already is). */
    private void unhideEntry(AppRepo.Entry e) {
        repo.setHidden(e.key(), false);
        e.hiddenApp = false;
        entries.add(e);
        repo.saveOrder(entries);
        orderDirty = false;
        dev.ccnc.common.Notice.show(this, dev.ccnc.common.Lang.f("Shown: {}", e.label));
        reload();
    }

    /** Puts the card at the end of the given page of cards (the caller saves the order). */
    private void moveToPage(String key, int page) {
        int from = indexOfKey(key);
        if (from < 0) return;
        Slots s = slots();
        int to = entries.size() - 1;
        while (to > 0 && s.page(to) > page) to--;
        if (to != from) moveEntry(from, to);
    }

    private void moveEntry(int from, int to) {
        entries.add(to, entries.remove(from));
        orderDirty = true;
        relayoutCards();
        if (cardLayer.getLayoutParams().width != cardPages() * builtW) applyHiddenCards();   // a wide card can add or free a page
    }

    private void enterEditMode() {
        if (editing) return;
        editing = true;
        updateMap();   // the live map is off while cards are moved
        // Swipe between pages while editing; cards are picked up with press and hold. No page numbers.
        if (tray != null) tray.setVisibility(View.GONE);
        // Drop the grid and give edit controls a dedicated toolbar row.
        pagerLp.topMargin = px(132);
        pager.setLayoutParams(pagerLp);
        forEachCard(new CardOp() {
            @Override public void apply(CardView c) { c.setEditMode(true); }
        });
        editChrome.setVisibility(View.VISIBLE);
        applyHiddenCards();
        maybeShowEditGuide();
        if (!demo) refreshExt(true);
    }

    private void exitEditMode() {
        editing = false;
        closeWidgetPopup();
        cancelPick();
        cancelDrag();
        pager.setPagingEnabled(true);
        pagerLp.topMargin = px(80);
        pager.setLayoutParams(pagerLp);
        forEachCard(new CardOp() {
            @Override public void apply(CardView c) {
                c.animate().cancel(); // or a slide still running would keep writing the translation
                c.setEditMode(false);
                c.setLayerType(View.LAYER_TYPE_NONE, null);
                c.setAlpha(1f);
                c.setScaleX(1f); c.setScaleY(1f);
                c.setTranslationX(0f); c.setTranslationY(0f);
            }
        });
        editChrome.setVisibility(View.GONE);
        applyHiddenCards();
        View guide = root.findViewWithTag("edit_guide");
        if (guide != null) root.removeView(guide);
        repo.saveOrder(entries);
        orderDirty = false;
        addMapPane();
        updateMap();
    }

    /** The dragged look: on top, lit, slightly larger. On its own GPU layer so moving it never redraws it. */
    private void lift(CardView card, boolean animate) {
        card.animate().cancel(); // a drop glide still running: grab it where it is
        card.bringToFront();
        card.setPressed(false);
        card.setLifted(true);
        card.setAlpha(1f);
        card.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        if (animate) card.animate().scaleX(1.05f).scaleY(1.05f).setDuration(120).setInterpolator(EASE).start();
        else { card.setScaleX(1.05f); card.setScaleY(1.05f); }
    }

    private void startDrag(AppRepo.Entry e, MotionEvent down) {
        CardView card = cardByKey.get(e.key());
        if (card == null) return;
        dragging = true;
        dragKey = e.key();
        dragCard = card;
        lift(card, true);
        dragNeedsAnchor = down == null;
        if (down != null) anchor(down.getRawX(), down.getRawY());
    }

    /** X of the card layer inside the strip: it follows the welcome page when there is one. */
    private int layerX() { return landing ? builtW : 0; }

    /** Remembers where on the card the finger holds it. */
    private void anchor(float rawX, float rawY) {
        lastRawX = rawX;
        lastRawY = rawY;
        pager.getLocationOnScreen(loc);
        int left = ((FrameLayout.LayoutParams) dragCard.getLayoutParams()).leftMargin;
        grabDX = rawX - loc[0] + pager.getScrollX() - layerX() - (left + dragCard.getTranslationX());
        grabDY = rawY - loc[1] - dragCard.getTranslationY();
        dragNeedsAnchor = false;
    }

    /**
     * Keeps the dragged card under the finger, whatever its slot and the pager's scroll position are. Works
     * from the slot geometry, not from where views happen to be on screen, so it is right in the middle of a
     * reorder or a page flip too. Leaves the pager's screen position in {@link #loc}.
     */
    private void pinDragCard() {
        if (dragCard == null) return;
        pager.getLocationOnScreen(loc);
        int left = ((FrameLayout.LayoutParams) dragCard.getLayoutParams()).leftMargin;
        float limit = pager.getHeight() * 0.2f;
        dragCard.setTranslationX(lastRawX - loc[0] + pager.getScrollX() - layerX() - grabDX - left);
        dragCard.setTranslationY(Math.max(-limit, Math.min(limit, lastRawY - loc[1] - grabDY)));
    }

    private void onDragMove(float rawX, float rawY) {
        if (dragCard == null) return;
        if (dragNeedsAnchor) anchor(rawX, rawY);
        lastRawX = rawX;
        lastRawY = rawY;
        pinDragCard();

        // Pages change by holding the card at the screen's edge (below); the page chips are only for tapping.
        int chip = -1;
        if (chip != dragChip) {
            dragChip = chip;
            if (tray != null) tray.setHover(chip);
            // Once per chip: asking again on every move restarts the scroll, and the pager then jumps instead.
            if (chip >= 0) pager.toPage(chip + (landing ? 1 : 0), true);
        }
        if (chip >= 0) {
            clearAim();
            clearPending();
            setEdge(0);
            return;
        }
        // Edge: the finger near it, or a quarter of the card pushed past it. Held there, the page flips.
        float x = rawX - loc[0], w = pager.getWidth();
        float cl = x - grabDX;   // the card's left edge on screen (pinDragCard keeps the grab point under the finger)
        float cr = cl + dragCard.getWidth();
        int edge = x > w - px(72) || cr > w + cardW * 0.25f ? 1 : x < px(72) || cl < -cardW * 0.25f ? -1 : 0;
        setEdge(edge);
        if (pagerSettled()) retarget(); // mid-flip the slots are flying past: decided when the page lands
    }

    private boolean pagerSettled() { return builtW > 0 && pager.getScrollX() % builtW == 0; }

    /**
     * Decides what the dragged card is over, going by the card's own centre (what the eye follows) on the page
     * that is showing. Into another slot: that card makes room. Over the middle of a single card: nothing
     * moves, and holding there lights it up as a group target.
     */
    private void retarget() {
        int cur = indexOfKey(dragKey), n = entries.size(), per = Math.max(1, cardsPerPage);
        Slots s = slots();
        int page = pager.page() - (landing ? 1 : 0);
        if (cur < 0 || page < 0 || dragCard == null) return;
        int left = ((FrameLayout.LayoutParams) dragCard.getLayoutParams()).leftMargin;
        float xr = left + dragCard.getTranslationX() + (cur < 0 ? cardW : widthOf(entries.get(cur))) / 2f - page * builtW - cardSide;
        int col = (int) Math.floor((xr + (cardStep - cardW) / 2f) / cardStep);
        col = Math.max(0, Math.min(per - 1, col));
        int cell = page * per + col, slot = s.at(cell);
        dragMiddle = page * per + xr / Math.max(1, cardStep);
        if (slot < 0 && s.next(cell) < n) {
            // Columns left empty before a wide card on the next page: in front of that card.
            clearAim();
            clearPending();
            int to = s.next(cell);
            if (to > cur) to--;
            if (to != cur) moveIfCloser(cur, to);
            return;
        }
        if (slot < 0) slot = n;
        float f = slot >= n ? 0f : (xr - s.column(slot) * cardStep) / Math.max(1, widthOf(entries.get(slot))); // 0..1 across the card
        if (slot >= n) {
            // The empty space after the last card: go to the end.
            clearAim();
            clearPending();
            if (cur != n - 1) moveEntry(cur, n - 1);
            return;
        }
        // A neighbour only gives way once the card is properly into its slot. Without this dead band a finger
        // resting on the boundary swaps the two back and forth.
        if (slot == cur || (slot == cur + 1 && f < 0.08f) || (slot == cur - 1 && f > 0.92f)) {
            clearAim();
            clearPending();
            return;
        }
        boolean wideOne = WideCards.span(entries.get(cur)) > 1 || WideCards.span(entries.get(slot)) > 1;
        if (!wideOne && entries.get(cur).stackBack == null && entries.get(slot).stackBack == null) {
            if (f >= 0.30f && f <= 0.70f) {
                clearPending();
                if (aimIndex != slot) {
                    clearAim();
                    aimIndex = slot;
                    handler.postDelayed(armGroup, 500); // a timer, not move events: a still finger sends none
                }
                return; // no reordering while aiming at a card
            }
            // On the way in, the card first crosses the near edge of the one it may be heading for the middle
            // of. Making room at once would whisk that card away before it could ever be aimed at, so wait a
            // moment: still on the edge then, it's a reorder. (Past the middle, out the far side: no wait.)
            boolean nearEdge = slot > cur ? f < 0.30f : f > 0.70f;
            if (nearEdge && !(reorderDue && pendingSlot == slot)) {
                clearAim();
                if (pendingSlot != slot) {
                    clearPending();
                    pendingSlot = slot;
                    handler.postDelayed(reorderLater, 160);
                }
                return;
            }
        }
        clearAim();
        clearPending();
        if (wideOne) moveIfCloser(cur, slot); else moveEntry(cur, slot);
    }

    private float dragMiddle;   // the held card's middle, in columns over all the card pages

    /**
     * With cards of two widths a swap can leave the held card over the same neighbour, which would swap them straight
     * back: it only happens when the held card's new place is nearer to where it is held than its old one.
     */
    private void moveIfCloser(int from, int to) {
        int[] span = spans();
        float was = new Slots(span, cardsPerPage).middle(from), will = new Slots(Slots.moved(span, from, to), cardsPerPage).middle(to);
        if (Math.abs(dragMiddle - will) < Math.abs(dragMiddle - was) - 0.05f) moveEntry(from, to);
    }

    private int pendingSlot = -1;       // slot a short dwell on its near edge will reorder into, or -1
    private boolean reorderDue;         // set while that dwell timer re-runs retarget()

    private void clearPending() {
        handler.removeCallbacks(reorderLater);
        pendingSlot = -1;
    }

    private final Runnable reorderLater = new Runnable() {
        @Override public void run() {
            if (!dragging || dragChip >= 0 || !pagerSettled()) { pendingSlot = -1; return; }
            reorderDue = true;
            retarget();
            reorderDue = false;
        }
    };

    private final Runnable armGroup = new Runnable() {
        @Override public void run() {
            if (!dragging || aimIndex < 0 || aimIndex >= entries.size()) return;
            CardView c = cardByKey.get(entries.get(aimIndex).key());
            if (c == null) return;
            if (c.entry.widget != null || (dragCard != null && dragCard.entry.widget != null)) return;   // cards don't stack
            groupTarget = c;
            c.setStackTarget(true);
        }
    };

    /** The page moved under the finger (edge flip, page chip): the card stays with the finger, not the page. */

    private void onPagerMovedInDrag() {
        if (dragCard == null || dragNeedsAnchor) return;
        pinDragCard();
        if (pagerSettled()) {
            // Landed: slot the card into the page that arrived. Posted, as this runs inside the scroll's draw pass.
            handler.removeCallbacks(retargetLater);
            handler.post(retargetLater);
        }
    }

    private final Runnable retargetLater = new Runnable() {
        @Override public void run() { if (dragging && dragChip < 0 && pagerSettled()) retarget(); }
    };

    /** @param drop false when the gesture was cancelled: the card goes to its slot, nothing is grouped or moved. */
    private void onDragEnd(boolean drop) {
        final CardView card = dragCard;
        String droppedKey = dragKey;
        AppRepo.Entry groupWith = drop && groupTarget != null ? groupTarget.entry : null;
        int aim = drop && groupTarget == null ? aimIndex : -1;
        int chip = drop ? dragChip : -1;
        cancelDrag();
        if (droppedKey == null) return;
        if (chip >= 0) moveToPage(droppedKey, chip);
        else if (aim >= 0 && aim < entries.size()) {
            // Let go over a card before it lit up as a group target: that was a move to its slot.
            int cur = indexOfKey(droppedKey);
            if (cur >= 0 && cur != aim) moveEntry(cur, aim);
        }
        if (orderDirty) { repo.saveOrder(entries); orderDirty = false; } // once per drag, not once per swap
        if (groupWith != null) { group(groupWith, droppedKey); return; } // rebuilds the pages
        if (card == null) return;
        // Glide from the finger into the slot. The card stays lit and on top until it lands, then becomes a
        // normal edit-mode card again (dimmed, with its edit outline).
        card.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(EASE)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        card.setLifted(false);
                        card.setLayerType(View.LAYER_TYPE_NONE, null);
                    }
                }).start();
    }

    /** Forgets the drag: timers, hover states, flags. Leaves the card's look to the caller. */
    private void cancelDrag() {
        handler.removeCallbacks(edgeFlip);
        handler.removeCallbacks(retargetLater);
        clearAim();
        clearPending();
        edgeDir = 0;
        showEdgeGlow(0);
        dragChip = -1;
        if (tray != null) tray.setHover(-1);
        dragging = false;
        dragNeedsAnchor = false;
        dragKey = null;
        dragCard = null;
    }

    /**
     * Resting near a screen edge flips to the next/previous page. The timer starts when the finger enters the
     * zone and is left alone while it stays there: restarting it on every move meant it never fired under a
     * real (always slightly moving) finger.
     */
    private View edgeL, edgeR;

    /** The accent glow on the edge a held card will flip the page to. */
    private void showEdgeGlow(int dir) {
        if (edgeL == null) {
            edgeL = edgeGlow(true); edgeR = edgeGlow(false);
            root.addView(edgeL, new FrameLayout.LayoutParams(px(28), -1, Gravity.LEFT));
            root.addView(edgeR, new FrameLayout.LayoutParams(px(28), -1, Gravity.RIGHT));
        }
        edgeL.setVisibility(dir < 0 ? View.VISIBLE : View.GONE);
        edgeR.setVisibility(dir > 0 ? View.VISIBLE : View.GONE);
    }

    private View edgeGlow(final boolean left) {
        View v = new View(this) {
            private final android.graphics.Paint p = new android.graphics.Paint();
            @Override protected void onDraw(android.graphics.Canvas c) {
                int a = Theme.current.accent();
                p.setShader(new android.graphics.LinearGradient(left ? 0 : getWidth(), 0, left ? getWidth() : 0, 0,
                        (a & 0x00FFFFFF) | 0x99000000, a & 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
                c.drawRect(0, 0, getWidth(), getHeight(), p);
            }
        };
        v.setVisibility(View.GONE);
        return v;
    }

    private void setEdge(int dir) {
        if (dir == edgeDir) return;
        edgeDir = dir;
        showEdgeGlow(dragging ? dir : 0);
        handler.removeCallbacks(edgeFlip);
        if (dir != 0 && pager.pageCount() > 1) handler.postDelayed(edgeFlip, 450);
    }

    private final Runnable edgeFlip = new Runnable() {
        @Override public void run() {
            if (!dragging || edgeDir == 0) return;
            int p = pager.page() + edgeDir, first = landing ? 1 : 0; // never onto the welcome page
            if (p >= first && p < pager.pageCount()) pager.toPage(p, true);
            handler.postDelayed(this, 800);
        }
    };

    /** First time edit mode runs: ccNC-style full-screen guide (see pop_bg_guide_edit_home). */
    private void maybeShowEditGuide() {
        final android.content.SharedPreferences prefs = getSharedPreferences("home", MODE_PRIVATE);
        if (prefs.getBoolean("edit_guide_seen", false)) return;
        prefs.edit().putBoolean("edit_guide_seen", true).apply();

        boolean light = Theme.current.light;
        final FrameLayout overlay = new FrameLayout(this);
        View scrim = new View(this);
        scrim.setBackgroundColor(light ? 0xB3FFFFFF : 0xB3000000);
        overlay.addView(scrim, match());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText(dev.ccnc.common.Lang.part("Edit Home"));
        title.setTextSize(26f);
        title.setTypeface(bold);
        title.setTextColor(light ? 0xFF16212A : 0xFFFFFFFF);
        panel.addView(title);

        TextView body = new TextView(this);
        body.setText(dev.ccnc.common.Lang.part("Hold and drag an app to move it.\nTap \u2212 to hide an app. Tap a hidden app to show it again."));
        body.setTextSize(17f);
        body.setTypeface(regular);
        body.setTextColor(light ? 0xFF5B6873 : 0xFFB4BEC6);
        body.setLineSpacing(px(6), 1f);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.topMargin = px(14);
        panel.addView(body, bl);

        TextView ok = new TextView(this);
        ok.setText(dev.ccnc.common.Lang.part("Got it"));
        ok.setTextSize(16f);
        ok.setTypeface(bold);
        ok.setTextColor(0xFF10161C);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(px(28), px(12), px(28), px(12));
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(px(24));
        pill.setColor(Theme.current.accent());
        ok.setBackground(pill);
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(-2, -2);
        ol.topMargin = px(28);
        panel.addView(ok, ol);

        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        overlay.addView(panel, pl);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(overlay); }
        });
        overlay.setTag("edit_guide");
        root.addView(overlay, match());
    }

    private void hideEntry(AppRepo.Entry e) {
        repo.setHidden(e.key(), true);
        entries.remove(e);
        repo.saveOrder(entries);
        if (dragging) cancelDrag();
        dev.ccnc.common.Notice.show(this, dev.ccnc.common.Lang.f("Hidden: {}", e.label));
        if (entries.isEmpty()) exitEditMode();
        reload(); // its card moves to the hidden apps after the others
    }

    // ---- card lookup helpers ----

    private interface CardOp { void apply(CardView c); }

    private void forEachCard(CardOp op) {
        if (cardLayer == null) return;
        for (int i = 0; i < cardLayer.getChildCount(); i++) {
            View v = cardLayer.getChildAt(i);
            if (v instanceof CardView) op.apply((CardView) v);
        }
    }

    /** Topmost card containing the raw screen point, or null. */
    private CardView cardAt(float rawX, float rawY) {
        CardView found = null;
        if (cardLayer == null) return null;
        for (int i = 0; i < cardLayer.getChildCount(); i++) {
            View v = cardLayer.getChildAt(i);
            if (!(v instanceof CardView) || v.getVisibility() != View.VISIBLE) continue;
            float l = screenX(v), t = screenY(v);
            if (rawX >= l && rawX <= l + v.getWidth() && rawY >= t && rawY <= t + v.getHeight()) found = (CardView) v;
        }
        return found;
    }

    private static float screenX(View v) {
        int[] l = new int[2];
        v.getLocationOnScreen(l);
        return l[0];
    }

    private static float screenY(View v) {
        int[] l = new int[2];
        v.getLocationOnScreen(l);
        return l[1];
    }

    private int indexOfKey(String key) {
        for (int i = 0; i < entries.size(); i++) if (entries.get(i).key().equals(key)) return i;
        return -1;
    }


    /** Edit-mode button next to Done: same size, outlined instead of filled. */
    private TextView outlinePill(String text) {
        TextView b = new TextView(this);
        b.setText(dev.ccnc.common.Lang.part(text));
        b.setTextSize(15f);
        b.setTypeface(bold);
        b.setGravity(Gravity.CENTER);
        b.setPadding(px(20), px(10), px(20), px(10));
        return b;
    }

    /** Edit-mode toolbar colours for the current theme: white on dark themes, dark ink on light ones. */
    private void styleEditChrome() {
        if (editHint == null) return;
        boolean light = Theme.current.light;
        editHint.setTextColor(light ? 0xA616212A : 0xA6FFFFFF);
        for (TextView b : new TextView[]{editWidget, editWelcome, editReset}) {
            if (b == null) continue;
            b.setTextColor(light ? 0xFF16212A : 0xFFFFFFFF);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(px(20));
            g.setColor(light ? 0xB3FFFFFF : 0x33FFFFFF);
            g.setStroke(Math.max(1, px(1)), light ? 0x4D203040 : 0x59FFFFFF);
            b.setBackground(g);
        }
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(px(20));
        pill.setColor(Theme.current.accent());
        editDone.setBackground(pill);
    }

    // ---- stacks: two half-height cards sharing one slot ----

    private CardView groupTarget;       // lit: dropping the dragged card here groups the two

    private void clearAim() {
        handler.removeCallbacks(armGroup);
        aimIndex = -1;
        if (groupTarget != null) groupTarget.setStackTarget(false);
        groupTarget = null;
    }

    /** Groups the dropped card under the one it was held over (the target stays on top). */
    private void group(AppRepo.Entry target, String droppedKey) {
        List<String[]> st = repo.stacks();
        st.add(new String[]{target.key(), droppedKey});
        repo.saveStacks(st);
        reload();
    }

    private void unstack(AppRepo.Entry e) {
        List<String[]> st = repo.stacks();
        for (int i = st.size() - 1; i >= 0; i--) if (st.get(i)[0].equals(e.key()) || st.get(i)[1].equals(e.key())) st.remove(i);
        repo.saveStacks(st);
        reload();
    }

    private String labelOf(String key) {
        for (AppRepo.Entry e : repo.load(true)) if (e.key().equals(key)) return e.label;
        return key;
    }

    private void showThemes() {
        java.util.List<Theme> all = Theme.all(this); // built-in, then installed theme packs
        if (dev.ccnc.common.Fonts.kia()) all.remove(Theme.HYUNDAI); // brand theme
        final String[] ids = new String[all.size() + 1];
        String[] names = new String[ids.length];
        ids[0] = Theme.AUTO;
        names[0] = "Auto (Night with Headlights)";
        for (int i = 0; i < all.size(); i++) {
            ids[i + 1] = all.get(i).id;
            names[i + 1] = all.get(i).name;
        }
        int checked = java.util.Arrays.asList(ids).indexOf(Theme.savedId(this));
        new dev.ccnc.common.Popup(this, "Theme", null).options(names, checked, new dev.ccnc.common.Popup.Pick() {
                    @Override public void onPick(int which) {
                        boolean other = !ids[which].equals(Theme.savedId(HomeActivity.this));
                        Theme.choose(HomeActivity.this, ids[which]);
                        if (other) { dev.ccnc.common.ThemeVideoPrompt.follow(HomeActivity.this, ids[which]); offerVideoRestart(); }
                        refreshTheme();
                        openThemePage(ids[which]);
                    }
                }).show();
    }

    /**
     * The picked theme's start-up video goes in (or ccNC's comes back) without NEMESIS's countdown: once it's done,
     * ccNC asks about the restart here if Home is in front (else Setup does when it's next left or opened).
     */
    private void offerVideoRestart() {
        final Context app = getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            long now = android.os.SystemClock.uptimeMillis(), start = now + 5000, until = now + 15 * 60 * 1000L;
            while (!ThemeVideo.busy() && android.os.SystemClock.uptimeMillis() < start) android.os.SystemClock.sleep(250);
            while (ThemeVideo.busy() && android.os.SystemClock.uptimeMillis() < until) android.os.SystemClock.sleep(1000);
            if (!ThemeVideo.offer(app)) return;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (!resumed || isFinishing()) return;
                try {
                    new dev.ccnc.common.Popup(HomeActivity.this, "Start-up Video Changed",
                            "Restart now to see it the next time you start the car, or it changes at the next restart.")
                            .buttons(new String[]{"Later", "Restart Now"}, new dev.ccnc.common.Popup.Pick() {
                                @Override public void onPick(int i) {
                                    ThemeVideo.asked(app);
                                    if (i != 1) return;
                                    new Thread(new Runnable() { @Override public void run() {
                                        String r = dev.ccnc.common.SystemChanges.restart();
                                        android.util.Log.w("ccncThemeVideo", "restart didn't happen: " + r);
                                    } }, "ccncRestart").start();
                                }
                            }).show();
                } catch (Throwable t) { /* gone: Setup offers it */ }
            } });
        } }, "ccncThemeVideoOffer").start();
    }

    /** A theme with its own font or start-up video: Setup's Theme Settings tab, with a choice for each. */
    private void openThemePage(String themeId) {
        if (themeId == null || !themeId.startsWith("pack.")) return;
        String pack = themeId.substring(5);
        dev.ccnc.common.ThemePacks.Pack p = dev.ccnc.common.ThemePacks.find(this, pack);
        if (p == null || !p.extras()) return;
        try {
            startActivity(new Intent().setClassName("dev.ccnc.settings", "dev.ccnc.settings.MainActivity")
                    .putExtra("open", "com.android.ThemeSettings").putExtra("tab_title", "Theme Settings")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) { android.util.Log.w("ccncHome", "theme page: " + t); }
    }

    /** Re-reads the saved theme and redraws everything if it changed. */
    private static final int R_ACCENT = 0x7f0f0001; // view tag key (any id with the app package prefix)

    /** Auto theme: Day or Night as the car's display mode and headlights change, within a few seconds. */
    private static final long DAY_NIGHT_MS = 3000;
    private final Runnable dayNightTick = new Runnable() { @Override public void run() {
        if (!resumed) return;
        if (Theme.AUTO.equals(Theme.savedId(HomeActivity.this)) && Theme.resolve(Theme.AUTO) != Theme.current) refreshTheme();
        handler.postDelayed(this, DAY_NIGHT_MS);
    } };

    private void refreshTheme() {
        // Setup's Font choice changed: everything on screen was built with the old faces.
        if (dev.ccnc.common.Fonts.refresh(this)) { if (!isFinishing()) recreate(); return; }
        Theme.loadAccent(this); // Settings may have changed it (ThemeProvider)
        Theme t = Theme.resolve(this, Theme.savedId(this));
        String iconsBefore = dev.ccnc.common.Palette.ICONS;
        applySharedPalette();
        // Setup's Card Style. Against the pages, not the style before: Quick Control or a call may have applied it already.
        boolean restyled = builtW > 0 && builtKia != dev.ccnc.common.CardStyle.kia();
        String iconsNow = dev.ccnc.common.Palette.ICONS;
        updateWelcomeWeather(); // its art is inked for light or dark (and by the clock, day or night may have changed)
        if (!entries.isEmpty() && (iconsBefore == null ? iconsNow != null : !iconsBefore.equals(iconsNow))) {
            reload(); // the cards' icons come from the new theme pack (or back to the built-in set)
        }
        if (t == Theme.current && root.getTag() == t && root.getTag(R_ACCENT) != null && (Integer) root.getTag(R_ACCENT) == Theme.accentOverride && !restyled) return;
        root.setTag(R_ACCENT, Theme.accentOverride);
        Theme.current = t;
        root.setTag(t);
        if (getWindow().getDecorView().getBackground() != null)   // none once Background covers the window (Backdrop.Cover)
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(t.bg[0]));
        styleEditChrome();
        if (restyled) buildPages();   // the cards' width and spacing differ
        invalidateAll(root);
    }

    /** Home draws its cards from Theme, but the shared Palette (theme pack icons and wallpaper, Chrome) follows too. */
    private void applySharedPalette() {
        String sid = Theme.savedId(this);
        dev.ccnc.common.Themes.set(Theme.AUTO.equals(sid) ? dev.ccnc.common.Themes.resolve(sid)
                : dev.ccnc.common.Themes.find(this, sid), Theme.accentOverride);
        dev.ccnc.common.CardStyle.use(HomePrefs.get(this).getString(dev.ccnc.common.CardStyle.KEY, null));
    }

    private static void invalidateAll(View v) {
        v.invalidate();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) invalidateAll(g.getChildAt(i));
        }
    }

    /** Valet on: the valet face covers Home (edit mode closed first); off: it goes. */
    private void showValet(Valet.Mode m) {
        if (m == Valet.Mode.OFF) {
            if (valetView != null) {
                root.removeView(valetView);
                valetView = null;
                updateMap();
                if (resumed) intro.resume();   // a Restart / What's New held back while valet was on
            }
            return;
        }
        if (editing) exitEditMode();
        intro.hide();   // Restart Now must not be reachable in valet mode
        if (valetView == null) {
            // A finger already down on Home would finish its tap there: end that touch first.
            long now = android.os.SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            valetView = new ValetView(this, bold, regular);
            root.addView(valetView, new FrameLayout.LayoutParams(-1, -1));
        }
        valetView.bringToFront();
        valetView.setMode(m);
        updateMap();
    }

    private void launch(Intent i, String what) {
        try {
            startActivity(i);
            overridePendingTransition(0, 0);
        } catch (ActivityNotFoundException ex) {
            dev.ccnc.common.Notice.warn(this, dev.ccnc.common.Lang.f("{} is not available", what));
        } catch (SecurityException ex) {
            dev.ccnc.common.Notice.warn(this, dev.ccnc.common.Lang.f("{} can't be opened from here", what));
        }
    }

    // ---- helpers ----

    private void loadFonts() {
        // ccNC's own typeface (Hyundai Sans / Kia Signature, assets), else the unit's Mobis fonts.
        bold = dev.ccnc.common.Fonts.get(this, dev.ccnc.common.Fonts.BOLD);
        regular = dev.ccnc.common.Fonts.get(this, dev.ccnc.common.Fonts.REGULAR);
        if (!hasAsset("fonts/" + dev.ccnc.common.Fonts.brand(this) + "/sans_bold.ttf")) {
            bold = font("/system/fonts/Mobis-Bold.ttf", bold);
            regular = font("/system/fonts/Mobis-Regular.ttf", regular);
        }
    }

    private boolean hasAsset(String path) {
        try {
            getAssets().open(path).close();
            return true;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    private static Typeface font(String path, Typeface fallback) {
        try {
            if (new File(path).canRead()) return Typeface.createFromFile(path);
        } catch (RuntimeException ignored) {
        }
        return fallback;
    }

    private int dialogTheme() {
        return Theme.current.light ? AlertDialog.THEME_HOLO_LIGHT : AlertDialog.THEME_HOLO_DARK;
    }

    private int px(float d) { return Math.round(d * dp); }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }
}
