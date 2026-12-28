package dev.ccnc.common;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * The car controls of ccNC's Quick Control panel, each through the same path the stock screens use (see ccNC
 * Setup's DisplaySection and SoundSection for where each was taken from):
 *   Display Off     MicomPowerManager.setScreenOn(false); a touch or key turns the screen back on
 *   Illumination    VideoSetupManager: get/setNewBrightnessSettingOption (1 auto, 2 manual), setUserBrightness /
 *                   setManualBrightness (level x 10), getLastManualBrightLevel, getMinManualBrightLevel, with the
 *                   stock backups in Settings.System (setting_option_information, user_bright, manual_bright, per profile)
 *   Guidance / Beeps the stock sound app through smart control (SCONTROL_GET/SET_REQ, type 10, levels 0x4b7 / 0x4b9)
 *   Quiet Mode      MicomAudioManager get/setRearSleepMode (1 on, 0 off), as the stock sound app
 * Without the car (emulator) every control works on values kept here, so the panel can be tried out.
 * Calls block on the car's services: off the UI thread.
 */
public final class QuickCar {
    private QuickCar() {}

    static final String TAG = "ccncQuick";
    public static final int NAVI = 0x4b7, NAVI_FX = 0x4b9;
    private static final String SND_PKG = "com.android.soundsettings";
    private static final int SND_TYPE = 10;

    private static final Map<String, Object> managers = new HashMap<String, Object>();

    private static synchronized Object manager(Context c, String cls) {
        if (managers.containsKey(cls)) return managers.get(cls);
        Object m = null;
        try { m = Class.forName(cls).getConstructor(Context.class).newInstance(c.getApplicationContext()); }
        catch (Throwable t) { Log.i(TAG, cls + " unavailable: " + t); }
        managers.put(cls, m);
        return m;
    }

    private static Object call(Object o, String name, Class<?>[] types, Object... args) {
        if (o == null) return null;
        try {
            Method m = o.getClass().getMethod(name, types);
            return m.invoke(o, args);
        } catch (Throwable t) { Log.w(TAG, name + ": " + t); return null; }
    }

    private static int callInt(Object o, String name, int def) {
        Object v = call(o, name, new Class<?>[0]);
        return v instanceof Integer ? (Integer) v : def;
    }

    /** True on the car (the climate/audio services exist); false in the emulator demo. */
    public static boolean onCar(Context c) { return manager(c, "com.hkmc.media.MicomAudioManager") != null; }

    // ---- Display Off ----

    public static void displayOff(Context c) {
        Object pm = manager(c, "com.hkmc.power.MicomPowerManager");
        if (pm == null) { Log.i(TAG, "display off (demo)"); return; }
        call(pm, "setScreenOn", new Class<?>[]{boolean.class}, false);
    }

    // ---- Illumination ----

    private static boolean demoAuto = true;
    private static int demoLevel = 60;

    private static Object video(Context c) { return manager(c, "com.hkmc.setup.VideoSetupManager"); }

    private static String userKey(Context c, String base) {
        int u = Profiles.active(c);
        return u == 1 ? base + "_dr1" : u == 2 ? base + "_dr2" : base;
    }

    private static void backup(Context c, String key, int v) {
        try { Settings.System.putInt(c.getContentResolver(), userKey(c, key), v); } catch (Throwable t) { Log.w(TAG, "backup " + key + ": " + t); }
    }

    public static boolean brightnessAuto(Context c) {
        Object v = video(c);
        return v == null ? demoAuto : callInt(v, "getNewBrightnessSettingOption", 1) == 1;
    }

    public static void setBrightnessAuto(Context c, boolean on) {
        Object v = video(c);
        if (v == null) { demoAuto = on; return; }
        int mode = on ? 1 : 2;
        call(v, "setNewBrightnessSettingOption", new Class<?>[]{int.class}, mode);
        backup(c, "setting_option_information", mode);
    }

    /** Lowest brightness step (the stock bar's minimum), 1..100. */
    public static int brightnessMin(Context c) {
        Object v = video(c);
        return v == null ? 10 : Math.max(1, callInt(v, "getMinManualBrightLevel", 10) / 10);
    }

    /** Brightness step 1..100, as the stock bar shows it. */
    public static int brightness(Context c) {
        Object v = video(c);
        if (v == null) return demoLevel;
        int r;
        if (brightnessAuto(c) || cretaUserLevel(v)) {
            try { r = Settings.System.getInt(c.getContentResolver(), userKey(c, "user_bright")); } catch (Throwable t) { r = -1; }
            if (r < 1 || r > 100) r = callInt(v, "getLastManualBrightLevel", 500) / 10;
        } else {
            r = callInt(v, "getLastManualBrightLevel", 500) / 10;
        }
        return Math.max(brightnessMin(c), Math.min(100, r));
    }

