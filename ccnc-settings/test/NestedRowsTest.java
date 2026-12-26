package dev.ccnc.settings.sections;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Off-car: what the stock table lists under a radio group beside its options is shown as far as the car has it
 * (Parking Safety: Surround View Monitor Auto On). With a tab-separated "key parent name" file of a car's own table as
 * the argument, every row of it must be reachable from its menu.
 */
public class NestedRowsTest {
    static int ok, bad;
    static void is(String what, Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) ok++; else { bad++; System.out.println("FAIL " + what + ": " + got + ", want " + want); }
    }
    static VehicleSectionUsm car(int root, Map<Integer, Integer> vals) throws Exception {
        Field f = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe"); f.setAccessible(true);
        VehicleSectionUsm u = (VehicleSectionUsm) f.getType().getMethod("allocateInstance", Class.class).invoke(f.get(null), VehicleSectionUsm.class);
        Field v = VehicleSectionUsm.class.getDeclaredField("vals"); v.setAccessible(true); v.set(u, new ConcurrentHashMap<Integer, Integer>(vals));
        Field r = VehicleSectionUsm.class.getDeclaredField("rootMajor"); r.setAccessible(true); r.set(u, root);
        return u;
    }
    static VehicleSectionUsm.Node n(int key, VehicleSectionUsm.Node in) {
        VehicleSectionUsm.Node n = new VehicleSectionUsm.Node(); n.key = key; n.text = "" + key; if (in != null) in.kids.add(n); return n;
    }
    static String keys(List<VehicleSectionUsm.Node> l) { StringBuilder b = new StringBuilder(); for (VehicleSectionUsm.Node n : l) b.append(n.key).append(' '); return b.toString().trim(); }
    static Map<Integer, Integer> vals(int... kv) { Map<Integer, Integer> m = new HashMap<Integer, Integer>(); for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]); return m; }

    /** Every row the screen reaches: the same steps as VehicleSection.fill(). */
    static void walk(VehicleSectionUsm u, List<VehicleSectionUsm.Node> rows, Set<Integer> seen) {
        for (VehicleSectionUsm.Node n : rows) {
            seen.add(n.key);
            if (n.key >= 10000 && n.key < 20000) walk(u, u.nested(n), seen);
            else if (n.key < 10000) walk(u, u.visible(n), seen);
        }
    }

    public static void main(String[] a) throws Exception {
        VehicleSectionUsm.Node m = n(53, null), ps = n(10083, m);
        n(20089, ps); n(20090, ps); n(30084, ps); n(30085, ps);
        VehicleSectionUsm.Node cam = n(200, ps); n(30201, cam);
        VehicleSectionUsm u = car(3300, vals(10083, 20089, 30084, 0, 30085, -1, 30201, -1));
        is("switch the car has, off", keys(u.nested(ps)), "30084");
        is("group shown", keys(u.visible(m)), "10083");
        u = car(3300, vals(10083, -1, 30084, 1));
        is("group missing, switch there", keys(u.visible(m)) + "/" + u.leafOk(ps) + "/" + keys(u.nested(ps)), "10083/false/30084");
        u = car(3300, vals(10083, -1, 30084, -1, 30085, -1, 30201, -1));
        is("nothing there", keys(u.visible(m)), "");
        u = car(3300, vals(10083, 20089, 30201, 1));
        is("sub-group", keys(u.nested(ps)), "200");
        u = car(-1, vals(10083, -1, 30084, 1));
        is("EV app's table unchanged", keys(u.visible(m)), "");
        VehicleSectionUsm.Node col = n(10753, null); n(CustomAmbient.CUSTOM, col); n(CustomAmbient.CUSTOM_HMC, col); n(20761, col);
        for (VehicleSectionUsm.Node k : col.kids) if (k.key < 10000) n(40000 + k.key, k);
        u = car(3300, vals(10753, 20761, 40000 + CustomAmbient.CUSTOM, 1, 40000 + CustomAmbient.CUSTOM_HMC, 1));
        is("custom colour keeps its own row only", keys(u.nested(col)), "");
        if (a.length > 0) table(a[0]);
        System.out.println("nested rows: " + ok + " passed, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }

    static void table(String file) throws Exception {
        Map<Integer, VehicleSectionUsm.Node> by = new LinkedHashMap<Integer, VehicleSectionUsm.Node>(); Map<Integer, String> name = new HashMap<Integer, String>(); Map<Integer, Integer> par = new HashMap<Integer, Integer>(), v = new HashMap<Integer, Integer>();
        for (String l : new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(file)), "UTF-8").split("\n")) {
            String[] c = l.split("\t"); int k = Integer.parseInt(c[0]);
            if (k <= 1 || by.containsKey(k)) continue;
            by.put(k, n(k, null)); par.put(k, Integer.parseInt(c[1])); name.put(k, c[2]); v.put(k, 1);
        }
        List<VehicleSectionUsm.Node> top = new ArrayList<VehicleSectionUsm.Node>();
        for (VehicleSectionUsm.Node n : by.values()) {
            VehicleSectionUsm.Node p = par.get(n.key) == n.key ? null : by.get(par.get(n.key));
            if (p == null) top.add(n); else p.kids.add(n);
        }
        VehicleSectionUsm u = car(3300, v); Set<Integer> seen = new HashSet<Integer>(); int leaves = 0;
        List<VehicleSectionUsm.Node> roots = new ArrayList<VehicleSectionUsm.Node>(); for (VehicleSectionUsm.Node n : top) if (n.key < 20000) roots.add(n);
        walk(u, roots, seen);
        StringBuilder miss = new StringBuilder(), loose = new StringBuilder(), option = new StringBuilder();
        for (VehicleSectionUsm.Node n : by.values()) {
            if (n.key >= 20000 && n.key < 30000 || n.key < 10000) continue;
            leaves++;
            int g = par.get(n.key);
            boolean opt = false;   // under one option, at any depth
            for (Integer q = par.get(n.key), last = n.key; q != null && !q.equals(last); last = q, q = par.get(q)) opt |= q >= 20000 && q < 30000;
            if (opt) { option.append(' ').append(name.get(n.key)); continue; }
            if (g == CustomAmbient.CUSTOM || g == CustomAmbient.CUSTOM_HMC) continue;   // has its own row
            if (top.contains(n) && n.key >= 20000) loose.append(' ').append(n.key).append(':').append(name.get(n.key));
            else if (!seen.contains(n.key)) miss.append(' ').append(n.key).append(':').append(name.get(n.key));
        }
        is("rows not reached", miss.toString().trim(), "");
        System.out.println("table: " + leaves + " settings; without a parent (not drawn, as before):" + loose);
        System.out.println("under one option of a choice (not drawn, as before):" + option);
    }
}
