package dev.ccnc.settings.sections;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

import dev.ccnc.common.QuickCar;
import dev.ccnc.common.ThemePacks;
import dev.ccnc.common.Themes;
import dev.ccnc.settings.api.Car;
import dev.ccnc.settings.api.Demo;
import dev.ccnc.settings.api.Scontrol;
import dev.ccnc.settings.api.Sys;

/**
 * The car settings a ccNC Automation routine can change: "auto.list" says which of them this car has (with their
 * choices and present values), "auto.set" changes one. Both arrive at VoiceReceiver (only from ccNC apps) with a
 * ResultReceiver in "answer": the broadcast itself ends at once, since these wait seconds for the stock apps and a
 * waiting receiver would hold up the unit's other broadcasts.
 *
 * Only what is named here can be changed, and only through the same writers as ccNC Settings' own pages. A routine runs
 * with nobody looking, so left out on purpose: driver assistance and its warnings, drive modes and regeneration, door
 * locks and keys, alarms and occupant alerts, defogging, exterior driving lights, and everything that moves a seat or the
 * steering wheel.
 *
 * Ids: "usm:" / "ev:" + the stock tables' key (VehicleSectionUsm), "snd:" + a Sound smart-control key, "hud:",
 * "disp:", "sound:", "theme:" + a name. Values are ints; a theme's is its id's hashCode.
 */
final class AutoSettings {
    private AutoSettings() { }

    private static final String TAG = "ccncSetup";
    static final int SWITCH = 0, OPTIONS = 1, LEVEL = 2, ACTION = 3;
    /** Automation's step pages. */
    private static final String CLIMATE = "climate", SEATS = "seats", SOUND = "sound", DISPLAY = "display", HUD = "hud",
            LIGHTS = "lights", VEHICLE = "vehicle", EV = "ev";
    /** Answers of set(): done, and why not. */
    static final String OK = "", MISSING = "missing", REFUSED = "refused", CAR_OFF = "car_off", SILENT = "silent";

    /** The stock Vehicle Settings items a routine may change: key, page, name. */
    static final Object[][] USM = {
            {30451, HUD, "Head-Up Display"},
            {10452, HUD, "HUD Mode"},
            {30466, HUD, "HUD Turn by Turn"},
            {30471, HUD, "HUD Media Info"},
            {10474, HUD, "HUD Number Size"},
            {10478, HUD, "HUD Speed Color"},
            {30482, HUD, "HUD Sports Display"},
            {10753, LIGHTS, "Ambient Light Color"},
            {30780, LIGHTS, "Ambient Light by Drive Mode"},
            {30781, LIGHTS, "Dim Ambient Light in the Dark"},
            {30783, LIGHTS, "Sync Ambient Light with Speed"},
            {30800, LIGHTS, "Headlight Delay"},
            {10502, DISPLAY, "Cluster Theme"},
            {10508, DISPLAY, "Cluster 3D Effect"},
            {30503, DISPLAY, "Cluster Theme by Drive Mode"},
            {30527, DISPLAY, "Cluster Wiper and Lights Display"},
            {30533, SOUND, "Welcome Sound"},
            {10400, SOUND, "Active Sound Design"},
            {30445, SOUND, "Active Noise Control"},
            {30602, CLIMATE, "Recirculate When Washing Window"},
            {30605, CLIMATE, "Recirculate in Tunnels"},
            {30609, CLIMATE, "Smart Ventilation"},
            {30611, CLIMATE, "Scheduled Ventilation"},
            {30616, CLIMATE, "After-Blow"},
            {30617, CLIMATE, "Rear Climate Lock"},
            {30619, CLIMATE, "Climate Eco Mode"},
            {30707, SEATS, "Auto Seat Heat and Ventilation"},
            {30708, SEATS, "Auto Steering Wheel Heat"},
            {30869, VEHICLE, "Power Liftgate"},
            {30870, VEHICLE, "Smart Liftgate"},
            {10876, VEHICLE, "Liftgate Opening Height"},
            {10873, VEHICLE, "Liftgate Opening Speed"},
            {30862, VEHICLE, "Horn Feedback"},
            {30953, VEHICLE, "Auto Rear Wiper"},
            {30957, VEHICLE, "Front Wireless Charging"},
            {30958, VEHICLE, "Rear Wireless Charging"},
            {30968, VEHICLE, "Wireless Charging"},
    };