    public static void setBrightness(Context c, int level) {
        Object v = video(c);
        level = Math.max(1, Math.min(100, level));
        if (v == null) { demoLevel = level; return; }
        if (brightnessAuto(c) || cretaUserLevel(v)) {
            call(v, "setUserBrightness", new Class<?>[]{int.class}, level * 10);
            backup(c, "user_bright", level);
        } else {
            call(v, "setManualBrightness", new Class<?>[]{int.class}, level * 10);
            backup(c, "manual_bright", level);
        }
    }

    /**
     * Creta fork: on the Creta Electric (it has the new light sensor: its stock DisplaySettings logs
     * "getVCRMData_ManualStep(NewLightSensorOn)"), the stock Illumination screen sets the level with
     * setUserBrightness(level x 10) in both modes and keeps it in user_bright (DisplayIlluminationNew.aY and its
     * backupToDB); setManualBrightness is its call only on units without that sensor. Other cars: upstream.
     */
    private static Boolean cretaUserLevel;
    private static boolean cretaUserLevel(Object video) {
        if (cretaUserLevel == null) {
            boolean sensor = false;
            if (Creta.is()) { Object o = call(video, "isNewLightSensorOn", new Class<?>[0]); sensor = Boolean.TRUE.equals(o); }
            cretaUserLevel = Creta.is() && sensor;
            if (Creta.is()) Log.i(TAG, "Creta: new light sensor " + sensor + (sensor ? ": levels through setUserBrightness, as the stock screen" : ": upstream calls"));
        }
        return cretaUserLevel;
    }

    // ---- Quiet Mode ----

    private static boolean demoQuiet;

    public static boolean quiet(Context c) {
        Object a = manager(c, "com.hkmc.media.MicomAudioManager");
        return a == null ? demoQuiet : callInt(a, "getRearSleepMode", 0) == 1;
    }

    public static void setQuiet(Context c, boolean on) {
        Object a = manager(c, "com.hkmc.media.MicomAudioManager");
        if (a == null) { demoQuiet = on; return; }
        call(a, "setRearSleepMode", new Class<?>[]{int.class}, on ? 1 : 0);
        // Creta fork: the stock sound app (Utils.setRearSleepMode) follows the call with these two broadcasts, which
        // the status bar's Quiet Mode icon and the stock sound screens listen to.
        if (Creta.is()) {
            try {
                c.sendBroadcast(new Intent("com.mobis.action.CHANGED_RSM_STATUS"));
                c.sendBroadcast(new Intent("mobis.intent.action.QUIET_MODE").putExtra("mobis.intent.extra.QUIET_MODE_ON", on ? 1 : 0));
                Log.i(TAG, "quiet mode " + (on ? 1 : 0) + " (stock broadcasts sent)");
            } catch (Throwable t) { Log.w(TAG, "quiet mode broadcasts: " + t); }
        }
    }

    // ---- Guidance volumes (smart control) ----

    private static final Map<Integer, Integer> vol = new HashMap<Integer, Integer>(), volMax = new HashMap<Integer, Integer>();
    private static boolean listening;
    private static final Object lock = new Object();

    private static void listen(Context c) {
        synchronized (lock) {
            if (listening) return;
            listening = true;
        }
        IntentFilter f = new IntentFilter("com.mobis.intent.action.SCONTROL_GET_RES");
        c.getApplicationContext().registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context x, Intent i) {
                if (i.getIntExtra("type", -1) != SND_TYPE) return;
                int key = i.getIntExtra("keyID", -1);
                if (key != NAVI && key != NAVI_FX || !i.hasExtra("statusValue")) return;
                synchronized (lock) {
                    vol.put(key, i.getIntExtra("statusValue", -1));
                    if (i.hasExtra("maxValue")) volMax.put(key, i.getIntExtra("maxValue", 45));
                    lock.notifyAll();
                }
            }
        }, f);
    }

    /** Volume level 0..max for NAVI or NAVI_FX; -1 when this car doesn't answer. Waits up to 600 ms for the answer. */
    public static int volume(Context c, int key) {
        if (!onCar(c)) { Integer v = vol.get(key); return v == null ? 20 : v; }
        listen(c);
        synchronized (lock) { vol.remove(key); }
        c.sendBroadcast(new Intent("com.mobis.intent.action.SCONTROL_GET_REQ").setPackage(SND_PKG)
                .putExtra("type", SND_TYPE).putExtra("keyID", key));
        long until = System.currentTimeMillis() + 600;
        synchronized (lock) {
            while (!vol.containsKey(key) && System.currentTimeMillis() < until) {
                try { lock.wait(Math.max(1, until - System.currentTimeMillis())); } catch (InterruptedException e) { break; }
            }
            Integer v = vol.get(key);
            return v == null ? -1 : v;
        }
    }

    public static int volumeMax(int key) { synchronized (lock) { Integer m = volMax.get(key); return m == null ? 45 : m; } }

    public static void setVolume(Context c, int key, int level) {
        if (!onCar(c)) { vol.put(key, level); return; }
        c.sendBroadcast(new Intent("com.mobis.intent.action.SCONTROL_SET_REQ").setPackage(SND_PKG)
                .putExtra("type", SND_TYPE).putExtra("keyID", key).putExtra("statusValue", level));
    }
}
