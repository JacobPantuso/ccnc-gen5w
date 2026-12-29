package dev.ccnc.common;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * ccNC's system bar for our apps. ccNC draws it in its own process (statusbarhmi): indicators and
 * clock along the top, back/home buttons on the left, and a now-playing / media control at the
 * bottom right. Our apps don't get that window, so each draws it: {@link #topBar} is the 56 dp
 * title row with back, home, the page title, the date, Bluetooth and the clock; the media
 * button floats over the bottom-right corner.
 */
public final class Chrome {

    /** Bluetooth state for the status glyph; a missing permission must never take the app down. */
    static boolean btOn(BluetoothAdapter ad) {
        try { return ad != null && ad.isEnabled(); } catch (Throwable t) { return false; }
    }

    private Chrome() {}

    private static final String HOME_PKG = "dev.ccnc.home", MEDIA_PKG = "dev.ccnc.media";
    private static final String OVERLAY_TAG = "ccnc-chrome-media";

    /** The top bar: back, home, title; extras can be added after the title. The right side is reserved for the clock. */
    public static LinearLayout topBar(Activity a, String title) {
        TopBar bar = new TopBar(a, title);
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1, Palette.px(a, 56)));
        addBottomBars(a);
        return bar;
    }

    /**
     * A slim status strip (home button, date, Bluetooth, clock) for full-screen layouts that draw
     * their own controls to the edges, like ccNC's climate page. No title and no media button.
     */
    public static View statusStrip(final Activity a) { return statusStrip(a, true); }

    /** {@code profile}: false on the profile chooser itself (it shows the profiles in full). */
    public static View statusStrip(final Activity a, boolean profile) {
        final float dp = a.getResources().getDisplayMetrics().density;
        final Paint date = new Paint(Paint.ANTI_ALIAS_FLAG), time = new Paint(Paint.ANTI_ALIAS_FLAG),
                ampm = new Paint(Paint.ANTI_ALIAS_FLAG), bt = new Paint(Paint.ANTI_ALIAS_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG),
                hi = new Paint(Paint.ANTI_ALIAS_FLAG);
        date.setTypeface(Fonts.get(a, Fonts.SEMIBOLD)); date.setTextSize(16 * dp); date.setTextAlign(Paint.Align.CENTER);
        time.setTypeface(Fonts.get(a, Fonts.SEMIBOLD)); time.setTextSize(19 * dp);
        ampm.setTypeface(Fonts.get(a, Fonts.SEMIBOLD)); ampm.setTextSize(10 * dp);
        bt.setStyle(Paint.Style.STROKE); bt.setStrokeWidth(1.6f * dp); bt.setStrokeJoin(Paint.Join.ROUND); bt.setStrokeCap(Paint.Cap.ROUND);
        final Bitmap home = Art.chrome(a, "home");
        final RectF r = new RectF();
        final ClockText text = new ClockText();
        final Path q = new Path();
        View v = new View(a) {
            private final Runnable tick = new Runnable() { @Override public void run() { invalidate(); postDelayed(this, 20000); } };
            @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(tick); }
            @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }
            @Override public void setPressed(boolean pr) { super.setPressed(pr); invalidate(); }
            @Override public boolean onTouchEvent(MotionEvent e) {
                if (e.getX() > getWidth() - 140 * dp) { // the clock: 7 taps open the developer menu
                    if (e.getActionMasked() == MotionEvent.ACTION_UP) DevMenu.tap(a);
                    return true;
                }
                if (e.getX() > 80 * dp) return false; // only the home button takes touches
                return super.onTouchEvent(e);
            }
            @Override protected void onDraw(Canvas c) {
                int col = Palette.TEXT;
                date.setColor(col); time.setColor(col); ampm.setColor(col); bt.setColor(col);
                float w = getWidth(), h = getHeight(), base = h / 2f + 6 * dp;
                if (isPressed()) { hi.setColor(Palette.PRESS); c.drawCircle(26 * dp, h / 2f, 20 * dp, hi); }
                if (home != null) { r.set(8 * dp, h / 2f - 18 * dp, 44 * dp, h / 2f + 18 * dp); c.drawBitmap(Art.ink(home), null, r, p); }
                text.update(getContext());
                c.drawText(text.date, w / 2f, base, date);
                String t = text.time, ap = text.ampm;
                float right = w - 22 * dp, apW = ap.isEmpty() ? 0 : ampm.measureText(ap) + 3 * dp, tW = time.measureText(t);
                if (!ap.isEmpty()) c.drawText(ap, right - apW + 3 * dp, base, ampm);
                c.drawText(t, right - apW - tW, base, time);
                BluetoothAdapter ad = null;
                try { ad = BluetoothAdapter.getDefaultAdapter(); } catch (Throwable ignored) {}
                if (btOn(ad)) {
                    float cx = right - apW - tW - 20 * dp, cy = base - 7 * dp, s = 8 * dp;
                    q.rewind();
                    q.moveTo(cx - s * 0.55f, cy - s * 0.45f); q.lineTo(cx + s * 0.5f, cy + s * 0.45f); q.lineTo(cx, cy + s);
                    q.lineTo(cx, cy - s); q.lineTo(cx + s * 0.5f, cy - s * 0.45f); q.lineTo(cx - s * 0.55f, cy + s * 0.45f);
                    c.drawPath(q, bt);
                }
            }
        };
        v.setClickable(true);
        v.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { goHome(a); } });
        if (!profile) return v;
        // The active profile next to the home button, as on the full top bar.
        android.widget.FrameLayout f = new android.widget.FrameLayout(a);
        f.addView(v, new android.widget.FrameLayout.LayoutParams(-1, -1));
        android.widget.FrameLayout.LayoutParams cp = new android.widget.FrameLayout.LayoutParams(-2, -1, Gravity.LEFT | Gravity.CENTER_VERTICAL);
        cp.leftMargin = (int) (56 * dp);
        f.addView(new ProfileChip(a), cp);
        return f;
    }

    private static Object audio;
    private static java.lang.reflect.Method beepM;

    /** The head unit's own touch beep (com.hkmc.media.MicomAudioManager.beep()), as ccNC plays on its bar buttons. */
    public static void beep(Context c) {
        try {
            if (beepM == null) {
                Class<?> k = Class.forName("com.hkmc.media.MicomAudioManager");
                audio = k.getConstructor(Context.class).newInstance(c.getApplicationContext());
                beepM = k.getMethod("beep");
            }
            beepM.invoke(audio);
        } catch (Throwable ignored) { }
    }

    public static void goHome(Context c) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            Intent ours = new Intent(i).setPackage(HOME_PKG);
            c.startActivity(c.getPackageManager().resolveActivity(ours, 0) != null ? ours : i);
        } catch (Throwable ignored) {}
    }

    private static void openMedia(Activity a) {
        Intent i = a.getPackageManager().getLaunchIntentForPackage(MEDIA_PKG);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        a.startActivity(i);
    }

    /**
     * An app's own action in the middle of the bottom row, between back/home and now playing (e.g. EV Battery
     * Conditioning's Activate): a glass pill like the others, accent-filled while on. owner marks who set it, so a
     * page that is going away only clears its own (clearAction). One per screen; setting it again replaces it.
     * The entry holds owner and click until cleared: clear it when the page goes (e.g. its view's onDetachedFromWindow).
     */
    public static void action(Activity a, Object owner, String label, boolean on, Runnable click) {
        synchronized (CENTER) { CENTER.put(a, new Object[]{owner, label, on, click}); }
        redrawBars(a);
    }

    /** Removes the bottom-row action if owner set it. */
    public static void clearAction(Activity a, Object owner) {
        synchronized (CENTER) {
            Object[] c = CENTER.get(a);
            if (c == null || c[0] != owner) return;
            CENTER.remove(a);
        }
        redrawBars(a);
    }

    private static final java.util.WeakHashMap<Activity, Object[]> CENTER = new java.util.WeakHashMap<Activity, Object[]>();

    private static void redrawBars(Activity a) {
        try {
            View v = a.findViewById(android.R.id.content);
            View b = v == null ? null : v.findViewWithTag(OVERLAY_TAG);
            if (b != null) b.postInvalidate();   // callers may be off the UI thread
        } catch (Throwable ignored) {}
    }

    /**
     * ccNC's bottom row: a back/home pill on the left and the now-playing pill on the right (not in the media app).
     * Right-hand drive (Drive.rhd()): swapped, so back and home are next to the driver.
     */
    private static void addBottomBars(final Activity a) {
        a.getWindow().getDecorView().post(new Runnable() {
            @Override public void run() {
                ViewGroup content = (ViewGroup) a.findViewById(android.R.id.content);
                if (!(content instanceof FrameLayout) || content.findViewWithTag(OVERLAY_TAG) != null) return;
                BottomBars m = new BottomBars(a, !MEDIA_PKG.equals(a.getPackageName())
                        && a.getPackageManager().getLaunchIntentForPackage(MEDIA_PKG) != null);
                m.setTag(OVERLAY_TAG);
                content.addView(m, new FrameLayout.LayoutParams(-1, BottomBars.H, Gravity.BOTTOM));
            }
        });
    }

    /** Width in pixels of the bottom row's back/home pill on a screen w pixels wide (330 at 1920). */
    public static float navPillW(int w) { return BottomBars.PILL_L * w / Screen.DESIGN_W; }

    /**
     * Width in pixels of the bottom row's now-playing pill on a screen w pixels wide (472 at 1920). It shrinks no
     * further than the text floor, so the title still has room on the 8" unit.
     */
    public static float playPillW(int w) { return BottomBars.PILL_R * Screen.textK(w / Screen.DESIGN_W); }

    /**
     * The clear stretch of the bottom row between the two pills, as {left, right} pixels on a screen w pixels wide,
     * centred on the screen (both sides clear the wider pill, so it holds for left- and right-hand drive). Apps put
     * their own bottom-row controls inside it: 472 to 1448 at 1920.
     */
    public static int[] bottomGap(int w) {
        int side = Math.round(Math.max(navPillW(w), playPillW(w)));
        return new int[]{side, w - side};
    }

    /**
     * ccNC's BOTTOMBAR windows (statusbarhmi): two translucent glass pills 90 px high on the bottom
     * row. Left: back and home. Right: now playing, with the cover (90 x 90), a 4 px progress line,
     * the title and the artist; tapping it opens the media app. Sizes are ccNC's 1920 x 720 pixels:
     * widths follow the screen's width, text and icons keep to the text floor, heights stay 90.
     */
    private static final class BottomBars extends View implements CarMedia.FeedListener {
        static final int H = 90;
        static final float PILL_L = 330f, PILL_R = 472f, RAD = 20f;
        private static final String[] ACTIONS = {"com.hkmc.audio.usb.widgetupdate", "com.hkmc.audio.btaudio.widgetupdate",
                "com.hkmc.radio.widgetupdate", "com.hkmc.radio.dab.widgetupdate", "com.hkmc.sxmradio.widgetupdate",
                "com.hkmc.dipoaudio.widgetupdate", "com.hkmc.gpmaudio.widgetupdate", "com.hkmc.audio.mymusic.widgetupdate",
                "com.hkmc.audio.audiocd.widgetupdate", "com.hkmc.audio.mp3cd.widgetupdate", "com.hkmc.audio.ipod.widgetupdate",
                "com.hkmc.melon_music.widgetupdate", "com.hkmc.genie_music.widgetupdate"};

        private final Activity a;
        private final boolean nowPlaying;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.text.TextPaint tp = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Bitmap back, home;
        private String title = "", artist = "", action = "";
        private Bitmap art;
        private long pos, dur;
        private int down = -1; // 0 back, 1 home, 2 now playing, 3 the app's action (Chrome.action)
        /** Right-hand drive: back/home on the right (next to the driver), now playing on the left. */
        private final boolean rhd = Drive.rhd(getContext());

        /** Widths and left edges of the two pills, in screen pixels. */
        private float navW() { return navPillW(getWidth()); }
        private float npW() { return playPillW(getWidth()); }
        private float navL() { return rhd ? getWidth() - navW() : 0f; }
        private float npL() { return rhd ? 0f : getWidth() - npW(); }

        private final android.content.BroadcastReceiver rx = new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { CarMedia.readFeed(c, i, 4, BottomBars.this); }
        };

        BottomBars(Activity a, boolean nowPlaying) {
            super(a);
            this.a = a;
            this.nowPlaying = nowPlaying;
            back = Art.chrome(a, "back");
            home = Art.chrome(a, "home");
            tp.setTypeface(Fonts.get(a, Fonts.REGULAR));
            tp.setTextSize(28f);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(1f);
            setClickable(true);
        }

        /** The feed ticks about twice a second for the position alone: then only the progress line is redrawn. */
        @Override public void onFeed(Intent i, Bitmap cover) {
            String act = action, t = title, by = artist;
            Bitmap b = art;
            long p = pos, d = dur;
            read(i, cover);
            if (!act.equals(action) || !t.equals(title) || !by.equals(artist) || b != art || d > 0 != dur > 0
                    || drawnTheme != Palette.VERSION) invalidate();
            else if (dur > 0 && (p != pos || d != dur)) invalidate((int) npL() + 89, 0, (int) (npL() + npW()) + 1, 6);   // a pixel spare for its soft edges
        }

        @Override public void onSourceGone(String gone) {
            if (!gone.equals(action)) return;
            action = ""; title = ""; artist = ""; art = null; pos = 0; dur = 0; logoKey = null;
            invalidate();
        }

        private void read(Intent i, Bitmap cover) {
            if (!i.getAction().equals(action)) { action = i.getAction(); title = ""; artist = ""; art = null; pos = 0; dur = 0; logoKey = null; }
            if (action.contains("radio")) {   // radio / SiriusXM: the station, no cover or progress
                String[] t = CarMedia.radioText(i);
                if (t != null) {
                    if (!t[0].equals(title)) art = null;
                    title = t[0]; artist = t[1]; pos = 0; dur = 0;
                    final String key = CarMedia.logoKey(i), shown = title;
                    long nowMs = android.os.SystemClock.uptimeMillis();
                    if (key != null && (!key.equals(logoKey) || (art == null && nowMs - logoTried > CarMedia.logoRetryMs(logoTries)))) {   // retry: ccNC Radio may get it later
                        logoTries = key.equals(logoKey) ? logoTries + 1 : 1;
                        logoTried = nowMs;   // the station's logo, from ccNC Radio
                        logoKey = key;
                        final Intent feed = new Intent(i);
                        new Thread(new Runnable() { @Override public void run() {
                            final Bitmap b = CarMedia.stationLogo(getContext(), feed, 2);
                            post(new Runnable() { @Override public void run() {
                                if (shown.equals(title)) { art = b; invalidate(); }
                            } });
                        } }, "ccncLogo").start();
                    }
                }
                return;
            }
            if (i.hasExtra("valid_media") && !i.getBooleanExtra("valid_media", true)) {
                title = ""; artist = ""; art = null; pos = 0; dur = 0;
            } else {
                if (i.hasExtra("filename")) {
                    String t = nz(i.getStringExtra("filename")).trim();
                    if (!t.equals(title)) { artist = ""; art = null; }   // a new song: its cover may have been sent while hidden (fetchArt)
                    title = t;
                }
                if (i.hasExtra("artist_name")) {
                    String t = nz(i.getStringExtra("artist_name"));
                    int bullet = t.indexOf('\u2022');
                    artist = (bullet >= 0 ? t.substring(0, bullet) : t).trim();
                }
                if (i.hasExtra("audio_total_time")) { long t = i.getLongExtra("audio_total_time", 0); secs = seconds(t); dur = secs ? t * 1000 : t; }
                if (i.hasExtra("audio_current_time")) { long t = i.getLongExtra("audio_current_time", 0); pos = secs ? t * 1000 : t; }
                if (CarMedia.hasCover(i)) art = cover;
            }
            fetchArt();
        }

        private String artTried, logoKey;
        private long logoTried;
        private int logoTries;

        /** No cover yet for this title: ask ccNC Home for the one it collected (sent before this screen opened). */
        private void fetchArt() {
            if (art != null || title.isEmpty() || title.equals(artTried)) return;
            artTried = title;
            final String act = action, t = title;
            new Thread(new Runnable() { @Override public void run() {
                final Bitmap b = NowPlayingArt.fetch(getContext(), act, t, 4);
                if (b != null) post(new Runnable() { @Override public void run() {
                    if (art == null && t.equals(title) && act.equals(action)) { art = b; invalidate(); }
                } });
            } }, "ccncArt").start();
        }

        private static String nz(String s) { return s == null ? "" : s; }
        /**
         * Times come in seconds or milliseconds depending on the source. The unit is read from the song's length
         * (no song is under 20 s long in ms) and used for the position too: the position on its own is under 20000
         * for the first 20 s of every song in ms, which read as seconds put the bar at full.
         */
        private boolean secs;
        private static boolean seconds(long total) { return total > 0 && total < 20000; }

        private boolean listening;

        /**
         * The feed is only followed while this window can be seen: behind another app every update of every ccNC app
         * still open would be read for nothing. The track stays as it was, and the car is asked for it again on show.
         */
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            listen(visibility == VISIBLE);
        }

        private void listen(boolean on) {
            if (!nowPlaying || on == listening) return;
            listening = on;
            artTried = null;
            if (!on) { try { getContext().unregisterReceiver(rx); } catch (Throwable ignored) {} return; }
            if (!action.isEmpty()) CarMedia.checkSource(getContext(), action, this);   // another source took over meanwhile?
            try {
                android.content.IntentFilter f = new android.content.IntentFilter();
                for (String act : ACTIONS) f.addAction(act);
                getContext().registerReceiver(rx, f);
                getContext().sendBroadcast(new Intent("com.hkmc.request.widgetupdate"));
            } catch (Throwable ignored) {}
        }

        @Override protected void onDetachedFromWindow() {
            listen(false);
            super.onDetachedFromWindow();
        }

        /** Width scale (1 at 1920) for positions, and the same raised to the text floor for text and icons. */
        private float scale() { return getWidth() / Screen.DESIGN_W; }
        private float textK() { return Screen.textK(scale()); }

        private int hit(float x, float y) {
            if (y < 0 || y > getHeight()) return -1;
            float nl = navL(), nw = navW(), ml = npL();
            if (x >= nl && x <= nl + nw) return x < nl + nw / 2f ? 0 : 1;
            if (nowPlaying && x >= ml && x <= ml + npW()) return 2;
            Object[] ca = center();
            if (ca != null) { float w = centerW(ca), cl = (getWidth() - w) / 2f; if (x >= cl && x <= cl + w) return 3; }
            return -1;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down = hit(e.getX(), e.getY());
                    if (down < 0) return false; // outside the pills the app underneath gets the touch
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                    int h = hit(e.getX(), e.getY()), d = down;
                    down = -1;
                    invalidate();
                    if (h == d) {
                        beep(a);
                        if (d == 0) a.onBackPressed(); // the app's own back (sub-page, then screen), like ccNC's GNB Back
                        else if (d == 1) goHome(a);
                        else if (d == 2) openMedia(a);
                        else if (d == 3) { Object[] ca = center(); if (ca != null && ca[3] != null) try { ((Runnable) ca[3]).run(); } catch (Throwable ignored) {} }
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL: down = -1; invalidate(); return true;
                default: return down >= 0;
            }
        }

        private Object[] center() { synchronized (CENTER) { return CENTER.get(a); } }

        /** The middle pill's width in screen pixels: its label plus 64 px a side, at least 260 (at 1920). */
        private float centerW(Object[] ca) {
            float t = textK();
            cp.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
            cp.setTextSize(30f * t);
            return Math.max(260f * t, cp.measureText(String.valueOf(ca[1])) + 128f * t);
        }

        private final Paint cp = new Paint(Paint.ANTI_ALIAS_FLAG);

        private void pill(Canvas c, float l, float rt, boolean pressed) {
            r.set(l, 1f, rt, getHeight() - 1f);
            fill.setColor(0x1F85BAFF);
            c.drawRoundRect(r, RAD, RAD, fill);
            if (pressed) { fill.setColor(Palette.PRESS); c.drawRoundRect(r, RAD, RAD, fill); }
            line.setColor(0x3185BAFF);
            c.drawRoundRect(r, RAD, RAD, line);
        }

        // Kept from one draw to the next: made again for another size, cover, title or artist. Colours are the theme's as it draws.
        private int drawnTheme = -1;
        private final Path clip = new Path();
        private android.graphics.BitmapShader cover;
        private Bitmap coverOf;
        private String titleOf, titleCut, artistOf, artistCut;

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            r.set(npL(), 1f, npL() + npW(), h - 1f);
            clip.rewind();
            clip.addRoundRect(r, RAD, RAD, Path.Direction.CW);
            coverOf = null; titleOf = null; artistOf = null;
        }

        // Drawn in screen pixels: x positions inside the pills follow the width scale k, icon and text sizes the
        // text scale t, and everything vertical keeps ccNC's 90 px row (the bar is 90 px high on both units).
        @Override protected void onDraw(Canvas c) {
            drawnTheme = Palette.VERSION;
            float k = scale(), t = textK(), hh = getHeight();
            // Back and home.
            float nl = navL();
            pill(c, nl, nl + navW(), false);
            float[] cx = {nl + 83f * k, nl + 235f * k};
            float ir = 40f * t, pr = 38f * t;
            Bitmap[] ic = {back, home};
            for (int i = 0; i < 2; i++) {
                if (down == i) { fill.setColor(Palette.PRESS); c.drawCircle(cx[i], 45f, pr, fill); }
                if (ic[i] != null) { r.set(cx[i] - ir, 45f - ir, cx[i] + ir, 45f + ir); c.drawBitmap(Art.ink(ic[i]), null, r, bmp); }   // dark in light themes
            }
            Object[] ca = center();
            if (ca != null) {   // the app's action, centred
                float w = centerW(ca), l = (getWidth() - w) / 2f;
                if (Boolean.TRUE.equals(ca[2])) {
                    r.set(l, 1f, l + w, hh - 1f);
                    fill.setColor(Palette.alpha(Palette.ACCENT, 0x66));
                    c.drawRoundRect(r, RAD, RAD, fill);
                    if (down == 3) { fill.setColor(Palette.PRESS); c.drawRoundRect(r, RAD, RAD, fill); }
                    line.setColor(Palette.ACCENT);
                    c.drawRoundRect(r, RAD, RAD, line);
                } else pill(c, l, l + w, down == 3);
                cp.setColor(Palette.TEXT);
                String s = String.valueOf(ca[1]);
                c.drawText(s, l + (w - cp.measureText(s)) / 2f, 45f - (cp.descent() + cp.ascent()) / 2f, cp);
            }
            if (nowPlaying) {
                float l = npL(), pw = npW(); // now-playing pill origin and width
                pill(c, l, l + pw, down == 2);
                // Cover (or the media icon on a plain tile), 90 x 90, rounded.
                r.set(l, 0f, l + 90f, 90f);
                if (art != coverOf) {
                    coverOf = art;
                    cover = null;   // not kept for a track without one
                    if (art != null) {
                        cover = new android.graphics.BitmapShader(art, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
                        android.graphics.Matrix m = new android.graphics.Matrix();
                        float sc = Math.max(90f / art.getWidth(), 90f / art.getHeight());
                        m.setScale(sc, sc);
                        m.postTranslate(l + (90f - art.getWidth() * sc) / 2f, (90f - art.getHeight() * sc) / 2f);
                        cover.setLocalMatrix(m);
                    }
                }
                if (art != null) {
                    bmp.setShader(cover);
                    c.drawRoundRect(r, RAD, RAD, bmp);
                    bmp.setShader(null);
                } else {
                    fill.setColor(0x2285BAFF);
                    c.drawRoundRect(r, RAD, RAD, fill);
                    Bitmap mi = Art.icon(getContext(), sourceIcon());
                    if (mi != null) { r.set(l + 21f, 21f, l + 69f, 69f); c.drawBitmap(Art.ink(mi), null, r, bmp); }
                }
                // Progress line along the top of the text area.
                float tx = l + 90f, tw = pw - 90f;
                if (dur > 0) {
                    // Clipped to the card's rounded outline so the line follows its top-right corner.
                    c.save();
                    c.clipPath(clip);
                    bar.setColor(Palette.alpha(Palette.TEXT, 0x33));
                    r.set(tx, 1f, l + pw, 5f);
                    c.drawRect(r, bar);
                    bar.setColor(Palette.ACCENT);
                    r.set(tx, 1f, tx + tw * Math.min(1f, (float) pos / dur), 5f);
                    c.drawRect(r, bar);
                    c.restore();
                }
                // Title (28 px) and artist, left margin 18.
                if (!title.isEmpty()) {
                    tp.setTextSize(28f * t);
                    tp.setColor(Palette.TEXT);
                    float avail = tw - 28f * t;
                    boolean two = !artist.isEmpty();
                    if (!title.equals(titleOf)) {
                        titleOf = title;
                        titleCut = android.text.TextUtils.ellipsize(title, tp, avail, android.text.TextUtils.TruncateAt.END).toString();
                    }
                    c.drawText(titleCut, tx + 18f * t, two ? 40f : 54f, tp);
                    if (two) {
                        tp.setColor(Palette.SUBTEXT);
                        if (!artist.equals(artistOf)) {
                            artistOf = artist;
                            artistCut = android.text.TextUtils.ellipsize(artist, tp, avail, android.text.TextUtils.TruncateAt.END).toString();
                        }
                        c.drawText(artistCut, tx + 18f * t, 76f, tp);
                    }
                }
            }
        }

        private String sourceIcon() {
            if (action.contains("dipoaudio")) return "carplay";
            if (action.contains("usb")) return "usb_music";
            if (action.contains("btaudio")) return "bt_audio";
            if (action.contains("radio") || action.contains("sxm")) return "media_radio";
            return "media";
        }
    }

    /** Back and home on the left, the title, then date / Bluetooth / clock painted over the right. */
    public static final class TopBar extends LinearLayout {
        /** Off for screens whose own ccNC tab bar sits in the centre of the top row (e.g. Weather). */
        public boolean showDate = true;
        private final Activity a;
        private final float dp;
        private final Paint date = new Paint(Paint.ANTI_ALIAS_FLAG), time = new Paint(Paint.ANTI_ALIAS_FLAG),
                ampm = new Paint(Paint.ANTI_ALIAS_FLAG), bt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ClockText text = new ClockText();
        private final Path btPath = new Path();
        private final Runnable tick = new Runnable() {
            @Override public void run() { invalidate(); postDelayed(this, 20000); }
        };

        TopBar(Activity activity, String title) {
            super(activity);
            this.a = activity;
            dp = a.getResources().getDisplayMetrics().density;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding((int) (10 * dp), 0, (int) (24 * dp), 0);
            setWillNotDraw(false);
            date.setTypeface(Fonts.get(a, Fonts.SEMIBOLD));
            date.setTextSize(20 * dp);
            date.setTextAlign(Paint.Align.CENTER);
            time.setTypeface(Fonts.get(a, Fonts.SEMIBOLD));
            time.setTextSize(24 * dp);
            ampm.setTypeface(Fonts.get(a, Fonts.SEMIBOLD));
            ampm.setTextSize(12 * dp);
            bt.setStyle(Paint.Style.STROKE);
            bt.setStrokeWidth(1.8f * dp);
            bt.setStrokeJoin(Paint.Join.ROUND);
            bt.setStrokeCap(Paint.Cap.ROUND);

            // Top left: the active profile (photo + name), like stock Gen5W and ccNC. Tap: ccNC Profile.
            addView(new ProfileChip(a), new LinearLayout.LayoutParams(-2, -1));
            View sep = new View(a);
            sep.setBackgroundColor(Palette.alpha(Palette.TEXT, 0x33));
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(Math.max(1, (int) dp), (int) (26 * dp));
            sp.leftMargin = (int) (12 * dp);
            addView(sep, sp);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = (int) (16 * dp);
            TextView t = new TextView(a);
            t.setText(title);
            t.setTextSize(22f);
            t.setTextColor(Palette.TEXT);
            t.setTypeface(Fonts.get(a, Fonts.SEMIBOLD));
            t.setSingleLine(true);
            addView(t, lp);
        }

        private View button(String icon, OnClickListener click) {
            final Bitmap b = Art.chrome(a, icon);
            View v = new View(a) {
                private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                private final Paint hi = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF r = new RectF();
                @Override protected void onDraw(Canvas c) {
                    float w = getWidth(), h = getHeight();
                    if (isPressed()) { hi.setColor(Palette.PRESS); c.drawCircle(w / 2, h / 2, Math.min(w, h) / 2 - 2, hi); }
                    if (b != null) { r.set(0, 0, w, h); c.drawBitmap(Art.ink(b), null, r, p); }
                }
                @Override public void setPressed(boolean pressed) { super.setPressed(pressed); invalidate(); }
            };
            v.setClickable(true);
            v.setOnClickListener(click);
            v.setLayoutParams(new LinearLayout.LayoutParams((int) (50 * dp), (int) (50 * dp)));
            return v;
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(tick); }

        @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }

        /** The clock (right end of the bar): 7 taps open the developer menu. */
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getX() < getWidth() - 170 * dp) return super.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP) DevMenu.tap(a);
            return true;
        }

        /** Right edge of what a child actually draws (a LinearLayout row ends at its last visible child). */
        private static float contentRight(android.view.View v) {
            if (v instanceof android.view.ViewGroup && !(v instanceof android.widget.AdapterView)) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                float r = 0;
                for (int i = 0; i < g.getChildCount(); i++) {
                    android.view.View k = g.getChildAt(i);
                    if (k.getVisibility() == VISIBLE) r = Math.max(r, k.getLeft() + contentRight(k));
                }
                return r;
            }
            if (v instanceof android.widget.TextView) {
                android.widget.TextView t = (android.widget.TextView) v;
                float tw = t.getPaint().measureText(String.valueOf(t.getText())) + t.getPaddingLeft() + t.getPaddingRight();
                return Math.min(v.getWidth(), tw);
            }
            return v.getWidth();
        }

        @Override protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            int col = Palette.TEXT;
            date.setColor(col); time.setColor(col); ampm.setColor(col); bt.setColor(col);
            float w = getWidth(), base = getHeight() / 2f + 8 * dp;
            text.update(getContext());
            String ds = text.date;
            // The date steps aside whenever the left side (title, breadcrumb, tags) reaches into its space, so a long
            // sub-menu title never runs into it.
            float half = date.measureText(ds) / 2f + 24 * dp, leftEnd = 0;
            for (int i = 0; i < getChildCount(); i++) {
                android.view.View v = getChildAt(i);
                if (v.getVisibility() == VISIBLE && v.getLeft() < w / 2f) leftEnd = Math.max(leftEnd, v.getLeft() + contentRight(v));
            }
            if (showDate && leftEnd < w / 2f - half) c.drawText(ds, w / 2f, base, date);
            String t = text.time, ap = text.ampm;
            float right = w - 24f * dp;
            float apW = ap.isEmpty() ? 0 : ampm.measureText(ap) + 3f * dp;
            float tW = time.measureText(t);
            if (!ap.isEmpty()) c.drawText(ap, right - apW + 3f * dp, base, ampm);
            c.drawText(t, right - apW - tW, base, time);
            BluetoothAdapter ad = null;
            try { ad = BluetoothAdapter.getDefaultAdapter(); } catch (Throwable ignored) {}
            if (btOn(ad)) glyph(c, right - apW - tW - 22f * dp, base - 8f * dp, 9f * dp);
        }

        private void glyph(Canvas c, float cx, float cy, float s) {
            Path p = btPath;
            p.rewind();
            p.moveTo(cx - s * 0.55f, cy - s * 0.45f);
            p.lineTo(cx + s * 0.5f, cy + s * 0.45f);
            p.lineTo(cx, cy + s);
            p.lineTo(cx, cy - s);
            p.lineTo(cx + s * 0.5f, cy - s * 0.45f);
            p.lineTo(cx - s * 0.55f, cy + s * 0.45f);
            c.drawPath(p, bt);
        }
    }
}
