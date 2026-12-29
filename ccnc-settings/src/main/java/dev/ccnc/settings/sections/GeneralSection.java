package dev.ccnc.settings.sections;

import android.content.Context;
import android.provider.Settings;

import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import dev.ccnc.common.Dst;
import dev.ccnc.common.Lang;
import dev.ccnc.settings.api.Ask;
import dev.ccnc.settings.api.Car;
import dev.ccnc.settings.api.Category;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Host;
import dev.ccnc.settings.api.Page;
import dev.ccnc.settings.api.Section;
import dev.ccnc.settings.api.Sys;

/**
 * General (stock classId com.android.GeneralSettings, app com.android.generalsettings).
 *
 * Stock tab order (GeneralSettings.zn()): SW Info/Update, System Info [Utils.wD], Bluetooth Remote Lock [India],
 * Date & Time, Language [Utils.wB], Keyboard, Units [util.i], Media Options [Utils.wi], Reset [Utils.wg].
 * Feature checks are the stock app's own statics, called through its class loader ({@link GeneralStock}).
 * Everything is on ccNC pages; nothing opens the stock General screen. ccNC adds one tab of its own after System Info:
 *   ccNC System Changes   a switch for each change ccNC makes to the car's software ({@link SystemChangesPage}).
 *   Software Info/Update  versions, read only. The USB / OTA update itself is the system updater (uid system,
 *                         REBOOT / recovery): BLOCKED for a normal app, said so on the page.
 *   System Info           storage figures (StatFs), read only like the stock page.
 *   Date & Time           GPS auto time, 12/24 h, DST (stock helpers, as before, and ccNC's automatic one); Time Zone = the stock ZoneList write
 *                         AlarmManager.setTimeZone("Mobis/" + utc label) (SET_TIME_ZONE is a normal permission here);
 *                         manual date/time = the stock TimePolicyManager.setCurrentTimeMillis(SRC_USER, millis). The
 *                         service ends in SystemClock.setCurrentTimeMillis without clearing the caller identity, so
 *                         SET_TIME (signature|system) may refuse it for us: the page then says so. VERIFY ON CAR.
 *   Language              the stock LocalePicker write IActivityManager.updateConfiguration(locale, userSetLocale).
 *                         Needs android.permission.CHANGE_CONFIGURATION (signature|system|development): works after the
 *                         LivePatch step "pm grant dev.ccnc.settings android.permission.CHANGE_CONFIGURATION";
 *                         without it the page shows the language read only and names that step.
 *   Keyboard              BLOCKED: the layouts live in the keyboard app's private preferences (uid system). Note only.
 *   Units                 stock util.i get/set*Unit (USMManager + the stock app's own backup), 1-based in the stock
 *                         list order (tyre "bar" = 3 seen in UnitSetting; the others inferred). VERIFY ON CAR that
 *                         each row shows what the cluster shows before changing one.
 *   Media Options         as before.
 *   Reset                 BLOCKED: factory reset is MASTER_CLEAR / CLEAR_APP_USER_DATA plus a system-wide broadcast
 *                         every stock app acts on; not offered from a normal app. Note only.
 */
public final class GeneralSection extends Section {
    @Override public String classId() { return "com.android.GeneralSettings"; }
    @Override public int treeNode() { return 1004; }
    @Override public String icon() { return "set_ic_menu_general"; }

    private static final String PKG = "com.android.generalsettings";

