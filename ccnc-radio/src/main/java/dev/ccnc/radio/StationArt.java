package dev.ccnc.radio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;

import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/**
 * Station images for FM/AM: HD Radio station logos, the same ones the stock radio shows.
 *
 * Where the stock radio (HKMC_RadioNA) gets them: the framework's HDRadioManager calls
 * HDRadioListener.onHDRadioID3AlbumArtReceived(image bytes, logoFileName); with a file name the image is the
 * station's logo, which the radio service also keeps as /data/data/hdradio/albumart/&lt;file&gt; (the name ends in
 * "_&lt;frequency&gt;.&lt;ext&gt;", FM in 0.1 MHz; RadioAppService.setStationLogoImage). Without one it's album art for the
 * song playing. The stock app's other logo source, DTS AutoStage (internet), keeps its files in its private folder,
 * out of ccNC's reach. ccNC keeps every logo it receives in its own files ("art/&lt;kind&gt;_&lt;units&gt;.png") so
 * favourites have them later, and also reads the hdradio folder when the unit lets it.
 */
final class StationArt {
    private static final String HD_DIR = "/data/data/hdradio/albumart";
    private final File dir;
    private final Map<String, Bitmap> mem = new HashMap<String, Bitmap>();
    private final Map<String, Boolean> missing = new HashMap<String, Boolean>();
    private final Map<String, String> hd = new HashMap<String, String>();

    StationArt(Context c) {
        dir = new File(c.getFilesDir(), "art");
        dir.mkdirs();
    }

    private static String key(int kind, int units) { return kind + "_" + units; }

    /** The station's logo, or null (then draw {@link #tile}). Small files: decoded on first use and kept. */
    synchronized Bitmap get(int kind, int units) {
        if (units <= 0) return null;
        String k = key(kind, units);
        Bitmap b = mem.get(k);
        if (b != null || missing.containsKey(k)) return b;
        File f = new File(dir, k + ".png");
        if (f.exists()) b = BitmapFactory.decodeFile(f.getPath());
        if (b == null && hd.containsKey(k)) b = BitmapFactory.decodeFile(hd.get(k));
        if (b != null) mem.put(k, b); else missing.put(k, Boolean.TRUE);
        return b;
    }

    /**
     * A logo arrived (HD Radio, or the demo): kept in memory and, with its bytes, on disk (then call it off the UI
     * thread). The file is the picture as the station sent it, whatever its format: the name ends in .png for the
     * readers' sake (LogoProvider), and everything that reads it goes by the content.
     */
    void put(int kind, int units, Bitmap b, byte[] bytes) {
        if (units <= 0 || b == null) return;
        String k = key(kind, units);
        synchronized (this) {
            mem.put(k, b);
            missing.remove(k);
        }
        if (bytes == null) return;
        File f = new File(dir, k + ".png"), tmp = new File(dir, k + ".tmp");
        if (same(f, bytes)) return;   // stations send their logo again and again
        try {
            FileOutputStream o = new FileOutputStream(tmp);
            try { o.write(bytes); } finally { o.close(); }
            if (!tmp.renameTo(f)) throw new java.io.IOException("can't write " + f);
        } catch (Throwable t) { Log.w(HkmcBackend.TAG, "logo not kept", t); tmp.delete(); }
    }

    private static boolean same(File f, byte[] bytes) {
        if (f.length() != bytes.length) return false;
        try {
            java.io.DataInputStream in = new java.io.DataInputStream(new java.io.FileInputStream(f));
            try {
                byte[] have = new byte[bytes.length];
                in.readFully(have);
                return java.util.Arrays.equals(have, bytes);
            } finally { in.close(); }
        } catch (Throwable t) { return false; }
    }

