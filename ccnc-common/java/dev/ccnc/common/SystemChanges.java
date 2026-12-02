package dev.ccnc.common;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.File;

/**
 * The changes ccNC makes to the car's own software, each of which the owner can turn off in ccNC Setup
 * (General > ccNC System Changes). Every one defaults to on.
 *
 *   LivePatch steps   /data/ccnc/lp-off/<step> exists = off. The step's tool (bin/lp-ccnc, lp-welcome, lp-naviskin)
 *                     then passes the file through stock and records "off" in /data/ccnc/livepatch/<step>. A change
 *                     takes effect when NEMESIS rebuilds the package's files ({@link #apply}: nemesis livepatch repair,
 *                     which never takes a cached result) and the head unit restarts.
 *   Map skin          not LivePatch: /data/ccnc/naviskin/off is bin/navimap.sh's own off switch, read at boot.
 *   NAV / MEDIA keys  not a patch: Settings.Global ccnc_hardkeys = 0 (HardKeyReceiver). At once.
 * /data/ccnc belongs to root, so the writes go through NEMESIS root ({@link DevMenu#root}).
 */
public final class SystemChanges {
    private SystemChanges() {}

    public static final String PKG = "ccnc.gen5w";
    static final String DIR = "/data/ccnc";
    public static final String OFF_DIR = DIR + "/lp-off";
    static final String REC_DIR = DIR + "/livepatch";
    static final String MAP_OFF = DIR + "/naviskin/off";
    /** The steps changed since the last restart (" id id "), written when a change is applied or the map skin switched. */
    static final String RESTART = OFF_DIR + "/.restart";
    static final String HARDKEYS = "ccnc_hardkeys";
    static final String NEMESIS = "/system/xbin/nemesis";

    public static final int LIVEPATCH = 0, MAPSKIN = 1, RUNTIME = 2;

    public static final class Step {
        public final String id, title, what;
        public final int kind;
        Step(String id, int kind, String title, String what) { this.id = id; this.kind = kind; this.title = title; this.what = what; }
    }

    /** In the order Setup lists them. ids are the LivePatch step names (DevMenu.PATCHES, scripts/common.sh STEPS). */
    public static final Step[] STEPS = {
            new Step("climate", LIVEPATCH, "Climate Buttons Open ccNC Climate",
                    "Off: the car's climate and seat buttons open the stock climate screens"),
            new Step("hardkeys", RUNTIME, "NAV and MEDIA Keys Open ccNC Apps",
                    "Off: the NAV and MEDIA keys open the stock apps (at once, no restart)"),
            new Step("volume", LIVEPATCH, "ccNC Volume Bar",
                    "Off: the Gen5W volume strip comes back and ccNC's volume bar stays hidden"),
            new Step("sideosd", LIVEPATCH, "Hide Side Popups",
                    "Off: the Gen5W popups on the right-hand screen (track changes, Media off) show again"),
            new Step("consent", LIVEPATCH, "ccNC Start-Up Profile Chooser",
                    "Off: the car's own start-up profile screen"),
            new Step("welcome", LIVEPATCH, "ccNC Start-Up Video",
                    "Off: the car's own welcome video"),
            new Step("navipopup", LIVEPATCH, "ccNC Navigation Popups",
                    "Off: the stock look for the map's route questions and loading popups"),
            new Step("naviscreen", LIVEPATCH, "ccNC Navigation Loading Screen",
                    "Off: the stock map start-up screen and searching spinner"),
            new Step("navimap", MAPSKIN, "ccNC Navigation Map Skin",
                    "Off: the stock colours for the map's buttons, menus, search and keyboard"),
    };

    public static Step step(String id) {
        for (Step s : STEPS) if (s.id.equals(id)) return s;
        return null;
    }

    /** What the owner asked for (on unless turned off). */
    public static boolean wanted(Context c, Step s) {
        if (s.kind == RUNTIME) {
            try { return !"0".equals(Settings.Global.getString(c.getContentResolver(), HARDKEYS)); }
            catch (Throwable t) { return true; }
        }
        return !new File(s.kind == MAPSKIN ? MAP_OFF : OFF_DIR + "/" + s.id).exists();
    }

    /** The step's own record (/data/ccnc/livepatch/<step>), "" when there is none. */
    public static String record(String id) {
        String r = DevMenu.read(REC_DIR + "/" + id);
        return r == null ? "" : r.trim();
    }

    /** ccNC Home: the volume step is turned off and was rebuilt that way, so the stock strip is back and ccNC's bar stays out. */
    public static boolean volumeBarOff() { return "off".equals(record("volume")); }

    /** A LivePatch step whose files don't match what the owner asked for yet: {@link #apply} rebuilds them. */
    public static boolean needsApply(Context c, Step s) {
        if (s.kind != LIVEPATCH) return false;
        String r = record(s.id);
        boolean want = wanted(c, s);
        if (want) return r.equals("off");
        return r.equals("applied") || r.equals("error");
    }

