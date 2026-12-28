package dev.ccnc.settings.sections;

import android.content.Context;
import android.util.Log;

import dev.ccnc.common.Charge;
import dev.ccnc.common.ChargeLight;
import dev.ccnc.settings.api.Category;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Page;
import dev.ccnc.settings.api.Section;
import dev.ccnc.settings.api.Sys;

/**
 * EV (stock classId com.android.settings.ev): the menus of the stock EV3 EvSettingActivity as it shows them on this
 * car (Max. % Charge, AC Charging Current, Battery Conditioning Mode, Utility Mode, Smart Regeneration System), with
 * the stock EV3 app's own wording, built from its settings table and changed through its smart-control receiver
 * (buildFromStockTable). When the table can't be read the charge limits are shown read only from
 * HEVManager.getHEVStatus(TARGET_SOC_QUICK / TARGET_SOC_SLOW) (automotive.jar). No stock screen is opened.
 *
 * Max. % Charge is the exception: EV3's smart-control receiver answers its keys (40012 DC / 40013 AC) on GET but
 * refuses them on SET ("not supported", result 3) on every EV3 build seen (Hyundai Ioniq 6 CEEV, Kia EV6 CVEV V016),
 * so ccNC writes them as EV3's own screen does: HEVManager.setTargetSOCext(AC, DC, 255, 255) in 0.5 % units, 255 =
 * leave as is (EV3 a/a/c: data 20 -> first argument, data 19 -> second; data 19 = HEV flag 0x23 TARGET_SOC_QUICK = DC,
 * data 20 = 0x22 TARGET_SOC_SLOW = AC). The car's answer is read back from those flags (log tag ccncSetup, "ev: charge
 * limit"); when it doesn't take the value a Notice says so. A firmware without setTargetSOCext shows them read only.
 */
public final class EvSection extends Section {
    @Override public String classId() { return "com.android.settings.ev"; }
    @Override public int treeNode() { return -1; }
    @Override public String icon() { return "set_ic_menu_electric_vehicle"; }

    private static final String TAG = "ccncSetup";
    private static final String EV3 = "com.hkmc.daudio.app.ev3";
    static final int TARGET_SOC_SLOW = 0x22, TARGET_SOC_QUICK = 0x23;  // HEVManager$HEVFlag

    @Override public boolean ready(Context x) { return VehicleSectionUsm.ev(x).settled(); }
    @Override public void prepare(Context x) { VehicleSectionUsm.ev(x).prepare(); ChargeLight.find(x); }

    @Override public void build(Category c) {
        if (dev.ccnc.common.Creta.is() && !dev.ccnc.settings.api.Demo.on() && CretaEv.build(c)) return;
        if (buildFromStockTable(c)) return;
        // The EV3 settings table did not answer (EV3 not running yet / not an EV): the charge limits read only, from
        // HEVManager. No stock screen is opened; the full menus appear once the table is readable.
        final Context x = c.context();
        Context ec;
        try { ec = x.createPackageContext(EV3, 0); } catch (Throwable t) { Log.w(TAG, "ev: no EV3 app"); return; }
        final Context e = ec;
        String max = str(e, "battery_capacity_charging_completeion");
        final String dc = str(e, "eco_30_evsettings_dccharger"), ac = str(e, "eco_30_evsettings_accharger");
        if (max == null || dc == null || ac == null) return;
        c.tab(max, new Fn.Build() {
            @Override public void build(Page p) {
                p.info(dc, pct(x, TARGET_SOC_QUICK));
                p.info(ac, pct(x, TARGET_SOC_SLOW));
                // Creta fork: here the EV3 table does answer, but none of its items is a SmartControl item, so this
                // read-only page is used for a standalone build without the HMG-API bridge.
                if (!dev.ccnc.common.Creta.is()) p.note("Couldn't load EV settings. Try again.");
            }
        });
    }

