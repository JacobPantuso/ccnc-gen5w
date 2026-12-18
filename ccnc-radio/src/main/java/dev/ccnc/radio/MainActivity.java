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
public final class MainActivity extends Activity implements Radio.Listener, RadioView.Actions, SxmView.Actions, Sxm.Listener {

    private Radio.Backend backend;
    private Sxm.Backend sxm;
    private RadioView view;
    private SxmView sxmView;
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
        view = new RadioView(this, this);
        sxmView = new SxmView(this, this);
        pages.addView(view, new FrameLayout.LayoutParams(-1, -1));
        pages.addView(sxmView, new FrameLayout.LayoutParams(-1, -1));
        content.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        view.setSiriusXm(hasSxm);
        if (getIntent() != null && "sxm".equals(getIntent().getStringExtra("tab"))) sxmShown = true; // emulator screenshots
        showPage();
        refreshFavorites();
    }

    @Override protected void onNewIntent(android.content.Intent i) {
        super.onNewIntent(i);
        if (i != null && i.getStringExtra("tab") != null) { sxmShown = "sxm".equals(i.getStringExtra("tab")) && hasSxm; showPage(); }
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
            boolean creta = dev.ccnc.common.Creta.is();
            if (!creta) { // Creta Electric India has FM / AM only.
                art.scanHd();
                runOnUiThread(new Runnable() { @Override public void run() { view.invalidate(); } });
            }
            final boolean has = !creta && CarMedia.hasSiriusXm(MainActivity.this);
            int cur = CarMedia.currentMode(MainActivity.this);
            final boolean sxmPlaying = has && cur == CarMedia.MODE_SXM;
            if (sxmShown && has) {
                if (!sxmPlaying) CarMedia.selectMode(MainActivity.this, CarMedia.MODE_SXM);
            } else if (!sxmPlaying && !CarMedia.isRadioMode(cur)) {
                // The tuner only plays once radio is the car's audio source (until now that took the steering wheel's
                // MODE key): pick the last radio band in the background, the stock radio screen stays away.
                CarMedia.selectMode(MainActivity.this, CarMedia.lastRadioMode(MainActivity.this));
            }
            runOnUiThread(new Runnable() { @Override public void run() {
                hasSxm = has;
                view.setSiriusXm(has);
                if (sxmPlaying && !sxmShown) { sxmShown = true; showPage(); startSxm(); }  // SiriusXM is playing: show it
                if (!has && sxmShown) { sxmShown = false; showPage(); }
            } });
        } });
    }

    @Override protected void onPause() {
        resumed = false;
        backend.stop();
        stopSxm();
        super.onPause();
    }

    /** Car calls (mode service, tuner), in order, off the UI thread. */
    private final java.util.concurrent.ExecutorService car = java.util.concurrent.Executors.newSingleThreadExecutor();

    private void showPage() {
        view.setVisibility(sxmShown ? View.GONE : View.VISIBLE);
        sxmView.setVisibility(sxmShown ? View.VISIBLE : View.GONE);
        view.setSxm(sxmState == null ? new java.util.HashMap<Integer, android.graphics.Bitmap>() : sxmState.art,
                sxmShown && sxmState != null ? sxmState.current : 0);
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
        if (cur != want && !(want == CarMedia.MODE_FM && cur == CarMedia.MODE_FM2))
            CarMedia.selectMode(this, want);
    }

    private Radio.State last;

    private void refreshFavorites() {
        final java.util.List<Radio.Preset> l = favorites.all();
        runOnUiThread(new Runnable() { @Override public void run() { view.setFavorites(l, art); sxmView.invalidate(); } });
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
                toast(String.format(java.util.Locale.US, kind == Radio.KIND_AM ? "%d AM removed from favorites." : "%.1f FM removed from favorites.",
                        kind == Radio.KIND_AM ? (Object) u : (Object) (u / 100f)));
            } else if (favorites.add(kind, u, name) < 0) {
                toast("All " + Favorites.MAX + " favorites are in use. Remove one first.");
            }
            android.util.Log.i(HkmcBackend.TAG, "favourite " + kind + ":" + u + " -> " + favorites.contains(kind, u) + " (" + favorites.count() + ")");
            refreshFavorites();
        } });
    }

    @Override public void removeFavorite(final Radio.Preset p) {
        car.execute(new Runnable() { @Override public void run() { favorites.remove(p.kind, p.value); refreshFavorites(); } });
    }

    @Override public void siriusXm() {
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
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) { last = s; view.setState(s); nameFavorite(s); }
        else runOnUiThread(new Runnable() { @Override public void run() { last = s; view.setState(s); nameFavorite(s); } });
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

    @Override public void band(final int band) {
        car.execute(new Runnable() { @Override public void run() { sourceFor(band); backend.band(band); } });
    }

    @Override public void radioSource() {
        final Radio.State s = last;
        if (s == null) return;
        car.execute(new Runnable() { @Override public void run() { sourceFor(s.band); } });
    }

    @Override public void tune(int raw) { backend.tune(raw); }

    @Override public void preset(final Radio.Preset p) {
        if (p == null) return;
        if (p.isSxm()) {
            if (!hasSxm) { toast("SiriusXM isn't available on this car."); return; }
            siriusXm();
            tuneSxm(p.value);
            return;
        }
        car.execute(new Runnable() { @Override public void run() {
            sourceFor(p.isAm() ? Radio.AM1 : Radio.FM1);
            backend.selectPreset(p);
        } });
    }

    // ---- SiriusXM

    @Override public void onSxm(Sxm.State s) {
        sxmState = s;
        sxmView.setState(s);
        view.setSxm(s.art, sxmShown ? s.current : 0);
        if (s.current > 0 && !s.name.isEmpty() && favorites.contains(Radio.KIND_SXM, s.current)) {
            final int ch = s.current; final String n = s.name;
            car.execute(new Runnable() { @Override public void run() { favorites.rename(Radio.KIND_SXM, ch, n); } });
        }
    }

    @Override public void radioTab(int tab) {
        sxmShown = false;
        stopSxm();
        showPage();
        view.showFavorites(tab == 2);
        if (tab == 2) return;   // Favorites: SiriusXM keeps playing until a station is picked
        final int band = tab == 1 ? Radio.AM1 : Radio.FM1;
        final Radio.State s = last;
        final boolean same = s != null && Radio.isAm(s.band) == (tab == 1);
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
            if (favorites.contains(Radio.KIND_SXM, ch)) { favorites.remove(Radio.KIND_SXM, ch); toast("Channel " + ch + " removed from favorites."); }
            else if (favorites.add(Radio.KIND_SXM, ch, name) < 0) toast("All " + Favorites.MAX + " favorites are in use. Remove one first.");
            refreshFavorites();
        } });
    }

    @Override public boolean isFavoriteSxm(int channel) { return channel > 0 && favorites.contains(Radio.KIND_SXM, channel); }

    private static boolean hasClass(String n) {
        try { Class.forName(n); return true; } catch (Throwable t) { return false; }
    }
}
