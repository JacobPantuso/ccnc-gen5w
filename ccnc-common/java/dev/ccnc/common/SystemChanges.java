package dev.ccnc.common;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.File;

/**
 * The changes ccNC makes to the car's own software, each of which the owner can turn off in ccNC Setup
 * (General > ccNC System Changes). Every one defaults to on.
 *
 *   LivePatch steps   /data/ccnc/lp-off/<step> exists = off. The step's tool (bin/lp-ccnc, lp-welcome)
 *                     then passes the file through stock and records "off" in /data/ccnc/livepatch/<step>. A change
 *                     takes effect when NEMESIS rebuilds the package's files ({@link #apply}: nemesis livepatch repair,
 *                     which never takes a cached result) and the head unit restarts.
 *   NAV / MEDIA keys  not a patch: Settings.Global ccnc_hardkeys = 0 (HardKeyReceiver). At once.
 *   Call screen       not a patch: Settings.Global ccnc_callscreen = 0 (ccNC Home's CallOverlay). At once.
 * /data/ccnc belongs to root, so the writes go through NEMESIS root ({@link DevMenu#root}).
 * The HMG-API mod ({@link Backend#hmgapi}) has no LivePatch steps yet (they wait for HMG-API hook points): those
 * switches aren't listed in Setup and can't be changed ({@link #available}); the runtime ones work as in the package.
 */
public final class SystemChanges {
    private SystemChanges() {}

    public static final String PKG = "ccnc.gen5w";
    static final String DIR = "/data/ccnc";
    public static final String OFF_DIR = DIR + "/lp-off";
    static final String REC_DIR = DIR + "/livepatch";
    /** The steps changed since the last restart (" id id "), written when a change is applied. */
    static final String RESTART = OFF_DIR + "/.restart";
    static final String HARDKEYS = "ccnc_hardkeys";
    static final String CALLSCREEN = "ccnc_callscreen";
    static final String NEMESIS = "/system/xbin/nemesis";

    public static final int LIVEPATCH = 0, RUNTIME = 2;

    public static final class Step {
        public final String id, title;
        /** Setup's caption while the change is on (what turning it off does), and while it's off. */
        final String whenOn, whenOff;
        public final int kind;
        Step(String id, int kind, String title, String whenOn, String whenOff) {
            this.id = id; this.kind = kind; this.title = title; this.whenOn = whenOn; this.whenOff = whenOff;
        }
    }

    /** In the order Setup lists them. ids are the LivePatch step names (DevMenu.PATCHES, scripts/common.sh STEPS). */
    public static final Step[] STEPS = {
            new Step("climate", LIVEPATCH, "Climate Buttons Open ccNC Climate",
                    "Turning this off will use the stock Gen5W climate screens.",
                    "Turn this on to open ccNC Climate with the car's climate buttons."),
            new Step("hardkeys", RUNTIME, "NAV and MEDIA Keys Open ccNC Apps",
                    "Turning this off will open the stock Gen5W apps.",
                    "Turn this on to open ccNC Navigation and ccNC Media."),
            new Step("callscreen", RUNTIME, "ccNC Call Screen",
                    "Turning this off will use the stock Gen5W call screens.",
                    "Turn this on to use ccNC's call screens for Bluetooth calls."),
            new Step("volume", LIVEPATCH, "ccNC Volume Bar",
                    "Turning this off will use the stock Gen5W volume strip.",
                    "Turn this on to use ccNC's volume bar."),
            new Step("sideosd", LIVEPATCH, "Hide Side Popups",
                    "Turning this off will show the stock Gen5W popups on the right-hand screen.",
                    "Turn this on to hide the popups on the right-hand screen."),
            new Step("usbfiles", LIVEPATCH, "ccNC USB Messages",
                    "Turning this off will use the stock \"No supported files\" popup.",
                    "Turn this on to use ccNC's popup for USB sticks."),
            new Step("consent", LIVEPATCH, "ccNC Start-Up Profile Chooser",
                    "Turning this off will use the stock Gen5W start-up screen.",
                    "Turn this on to use ccNC's profile chooser."),
            new Step("welcome", LIVEPATCH, "ccNC Start-Up Video",
                    "Turning this off will play the stock welcome video.",
                    "Turn this on to play ccNC's welcome video."),
    };