    public static boolean anyNeedsApply(Context c) {
        for (Step s : STEPS) if (needsApply(c, s)) return true;
        return false;
    }

    /** Changes were applied since this boot (the restart finishes them). */
    public static boolean restartPending() { return changed() != null; }

    /** This step was changed since this boot. */
    static boolean restartPending(String id) {
        String c = changed();
        return c != null && c.contains(" " + id + " ");
    }

    private static String changed() {
        File f = new File(RESTART);
        if (!f.exists()) return null;
        long boot = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        if (f.lastModified() <= boot) return null;
        String r = DevMenu.read(RESTART);
        return r == null ? null : " " + r.replace('\n', ' ') + " ";
    }

    /** One line under the step's switch: what the car does now, and what's still to do. */
    public static String status(Context c, Step s, String mounts) {
        boolean want = wanted(c, s);
        if (s.kind == RUNTIME) return want ? "On" : "Off";
        String r = record(s.id);
        if (s.kind == MAPSKIN) {
            boolean off = r.equals("off");
            if (!want && !off) return "Turned off: restart to apply";
            if (want && off) return "Turned on: restart to apply";
            return (String) DevMenu.mapSkinState(r)[0];
        }
        if (needsApply(c, s)) return want ? "Turned on: apply to rebuild" : "Turned off: apply to rebuild";
        if (r.equals("off")) return restartPending(s.id) ? "Off after the restart" : "Off";
        if (r.equals("applied") && restartPending(s.id)) return "On after the restart";
        int i = DevMenu.patchIndex(s.id);
        return i < 0 ? r : (String) DevMenu.patchState(i, mounts)[0];
    }

    /**
     * Turns one change on or off. A LivePatch step only writes its switch here (apply() rebuilds); the map skin's
     * switch applies at the next boot; the NAV / MEDIA keys at once. Returns null when done, else why not.
     */
    public static String set(Step s, boolean on) {
        String cmd;
        if (s.kind == RUNTIME) {
            cmd = "settings put global " + HARDKEYS + " " + (on ? "1" : "0");
        } else if (s.kind == MAPSKIN) {
            // On again: clear an "off" or "crashed" record (the crash guard turns it off again if the navigation
            // keeps failing) and start the service so the copy is ready for the restart.
            cmd = on ? "rm -f " + MAP_OFF + "; case \"$(cat " + REC_DIR + "/navimap 2>/dev/null)\" in off|crashed) rm -f "
                    + REC_DIR + "/navimap ;; esac; " + NEMESIS + " service start " + PKG + "/navimap >/dev/null 2>&1; " + touchRestart(s.id)
                    : "mkdir -p " + DIR + "/naviskin && chmod 755 " + DIR + "/naviskin && echo off > " + MAP_OFF + " && chmod 644 " + MAP_OFF
                    + " && " + touchRestart(s.id);
        } else {
            cmd = on ? "rm -f " + OFF_DIR + "/" + s.id
                    : "mkdir -p " + OFF_DIR + " && chmod 755 " + OFF_DIR + " && echo off > " + OFF_DIR + "/" + s.id
                    + " && chmod 644 " + OFF_DIR + "/" + s.id;
        }
        String r = DevMenu.root(cmd, 20000);
        return r.startsWith("Ran through") ? null : r;
    }

    /** Adds ids to the changed-since-boot list (a list from before this boot is dropped first). */
    private static String touchRestart(String ids) {
        String keep = restartPending() ? "" : "rm -f " + RESTART + "; ";
        return keep + "mkdir -p " + OFF_DIR + " && chmod 755 " + OFF_DIR + " && echo \"" + ids + "\" >> " + RESTART + " && chmod 644 " + RESTART;
    }

    /**
     * Rebuilds ccNC's LivePatch files with the switches as they are now (nemesis livepatch repair: every output of the
     * package rebuilt by its tools, no cache). Takes a few minutes; run it off the main thread. The patched files the car
     * runs now stay mounted until the restart. Returns null when done, else why not.
     */
    public static String apply(Context c) {
        StringBuilder ids = new StringBuilder();
        for (Step s : STEPS) if (needsApply(c, s)) ids.append(ids.length() > 0 ? " " : "").append(s.id);
        String cmd = "case \"$(" + NEMESIS + " queue list 2>/dev/null)\" in *\" running \"*) echo \"NEMESIS is busy installing; try again when it's done\"; exit 3 ;; esac; "
                + NEMESIS + " livepatch repair " + PKG + " || exit 1; " + touchRestart(ids.toString());
        String r = DevMenu.root(cmd, 20 * 60 * 1000L);
        return r.startsWith("Ran through") ? null : r;
    }

    /** Restarts the head unit (NEMESIS root, as the developer menu's Reboot). Returns only if it didn't work. */
    public static String restart() {
        return DevMenu.root("setprop sys.powerctl reboot", 15000);
    }

    /** /proc/mounts, for {@link #status}. */
    public static String mounts() { return DevMenu.readAll("/proc/mounts"); }
}
