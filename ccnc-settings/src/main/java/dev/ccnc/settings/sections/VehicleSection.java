package dev.ccnc.settings.sections;

import android.content.Context;
import android.content.Intent;
import dev.ccnc.settings.api.Host;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.ccnc.settings.api.Category;
import dev.ccnc.settings.api.Fn;
import dev.ccnc.settings.api.Page;
import dev.ccnc.settings.api.Section;
import dev.ccnc.settings.sections.VehicleSectionUsm.Node;

/**
 * Vehicle (stock classId com.android.vehiclesettings.VehicleSetting). Left list = the stock Vehicle Settings
 * menus this car has (stock order and feature checks, see VehicleSectionUsm), right = their items from the stock
 * app's item table, with values read / changed through the stock app's smart-control receiver (USM path).
 * Level items (4xxxx: e.g. a volume or brightness step) get a slider only when the stock answer gives their range
 * (minValue / maxValue); otherwise they're READ ONLY, since a safety-related level must not be written outside its
 * range. A radio group the stock table lists switches under (Parking Safety: Surround View Monitor Auto On) opens a page
 * with its options and those switches, as stock does. The head-up display's image Height / Rotation / Brightness aren't in the stock table: HudPosition adds them
 * to the Head-Up Display tab. A stock group whose children this car doesn't report is left out.
 * Creta delegates unverified and driving-related changes to the car's own screen. Only verified
 * binary SmartControl switches are changed inline.
 * Writes are NOT tested on the car.
 */
public final class VehicleSection extends Section {
    @Override public String classId() { return "com.android.vehiclesettings.VehicleSetting"; }
    @Override public int treeNode() { return 1013; }
    @Override public String icon() { return "set_ic_menu_vehicle"; }

    /** Stock left-menu order (uiUtils.checkFirstViewType): DA, DM, ECO, ASD, HUD, Cluster, Climate, Seat, Light, Door, DKey, Conv. */
    private static final int[] ORDER = {3315, 3316, 3318, 3326, 3314, 3321, 3317, 3323, 3319, 3320, 3324, 3322};

    private static final int HUD = 3314;

    /** ccNC Driver Assistance art (guide area) per stock DA group (item key in the stock table). */
    private static final Map<Integer, String> DA_ART = new HashMap<Integer, String>();
    static {
        DA_ART.put(14, "usm_da_001");                                 // Driving Convenience
        DA_ART.put(38, "set_bg_sound_driver_assistance_warning");    // Warning Volume
        DA_ART.put(40, "set_bg_sound_driver_assistance_warning");    // Warning Method
        DA_ART.put(53, "usm_da_005_02_sedan");                        // Driving Safety
    }

    @Override public boolean ready(Context x) { return VehicleSectionUsm.get(x).settled(); }
    @Override public void prepare(Context x) { VehicleSectionUsm.get(x).prepare(); }

    @Override public void build(Category c) {
        final VehicleSectionUsm u = VehicleSectionUsm.get(c.context());
        boolean dkDone = false, added = false;
        final boolean creta = dev.ccnc.common.Creta.is();
        List<Node> menus = u.menus();
        u.prefetch(menus);
        for (int minor : ORDER) {
            for (final Node m : menus) {
                if (m.minor != minor || m.minor == 3324 && dkDone) continue;
                Boolean ok = u.menuSupported(minor);
                // stock check decides; if it can't run here, the stock getters' answers do
                if (Boolean.FALSE.equals(ok) || ok == null && u.visible(m).isEmpty()) continue;
                if (m.minor == 3324) { if (!creta && u.visible(m).isEmpty()) continue; dkDone = true; }
                added = true;
                c.tab(title(c, u, m), new Fn.Build() {
                    @Override public void build(Page p) {
                        if (creta) stockRow(p, m);
                        if (!fill(u, p, m, m) && !creta && m.minor == HUD) HudPosition.row(p);
                    }
                });
            }
        }
        if (creta && !added) c.tab("Vehicle Settings", new Fn.Build() {
            @Override public void build(Page p) { stockRow(p, null); }
        });
    }