    @Override public void build(Category c) {
        final Context x = c.context();
        final GeneralStock st = GeneralStock.get(x);

        // SW Info/Update (always first in the stock app): read-only version rows.
        {
            c.tab(c.word(3001, "Software Info/Update"), new Fn.Build() {
                @Override public void build(Page p) {
                    if (st.available()) p.info(st.str("sysinfo_platform", "Platform"), st.str("sysinfo_platform_g5w", ""));
                    // Model: the stock value (e.g. CE1AE.S5BMC.CA) is not SDefine.getModelName() ("ceev") nor a single
                    // property; its source is not recoverable from the deodex, so there is no Model row.
                    softwareInfo(p, x);
                }
            });
        }
        if (st.boolOr(GeneralStock.UTILS, GeneralStock.SYSINFO_CHECK, true)) {
            c.tab(c.word(3010, st.str("generalsetting_system_info_title", "System Info")), new Fn.Build() {
                @Override public void build(Page p) { systemInfo(p, x); }
            });
        }

        // ccNC's own: turn off any change ccNC makes to the car's software (LivePatch steps, NAV / MEDIA / SETUP keys).
        c.tab(SystemChangesPage.TAB, new Fn.Build() {
            @Override public void build(Page p) { SystemChangesPage.build(p); }
        });

        // Date & Time: stock ClockSettingPref (date_time_prefs_common.xml + 24-hour value), always added by the stock app.
        c.tab(c.word(3013, "Date & Time"), new Fn.Build() {
            @Override public void build(Page p) {
                // "gps_auto_time" pref; stock shows it when ag.yd() (GPS time supported on this unit).
                if (st.bool(GeneralStock.AG, GeneralStock.GPS_CHECK)) {
                    p.toggle(p.word(3014, "Set Time Automatically"),
                            new Fn.Bool() { @Override public boolean get() { return st.gpsAuto(x); } },
                            new Fn.SetBool() { @Override public void set(boolean on) { st.setGpsAuto(x, on); } });
                }
                p.segmented(p.word(3015, "Time Format"),
                        new String[] { p.word(3016, "24 Hr"), p.word(3017, "12 Hr") },
                        new Fn.Int() { @Override public int get() { return st.is24(x) ? 0 : 1; } },
                        new Fn.SetInt() { @Override public void set(int v) { st.set24(x, v == 0); } });
                // "summer_time" pref; stock keeps it only for regions where ag.ye() is true.
                if (st.bool(GeneralStock.AG, GeneralStock.DST_CHECK)) {
                    daylightSaving(p, x, st);
                }
                timeZone(p, x);
                if (!st.gpsAuto(x)) manualTime(p, x);
            }
        });

        // Language: stock adds the tab when Utils.wA().
        if (st.boolOr(GeneralStock.UTILS, GeneralStock.LANG_CHECK, true)) {
            c.tab(c.word(3021, "Language"), new Fn.Build() {
                @Override public void build(Page p) { language(p, x); }
            });
        }
        units(c, x, st);
        mediaOptions(c, st);
    }

    // ---- Software Info / System Info --------------------------------------------------------------

    private static void softwareInfo(Page p, Context x) {
        String sw = Car.prop("ro.build.product2");
        if (sw.length() == 0) sw = android.os.Build.DISPLAY;
        p.info(Car.str(x, PKG, "generalsetting_system_info_sw_version", "Software Version"), sw);
        String fw = Car.prop("ro.build.display.id");
        if (fw.length() > 0) p.info(Car.str(x, PKG, "generalsetting_system_info_firm_version", "Firmware Version"), fw);
        p.info("Android", android.os.Build.VERSION.RELEASE);
        try {
            p.info("ccNC Setup", x.getPackageManager().getPackageInfo(x.getPackageName(), 0).versionName);
        } catch (Throwable ignored) { }
    }

    private static void systemInfo(Page p, Context x) {
        storage(p, Car.str(x, PKG, "applicationsetting_storage_space", "Storage"), android.os.Environment.getDataDirectory());
        try {
            java.io.File ext = android.os.Environment.getExternalStorageDirectory();
            if (ext != null && ext.exists())
                storage(p, Car.str(x, PKG, "applicationsetting_storage_memory_media", "Media File Storage Space"), ext);
        } catch (Throwable ignored) { }
    }

    private static void storage(Page p, String title, java.io.File dir) {
        try {
            android.os.StatFs s = new android.os.StatFs(dir.getPath());
            long free = (long) s.getAvailableBlocks() * s.getBlockSize(), total = (long) s.getBlockCount() * s.getBlockSize();
            if (total <= 0) return;
            p.info(title, android.text.format.Formatter.formatFileSize(p.context(), free) + " Available Of "
                    + android.text.format.Formatter.formatFileSize(p.context(), total));
        } catch (Throwable ignored) { }
    }

    // ---- Daylight Saving Time ------------------------------------------------------------------------