    /** The HD Radio service's logo folder, when the unit lets other apps read it. Off the UI thread. */
    void scanHd() {
        File[] files;
        try { files = new File(HD_DIR).listFiles(); } catch (Throwable t) { files = null; }
        if (files == null) { Log.i(HkmcBackend.TAG, "hd logos: " + HD_DIR + " not readable"); return; }
        int n = 0;
        synchronized (this) {
            for (File f : files) {
                int[] kv = parseHdName(f.getName());
                if (kv == null || !f.canRead()) continue;
                hd.put(key(kv[0], kv[1]), f.getPath());
                missing.remove(key(kv[0], kv[1]));
                n++;
            }
        }
        Log.i(HkmcBackend.TAG, "hd logos: " + n + " of " + files.length + " files usable");
    }

    /**
     * An HD Radio logo file name -> {kind, units}, null if it doesn't parse. The frequency sits between the last '_'
     * and the extension (as RadioAppService.setStationLogoImage reads it): 0.1 MHz for FM (875..1079), kHz for AM.
     */
    static int[] parseHdName(String name) {
        if (name == null) return null;
        int dot = name.lastIndexOf('.'), us = name.lastIndexOf('_');
        if (dot < 0 || us < 0 || us + 1 >= dot) return null;
        int f;
        try { f = Integer.parseInt(name.substring(us + 1, dot)); } catch (NumberFormatException e) { return null; }
        if (f >= 875 && f <= 1080) return new int[]{Radio.KIND_FM, f * 10};
        if (f >= 8750 && f <= 10800) return new int[]{Radio.KIND_FM, f};
        if (f >= 520 && f <= 1710) return new int[]{Radio.KIND_AM, f};
        return null;
    }

    /**
     * The fallback image: a rounded tile with the station's short name (or its frequency / channel) in the theme's
     * colours, read at draw time so Day and the dark themes both work.
     */
    static void tile(Canvas c, RectF box, String label, String sub, Context ctx, float k) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x14) : Palette.CARD_HIGHLIGHT);
        float r = box.width() * 0.12f;
        c.drawRoundRect(box, r, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, 2f * k));
        p.setColor(Palette.LIGHT ? Palette.alpha(Palette.TEXT, 0x22) : Palette.BORDER);
        c.drawRoundRect(box, r, r, p);
        TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        t.setTypeface(Fonts.get(ctx, Fonts.SEMIBOLD));
        t.setTextAlign(Paint.Align.CENTER);
        t.setColor(Palette.LIGHT ? Palette.TEXT : 0xFFDFEDFE);
        float size = box.height() * (sub == null ? 0.26f : 0.24f);
        t.setTextSize(size);
        String s = label == null ? "" : label;
        float room = box.width() * 0.84f;
        if (t.measureText(s) > room) { size = Math.max(size * 0.6f, size * room / t.measureText(s)); t.setTextSize(size); } // shrink long names first
        if (t.measureText(s) > room) s = TextUtils.ellipsize(s, t, box.width() * 0.84f, TextUtils.TruncateAt.END).toString();
        float cy = box.centerY() + size * 0.35f - (sub == null ? 0 : size * 0.45f);
        c.drawText(s, box.centerX(), cy, t);
        if (sub != null) {
            t.setTypeface(Fonts.get(ctx, Fonts.REGULAR));
            t.setColor(Palette.LIGHT ? Palette.SUBTEXT : 0x99DFEDFE);
            t.setTextSize(size * 0.62f);
            c.drawText(sub, box.centerX(), cy + size * 1.0f, t);
        }
    }

    /** Draws {@code b} in {@code box} on a rounded {@code card} (logos come square or wide: kept whole, centred). */
    static void image(Canvas c, RectF box, Bitmap b, Paint paint, int card) {
        float r = box.width() * 0.12f;
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(card); // the card behind a logo with transparent parts
        c.drawRoundRect(box, r, r, bg);
        float s = Math.min(box.width() / b.getWidth(), box.height() / b.getHeight()) * 0.92f;
        float w = b.getWidth() * s, h = b.getHeight() * s;
        c.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addRoundRect(box, r, r, android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        c.drawBitmap(b, null, new RectF(box.centerX() - w / 2, box.centerY() - h / 2, box.centerX() + w / 2, box.centerY() + h / 2), paint);
        c.restore();
    }
}
