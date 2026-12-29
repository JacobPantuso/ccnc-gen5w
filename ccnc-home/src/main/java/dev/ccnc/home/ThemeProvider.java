package dev.ccnc.home;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/**
 * Tells the other ccNC apps which theme, accent and font the owner picked in ccNC Home
 * ({@code content://dev.ccnc.home.theme/theme}, columns "theme", "accent", "font": a theme pack's id or empty for
 * ccNC's own, and "card_style": CardStyle); ccNC Settings can change them.
 * Also serves installed theme packs (files/themes/<id>/, put there by theme-pack NEMESIS packages):
 * {@code .../packs} lists them (columns "id", "json": the pack's theme.json) and {@code .../file/<id>/<path>} opens
 * one of a pack's files read-only, so every ccNC app can use a pack without reading Home's storage itself.
 */
public final class ThemeProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    /** Installed theme packs: one folder per pack with a theme.json. */
    static java.io.File packsDir(Context c) { return new java.io.File(c.getFilesDir(), "themes"); }

    private Cursor packs(Context c) {
        MatrixCursor m = new MatrixCursor(new String[]{"id", "json"});
        java.io.File[] dirs = packsDir(c).listFiles();
        if (dirs == null) return m;
        java.util.Arrays.sort(dirs);
        for (java.io.File d : dirs) {
            java.io.File j = new java.io.File(d, "theme.json");
            if (!d.isDirectory() || !j.isFile() || j.length() > 64 * 1024) continue;
            try {
                java.io.FileInputStream in = new java.io.FileInputStream(j);
                byte[] buf = new byte[(int) j.length()];
                int n = 0, r;
                while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
                in.close();
                m.addRow(new Object[]{d.getName(), new String(buf, 0, n, "UTF-8")});
            } catch (Throwable ignored) { }
        }
        return m;
    }

    /** .../userfont: the owner's own font (UserFont), same columns as .../packs; no row when there is none. */
    private Cursor userFont(Context c) {
        MatrixCursor m = new MatrixCursor(new String[]{"id", "json"});
        try {
            java.io.RandomAccessFile f = new java.io.RandomAccessFile(new java.io.File(UserFont.dir(c), "font.json"), "r");
            try {
                byte[] b = new byte[(int) Math.min(f.length(), 64 * 1024)];
                f.readFully(b);
                m.addRow(new Object[]{dev.ccnc.common.ThemePacks.USER_FONT, new String(b, "UTF-8")});
            } finally { f.close(); }
        } catch (Throwable ignored) { }
        return m;
    }

    // ---- Theme Store (see ThemeStore): list, refresh/install/remove, previews ----

    private static final java.util.concurrent.ExecutorService work = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** .../store: one row per store theme (id, name, author, version, description, size, light, accent, brands,
     *  installed = installed version or null, state = "downloading 40%" / "installing" / "error: ..." / null). */
    private Cursor store(Context c) {
        MatrixCursor m = new MatrixCursor(new String[]{"id", "name", "author", "version", "description", "size", "light",
                "accent", "brands", "installed", "state", "github"});
        if (!ThemeStore.refreshing) ThemeStore.news(c);   // Setup shows the list: nothing on it is news any more
        for (ThemeStore.Item i : ThemeStore.items(c)) {
            m.addRow(new Object[]{i.id, i.name, i.author, i.version, i.description, i.size, i.light ? 1 : 0, i.accent,
                    android.text.TextUtils.join(",", i.brands), ThemeStore.installedVersion(c, i.id), ThemeStore.state.get(i.id), i.github});
        }
        return m;
    }

    /** .../store_info: fetched (ms), refreshing (0/1), error, fresh (not installed), updates, url. */
    private Cursor storeInfo(Context c) {
        MatrixCursor m = new MatrixCursor(new String[]{"fetched", "refreshing", "error", "fresh", "updates", "url"});
        int[] n = ThemeStore.counts(c);
        m.addRow(new Object[]{ThemeStore.fetchedAt, ThemeStore.refreshing ? 1 : 0, ThemeStore.lastError, n[0], n[1], ThemeStore.indexUrl(c)});
        return m;
    }

    /** store_refresh, store_install <id>, store_remove <id>: run on Home's own thread; the caller polls .../store. */
    @Override public android.os.Bundle call(String method, final String arg, android.os.Bundle extras) {
        final Context c = getContext();
        if (c == null || method == null) return null;
        if ("store_refresh".equals(method)) {
            if (!ThemeStore.refreshing) { ThemeStore.refreshing = true; work.execute(new Runnable() { @Override public void run() { ThemeStore.refresh(c); } }); }
        } else if ("store_install".equals(method) && arg != null) {
            ThemeStore.state.put(arg, "waiting");
            work.execute(new Runnable() { @Override public void run() { ThemeStore.install(c, arg); } });
        } else if ("store_remove".equals(method) && arg != null) {
            work.execute(new Runnable() { @Override public void run() { ThemeStore.remove(c, arg); } });
        } else if ("notice".equals(method)) {   // dev.ccnc.common.Notice: any ccNC app's status message
            android.os.Bundle b = new android.os.Bundle();
            String t = extras == null ? null : extras.getString("text");
            boolean ours = c.getPackageManager().checkSignatures(android.os.Binder.getCallingUid(), android.os.Process.myUid()) == android.content.pm.PackageManager.SIGNATURE_MATCH;
            if (ours && t != null && ClimateNotice.canShow(c)) {
                ClimateNotice.show(c, new ClimateNotice.Match(extras.getInt("icon", ClimateNotice.INFO), t.replace('\n', ' ')));
                b.putBoolean("shown", true);
            }
            return b;
        } else if (method.startsWith("font_")) {   // Setup's Font page; ccNC's own apps only
            android.os.Bundle b = new android.os.Bundle();
            if (c.getPackageManager().checkSignatures(android.os.Binder.getCallingUid(), android.os.Process.myUid()) != android.content.pm.PackageManager.SIGNATURE_MATCH) {
                b.putString("error", "not allowed");
            } else if ("font_import".equals(method)) {
                if (extras != null) extras.setClassLoader(android.os.ParcelFileDescriptor.class.getClassLoader());
                b.putString("error", UserFont.save(c, extras));
            } else if ("font_remove".equals(method)) UserFont.remove(c);
            return b;
        } else if (method.startsWith("video_")) {
            return video(c, method, arg);
        }
        return new android.os.Bundle();
    }

    /**
     * The theme start-up video (ThemeVideo): video_info <pack> -> "has" (the pack has one) and "current" (the pack
     * whose video is installed, or none); video_install <pack> and video_remove: run on their own thread, with a
     * toast for the outcome (Setup then offers the restart; NEMESIS's own countdown is kept out, ThemeVideo.quiet).
     * Installing and removing need a restart, so only ccNC's own apps (same signature as Home) may ask.
     */
    private android.os.Bundle video(final Context c, String method, final String arg) {
        android.os.Bundle b = new android.os.Bundle();
        if ("video_info".equals(method)) {
            b.putBoolean("has", arg != null && ThemeVideo.video(c, arg) != null);
            b.putString("current", ThemeVideo.current(c));
            b.putString("chosen", ThemeVideo.chosen(c));
            b.putBoolean("restart", ThemeVideo.restartNeeded(c));
            b.putBoolean("busy", ThemeVideo.busy());
            b.putBoolean("offer", ThemeVideo.offer(c));
            return b;
        }
        if ("video_asked".equals(method)) { ThemeVideo.asked(c); return b; }
        int uid = android.os.Binder.getCallingUid();
        if (c.getPackageManager().checkSignatures(uid, android.os.Process.myUid()) != android.content.pm.PackageManager.SIGNATURE_MATCH) {
            android.util.Log.w(ThemeVideo.TAG, "refused " + method + " from uid " + uid);
            b.putBoolean("refused", true);
            return b;
        }
        final boolean install = "video_install".equals(method);
        if (install && arg == null) return b;
        if (!ThemeVideo.begin(install ? arg : null)) {   // a second tap while the first install or removal is still running
            toast(c, "The start-up video is already being changed.");
            b.putBoolean("busy", true);
            return b;
        }
        toast(c, install ? "Installing the theme's video\u2026"
                : "Switching to ccNC's video\u2026");
        new Thread(new Runnable() { @Override public void run() {
            String r;
            try { r = install ? ThemeVideo.install(c, arg) : ThemeVideo.remove(c); }
            finally { ThemeVideo.done(); }
            if (r != null) dev.ccnc.common.Notice.warn(c, dev.ccnc.common.Lang.f(install ? "Couldn't install the theme's video: {}" : "Couldn't remove the theme's video: {}", r));
        } }, "ccncThemeVideo").start();
        b.putBoolean("started", true);
        return b;
    }

    private static void toast(final Context c, final String msg) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() { @Override public void run() {
            dev.ccnc.common.Notice.show(c, msg);
        } });
    }

    /** Read-only access to a pack's own files; anything outside files/themes is refused. */
    @Override public android.os.ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        Context c = getContext();
        java.util.List<String> seg = uri.getPathSegments();
        if (c != null && seg.size() == 2 && "storepreview".equals(seg.get(0))) { // .../storepreview/<id>
            ThemeStore.Item it = ThemeStore.find(c, seg.get(1));
            java.io.File f = it == null ? null : ThemeStore.preview(c, it);
            if (f == null) throw new java.io.FileNotFoundException(uri.toString());
            return android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if (c != null && seg.size() == 3 && "npart".equals(seg.get(0))) { // .../npart/<action>/<title>: the collected cover
            java.io.File f = dev.ccnc.common.NowPlayingArt.serve(c, seg.get(1), seg.get(2));
            if (f == null) throw new java.io.FileNotFoundException(uri.toString());
            return android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if (c == null || !"r".equals(mode) || seg.size() < 3 || !"file".equals(seg.get(0))) throw new java.io.FileNotFoundException(uri.toString());
        try {
            boolean own = dev.ccnc.common.ThemePacks.USER_FONT.equals(seg.get(1));
            java.io.File root = (own ? UserFont.dir(c) : packsDir(c)).getCanonicalFile();
            java.io.File f = new java.io.File(root, android.text.TextUtils.join("/", seg.subList(own ? 2 : 1, seg.size()))).getCanonicalFile();
            if (!f.getPath().startsWith(root.getPath() + "/") || !f.isFile()) throw new java.io.FileNotFoundException(uri.toString());
            return android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (java.io.IOException e) {
            throw new java.io.FileNotFoundException(uri.toString());
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        Context c = getContext();
        if (c != null && "packs".equals(uri.getLastPathSegment())) return packs(c);
        if (c != null && "userfont".equals(uri.getLastPathSegment())) return userFont(c);
        if (c != null && "store".equals(uri.getLastPathSegment())) return store(c);
        if (c != null && "store_info".equals(uri.getLastPathSegment())) return storeInfo(c);
        MatrixCursor m = new MatrixCursor(new String[]{"theme", "accent", "font", dev.ccnc.common.CardStyle.KEY});
        if (c != null) {
            android.content.SharedPreferences p = HomePrefs.get(c);
            m.addRow(new Object[]{p.getString("theme", "nebula"), p.getInt("accent", 0), p.getString("font", ""),
                    p.getString(dev.ccnc.common.CardStyle.KEY, dev.ccnc.common.CardStyle.HYUNDAI)});
        }
        return m;
    }

    @Override public String getType(Uri uri) { return "vnd.android.cursor.item/vnd.dev.ccnc.theme"; }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    /** ccNC Settings' Appearance page sets the theme / accent here. */
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) {
        Context c = getContext();
        if (c == null || v == null) return 0;
        android.content.SharedPreferences.Editor e = HomePrefs.get(c).edit();
        if (v.containsKey("theme")) {
            e.putString("theme", v.getAsString("theme"));
            if (!v.containsKey("font") && Theme.dropsFont(HomePrefs.get(c), v.getAsString("theme"))) e.remove("font");
        }
        if (v.containsKey("store_url") && (c.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            ThemeStore.prefs(c).edit().putString("url", v.getAsString("store_url")).apply(); // test builds only
        }
        if (v.containsKey("accent")) e.putInt("accent", v.getAsInteger("accent"));
        if (v.containsKey(dev.ccnc.common.CardStyle.KEY)) {
            boolean kia = dev.ccnc.common.CardStyle.KIA.equals(v.getAsString(dev.ccnc.common.CardStyle.KEY));
            e.putString(dev.ccnc.common.CardStyle.KEY, kia ? dev.ccnc.common.CardStyle.KIA : dev.ccnc.common.CardStyle.HYUNDAI);
        }
        if (v.containsKey("font")) {   // a pack id (its theme.json "font"), or empty for ccNC's own
            String f = v.getAsString("font");
            if (f == null || f.length() == 0) e.remove("font"); else e.putString("font", f);
        }
        e.apply();
        return 1;
    }
}