    private static void stockRow(Page p, final Node menu) {
        p.button("Open Vehicle Settings", new Fn.Act() {
            @Override public void run(Host h) { openStock(h, menu); }
        });
    }

    private static void openStock(Host h, Node menu) {
        Intent i = new Intent(Intent.ACTION_MAIN).setClassName(VehicleSectionUsm.PKG, "com.android.vehiclesettings.VehicleSetting");
        // VehicleSetting.setVisibleFromSearch expects the tab's own lid, never a setting id.
        if (menu != null && menu.name != null && menu.name.startsWith("LID")) {
            i.putExtra("SSEARCH_STATUS", true).putExtra("SSEARCH_TAB", menu.name);
        }
        try { h.activity().startActivity(i); }
        catch (RuntimeException e) { dev.ccnc.common.Notice.warn(h.activity(), "Vehicle Settings unavailable"); }
    }

    private static String title(Category c, VehicleSectionUsm u, Node m) {
        switch (m.minor) {
            case 3315: return c.word(20001, m.text);
            case 3316: return c.word(21001, m.text);
            case 3318: return c.word(22001, m.text);
            case 3323: return c.word(23001, m.text);
            case 3319: return c.word(24001, m.text);
            case 3320: return c.word(25001, m.text);
            case 3324: return c.word(26001, m.text);
            case 3322: return c.word(27001, m.text);
            case 3326: return c.word(28001, m.text);
            case 3317: return c.word(29001, m.text);
            default: return m.text;
        }
    }

    /**
     * This car's table has the single custom colour row (761, or 772). It's a page row with no items, which visible()
     * never reports, and the table keeps a key only under its first parent (761 can be listed under several), so the
     * whole tree is searched rather than the colour group's own rows.
     */
    private static boolean hasCustom(VehicleSectionUsm u, Node group) {
        for (Node o : group.kids) if (o.key == CustomAmbient.CUSTOM || o.key == CustomAmbient.CUSTOM_HMC) return true;
        for (Node m : u.menus()) if (holds(m)) return true;
        return false;
    }

    private static boolean holds(Node n) {
        if (n.key == CustomAmbient.CUSTOM || n.key == CustomAmbient.CUSTOM_HMC) return true;
        for (Node k : n.kids) if (holds(k)) return true;
        return false;
    }

    /** Draws parent's items; true when the HUD sliders went into its Display Control group. */
    private static boolean fill(final VehicleSectionUsm u, Page p, Node parent, final Node menu) {
        u.attach(p.host());
        return fill(u, p, parent, u.visible(parent), menu);
    }