    /** The stock EV app's: 40012 / 40013 are the charge limits (EvSection.writeLimit). */
    static final Object[][] EVS = {
            {40012, EV, "DC Charge Limit"},
            {40013, EV, "AC Charge Limit"},
            {10002, EV, "AC Charging Current"},
            {10007, EV, "Charging Connector Lock"},
            {10008, EV, "Charging Voice Prompts"},
            {30003, EV, "Battery Conditioning Mode"},
            {30004, EV, "Winter Mode"},
    };

    /** Guidance volumes, without the driver assistance and cluster warnings. */
    static final Object[][] VOLUMES = {
            {0x4b7, "Navigation Guidance Volume"},
            {0x4b9, "Navigation Alerts Volume"},
            {0x4b3, "Ringtone Volume"},
            {0x4b5, "Voice Prompts Volume"},
            {0x4b4, "Voice Recognition Volume"},
            {0x4b2, "Beep Volume"},
    };

    private static final int K_CLUSTER = 12056;

    static final class Item {
        String id, group, label;
        int kind, min, max, step = 1, now = Integer.MIN_VALUE;
        String unit = "";
        final List<Integer> values = new ArrayList<Integer>();
        final List<String> names = new ArrayList<String>();

        Item(String id, String group, String label, int kind) { this.id = id; this.group = group; this.label = label; this.kind = kind; }
        Item range(int min, int max, int step) { this.min = min; this.max = max; this.step = step; return this; }
        Item now(int v) { now = v; return this; }
        void option(int value, String name) { values.add(value); names.add(name); }

        /** Whether a routine may send this value. */
        boolean takes(int v) {
            if (kind == SWITCH) return v == 0 || v == 1;
            if (kind == OPTIONS) return values.contains(v);
            return kind == ACTION || v >= min && v <= max;
        }

        Bundle bundle() {
            Bundle b = new Bundle();
            b.putString("id", id); b.putString("group", group); b.putString("label", label); b.putString("unit", unit);
            b.putInt("kind", kind); b.putInt("min", min); b.putInt("max", max); b.putInt("step", step); b.putInt("now", now);
            int[] v = new int[values.size()];
            for (int i = 0; i < v.length; i++) v[i] = values.get(i);
            b.putIntArray("values", v);
            b.putStringArray("names", names.toArray(new String[0]));
            return b;
        }
    }

    /** Whether the command is one of these. */
    static boolean mine(String cmd) { return cmd.equals("auto.list") || cmd.equals("auto.set"); }

    /** Carries the command out on a thread of its own and sends the answer to the ResultReceiver in the intent. */
    static void handle(Context c, final Intent i) {
        final Context app = c.getApplicationContext();
        final ResultReceiver to = (ResultReceiver) i.getParcelableExtra("answer");
        new Thread(new Runnable() { @Override public void run() {
            Bundle out = new Bundle();
            int code = VoiceReceiver.FAILED;
            try {
                if ("auto.list".equals(i.getStringExtra("cmd"))) {
                    ArrayList<Bundle> l = new ArrayList<Bundle>();
                    for (Item x : list(app)) l.add(x.bundle());
                    Log.i(TAG, "auto: " + l.size() + " settings offered");
                    out.putParcelableArrayList("items", l);
                    code = VoiceReceiver.DONE;
                } else {
                    String id = String.valueOf(i.getStringExtra("id"));
                    int v = i.getIntExtra("value", Integer.MIN_VALUE);
                    String why = set(app, id, v);
                    Log.i(TAG, "auto: " + id + " = " + v + " " + (why.equals(OK) ? "done" : why));
                    out.putString("why", why);
                    code = why.equals(OK) ? VoiceReceiver.DONE : VoiceReceiver.FAILED;
                }
            } catch (Throwable t) { Log.w(TAG, "auto command failed", t); out.putString("why", REFUSED); }
            if (to != null) try { to.send(code, out); } catch (Throwable t) { Log.w(TAG, "auto answer", t); }
        } }, "ccncSetupAuto").start();
    }

