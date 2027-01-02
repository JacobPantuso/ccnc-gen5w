package dev.ccnc.home;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * The full-screen notes ccNC Home shows over itself, at most one at a time ({@link #decide}):
 *   Restart     a ccNC install or update happened since this boot (scripts/post.sh's {@link #MARKER} names this boot).
 *               post.sh asked NEMESIS for a restart; while that request is waiting (other jobs queued, or its
 *               countdown up) or an install is still running, nothing shows. Once the owner chose Later there, this
 *               asks again, then every {@link #NAG_MS}. Restart Now restarts through NEMESIS root.
 *   Welcome     once, after the first install (Home's first install = its last update) and its restart.
 *   What's New  the first start after an update. Both are {@link WelcomeFlow}, with "installed" or "updated".
 * All three look the same whatever the theme.
 * The installed version is the package's (/data/ccnc/version, written by post.sh), not an app's. Without it (an app
 * installed by hand) only Restart can show.
 */
final class Intro {
    static final String MARKER = "/data/ccnc/updated";
    static final String VERSION = "/data/ccnc/version";
    /** pre.sh's mark while an install runs (scripts/common.sh INSTALLING). */
    static final String INSTALLING = "/data/ccnc/install-unfinished";
    /** pre.sh / post.sh running ("boot <id>", only this boot's counts). */
    static final String BUSY = "/data/ccnc/busy";
    /** NEMESIS's queue: its restart request (counted down once the queue is empty, dropped on Later) and jobs. */
    static final String QUEUE = "/data/nemesis/queue";
    static final String NEMESIS_REBOOT = QUEUE + "/reboot.req";
    static final String REPO = "https://github.com/JacobPantuso/ccnc-gen5w";
    static final String COFFEE = "https://buymeacoffee.com/jacobpantuso";
    /** After Later, the Restart screen waits this long before it shows again. */
    static final long NAG_MS = 10 * 60 * 1000L;
    static final int NONE = 0, RESTART = 1, WELCOME = 2, WHATS_NEW = 3;
    /** The same look whatever the theme: dark, in ccNC Nebula's colours (Theme.NEBULA). */
    static final int FG = 0xFFFFFFFF, SUB = 0xFFB4BEC6, ACCENT = 0xFF4FB3E8;
    static final int[] BG = {0xFF05070A, 0xFF0B1118, 0xFF101922, 0xFF06090C};

    private static long laterAt;   // per process: Home is recreated on a profile change, the wait isn't

    private final Activity a;
    private final FrameLayout root;
    private final View home, chip;   // Home's pages and profile chip, for WelcomeFlow's way out
    final Typeface bold, regular;
    private final float dp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout shown;
    private WelcomeFlow flow;
    private boolean covers;   // the screen is up and nothing under it shows
    private Runnable back;
    private boolean active;   // Home is resumed
    private final Runnable recheck = new Runnable() { @Override public void run() { if (active) check(); } };

    Intro(Activity a, FrameLayout root, View home, View chip, Typeface bold, Typeface regular) {
        this.a = a; this.root = root; this.home = home; this.chip = chip; this.bold = bold; this.regular = regular;
        dp = a.getResources().getDisplayMetrics().density;
    }

    /**
     * Which screen to show. restart: an install since this boot; fresh: Home's first install is its last update;
     * installed: the package version (null unknown); seen: the version the owner last saw a screen for.
     */
    static int decide(boolean busy, boolean restart, long nagWaitLeft, boolean welcomeDone, boolean fresh, String installed, String seen) {
        if (busy) return NONE;   // an install running, or NEMESIS about to ask for its restart
        if (restart) return nagWaitLeft > 0 ? NONE : RESTART;
        if (installed == null) return NONE;
        if (!welcomeDone && fresh) return WELCOME;
        return installed.equals(seen) ? NONE : WHATS_NEW;
    }

    /** Home resumed: shows what {@link #decide} says, unless a screen is already up. Main thread. */
    void resume() {
        active = true;
        check();
    }

    void pause() {
        active = false;
        ui.removeCallbacks(recheck);
    }

    boolean showing() { return shown != null; }

    /** The full-screen gradient hides {@code child} of Home's root: drawing it on every frame would be for nothing. */
    boolean hides(View child) { return covers && shown != null && root.indexOfChild(child) < root.indexOfChild(shown); }

    /** Home shows through again. */
    void uncover() {
        covers = false;
        root.invalidate();
    }

    /** Home is closing. */
    void destroy() {
        pause();
        ui.removeCallbacksAndMessages(null);
        if (flow != null) flow.cancel();
    }

    /** Valet Mode: takes the screen down and stops re-asking until {@link #resume()}. */
    void hide() {
        pause();
        close();
    }

    private void check() {
        ui.removeCallbacks(recheck);
        if (shown != null || a.isFinishing()) return;
        SharedPreferences p = prefs();
        long left = laterAt == 0 ? 0 : laterAt + NAG_MS - SystemClock.elapsedRealtime();
        String installed = installedVersion();
        boolean busy = busy();
        // While NEMESIS still has the restart to ask for, look again shortly (its Later doesn't resume Home if
        // another app is in front).
        if (busy) ui.postDelayed(recheck, 15000);
        boolean restart = restartPending();
        if (!busy && restart && left > 0) ui.postDelayed(recheck, left + 1000);   // Later's wait, also after Home was left
        int kind = decide(busy, restart, left, p.getBoolean("welcome_done", false), freshInstall(), installed,
                p.getString("seen_version", null));
        android.util.Log.i("ccncHome", "intro: " + kind + " (installed " + installed + ", seen " + p.getString("seen_version", null) + ")");
        if (kind == RESTART) showRestart(installed);
        else if (kind == WELCOME) showWelcome(installed);
        else if (kind == WHATS_NEW) showWhatsNew(installed);
    }

    /** Back on a screen: Restart = Later, Welcome / What's New = {@link WelcomeFlow#back}. True = handled. */
    boolean onBack() {
        if (shown == null) return false;
        if (back != null) back.run();
        return true;
    }

    private SharedPreferences prefs() { return a.getSharedPreferences("intro", Context.MODE_PRIVATE); }

    /** The owner has seen this version's screen: Welcome never shows again, What's New not for this version. */
    private void seen(String version) {
        SharedPreferences.Editor e = prefs().edit().putBoolean("welcome_done", true);
        if (version != null) e.putString("seen_version", version);
        e.commit();   // on disk now: the car can cut the power any time
    }

    /**
     * The marker names the boot it was written in ("boot &lt;id&gt;" line, as uninstall-pending): pending while that's
     * this boot. A marker without one (or no boot id to read) falls back to its time against the boot's.
     */
    static boolean restartPending() {
        File f = new File(MARKER);
        if (!f.exists()) return false;
        String id = null, now = firstLine("/proc/sys/kernel/random/boot_id");
        java.io.BufferedReader in = null;
        try {
            in = new java.io.BufferedReader(new java.io.FileReader(f));
            for (String l; (l = in.readLine()) != null; ) if (l.startsWith("boot ")) id = l.substring(5).trim();
        } catch (Throwable ignored) {
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
        if (id != null && id.length() > 0 && now != null) return id.equals(now);
        long boot = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        return f.lastModified() > boot;
    }

    static String installedVersion() { return firstLine(VERSION); }

    /**
     * An install is running or NEMESIS will ask for its restart: ccNC's scripts (busy, install-unfinished), any queued
     * or running NEMESIS job, NEMESIS's restart request, or a NEMESIS install / uninstall / update / wipe run
     * directly (adb, the Manager's own update), which has no job file. A restart now would cut it off.
     */
    static boolean busy() {
        if (new File(INSTALLING).exists() || new File(NEMESIS_REBOOT).exists()) return true;
        String b = firstLine(BUSY), now = firstLine("/proc/sys/kernel/random/boot_id");
        if (b != null && (now == null || b.equals("boot " + now))) return true;
        File[] jobs = new File(QUEUE).listFiles();
        if (jobs != null) for (File j : jobs) {
            if (!j.getName().endsWith(".job")) continue;
            String st = jobState(j);
            if ("queued".equals(st) || "running".equals(st)) return true;
        }
        return nemesisRunning();
    }

    private static boolean nemesisRunning() {
        File[] procs = new File("/proc").listFiles();
        if (procs == null) return false;
        byte[] b = new byte[256];
        for (File p : procs) {
            String n = p.getName();
            if (n.isEmpty() || n.charAt(0) < '0' || n.charAt(0) > '9') continue;
            java.io.FileInputStream in = null;
            try {
                in = new java.io.FileInputStream(new File(p, "cmdline"));
                int len = in.read(b);
                if (len <= 0) continue;
                String[] argv = new String(b, 0, len, "UTF-8").split("\0");
                if (argv.length < 2 || !(argv[0].equals("nemesis") || argv[0].endsWith("/nemesis"))) continue;
                String op = argv[1];
                if (op.equals("install") || op.equals("uninstall") || op.equals("update") || op.equals("wipe")) return true;
            } catch (Throwable ignored) {
            } finally {
                try { if (in != null) in.close(); } catch (Throwable ignored) { }
            }
        }
        return false;
    }

    private static String jobState(File f) {
        java.io.BufferedReader in = null;
        try {
            in = new java.io.BufferedReader(new java.io.FileReader(f));
            for (String l; (l = in.readLine()) != null; ) if (l.startsWith("state=")) return l.substring(6).trim();
        } catch (Throwable ignored) {
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
        return null;
    }

    private static String firstLine(String path) {
        java.io.BufferedReader in = null;
        try {
            in = new java.io.BufferedReader(new java.io.FileReader(path));
            String v = in.readLine();
            v = v == null ? "" : v.trim();
            return v.isEmpty() ? null : v;
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    private boolean freshInstall() {
        try {
            PackageInfo i = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            return i.firstInstallTime == i.lastUpdateTime;
        } catch (Throwable t) { return false; }
    }

    private void close() {
        if (flow != null) flow.cancel();
        flow = null;
        if (covers) uncover();
        if (shown != null) root.removeView(shown);
        shown = null;
        back = null;
    }

    // ---- Restart ----

    private void showRestart(String version) {
        FrameLayout o = overlay(new Backdrop(a));
        LinearLayout col = column();
        TextView title = text("Restart to Finish Updating", 36, FG, bold);
        title.setGravity(Gravity.CENTER);
        col.addView(title);
        TextView body = text(dev.ccnc.common.Lang.f("{} Restart the head unit to finish.", version == null ? "ccNC is installed." : dev.ccnc.common.Lang.f("ccNC {} is installed.", version)), 21, SUB, regular);
        body.setGravity(Gravity.CENTER);
        col.addView(body, margins(-2, -2, 0, 18, 0, 0));
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        final TextView later = pill("Later", false);
        final TextView now = pill("Restart Now", true);
        row.addView(later, margins(-2, -2, 0, 0, 0, 0));
        row.addView(now, margins(-2, -2, px(20), 0, 0, 0));
        col.addView(row, margins(-2, -2, 0, 44, 0, 0));
        // 1100 dp, or the screen less a 40 dp margin each side where that is narrower (the 8" unit).
        o.addView(col, new FrameLayout.LayoutParams(Math.min(px(1100), dev.ccnc.common.Screen.width(a) - px(80)), -2, Gravity.CENTER));
        final Runnable dismiss = new Runnable() { @Override public void run() {
            laterAt = SystemClock.elapsedRealtime();
            close();
            ui.postDelayed(recheck, NAG_MS + 1000);   // again in 10 minutes, also when Home stays open
        } };
        later.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { beep(); dismiss.run(); } });
        now.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            beep();
            restartNow(now, later);
        } });
        back = dismiss;
    }

    private void restartNow(final TextView now, final TextView later) {
        if (busy()) {   // an install started since this screen came up: NEMESIS asks when it's done
            dev.ccnc.common.Notice.warn(a, "An install is running. Restart once it's done.");
            close();
            ui.postDelayed(recheck, 15000);
            return;
        }
        now.setText(dev.ccnc.common.Lang.part("Restarting…"));
        now.setEnabled(false);
        later.setEnabled(false);
        new Thread(new Runnable() { @Override public void run() {
            // As the developer menu's Reboot: init restarts the unit. sync first, so nothing just written is lost.
            final String r = dev.ccnc.common.DevMenu.root("sync; setprop sys.powerctl reboot", 15000);
            ui.postDelayed(new Runnable() { @Override public void run() {
                // Still here: it didn't work. (15 s: a shutdown with sync can take a while.)
                if (a.isFinishing() || shown == null) return;
                android.util.Log.w("ccncHome", "restart didn't happen: " + r);
                now.setText(dev.ccnc.common.Lang.part("Restart Now"));
                now.setEnabled(true);
                later.setEnabled(true);
                dev.ccnc.common.Notice.warn(a, "The head unit didn't restart. Turn the car off and on again.");
            } }, 15000);
        } }, "ccncRestart").start();
    }

    // ---- Welcome / What's New ----

    private void showWelcome(String version) {
        showDone(dev.ccnc.common.Lang.f("ccNC {} installed successfully.", version), version);
    }

    private void showWhatsNew(String version) {
        showDone(dev.ccnc.common.Lang.f("ccNC updated to {} successfully.", version), version);
    }

    private void showDone(String status, final String version) {
        GlowField glow = new GlowField(a);
        final FrameLayout o = overlay(glow);
        // The gradient fades in by itself, not the whole layer: that would need a second full-screen buffer.
        o.animate().cancel();
        o.setAlpha(1f);
        glow.setAlpha(0f);
        glow.animate().alpha(1f).setDuration(350).withEndAction(new Runnable() { @Override public void run() {
            if (shown != o) return;
            covers = true;
            root.invalidate();
        } }).start();
        flow = new WelcomeFlow(a, this, o, glow, home, chip, status, version, driveModes(), new WelcomeFlow.Done() {
            @Override public void seen() { Intro.this.seen(version); }
            @Override public void gone() { close(); }
        });
        back = new Runnable() { @Override public void run() { if (flow != null) flow.back(); } };
    }

    /** The cars whose drive mode popup is ccNC's ({@link DriveModePopup}): the wide screen, specification 25 or later. */
    private boolean driveModes() {
        try { return !narrow() && Integer.parseInt(dev.ccnc.common.StartupScreen.prop("ro.product.opt.stepofspec").trim()) >= 25; }
        catch (NumberFormatException e) { return false; }
    }

    private boolean narrow() { return dev.ccnc.common.Screen.narrow(a); }

    // ---- views ----

    /** The full-screen layer: its own background whatever the theme, taking every touch so nothing under it reacts. */
    private FrameLayout overlay(View backdrop) {
        close();
        FrameLayout o = new FrameLayout(a);
        o.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        o.setClickable(true);
        o.setSoundEffectsEnabled(false);   // a tap beside the buttons does nothing, so no click sound either
        o.setTag("intro");
        root.addView(o, new FrameLayout.LayoutParams(-1, -1));
        o.setAlpha(0f);
        o.animate().alpha(1f).setDuration(200).start();
        shown = o;
        return o;
    }

    LinearLayout column() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        return c;
    }

    TextView text(String s, float sp, int color, Typeface face) {
        TextView t = new TextView(a);
        t.setText(dev.ccnc.common.Lang.part(s));
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setLineSpacing(px(6), 1f);
        t.setIncludeFontPadding(false);
        return t;
    }

    TextView pill(String s, boolean primary) {
        TextView t = text(s, 19, primary ? 0xFF10161C : FG, bold);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(px(180));
        t.setPadding(px(32), px(16), px(32), px(16));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(px(30));
        d.setColor(primary ? ACCENT : 0x26FFFFFF);
        t.setBackground(d);
        t.setSoundEffectsEnabled(false);   // the click sounds through Chrome.beep only (else a double beep)
        return t;
    }

    /** A QR code on a white card (a phone camera needs dark on light), sized by its layout. */
    View qrCard(final String url) {
        final dev.ccnc.common.Qr q = dev.ccnc.common.Qr.encode(url);
        return new View(a) {
            private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint mod = new Paint();
            private final RectF r = new RectF();
            { card.setColor(0xFFFFFFFF); mod.setColor(0xFF000000); }
            @Override protected void onDraw(Canvas c) {
                float s = Math.min(getWidth(), getHeight());
                r.set(0, 0, s, s);
                c.drawRoundRect(r, px(20), px(20), card);
                int n = q.size + 8;   // 4 light modules on each side
                int m = (int) (s / n);   // whole pixels per module and a whole-pixel offset: no seams between modules
                int o = Math.round((s - m * q.size) / 2f);
                for (int y = 0; y < q.size; y++)
                    for (int x = 0; x < q.size; x++)
                        if (q.dark(x, y)) c.drawRect(o + x * m, o + y * m, o + (x + 1) * m, o + (y + 1) * m, mod);
            }
        };
    }

    /** The Restart screen's background: a dark gradient in Nebula's colours, whatever the theme. */
    private static final class Backdrop extends View {
        private final Paint p = new Paint();
        Backdrop(Context c) { super(c); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            p.setShader(new android.graphics.LinearGradient(0, 0, w, h, BG, new float[]{0f, 0.4f, 0.75f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas c) { c.drawRect(0, 0, getWidth(), getHeight(), p); }
    }

    LinearLayout.LayoutParams margins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.setMargins(px(l), px(t), px(r), px(b));
        return lp;
    }

    void beep() { dev.ccnc.common.Chrome.beep(a); }
    int px(float d) { return Math.round(d * dp); }
}
