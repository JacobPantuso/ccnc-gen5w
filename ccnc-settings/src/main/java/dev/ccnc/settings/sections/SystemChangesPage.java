package dev.ccnc.settings.sections;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;

import dev.ccnc.common.Popup;
import dev.ccnc.common.SystemChanges;
import dev.ccnc.settings.api.Demo;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Host;
import dev.ccnc.settings.api.Page;

/**
 * General > ccNC System Changes: one switch per change ccNC makes to the car's own software (SystemChanges.STEPS),
 * all on by default (ccNC Camera starts off on a new install since 2.1.1.3). Switches that need a restart only mark the change; leaving the page ({@link #left}, called by
 * MainActivity) then asks to apply it: NEMESIS rebuilds ccNC's patched files where needed (a few minutes, nemesis
 * livepatch repair) and the restart puts them in use. "Later" keeps the marks, and leaving the page asks again.
 * Writes go through NEMESIS root, off the main thread; the page redraws when each one finishes.
 */
public final class SystemChangesPage {
    private SystemChangesPage() {}

    /** The tab's title in General. */
    public static final String TAB = "ccNC System Changes";
    static final String TAG = "ccncChanges";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    /** Switches being written (shown as asked until the write finishes). */
    private static final Map<String, Boolean> writing = new HashMap<String, Boolean>();
    private static volatile boolean applying;
    private static volatile String problem;
    /** The page is the one open (main thread). */
    private static boolean open;

    static void build(final Page p) {
        final Context x = p.context();
        final Host host = p.host();
        if (Demo.on()) {
            p.note("System changes can only be turned off on the car.");
            return;
        }
        open = true;
        if (applying) p.note("Applying your changes. This takes a few minutes; keep the car on.");
        if (problem != null) p.note("Didn't work: " + problem);

        final String mounts = SystemChanges.mounts();
        // Camera: one or the other. With ccNC Camera on, the stock camera app's restyle only shows if ccNC Camera
        // isn't up in time (stock's backup), so its switch is hidden (its state kept); the car colour stays, as ccNC
        // Camera uses it too.
        final boolean ccncCamera = cameraOn(x);
        String group = null;
        for (final SystemChanges.Step s : SystemChanges.STEPS) {
            if (!SystemChanges.available(s) || !SystemChanges.offered(x, s)) continue;
            if (ccncCamera && s.id.equals("rearcam")) continue;
            String g = groupOf(s.id);
            if (!g.equals(group)) { p.heading(g); group = g; }
            String sub;
            synchronized (writing) { sub = writing.containsKey(s.id) ? "Saving…" : SystemChanges.caption(x, s, mounts); }
            p.toggle(s.title, sub, new Fn.Bool() {
                @Override public boolean get() {
                    synchronized (writing) { Boolean w = writing.get(s.id); if (w != null) return w; }
                    return SystemChanges.wanted(x, s);
                }
            }, new Fn.SetBool() {
                @Override public void set(final boolean on) {
                    if (applying || !SystemChanges.available(s)) return;
                    if (s.kind == SystemChanges.PACKAGE && !on) {   // uninstalls ccNC Voice: only after a yes
                        host.refresh();
                        ask(host.activity(), "Uninstall ccNC Voice?", "Install it again from the NEMESIS Store.",
                                "Cancel", "Uninstall",
                                new Runnable() { @Override public void run() { save(host, s, false); } });
                        return;
                    }
                    if (s.id.equals("camview") && on) {   // opt-in since 2.1.1.3: only after a yes
                        host.refresh();
                        ask(host.activity(), "Use ccNC Camera?",
                                "It replaces the stock camera screen and may not work on every car.",
                                "Cancel", "Turn On",
                                new Runnable() { @Override public void run() { save(host, s, true); } });
                        return;
                    }
                    save(host, s, on);
                }
            }).enabled(!applying && (s.kind != SystemChanges.PACKAGE || SystemChanges.wanted(x, s)));   // can't install
            if (s.id.equals("rearcam") || ccncCamera && s.id.equals("camview")) paintRow(p, x, host, ccncCamera);
        }

    }

    private static void save(final Host host, final SystemChanges.Step s, final boolean on) {
        if (applying || !SystemChanges.available(s)) return;
        synchronized (writing) { if (writing.containsKey(s.id)) return; writing.put(s.id, on); }
        host.refresh();
        new Thread(new Runnable() { @Override public void run() {
            String r = SystemChanges.set(s, on);
            if (r != null) Log.w(TAG, s.id + " -> " + on + ": " + r);
            problem = r == null ? null : firstLine(r);
            synchronized (writing) { writing.remove(s.id); }
            UI.post(new Runnable() { @Override public void run() {
                host.refresh();
                if (!open) left(host);   // left while this was being saved
            } });
        } }, "ccncChange").start();
    }

    /**
     * ccNC Camera is listed and switched on (or being switched on), and its step didn't fail to fit this firmware: where
     * it can't apply, the stock camera app is what shows, so its restyle switch is offered.
     */
    private static boolean cameraOn(Context x) {
        SystemChanges.Step cv = SystemChanges.step("camview");
        if (cv == null || !SystemChanges.offered(x, cv)) return false;
        synchronized (writing) { Boolean w = writing.get(cv.id); if (w != null) return w; }
        String r = SystemChanges.record(cv.id);
        return SystemChanges.wanted(x, cv) && !r.equals("unsupported") && !r.equals("error");
    }

