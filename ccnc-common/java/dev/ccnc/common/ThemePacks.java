package dev.ccnc.common;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Community theme packs. A pack is a folder installed (by its NEMESIS package) into ccNC Home's storage,
 * files/themes/<id>/, holding:
 *   theme.json   {"name", "author", "version", "brands": ["hyundai","kia"], "light": false,
 *                 "colors": {"background": ["#rrggbb" x4], "glow1", "glow2", "shade", "card", "subtext", "accent",
 *                            optional: "popup", "popup_text", "alert", "alert_button", "slider", "slider_track", "slider_knob"},
 *                 "wallpaper": "wallpaper.jpg", "icons": "icons", "boot_video": "boot.mp4", "shutdown_video": "shutdown.mp4",
 *                 "font": {"name", "regular": "fonts/X-Regular.ttf", "semibold", "bold", "numeric", "numeric_semibold"}}
 *   fonts/<name>.ttf|.otf  optional font (only "regular" is required; missing weights fall back, see {@link Font})
 *   wallpaper.jpg  1920 x 720 (optional; the gradient is drawn without one)
 *   icons/<name>.png  optional overrides of ccNC icon names (missing ones fall back to the built-in set)
 * ccNC Home lists them through its theme provider (.../packs) and serves their files (.../file/<id>/<path>), so
 * every ccNC app reads packs the same way. Colours accept #rrggbb or #aarrggbb.
 */
public final class ThemePacks {
    private ThemePacks() {}

    static final String TAG = "ccncTheme";
    static final String URI = "content://dev.ccnc.home.theme";
    /** Prefix of pack file paths for {@link Art}: "pack:<id>/<path>". */
    static final String SCHEME = "pack:";

    /**
     * A pack's font, offered in Setup's Font choice (Fonts): one file per ccNC weight, as "pack:<id>/<path>".
     * Missing weights fall back: semibold to bold to regular, bold to semibold to regular, numeric to regular,
     * numeric semibold to semibold.
     */
    public static final class Font {
        public final String name;
        /** By Fonts.REGULAR .. Fonts.NUMERIC_SEMIBOLD. */
        final String[] files = new String[5];
        Font(String name) { this.name = name; }
    }

    public static final class Pack {
        public final String id, name, author, version, bootVideo, shutdownVideo;
        /** The pack's font, or null. */
        public Font font;
        public final List<String> brands;
        public final Themes.T theme;
        final String json;
        Pack(String id, String name, String author, String version, List<String> brands, String boot, String shutdown,
             Themes.T theme, String json) {
            this.id = id; this.name = name; this.author = author; this.version = version; this.brands = brands;
            this.bootVideo = boot; this.shutdownVideo = shutdown; this.theme = theme; this.json = json;
        }
        /** True when the pack brings a font or a start-up video (Setup gives it its own page). */
        public boolean extras() { return font != null || (bootVideo != null && bootVideo.length() > 0); }
        /** True when the pack is made for this car's brand (or for any). */
        public boolean fits(Context c) { return brands.isEmpty() || brands.contains(Fonts.brand(c)); }
    }

    private static List<Pack> cached = new ArrayList<Pack>();
    private static long cachedAt;
    /** Same json -> same Pack instance, so the Palette doesn't see a "new" theme on every read. */
    private static final Map<String, Pack> byJson = new HashMap<String, Pack>();

