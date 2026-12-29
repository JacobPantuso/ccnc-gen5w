package dev.ccnc.radio;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import dev.ccnc.common.Bg;
import dev.ccnc.common.CarMedia;
import dev.ccnc.common.Palette;

/** ccNC-style AM/FM radio on the unit's own tuner service, and SiriusXM on the unit's SiriusXM service. */
public final class MainActivity extends Activity implements Radio.Listener, RadioView.Actions, SxmView.Actions, SideColumn.Actions, Sxm.Listener {

    private Radio.Backend backend;
    private Sxm.Backend sxm;
    private RadioView view;
    private SxmView sxmView;
    private SideColumn side;
    private Favorites favorites;
    private StationArt art;
    private Sxm.State sxmState;
    /** The SiriusXM screen is showing (kept across pause / resume). */
    private boolean sxmShown;
    private boolean hasSxm, resumed, sxmStarted;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        dev.ccnc.common.Themes.apply(this); // shared ccNC theme
        favorites = new Favorites(this);
        art = new StationArt(this);
        boolean car = hasClass("com.hkmc.media.MicomRadioManager");
        backend = car ? new HkmcBackend(this, art) : new DemoBackend(art);
        sxm = hasClass("com.hkmc.media.sxm65h.Manager") ? new SxmHkmcBackend(this) : new SxmDemoBackend();
        if (backend.isDemo()) { DemoBackend.seed(favorites); hasSxm = true; }

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout bar = dev.ccnc.common.Chrome.topBar(this, "Radio");
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1, Palette.px(this, 56)));
        content.addView(bar);
        FrameLayout pages = new FrameLayout(this);
        side = new SideColumn(this, this);
        view = new RadioView(this, this, side);
        sxmView = new SxmView(this, this, side);
        pages.addView(view, new FrameLayout.LayoutParams(-1, -1));
        pages.addView(sxmView, new FrameLayout.LayoutParams(-1, -1));
        content.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        side.setSiriusXm(hasSxm);
        if (getIntent() != null && "sxm".equals(getIntent().getStringExtra("tab"))) sxmShown = true; // emulator screenshots
        hardKey(getIntent());
        showPage();
        refreshFavorites();
    }

    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        if (i != null && i.getStringExtra("tab") != null) { sxmShown = "sxm".equals(i.getStringExtra("tab")) && hasSxm; showPage(); }
        if (hardKey(i)) showPage();
    }

    /**
     * The band key the driver pressed (ccNC Home opens ccNC Radio with it, dev.ccnc.action.HARD_KEY): the mode
     * service has already switched the source, so ccNC only shows that band, whatever the lagging feed says, and
     * keeps the stock screen (which the key also opens) from staying in front. True when it was a band key.
     */
    private boolean hardKey(android.content.Intent i) {
        if (i == null || !"dev.ccnc.action.HARD_KEY".equals(i.getAction())) return false;
        String k = i.getStringExtra("key");
        if (k == null) return false;
        i.setAction(null);     // handled once (a recreated activity sees the same intent)
        keyUntil = android.os.SystemClock.uptimeMillis() + GUARD_MS;
        raised = 0;
        guard(GUARD_MS);
        if (k.endsWith(".AM_SHORTCUT")) { sxmShown = false; backend.follow(true, GUARD_MS); }
        else if (k.endsWith(".FM1_SHORTCUT") || k.endsWith(".FM2_SHORTCUT")) { sxmShown = false; backend.follow(false, GUARD_MS); }
        else if (k.endsWith(".SXM_SHORTCUT")) sxmShown = true;
        else return false;
        android.util.Log.i(HkmcBackend.TAG, "band key " + k.substring(k.lastIndexOf('.') + 1));
        return true;
    }

    // ---- The stock radio's screen
    // A source change through the mode service (a band key, or ccNC's own launchMode, even with foreground = false)
    // makes the stock radio's service open its own screen 50..500 ms later, after ccNC Radio is already up. For a
    // few seconds after such a change, ccNC Radio comes back to the front when that screen covers it.

    private static final long GUARD_MS = 3000;
    private final android.os.Handler guardHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile long guardUntil, keyUntil;
    /** Times ccNC Radio came back in front during the current guard: at most {@link #MAX_RAISES}. */
    private volatile int raised;
    private static final int MAX_RAISES = 3;

    private void guard(long ms) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now > guardUntil) raised = 0;    // a new guard; one still running keeps its count
        guardUntil = now + ms;
    }

    private final Runnable guardCheck = new Runnable() { @Override public void run() {
        if (resumed || isFinishing() || android.os.SystemClock.uptimeMillis() > guardUntil) return;
        if (STOCK_RADIO.equals(topPackage())) {
            if (raised >= MAX_RAISES) return;
            raised++;
            android.util.Log.i(HkmcBackend.TAG, "stock radio screen came up: ccNC Radio back in front");
            try {
                startActivity(new android.content.Intent(MainActivity.this, MainActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            } catch (Throwable t) { android.util.Log.w(HkmcBackend.TAG, "can't come back in front", t); }
        }
        guardHandler.postDelayed(this, 80);
    } };

    private static final String STOCK_RADIO = "com.hkmc.av.app.radiona";

    private String topPackage() {
        try {
            java.util.List<android.app.ActivityManager.RunningTaskInfo> t =
                    ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).getRunningTasks(1);
            return t.isEmpty() ? "" : t.get(0).topActivity.getPackageName();
        } catch (Throwable e) { return ""; }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        backend.start(this);
        if (sxmShown) startSxm();
        car.execute(new Runnable() { @Override public void run() {
            // Pick up favourites saved in the stock radio since last time.
            if (favorites.importStock(MainActivity.this)) refreshFavorites();
            if (backend.isDemo()) return;
            // HD Radio logos the HD service saved while ccNC was closed (stations heard in the stock radio too)
            art.scanHd();
            runOnUiThread(new Runnable() { @Override public void run() { view.invalidate(); } });
            final boolean has = CarMedia.hasSiriusXm(MainActivity.this);
            int cur = CarMedia.currentMode(MainActivity.this);
            final boolean sxmPlaying = has && cur == CarMedia.MODE_SXM;
            if (sxmShown && has) {
                if (!sxmPlaying) { guard(GUARD_MS); CarMedia.selectMode(MainActivity.this, CarMedia.MODE_SXM); }
            } else if (CarMedia.isRadioMode(cur)) {
                // The mode service knows the band that plays; the tuner's status and the feed can lag behind it or
                // answer for the other band.
                // A band key just pressed wins (the mode service may not have switched yet).
                if (android.os.SystemClock.uptimeMillis() > keyUntil) backend.follow(cur == CarMedia.MODE_AM, 1500);
            } else if (!sxmPlaying && cur >= 0) {
                // The tuner only plays once radio is the car's audio source (until now that took the steering wheel's
                // MODE key): pick the last radio band in the background.
                int last = CarMedia.lastRadioMode(MainActivity.this);
                guard(GUARD_MS);
                CarMedia.selectMode(MainActivity.this, last);
                backend.follow(last == CarMedia.MODE_AM, GUARD_MS);
            }
            runOnUiThread(new Runnable() { @Override public void run() {
                hasSxm = has;
                side.setSiriusXm(has);
                view.invalidate();
                if (sxmPlaying && !sxmShown) { sxmShown = true; showPage(); startSxm(); }  // SiriusXM is playing: show it
                if (!has && sxmShown) { sxmShown = false; showPage(); }
            } });
        } });
    }

    @Override protected void onPause() {
        resumed = false;
        guardHandler.removeCallbacks(guardCheck);
        if (android.os.SystemClock.uptimeMillis() < guardUntil) guardHandler.postDelayed(guardCheck, 50);
        backend.stop();
        stopSxm();
        super.onPause();
    }

    /** Car calls (mode service, tuner), in order, off the UI thread. */
    private final java.util.concurrent.ExecutorService car = java.util.concurrent.Executors.newSingleThreadExecutor();

    private void showPage() {
        view.setVisibility(sxmShown ? View.GONE : View.VISIBLE);
        sxmView.setVisibility(sxmShown ? View.VISIBLE : View.GONE);
        playing();
    }

    /** Tells the left column what plays, for the highlighted favourite. */
    private void playing() {
        if (sxmState != null) side.setSxmArt(sxmState.art);
        if (sxmShown) side.setPlaying(Radio.KIND_SXM, sxmState == null ? 0 : sxmState.current);
        else if (last != null) side.setPlaying(Radio.isAm(last.band) ? Radio.KIND_AM : Radio.KIND_FM, Radio.units(last.band, last.frequency));
    }

    private void startSxm() {
        if (sxmStarted || !resumed) return;
        sxmStarted = true;
        sxm.start(this);
    }

    private void stopSxm() {
        if (!sxmStarted) return;
        sxmStarted = false;
        sxm.stop();
    }

    /** Radio as the car's source on this band, then the tuner's own band change (the stock radio does both). */
    private void sourceFor(int band) {
        if (backend.isDemo()) return;
        int want = Radio.isAm(band) ? CarMedia.MODE_AM : CarMedia.MODE_FM;
        int cur = CarMedia.currentMode(this);
        if (cur != want && !(want == CarMedia.MODE_FM && cur == CarMedia.MODE_FM2)) {
            // A normal app has no other way to change the car's mode (the stock radio does it in its own process,
            // tying the mode to its audio focus), and the stock radio's service may open its screen for it.
            guard(GUARD_MS);
            CarMedia.selectMode(this, want);
            backend.follow(want == CarMedia.MODE_AM, GUARD_MS);
        }
    }

    private Radio.State last;

    private void refreshFavorites() {
        final java.util.List<Radio.Preset> l = favorites.all();
        runOnUiThread(new Runnable() { @Override public void run() { side.setFavorites(l, art); view.setFavorites(l, art); sxmView.invalidate(); } });
    }

    private void toast(final String t) {
        runOnUiThread(new Runnable() { @Override public void run() { dev.ccnc.common.Notice.show(MainActivity.this, t); } });
    }

    // ---- FM / AM

    @Override public void favorite() {
        final Radio.State s = last;
        if (s == null || !s.live || s.frequency <= 0) return;
        final int kind = Radio.isAm(s.band) ? Radio.KIND_AM : Radio.KIND_FM;
        final int u = Radio.units(s.band, s.frequency);
        String n = s.station != null && !s.station.isEmpty() ? s.station : s.feedFreq == u || s.feedFreq == s.frequency ? s.feedName : "";
        final String name = n;
        car.execute(new Runnable() { @Override public void run() {
            if (favorites.contains(kind, u)) {
                favorites.remove(kind, u);
                toast(dev.ccnc.common.Lang.f("{} removed from favorites.", kind == Radio.KIND_AM ? u + " AM" : String.format(java.util.Locale.US, "%.1f FM", u / 100f)));
            } else if (favorites.add(kind, u, name) < 0) {
                toast(dev.ccnc.common.Lang.f("All {} favorites are in use. Remove one first.", Favorites.MAX));
            }
            android.util.Log.i(HkmcBackend.TAG, "favourite " + kind + ":" + u + " -> " + favorites.contains(kind, u) + " (" + favorites.count() + ")");
            refreshFavorites();
        } });
    }

    @Override public void removeFavorite(final Radio.Preset p) {
        car.execute(new Runnable() { @Override public void run() { favorites.remove(p.kind, p.value); refreshFavorites(); } });
    }

    private void siriusXm() {
        if (!hasSxm) { toast("SiriusXM isn't available on this car."); return; }
        sxmShown = true;
        sxmView.reset();
        showPage();
        startSxm();
        car.execute(new Runnable() { @Override public void run() {
            if (backend.isDemo()) return;
            if (CarMedia.currentMode(MainActivity.this) != CarMedia.MODE_SXM) {
                int r = CarMedia.selectMode(MainActivity.this, CarMedia.MODE_SXM);
                android.util.Log.i(HkmcBackend.TAG, "SiriusXM source -> " + r);
            }
        } });
    }

    @Override public void onRadio(final Radio.State s) {
        // Band and preset changes run on the car thread now; the view is only touched on the main thread.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) { last = s; playing(); view.setState(s); nameFavorite(s); }
        else runOnUiThread(new Runnable() { @Override public void run() { last = s; playing(); view.setState(s); nameFavorite(s); } });
    }

    /** A favourite saved before its RDS name arrived gets the name now. */
    private void nameFavorite(Radio.State s) {
        if (s.station == null || s.station.isEmpty() || s.frequency <= 0) return;
        final int kind = Radio.isAm(s.band) ? Radio.KIND_AM : Radio.KIND_FM, u = Radio.units(s.band, s.frequency);
        final String n = s.station;
        car.execute(new Runnable() { @Override public void run() {
            if (!favorites.contains(kind, u)) return;
            for (Radio.Preset p : favorites.all()) if (p.kind == kind && p.value == u && p.name.isEmpty()) { favorites.rename(kind, u, n); refreshFavorites(); }
        } });
    }

    @Override public void seek(boolean up) { backend.seek(up); }

    @Override public void tune(int raw) { backend.tune(raw); }

    @Override public void preset(final Radio.Preset p) {
        if (p == null) return;
        if (p.isSxm()) {
            if (!hasSxm) { toast("SiriusXM isn't available on this car."); return; }
            siriusXm();
            tuneSxm(p.value);
            return;
        }
        leaveSxm();
        car.execute(new Runnable() { @Override public void run() {
            sourceFor(p.isAm() ? Radio.AM1 : Radio.FM1);
            backend.selectPreset(p);
        } });
    }

    // ---- SiriusXM

    @Override public void onSxm(Sxm.State s) {
        sxmState = s;
        playing();
        sxmView.setState(s);
        if (s.current > 0 && !s.name.isEmpty() && favorites.contains(Radio.KIND_SXM, s.current)) {
            final int ch = s.current; final String n = s.name;
            car.execute(new Runnable() { @Override public void run() { favorites.rename(Radio.KIND_SXM, ch, n); } });
        }
    }

    /** Back from the SiriusXM screen to the tuner. */
    private void leaveSxm() {
        if (!sxmShown) return;
        sxmShown = false;
        stopSxm();
        showPage();
    }

    @Override public void source(int source) {
        if (source == SideColumn.SXM) {
            if (sxmShown) sxmView.reset(); else siriusXm();
            return;
        }
        leaveSxm();
        final boolean am = source == SideColumn.AM;
        final int band = am ? Radio.AM1 : Radio.FM1;
        final Radio.State s = last;
        final boolean same = s != null && Radio.isAm(s.band) == am;
        car.execute(new Runnable() { @Override public void run() { sourceFor(band); if (!same) backend.band(band); } });
    }

    @Override public void tuneSxm(int channel) {
        sxm.tune(channel);
        car.execute(new Runnable() { @Override public void run() {
            if (!backend.isDemo() && CarMedia.currentMode(MainActivity.this) != CarMedia.MODE_SXM) CarMedia.selectMode(MainActivity.this, CarMedia.MODE_SXM);
        } });
    }

    @Override public void favoriteSxm() {
        final Sxm.State s = sxmState;
        if (s == null || s.current <= 0) return;
        final int ch = s.current;
        final String name = s.name;
        car.execute(new Runnable() { @Override public void run() {
            if (favorites.contains(Radio.KIND_SXM, ch)) { favorites.remove(Radio.KIND_SXM, ch); toast(dev.ccnc.common.Lang.f("{} removed from favorites.", dev.ccnc.common.Lang.f("Channel {}", ch))); }
            else if (favorites.add(Radio.KIND_SXM, ch, name) < 0) toast(dev.ccnc.common.Lang.f("All {} favorites are in use. Remove one first.", Favorites.MAX));
            refreshFavorites();
        } });
    }

    @Override public boolean isFavoriteSxm(int channel) { return channel > 0 && favorites.contains(Radio.KIND_SXM, channel); }

    private static boolean hasClass(String n) {
        try { Class.forName(n); return true; } catch (Throwable t) { return false; }
    }
}
