package dev.ccnc.storage;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.ccnc.common.Notice;
import dev.ccnc.common.Popup;
import dev.ccnc.common.menu.Fn;
import dev.ccnc.common.menu.MenuActivity;
import dev.ccnc.common.menu.Page;

/**
 * ccNC Storage: how full the head unit is, what uses the space, and the few things that are safe to clear.
 *
 *   Overview    free / used of Internal Storage (/data), System and Cache, and a ring of /data in the guide area
 *   Breakdown   /data by what uses it, biggest first (needs root, see Scan)
 *   Apps        every app's size, biggest first; a ccNC or added app's cache can be cleared
 *   Clean Up    leftover installer files and the ccNC / added apps' caches (Clean says exactly what)
 *   USB         each USB stick's space, and its files (read-only; a file or folder can be deleted, see Usb)
 *
 * Every delete asks first. Debug builds: "am start -n dev.ccnc.storage/.MainActivity --ez demo true" shows made-up
 * numbers (the emulator has no root).
 */
public final class MainActivity extends MenuActivity {
    private static final String[] KINDS = {"Car App", "ccNC App", "Added App"};
    private static final long STALE = 5 * 60 * 1000L;
    private static final int MAX_APPS = 40;

    /** The last scan; kept across screens so coming back doesn't wait for a new one. */
    private static Scan last;
    /** A scan is running (static like last: a second screen instance must not start another). */
    private static boolean scanning;
    /** The screen in front, which a finished scan updates (the one that started it may be gone). */
    private static MainActivity current;
    /** A delete is running on this screen. */
    private boolean busy, demo;
    /** The left menu last shown (kept when the menus change) and the USB folder on screen. */
    private String shownMenu;
    private File shownFolder;
    private final List<String> menuTitles = new ArrayList<String>();
    /** What the current menus were built for: with the root menus (true) or Overview and USB only. */
    private boolean menusDetailed = true;

    @Override protected String title() { return "Storage"; }

    @Override protected void menus(Menus m) {
        menusDetailed = last == null || last.detailed;
        menuTitles.clear();
        add(m, "Overview", new Fn.Build() { @Override public void build(Page p) { overview(p); } });
        if (menusDetailed) {   // without root only the free / used numbers and USB
            add(m, "Breakdown", new Fn.Build() { @Override public void build(Page p) { breakdown(p); } });
            add(m, "Apps", new Fn.Build() { @Override public void build(Page p) { apps(p); } });
            add(m, "Clean Up", new Fn.Build() { @Override public void build(Page p) { cleanUp(p); } });
        }
        add(m, "USB", new Fn.Build() { @Override public void build(Page p) { usb(p); } });
    }

    private void add(Menus m, final String title, final Fn.Build b) {
        menuTitles.add(title);
        m.add(title, new Fn.Build() { @Override public void build(Page p) { shownMenu = title; b.build(p); } });
    }

    @Override protected void onCreate(Bundle b) {
        demo = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0 && getIntent().getBooleanExtra("demo", false);
        if (demo) last = Scan.demo();
        super.onCreate(b);
    }

    @Override protected void onResume() {
        current = this;
        super.onResume();
        if (!demo && (last == null || last.demo || System.currentTimeMillis() - last.when > STALE)) scan();
    }

    @Override protected void onPause() {
        if (current == this) current = null;
        super.onPause();
    }

    private void scan() {
        if (demo || scanning) return;
        scanning = true;
        refresh();
        new Thread(new Runnable() { @Override public void run() {
            final Scan s = Scan.run(getApplicationContext());
            runOnUiThread(new Runnable() { @Override public void run() {
                last = s;
                scanning = false;
                MainActivity a = current;   // the screen in front now, maybe not the one that started the scan
                if (a != null && !a.isFinishing()) a.scanned();
            } });
        } }, "ccnc-storage-scan").start();
    }

    /** Shows a finished scan; when the menus change, stays on the same menu if it's still there. */
    private void scanned() {
        if (menusDetailed == last.detailed) { refresh(); return; }
        String keep = shownMenu;
        rebuildMenus();
        int i = keep == null ? -1 : menuTitles.indexOf(keep);
        if (i > 0) select(i);
    }

