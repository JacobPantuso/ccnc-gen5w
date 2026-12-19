package dev.ccnc.valet;

import java.io.*;
import java.util.*;

/**
 * Host check of the patched layouts: {@code LayoutTest <aapt2> <patched.apk>}. For each valet layout and each of its
 * three folders, compares ours with the stock one (from the stock
 * apk next to it: {@code stock.apk} in the same folder). Views are matched by resource id (ours are compiled at the
 * stock ids), named from the stock resource table:
 * <ul>
 * <li>every id the stock layout has (except the title bar's, which the code never looks up) is in ours, on a view of
 *     the same class: the code's findViewById + casts keep working;</li>
 * <li>ours has no id the stock layout doesn't;</li>
 * <li>the root is a ViewGroup, and the direct parents of valet_driving_time / valet_driving_distance are LinearLayouts
 *     (X() casts their LayoutParams in modes 0 and 2);</li>
 * <li>every resource reference is one of the stock ids in stock-ids.txt.</li>
 * </ul>
 */
public final class LayoutTest {
    static final String[] LAYOUTS = {"valet_mode_management_new", "valet_mode_screen_lock", "valet_mode_digital_key_screen_lock"};
    static final String[] DIRS = {"layout", "layout-hdpi", "layout-w1280dp"};
    static final Set<String> UNUSED = new HashSet<String>(Arrays.asList("id/textView1", "id/RelativeLayout_titleBarArea", "id/imageView1"));
    static final Set<String> GROUPS = new HashSet<String>(Arrays.asList("RelativeLayout", "LinearLayout", "FrameLayout", "GridLayout"));

    static final class Node {
        final String cls; final Node parent; final List<String> refs = new ArrayList<String>(); String id;
        Node(String cls, Node parent) { this.cls = cls; this.parent = parent; }
    }

    public static void main(String[] a) throws Exception {
        String aapt2 = a[0];
        File out = new File(a[1]), stock = new File(out.getParentFile(), "stock.apk");
        Map<String, String> names = names(aapt2, stock);            // every stock 0x7f... -> type/name
        Map<String, String> ids = new HashMap<String, String>();   // the ones stock-ids.txt lists
        BufferedReader r = new BufferedReader(new FileReader("stock-ids.txt"));
        for (String l; (l = r.readLine()) != null;) {
            if (l.startsWith("#") || l.isEmpty()) continue;
            String[] p = l.split(" ");
            ids.put(p[1], p[0]);
            if (!p[0].equals(names.get(p[1]))) throw new IOException(l + ": stock has " + names.get(p[1]));
        }
        r.close();
        List<String> bad = new ArrayList<String>();
        int checked = 0;
        for (String name : LAYOUTS)
            for (String dir : DIRS) {
                String e = "res/" + dir + "/" + name + ".xml";
                List<Node> ours = tree(aapt2, out, e), theirs = tree(aapt2, stock, e);
                Map<String, Node> o = byId(ours, names, ids, bad, e), s = byId(theirs, names, null, null, e);
                if (!GROUPS.contains(ours.get(0).cls)) bad.add(e + ": root is " + ours.get(0).cls);
                for (Map.Entry<String, Node> x : s.entrySet()) {
                    if (UNUSED.contains(x.getKey())) continue;
                    Node n = o.get(x.getKey());
                    if (n == null) bad.add(e + ": no " + x.getKey());
                    else if (!n.cls.equals(x.getValue().cls)) bad.add(e + ": " + x.getKey() + " is " + n.cls + ", stock " + x.getValue().cls);
                }
                for (String k : o.keySet()) if (!s.containsKey(k)) bad.add(e + ": new id " + k);
                for (String k : new String[]{"id/valet_driving_time", "id/valet_driving_distance"}) {
                    Node n = o.get(k);
                    if (n != null && !n.parent.cls.equals("LinearLayout")) bad.add(e + ": " + k + "'s parent is " + n.parent.cls);
                }
                checked++;
            }
        for (String b : bad) System.out.println(b);
        System.out.println(checked + " layouts: stock ids and classes kept, parents and references checked");
        System.exit(bad.isEmpty() ? 0 : 1);
    }

    /** Views by their id's stock name ("id/x"); with {@code ids}, also checks every reference is a listed stock id. */
    static Map<String, Node> byId(List<Node> nodes, Map<String, String> names, Map<String, String> ids, List<String> bad, String e) {
        Map<String, Node> m = new LinkedHashMap<String, Node>();
        for (Node n : nodes) {
            if (ids != null) {
                for (String ref : n.refs) if (!ids.containsKey(ref)) bad.add(e + ": unknown reference " + ref);
                if (n.id != null && !ids.containsKey(n.id)) bad.add(e + ": unknown id " + n.id);
            }
            if (n.id == null) continue;
            String key = names.get(n.id);
            if (key == null) key = n.id;
            if (m.put(key, n) != null) bad.add(e + ": " + key + " twice");
        }
        return m;
    }

    /** The stock resource table's ids and names, from aapt2's dump. */
    static Map<String, String> names(String aapt2, File apk) throws Exception {
        Process p = new ProcessBuilder(aapt2, "dump", "resources", apk.getPath()).redirectErrorStream(true).start();
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
        Map<String, String> m = new HashMap<String, String>();
        for (String l; (l = r.readLine()) != null;) {
            l = l.trim();
            if (!l.startsWith("resource 0x")) continue;
            String[] f = l.split(" ");
            m.put("0x" + f[1].substring(2), f[2]);
        }
        p.waitFor();
        if (m.isEmpty()) throw new IOException("no resources in " + apk);
        return m;
    }

    /** The views of one layout, in document order, from aapt2's xmltree dump. Stock ids come back as "id/name". */
    static List<Node> tree(String aapt2, File apk, String entry) throws Exception {
        Process p = new ProcessBuilder(aapt2, "dump", "xmltree", "--file", entry, apk.getPath()).redirectErrorStream(true).start();
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
        List<Node> nodes = new ArrayList<Node>();
        Deque<int[]> depth = new ArrayDeque<int[]>();
        Deque<Node> stack = new ArrayDeque<Node>();
        Node cur = null;
        for (String l; (l = r.readLine()) != null;) {
            int ind = 0;
            while (ind < l.length() && l.charAt(ind) == ' ') ind++;
            String t = l.substring(ind);
            if (t.startsWith("E: ")) {
                while (!depth.isEmpty() && depth.peek()[0] >= ind) { depth.pop(); stack.pop(); }
                cur = new Node(t.substring(3, t.indexOf(' ', 3)), stack.peek());
                nodes.add(cur);
                depth.push(new int[]{ind});
                stack.push(cur);
            } else if (t.startsWith("A: ") && cur != null) {
                int at = t.indexOf("=@");
                if (at >= 0) {
                    String ref = t.substring(at + 2).split(" ")[0];
                    if (t.contains(":id(0x010100d0)")) cur.id = ref;
                    else cur.refs.add(ref);
                }
            }
        }
        if (p.waitFor() != 0 || nodes.isEmpty()) throw new IOException("aapt2 can't read " + entry + " in " + apk);
        return nodes;
    }
}
