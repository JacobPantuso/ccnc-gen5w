package dev.ccnc.settings.sections;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import dev.ccnc.common.FontFiles;
import dev.ccnc.common.FontPrompt;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Popup;
import dev.ccnc.common.ThemePacks;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Host;
import dev.ccnc.settings.api.Page;

/**
 * Screen Theme > Font: the owner's own font from a USB stick ("ccNC Fonts" folder or the stick's top folder). ccNC Home
 * keeps the copy; nothing is bundled or sent anywhere. Using it asks first, with the preview (FontPrompt).
 */
final class FontPage {
    private FontPage() {}

    static final String TAB = "Font";
    private static final Uri HOME = Uri.parse("content://dev.ccnc.home.theme");
    private static boolean busy;

    static void build(Page p) {
        final Activity a = p.host().activity();
        final ThemePacks.Pack mine = ThemePacks.userFont(a);
        if (mine != null) {
            p.radios(new String[]{"ccNC", dev.ccnc.common.Lang.asIs(mine.font.name)}, new Fn.Int() {
                @Override public int get() {
                    String f = Fonts.chosen(a);
                    return f == null ? 0 : ThemePacks.USER_FONT.equals(f) ? 1 : -1;   // -1: the theme's own font
                }
            }, new Fn.SetInt() {
                @Override public void set(int v) {
                    if (v == 0) FontPrompt.set(a, null);
                    else if (!ThemePacks.USER_FONT.equals(Fonts.chosen(a))) FontPrompt.ask(a, mine, null);
                }
            });
        }
        p.button("Choose from USB", new Fn.Act() { @Override public void run(Host h) { pick(h); } });
        if (mine != null) p.button("Remove Font", new Fn.Act() { @Override public void run(Host h) {
            boolean used = ThemePacks.USER_FONT.equals(Fonts.chosen(a));
            call(a, "font_remove", null);
            if (used) FontPrompt.set(a, null); else h.refresh();
        } });
    }

    private static void pick(final Host h) {
        final Activity a = h.activity();
        List<File> files = new ArrayList<File>();
        for (String root : new String[]{"/storage/usb0", "/storage/usb1", "/storage/usb2"})
            for (File d : new File[]{new File(root, FontFiles.FOLDER), new File(root)}) {
                File[] l = d.listFiles();
                if (l != null) for (File f : l) if (f.isFile()) files.add(f);
            }
        final List<FontFiles.Family> fonts = FontFiles.group(files);
        if (fonts.isEmpty()) {
            dev.ccnc.common.Notice.warn(a, "No fonts found. Put .ttf or .otf files in a \"ccNC Fonts\" folder on a USB stick.");
            return;
        }
        String[] names = new String[fonts.size()];
        for (int i = 0; i < names.length; i++) names[i] = dev.ccnc.common.Lang.asIs(fonts.get(i).name);
        new Popup(a, "Font from USB", "Only use fonts you're licensed to use.").options(names, -1, new Popup.Pick() {
            @Override public void onPick(int i) { copy(h, fonts.get(i)); }
        }).show();
    }

    private static void copy(final Host h, final FontFiles.Family f) {
        if (busy) return;
        busy = true;
        final Activity a = h.activity();
        final boolean used = ThemePacks.USER_FONT.equals(Fonts.chosen(a));
        new Thread(new Runnable() { @Override public void run() {
            Bundle x = new Bundle();
            x.putString("name", f.name);
            List<ParcelFileDescriptor> open = new ArrayList<ParcelFileDescriptor>();
            String err;
            try {
                for (int i = 0; i < f.files.length; i++) if (f.files[i] != null) {
                    ParcelFileDescriptor d = ParcelFileDescriptor.open(f.files[i], ParcelFileDescriptor.MODE_READ_ONLY);
                    open.add(d);
                    x.putParcelable("f" + i, d);
                }
                Bundle r = call(a, "font_import", x);
                err = r == null ? "ccNC Home didn't answer" : r.getString("error");
            } catch (Throwable t) { err = "the file can't be read"; }
            for (ParcelFileDescriptor d : open) try { d.close(); } catch (Throwable ignored) { }
            final String e = err;
            a.runOnUiThread(new Runnable() { @Override public void run() {
                busy = false;
                if (a.isFinishing()) return;
                if (e != null) { dev.ccnc.common.Notice.warn(a, dev.ccnc.common.Lang.f("Couldn't add the font: {}", e)); return; }
                if (used) Fonts.refresh(a);
                h.refresh();
                ThemePacks.Pack p = ThemePacks.userFont(a);
                if (p != null) FontPrompt.ask(a, p, new Runnable() { @Override public void run() { if (used) FontPrompt.set(a, null); } });
            } });
        } }, "ccncFontCopy").start();
    }

    private static Bundle call(Activity a, String method, Bundle x) {
        try { return a.getContentResolver().call(HOME, method, null, x); } catch (Throwable t) { return null; }
    }
}
