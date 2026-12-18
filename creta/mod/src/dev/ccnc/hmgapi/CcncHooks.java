package dev.ccnc.hmgapi;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Message;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import hmgapi.hook.LoadedApp;
import hmgapi.hook.MethodHook;
import hmgapi.hook.ModContext;
import hmgapi.hook.ModEntry;
import hmgapi.hook.Points;

import java.io.File;
import java.lang.reflect.Method;

/**
 * ccNC's changes to the car's own software, as HMG-API hooks (what the NEMESIS package's LivePatch steps did by
 * rewriting files; nothing on /system changes here). Each one:
 *   - is switched by ccNC Setup (Settings.Global ccnc_change_<step>, read each time it acts; unreadable = off);
 *   - falls back to the car's own behaviour on any error, any missing point and any app it can't verify;
 *   - runs only in its own app's process (none in the rear camera's, eCall's or telematics').
 *
 *   volume    system_server, MicomVolumePanel: the stock volume strip isn't drawn (replace); ccNC Home's bar shows instead
 *             (Home waits for sys.ccnc.volume_hook=1, so never both)
 *   sideosd   RightScreenHome, canShowSSOsd(..) answers false: apps show their own popup (or ccNC's) instead of the
 *             right-hand screen's
 *   climate   the climate app: inside its climate / seat key handlers, the stock screen's startActivity goes to ccNC Climate
 *   welcome   com.mobis.welcome: the start-up video plays ccNC's file instead of the stock one
 *   consent   SystemUI: ccNC's start-up profile chooser inside the stock start-up screen's own window (see Consent)
 *   usbfiles  USB Music: no "No supported files" popup; ccNC Home shows its own
 *   lowbattery EV3: style the existing warning dialog views on resume
 */
public final class CcncHooks extends ModEntry {
    static final String TAG = "ccncHooks";
    static ModContext mod;
    static final String HOME = "dev.ccnc.home";

    @Override
    public void zygoteInit(final ModContext m) {
        mod = m;
        try {
            m.hook(null, "framework.HkmcLoader.automotiveService", new MethodHook() {
                boolean done;
                @Override protected void afterHookedMethod(Param p) {
                    if (done || p.getResult() == null) return;
                    done = true;
                    try {
                        ClassLoader cl = (ClassLoader) Points.get(null, "framework.HkmcLoader.classLoader", p.getResult());
                        Volume.install(cl);
                    } catch (Throwable t) {
                        mod.error("volume: the car's volume service wasn't found; the stock strip stays", t);
                    }
                }
            });
        } catch (Throwable t) {
            m.error("volume: not hooked; the stock strip stays", t);
        }
    }

    @Override
    public void appLoaded(ModContext m, LoadedApp app) {
        String p = app.packageName;
        try {
            if ("com.android.systemui".equals(app.processName)) {
                ClassLoader cl = "com.android.systemui".equals(p) ? app.classLoader : systemUiLoader(app);
                if (cl != null) Consent.install(cl);
            } else if (Logic.CLIMATE_PKG.equals(p)) ClimateKeys.install(app.classLoader);
            else if ("com.mobis.welcome".equals(p)) Welcome.install(app.classLoader);
            else if ("com.mobis.splitscreen.right".equals(p)) SidePopups.install(app.classLoader, app.context);
            else if ("com.daudio.av.app.usbmusic".equals(p)) UsbPopup.install(app.classLoader, app.context);
            else if (ValetStyle.PACKAGE.equals(p) && p.equals(app.processName)) ValetStyle.install(m);
            else if (EvPopupStyle.PACKAGE.equals(p) && app.context instanceof android.app.Application)
                ((android.app.Application) app.context).registerActivityLifecycleCallbacks(new EvPopupStyle());
        } catch (Throwable t) {
            m.error("hooks in " + p + ": not in; that app stays stock", t);
        }
    }

    /**
     * SystemUI's process on the Creta starts as the keyguard package (com.android.keyguard shares SystemUI's uid and
     * process, and is the one bound: "app com.android.keyguard (com.android.systemui)" on every start in the drive logs),
     * so appLoaded never sees com.android.systemui there, and the start-up screen (SystemUI.apk's ConsentScreen, in that
     * process) never got the chooser. SystemUI's own code comes from a package context with its code: the process's
     * package cache hands the same LoadedApk (so the same class loader) to SystemUI's service when it starts, as long as
     * it stays alive, which this field sees to. Null: the stock screen.
     */
    static volatile Context systemUi;