    /**
     * Native EV menus: the stock EV3 app's own settings table (EvSettingsProvider, the rows its search uses, in its
     * wording) with values read and changed through its smart-control receiver, as the Vehicle category does. The stock
     * app does each write itself (HEVManager.setTargetSOCext, setBatteryConditioning, USMManager...).
     *
     * The table files most settings loose (no menu), so ccNC groups them in three tabs, Charging, Battery and Driving
     * (anything it doesn't know goes in More), each with the stock EV3 guide picture on the right; option pages show
     * the picture for the option that's chosen. Keys (EV3 ssearch table, the same on the EV3 builds seen so far):
     *   40012 / 40013 Max. % Charge DC / AC; 10002 AC Charging Current; 10007 Charging Connector Locking Mode
     *   (20017 Always, 20018 While Charging, 20019 Do not lock); 10008 Charging Voice Prompts (20020 High .. 20023 Off);
     *   30003 Battery Conditioning Mode; 30004 Winter Mode; 30006 Smart Regeneration; 10010 Smart Regeneration System
     *   (20030 Strong, 20031 Medium, 20032 Slower/Smooth; 30029 Link to Navigation Route); 10009 Trailer Mode.
     * Pictures: assets/ccnc/evset (the stock EV3 guide art, from ccNC's art set; not in the repository).
     */
    private boolean buildFromStockTable(Category c) {
        final VehicleSectionUsm u = VehicleSectionUsm.ev(c.context());
        java.util.List<VehicleSectionUsm.Node> menus = u.menus();
        if (menus.isEmpty()) return false;
        u.prefetch(menus);
        final Context x = c.context();
        Context e = null;
        try { e = x.createPackageContext(EV3, 0); } catch (Throwable ignored) { }
        final String maxTitle = e == null ? null : str(e, "battery_capacity_charging_completeion");

        // Every setting the car offers: the loose ones and the menus (Plug & Charge, Utility Mode...).
        java.util.List<VehicleSectionUsm.Node> items = new java.util.ArrayList<VehicleSectionUsm.Node>();
        String utilTitle = null;
        boolean ownUtility = false;   // a table that gives Utility Mode rows of its own: drawn like any other menu
        for (VehicleSectionUsm.Node m : menus) {
            boolean empty = u.visible(m).isEmpty();
            if (isUtility(m) || m.key == EvUtility.KEY && empty) { utilTitle = m.text; ownUtility |= !empty; }
            if (empty) continue;
            if (m.key == 0) items.addAll(u.visible(m)); else items.add(m);
        }
        // Winter Mode is in the EV3 table but did nothing on an Ioniq 6 that has Battery Conditioning (the owner's finding):
        // hidden there. On a car without Battery Conditioning (some Ioniq 5 firmware) it is the only battery heating: shown.
        boolean hasCond = u.known(EvConditioning.KEY) == -2;   // no answer yet: keep it hidden, as before
        for (VehicleSectionUsm.Node n : items) {
            if (isConditioning(n)) hasCond = true;
            else if (n.key < 10000) for (VehicleSectionUsm.Node k : u.visible(n)) if (isConditioning(k)) hasCond = true;
        }
        hideWinter = hasCond;
        if (hasCond) for (java.util.Iterator<VehicleSectionUsm.Node> it = items.iterator(); it.hasNext(); ) if (isWinter(it.next())) it.remove();
        final java.util.List<java.util.List<VehicleSectionUsm.Node>> groups = new java.util.ArrayList<java.util.List<VehicleSectionUsm.Node>>();
        for (int i = 0; i < 4; i++) groups.add(new java.util.ArrayList<VehicleSectionUsm.Node>());
        for (VehicleSectionUsm.Node n : items) groups.get(group(n)).add(n);
        for (java.util.List<VehicleSectionUsm.Node> g : groups) sortByOrder(g);

        // Battery Conditioning gets its own page, laid out like the stock EV screen (EvConditioning).
        // The switch may be loose or the only row of its own menu (a menu with more in it stays as it is).
        VehicleSectionUsm.Node cond = null;
        for (VehicleSectionUsm.Node n : groups.get(1)) {
            if (isConditioning(n)) { cond = n; groups.get(1).remove(n); break; }
            java.util.List<VehicleSectionUsm.Node> kids = n.key < 10000 ? u.visible(n) : null;
            if (kids != null && kids.size() == 1 && isConditioning(kids.get(0))) { cond = kids.get(0); groups.get(1).remove(n); break; }
        }

        final String utility = ownUtility || !EvUtility.has(x) ? null : utilTitle == null || utilTitle.trim().isEmpty() ? "Utility Mode" : utilTitle.trim();
        String[] titles = {"Charging", "Battery", "Driving", "More"};
        int tabs = 0;
        for (int gi = 0; gi < 4; gi++) {
            final java.util.List<VehicleSectionUsm.Node> g = groups.get(gi);
            if (gi == 1 && cond != null) {
                final int ck = cond.key;
                final String ct = conditioningTitle(cond.text);
                final String cmode = cond.text == null || cond.text.trim().isEmpty() ? "Battery Conditioning Mode" : cond.text.trim();
                c.tab(ct, new Fn.Build() { @Override public void build(Page p) {
                    p.guideImage(art(x, "ev_bg_conditioning_mode"));
                    EvConditioning.build(p, u, ck, ct, cmode);
                } });
                tabs++;
            }
            if (g.isEmpty() && !(gi == 2 && utility != null)) continue;
            final int which = gi;
            c.tab(titles[gi], new Fn.Build() { @Override public void build(Page p) {
                u.attach(p.host());
                p.guideImage(art(x, tabArt(u, which)));
                boolean maxShown = false;
                for (VehicleSectionUsm.Node n : g) {
                    if (n.key == DC || n.key == AC) {
                        if (!maxShown && maxTitle != null) p.heading(maxTitle);
                        maxShown = true;
                    }
                    row(u, p, n);
                }
                if (which == 0) { chargeScreen(p); chargeLight(p); }
                if (which == 2 && utility != null)
                    EvUtility.row(p, utility);
            } });
            tabs++;
        }
        Log.i(TAG, "ev: " + tabs + " tabs, " + items.size() + " settings from the EV3 table");
        return tabs > 0;
    }