    /**
     * ccNC's automatic switch (ccNC Automation's AutoDst does the work) and the car's own. With automatic on, the
     * car's own is only shown, except while Automation can't tell which rule applies: then it's the driver's.
     */
    private static void daylightSaving(final Page p, final Context x, final GeneralStock st) {
        final String title = Lang.t(p.word(3018, "Daylight Saving Time"));
        final boolean auto = st.dstAuto(x);
        p.toggle(Lang.t("Automatic Daylight Saving Time"),
                new Fn.Bool() { @Override public boolean get() { return st.dstAuto(x); } },
                new Fn.SetBool() { @Override public void set(boolean on) {
                    st.setDstAuto(x, on);
                    Runnable again = new Runnable() { @Override public void run() { p.host().refresh(); } };
                    android.os.Handler h = new android.os.Handler();
                    h.post(again);
                    if (on) h.postDelayed(again, 3000);   // Automation has looked at the place by then
                } });
        int state = auto ? st.dstState(x) : Dst.NO_PLACE;
        if (state == Dst.READY) { p.info(title, Lang.t(st.dst(x) ? "On" : "Off")); return; }
        String sub = !auto ? null : Lang.t(state == Dst.OTHER_ZONE ? "Set this yourself, or choose the time zone you're in."
                : "It can't be set automatically yet. Set it yourself.");
        p.toggle(title, sub,
                new Fn.Bool() { @Override public boolean get() { return st.dst(x); } },
                new Fn.SetBool() { @Override public void set(boolean on) {
                    if (st.dstAuto(x) && st.dstState(x) == Dst.READY) p.host().refresh();   // found the place since this page was drawn
                    else st.setDst(x, on);
                } });
    }

    // ---- Time Zone (stock ZoneList) -----------------------------------------------------------------

    /** Zone names / ids as the stock ZoneList shows them for this region: arrays timezone_<r> + timezone_<r>_os. */
    private static String[][] zones(Context x) {
        String region = Car.prop("ro.product.locale.region").toUpperCase(Locale.US);
        String r = "US".equals(region) || "CA".equals(region) || "MX".equals(region) ? "na"
                : "AU".equals(region) || "NZ".equals(region) ? "au" : null;
        try {
            Context sc = Car.pkg(x, PKG);
            if (sc != null && r != null) {
                int n = sc.getResources().getIdentifier("timezone_" + r, "array", PKG);
                int o = sc.getResources().getIdentifier("timezone_" + r + "_os", "array", PKG);
                if (n != 0 && o != 0) {
                    String[] names = sc.getResources().getStringArray(n), ids = sc.getResources().getStringArray(o);
                    if (names.length == ids.length && names.length > 0) return new String[][] { names, ids };
                }
            }
            if (sc != null) {
                int o = sc.getResources().getIdentifier("timezone_etc", "array", PKG);
                if (o != 0) { String[] ids = sc.getResources().getStringArray(o); if (ids.length > 0) return new String[][] { ids, ids }; }
            }
        } catch (Throwable ignored) { }
        if ("na".equals(r)) return new String[][] {
                {"Newfoundland", "Atlantic", "Eastern", "Central", "Mountain", "Pacific", "Alaska", "Hawaii-Aleutian"},
                {"UTC-03:30", "UTC-04:00", "UTC-05:00", "UTC-06:00", "UTC-07:00", "UTC-08:00", "UTC-09:00", "UTC-10:00"}};
        return null;
    }

    private static void timeZone(Page p, final Context x) {
        final String[][] z = zones(x);
        final String title = p.word(3400, "Time Zone");
        if (z == null) {
            TimeZone tz = TimeZone.getDefault();
            p.info(title, tz.getDisplayName(tz.inDaylightTime(new Date()), TimeZone.LONG, Locale.getDefault()));
            return;
        }
        final String[] labels = new String[z[0].length];
        for (int i = 0; i < labels.length; i++) labels[i] = z[0][i].equals(z[1][i]) ? z[0][i] : z[0][i] + " (" + z[1][i] + ")";
        p.choice(title, labels,
                new Fn.Int() { @Override public int get() {
                    // persist.sys.timezone = "Mobis/UTC-05:00" on this firmware
                    String cur = Car.prop("persist.sys.timezone");
                    if (cur.length() == 0) cur = TimeZone.getDefault().getID();
                    for (int i = 0; i < z[1].length; i++) if (cur.equals("Mobis/" + z[1][i]) || cur.equals(z[1][i])) return i;
                    return -1;
                } },
                new Fn.SetInt() { @Override public void set(int i) {
                    if (i < 0 || i >= z[1].length) return;
                    if (dev.ccnc.settings.api.Demo.on()) { dev.ccnc.settings.api.Demo.setProp("persist.sys.timezone", "Mobis/" + z[1][i]); return; }
                    try {
                        ((android.app.AlarmManager) x.getSystemService(Context.ALARM_SERVICE)).setTimeZone("Mobis/" + z[1][i]);
                    } catch (Throwable t) { android.util.Log.w("ccncSetup", "setTimeZone: " + t); }
                } });
    }