    public static Step step(String id) {
        for (Step s : STEPS) if (s.id.equals(id)) return s;
        return null;
    }

    /** The change can be made with the way ccNC is installed (the HMG-API mod has no LivePatch steps yet). */
    public static boolean available(Step s) { return s.kind == RUNTIME || !Backend.hmgapi(); }

    static final String NOT_IN_MOD = "Not available with HMG-API yet.";

    /** The Settings.Global key of a RUNTIME step: "0" = off, anything else (or nothing) = on. */
    private static String runtimeKey(String id) { return id.equals("callscreen") ? CALLSCREEN : HARDKEYS; }

    /** ccNC Home: draw ccNC's call screen. A setting that can't be read counts as off (the stock screens show). */
    public static boolean callScreenOn(Context c) {
        try { return !"0".equals(Settings.Global.getString(c.getContentResolver(), CALLSCREEN)); }
        catch (Throwable t) { return false; }
    }

    /** What the owner asked for (on unless turned off). */
    public static boolean wanted(Context c, Step s) {
        if (s.kind == RUNTIME) {
            try { return !"0".equals(Settings.Global.getString(c.getContentResolver(), runtimeKey(s.id))); }
            catch (Throwable t) { return true; }
        }
        return !new File(OFF_DIR + "/" + s.id).exists();
    }

    /** The step's own record (/data/ccnc/livepatch/<step>), "" when there is none. */
    public static String record(String id) {
        String r = DevMenu.read(REC_DIR + "/" + id);
        return r == null ? "" : r.trim();
    }

    /** ccNC Home: the volume step is turned off and was rebuilt that way, so the stock strip is back and ccNC's bar stays out. */
    public static boolean volumeBarOff() { return Backend.hmgapi() || "off".equals(record("volume")); }

    /** A LivePatch step whose files don't match what the owner asked for yet: {@link #apply} rebuilds them. */
    public static boolean needsApply(Context c, Step s) {
        if (s.kind != LIVEPATCH || !available(s)) return false;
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

    /** Something is waiting for a restart (a rebuild first, when {@link #anyNeedsApply}). */
    public static boolean pending(Context c) { return anyNeedsApply(c) || restartPending(); }

    /** The one line under a step's switch: what the switch does, unless the car's state needs saying instead. */
    public static String caption(Context c, Step s, String mounts) {
        final String later = "Takes effect after a restart.";
        if (!available(s)) return NOT_IN_MOD;
        boolean want = wanted(c, s);
        if (s.kind == RUNTIME) return want ? s.whenOn : s.whenOff;
        String r = record(s.id);
        if (needsApply(c, s)) return later;
        if (s.kind == LIVEPATCH && restartPending(s.id) && (r.equals("off") || r.equals("applied"))) return later;
        if (r.equals("off")) return s.whenOff;
        int i = DevMenu.patchIndex(s.id);
        String st = i < 0 ? r : (String) DevMenu.patchState(i, mounts)[0];
        if (st.startsWith("Active")) return s.whenOn;
        if (st.endsWith("restart to apply")) return later;
        return st.equals("Off") ? "Not installed." : st + ".";
    }

    /**
     * Turns one change on or off. A LivePatch step only writes its switch here (apply() rebuilds); the NAV / MEDIA
     * keys apply at once. Returns null when done, else why not.
     */
    public static String set(Step s, boolean on) {
        if (!available(s)) return NOT_IN_MOD;
        String cmd;
        if (s.kind == RUNTIME) {
            cmd = "settings put global " + runtimeKey(s.id) + " " + (on ? "1" : "0");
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

    /** /proc/mounts, for {@link #caption}. */
    public static String mounts() { return DevMenu.readAll("/proc/mounts"); }
}
