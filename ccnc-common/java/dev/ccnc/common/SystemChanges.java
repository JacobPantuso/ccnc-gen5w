package dev.ccnc.common;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.File;

/**
 * The changes ccNC makes to the car's own software, each of which the owner can turn off in ccNC Setup
 * (General > ccNC System Changes). Every one defaults to on.
 *
 *   LivePatch steps   /data/ccnc/lp-off/<step> exists = off. The step's tool (bin/lp-ccnc, lp-welcome, lp-rearcam, lp-valet)
 *                     then passes the file through stock and records "off" in /data/ccnc/livepatch/<step>. A change
 *                     takes effect when NEMESIS rebuilds the package's files ({@link #apply}: nemesis livepatch repair,
 *                     which never takes a cached result) and the head unit restarts.
 *   NAV / MEDIA / SETUP keys  not a patch: Settings.Global ccnc_hardkeys = 0 (HardKeyReceiver). At once.
 *   Call screen       not a patch: Settings.Global ccnc_callscreen = 0 (ccNC Home's CallOverlay). At once.
 *   ccNC Voice        its own NEMESIS package (ccnc.voice, which depends on ccNC), with the voice button's LivePatch
 *                     step (voicekey: the stock voice app stops answering the button; ccNC Home's VoiceKey opens ccNC
 *                     Voice while its record says applied). Off = uninstalled: the switch runs `nemesis uninstall
 *                     ccnc.voice`, which takes the app, the files and the patch out; the patch at the restart, which
 *                     Setup then asks for. On = installed; the switch can't install it (the NEMESIS Store does).
 * /data/ccnc belongs to root, so the writes go through NEMESIS root ({@link DevMenu#root}).
 * The HMG-API mod ({@link Backend#hmgapi}) makes the LivePatch steps' changes with hooks instead (the mod's hooks.jar):
 * nothing is rebuilt and no restart is needed. Each hook reads its switch, Settings.Global ccnc_change_<step> ("0" =
 * off, anything else or nothing = on), each time it acts, so a switch takes effect the next time that screen comes.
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
    static final String VOICE_PKG = "dev.ccnc.voice";
    static final String CAMERA_PKG = "dev.ccnc.camera";
    static final String NEMESIS = "/system/xbin/nemesis";

    public static final int LIVEPATCH = 0, RUNTIME = 2, PACKAGE = 3;
    /** ccNC Voice's NEMESIS package: installed while NEMESIS keeps its folder. */
    static final String VOICE_ID = "ccnc.voice";
    static final String VOICE_DIR = "/data/nemesis/apps/" + VOICE_ID;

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
            new Step("hardkeys", RUNTIME, "NAV, MEDIA, SETUP Open ccNC Apps",
                    "Turning this off will open the stock Gen5W apps.",
                    "Turn this on to open ccNC Navigation, ccNC Media and ccNC Settings."),
            new Step("voice", PACKAGE, "ccNC Voice",
                    "Turning this off will uninstall ccNC Voice.",
                    "Install ccNC Voice from the NEMESIS Store."),
            new Step("callscreen", RUNTIME, "ccNC Call Screen",
                    "Turning this off will use the stock Gen5W call screens.",
                    "Turn this on to use ccNC's call screens for Bluetooth calls."),
            new Step("volume", LIVEPATCH, "ccNC Volume Bar",
                    "Turning this off will use the stock Gen5W volume strip.",
                    "Turn this on to use ccNC's volume bar."),
            new Step("sideosd", LIVEPATCH, "Hide Side Popups",
                    "Turning this off will show the stock Gen5W popups on the right-hand screen.",
                    "Turn this on to hide the popups on the right-hand screen."),
            new Step("callpopup", LIVEPATCH, "ccNC Incoming Calls",
                    "Use the original window priority for incoming calls.",
                    "Keep the phone popup behind ccNC during incoming calls."),
            new Step("usbfiles", LIVEPATCH, "ccNC USB Messages",
                    "Turning this off will use the stock \"No supported files\" popup.",
                    "Turn this on to use ccNC's popup for USB sticks."),
            new Step("lowbattery", LIVEPATCH, Backend.hmgapi() ? "ccNC EV Warning Style" : "ccNC Low Battery Popup",
                    Backend.hmgapi() ? "Use factory styling for new EV warnings." : "Turning this off will use the stock Gen5W low battery popup.",
                    Backend.hmgapi() ? "Style low battery, charging fault and climate warnings." : "Turn this on to use ccNC's low battery popup."),
            new Step("consent", LIVEPATCH, "ccNC Start-Up Profile Chooser",
                    "Turning this off will use the stock Gen5W start-up screen.",
                    "Turn this on to use ccNC's profile chooser."),
            new Step("welcome", LIVEPATCH, "ccNC Start-Up Video",
                    "Turning this off will play the stock welcome video.",
                    "Turn this on to play ccNC's welcome video."),
            new Step("rearcam", LIVEPATCH, "Stock Camera App Restyle",
                    "Turning this off will use the stock camera buttons and car pictures.",
                    "Turn this on to use ccNC's camera buttons and your car colour."),
            new Step("camview", LIVEPATCH, "ccNC Camera",
                    "Turning this off will show the stock camera screen.",
                    "Turn this on to use ccNC Camera in P, R and D."),
            new Step("valet", LIVEPATCH, "ccNC Valet Screen",
                    Backend.hmgapi() ? "Use factory colours next time Valet Mode opens." : "Turning this off will use the stock Valet Mode screen and keypads.",
                    Backend.hmgapi() ? "Style the factory lock screen next time Valet Mode opens." : "Turn this on to use ccNC's Valet Mode screen and keypads."),
    };

    /**
     * The car colour in the camera screens' car pictures (rearcam step): /data/ccnc/rearcam/paint holds one of
     * PAINT_IDS (none = stock); bin/lp-rearcam reads it and records what it built in /data/ccnc/livepatch/rearcam.paint.
     * Like a switch, a change takes effect when the files are rebuilt ({@link #apply}) and the head unit restarts.
     */
    public static final String[] PAINT_IDS = {"stock", "black", "grey", "silver", "red", "blue", "teal", "green", "gold"};
    public static final String[] PAINT_LABELS = {"White (Stock)", "Black", "Grey", "Silver", "Red", "Blue", "Teal", "Green", "Gold"};
    static final String PAINT_FILE = DIR + "/rearcam/paint";

    /** The colour the owner picked (an index into PAINT_IDS; 0 = stock). */
    public static int paintWanted() {
        String r = DevMenu.read(PAINT_FILE);
        return paintIndex(r == null ? "" : r.trim());
    }

    /** The colour in the camera app's files now (as last built), an index into PAINT_IDS. */
    static int paintBuilt() { return paintIndex(record("rearcam.paint")); }

    private static int paintIndex(String id) {
        for (int i = 0; i < PAINT_IDS.length; i++) if (PAINT_IDS[i].equals(id)) return i;
        return 0;
    }

    /** Saves the colour choice (NEMESIS root); {@link #apply} builds it. Returns null when done, else why not. */
    public static String setPaint(int i) {
        String id = i > 0 && i < PAINT_IDS.length ? PAINT_IDS[i] : "stock";
        String cmd = id.equals("stock") ? "rm -f " + PAINT_FILE
                : "mkdir -p " + DIR + "/rearcam && chmod 755 " + DIR + "/rearcam && echo " + id + " > " + PAINT_FILE
                + " && chmod 644 " + PAINT_FILE;
        String r = DevMenu.root(cmd, 20000);
        return r.startsWith("Ran through") ? null : r;
    }

    public static Step step(String id) {
        for (Step s : STEPS) if (s.id.equals(id)) return s;
        return null;
    }

    /** Advertise only changes this backend can deliver. New LivePatch steps
     * need a corresponding provider before appearing on HMG-API. */
    public static boolean available(Step s) {
        if (!Backend.hmgapi()) return true;
        if (s.kind != LIVEPATCH) return s.kind == RUNTIME;
        return "valet".equals(s.id) || "volume".equals(s.id) || "sideosd".equals(s.id)
                || "callpopup".equals(s.id) || "usbfiles".equals(s.id) || "lowbattery".equals(s.id) || "consent".equals(s.id) || "welcome".equals(s.id);
    }

    /** The HMG-API mod's switch for a LivePatch step's hook (Settings.Global; "0" = off). Read by the mod's hooks.jar. */
    public static String hookKey(String id) { return "ccnc_change_" + id; }

    private static boolean hooks(Step s) { return s.kind == LIVEPATCH && Backend.hmgapi(); }


    /** The Settings.Global key of a RUNTIME step: "0" = off, anything else (or nothing) = on. */
    private static String runtimeKey(String id) {
        return id.equals("callscreen") ? CALLSCREEN : HARDKEYS;
    }

    /** ccNC Home: the steering wheel voice button opens ccNC Voice: ccNC Voice's voicekey step's patch went in (the
     *  stock voice app no longer answers the button). Its record is written when the files are built (and removed by
     *  Voice's uninstall), so after a change it is ahead of the running car until the restart. */
    public static boolean live(String id) {
        if (Backend.hmgapi()) return false;
        long boot = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        return "applied".equals(record(id)) && new File(REC_DIR, id).lastModified() < boot;
    }

    public static boolean voiceKeyOn() { return !Backend.hmgapi() && "applied".equals(record("voicekey")); }

    /** Setup lists this change (ccNC Voice only where it's installed or can be; ccNC Camera's only with it). */
    public static boolean offered(Context c, Step s) {
        if (!available(s)) return false;
        // ccNC Voice: not installed, only where it can be (NEMESIS's storage on /oem_data, which its package needs)
        if (s.id.equals("voice")) return voiceInstalled() || mounts().contains(" /data/nemesis/storage ");
        if (!s.id.equals("camview")) return true;
        try { return c.getPackageManager().getApplicationInfo(CAMERA_PKG, 0) != null; }
        catch (Throwable t) { return false; }
    }

    /** ccNC Home: draw ccNC's call screen. A setting that can't be read counts as off (the stock screens show). */
    public static boolean callScreenOn(Context c) {
        try { return !"0".equals(Settings.Global.getString(c.getContentResolver(), CALLSCREEN)); }
        catch (Throwable t) { return false; }
    }

    /** What the owner asked for (on unless turned off; ccNC Camera starts off on a new install, pre.sh). */
    public static boolean wanted(Context c, Step s) {
        if (s.kind == RUNTIME || hooks(s)) {
            try { return !"0".equals(Settings.Global.getString(c.getContentResolver(), hooks(s) ? hookKey(s.id) : runtimeKey(s.id))); }
            catch (Throwable t) { return true; }
        }
        if (s.kind == PACKAGE) return voiceInstalled();
        return !new File(OFF_DIR + "/" + s.id).exists();
    }

    /** The step's own record (/data/ccnc/livepatch/<step>), "" when there is none. */
    public static String record(String id) {
        String r = DevMenu.read(REC_DIR + "/" + id);
        return r == null ? "" : r.trim();
    }

    /**
     * ccNC Home: the volume step is turned off and was rebuilt that way, so the stock strip is back and ccNC's bar stays out.
     * The HMG-API mod: ccNC's bar shows only while the mod's volume hook is in system_server (it sets {@link #VOLUME_HOOK})
     * and its switch is on; otherwise the stock strip is what shows, never both.
     */
    public static boolean volumeBarOff(Context c) {
        if (!Backend.hmgapi()) return "off".equals(record("volume"));
        return !"1".equals(StartupScreen.prop(VOLUME_HOOK)) || !wanted(c, step("volume"));
    }

    /**
     * The step's change is in effect: the NEMESIS package's step was applied; the HMG-API mod's hook is switched on (its
     * hook acts as soon as its app runs).
     */
    public static boolean active(Context c, String id) {
        Step s = step(id);
        if (s != null && hooks(s)) return wanted(c, s);
        return "applied".equals(record(id));
    }

    /** Set to 1 by the HMG-API mod's hooks.jar in system_server once its volume strip hook is in. */
    public static final String VOLUME_HOOK = "sys.ccnc.volume_hook";

    /** ccNC Voice's package is installed (NEMESIS keeps its folder until it's uninstalled). */
    public static boolean voiceInstalled() { return new File(VOICE_DIR).isDirectory(); }


    /**
     * ccNC Camera draws in its own window over the stock camera screen (since 2.1.1.2): the package has no camview
     * patch and records "window" for it (scripts/post.sh). Off as soon as the owner switches ccNC Camera off.
     */
    public static boolean cameraWindow() {
        return cameraWindowInstalled() && !new File(OFF_DIR + "/camview").exists();
    }

    /** The package installed ccNC Camera as a window (switched on or off): its service runs and reads the switch. */
    public static boolean cameraWindowInstalled() { return "window".equals(record("camview")); }

    /** A LivePatch step whose files don't match what the owner asked for yet: {@link #apply} rebuilds them. */
    public static boolean needsApply(Context c, Step s) {
        if (s.kind != LIVEPATCH || hooks(s)) return false;
        String r = record(s.id);
        if (s.id.equals("camview") && r.equals("window")) return false;   // a window, not files: the switch acts at once
        boolean want = wanted(c, s);
        if (want && s.id.equals("rearcam") && (r.equals("applied") || r.equals("unsupported"))
                && paintWanted() != paintBuilt()) return true;   // another car colour picked
        if (want) return r.equals("off");
        if (r.equals("applied") || r.equals("error")) return true;
        // Switched off with "unsupported" (installs before 2.0.9 could record that for a working step) or no record:
        // rebuild when the step's file exists, so the switch takes effect; the rebuild runs the step's tool, which records
        // "off" (one extra rebuild for a step that really didn't fit). A missing file never runs a tool, so never asks.
        // (Not /proc/mounts: a folder another package adds a file to is "farmed", with no mount on each file.)
        String path = DevMenu.patchTarget(s.id);
        return !r.equals("off") && path != null && new File(path).exists();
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
        boolean want = wanted(c, s);
        if (s.kind == PACKAGE && !want && restartPending(s.id)) return later;   // uninstalled: the patch goes at the restart
        if (s.kind == RUNTIME || hooks(s) || s.kind == PACKAGE) return want ? s.whenOn : s.whenOff;
        String r = record(s.id);
        if (s.id.equals("camview") && r.equals("window")) return want ? s.whenOn : s.whenOff;   // acts at once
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
     * Turns one change on or off. A LivePatch step only writes its switch here (apply() rebuilds); the NAV / MEDIA / SETUP
     * keys apply at once. Returns null when done, else why not.
     */
    public static String set(Step s, boolean on) {
        if (!available(s)) return "Unavailable on this system";
        String cmd;
        if (s.kind == PACKAGE) {   // ccNC Voice: off uninstalls it, the voice button's patch with it
            if (on) return s.whenOff;   // the switch can't install it
            // As a NEMESIS job (NEMESIS_JOB set): the patch's file stays as it is until the restart (outside a job
            // NEMESIS would swap it at once, with ccNC Home still holding the button), and NEMESIS only notes the
            // restart (queue/reboot.req) instead of counting it down: Setup asks for it. That note is removed unless
            // one was already waiting (as ccNC Home's ThemeVideo does).
            String req = "/data/nemesis/queue/reboot.req";
            String busy = "case \"$(" + NEMESIS + " queue list 2>/dev/null)\" in *\" running \"*|*\" queued \"*) ";
            cmd = busy + "echo \"NEMESIS is busy installing; try again when it's done\"; exit 3 ;; esac; "
                    + "had=0; [ -f " + req + " ] && had=1; "
                    // its language packs first (ccnc.voice.fr: files only): NEMESIS won't uninstall what they depend on
                    + "for p in " + VOICE_DIR + ".*; do [ -d \"$p\" ] || continue; NEMESIS_JOB=" + VOICE_ID + " " + NEMESIS
                    + " uninstall \"${p##*/}\" || exit $?; done; "
                    + "NEMESIS_JOB=" + VOICE_ID + " " + NEMESIS + " uninstall " + VOICE_ID + " || exit $?; "
                    + "[ $had = 0 ] && " + busy + "had=1 ;; esac; [ $had = 0 ] && rm -f " + req + "; "
                    + touchRestart(s.id);
            String r = DevMenu.rootOnce(cmd, 5 * 60 * 1000L);
            return r.startsWith("Ran through") ? null : r;
        }
        if (s.kind == RUNTIME || hooks(s)) {
            cmd = "settings put global " + (hooks(s) ? hookKey(s.id) : runtimeKey(s.id)) + " " + (on ? "1" : "0");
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