    /** The car-off charging screen (ccnc-charge) shows on DC always, on AC only with this on. */
    private static void chargeScreen(Page p) {
        final Context x = p.context();
        p.toggle("Show Charging Screen on AC (L1/L2)", "The screen stays on while the car is off and charging.",
                new Fn.Bool() { @Override public boolean get() { return Sys.getInt(x, Charge.SCREEN_AC, 0) == 1; } },
                new Fn.SetBool() { @Override public void set(boolean on) { Sys.putInt(x, Charge.SCREEN_AC, on ? 1 : 0); } });
    }

    /** ccNC's green ambient light while charging (ccnc-charge's GlowService); only on a car with a green to choose. */
    private static void chargeLight(Page p) {
        final Context x = p.context();
        if (ChargeLight.green() == null && !dev.ccnc.settings.api.Demo.on()) return;
        p.toggle("Adaptive Ambient Lighting", "Ambient lights in the vehicle react to charging conditions.",
                new Fn.Bool() { @Override public boolean get() { return Sys.getInt(x, ChargeLight.SETTING, 1) != 0; } },
                new Fn.SetBool() { @Override public void set(boolean on) { Sys.putInt(x, ChargeLight.SETTING, on ? 1 : 0); } });
    }

    private static boolean isUtility(VehicleSectionUsm.Node n) { return n.text != null && n.text.toLowerCase(java.util.Locale.US).contains("utility"); }

    /** The stock Battery Conditioning switch: key 30003, or a switch worded so (not Winter Mode). */
    static boolean isConditioning(VehicleSectionUsm.Node n) {
        if (n.key == EvConditioning.KEY) return true;
        String t = n.text == null ? "" : n.text.toLowerCase(java.util.Locale.US);
        return n.key >= 30000 && n.key < 40000 && t.contains("conditioning") && !t.contains("winter");
    }

    /** Set when the EV page is built: this car has Battery Conditioning, so Winter Mode rows are left out. */
    private static volatile boolean hideWinter = true;