    /** True (and a line saying so) while there's nothing to show yet. */
    private boolean waiting(Page p) {
        if (last != null) return false;
        p.note("Checking storage…");
        return true;
    }

    /** True when there's no breakdown to show (still checking; without root these menus are hidden). */
    private boolean noDetail(Page p) {
        if (waiting(p)) return true;
        return !last.detailed;
    }

    // ---- pages ----

    private void overview(Page p) {
        if (waiting(p)) return;
        Scan.Area data = last.data();
        if (data != null) p.guide(Bars.ring(this, data));
        for (Scan.Area a : last.areas) {
            String sub = dev.ccnc.common.Lang.f("{} of {} Used", Scan.size(a.used()), Scan.size(a.total));
            p.custom(new Bars.Row(this, a.label, dev.ccnc.common.Lang.f("{} Free", Scan.size(a.free)), (float) a.used() / a.total, sub, Bars.low(a)),
                    Bars.Row.height(true));
        }
        if (data != null && Bars.low(data) && last.detailed) p.note("Almost full. Clean Up can free some space.");
        p.button(scanning ? "Checking…" : "Check Again", new Fn.Act() {
            @Override public void run(MenuActivity m) { if (!scanning && !busy) { last = null; scan(); } }
        }).enabled(!scanning && !busy && !demo);
    }

    private void breakdown(Page p) {
        if (noDetail(p)) return;
        Scan.Area data = last.data();
        long whole = data != null && data.used() > 0 ? data.used() : 1;
        for (Scan.Part part : last.parts) {
            p.custom(new Bars.Row(this, part.label, Scan.size(part.size), (float) part.size / whole, null, false),
                    Bars.Row.height(false));
        }
    }

    private void apps(Page p) {
        if (noDetail(p)) return;
        int n = 0;
        for (final Scan.App a : last.apps) {
            if (n++ >= MAX_APPS) break;
            StringBuilder v = new StringBuilder(Scan.size(a.total())).append(" · ").append(KINDS[a.kind]);
            if (a.cleanable()) v.append(" · Cache ").append(Scan.size(a.cache));
            final String value = v.toString();
            p.value(a.label, new Fn.Str() { @Override public String get() { return value; } },
                    a.cleanable() ? new Fn.Act() { @Override public void run(MenuActivity m) { confirmCache(a); } } : null);
        }
    }

    private void cleanUp(Page p) {
        if (noDetail(p)) return;
        final long files = last.leftoverBytes(), caches = last.cleanableCache();
        p.value("Leftover Install Files", str(files == 0 ? "None" : Scan.size(files)), files == 0 ? null : new Fn.Act() {
            @Override public void run(MenuActivity m) {
                List<String> paths = new ArrayList<String>();
                for (Scan.Leftover l : last.leftovers) paths.add(l.path);
                confirm("Delete Leftover Install Files?", files, paths);
            }
        });
        p.value("App Caches", str(caches == 0 ? "None" : Scan.size(caches)), caches == 0 ? null : new Fn.Act() {
            @Override public void run(MenuActivity m) {
                List<String> paths = new ArrayList<String>();
                for (Scan.App a : last.apps) if (a.cleanable()) paths.add(Clean.cacheDir(a.pkg));
                confirm("Clear App Caches?", caches, paths);
            }
        });
    }

    // ---- USB sticks ----

    private static final int MAX_FILES = 300;

    private void usb(Page p) {
        List<Usb.Stick> sticks = Usb.sticks();
        Usb.forget();   // read the folders again from here down
        if (sticks.isEmpty()) { p.note("Insert a USB stick."); return; }
        for (final Usb.Stick k : sticks) {
            if (k.total > 0) {
                p.custom(new Bars.Row(this, k.label, dev.ccnc.common.Lang.f("{} Free", Scan.size(k.free)), (float) (k.total - k.free) / k.total,
                        dev.ccnc.common.Lang.f("{} of {} Used", Scan.size(k.total - k.free), Scan.size(k.total)), false), Bars.Row.height(true));
            }
            p.drill(sticks.size() > 1 ? dev.ccnc.common.Lang.f("Browse {}", k.label) : "Browse Files", null, folder(new File(k.path)));
        }
    }

