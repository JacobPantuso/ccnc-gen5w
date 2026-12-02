package dev.ccnc.settings.sections;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;

import dev.ccnc.common.SystemChanges;
import dev.ccnc.settings.api.Ask;
import dev.ccnc.settings.api.Demo;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Host;
import dev.ccnc.settings.api.Page;

/**
 * General > ccNC System Changes: one switch per change ccNC makes to the car's own software (SystemChanges.STEPS),
 * all on by default. A LivePatch step's switch only marks it (/data/ccnc/lp-off); "Apply Changes" then has NEMESIS
 * rebuild ccNC's patched files (a few minutes, nemesis livepatch repair) and offers the restart that puts them in use.
 * The map skin's switch takes effect at the next restart, the NAV / MEDIA keys' at once. Writes go through NEMESIS
 * root, off the main thread; the page redraws when each one finishes.
 */
final class SystemChangesPage {
    private SystemChangesPage() {}

    static final String TAG = "ccncChanges";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    /** Switches being written (shown as asked until the write finishes). */
    private static final Map<String, Boolean> writing = new HashMap<String, Boolean>();
    private static volatile boolean applying;
    private static volatile String problem;

    static void build(final Page p) {
        final Context x = p.context();
        final Host host = p.host();
        if (Demo.on()) {
            p.note("System changes can only be turned off on the car.");
            return;
        }
        p.note("Each change ccNC makes to the car's own software can be turned off here, and back on. Changes to the "
                + "car's files are rebuilt by NEMESIS when you apply them (a few minutes) and take effect after a restart.");
        if (problem != null) p.note("Didn't work: " + problem);

        final String mounts = SystemChanges.mounts();
        String group = null;
        for (final SystemChanges.Step s : SystemChanges.STEPS) {
            String g = groupOf(s.id);
            if (!g.equals(group)) { p.heading(g); group = g; }
            String sub;
            synchronized (writing) { sub = writing.containsKey(s.id) ? "Saving…" : SystemChanges.status(x, s, mounts); }
            p.toggle(s.title, sub + "\n" + s.what, new Fn.Bool() {
                @Override public boolean get() {
                    synchronized (writing) { Boolean w = writing.get(s.id); if (w != null) return w; }
                    return SystemChanges.wanted(x, s);
                }
            }, new Fn.SetBool() {
                @Override public void set(final boolean on) {
                    if (applying) return;
                    synchronized (writing) { if (writing.containsKey(s.id)) return; writing.put(s.id, on); }
                    host.refresh();
                    new Thread(new Runnable() { @Override public void run() {
                        String r = SystemChanges.set(s, on);
                        if (r != null) Log.w(TAG, s.id + " -> " + on + ": " + r);
                        problem = r == null ? null : firstLine(r);
                        synchronized (writing) { writing.remove(s.id); }
                        UI.post(new Runnable() { @Override public void run() { host.refresh(); } });
                    } }, "ccncChange").start();
                }
            }).enabled(!applying);
        }

        p.heading("Apply");
        if (applying) {
            p.note("NEMESIS is rebuilding ccNC's files with your changes. This takes a few minutes; keep the car on. "
                    + "You'll be asked to restart when it's done.");
        } else if (SystemChanges.anyNeedsApply(x)) {
            p.button("Apply Changes", new Fn.Act() { @Override public void run(Host h) { confirmApply(h); } });
        } else if (SystemChanges.restartPending()) {
            p.button("Restart Now to Finish", new Fn.Act() { @Override public void run(Host h) { confirmRestart(h); } });
        } else {
            p.note("Everything is as you set it.");
        }
    }

    private static void confirmApply(final Host h) {
        Activity a = h.activity();
        Ask.confirm(a, "Apply Changes?", "NEMESIS rebuilds ccNC's changes to the car's files (a few minutes), then the head "
                + "unit needs a restart. Keep the car on while it works.", "Apply", new Runnable() {
            @Override public void run() {
                if (applying) return;
                applying = true;
                problem = null;
                h.refresh();
                final Context x = h.activity().getApplicationContext();
                new Thread(new Runnable() { @Override public void run() {
                    String r = SystemChanges.apply(x);
                    if (r != null) Log.w(TAG, "apply: " + r);
                    problem = r == null ? null : firstLine(r);
                    applying = false;
                    final boolean ok = r == null;
                    UI.post(new Runnable() { @Override public void run() {
                        h.refresh();
                        if (ok) confirmRestart(h);
                    } });
                } }, "ccncApply").start();
            }
        });
    }

    private static void confirmRestart(Host h) {
        Ask.confirm(h.activity(), "Restart Now?", "Your changes take effect after the head unit restarts.", "Restart", new Runnable() {
            @Override public void run() {
                new Thread(new Runnable() { @Override public void run() {
                    String r = SystemChanges.restart();
                    Log.w(TAG, "restart didn't happen: " + r);
                } }, "ccncRestart").start();
            }
        });
    }

    private static String groupOf(String id) {
        if (id.equals("climate") || id.equals("hardkeys")) return "Buttons";
        if (id.equals("volume") || id.equals("sideosd")) return "Volume and Popups";
        if (id.equals("consent") || id.equals("welcome")) return "Start-Up";
        return "Navigation";
    }

    private static String firstLine(String s) {
        String[] l = s.trim().split("\n");
        for (int i = l.length - 1; i >= 0; i--) if (l[i].trim().length() > 0 && !l[i].startsWith("Ran through")) return l[i].trim();
        return s.trim();
    }
}