    // ---- what this car has ----

    /** Waits a few seconds for the stock apps the first time. Not on the UI thread. */
    static List<Item> list(Context c) {
        VehicleSectionUsm u = VehicleSectionUsm.get(c), e = VehicleSectionUsm.ev(c);
        Scontrol snd = sound(c), th = theme(c);
        // all are asked first, so their waits overlap
        e.prefetch(e.menus());
        for (Object[] v : VOLUMES) snd.prefetch((Integer) v[0]);
        th.prefetch(K_CLUSTER);
        u.prepare();
        e.prepare();
        if (!snd.anyAnswer()) snd.await(1200);

        List<Item> out = new ArrayList<Item>();
        display(c, out);
        for (int k = 0; k < NAMED.length; k++) { Item x = named(c, NAMED[k]); if (x != null) out.add(x); }
        for (Object[] v : VOLUMES) { Item x = volume(snd, v); if (x != null) out.add(x); }
        boolean cluster = false;
        for (Item x : out) if (x.id.equals("theme:cluster")) cluster = true;
        boolean rear = u.known(30958) >= 0, only = u.known(30968) >= 0;
        for (Object[] r : USM) {
            int k = (Integer) r[0];
            // the same setting under two keys: once
            if (k == 10502 && cluster || k == 30968 && rear || k == 30957 && only && !rear) continue;
            Item x = table(c, u, "usm:", r);
            if (x != null) out.add(x);
        }
        for (Object[] r : EVS) { Item x = table(c, e, "ev:", r); if (x != null) out.add(x); }
        return out;
    }

    private static Scontrol sound(Context c) { return Scontrol.of(c, "com.android.soundsettings", 10); }
    private static Scontrol theme(Context c) { return Scontrol.of(c, "com.android.themesettings", 15); }
    private static Object usm(Context c) { return Car.manager(c, "com.hkmc.usm.USMManager"); }
    private static Object audio(Context c) { return Car.manager(c, "com.hkmc.media.MicomAudioManager"); }
    private static Object bluelight(Context c) { return Car.manager(c, "com.hkmc.bluelight.BluelightManager"); }

    /** Display Off and brightness: every unit has them. */
    private static void display(Context c, List<Item> out) {
        for (String id : new String[]{"disp:brightness", "disp:auto", "disp:off"}) out.add(named(c, id));
    }

    /** The settings that aren't in a stock table, besides display()'s. */
    private static final String[] NAMED = {"disp:blue", "disp:blue_level", "theme:ccnc", "theme:accent", "theme:cluster",
            "hud:brightness", "hud:height", "hud:rotation", "sound:mute_nav", "sound:quiet", "sound:nav_call", "sound:nav_first"};