    /** One folder of a stick: folders (drill in), then files (tap to delete). */
    private Fn.Build folder(final File dir) {
        return new Fn.Build() { @Override public void build(Page p) {
            shownFolder = dir;
            Usb.Entry[] files = Usb.list(dir, MAX_FILES);
            if (files == null) { p.note(dir.exists() ? "This folder can't be opened." : "The USB stick was removed."); return; }
            if (files.length == 0) p.note("Empty folder.");
            for (final Usb.Entry e : files) {
                if (e.folder) {
                    p.drill(dev.ccnc.common.Lang.asIs(e.file.getName()), null, folder(e.file));
                } else {
                    p.value(dev.ccnc.common.Lang.asIs(e.file.getName()), str(e.value), new Fn.Act() { @Override public void run(MenuActivity m) { confirmUsb(e.file); } });
                }
            }
            if (Usb.more(dir)) p.note(dev.ccnc.common.Lang.f("Showing the first {}.", MAX_FILES));
            if (Usb.stickOf(dir) != null) {   // a folder inside the stick, never the stick itself
                p.button("Delete This Folder", new Fn.Act() { @Override public void run(MenuActivity m) { confirmUsb(dir); } });
            }
        } };
    }

    private void confirmUsb(final File f) {
        if (busy || Usb.stickOf(f) == null) return;
        final boolean folder = f.isDirectory();
        new Popup(this, folder ? "Delete Folder?" : "Delete File?", folder
                ? dev.ccnc.common.Lang.f("\"{}\" and everything in it can't be brought back.", dev.ccnc.common.Lang.asIs(f.getName()))
                : dev.ccnc.common.Lang.f("\"{}\" can't be brought back.", dev.ccnc.common.Lang.asIs(f.getName())))
                .options(new String[]{"Delete", "Cancel"}, -1, new Popup.Pick() {
                    @Override public void onPick(int i) { if (i == 0) deleteUsb(f, folder); }
                }).show();
    }

    private void deleteUsb(final File f, final boolean folder) {
        if (busy) return;
        busy = true;
        new Thread(new Runnable() { @Override public void run() {
            final boolean ok = Usb.delete(getApplicationContext(), f);
            runOnUiThread(new Runnable() { @Override public void run() {
                busy = false;
                if (!ok) Notice.warn(MainActivity.this, dev.ccnc.common.Lang.f("Couldn't delete {}.", dev.ccnc.common.Lang.asIs(f.getName())));
                else Notice.show(MainActivity.this, dev.ccnc.common.Lang.f("Deleted {}.", dev.ccnc.common.Lang.asIs(f.getName())));
                Usb.forget();
                // Leave the deleted folder's page, only if it's still the one on screen.
                if (ok && folder && f.equals(shownFolder)) back(); else refresh();
            } });
        } }, "ccnc-storage-usb").start();
    }

    // ---- deleting ----

    private void confirmCache(Scan.App a) {
        List<String> paths = new ArrayList<String>();
        paths.add(Clean.cacheDir(a.pkg));
        confirm(dev.ccnc.common.Lang.f("Clear {} Cache?", a.label), a.cache, paths);
    }

    private void confirm(String title, final long bytes, final List<String> paths) {
        if (busy || scanning) return;
        new Popup(this, title, dev.ccnc.common.Lang.f("Frees about {}.", Scan.size(bytes)))
                .options(new String[]{"Delete", "Cancel"}, -1, new Popup.Pick() {
                    @Override public void onPick(int i) { if (i == 0) delete(bytes, paths); }
                }).show();
    }

    private void delete(final long bytes, final List<String> paths) {
        if (busy || scanning) return;
        if (demo) { Notice.show(this, dev.ccnc.common.Lang.f("Freed {}.", Scan.size(bytes))); return; }
        busy = true;
        refresh();
        new Thread(new Runnable() { @Override public void run() {
            final boolean ok = Clean.run(getApplicationContext(), paths);
            runOnUiThread(new Runnable() { @Override public void run() {
                busy = false;
                if (ok) Notice.show(MainActivity.this, dev.ccnc.common.Lang.f("Freed about {}.", Scan.size(bytes)));
                else Notice.warn(MainActivity.this, "Couldn't delete the files.");
                scan();
            } });
        } }, "ccnc-storage-clean").start();
    }

    private static Fn.Str str(final String s) { return new Fn.Str() { @Override public String get() { return s; } }; }
}
