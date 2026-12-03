package dev.ccnc.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

import dev.ccnc.common.FontFiles;
import dev.ccnc.common.ThemePacks;

/**
 * The font the owner copied from a USB stick (Setup, Screen Theme > Font): files/userfont/font.json and fonts/. It looks
 * like a theme pack's font to the other ccNC apps (ThemePacks.USER_FONT) but isn't a theme, and stays when the theme changes.
 */
final class UserFont {
    private UserFont() {}

    private static final String[] KEYS = {"regular", "semibold", "bold"};

    static File dir(Context c) { return new File(c.getFilesDir(), "userfont"); }

    /** Copies the files ccNC Setup opened ("f0" regular, "f1" semibold, "f2" bold). Null when done, else why not. */
    static synchronized String save(Context c, Bundle x) {
        File stage = new File(c.getFilesDir(), "userfont.new");
        ThemeStore.deleteTree(stage);
        try {
            if (x == null || x.getString("name") == null) throw new IOException("no font");
            if (!new File(stage, "fonts").mkdirs()) throw new IOException("no space");
            JSONObject f = new JSONObject().put("name", x.getString("name"));
            for (int i = 0; i < KEYS.length; i++) {
                ParcelFileDescriptor fd = x.getParcelable("f" + i);
                if (fd == null) { if (i == 0) throw new IOException("no font"); continue; }
                String rel = "fonts/" + KEYS[i] + ".ttf";
                copy(fd, new File(stage, rel));
                f.put(KEYS[i], rel);
            }
            FileOutputStream o = new FileOutputStream(new File(stage, "font.json"));
            try {
                o.write(new JSONObject().put("name", x.getString("name")).put("version", String.valueOf(System.currentTimeMillis()))
                        .put("font", f).toString().getBytes("UTF-8"));
            } finally { o.close(); }
            drop(c);   // the new one is only used after its preview
            ThemeStore.deleteTree(dir(c));
            if (!stage.renameTo(dir(c))) throw new IOException("couldn't be saved");
            return null;
        } catch (Throwable t) {
            Log.w("ccncTheme", "font from USB: " + t);
            ThemeStore.deleteTree(stage);
            return t instanceof IOException && t.getMessage() != null ? t.getMessage() : "couldn't be copied";
        }
    }

    static synchronized void remove(Context c) { drop(c); ThemeStore.deleteTree(dir(c)); }

    private static void drop(Context c) {
        for (SharedPreferences p : HomePrefs.all(c))
            if (ThemePacks.USER_FONT.equals(p.getString("font", ""))) p.edit().remove("font").apply();
    }

    private static void copy(ParcelFileDescriptor fd, File to) throws IOException {
        InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd);
        FileOutputStream o = new FileOutputStream(to);
        try {
            byte[] b = new byte[16384], head = new byte[4];
            long n = 0;
            int r;
            while ((r = in.read(b)) > 0) {
                for (int i = 0; i < r && n + i < 4; i++) head[(int) n + i] = b[i];
                n += r;
                if (n > FontFiles.MAX) throw new IOException("file is larger than 8 MB");
                o.write(b, 0, r);
            }
            if (n < 1024 || !FontFiles.font(head)) throw new IOException("not a font file");
        } finally { o.close(); in.close(); }
    }
}