    static ClassLoader systemUiLoader(LoadedApp app) {
        if (app.context == null) { log("start-up chooser: no context in " + app.packageName + "; stock screen"); return null; }
        try {
            Context c = app.context.createPackageContext("com.android.systemui", Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            systemUi = c;
            log("start-up chooser: SystemUI's code from its process (bound as " + app.packageName + ")");
            return c.getClassLoader();
        } catch (Throwable t) {
            mod.error("start-up chooser: SystemUI's code not reached from " + app.packageName + "; stock screen", t);
            return null;
        }
    }

    // ---- shared ----

    /** The owner's switch for a step (ccNC Setup), read now. Unreadable (no context, settings not up yet): off. */
    static boolean on(Context c, String step) {
        if (c == null) return false;
        try {
            return Logic.switchOn(Settings.Global.getString(c.getContentResolver(), "ccnc_change_" + step), true);
        } catch (Throwable t) {
            return Logic.switchOn(null, false);
        }
    }

    /** system_server's own context (ActivityThread's system context). */
    static Context systemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object t = at.getMethod("currentActivityThread").invoke(null);
            return (Context) at.getMethod("getSystemContext").invoke(t);
        } catch (Throwable t) {
            return null;
        }
    }

    /** A ccNC app is installed, enabled, and signed with the key this mod's apps are signed with (AppCert). */
    static boolean ours(Context c, String pkg) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, android.content.pm.PackageManager.GET_SIGNATURES);
            if (pi.applicationInfo == null || !pi.applicationInfo.enabled) return false;   // disabled by the owner: stock
            if (pi.signatures == null || pi.signatures.length != 1) return false;
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(pi.signatures[0].toByteArray());
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x & 0xff));
            return b.toString().equalsIgnoreCase(AppCert.SHA256);
        } catch (Throwable t) {
            return false;
        }
    }

    static void log(String s) { if (mod != null) mod.log("ccNC: " + s); }

    // ---- volume strip (system_server) ----

    static final class Volume {
        /** Running only while ccNC Home's bar can draw (VolumeOsdService starts it once it reads the car's volume). */
        static final String BAR = "dev.ccnc.home.VolumeBarAlive";
        /** Both strip methods hooked: otherwise neither is skipped (one strip half-hidden is worse than stock). */
        static volatile boolean both;
        /** Read by the hook (never blocks); refreshed by the "ccncVolGate" thread. */
        static final Logic.BarGate gate = new Logic.BarGate();

        /**
         * ccNC's bar service runs now and the volume switch is on. Called only on the mod's own background thread, never
         * on the volume path: a binder call to the activity manager (and the settings provider) from system_server.
         */
        static boolean barRunning(Context c) {
            if (c == null || !on(c, "volume")) return false;
            long id = android.os.Binder.clearCallingIdentity();
            try {
                android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                java.util.List<android.app.ActivityManager.RunningServiceInfo> l = am.getRunningServices(500);
                if (l != null) for (android.app.ActivityManager.RunningServiceInfo s : l) {
                    if (s.service != null && s.started && HOME.equals(s.service.getPackageName()) && BAR.equals(s.service.getClassName())) return true;
                }
                return false;
            } finally {
                android.os.Binder.restoreCallingIdentity(id);
            }
        }

        /** The mod's own thread, holding no system lock: refreshes the gate about once a second. */
        static void startGate() {
            Thread t = new Thread(new Runnable() { @Override public void run() {
                java.util.concurrent.Callable<Boolean> check = new java.util.concurrent.Callable<Boolean>() {
                    Context c;
                    @Override public Boolean call() {
                        if (c == null) c = systemContext();
                        return barRunning(c);
                    }
                };
                boolean last = false, errorLogged = false;
                while (true) {
                    try {
                        boolean r = gate.refresh(android.os.SystemClock.elapsedRealtime(), check);
                        if (r != last) log("volume: ccNC's bar " + (r ? "running: the stock strip is skipped" : "not running or switched off: the stock strip shows"));
                        last = r;
                        Throwable e = gate.lastError;
                        if (e != null && !errorLogged) { errorLogged = true; mod.error("volume: bar check failed (the stock strip shows)", e); }
                    } catch (Throwable e) {
                        if (!errorLogged) { errorLogged = true; try { mod.error("volume: bar check failed (the stock strip shows)", e); } catch (Throwable ignored) { } }
                    }
                    try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                }
            } }, "ccncVolGate");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        }

        static void install(ClassLoader cl) {
            MethodHook skip = new MethodHook() {
                @Override protected void beforeHookedMethod(Param p) {
                    // Only a monotonic clock and a volatile read here: this is system_server's volume path, no binder call, no lock.
                    // ccNC Home's bar shows the change, mute included; only while it runs, else the stock strip.
                    if (gate.skip(both, android.os.SystemClock.elapsedRealtime())) p.setResult(null);
                }
            };
            boolean a = mod.hook(cl, "framework.MicomVolumePanel.onShowVolumeChanged", skip) != null;
            boolean b = mod.hook(cl, "framework.MicomVolumePanel.onShowVolumeChangedNew", skip) != null;
            if (a && b) {
                // ccNC Home draws its bar only once this is set (SystemChanges.volumeBarOff): never both, never neither.
                try {
                    Class.forName("android.os.SystemProperties").getMethod("set", String.class, String.class).invoke(null, "sys.ccnc.volume_hook", "1");
                    both = true;
                    startGate();
                } catch (Throwable t) {
                    both = false;   // Home won't draw: keep the stock strip
                    mod.error("volume: couldn't tell ccNC Home (its bar stays off, the stock strip shows)", t);
                }
            }
            log("volume strip hooks " + (a ? "in" : "not in") + " / " + (b ? "in" : "not in") + (both ? "" : ": the stock strip shows"));
        }
    }

    // ---- side popups (RightScreenHome) ----

    static final class SidePopups {
        static void install(ClassLoader cl, final Context app) {
            MethodHook h = new MethodHook() {
                @Override protected void beforeHookedMethod(Param p) {
                    try {
                        Context c = app != null ? app : p.thisObject instanceof Context ? (Context) p.thisObject : null;
                        if (on(c, "sideosd")) p.setResult(Boolean.FALSE);
                    } catch (Throwable t) { /* stock answer */ }
                }
            };
            log("side popups hook " + (mod.hook(cl, "rightscreen.SplitScreenService.canShowSsOsd", h) != null ? "in" : "not in"));
            if (android.os.SystemClock.elapsedRealtime() >= Logic.STARTUP_BANNER_MS) return;
            // Only the refresh posts the timed banner. Leave page enablement alone.
            startupBanner(cl, app, "rightscreen.AvOffView.refresh");
        }

        static void startupBanner(ClassLoader cl, final Context app, final String point) {
            try {
                if (!Points.has(point)) return;
                mod.hook(cl, point, new MethodHook() {
                    @Override protected void beforeHookedMethod(Param p) {
                        if (!Logic.startupBanner(p.args, android.os.SystemClock.elapsedRealtime())
                                || !on(app, "sideosd")) return;
                        p.setResult(null);
                        log("startup banner skipped: Media Off");
                    }
                });
            } catch (Throwable t) {
                mod.error("startup banner stays stock: " + point, t);
            }
        }
    }

    // ---- climate and seat keys (the climate app) ----

    static final class ClimateKeys {
        static final ThreadLocal<int[]> DEPTH = new ThreadLocal<int[]>() { @Override protected int[] initialValue() { return new int[1]; } };

        static void install(ClassLoader cl) {
            MethodHook in = new MethodHook() {
                @Override protected void beforeHookedMethod(Param p) { DEPTH.get()[0]++; }
                @Override protected void afterHookedMethod(Param p) { int[] d = DEPTH.get(); if (d[0] > 0) d[0]--; }
            };
            boolean a = mod.hook(cl, "climate.ClimateManager.openClimate", in) != null;
            boolean b = mod.hook(cl, "climate.ClimateManager.openSeats", in) != null;
            if (!a && !b) { log("climate keys: no key handler found; stock"); return; }
            MethodHook start = new MethodHook() {
                @Override protected void beforeHookedMethod(Param p) {
                    try {
                        if (DEPTH.get()[0] <= 0 || !(p.args[0] instanceof Intent) || !(p.thisObject instanceof Context)) return;
                        Intent i = (Intent) p.args[0];
                        android.content.ComponentName cn = i.getComponent();
                        String act = Logic.climateAction(DEPTH.get()[0], cn == null ? null : cn.getPackageName(), cn == null ? null : cn.getClassName(), i.getAction());
                        if (act == null) return;
                        Context c = (Context) p.thisObject;
                        if (!on(c, "climate") || !ours(c, Logic.CCNC_CLIMATE)) return;
                        Intent to = new Intent(act).setPackage(Logic.CCNC_CLIMATE);
                        if (c.getPackageManager().resolveActivity(to, 0) == null) return;   // ccNC Climate can't take it: stock
                        i.setComponent(null);
                        i.setAction(act);
                        i.setPackage(Logic.CCNC_CLIMATE);
                        log("climate key -> ccNC Climate (" + act.substring(act.lastIndexOf('.') + 1) + ")");
                    } catch (Throwable t) { /* stock screen */ }
                }
            };
            log("climate keys hook " + (mod.hook(null, "framework.ContextImpl.startActivity", start) != null ? "in" : "not in"));
        }
    }

    // ---- welcome video (com.mobis.welcome) ----

    static final class Welcome {
        static final String DIR = "/data/ccnc/video";

        static void install(ClassLoader cl) {
            MethodHook h = new MethodHook() {
                @Override protected void beforeHookedMethod(Param p) {
                    try {
                        Uri u = (Uri) p.args[0];
                        if (u == null || !"android.resource".equals(u.getScheme()) || !"com.mobis.welcome".equals(u.getAuthority())) return;
                        Context c = ((View) p.thisObject).getContext();
                        String name = c.getResources().getResourceEntryName(Integer.parseInt(u.getLastPathSegment()));
                        String file = Logic.welcomeVideo(name);
                        if (file == null || !on(c, "welcome")) return;
                        File f = new File(DIR, file);
                        if (!f.isFile() || !f.canRead() || f.length() == 0) return;
                        p.args[0] = Uri.fromFile(f);
                        log("welcome video " + name + " -> ccNC's");
                    } catch (Throwable t) { /* stock video */ }
                }
            };
            log("welcome video hook " + (mod.hook(null, "framework.VideoView.setVideoUri", h) != null ? "in" : "not in"));
        }
    }

    // ---- USB "No supported files" (USB Music) ----

    static final class UsbPopup {
        static void install(final ClassLoader cl, final Context app) {
            MethodHook h = new MethodHook() {
                @Override protected void beforeHookedMethod(Param p) {
                    try {
                        Object type = Points.get(cl, "usbmusic.AlertPopupView.type", p.thisObject);
                        if (!(type instanceof Enum) || !Logic.usbHide(((Enum<?>) type).name())) return;
                        Context c = app != null ? app : p.thisObject instanceof View ? ((View) p.thisObject).getContext() : null;
                        if (!on(c, "usbfiles")) return;
                        Object l = Points.get(cl, "usbmusic.AlertPopupView.dismissListener", p.thisObject);
                        // the popup's own close step, without the popup (what its 3 s timer would do)
                        if (l != null) {
                            Method d = l.getClass().getMethod("onDismiss");
                            d.setAccessible(true);
                            d.invoke(l);
                        }
                        p.setResult(null);
                        log("USB: \"No supported files\" popup left out (ccNC Home shows its own)");
                    } catch (Throwable t) { /* the stock popup shows */ }
                }
            };
            log("USB popup hook " + (mod.hook(cl, "usbmusic.AlertPopupView.show", h) != null ? "in" : "not in"));
        }
    }

    // ---- the start-up profile chooser (SystemUI) ----

    /**
     * ccNC's chooser drawn inside the stock start-up screen (ConsentScreen) window: after its init() (main thread, before
     * the window's first frame), ccNC Home's code (StartupChooser.host, loaded from Home's verified APK) adds the chooser
     * as the last child of the screen's root view, covering its content. Only the hardware drawing flag may be added to the stock window. Continue = ConsentScreen.confirm() through Points.call, only when ConsentScreen.canClose() says yes (Logic.
     * ConsentOps). No HIDE_CONSENT_SCREEN, no CLOSE_CONSENTSCREEN_FORCE, no gear or ACC reading. Any point missing, ccNC
     * Home missing or not ours, or the chooser failing: the stock screen, as it is.
     * Given up (canClose() said no for 12 s: the car switched off, the stock code builds the next screen then with the display
     * dark, or a start in reverse): the screen is asked once a second, and when it can close the chooser comes back over it
     * (Logic.reviveChooser), so the car switched on again shows ccNC's chooser, not the stock picker.
     * One strike: a marker (this boot's id and SystemUI's pid) is written when the chooser opens and removed when it
     * leaves or the screen continues; if SystemUI restarted within the same boot with it still there (SystemUI died with
     * the chooser up), the next start-up screen is the stock one, once. A power-off with the chooser up is no strike.
     */
    static final class Consent {
        static final String INIT = "systemui.ConsentScreen.init", CONFIRM = "systemui.ConsentScreen.confirm",
                CAN_CLOSE = "systemui.ConsentScreen.canClose", ROOT = "systemui.ConsentScreen.container";
        static final ThreadLocal<Object> initializing = new ThreadLocal<Object>();
        static volatile Logic.ConsentOps ops;
        static volatile Object screen;
        static volatile ViewGroup root;
        static volatile File marker;
        static String screenClass;
        /** the chooser brought back over the current screen (Logic.reviveChooser) */
        static int revived;
        /** how often a screen the chooser gave up on is asked whether it can close now */
        static final long REVIVE_POLL_MS = 1000;

        static void install(final ClassLoader cl) {
            if (!Points.has(CAN_CLOSE) || !Points.has(CONFIRM) || !Points.has(ROOT)) { log("start-up chooser: a point is missing; stock screen"); return; }
            screenClass = Points.cls(cl, "systemui.ConsentScreen").getName();
            MethodHook confirmSeen = new MethodHook() {
                @Override protected void afterHookedMethod(Param p) {
                    Logic.ConsentOps o = ops;
                    if (o != null && p.thisObject == screen) o.confirmSeen = true;
                    File f = marker;
                    if (f != null) f.delete();
                }
            };
            if (mod.hook(cl, CONFIRM, confirmSeen) == null) { log("start-up chooser: confirm() not hooked; stock screen"); return; }
            MethodHook init = new MethodHook() {
                // A new start-up screen: nothing of the last one's chooser may act on it (the loading popup hook above all).
                @Override protected void beforeHookedMethod(Param p) { ops = null; screen = null; root = null; initializing.set(p.thisObject); }
                @Override protected void afterHookedMethod(Param p) { initializing.remove(); revived = 0; open(cl, p.thisObject); }
            };
            if (mod.hook(cl, INIT, init) == null) { log("start-up chooser: init() not hooked; stock screen"); return; }
            // The stock loading popup a profile switch shows over the screen (optional point; labelled guess).
            MethodHook popup = new MethodHook() {
                @Override protected void beforeHookedMethod(Param p) {
                    try {
                        if (!(p.args[1] instanceof WindowManager.LayoutParams)) return;
                        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) p.args[1];
                        if (lp.type == Logic.CONSENT_TYPE && initializing.get() != null) {
                            requestHardware(cl, initializing.get(), p.args[0], lp);
                            return;
                        }
                        Logic.ConsentOps o = ops;
                        if (o == null) return;
                        long since = o.continuedAt < 0 ? -1 : android.os.SystemClock.elapsedRealtime() - o.continuedAt;
                        // the cheap conditions first: the view walk and the stack only within the window after a continue
                        if (!o.continued || since < 0 || since >= Logic.POPUP_MS || lp.type != Logic.CONSENT_TYPE) return;
                        if (!Logic.hideLoadingPopup(o.continued, since, lp.type, isScreenRoot(p.args[0]), isLoadingDialog(p.args[0]), fromScreen())) return;
                        lp.alpha = 0f;
                        lp.dimAmount = 0f;
                        lp.flags = (lp.flags & ~WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                        log("start-up chooser: the stock loading popup is under ccNC's chooser (not drawn)");
                    } catch (Throwable t) { /* drawn as stock */ }
                }
            };
            boolean pop = mod.hook(null, "framework.WindowManagerImpl.addView", popup) != null;
            log("start-up chooser hook in" + (pop ? "" : " (the stock loading popup will show on a profile switch)"));
        }

        // Only during init, before ViewRootImpl selects its renderer. Leave the observe-only factory alone.
        static void requestHardware(ClassLoader cl, Object owner, Object view, WindowManager.LayoutParams lp) {
            if (!(view instanceof ViewGroup) || !Logic.chooserWindow(Points.get(cl, ROOT, owner),
                    view, lp.type, lp.getTitle(), lp.flags)) return;
            initializing.remove();
            Context sys = ((ViewGroup) view).getContext();
            if (!on(sys, "consent") || !ours(sys, HOME)) return;
            // Preserve the stock recovery start after a SystemUI crash, including a crash during addView.
            File m = new File(sys.getFilesDir(), "ccnc-chooser.open");
            String boot = bootId();
            if (boot.length() == 0 || "?".equals(boot)) return;
            String me = boot + " " + android.os.Process.myPid();
            if (m.exists() && Logic.crashedWithChooser(read(m), me)) return;
            write(m, me);
            if (!me.equals(read(m))) return;
            marker = m;
            lp.flags |= WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
            log("start-up chooser: hardware acceleration requested");
        }

        /** A start-up screen's own root view (the container the chooser was put in, or any ConsentScreen root). */
        static boolean isScreenRoot(Object v) {
            if (v == null) return true;
            if (v == root) return true;
            Object s = screen;
            try { if (s != null && Points.get(s.getClass().getClassLoader(), ROOT, s) == v) return true; } catch (Throwable t) { return true; }
            return false;
        }

        /**
         * The stock loading dialog's window: a dialog's decor holding SystemUI's id/loading_icon, which only the
         * individual_loading_popup layout has (260902: E adds it in dE(); its language dialog and driving notice don't).
         */
        static boolean isLoadingDialog(Object v) {
            if (!(v instanceof View)) return false;
            View d = (View) v;
            if (!d.getClass().getName().endsWith("PhoneWindow$DecorView")) return false;
            int id = d.getResources().getIdentifier("loading_icon", "id", "com.android.systemui");
            return id != 0 && d.findViewById(id) != null;
        }

        static String bootId() {
            String b = read(new File("/proc/sys/kernel/random/boot_id"));
            return b == null ? "?" : b.trim();
        }

        static String read(File f) {
            try {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
                try { return r.readLine(); } finally { r.close(); }
            } catch (Throwable t) { return null; }
        }

        static void write(File f, String s) {
            try {
                java.io.FileWriter w = new java.io.FileWriter(f);
                try { w.write(s); } finally { w.close(); }
            } catch (Throwable ignored) { }
        }

        /**
         * The stock screen's own fields at the hand-over (log only, read once): canClose()'s inputs (ACC status, valet,
         * power, call, profile known, language dialog) are among them, so the car's log shows which one held it.
         */
        static String state(Object s) {
            StringBuilder b = new StringBuilder();
            try {
                for (java.lang.reflect.Field f : s.getClass().getDeclaredFields()) {
                    Class<?> t = f.getType();
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || !(t == boolean.class || t == int.class)) continue;
                    f.setAccessible(true);
                    b.append(f.getName()).append('=').append(f.get(s)).append(' ');
                }
            } catch (Throwable t) { b.append("(").append(t).append(")"); }
            return b.toString().trim();
        }

        static boolean fromScreen() {
            for (StackTraceElement e : new Throwable().getStackTrace()) if (screenClass.equals(e.getClassName())) return true;
            return false;
        }

        /**
         * After a give-up, the screen is asked once a second (its own canClose(): no reading of the car here) until the
         * chooser is back, the screen has gone, or a new screen came; main thread.
         */
        static void watch(final ClassLoader cl, final Logic.ConsentOps o, final Handler h) {
            h.postDelayed(new Runnable() {
                @Override public void run() {
                    if (ops != o) return;   // brought back (a new ConsentOps), or a new screen: this watch ends
                    if (revive(cl)) return;
                    Object s = screen;
                    try {
                        ViewGroup r = root;
                        if (s == null || r == null || Points.get(cl, ROOT, s) != r || r.getVisibility() == View.GONE || r.getWindowToken() == null
                                || o.failed || o.continued || o.confirmSeen
                                || revived >= Logic.MAX_REVIVES) return;
                    } catch (Throwable t) { return; }
                    h.postDelayed(this, REVIVE_POLL_MS);
                }
            }, REVIVE_POLL_MS);
        }

        /** The chooser back over the current screen, when Logic.reviveChooser says so (true: it is). Main thread. */
        static boolean revive(ClassLoader cl) {
            try {
                Logic.ConsentOps o = ops;
                Object s = screen;
                if (o == null || s == null) return false;
                boolean up, can = false;
                ViewGroup pv = (ViewGroup) Points.get(cl, ROOT, s);
                up = pv != null && pv == root && pv.getVisibility() != View.GONE && pv.getWindowToken() != null;   // still in its window
                if (up && o.gaveUp) can = Boolean.TRUE.equals(Points.call(cl, CAN_CLOSE, s));
                if (!Logic.reviveChooser(o.gaveUp, o.failed, o.continued, o.confirmSeen, up, can, revived)) return false;
                revived++;
                log("start-up chooser: back over the stock screen (it can close now; " + revived + " of " + Logic.MAX_REVIVES + ")");
                open(cl, s);
                return ops != o;
            } catch (Throwable t) {
                if (mod != null) mod.error("start-up chooser: not brought back; stock screen", t);
                return false;
            }
        }

        static void open(ClassLoader cl, final Object s) {
            try {
                final ViewGroup pv = (ViewGroup) Points.get(cl, ROOT, s);
                if (pv == null) return;
                Context sys = pv.getContext();
                if (!on(sys, "consent")) return;
                File m = new File(sys.getFilesDir(), "ccnc-chooser.open");
                String me = bootId() + " " + android.os.Process.myPid();
                String was = read(m);
                if (Logic.crashedWithChooser(was, me)) {
                    m.delete();
                    log("start-up chooser: SystemUI stopped with it open earlier in this boot; the stock screen this once");
                    return;
                }
                if (!ours(sys, HOME)) { log("start-up chooser: ccNC Home not installed or not ours; stock screen"); return; }
                Context home = sys.createPackageContext(HOME, Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
                Method host = home.getClassLoader().loadClass("dev.ccnc.common.StartupChooser")
                        .getMethod("host", Context.class, Context.class, ViewGroup.class, Handler.Callback.class);
                final ClassLoader scl = cl;
                final java.lang.reflect.Field rootField = Points.field(cl, ROOT);   // read on every frame: looked up once
                final Logic.ConsentOps o = new Logic.ConsentOps(new Logic.Screen() {
                    @Override public boolean up() {
                        try { return rootField.get(s) == pv && pv.getVisibility() != View.GONE; } catch (IllegalAccessException e) { return false; }
                    }
                    @Override public boolean canClose() { return Boolean.TRUE.equals(Points.call(scl, CAN_CLOSE, s)); }
                    @Override public void confirm() { Points.call(scl, CONFIRM, s); }
                });
                Handler.Callback cb = new Handler.Callback() {
                    @Override public boolean handleMessage(Message msg) {
                        boolean wasGivenUp = o.gaveUp;
                        boolean r = o.handle(msg.what, android.os.SystemClock.elapsedRealtime());
                        if (msg.what == Logic.ConsentOps.LEFT) m.delete();   // left normally: no strike
                        if (o.gaveUp && !wasGivenUp) {
                            log("start-up chooser: canClose() said no for " + Logic.ConsentOps.GIVE_UP_MS / 1000
                                    + " s; the stock screen (with its Done button) is shown, profile already selected; back once it can close. Screen state: " + state(s));
                            watch(scl, o, new Handler(android.os.Looper.getMainLooper()));
                        }
                        if (msg.what == Logic.ConsentOps.CONTINUE) log("start-up chooser: continue -> " + (r ? "confirm()" : "not ready (canClose false)")
                                + (o.lastError != null ? " error " + o.lastError : ""));
                        return r;
                    }
                };
                if (!me.equals(was)) write(m, me);
                ops = o; screen = s; root = pv; marker = m;
                Object v = host.invoke(null, sys, home, pv, cb);
                if (v == null) {
                    ops = null; m.delete();
                    log("start-up chooser didn't open; stock screen");
                    return;
                }
                log("start-up chooser open inside the stock screen");
            } catch (Throwable t) {
                ops = null;
                File f = marker;
                if (f != null) f.delete();
                if (mod != null) mod.error("start-up chooser: stock screen", t);
            }
        }
    }
}