    /** One of them as this car has it, or null. */
    private static Item named(Context c, String id) {
        if (id.equals("disp:brightness")) {
            Item x = new Item(id, DISPLAY, "Screen Brightness", LEVEL).range(QuickCar.brightnessMin(c), 100, 5).now(QuickCar.brightness(c));
            x.unit = "%";
            return x;
        }
        if (id.equals("disp:auto")) return new Item(id, DISPLAY, "Auto Brightness", SWITCH).now(QuickCar.brightnessAuto(c) ? 1 : 0);
        if (id.equals("disp:off")) return new Item(id, DISPLAY, "Turn Off Display", ACTION);
        if (id.startsWith("disp:blue")) {
            Object b = bluelight(c);
            if (b == null || !DisplaySection.supportsBluelight(c)) return null;
            if (id.equals("disp:blue")) return new Item(id, DISPLAY, "Blue Light Filter", SWITCH).now(Car.getInt(b, "isEnable", 0));
            return new Item(id, DISPLAY, "Blue Light Filter Warmth", LEVEL)
                    .range(DisplaySection.levelOf("LEVEL1", 1), DisplaySection.levelOf("LEVEL9", 9), 1).now(Car.getInt(b, "getBluelightLevel", 5));
        }
        if (id.equals("theme:ccnc")) {
            Item x = new Item(id, DISPLAY, "ccNC Theme", OPTIONS).now(ThemeSection.homeString(c, "theme", "nebula").hashCode());
            for (String[] t : ThemeSection.themes(c, true)) x.option(t[0].hashCode(), t[1]);
            return x;
        }
        if (id.equals("theme:accent")) {
            Item x = new Item(id, DISPLAY, "ccNC Accent Color", OPTIONS).now(ThemeSection.homeInt(c, "accent"));
            for (int k = 0; k < Themes.ACCENTS.length; k++) x.option(Themes.ACCENTS[k], Themes.ACCENT_NAMES[k]);
            return x;
        }
        if (id.equals("theme:cluster")) {
            if (theme(c).value(K_CLUSTER) < 0 || !ThemeSection.clusterOffered(c)) return null;
            Item x = new Item(id, DISPLAY, "Cluster Theme", OPTIONS).now(theme(c).value(K_CLUSTER));
            int n = Car.getInt(usm(c), "getCluster_ThemeCount", 0);
            for (int k = 0; k < (n >= 1 && n <= 6 ? n : 3); k++) x.option(ThemeSection.CLUSTER[k], "Theme " + (char) ('A' + k));
            return x;
        }
        if (id.startsWith("hud:")) {
            if (Boolean.FALSE.equals(VehicleSectionUsm.get(c).menuSupported(3314))) return null;
            if (id.equals("hud:rotation")) {
                int r = HudPosition.rotation(c);
                return r == Integer.MIN_VALUE ? null : new Item(id, HUD, "HUD Rotation", LEVEL).range(-5, 5, 1).now(r);
            }
            boolean b = id.equals("hud:brightness");
            int v = HudPosition.level(c, b ? "getHUD_Brightness" : "getHUD_Height");
            return v <= 0 ? null : new Item(id, HUD, b ? "HUD Brightness" : "HUD Height", LEVEL).range(1, 20, 1).now(v);
        }
        if (id.equals("sound:quiet"))
            return Car.hasMethod(audio(c), "setRearSleepMode") ? new Item(id, SOUND, "Quiet Mode", SWITCH).now(QuickCar.quiet(c) ? 1 : 0) : null;
        if (id.startsWith("sound:")) {
            if (audio(c) == null || !SoundSection.guidanceSwitches()) return null;
            if (id.equals("sound:mute_nav")) return new Item(id, SOUND, "Mute Navigation Guidance", SWITCH).now(Sys.getInt(c, SoundSection.muteKey(c), 0));
            if (id.equals("sound:nav_call")) return new Item(id, SOUND, "Navigation During Calls", SWITCH).now(Car.getBool(audio(c), "getNaviDuringCall", true) ? 1 : 0);
            if (id.equals("sound:nav_first")) return new Item(id, SOUND, "Navigation Volume Priority", SWITCH)
                    .now(Car.getInt(audio(c), "getSoundPriority", 0) == SoundSection.NAVI_FIRST ? 1 : 0);
        }
        return null;
    }

    private static Item volume(Scontrol s, Object[] v) {
        int k = (Integer) v[0];
        return !s.has(k) ? null : new Item("snd:" + k, SOUND, (String) v[1], LEVEL).range(s.min(k, 0), s.max(k, 45), 1).now(s.value(k));
    }

