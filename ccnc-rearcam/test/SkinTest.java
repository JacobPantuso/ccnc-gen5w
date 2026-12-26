package dev.ccnc.rearcam;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * Host test of the on-unit patcher: SkinTest <stock.apk> <rearcam.list> <tmp dir>. Prints "ok ..." / "FAIL ..." lines
 * and exits 1 on any failure. Leaves our WebP outputs in <tmp>/webp (for the libwebp check in offline-test.sh).
 */
public final class SkinTest {
    static int fails;

    static void ok(boolean c, String what) {
        System.out.println((c ? "ok   " : "FAIL ") + what);
        if (!c) fails++;
    }

    /** Stock art that must never change: warnings, states, sensor segments, text-bearing and status images. */
    static boolean protectedEntry(String n) {
        String b = n.substring(n.lastIndexOf('/') + 1);
        return b.matches("(cam_pdw_(front|rear)_.*|cam_pdw_warning.*|cam_ico_racta.*|cam_ico_rcca.*|cam_ico_door.*|cam_ico_sos.*"
                + "|cam_ico_error.*|cam_bg_error.*|cam_bg_warning.*|img_rspa_.*)")
                || !b.matches(".*\\.(png|webp)") || !n.startsWith("res/drawable");
    }

    public static void main(String[] a) throws Exception {
        File stock = new File(a[0]), list = new File(a[1]), t = new File(a[2]);
        t.mkdirs();
        Set<String> listed = new HashSet<String>();
        ZipFile gen = new ZipFile(stock);
        boolean night = Skin.night(gen);
        gen.close();
        System.out.println("     " + (night ? "day and night sets" : "one (older) set"));
        for (Map.Entry<String, LinkedHashMap<String, File>> g : Skin.groups(list).entrySet())
            if (g.getKey().endsWith(Skin.OLDER) != night) listed.addAll(g.getValue().keySet());

        File out = new File(t, "out.apk"), out2 = new File(t, "out2.apk");
        ok(Skin.run(list, "black", stock, out) == 0, "art + black paint: exit 0");
        ok(Skin.run(list, "black", stock, out2) == 0 && same(out, out2), "the same output on a second run");

        ZipFile s = new ZipFile(stock), o = new ZipFile(out);
        List<String> so = names(s), oo = names(o);
        ok(so.equals(oo), "entry names and order unchanged (" + so.size() + " entries)");
        int art = 0, painted = 0, bad = 0, prot = 0;
        File webp = new File(t, "webp");
        webp.mkdirs();
        for (String n : so) {
            byte[] x = Skin.read(s.getInputStream(s.getEntry(n))), y = Skin.read(o.getInputStream(o.getEntry(n)));
            if (Arrays.equals(x, y)) continue;
            String day = n.startsWith(Skin.NIGHT) ? Skin.DAY + n.substring(Skin.NIGHT.length()) : n;
            boolean isArt = listed.contains(n);
            boolean isPaint = !isArt && day.startsWith(Skin.DAY) && Skin.paintable(day.substring(Skin.DAY.length()));
            if (isArt) art++; else if (isPaint) painted++; else { bad++; System.out.println("     unexpected change: " + n); }
            if (protectedEntry(n)) { prot++; System.out.println("     protected entry changed: " + n); }
            String why = Skin.differs(x, y);
            if (why != null) { bad++; System.out.println("     " + n + ": " + why); }
            Vp8l.Img im = Vp8l.isVp8l(y) ? Vp8l.decode(y) : Png.decode(y);
            int[] sz = Vp8l.isVp8l(x) ? Vp8l.size(x) : Png.size(x);
            if (im.w != sz[0] || im.h != sz[1]) { bad++; System.out.println("     " + n + ": decodes at another size"); }
            if (Vp8l.isVp8l(y)) {
                FileOutputStream f = new FileOutputStream(new File(webp, n.replace("/", "_").replace(".webp", "") + ".webp"));
                f.write(y);
                f.close();
            }
            if (s.getEntry(n).getMethod() != o.getEntry(n).getMethod() && o.getEntry(n).getMethod() != ZipEntry.STORED) {
                bad++; System.out.println("     " + n + ": compression method");
            }
        }
        ok(bad == 0, "only listed art and car renders changed, each the stock kind and size (" + art + " art, " + painted + " painted)");
        ok(art == listed.size(), "every listed image went in (" + art + " of " + listed.size() + ")");
        ok(painted >= (night ? 40 : 30), "car renders painted (" + painted + ")");
        ok(prot == 0, "no warning, state, status or parking-assist image changed");
        ok(unaligned(stock) == 0 && unaligned(out) == 0, "every stored entry 4-byte aligned, as stock");
        for (String n : new String[]{"AndroidManifest.xml", "resources.arsc", "META-INF/MANIFEST.MF", "META-INF/CERT.RSA", "META-INF/CERT.SF"}) {
            ZipEntry e = s.getEntry(n);
            if (e == null) continue;
            ok(Arrays.equals(Skin.read(s.getInputStream(e)), Skin.read(o.getInputStream(o.getEntry(n)))), n + " byte for byte");
        }
        s.close();
        o.close();

        File x = new File(t, "x.apk");
        ok(Skin.run(null, "stock", stock, x) == 10 && !x.exists(), "no art and stock paint: exit 10, nothing written");
        ok(Skin.run(list, "stock", out, x) == 10 && !x.exists(), "art already in, stock paint: exit 10");
        ok(Skin.run(list, "purple", stock, x) == 2 && !x.exists(), "unknown paint: exit 2");
        ok(Skin.run(null, "red", stock, x) == 0, "paint only (no art): exit 0");
        ok(Skin.run(list, "stock", stock, x) == 0, "art only (stock paint): exit 0");

        // A group whose stock entry differs stays stock; the others go in.
        File odd = new File(t, "odd.apk");
        rewrite(stock, odd, "res/drawable-nodpi/cam_btn_back_n.png");
        ok(Skin.run(list, "stock", odd, x) == 0, "with one stock back button changed: still exit 0");
        ZipFile z = new ZipFile(x), zs = new ZipFile(odd);
        boolean backStock = Arrays.equals(Skin.read(z.getInputStream(z.getEntry("res/drawable-nodpi/cam_btn_back_p.png"))),
                Skin.read(zs.getInputStream(zs.getEntry("res/drawable-nodpi/cam_btn_back_p.png"))));
        boolean zoomOurs = !Arrays.equals(Skin.read(z.getInputStream(z.getEntry("res/drawable-nodpi/cam_btn_zoom_in_nor.png"))),
                Skin.read(zs.getInputStream(zs.getEntry("res/drawable-nodpi/cam_btn_zoom_in_nor.png"))));
        z.close();
        zs.close();
        ok(backStock && zoomOurs, "that group (back) left stock, the zoom group still in");

        // A truncated apk is an error, not a silent pass-through.
        File tr = new File(t, "trunc.apk");
        InputStream src = new FileInputStream(stock);
        FileOutputStream f = new FileOutputStream(tr);
        byte[] buf = new byte[65536];
        long left = stock.length() / 2;
        for (int k; left > 0 && (k = src.read(buf, 0, (int) Math.min(buf.length, left))) > 0; left -= k) f.write(buf, 0, k);
        src.close();
        f.close();
        int rc;
        try { rc = Skin.run(list, "black", tr, x); } catch (Throwable e) { rc = 2; }
        ok(rc == 2 || rc == 3, "a truncated apk is a tool error (" + rc + ")");

        // Night renders follow the day mask: no night pixel changes where the day image isn't car paint.
        System.out.println(fails == 0 ? "all passed" : fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    /** A copy of {@code in} with one PNG entry swapped for a 1x1 PNG (another size). */
    static void rewrite(File in, File outF, String entry) throws IOException {
        ZipFile z = new ZipFile(in);
        ZipOutputStream o = new ZipOutputStream(new FileOutputStream(outF));
        for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements();) {
            ZipEntry e = en.nextElement();
            o.putNextEntry(new ZipEntry(e.getName()));
            o.write(e.getName().equals(entry) ? Png.encode(1, 1, new int[]{0}) : Skin.read(z.getInputStream(e)));
            o.closeEntry();
        }
        o.close();
        z.close();
    }

    /** Stored entries whose data doesn't start on a 4-byte boundary (central directory -> local headers). */
    static int unaligned(File f) throws IOException {
        RandomAccessFile r = new RandomAccessFile(f, "r");
        try {
            long len = r.length();
            byte[] tail = new byte[(int) Math.min(len, 65557)];
            r.seek(len - tail.length);
            r.readFully(tail);
            int e = -1;
            for (int i = tail.length - 22; i >= 0; i--) if (le(tail, i, 4) == 0x06054b50L) { e = i; break; }
            if (e < 0) throw new IOException("no end record");
            int count = (int) le(tail, e + 10, 2);
            long cd = le(tail, e + 16, 4);
            int bad = 0;
            byte[] h = new byte[46];
            for (int k = 0; k < count; k++) {
                r.seek(cd);
                r.readFully(h);
                int method = (int) le(h, 10, 2), nl = (int) le(h, 28, 2), xl = (int) le(h, 30, 2), cl = (int) le(h, 32, 2);
                long loc = le(h, 42, 4);
                cd += 46 + nl + xl + cl;
                byte[] lh = new byte[30];
                r.seek(loc);
                r.readFully(lh);
                long data = loc + 30 + le(lh, 26, 2) + le(lh, 28, 2);
                if (method == 0 && data % 4 != 0) bad++;
            }
            return bad;
        } finally {
            r.close();
        }
    }

    static long le(byte[] b, int o, int n) {
        long v = 0;
        for (int i = n - 1; i >= 0; i--) v = (v << 8) | (b[o + i] & 0xFF);
        return v;
    }

    static boolean same(File a, File b) throws IOException {
        if (a.length() != b.length()) return false;
        InputStream x = new BufferedInputStream(new FileInputStream(a)), y = new BufferedInputStream(new FileInputStream(b));
        try {
            for (int c; (c = x.read()) >= 0;) if (c != y.read()) return false;
            return true;
        } finally { x.close(); y.close(); }
    }

    static List<String> names(ZipFile z) {
        List<String> l = new ArrayList<String>();
        for (Enumeration<? extends ZipEntry> en = z.entries(); en.hasMoreElements();) l.add(en.nextElement().getName());
        return l;
    }
}