    /** Winter Mode (key 30004, or a switch worded so): hidden when the car has Battery Conditioning. */
    static boolean isWinter(VehicleSectionUsm.Node n) {
        return n.key == 30004 || (n.text != null && n.text.toLowerCase(java.util.Locale.US).contains("winter"));
    }

    /** "Battery Conditioning Mode" -> "Battery Conditioning", as the stock EV screen titles it. */
    static String conditioningTitle(String t) {
        String s = t == null ? "" : t.replaceFirst("(?i)\\s+mode$", "").trim();
        return s.length() > 0 ? s : "Battery Conditioning";
    }

    private static final int[] ORDER = {40012, 40013, 10002, 10007, 10008, 30003, 30004, 30006, 10010, 10009};

    /** 0 Charging, 1 Battery, 2 Driving, 3 More: by key, else by the setting's wording. */
    private static int group(VehicleSectionUsm.Node n) {
        int k = n.key;
        if (k == 40012 || k == 40013 || k == 10002 || k == 10007 || k == 10008) return 0;
        if (k == 30003 || k == 30004) return 1;
        if (k == 30006 || k == 10010 || k == 10009) return 2;
        String t = n.text == null ? "" : n.text.toLowerCase(java.util.Locale.US);
        if (t.contains("charg") || t.contains("plug")) return 0;
        if (t.contains("battery") || t.contains("winter") || t.contains("condition")) return 1;
        if (t.contains("regen") || t.contains("trailer") || t.contains("utility") || t.contains("drive") || t.contains("pedal")) return 2;
        return 3;
    }

    private static void sortByOrder(java.util.List<VehicleSectionUsm.Node> g) {
        java.util.Collections.sort(g, new java.util.Comparator<VehicleSectionUsm.Node>() {
            @Override public int compare(VehicleSectionUsm.Node a, VehicleSectionUsm.Node b) { return rank(a) - rank(b); }
        });
    }

    private static int rank(VehicleSectionUsm.Node n) {
        for (int i = 0; i < ORDER.length; i++) if (ORDER[i] == n.key) return i;
        return ORDER.length + (int) n.id;   // the rest in table order, after the known ones
    }

    /** The tab's guide picture: Charging the charger, Battery conditioning, Driving the regeneration level. */
    private static String tabArt(VehicleSectionUsm u, int group) {
        if (group == 0) return "ev_bg_charger";
        if (group == 1) return hideWinter ? "ev_bg_conditioning_mode" : null;   // without conditioning: Winter Mode, no picture
        if (group == 2) { String r = optionArt(10010, u.value(10010)); return r != null ? r : "ev_bg_smart_regeneration_distance_02"; }
        return null;
    }

    /** The picture for an option (its key), or null. */
    private static String optionArt(int setting, int option) {
        switch (option) {
            case 20017: return "ev_bg_locking_mode_01";   // Always
            case 20018: return "ev_bg_locking_mode_00";   // While Charging
            case 20019: return "ev_bg_locking_mode_02";   // Do not lock
            case 20020: return "ev_bg_voice_prompts_03";  // High
            case 20021: return "ev_bg_voice_prompts_02";
            case 20022: return "ev_bg_voice_prompts_01";
            case 20023: return "ev_bg_voice_prompts_00";  // Off
            case 20030: return "ev_bg_smart_regen_strong";
            case 20031: return "ev_bg_smart_regen_medium";
            case 20032: return "ev_bg_smart_regen_gentle";
        }
        if (setting == 10002) return "ev_bg_current";
        return null;
    }

    private static final java.util.Map<String, android.graphics.Bitmap> ART = new java.util.HashMap<String, android.graphics.Bitmap>();

    /** assets/ccnc/evset/<name>.png, or null (a build without the art shows no picture). */
    private static synchronized android.graphics.Bitmap art(Context x, String name) {
        if (name == null) return null;
        if (ART.containsKey(name)) return ART.get(name);
        android.graphics.Bitmap b = null;
        java.io.InputStream in = null;
        try { in = x.getAssets().open("ccnc/evset/" + name + ".png"); b = android.graphics.BitmapFactory.decodeStream(in); }
        catch (Throwable ignored) { }
        finally { if (in != null) try { in.close(); } catch (Throwable ignored) { } }
        ART.put(name, b);
        return b;
    }