    // ---- manual date / time (stock DateTimePickerPref -> util.at.d -> TimePolicyManager) -------------

    private static final java.util.Calendar PENDING = java.util.Calendar.getInstance();
    private static long pendingAt;   // elapsedRealtime (this page changes the clock); 0 = none

    private static void manualTime(Page p, final Context x) {
        p.drill("Set Date and Time", new Fn.Str() {
            @Override public String get() {
                return java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(new Date());
            }
        }, new Fn.Build() {
            @Override public void build(Page q) {
                // Start from the current clock; keep the edited value while the page is being used (2 minutes).
                if (pendingAt == 0 || android.os.SystemClock.elapsedRealtime() - pendingAt > 120000) { PENDING.setTimeZone(TimeZone.getDefault()); PENDING.setTimeInMillis(System.currentTimeMillis()); }
                pendingAt = android.os.SystemClock.elapsedRealtime();
                field(q, "Year", java.util.Calendar.YEAR, 2020, 2049, 0);
                field(q, "Month", java.util.Calendar.MONTH, 0, 11, 1);
                field(q, "Day", java.util.Calendar.DAY_OF_MONTH, 1, PENDING.getActualMaximum(java.util.Calendar.DAY_OF_MONTH), 0);
                field(q, "Hour", java.util.Calendar.HOUR_OF_DAY, 0, 23, 0);
                field(q, "Minute", java.util.Calendar.MINUTE, 0, 59, 0);
                q.button("Apply", new Fn.Act() { @Override public void run(final Host h) {
                    PENDING.set(java.util.Calendar.SECOND, 0);
                    final long want = PENDING.getTimeInMillis();
                    Object tm = Car.manager(x, "com.hkmc.time.TimePolicyManager");
                    // SRC_USER = 4 (TimePolicyManager constants)
                    Car.call(tm, "setCurrentTimeMillis", new Class<?>[] { Integer.class, Long.class }, Integer.valueOf(4), Long.valueOf(want));
                    new android.os.Handler().postDelayed(new Runnable() { @Override public void run() {
                        boolean ok = dev.ccnc.settings.api.Demo.on() || Math.abs(System.currentTimeMillis() - want) < 90000;
                        dev.ccnc.common.Notice.warn(h.activity(), ok ? "Date and Time Set" : "The unit did not accept the time change");
                        pendingAt = 0;
                        if (ok) h.back(); else h.refresh();
                    } }, 800);
                } });
            }
        });
    }

    private static void field(Page q, String title, final int f, final int min, final int max, final int shown) {
        final String[] labels = new String[max - min + 1];
        for (int i = 0; i < labels.length; i++) { int v = min + i + shown; labels[i] = (f == java.util.Calendar.MINUTE && v < 10 ? "0" : "") + v; }
        q.choice(title, labels,
                new Fn.Int() { @Override public int get() { return PENDING.get(f) - min; } },
                new Fn.SetInt() { @Override public void set(int i) { PENDING.set(f, min + i); pendingAt = android.os.SystemClock.elapsedRealtime(); } });
    }

    // ---- Language (stock LocalePicker) ----------------------------------------------------------------

