package dev.ccnc.media;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import dev.ccnc.common.Art;
import dev.ccnc.common.Bg;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/**
 * ccNC Media: media home (now-playing card + one thumbnail per source) and the now-playing
 * screen. Layout numbers come from the recovered mediahome QML (tiles 272x272, spacing 40,
 * title 30 SemiBold, sub text 28 at #80dfedfe, card title 50 / sub 32, art 472). Widths follow the real screen
 * (1920 gives exactly those): on the 8" unit the card, tiles and gaps narrow so all four tiles fit, and the
 * now-playing text, bar and buttons keep to the space left of the art.
 */
public final class MainActivity extends Activity implements Media.Source.Listener {

    // name shown (ccNC string), package, activity, icon asset
    private static final String[][] SOURCES = {
            {"Radio", "com.hkmc.av.app.radiona", ".RadioMainActivity", "me_ic_mode_radio_160_n.png"},
            {"USB Music", "com.daudio.av.app.usbmusic", ".ui.MusicActivity", "me_ic_mode_usbmusic_n.png"},
            {"Bluetooth Audio", "com.daudio.av.app.btaudio.ui", ".BtMusicMainActivity", "me_ic_mode_btaudio_n.png"},
    };
    // The phone projection tile, only while a phone is connected: see refreshProjection(). Android Auto's screen
    // isn't exported (openAndroidAuto()).
    private static final String[] CARPLAY = {"Apple CarPlay", "com.daudio.app.dipo", ".ui.DipoActivity", "me_ic_mode_cp_n.png"};
    private static final String[] ANDROID_AUTO = {"Android Auto", "com.google.android.projection.sink", "", "me_ic_mode_aa_n.png"};
    /** ModeManager media modes while a phone is connected (ModeType.DIPO / GPM), as ccNC Home's Projection reads them. */
    private static final int MODE_DIPO = 0x73, MODE_GPM = 0x74;
    private static final String ACTION_MODE_AVAILABLE = "com.hkmc.intent.action.MEDIA_MODE_AVAILABLE";

    /** The source tiles. SiriusXM has no tile of its own: it lives under Radio (ccNC Radio's SiriusXM tab). */
    private String[][] sources = SOURCES;
    static final String SXM = "SiriusXM";
    private boolean car;
    /** Off the car: the projection state to show (carplay / aa / none), from the demo_projection extra. */
    private String demoProjection = "none";
    /** The projection that last sent a real track here, and that track: the tie-break, and one mode check a track. */
    private String lastProjection, checkedTrack;

    private Media.Source active;
    private final Map<String, Media.State> known = new HashMap<String, Media.State>();
    private String current;       // source name of the latest feed, or null
    private Media.State now = new Media.State();
    private Home home;
    private Player player;
    private final Map<String, Bitmap> bmp = new HashMap<String, Bitmap>();

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        dev.ccnc.common.Themes.apply(this);
        car = false;
        try { Class.forName("com.hkmc.mode.ModeManager"); car = true; } catch (Throwable t) { }
        demo(getIntent());
        active = car ? new VehicleSource(this) : new DemoSource();
        now.title = null; now.artist = null; now.album = null; now.durationMs = 0; now.positionMs = 0; now.playing = false;

        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        col.addView(dev.ccnc.common.Chrome.topBar(this, "Media"),
                new LinearLayout.LayoutParams(-1, dev.ccnc.common.Palette.px(this, 64)));
        FrameLayout body = new FrameLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
        lp.bottomMargin = 90;
        col.addView(body, lp);
        home = new Home(this);
        player = new Player(this);
        player.setVisibility(View.GONE);
        body.addView(home, new FrameLayout.LayoutParams(-1, -1));
        body.addView(player, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
    }