    /** A stock table's item as this car has it, or null: not in the table, hidden by the stock app or without an answer. */
    private static Item table(Context c, VehicleSectionUsm u, String prefix, Object[] row) {
        int k = (Integer) row[0];
        boolean ev = prefix.equals("ev:");
        if (ev && k == 30004 && u.known(30003) >= 0) return null;   // Winter Mode does nothing beside Battery Conditioning
        VehicleSectionUsm.Node n = null;
        for (VehicleSectionUsm.Node m : u.menus()) {
            if (!ev && Boolean.FALSE.equals(u.menuSupported(m.minor))) continue;
            if ((n = find(m, k)) != null) break;
        }
        if (n == null || u.stockHides(n)) return null;
        if (ev && k >= 40000) {
            int now = EvSection.limitNow(c, k == EvSection.DC ? EvSection.TARGET_SOC_QUICK : EvSection.TARGET_SOC_SLOW);
            if (now < 0 || !EvSection.canWriteLimits(c)) return null;
            Item x = new Item(prefix + k, (String) row[1], (String) row[2], LEVEL).range(50, 100, 10).now(now);
            x.unit = "%";
            return x;
        }
        if (!u.leafOk(n)) return null;
        Item x = new Item(prefix + k, (String) row[1], (String) row[2], k >= 30000 ? SWITCH : OPTIONS).now(u.known(k));
        if (x.kind == OPTIONS) {
            for (VehicleSectionUsm.Node o : n.kids) if (o.key >= 20000 && o.key < 30000 && offered(k, o.key)) {
                if (x.names.contains(o.text)) return null;   // two options of one name (Cluster Theme per drive mode): no telling which
                x.option(o.key, o.text);
            }
            if (x.values.size() < 2) return null;
        }
        return x;
    }

    /** Colours the stock app ignores are left out, as ccNC Home's Ambient Light widget does (QuickAmbient). */
    static boolean offered(int group, int option) {
        if (group != CustomAmbient.COLOR_GROUP) return true;
        return option != 20811 && !(option >= 20754 && option <= 20760 && CustomAmbient.supported());
    }

    /** A radio group's key on a menu that only holds the group: Active Sound's menu and its setting are both 10400. */
    private static boolean menuOnly(VehicleSectionUsm.Node n) {
        if (n.key < 10000 || n.key >= 20000) return false;
        for (VehicleSectionUsm.Node k : n.kids) if (k.key == n.key) return true;
        return false;
    }

    private static VehicleSectionUsm.Node find(VehicleSectionUsm.Node n, int key) {
        if (n.key == key && !menuOnly(n)) return n;
        for (VehicleSectionUsm.Node k : n.kids) { VehicleSectionUsm.Node f = find(k, key); if (f != null) return f; }
        return null;
    }

    // ---- changing one ----

    private static Object[] row(Object[][] t, String id) {
        int k;
        try { k = Integer.parseInt(id.substring(id.indexOf(':') + 1)); } catch (NumberFormatException e) { return null; }
        for (Object[] r : t) if ((Integer) r[0] == k) return r;
        return null;
    }

    /** Changes a setting; OK or why not. Takes up to about 9 s. Not on the UI thread. */
    static String set(Context c, String id, int v) {
        if (id.startsWith("usm:") || id.startsWith("ev:")) return setTable(c, id, v);
        if (id.startsWith("snd:")) {
            Object[] r = row(VOLUMES, id);
            if (r == null) return MISSING;
            return smart(sound(c), (Integer) r[0], v, null, r);
        }
        Item x = null;
        for (String n : NAMED) if (n.equals(id)) x = id.equals("theme:cluster") ? cluster(c) : named(c, id);
        if (id.equals("disp:brightness") || id.equals("disp:auto") || id.equals("disp:off")) x = named(c, id);
        if (x == null) return MISSING;
        if (!x.takes(v)) return REFUSED;
        if (id.equals("disp:brightness")) QuickCar.setBrightness(c, v);
        else if (id.equals("disp:auto")) QuickCar.setBrightnessAuto(c, v == 1);
        else if (id.equals("disp:off")) QuickCar.displayOff(c);
        else if (id.equals("disp:blue")) return sent(Car.invoke(bluelight(c), "setEnable", new Class<?>[]{int.class}, v));
        else if (id.equals("disp:blue_level")) return sent(Car.invoke(bluelight(c), "setBluelightLevel", new Class<?>[]{int.class}, v));
        else if (id.equals("theme:ccnc")) {
            for (String[] t : ThemeSection.themes(c)) if (t[0].hashCode() == v) {
                ThemeSection.homePut(c, "theme", t[0], 0, false);
                return sent(t[0].equals(ThemeSection.homeString(c, "theme", "")));
            }
            return MISSING;
        } else if (id.equals("theme:accent")) {
            ThemeSection.homePut(c, "accent", null, v, true);
            return sent(ThemeSection.homeInt(c, "accent") == v);
        } else if (id.equals("theme:cluster")) return smart(theme(c), K_CLUSTER, v, x, null);
        else if (id.equals("hud:brightness")) return sent(HudPosition.send(c, "setHUD_Brightness", v - 1));
        else if (id.equals("hud:height")) return sent(HudPosition.send(c, "setHUD_Height", v - 1));
        else if (id.equals("hud:rotation")) return sent(HudPosition.send(c, "setHUD_Rotation", HudPosition.rotationRaw(v)));
        else if (id.equals("sound:quiet")) QuickCar.setQuiet(c, v == 1);
        else if (id.equals("sound:mute_nav")) return sent(Sys.putInt(c, SoundSection.muteKey(c), v));
        else if (id.equals("sound:nav_call")) return sent(Car.invoke(audio(c), "setNaviDuringCall", new Class<?>[]{boolean.class}, v == 1));
        else if (id.equals("sound:nav_first")) return sent(Car.invoke(audio(c), "setSoundPriority", new Class<?>[]{int.class},
                v == 1 ? SoundSection.NAVI_FIRST : SoundSection.SAME_MIX_AV_NAVI));
        return OK;
    }