    private static void language(final Page p, final Context x) {
        // persist.sys.language_list = "en_US,fr_CA,es_US,ko_KR": the languages this firmware offers.
        final java.util.List<Locale> list = new java.util.ArrayList<Locale>();
        for (String s : Car.prop("persist.sys.language_list").split(",")) {
            String[] lc = s.trim().split("_");
            if (lc.length == 2 && lc[0].length() == 2) list.add(new Locale(lc[0], lc[1]));
        }
        final Locale cur = Locale.getDefault();
        boolean granted = dev.ccnc.settings.api.Demo.on() // emulator demo: the choice is kept in memory, the system language is not touched
                || x.checkCallingOrSelfPermission("android.permission.CHANGE_CONFIGURATION") == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (list.isEmpty() || !granted) {
            p.info(p.word(3021, "Language"), title(cur.getDisplayName(cur)));
            return;
        }
        final String[] labels = new String[list.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = title(list.get(i).getDisplayName(list.get(i)));
        p.radios(labels,
                new Fn.Int() { @Override public int get() {
                    if (dev.ccnc.settings.api.Demo.on()) return dev.ccnc.settings.api.Demo.getInt("gen.language", 0);
                    Locale now = Locale.getDefault();
                    for (int i = 0; i < list.size(); i++) if (list.get(i).equals(now)) return i;
                    for (int i = 0; i < list.size(); i++) if (list.get(i).getLanguage().equals(now.getLanguage())) return i;
                    return -1;
                } },
                new Fn.SetInt() { @Override public void set(final int i) {
                    if (dev.ccnc.settings.api.Demo.on()) { if (i >= 0 && i < list.size()) dev.ccnc.settings.api.Demo.put("gen.language", i); return; }
                    if (i < 0 || i >= list.size() || list.get(i).equals(Locale.getDefault())) return;
                    Ask.confirm(p.host().activity(), p.word(3021, "Language"), labels[i], "Change", new Runnable() {
                        @Override public void run() { setLocale(list.get(i)); } });
                } });
    }

    private static String title(String s) { return s == null || s.length() == 0 ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    /** Stock LocalePicker: config.locale = l; config.userSetLocale = true; IActivityManager.updateConfiguration(config). */
    private static void setLocale(Locale l) {
        try {
            Object am = Class.forName("android.app.ActivityManagerNative").getMethod("getDefault").invoke(null);
            android.content.res.Configuration cfg = (android.content.res.Configuration) am.getClass().getMethod("getConfiguration").invoke(am);
            cfg.locale = l;
            try { android.content.res.Configuration.class.getField("userSetLocale").setBoolean(cfg, true); } catch (Throwable ignored) { }
            am.getClass().getMethod("updateConfiguration", android.content.res.Configuration.class).invoke(am, cfg);
            try { android.app.backup.BackupManager.dataChanged("com.android.providers.settings"); } catch (Throwable ignored) { }
        } catch (Throwable t) { android.util.Log.w("ccncSetup", "updateConfiguration: " + t); }
    }

    // ---- Units (stock UnitSetting) ----------------------------------------------------------------------

    private static void units(Category c, final Context x, final GeneralStock st) {
        // Stock GeneralSettings adds its Units tab (zr()) when fU() or fz() is true with the ignition off, or fy() with
        // it on. fU reads a pref only the stock app sets up (i.fT()), so it is false in ccNC on every car and hid Units
        // everywhere (found on an Ioniq 6, 2026-12-19); fy (any unit supported) is what decides. The rows below still
        // need the car to report each unit.
        if (!st.available() || !(st.boolOr(GeneralStock.UNITS, "fU", true) || st.boolOr(GeneralStock.UNITS, "fz", false)
                || st.boolOr(GeneralStock.UNITS, "fy", false))) return;
        final boolean ev = Car.pkg(x, "com.hkmc.daudio.app.ev3") != null;
        // As stock's UnitSetting (cs..cx writes, hf/cA reads): {getter/setter suffix, title string, title, read base,
        // write base, option strings...}. Distance reads and writes 0 km / 1 mile; tire pressure writes 1..3 and reads
        // 0..2; temperature writes 1 C / 2 F and reads 0/1 when util.i.gd() > 0, else 1/2 (read base -1 = that rule);
        // economy, torque 1-based both ways.
        final String[][] rows = {
                {"DistanceSpeedUnit", "unit_distance", "Distance, Speed Unit", "0", "0", "km", "mile"},
                {"TemperatureUnit", "unit_temperature", "Temperature Unit", "-1", "1", "\u2103", "\u2109"},
                ev ? new String[] {"FuelEfficiencyUnitKm", "unit_energy_economy", "EV Economy Unit", "1", "1", "km/kWh", "kWh/100km"}
                   : new String[] {"FuelEfficiencyUnitKm", "unit_fuel_efficiency", "Fuel Economy Unit", "1", "1", "km/L", "L/100km"},
                ev ? null : new String[] {"FuelEfficiencyUnitMile", "unit_fuel_efficiency", "Fuel Economy Unit", "1", "1", "MPG (US Gallon)", "MPG (UK Gallon)"},
                {"TireAirPressure", "unit_tyre_pressure", "Tire Pressure Unit", "0", "1", "psi", "kPa", "bar"},
                {"TorqueUnit", "unit_torque", "Torque", "1", "1", "Nm", "lb-ft"},
        };
        boolean any = false;
        for (String[] r : rows) if (r != null && unitIndex(st, r) >= 0) any = true;
        if (!any) return;
        c.tab(c.word(3023, st.str("unit_tab", "Units")), new Fn.Build() {
            @Override public void build(final Page p) {
                int dist = st.intCall0(GeneralStock.UNITS, "getDistanceSpeedUnit");   // 0 km, 1 mile
                for (final String[] r : rows) {
                    if (r == null) continue;
                    if (unitIndex(st, r) < 0) continue; // not reported by this car (or a value this page doesn't know): no row
                    // km-based and mile-based economy units (stock cA/hf): by the distance unit when the car has both,
                    // else the one it has. An EV shows only the km-based one, hidden in miles (stock fD).
                    if (r[0].equals("FuelEfficiencyUnitKm")) {
                        boolean mile = !ev && unitIndex(st, rows[3]) >= 0;
                        if (dist == 1 && (ev || mile)) continue;
                    }
                    if (r[0].equals("FuelEfficiencyUnitMile") && dist != 1 && unitIndex(st, rows[2]) >= 0) continue;
                    final int n = r.length - 5;
                    final String[] labels = new String[n];
                    System.arraycopy(r, 5, labels, 0, n);
                    p.segmented(st.str(r[1], r[2]), labels,
                            new Fn.Int() { @Override public int get() {
                                // the car answers about 2 s after a change (stock checks after 2 s): the tapped choice
                                // shows meanwhile
                                Integer w = unitPending.get(r[0]);
                                Long at = unitPendingAt.get(r[0]);
                                if (w != null && at != null && android.os.SystemClock.uptimeMillis() - at < UNIT_WAIT_MS) return w;
                                unitPending.remove(r[0]);
                                return Math.max(0, unitIndex(st, r));
                            } },
                            new Fn.SetInt() { @Override public void set(int v) {
                                if (v == unitIndex(st, r)) return;   // already the car's unit: stock writes nothing
                                unitPending.put(r[0], v);
                                unitPendingAt.put(r[0], android.os.SystemClock.uptimeMillis());
                                // demo keeps what is written and reads it back: give it the value the car would report
                                st.intSet1(GeneralStock.UNITS, "set" + r[0],
                                        v + (dev.ccnc.settings.api.Demo.on() ? readBase(st, r) : Integer.parseInt(r[4])));
                                p.host().refresh();
                                android.os.Handler h = new android.os.Handler();
                                Runnable again = new Runnable() { @Override public void run() { p.host().refresh(); } };
                                h.postDelayed(again, 1000);
                                h.postDelayed(again, UNIT_WAIT_MS + 100);   // the car's answer, or back to what it kept
                            } });
                }
            }
        });
    }

    private static final long UNIT_WAIT_MS = 2500;
    private static final java.util.Map<String, Integer> unitPending = new java.util.HashMap<String, Integer>();
    private static final java.util.Map<String, Long> unitPendingAt = new java.util.HashMap<String, Long>();

    /** The row's choice (0-based) from the car's value, -1 when the car doesn't report it or the value is unknown. */
    private static int unitIndex(GeneralStock st, String[] r) {
        int cur = st.intCall0(GeneralStock.UNITS, "get" + r[0]);
        int i = cur - readBase(st, r), n = r.length - 5;
        return i >= 0 && i < n ? i : -1;
    }

    /** What the car reports for the row's first choice; temperature: 0 when util.i.gd() > 0, else 1 (stock fB/hf). */
    private static int readBase(GeneralStock st, String[] r) {
        int base = Integer.parseInt(r[3]);
        return base >= 0 ? base : st.unitsGd() > 0 ? 0 : 1;
    }

    private static void mediaOptions(Category c, final GeneralStock st) {
        // Media Options (stock LastModeSetting, tab when Utils.wh()): "Display Media Change Notifications" =
        // Settings.System media_notification via the stock profile-aware helper dv.H()/dv.i().
        if (!st.bool(GeneralStock.UTILS, GeneralStock.MEDIA_CHECK) || st.intCall(GeneralStock.MEDIA_NOTI, "H") < 0) return;
        c.tab(c.word(3051, "Media Options"), new Fn.Build() {
            @Override public void build(Page p) {
                p.toggle(st.str("media_notification_item_title", "Display Media Change Notifications"),
                        new Fn.Bool() { @Override public boolean get() { return st.intCall(GeneralStock.MEDIA_NOTI, "H") == 1; } },
                        new Fn.SetBool() { @Override public void set(boolean on) { st.intSet(GeneralStock.MEDIA_NOTI, "i", on ? 1 : 0); } });
            }
        });
    }

    /** Value of Settings.System time_12_24 style keys (string). */
    static String sysString(Context c, String key) {
        try { return Settings.System.getString(c.getContentResolver(), key); } catch (Throwable t) { return null; }
    }
}