    /** Under the camera switch shown: the car colour in the camera screens' car pictures (built on Apply, like a switch). */
    private static void paintRow(Page p, final Context x, final Host host, boolean ccncCamera) {
        p.choice("Car Colour", SystemChanges.PAINT_LABELS, new Fn.Int() {
            @Override public int get() {
                synchronized (writing) { Boolean w = writing.get(PAINT); if (w != null) return paintSaving; }
                return SystemChanges.paintWanted();
            }
        }, new Fn.SetInt() {
            @Override public void set(final int i) {
                if (applying || i == SystemChanges.paintWanted()) return;
                synchronized (writing) { if (writing.containsKey(PAINT)) return; writing.put(PAINT, true); paintSaving = i; }
                host.refresh();
                new Thread(new Runnable() { @Override public void run() {
                    String r = SystemChanges.setPaint(i);
                    if (r != null) Log.w(TAG, "paint -> " + i + ": " + r);
                    problem = r == null ? null : firstLine(r);
                    synchronized (writing) { writing.remove(PAINT); }
                    UI.post(new Runnable() { @Override public void run() {
                        host.refresh();
                        if (!open) left(host);
                    } });
                } }, "ccncPaint").start();
            }
        }).enabled(!applying && (ccncCamera || SystemChanges.wanted(x, SystemChanges.step("rearcam"))));
    }

    /** {@link #writing} key of the car colour choice; the colour being saved. */
    private static final String PAINT = "rearcam.paint";
    private static volatile int paintSaving;

    /** The page was left: with changes waiting for a restart, offer it. Main thread. */
    public static void left(final Host h) {
        open = false;
        if (Demo.on() || applying) return;
        synchronized (writing) { if (!writing.isEmpty()) return; }   // asked when the last switch is saved
        final Activity a = h.activity();
        if (a.isFinishing() || !SystemChanges.pending(a)) return;
        if (!SystemChanges.anyNeedsApply(a)) { askRestart(h); return; }
        ask(a, "Restart Required", "You've made changes that require a restart. This takes a few minutes; keep the car on.", "Apply Changes", new Runnable() { @Override public void run() { apply(h); } });
    }

    /** Anything to ask about when the page is left (without asking). */
    public static boolean pending(Host h) {
        synchronized (writing) { if (!writing.isEmpty()) return true; }
        return !Demo.on() && !applying && SystemChanges.pending(h.activity());
    }

    private static void apply(final Host h) {
        if (applying) return;
        applying = true;
        problem = null;
        final Context x = h.activity().getApplicationContext();
        dev.ccnc.common.Notice.show(x, "Applying your changes. Keep the car on.");
        h.refresh();
        new Thread(new Runnable() { @Override public void run() {
            final String r = SystemChanges.apply(x);
            if (r != null) Log.w(TAG, "apply: " + r);
            problem = r == null ? null : firstLine(r);
            applying = false;
            UI.post(new Runnable() { @Override public void run() {
                h.refresh();
                if (r == null) askRestart(h);
                else dev.ccnc.common.Notice.warn(x, "The changes couldn't be applied: " + problem);
            } });
        } }, "ccncApply").start();
    }

    private static void askRestart(Host h) {
        ask(h.activity(), "Restart Required", "You've made changes that require a restart.", "Restart Now", new Runnable() {
            @Override public void run() {
                new Thread(new Runnable() { @Override public void run() {
                    String r = SystemChanges.restart();
                    Log.w(TAG, "restart didn't happen: " + r);
                } }, "ccncRestart").start();
            }
        });
    }

    private static void ask(Activity a, String title, String message, String action, final Runnable yes) {
        ask(a, title, message, "Later", action, yes);
    }

    private static void ask(Activity a, String title, String message, String no, String action, final Runnable yes) {
        try {
            new Popup(a, title, message).buttons(new String[]{no, action}, new Popup.Pick() {
                @Override public void onPick(int i) { if (i == 1) yes.run(); }
            }).show();
        } catch (Throwable t) { Log.w(TAG, "popup", t); /* activity gone */ }
    }

    private static String groupOf(String id) {
        if (id.equals("climate") || id.equals("hardkeys")) return "Buttons";
        if (id.equals("voice")) return "Voice";
        if (id.equals("callscreen")) return "Phone";
        if (id.equals("volume") || id.equals("sideosd")) return "Volume and Popups";
        if (id.equals("consent") || id.equals("welcome")) return "Start-Up";
        if (id.equals("rearcam") || id.equals("camview")) return "Camera";
        if (id.equals("valet")) return "Valet Mode";
        return "Navigation";
    }

    private static String firstLine(String s) {
        String[] l = s.trim().split("\n");
        for (int i = l.length - 1; i >= 0; i--) if (l[i].trim().length() > 0 && !l[i].startsWith("Ran through")) return l[i].trim();
        return s.trim();
    }
}