    /** Installed packs (re-read at most every 3 s). */
    public static synchronized List<Pack> all(Context c) {
        if (System.currentTimeMillis() - cachedAt < 3000) return cached;
        List<Pack> out = new ArrayList<Pack>();
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(Uri.parse(URI + "/packs"), null, null, null, null);
            while (cur != null && cur.moveToNext()) {
                String id = cur.getString(0), json = cur.getString(1);
                Pack p = byJson.get(id + "\n" + json);
                if (p == null) {
                    p = parse(id, json);
                    if (p == null) continue;
                    byJson.put(id + "\n" + json, p);
                }
                out.add(p);
            }
        } catch (Throwable t) {
            // ccNC Home missing or older than packs: no packs
        } finally {
            if (cur != null) cur.close();
        }
        cached = out;
        cachedAt = System.currentTimeMillis();
        return out;
    }

    /** The font id of the owner's own font from a USB stick: not a theme, so never in {@link #all}. */
    public static final String USER_FONT = "~usb";

    /** That font, as a pack with nothing but a font; null when there is none. */
    public static synchronized Pack userFont(Context c) {
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(Uri.parse(URI + "/userfont"), null, null, null, null);
            if (cur == null || cur.getColumnIndex("json") != 1 || !cur.moveToFirst()) return null;   // an older ccNC Home answers with the theme
            String json = cur.getString(1);
            Pack p = byJson.get(USER_FONT + "\n" + json);
            if (p == null) p = parse(USER_FONT, json);
            if (p == null || p.font == null) return null;
            byJson.put(USER_FONT + "\n" + json, p);
            return p;
        } catch (Throwable t) { return null; }
        finally { if (cur != null) cur.close(); }
    }

    public static Pack find(Context c, String id) {
        if (id == null) return null;
        if (USER_FONT.equals(id)) return userFont(c);
        for (Pack p : all(c)) if (p.id.equals(id)) return p;
        return null;
    }

    /** Pack theme ids look like "pack.<id>" so they can't clash with the built-in ones. */
    public static String themeId(String packId) { return "pack." + packId; }

    static Pack parse(String id, String json) {
        try {
            JSONObject o = new JSONObject(json);
            JSONObject k = o.optJSONObject("colors");
            if (k == null) k = new JSONObject();
            boolean light = o.optBoolean("light", false);
            Themes.T base = light ? Themes.DAY : Themes.NEBULA;
            int[] bg = base.bg.clone();
            JSONArray a = k.optJSONArray("background");
            if (a != null) for (int i = 0; i < 4 && i < a.length(); i++) bg[i] = color(a.optString(i), bg[i]);
            String wall = o.optString("wallpaper", null);
            String icons = o.optString("icons", null);
            String cards = o.optString("cards", null);
            List<String> brands = new ArrayList<String>();
            JSONArray b = o.optJSONArray("brands");
            if (b != null) for (int i = 0; i < b.length(); i++) brands.add(b.optString(i).toLowerCase(java.util.Locale.US));
            String name = o.optString("name", id);
            Themes.T t = new Themes.T(themeId(id), name, light, bg,
                    color(k.optString("glow1"), base.glow1), color(k.optString("glow2"), base.glow2),
                    color(k.optString("shade"), base.shade), color(k.optString("card"), base.card),
                    color(k.optString("subtext"), base.subtext), color(k.optString("accent"), base.accent),
                    wall == null || wall.length() == 0 ? null : SCHEME + id + "/" + wall,
                    icons == null || icons.length() == 0 ? null : SCHEME + id + "/" + icons);
            if (cards != null && cards.length() > 0 && !"null".equals(cards)) t.cards = SCHEME + id + "/" + cards;
            t.ownCard = color(k.optString("card"), 0) == color(k.optString("card"), 1);   // set, and readable as a colour
            t.popup = solid(k, "popup");
            t.popupText = solid(k, "popup_text");
            if (t.popup == 0) t.popupText = 0;   // ccNC's own popup keeps its own text
            else if (t.popupText == 0 || !readable(t.popupText, t.popup)) t.popupText = Palette.on(t.popup);
            t.alert = solid(k, "alert");
            if (t.alert != 0 && (!readable(t.text, t.alert) || gap(t.subtext, t.alert) < 0.25f)) {   // its text is the theme's
                Log.w(TAG, "theme pack " + id + ": alert colour left out, the theme's text can't be read on it");
                t.alert = 0;
            }
            t.alertButton = solid(k, "alert_button");
            t.slider = solid(k, "slider");
            t.sliderTrack = solid(k, "slider_track");
            t.sliderKnob = solid(k, "slider_knob");
            Pack pack = new Pack(id, name, o.optString("author", ""), o.optString("version", ""), brands,
                    o.optString("boot_video", null), o.optString("shutdown_video", null), t, json);
            pack.font = font(id, name, o.optJSONObject("font"));
            return pack;
        } catch (Throwable e) {
            Log.w(TAG, "theme pack " + id + " not readable: " + e);
            return null;
        }
    }

    private static Font font(String id, String packName, JSONObject f) {
        if (f == null) return null;
        String[] keys = {"regular", "semibold", "bold", "numeric", "numeric_semibold"};
        String[] v = new String[5];
        for (int i = 0; i < 5; i++) {
            String s = f.optString(keys[i], "");
            v[i] = s.length() > 0 && s.startsWith("fonts/") && !s.contains("..") ? SCHEME + id + "/" + s : null;
        }
        if (v[0] == null) return null;
        Font out = new Font(f.optString("name", packName));
        out.files[Fonts.REGULAR] = v[0];
        out.files[Fonts.SEMIBOLD] = v[1] != null ? v[1] : v[2] != null ? v[2] : v[0];
        out.files[Fonts.BOLD] = v[2] != null ? v[2] : v[1] != null ? v[1] : v[0];
        out.files[Fonts.NUMERIC] = v[3] != null ? v[3] : v[0];
        out.files[Fonts.NUMERIC_SEMIBOLD] = v[4] != null ? v[4] : out.files[Fonts.SEMIBOLD];
        return out;
    }

    /** An optional colour, made opaque; 0 when it isn't there or isn't a colour. */
    private static int solid(JSONObject k, String key) {
        String s = k.optString(key);
        if (s.length() == 0) return 0;
        try { return Color.parseColor(s.trim()) | 0xFF000000; } catch (Throwable e) { return 0; }
    }

    /** Far enough apart in brightness to read one on the other (validate.py checks the same). */
    private static boolean readable(int text, int fill) { return gap(text, fill) >= 0.4f; }

    private static float gap(int a, int b) { return Math.abs(Palette.lum(a) - Palette.lum(b)); }

    private static int color(String s, int def) {
        if (s == null || s.length() == 0) return def;
        try { return Color.parseColor(s.trim()); } catch (Throwable e) { return def; }
    }

    /** Opens a pack file ("pack:<id>/<path>") through ccNC Home's provider. */
    static java.io.InputStream open(Context c, String packPath) throws java.io.IOException {
        String rel = packPath.substring(SCHEME.length());
        return c.getContentResolver().openInputStream(Uri.parse(URI + "/file/" + rel));
    }
}
