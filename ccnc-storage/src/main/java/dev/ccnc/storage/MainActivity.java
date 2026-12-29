package dev.ccnc.storage;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Handler;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import dev.ccnc.common.Notice;
import dev.ccnc.common.Popup;
import dev.ccnc.common.menu.Fn;
import dev.ccnc.common.menu.Look;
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
    /** The left menu last shown (kept when the menus change). */
    private String shownMenu;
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
        m.add(title, new Fn.Build() { @Override public void build(Page p) {
            shownMenu = title;
            if (!title.equals("USB")) leaveUsb();
            b.build(p);
        } });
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
            String sub = Scan.size(a.used()) + " of " + Scan.size(a.total) + " Used";
            p.custom(new Bars.Row(this, a.label, Scan.size(a.free) + " Free", (float) a.used() / a.total, sub, Bars.low(a)),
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

    /** Rows built at once: a few screens. The rest follow in steps, so a long folder doesn't hold up the screen. */
    private static final int STEP = 20;
    private static final long STEP_MS = 30, READING_MS = 300;

    /**
     * Reads the sticks. More than one thread, so a read stuck on a bad stick doesn't hold up the next one; few, so
     * stuck ones can't pile up.
     */
    private static final ThreadPoolExecutor READS = new ThreadPoolExecutor(3, 3, 10, TimeUnit.SECONDS,
            new LinkedBlockingQueue<Runnable>(), new ThreadFactory() {
                @Override public Thread newThread(Runnable r) { return new Thread(r, "ccnc-storage-usb-read"); }
            });
    static { READS.allowCoreThreadTimeOut(true); }

    private final Handler main = new Handler();
    /** The USB page on screen: a folder or Usb.STICKS (null on the other menus), and its rows (null: not read yet). */
    private File shownFolder;
    private Usb.Listing shown;
    private Page usbPage;
    /** Folders already read, so Back shows them at once. Forgotten after a delete and on the USB menu's first page. */
    private final Map<File, Usb.Listing> seen = new HashMap<File, Usb.Listing>();
    /** The read running for the page on screen (null: none); emptied when its answer is no longer wanted. */
    private AtomicReference<MainActivity> asker;
    /** That read takes long enough to say so; its answer is being shown now (so don't read again). */
    private boolean slow, answered;

    private void usb(Page p) { usbPage(p, Usb.STICKS); }

    /** One folder of a stick: folders (drill in), then files (tap to delete). */
    private Fn.Build folder(final File dir) {
        return new Fn.Build() { @Override public void build(Page p) { usbPage(p, dir); } };
    }

    /** Shows what is known of a USB page now, and has the worker read it, or check that the folder is still there. */
    private void usbPage(final Page p, File dir) {
        int rows = STEP;
        if (dir.equals(shownFolder)) {
            rows += scrollY() / Look.ROW_H;   // a refresh: enough rows to stay where the list is scrolled
        } else {
            leaveUsb();
            if (dir.equals(Usb.STICKS)) seen.clear();   // read the folders again from here down
            shownFolder = dir;
            shown = seen.get(dir);
        }
        usbPage = p;
        if (asker == null && !answered) {
            slow = false;
            asker = new AtomicReference<MainActivity>(this);
            read(dir, seen.get(dir), asker);
        }
        if (shown != null) {
            if (shown.sticks != null) sticks(p, shown.sticks); else files(p, dir, shown, 0, rows);
        } else if (slow) {
            p.note("Reading…");
        } else {
            main.postDelayed(new Runnable() { @Override public void run() {   // not at once: it would only flash by
                if (usbPage != p || shown != null) return;
                slow = true;
                p.note("Reading…");
            } }, READING_MS);
        }
    }

    /** Static: a read stuck on a bad stick must not keep a closed screen. */
    private static void read(final File dir, final Usb.Listing had, final AtomicReference<MainActivity> asker) {
        READS.getQueue().clear();   // only the newest is wanted
        READS.execute(new Runnable() { @Override public void run() {
            final Usb.Listing l = Usb.read(dir, MAX_FILES, had, asker);
            MainActivity a = asker.get();
            if (l == null || a == null) return;
            a.main.post(new Runnable() { @Override public void run() {
                MainActivity a = asker.get();
                if (a != null) a.answer(dir, l);
            } });
        } });
    }

    private void answer(File dir, Usb.Listing l) {
        asker = null;
        if (l == shown) return;   // still there, already on screen
        shown = l;
        if (l.files != null) seen.put(dir, l); else seen.remove(dir);
        answered = true;
        try { refresh(); } finally { answered = false; }
    }

    /** The answer to the running read is no longer wanted. */
    private void dropRead() {
        if (asker != null) asker.set(null);
        asker = null;
    }

    /** Another page takes the screen. */
    private void leaveUsb() {
        dropRead();
        shownFolder = null;
        shown = null;
        usbPage = null;
    }

    @Override protected void onDestroy() {
        leaveUsb();
        super.onDestroy();
    }

    private void sticks(Page p, List<Usb.Stick> sticks) {
        if (sticks.isEmpty()) { p.note("Insert a USB stick."); return; }
        for (final Usb.Stick k : sticks) {
            if (k.total > 0) {
                p.custom(new Bars.Row(this, k.label, Scan.size(k.free) + " Free", (float) (k.total - k.free) / k.total,
                        Scan.size(k.total - k.free) + " of " + Scan.size(k.total) + " Used", false), Bars.Row.height(true));
            }
            p.drill(sticks.size() > 1 ? "Browse " + k.label : "Browse Files", null, folder(new File(k.path)));
        }
    }

    /** The folder's rows from..to, then the next ones a moment later while this page is on screen. */
    private void files(final Page p, final File dir, final Usb.Listing l, int from, int to) {
        if (l.files == null) { p.note(l.exists ? "This folder can't be opened." : "The USB stick was removed."); return; }
        if (l.files.length == 0) p.note("Empty folder.");
        final int end = Math.min(to, l.files.length);
        for (int i = from; i < end; i++) {
            final Usb.Entry e = l.files[i];
            if (e.folder) {
                p.drill(e.file.getName(), null, folder(e.file));
            } else {
                p.value(e.file.getName(), str(e.value), new Fn.Act() { @Override public void run(MenuActivity m) { confirmUsb(e.file, false); } });
            }
        }
        if (end < l.files.length) {
            main.postDelayed(new Runnable() { @Override public void run() {
                if (usbPage == p) files(p, dir, l, end, end + STEP);
            } }, STEP_MS);
            return;
        }
        if (l.more) p.note("Showing the first " + MAX_FILES + ".");
        if (l.inside) {   // a folder inside the stick, never the stick itself
            p.button("Delete This Folder", new Fn.Act() { @Override public void run(MenuActivity m) { confirmUsb(dir, true); } });
        }
    }

    /** Whether f may be deleted at all is checked by Usb.delete, off the screen's thread. */
    private void confirmUsb(final File f, final boolean folder) {
        if (busy) return;
        new Popup(this, folder ? "Delete Folder?" : "Delete File?", folder
                ? "\"" + f.getName() + "\" and everything in it can't be brought back."
                : "\"" + f.getName() + "\" can't be brought back.")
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
                if (!ok) Notice.warn(MainActivity.this, "Couldn't delete " + f.getName() + ".");
                else Notice.show(MainActivity.this, "Deleted " + f.getName() + ".");
                seen.clear();
                dropRead();   // it may have read the folder before the delete
                if (ok && shown != null) shown = shown.without(f);   // until the folder is read again
                // Leave the deleted folder's page, only if it's still the one on screen.
                if (ok && folder && f.equals(shownFolder)) back(); else refresh();
            } });
        } }, "ccnc-storage-usb").start();
    }

    // ---- deleting ----

    private void confirmCache(Scan.App a) {
        List<String> paths = new ArrayList<String>();
        paths.add(Clean.cacheDir(a.pkg));
        confirm("Clear " + a.label + " Cache?", a.cache, paths);
    }

    private void confirm(String title, final long bytes, final List<String> paths) {
        if (busy || scanning) return;
        new Popup(this, title, String.format(Locale.US, "Frees about %s.", Scan.size(bytes)))
                .options(new String[]{"Delete", "Cancel"}, -1, new Popup.Pick() {
                    @Override public void onPick(int i) { if (i == 0) delete(bytes, paths); }
                }).show();
    }

    private void delete(final long bytes, final List<String> paths) {
        if (busy || scanning) return;
        if (demo) { Notice.show(this, "Freed " + Scan.size(bytes) + "."); return; }
        busy = true;
        refresh();
        new Thread(new Runnable() { @Override public void run() {
            final boolean ok = Clean.run(getApplicationContext(), paths);
            runOnUiThread(new Runnable() { @Override public void run() {
                busy = false;
                if (ok) Notice.show(MainActivity.this, "Freed about " + Scan.size(bytes) + ".");
                else Notice.warn(MainActivity.this, "Couldn't delete the files.");
                scan();
            } });
        } }, "ccnc-storage-clean").start();
    }

    private static Fn.Str str(final String s) { return new Fn.Str() { @Override public String get() { return s; } }; }
}