    private static String sent(boolean ok) { return ok ? OK : REFUSED; }

    /** The cluster theme item once the stock Theme app has answered (a fresh process asks it first). */
    private static Item cluster(Context c) {
        answered(theme(c), K_CLUSTER);
        return named(c, "theme:cluster");
    }

    private static boolean answered(Scontrol s, int key) {
        long end = SystemClock.elapsedRealtime() + 2500;
        while (s.value(key) == Scontrol.NONE && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100);
        return s.value(key) != Scontrol.NONE;
    }

    /** A Scontrol key: the change, then what the stock app reports a little later. {@code x}: its item, else a volume row. */
    private static String smart(Scontrol s, int key, int v, Item x, Object[] volume) {
        if (!answered(s, key)) return SILENT;
        if (x == null) x = volume(s, volume);
        if (x == null) return MISSING;
        if (!x.takes(v)) return REFUSED;
        if (s.value(key) == v) return OK;
        s.set(key, v);
        // set() takes the new value as true until the stock app is asked again, 700 ms later
        SystemClock.sleep(Demo.on() ? 0 : 1300);
        long end = SystemClock.elapsedRealtime() + 2000;
        while (s.value(key) != v && SystemClock.elapsedRealtime() < end) SystemClock.sleep(200);
        return sent(s.value(key) == v);
    }

    private static String setTable(Context c, String id, int v) {
        boolean ev = id.startsWith("ev:");
        Object[] r = row(ev ? EVS : USM, id);
        if (r == null) return MISSING;
        int key = (Integer) r[0];
        VehicleSectionUsm u = ev ? VehicleSectionUsm.ev(c) : VehicleSectionUsm.get(c);
        if (u.menus().isEmpty()) return SILENT;   // the stock app isn't up yet
        boolean listed = false;
        for (VehicleSectionUsm.Node m : u.menus()) listed |= find(m, key) != null;
        if (!listed) return MISSING;   // not in this car's table: no use waiting for an answer
        int now = u.fresh(key, 2500);
        if (now == VehicleSectionUsm.NO_ANSWER && !(ev && key >= 40000)) return SILENT;
        Item x = table(c, u, ev ? "ev:" : "usm:", r);
        if (x == null) return MISSING;
        if (!x.takes(v)) return REFUSED;
        if (ev && key >= 40000) {
            if (x.now == v) return OK;
            // says so itself, a few seconds later, when the car doesn't take it
            return sent(EvSection.writeLimit(c, u, key, key == EvSection.DC ? EvSection.TARGET_SOC_QUICK : EvSection.TARGET_SOC_SLOW, v));
        }
        if (now == v) return OK;
        int res = u.write(key, v, 4000);
        return res == 0 ? OK : res == VehicleSectionUsm.NO_ANSWER ? SILENT : !ev && res == 7 ? CAR_OFF : REFUSED;
    }
}