    private static final String[] PCT = {"50%", "60%", "70%", "80%", "90%", "100%"};

    /** Like VehicleSection.fill; EV levels (4xxxx: charge limits) are a 50-100 % choice, as the stock EV3 offers. */
    private static void fill(final VehicleSectionUsm u, Page p, VehicleSectionUsm.Node parent) {
        u.attach(p.host());
        for (final VehicleSectionUsm.Node n : u.visible(parent)) row(u, p, n);
    }

    /** One setting: a switch (3xxxx), a choice of options (1xxxx, with its picture), a charge limit (4xxxx) or a menu. */
    private static void row(final VehicleSectionUsm u, Page p, final VehicleSectionUsm.Node n) {
        if (hideWinter && isWinter(n)) return;
        final int k = n.key;
        final Context x = p.context();
        if (k >= 30000 && k < 40000) {
            p.toggle(n.text,
                    new Fn.Bool() { @Override public boolean get() { return u.value(k) == 1; } },
                    new Fn.SetBool() { @Override public void set(boolean on) { u.set(k, on ? 1 : 0); } });
        } else if (k >= 10000 && k < 20000) {
            final java.util.List<VehicleSectionUsm.Node> opts = new java.util.ArrayList<VehicleSectionUsm.Node>();
            final java.util.List<VehicleSectionUsm.Node> subs = new java.util.ArrayList<VehicleSectionUsm.Node>();
            for (VehicleSectionUsm.Node o : u.visible(n)) {
                if (o.key >= 20000 && o.key < 30000) opts.add(o);
                else if (o.key >= 30000 && o.key < 40000) subs.add(o);   // e.g. Link to Navigation Route
            }
            if (opts.isEmpty()) return;
            final String[] labels = new String[opts.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = opts.get(i).text;
            final Fn.Int get = new Fn.Int() { @Override public int get() {
                int v = u.value(k);
                for (int i = 0; i < opts.size(); i++) if (opts.get(i).key == v) return i;
                return -1;
            } };
            final Fn.SetInt set = new Fn.SetInt() { @Override public void set(int i) { if (i >= 0 && i < opts.size()) u.set(k, opts.get(i).key); } };
            p.drill(n.text, new Fn.Str() { @Override public String get() { int i = get.get(); return i >= 0 ? labels[i] : null; } },
                    new Fn.Build() { @Override public void build(Page q) {
                        u.attach(q.host());
                        q.guideImage(art(x, optionArt(k, u.value(k))));
                        q.radios(labels, get, set);
                        for (VehicleSectionUsm.Node sn : subs) row(u, q, sn);
                    } });
        } else if (k >= 40000 && k < 50000) {
            final int flag = k == DC ? TARGET_SOC_QUICK : k == AC ? TARGET_SOC_SLOW : -1;
            if (flag < 0 || !canWriteLimits(x)) {
                // read only: an unknown level, or a firmware without HEVManager.setTargetSOCext
                int v = u.value(k);
                p.info(n.text, v >= 50 && v <= 100 ? v + "%" : null);
                return;
            }
            p.choice(n.text, PCT,
                    new Fn.Int() { @Override public int get() { int v = u.value(k); return v >= 50 && v <= 100 && v % 10 == 0 ? (v - 50) / 10 : -1; } },
                    new Fn.SetInt() { @Override public void set(int i) { if (i >= 0 && i < PCT.length) writeLimit(x, u, k, flag, 50 + i * 10); } });
        } else if (k < 10000) {
            if (!u.visible(n).isEmpty())
                p.drill(n.text, null, new Fn.Build() { @Override public void build(Page q) {
                    String t = n.text == null ? "" : n.text.toLowerCase(java.util.Locale.US);
                    if (t.contains("plug")) q.guideImage(art(x, "ev_bg_plugncharge"));
                    else if (t.contains("utility")) q.guideImage(art(x, "ev_bg_utility_minimizelight_on"));
                    fill(u, q, n);
                } });
        }
    }

    /** Charge limit in %, as EV3 shows it, or null when not reported. */
    static String pct(Context x, int flag) {
        int v = limitNow(x, flag);
        return v > 0 ? v + "%" : null;
    }

    static final int DC = 40012, AC = 40013;
    private static final String HEV = "com.hkmc.hev.HEVManager";
    /** Per flag: the latest write's number (a later write makes earlier checks stand down). */
    private static final java.util.Map<Integer, Integer> wanted = new java.util.concurrent.ConcurrentHashMap<Integer, Integer>();
    private static int writes;

    static boolean canWriteLimits(Context x) { return dev.ccnc.settings.api.Car.hasMethod(dev.ccnc.settings.api.Car.manager(x, HEV), "setTargetSOCext"); }

    /** The limit the car reports for TARGET_SOC_SLOW / _QUICK, in % (EV3: raw x 0.5, valid 50..100); -1 when not reported. */
    static int limitNow(Context x, int flag) {
        int raw = dev.ccnc.settings.api.Car.getInt(dev.ccnc.settings.api.Car.manager(x, HEV), "getHEVStatus", flag, -1);
        float v = raw * 0.5f;
        Log.i(TAG, "ev: flag " + flag + " = " + raw);
        return v >= 50f && v <= 100f ? Math.round(v) : -1;
    }

    /** Max. % Charge as EV3 writes it: setTargetSOCext(AC, DC, 255, 255) in 0.5 % units; then read back twice. */
    static boolean writeLimit(final Context x, final VehicleSectionUsm u, final int key, final int flag, final int pct) {
        final int half = Math.round(pct / 0.5f);
        int ac = flag == TARGET_SOC_SLOW ? half : 255, dc = flag == TARGET_SOC_QUICK ? half : 255;
        boolean ok = dev.ccnc.settings.api.Car.invoke(dev.ccnc.settings.api.Car.manager(x, HEV), "setTargetSOCext",
                new Class<?>[] { int.class, int.class, int.class, int.class }, ac, dc, 255, 255);
        String which = flag == TARGET_SOC_QUICK ? "DC" : "AC";
        Log.i(TAG, "ev: charge limit " + which + " -> " + pct + "%: setTargetSOCext(" + ac + ", " + dc + ", 255, 255) " + (ok ? "sent" : "failed"));
        if (!ok) { dev.ccnc.common.Notice.warn(x, "Couldn't change the charge limit."); return false; }
        final int n = ++writes;
        wanted.put(flag, n);
        u.local(key, pct);
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.postDelayed(check(x, u, key, flag, pct, n, which, false), 2500);
        h.postDelayed(check(x, u, key, flag, pct, n, which, true), 7000);
        return true;
    }

    private static Runnable check(final Context x, final VehicleSectionUsm u, final int key, final int flag, final int pct,
                                  final int n, final String which, final boolean last) {
        return new Runnable() { @Override public void run() {
            Integer w = wanted.get(flag);
            if (w == null || w != n) return;   // changed again since
            int now = limitNow(x, flag);
            if (now == pct) {
                wanted.remove(flag);
                Log.i(TAG, "ev: charge limit " + which + " now " + now + "% (confirmed)");
                u.local(key, now);
                u.reread(key);
            } else if (last) {
                wanted.remove(flag);
                Log.w(TAG, "ev: charge limit " + which + " still " + now + "% after asking for " + pct + "%");
                if (now > 0) u.local(key, now);
                u.reread(key);
                dev.ccnc.common.Notice.warn(x, "The car didn't accept the new charge limit.");
            }
        } };
    }

    static String str(Context e, String name) {
        try {
            int id = e.getResources().getIdentifier(name, "string", EV3);
            return id == 0 ? null : e.getResources().getString(id);
        } catch (Throwable t) { return null; }
    }
}
