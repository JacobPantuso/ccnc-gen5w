package dev.ccnc.automation;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The apps Open an App offers: the ccNC apps, plus the stock apps that are still in use beside them. Not every
 * launcher entry: the head unit lists popups, settings pages and the stock apps ccNC replaces too. One entry per app,
 * chosen by package and activity (not by this car's list), so it works on every Gen5W car.
 */
final class Apps {
    private Apps() {}

    static final class App {
        final String key;     // "package/.Activity", stored in the step
        final String label;
        App(String key, String label) { this.key = key; this.label = label; }
        String pkg() { int i = key.indexOf('/'); return i < 0 ? key : key.substring(0, i); }
    }

    /** ccNC apps with a launcher entry that aren't destinations: the home screen, this app, the storage popup. */
    private static final Set<String> CCNC_SKIP = new HashSet<String>(java.util.Arrays.asList(
            "dev.ccnc.home", "dev.ccnc.automation", "dev.ccnc.storage", "dev.ccnc.template"));

    /**
     * Stock apps, in the same words as ccNC Home: {component, label, ccNC package that replaces it or null}. A
     * replaced one is offered only on a car without that ccNC app.
     */
    private static final String[][] STOCK = {
            {"com.daudio.app.dipo/.ui.DipoActivity", "Apple CarPlay", null},
            {"com.google.android.projection.sink/.ui.MainActivity", "Android Auto", null},
            {"com.daudio.av.app.btaudio.ui/.BtMusicMainActivity", "Bluetooth Audio", null},
            {"com.daudio.av.app.usbmusic/.ui.MusicActivity", "USB Music", null},
            {"com.hkmc.telematics.apps.Vrm.main/.BluelinkUvoMenu", "Bluelink", null},
            {"com.hkmc.av.app.naturesound/.ui.NatureSoundActivity", "Sounds of Nature", null},
            {"com.hkmc.av.app.hddata/.HDDataMainActivity", "HD Radio Data", null},
            {"com.hkmc.bluetooth/com.android.contacts.DialtactsActivity", "Phone", "dev.ccnc.phone"},
            {"com.daudio.app.voicememo/.MainActivity", "Voice Memo", "dev.ccnc.voicememo"},
            {"com.mnsoft.navi/.NaviApp", "Navigation", "dev.ccnc.navi"},
            {"com.hkmc.av.app.radiona/.RadioMainActivity", "Radio", "dev.ccnc.radio"},
            {"com.hkmc.telematics.service.apps.climate/.activities.UIClimate", "Climate", "dev.ccnc.climate"},
            {"com.hkmc.daudio.app.ev3/.MainActivity", "EV", "dev.ccnc.ev"},
            {"com.hkmc.daudio.app.phev2/.MainActivity", "Plug-in Hybrid", "dev.ccnc.phev"},
            {"com.hkmc.system.app.userprofile/.UserProfileMainActivity", "Profile", "dev.ccnc.profile"},
    };

    /** The list, sorted by name. */
    static List<App> list(Context c) {
        PackageManager pm = c.getPackageManager();
        List<App> out = new ArrayList<App>();
        Set<String> pkgs = new HashSet<String>();
        // ccNC apps: one entry per package (its first launcher activity, the one Open an App starts).
        List<ResolveInfo> all = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        for (ResolveInfo ri : all) {
            String pkg = ri.activityInfo.packageName;
            if (!pkg.startsWith("dev.ccnc.") || CCNC_SKIP.contains(pkg) || pkgs.contains(pkg)) continue;
            // Like ccNC Home: EV only on an EV, Plug-in Hybrid only on a PHEV (the firmware carries the stock app).
            if ((pkg.equals("dev.ccnc.ev") || pkg.equals("dev.ccnc.dog")) && !installed(pm, "com.hkmc.daudio.app.ev3")) continue;
            if (pkg.equals("dev.ccnc.phev") && !installed(pm, "com.hkmc.daudio.app.phev2")) continue;
            CharSequence l = ri.loadLabel(pm);
            String label = pkg.equals("dev.ccnc.settings") ? "Setup"   // its manifest name is Settings; Home calls it Setup
                    : l == null || l.toString().trim().isEmpty() ? pkg : l.toString().trim();
            pkgs.add(pkg);
            out.add(new App(pkg, dev.ccnc.common.Lang.t(label)));
        }
        for (String[] s : STOCK) {
            if (s[2] != null && pkgs.contains(s[2])) continue;
            ComponentName cn = ComponentName.unflattenFromString(s[0]);
            // Android Auto's screen isn't exported: Actions opens it through its own shortcut, so installed is enough.
            if (androidAuto(s[0]) ? !installed(pm, cn.getPackageName()) : !exists(pm, cn)) continue;
            String label = s[1].equals("Bluelink") && dev.ccnc.common.Fonts.kia() ? "Kia Connect" : s[1];
            out.add(new App(s[0], dev.ccnc.common.Lang.t(label)));
        }
        Collections.sort(out, new Comparator<App>() { @Override public int compare(App x, App y) { return x.label.compareToIgnoreCase(y.label); } });
        return out;
    }

    /** CarPlay or Android Auto: a stored key ("package/.Activity" or a bare package) of a phone projection app. */
    static boolean projection(String key) {
        if (key == null) return false;
        int i = key.indexOf('/');
        String pkg = i < 0 ? key : key.substring(0, i);
        return pkg.equals("com.daudio.app.dipo") || pkg.equals("com.google.android.projection.sink");
    }

    /** Android Auto: a stored key ("package/.Activity" or a bare package) of its app. */
    static boolean androidAuto(String key) {
        return key != null && (key.equals(AA_PKG) || key.startsWith(AA_PKG + "/"));
    }

    static final String AA_PKG = "com.google.android.projection.sink";

    /** The intent that opens a stored app: "package/.Activity", or a bare package from before. Null if it's gone. */
    static Intent launch(Context c, String key) {
        if (key == null || key.isEmpty()) return null;
        PackageManager pm = c.getPackageManager();
        if (key.indexOf('/') < 0) return pm.getLaunchIntentForPackage(key);
        ComponentName cn = ComponentName.unflattenFromString(key);
        if (!exists(pm, cn)) return null;
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(cn);
    }

    private static boolean exists(PackageManager pm, ComponentName cn) {
        if (cn == null) return false;
        try {
            ActivityInfo ai = pm.getActivityInfo(cn, 0);
            return ai != null && ai.enabled && ai.exported;
        } catch (Throwable t) { return false; }
    }

    private static boolean installed(PackageManager pm, String pkg) {
        try { pm.getPackageInfo(pkg, 0); return true; } catch (Throwable t) { return false; }
    }
}