    /** The car's MEDIA key (ccNC Home's HardKeyReceiver) opens the source list, like the stock MediaGate. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i != null && "dev.ccnc.action.HARD_KEY".equals(i.getAction())) showPlayer(false);
        if (demo(i)) refreshProjection();
    }

    @Override protected void onStart() {
        super.onStart();
        refreshProjection();
        if (car) registerReceiver(modes, new android.content.IntentFilter(ACTION_MODE_AVAILABLE));
        active.start(this);
    }

    @Override protected void onStop() {
        super.onStop();
        if (car) try { unregisterReceiver(modes); } catch (Throwable ignored) { }
        active.stop();
    }

    /** A phone connected or disconnected: the projection tile follows. */
    private final android.content.BroadcastReceiver modes = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { refreshProjection(); }
    };

    /** Off the car only: demo_projection (carplay / aa / none) sets the projection state. */
    private boolean demo(Intent i) {
        if (car || i == null) return false;
        String d = i.getStringExtra("demo_projection");
        if (d == null) return false;
        demoProjection = d;
        return true;
    }

    /**
     * The projection tile after Radio / USB / Bluetooth: the one a phone is connected with, none without a phone.
     * Never both: with two phones connected, the one that has the sound (or played last here), else CarPlay.
     */
    private void refreshProjection() {
        boolean cp, aa;
        int mode = -1;
        if (car) {
            cp = false; aa = false;
            for (int m : dev.ccnc.common.CarMedia.availableModes(this)) {
                if (m == MODE_DIPO) cp = true;
                if (m == MODE_GPM) aa = true;
            }
            if (cp && aa) mode = dev.ccnc.common.CarMedia.currentMode(this);
        } else {
            cp = "carplay".equals(demoProjection);
            aa = "aa".equals(demoProjection);
        }
        if (cp && aa) {
            boolean aaFirst = mode == MODE_GPM || (mode != MODE_DIPO && ANDROID_AUTO[0].equals(lastProjection));
            if (aaFirst) cp = false; else aa = false;
        }
        String[] proj = cp ? CARPLAY : aa ? ANDROID_AUTO : null;
        String[][] s = new String[SOURCES.length + (proj == null ? 0 : 1)][];
        System.arraycopy(SOURCES, 0, s, 0, SOURCES.length);
        if (proj != null) s[SOURCES.length] = proj;
        sources = s;
        if (home != null) home.invalidate();
    }

    private boolean shown(String name) {
        for (String[] s : sources) if (s[0].equals(name)) return true;
        return false;
    }

    @Override public void onBackPressed() {
        if (player.getVisibility() == View.VISIBLE) showPlayer(false); else super.onBackPressed();
    }

    @Override public void onMedia(Media.State s) {
        if (s.source != null && !"Media".equals(s.source)) {
            current = s.source;
            Media.State k = new Media.State();
            k.source = s.source;
            k.title = s.valid ? s.title : null;
            k.artist = s.valid ? s.artist : null;
            k.album = s.valid ? s.album : null;
            k.art = s.valid ? s.art : null;
            known.put(s.source, k);
            // A real track from a projection the tiles don't show (a missed connect broadcast): read the modes again.
            // Not the "... is running" placeholder, which the projection apps also send with no phone.
            if ((CARPLAY[0].equals(s.source) || ANDROID_AUTO[0].equals(s.source)) && s.valid && has(s.title)) {
                lastProjection = s.source;
                String track = s.source + "\n" + s.title;
                if (!shown(s.source) && !track.equals(checkedTrack)) { checkedTrack = track; refreshProjection(); }
            }
        }
        now = s;
        home.invalidate();
        player.invalidate();
    }

    private void showPlayer(boolean on) {
        player.setVisibility(on ? View.VISIBLE : View.GONE);
        home.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    /**
     * The now-playing card: ccNC's own screen for the source, where ccNC has one (Radio: ccNC Radio; SiriusXM has
     * no ccNC screen: the stock one), else this app's player page.
     */
    private void openNowPlaying() {
        if ("Radio".equals(current) && openCcncRadio()) return;
        if (SXM.equals(current)) { launchSource(sxmSource()); return; }
        showPlayer(true);
    }

    private static String[] sxmSource() { return new String[]{SXM, "", "", "me_ic_mode_radio_160_n.png"}; }

    private boolean openCcncRadio() {
        Intent i = getPackageManager().getLaunchIntentForPackage("dev.ccnc.radio");
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); return true; } catch (Throwable t) { return false; }
    }

    private void launchSource(String[] src) {
        // Radio: ccNC Radio. SiriusXM: ccNC has no screen of its own, the mode service opens the stock one.
        if ("Radio".equals(src[0]) && openCcncRadio()) return;
        if (SXM.equals(src[0])) {
            new Thread(new Runnable() { @Override public void run() {
                final int r = dev.ccnc.common.CarMedia.launchMode(MainActivity.this, dev.ccnc.common.CarMedia.MODE_SXM);
                if (r != dev.ccnc.common.CarMedia.LAUNCHED) runOnUiThread(new Runnable() { @Override public void run() {
                    dev.ccnc.common.Notice.warn(MainActivity.this, "SiriusXM isn't available right now");
                } });
            } }, "ccncSxm").start();
            return;
        }
        if (ANDROID_AUTO[1].equals(src[1])) { openAndroidAuto(); return; }
        // Bluetooth Audio's screen isn't exported: the mode manager opens it, as the stock media list does.
        if (dev.ccnc.common.CarMedia.BT_AUDIO_PKG.equals(src[1])) {
            int r = dev.ccnc.common.CarMedia.launchMode(this, dev.ccnc.common.CarMedia.MODE_BLUETOOTH);
            if (r == dev.ccnc.common.CarMedia.LAUNCHED) return;
            if (r == dev.ccnc.common.CarMedia.NOT_AVAILABLE) {
                dev.ccnc.common.Notice.show(this, "Connect a phone over Bluetooth to use Bluetooth Audio");
                return;
            }
        }
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setComponent(new ComponentName(src[1], src[1] + src[2]));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
        } catch (SecurityException e) {
            dev.ccnc.common.Notice.warn(this, dev.ccnc.common.Lang.f("{} can't be opened right now", src[0]));
        }
    }

    /**
     * Android Auto's screen (projection.sink .ui.MainActivity) isn't exported. While a phone is connected, its
     * GPM_CUSTOM_SHORTCUT broadcast opens the screen and leaves the playing source alone (as ccNC Home does);
     * otherwise the mode manager, which says when no phone is connected.
     */
    private void openAndroidAuto() {
        if (dev.ccnc.common.CarMedia.hasMode(this, MODE_GPM)) {
            try {
                sendBroadcast(new Intent("com.hkmc.intent.action.GPM_CUSTOM_SHORTCUT").setPackage(ANDROID_AUTO[1]));
                return;
            } catch (Throwable ignored) { }
        }
        int r = dev.ccnc.common.CarMedia.launchMode(this, MODE_GPM);
        if (r == dev.ccnc.common.CarMedia.NOT_AVAILABLE) dev.ccnc.common.Notice.show(this, "Connect a phone to use Android Auto");
        else if (r != dev.ccnc.common.CarMedia.LAUNCHED) dev.ccnc.common.Notice.warn(this, "Android Auto can't be opened");
    }

    private Bitmap asset(String n) {
        Bitmap b = bmp.get(n);
        if (b != null) return b;
        try {
            InputStream in = getAssets().open("ccnc/media/" + n);
            b = BitmapFactory.decodeStream(in);
            in.close();
        } catch (Throwable t) { b = null; }
        if (b != null) bmp.put(n, b);
        return b;
    }

    private static String mmss(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private static boolean has(String s) { return s != null && s.length() > 0; }

    // ---- drawing helpers ----

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    /** 9-slice of a ".9.png" (1px marker border stripped), fixed corner size c. */
    private void slice(Canvas cv, Bitmap b, float x, float y, float w, float h, int c, Paint paint) {
        if (b == null) return;
        int bw = b.getWidth() - 2, bh = b.getHeight() - 2;
        int[] sx = {1, 1 + c, 1 + bw - c, 1 + bw};
        int[] sy = {1, 1 + c, 1 + bh - c, 1 + bh};
        float[] dx = {x, x + c, x + w - c, x + w};
        float[] dy = {y, y + c, y + h - c, y + h};
        Rect s = new Rect(); RectF d = new RectF();
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            s.set(sx[i], sy[j], sx[i + 1], sy[j + 1]);
            d.set(dx[i], dy[j], dx[i + 1], dy[j + 1]);
            cv.drawBitmap(b, s, d, paint);
        }
    }

    private void text(Canvas cv, String t, float x, float baseline, float w, int size, int weight, int color) {
        if (!has(t)) return;
        p.setTypeface(Fonts.get(this, weight));
        p.setTextSize(size);
        p.setColor(color);
        p.setAlpha(Color_a(color));
        cv.drawText(TextUtils.ellipsize(t, new android.text.TextPaint(p), w, TextUtils.TruncateAt.END).toString(), x, baseline, p);
    }

    private static int Color_a(int c) { return (c >>> 24) & 0xFF; }

    /** Colour for text/marks on the page background: the dark-theme colour, or ccNC's ink in light themes. */
    private static int ink(int dark, int light) { return Palette.LIGHT ? light : dark; }

    /** White line art drawn on the page background: redrawn in dark ink in light themes. */
    private Bitmap inkAsset(String n) {
        Bitmap b = asset(n);
        return b == null ? null : Art.ink(b);
    }

    /** Art (or default) cropped to square dst, dimmed, corner-masked, stroked, with the source icon over it. */
    private void thumb(Canvas cv, float x, float y, float sz, Bitmap art, String icon, int cornerC) {
        if (Palette.LIGHT && art == null) { lightThumb(cv, x, y, sz, icon); return; }
        Bitmap art0 = art != null ? art : asset("me_bg_default_01.png");
        cv.saveLayer(x, y, x + sz, y + sz, null, Canvas.ALL_SAVE_FLAG);
        if (art0 != null) {
            int m = Math.min(art0.getWidth(), art0.getHeight());
            Rect s = new Rect((art0.getWidth() - m) / 2, (art0.getHeight() - m) / 2,
                    (art0.getWidth() + m) / 2, (art0.getHeight() + m) / 2);
            cv.drawBitmap(art0, s, new RectF(x, y, x + sz, y + sz), p);
        }
        Paint dim = new Paint();
        dim.setColor(0xB303060A);
        cv.drawRect(x, y, x + sz, y + sz, dim);
        Paint out = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        out.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        slice(cv, asset("me_bg_home_thumbnail_mask.9.png"), x, y, sz, sz, cornerC, out);
        cv.restore();
        slice(cv, asset("me_bg_home_thumbnail_stroke.9.png"), x, y, sz, sz, cornerC, p);
        Bitmap ic = icon == null ? null : asset(icon);
        if (ic != null) { float is = iconSize(sz); cv.drawBitmap(ic, null, new RectF(x + (sz - is) / 2, y + (sz - is) / 2, x + (sz + is) / 2, y + (sz + is) / 2), p); }
    }

    /** Light themes, no album art: a light tile with the source icon in the text ink instead of the dark default art. */
    private void lightThumb(Canvas cv, float x, float y, float sz, String icon) {
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(LIGHT_TILE);
        RectF r = new RectF(x, y, x + sz, y + sz);
        cv.drawRoundRect(r, 20, 20, f);
        f.setStyle(Paint.Style.STROKE); f.setStrokeWidth(1); f.setColor(0x14000000);
        cv.drawRoundRect(r, 20, 20, f);
        Bitmap ic = icon == null ? null : inkAsset(icon);
        if (ic != null) { float is = iconSize(sz); cv.drawBitmap(ic, null, new RectF(x + (sz - is) / 2, y + (sz - is) / 2, x + (sz + is) / 2, y + (sz + is) / 2), p); }
    }

    /** The source icon on a thumbnail: 148, smaller only on tiles narrower than the card's 192 one (the 8" unit's). */
    private static float iconSize(float sz) { return Math.min(148f, sz - 44f); }

    /** Light-theme tile behind a source icon: a step darker than the card, so it still reads as a tile on it. */
    private static final int LIGHT_TILE = 0xFFE8E8E8;

    private String[] cur() {
        for (String[] s : sources) if (s[0].equals(current)) return s;
        if (CARPLAY[0].equals(current)) return CARPLAY;
        if (ANDROID_AUTO[0].equals(current)) return ANDROID_AUTO;
        return null;
    }

    // ---- media home ----

    private final class Home extends View {
        private final RectF[] hit = new RectF[SOURCES.length + 2];   // the card, the sources, the projection tile
        private int down = -2;
        Home(Context c) { super(c); }

        @Override protected void onDraw(Canvas cv) {
            // Centred between the top bar and ccNC's 90 px bottom bar (back/home, now playing).
            float ch = 440, top = Math.max(24f, (getHeight() - ch) / 2f); // the view already ends above the bottom bar
            // Widths and gaps follow the screen's width, text keeps to the text floor; heights stay ccNC's.
            float k = getWidth() / dev.ccnc.common.Screen.DESIGN_W, t = dev.ccnc.common.Screen.textK(k), g = 40 * k;
            // now-playing card (index 0)
            float cx = 44, cw = 584 * k, pad = 50 * k, cw0 = cw - 2 * pad;
            hit[0] = new RectF(cx, top, cx + cw, top + ch);
            if (Palette.LIGHT) { // the art is a dark slate card: the theme's light card instead (same 20 px corners)
                Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
                f.setColor(Palette.CARD | 0xFF000000);
                cv.drawRoundRect(hit[0], 20, 20, f);
                f.setStyle(Paint.Style.STROKE); f.setStrokeWidth(1); f.setColor(0x14000000);
                cv.drawRoundRect(hit[0], 20, 20, f);
            } else {
                android.graphics.drawable.Drawable cardBg = dev.ccnc.common.NinePatchArt.patch(getContext(), "me_bg_home_thumbnail_bg.9");
                if (cardBg != null) { cardBg.setBounds((int) cx, (int) top, (int) (cx + cw), (int) (top + ch)); cardBg.draw(cv); }
            }
            String[] cs = cur();
            boolean valid = now.valid && has(now.title);
            thumb(cv, cx + pad, top + 44, 192, valid ? now.art : null, cs == null ? null : cs[3], 30);
            String title = valid ? now.title : (cs == null ? null : dev.ccnc.common.Lang.part(cs[0]));
            text(cv, title, cx + pad, top + 310, cw0, ts(50, t), Fonts.REGULAR, ink(0xFFFFFFFF, Palette.TEXT));
            if (valid) {
                text(cv, now.artist, cx + pad, top + 360, cw0, ts(32, t), Fonts.REGULAR, ink(0xFFFFFFFF, Palette.TEXT));
                text(cv, now.album, cx + pad, top + 402, cw0, ts(32, t), Fonts.REGULAR, ink(0xFFFFFFFF, Palette.SUBTEXT));
            }
            if (down == 0) { Paint d = new Paint(); d.setColor(ink(0x26FFFFFF, 0x14000000)); cv.drawRoundRect(hit[0], 30, 30, d); }
            // one tile per source
            float x = cx + cw + g;
            int n = sources.length;
            // 272 wide as on ccNC; narrower when they would run past 44 from the screen's edge (a fifth source, the 8" unit)
            float tw = Math.min(272f, (getWidth() - 44f - x - (n - 1) * g) / n), in = 11 * k;
            for (int i = n + 1; i < hit.length; i++) hit[i] = null;
            for (int i = 0; i < n; i++) {
                String[] s = sources[i];
                Media.State st = known.get(s[0]);
                hit[i + 1] = new RectF(x, top, x + tw, top + tw + 150);
                thumb(cv, x, top, tw, st == null ? null : st.art, s[3], 30);
                text(cv, dev.ccnc.common.Lang.part(s[0]), x + in, top + tw + 32 + 30, (tw - 2 * in), ts(30, t), Fonts.SEMIBOLD, ink(0xFFFFFFFF, Palette.TEXT));
                if (st != null && has(st.title)) {
                    text(cv, st.title, x + in, top + tw + 32 + 38 + 26, (tw - 2 * in), ts(28, t), Fonts.REGULAR, ink(0x80DFEDFE, Palette.SUBTEXT));
                    text(cv, st.artist, x + in, top + tw + 32 + 38 + 34 + 8 + 26, (tw - 2 * in), ts(28, t), Fonts.REGULAR, ink(0x80DFEDFE, Palette.SUBTEXT));
                }
                if (down == i + 1) { Paint d = new Paint(); d.setColor(ink(0x26FFFFFF, 0x14000000)); cv.drawRoundRect(new RectF(x, top, x + tw, top + tw), 30, 30, d); }
                x += tw + g;
            }
        }

        /** A 1920 text size at text scale t. */
        private int ts(int px, float t) { return Math.round(px * t); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int idx = -1;
            for (int i = 0; i < hit.length; i++) if (hit[i] != null && hit[i].contains(e.getX(), e.getY())) idx = i;
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN: down = idx; invalidate(); return true;
                case MotionEvent.ACTION_UP:
                    if (idx >= 0 && idx == down) {
                        if (idx == 0) openNowPlaying(); else if (idx - 1 < sources.length) launchSource(sources[idx - 1]);
                    }
                    down = -2; invalidate(); return true;
                case MotionEvent.ACTION_CANCEL: down = -2; invalidate(); return true;
            }
            return true;
        }
    }

    // ---- now playing ----

    private final class Player extends View {
        private final RectF back = new RectF(), prev = new RectF(), play = new RectF(), next = new RectF();
        private int down = -1;
        Player(Context c) { super(c); }

        @Override protected void onDraw(Canvas cv) {
            int W = getWidth(), H = getHeight();
            Bitmap ar = inkAsset("me_ic_arrow_down_n.png");
            back.set(20, 20, 140, 120);
            if (ar != null) cv.drawBitmap(ar, 40, 28, p);
            boolean valid = now.valid && has(now.title);
            // art 472 at right
            float ax = W - 35 - 560 + 44, ay = Math.max(20, H - 551);
            Bitmap art = valid && now.art != null ? now.art : asset("me_bg_default_472.png");
            cv.saveLayer(ax, ay, ax + 472, ay + 472, null, Canvas.ALL_SAVE_FLAG);
            if (art != null) {
                int m = Math.min(art.getWidth(), art.getHeight());
                Rect s = new Rect((art.getWidth() - m) / 2, (art.getHeight() - m) / 2, (art.getWidth() + m) / 2, (art.getHeight() + m) / 2);
                cv.drawBitmap(art, s, new RectF(ax, ay, ax + 472, ay + 472), p);
            }
            Paint out = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            // The mask is the corners to cut away (opaque corners, transparent middle), like the thumbnails' own:
            // DST_OUT removes them. DST_IN kept only the corners, so the cover showed as a black square.
            out.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            Bitmap mk = asset("me_bg_nowplaying_mask.png");
            if (mk != null) cv.drawBitmap(mk, null, new RectF(ax, ay, ax + 472, ay + 472), out);
            cv.restore();
            // song info, from x 104 to 85 short of the art (1180 wide at 1920)
            float tw = ax - 104 - 85;
            String[] cs = cur();
            String t = valid ? now.title : (cs == null ? null : dev.ccnc.common.Lang.part(cs[0]));
            text(cv, t, 104, 190, tw, 50, Fonts.REGULAR, ink(0xFFFFFFFF, Palette.TEXT));
            if (valid) {
                text(cv, now.artist, 104, 250, tw, 32, Fonts.REGULAR, ink(0xFFFFFFFF, Palette.TEXT));
                text(cv, now.album, 104, 296, Math.min(360, tw), 32, Fonts.REGULAR, ink(0x80DFEDFE, Palette.SUBTEXT));   // short of the buttons
            }
            // progress + times (shown only when a duration is known), from x 104 to 146 short of the art (1119 at 1920)
            float py = H - 40 - 28 - 20, bw = ax - 104 - 146;
            if (valid && now.durationMs > 0) {
                Paint b = new Paint(Paint.ANTI_ALIAS_FLAG);
                b.setColor(Palette.or(Palette.SLIDER_TRACK, ink(0x33FFFFFF, Palette.alpha(Palette.TEXT, 0x33))));
                cv.drawRect(104, py, 104 + bw, py + 4, b);
                b.setColor(Palette.or(Palette.SLIDER, ink(0xFFFFFFFF, Palette.TEXT)));
                float f = Math.min(1f, (float) now.positionMs / now.durationMs);
                cv.drawRect(104, py, 104 + bw * f, py + 4, b);
                text(cv, mmss(now.positionMs), 104, py + 48, 200, 28, Fonts.REGULAR, ink(0x80FFFFFF, Palette.SUBTEXT));
                p.setTextSize(28);
                String d = mmss(now.durationMs);
                text(cv, d, 104 + bw - p.measureText(d), py + 48, 200, 28, Fonts.REGULAR, ink(0x80FFFFFF, Palette.SUBTEXT));
            }
            // transport: centred between the last line of text and the progress bar, so it sits the same on any
            // screen height and with or without an album line (a fixed 150 above the bar crowded the artist on the car)
            // (text y is the baseline). The album line, when there is one, sits beside the buttons: kept short of them.
            float textBottom = valid && has(now.artist) ? 250 + 8 : 190 + 10;
            float cy = (textBottom + py) / 2f, cx0 = 104 + bw / 2f;   // centred over the bar, left of the art
            prev.set(cx0 - 220, cy - 50, cx0 - 120, cy + 50);
            play.set(cx0 - 50, cy - 50, cx0 + 50, cy + 50);
            next.set(cx0 + 120, cy - 50, cx0 + 220, cy + 50);
            btn(cv, prev, "pre", down == 1);
            btn(cv, play, now.playing ? "pause" : "play", down == 2);
            btn(cv, next, "foward", down == 3);
        }

        private void btn(Canvas cv, RectF r, String n, boolean pressed) {
            Bitmap b = inkAsset("me_btn_" + n + (pressed ? "_p.png" : "_n.png"));
            if (b != null) cv.drawBitmap(b, null, new RectF(r.centerX() - 32, r.centerY() - 32, r.centerX() + 32, r.centerY() + 32), p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            int idx = back.contains(x, y) ? 0 : prev.contains(x, y) ? 1 : play.contains(x, y) ? 2 : next.contains(x, y) ? 3 : -1;
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN: down = idx; invalidate(); return true;
                case MotionEvent.ACTION_UP:
                    if (idx >= 0 && idx == down) {
                        if (idx == 0) showPlayer(false);
                        else active.command(idx == 1 ? KeyEvent.KEYCODE_MEDIA_PREVIOUS
                                : idx == 2 ? KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE : KeyEvent.KEYCODE_MEDIA_NEXT);
                    }
                    down = -1; invalidate(); return true;
                case MotionEvent.ACTION_CANCEL: down = -1; invalidate(); return true;
            }
            return true;
        }
    }
}