    private static boolean fill(final VehicleSectionUsm u, Page p, final Node parent, List<Node> rows, final Node menu) {
        boolean hudDone = false;
        String art = parent.major == 3315 || parent.key == 14 || parent.key == 38 || parent.key == 40 || parent.key == 53 ? DA_ART.get(parent.key) : null;
        if (art != null) p.guide(art);
        for (final Node n : rows) {
            final int k = n.key;
            if (dev.ccnc.common.Creta.is() && k >= 10000 && !u.direct(k)) {
                if (k == CustomAmbient.COLOR_GROUP && hasCustom(u, n) && u.known(k) > 0) CretaAmbient.add(p);
                p.value(n.text, new Fn.Str() {
                    @Override public String get() {
                        int v = u.value(k);
                        if (k >= 30000 && k < 40000 && (v == 0 || v == 1)) return v == 1 ? "On" : "Off";
                        for (Node opt : n.kids) if (opt.key == v) return opt.text;
                        return "Vehicle Settings";
                    }
                }, new Fn.Act() { @Override public void run(Host h) { openStock(h, menu); } });
            } else if (k >= 30000 && k < 40000) {
                p.toggle(n.text,
                        new Fn.Bool() { @Override public boolean get() { return u.value(k) == 1; } },
                        new Fn.SetBool() { @Override public void set(boolean on) { u.set(k, on ? 1 : 0); } });
            } else if (k >= 10000 && k < 20000) {
                final List<Node> opts = new ArrayList<Node>();
                for (Node o : u.visible(n)) if (o.key >= 20000 && o.key < 30000) opts.add(o);
                final List<Node> nested = u.nested(n);
                // the group itself isn't on this car, only something the stock table lists under it
                if (!u.leafOk(n) || opts.isEmpty()) { fill(u, p, n, nested, menu); continue; }
                final String[] labels = new String[opts.size()];
                for (int i = 0; i < labels.length; i++) labels[i] = opts.get(i).text;
                final Fn.Int get = new Fn.Int() { @Override public int get() {
                    int v = u.value(k);
                    for (int i = 0; i < opts.size(); i++) if (opts.get(i).key == v) return i;
                    return -1;
                } };
                final Fn.SetInt set = new Fn.SetInt() { @Override public void set(int i) {
                    if (i >= 0 && i < opts.size()) u.set(k, opts.get(i).key);
                } };
                if (nested.isEmpty()) p.choice(n.text, labels, get, set);
                else p.drill(n.text, new Fn.Str() { @Override public String get() {
                    int i = get.get();
                    return i >= 0 && i < labels.length ? labels[i] : null;
                } }, new Fn.Build() { @Override public void build(Page q) {
                    u.attach(q.host());
                    q.radios(labels, get, set);
                    fill(u, q, n, u.nested(n), menu);
                } });
                if (k == CustomAmbient.COLOR_GROUP && hasCustom(u, n) && CustomAmbient.supported()) {
                    final String t = p.word(24016, "Set Custom Color");
                    // the colour list has no custom option, so this row says when the custom colour is the one in use
                    p.drill(t, new Fn.Str() { @Override public String get() {
                        int v = u.value(k);
                        return v == CustomAmbient.CUSTOM || v == CustomAmbient.CUSTOM_HMC ? "In Use" : null;
                    } }, new Fn.Build() { @Override public void build(final Page q) {
                        final android.content.Context ctx = q.context();
                        q.palette(CustomAmbient.colours(),
                                new Fn.Int() { @Override public int get() {
                                    int v = u.value(k);
                                    return v == CustomAmbient.CUSTOM || v == CustomAmbient.CUSTOM_HMC ? CustomAmbient.picked(ctx) : -1;
                                } },
                                new Fn.SetInt() { @Override public void set(int i) { CustomAmbient.apply(ctx, u, i); } });
                    } });
                }
            } else if (k >= 40000 && k < 50000) {
                // Level: a slider within the range the stock answer gave; without one it is not written from here
                // (a safety-related level must not be set outside its range): read only.
                if (u.hasRange(k)) {
                    final int lo = u.min(k, 0), hi = u.max(k, 0);
                    p.slider(n.text, lo, hi,
                            new Fn.Int() { @Override public int get() { int v = u.value(k); return v < lo ? lo : v > hi ? hi : v; } },
                            new Fn.SetInt() { @Override public void set(int v) { if (v >= lo && v <= hi) u.set(k, v); } });
                } else {
                    final int v = u.value(k);
                    p.info(n.text, v < 0 ? null : String.valueOf(v));
                }
            } else if (k < 10000) {
                if (!u.visible(n).isEmpty()) {
                    final boolean hud = !dev.ccnc.common.Creta.is() && !hudDone && parent.minor == HUD && HudPosition.isDisplayControl(p.context(), n.text);
                    if (hud) hudDone = true;
                    p.drill(n.text, null, new Fn.Build() { @Override public void build(Page q) {
                        if (hud) HudPosition.sliders(q);
                        fill(u, q, n, menu);
                    } });
                }
                // a group none of whose items this car reports: nothing to show
            }
        }
        return hudDone;
    }

}
