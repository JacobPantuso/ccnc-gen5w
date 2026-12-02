package dev.ccnc.naviskin;

import java.io.*;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * ccNC colours for the stock navigation engine's own UI (map buttons, menus, search, lists, keyboard, popups).
 *
 * The MnSoft ExSL engine draws that UI from the image pack {@code /storage/navi2/navi/BIN/G4x/oem_std5_*.npkg} on the
 * map storage (read in place; the engine code itself is encrypted and is not touched). Layout of a pack, as read from
 * the STD5W.NAM 250807 packs (no checksum anywhere; the RINM image ids are name hashes, not content hashes):
 * <pre>
 *   "PRNM" u32 version(1000) u32 blocks(2) char[20] date
 *   blocks x { u32 tag, u32 offset, u32 size }             tag 0x4bd448bb = RINM images, 0x4bd47202 = RSNM scenes
 *   RINM: "RINM0001" char[20] date, u32 n, n x 24-byte keys (name hash, region, theme, flags, id),
 *         n x {u32 id, u32 off, u32 size}, then the images (offsets from the RINM start). An image: u16 w, u16 h, u8 kind (0 plain, 1/2 9-patch),
 *         u8 bytes per pixel (4 RGBA / 3 RGB), u16 0, u32 zlib size, kind-specific stretch data, zlib(raw pixels).
 *   RSNM: scene (screen layout) tables; copied byte for byte (its offsets are relative to its own start).
 * </pre>
 * {@code Npkg skin in out} redraws plain surfaces ({@link Restyle}), recolours the other UI images ({@link #recolour}) and keeps everything else; the result is parsed
 * again and checked against the input (same keys and ids, same sizes, kinds and stretch data, every image decodes to
 * the right length, RSNM identical) before it is renamed into place and exit 0. Exit 10: not a pack of this layout or
 * nothing to recolour (nothing written); 3: the written pack didn't check out (removed); 2: error. Only the tables and
 * one image at a time are held in memory.
 * Runs on the unit with dalvikvm (java.util.zip only) and on a desktop JVM for tests.
 */
public final class Npkg {
    static final int TAG_RINM = 0x4bd448bb, TAG_RSNM = 0x4bd47202;

    public static void main(String[] a) {
        int rc;
        try {
            if (a.length == 3 && a[0].equals("skin")) rc = skin(new File(a[1]), new File(a[2]));
            else if (a.length == 2 && a[0].equals("check")) rc = check(new File(a[1]));
            else { System.err.println("usage: Npkg skin <in.npkg> <out.npkg> | check <in.npkg>"); rc = 2; }
        } catch (Throwable t) { System.out.println("error: " + t); rc = 2; }
        System.exit(rc);
    }

    // ------------------------------------------------------------------ structure

    /** A pack on disk; only the tables are held in memory (a pack is ~75 MB, the unit's dalvikvm gets 96 MB). */
    static final class Pack implements Closeable {
        RandomAccessFile f;
        long length;
        byte[] hdr;     // the 56-byte PRNM header
        byte[] table;   // RINM header (32), keys (24 n) and records (12 n)
        int rinmSize, rsnmOff, rsnmSize, n, dataStart;
        int[] off, size, id;

        static Pack open(File file) throws IOException {
            Pack p = new Pack();
            p.f = new RandomAccessFile(file, "r");
            try { p.parse(); } catch (IOException e) { p.close(); throw e; }
            return p;
        }

        private void parse() throws IOException {
            length = f.length();
            if (length < 96 || length > Integer.MAX_VALUE) throw new Unsupported("size " + length);
            hdr = bytes(0, 56);
            byte[] d = hdr;
            if (d[0] != 'P' || d[1] != 'R' || d[2] != 'N' || d[3] != 'M') throw new Unsupported("not PRNM");
            if (le(d, 4) != 1000 || le(d, 8) != 2) throw new Unsupported("version " + le(d, 4) + "/" + le(d, 8));
            int rinmOff = -1;
            for (int b = 0; b < 2; b++) {
                int tag = le(d, 32 + 12 * b), o = le(d, 36 + 12 * b), s = le(d, 40 + 12 * b);
                if (tag == TAG_RINM) { rinmOff = o; rinmSize = s; }
                else if (tag == TAG_RSNM) { rsnmOff = o; rsnmSize = s; }
                else throw new Unsupported("block tag " + Integer.toHexString(tag));
            }
            if (rinmOff != 56 || rinmSize < 32 || rsnmSize < 8 || rsnmOff != 56 + rinmSize || (long) rsnmOff + rsnmSize != length)
                throw new Unsupported("block layout");
            byte[] h = bytes(56, 32);
            if (!new String(h, 0, 8, "ISO-8859-1").equals("RINM0001")) throw new Unsupported("not RINM0001");
            if (!new String(bytes(rsnmOff, 8), 0, 8, "ISO-8859-1").equals("RSNM0001")) throw new Unsupported("not RSNM0001");
            n = le(h, 28);
            if (n <= 0 || 32 + 36L * n > rinmSize) throw new Unsupported("RINM count");
            table = bytes(56, 32 + 36 * n);
            off = new int[n]; size = new int[n]; id = new int[n];
            int recs = 32 + 24 * n;
            dataStart = 32 + 36 * n;
            long expect = dataStart;
            for (int k = 0; k < n; k++) {
                id[k] = le(table, recs + 12 * k);
                off[k] = le(table, recs + 12 * k + 4);
                size[k] = le(table, recs + 12 * k + 8);
                if (off[k] != expect || size[k] < 12 || size[k] > 64 << 20) throw new Unsupported("image " + k + " not contiguous");
                expect += size[k];
            }
            if (expect != rinmSize) throw new Unsupported("RINM size");
        }

        byte[] bytes(long at, int len) throws IOException {
            byte[] b = new byte[len];
            f.seek(at);
            f.readFully(b);
            return b;
        }

        /** The record (header, stretch data, zlib) of image k, as stored. */
        byte[] record(int k) throws IOException { return bytes(56L + off[k], size[k]); }

        public void close() throws IOException { f.close(); }
    }

    static final class Unsupported extends IOException { Unsupported(String s) { super(s); } }

    static final class Image {
        int w, h, kind, bpp, headLen;
        byte[] px;
    }

    /** Decodes a stored image record. */
    static Image image(byte[] r, int k) throws IOException {
        Image im = new Image();
        im.w = u16(r, 0);
        im.h = u16(r, 2);
        im.kind = r[4] & 0xFF;
        im.bpp = r[5] & 0xFF;
        int z = le(r, 8);
        im.headLen = r.length - z;
        if (im.bpp != 3 && im.bpp != 4) throw new Unsupported("image " + k + ": " + im.bpp + " bytes per pixel");
        if (z <= 0 || im.headLen < 12) throw new Unsupported("image " + k + ": zlib size");
        if ((long) im.w * im.h * im.bpp > 32 << 20) throw new Unsupported("image " + k + ": " + im.w + "x" + im.h);
        im.px = inflate(r, im.headLen, z, im.w * im.h * im.bpp);
        return im;
    }

    // ------------------------------------------------------------------ skin

    static int check(File in) throws IOException {
        Pack p;
        try { p = Pack.open(in); } catch (Unsupported u) { System.out.println("unsupported: " + u.getMessage()); return 10; }
        try {
            for (int k = 0; k < p.n; k++) image(p.record(k), k);
            System.out.println("ok: " + p.n + " images");
            return 0;
        } catch (Unsupported u) {
            System.out.println("unsupported: " + u.getMessage());
            return 10;
        } finally { p.close(); }
    }

    static int skin(File inFile, File outFile) throws IOException {
        Pack p;
        try { p = Pack.open(inFile); } catch (Unsupported u) { System.out.println("unsupported: " + u.getMessage()); return 10; }
        File tmp = new File(outFile.getPath() + ".tmp");
        tmp.delete();
        int rc = 2;
        try {
            rc = write(p, tmp);
            if (rc != 0) return rc;
            String bad = verify(p, tmp);
            if (bad != null) { System.out.println("check failed: " + bad); return rc = 3; }
            if (!tmp.renameTo(outFile)) throw new IOException("rename to " + outFile);
            return rc;
        } finally {
            p.close();
            if (rc != 0) tmp.delete();
        }
    }

    private static int write(Pack p, File tmp) throws IOException {
        RandomAccessFile o = new RandomAccessFile(tmp, "rw");
        try {
            o.setLength(0);
            o.write(new byte[56 + p.table.length]);          // header and tables, written last
            BufferedOut out = new BufferedOut(o);
            int[] off = new int[p.n], size = new int[p.n];
            long pos = p.dataStart;
            int changed = 0;
            Deflater def = new Deflater(6);
            try {
                for (int k = 0; k < p.n; k++) {
                    byte[] r = p.record(k);
                    Image im;
                    try { im = image(r, k); } catch (Unsupported u) { System.out.println("unsupported: " + u.getMessage()); return 10; }
                    off[k] = (int) pos;
                    if (!Restyle.apply(im, r) && !recolour(im.px, im.bpp)) { // unchanged: the stock record as it was
                        out.write(r, 0, r.length);
                        size[k] = r.length;
                    } else {
                        changed++;
                        byte[] z = deflate(def, im.px);
                        put(r, 8, z.length);
                        out.write(r, 0, im.headLen);
                        out.write(z, 0, z.length);
                        size[k] = im.headLen + z.length;
                    }
                    pos += size[k];
                    if (pos > Integer.MAX_VALUE - p.rsnmSize - 56L) throw new IOException("output too big");
                }
            } finally { def.end(); }
            if (changed == 0) { System.out.println("nothing to recolour"); return 10; }
            // scenes, as they were
            byte[] buf = new byte[1 << 16];
            p.f.seek(p.rsnmOff);
            for (int left = p.rsnmSize; left > 0;) {
                int m = Math.min(left, buf.length);
                p.f.readFully(buf, 0, m);
                out.write(buf, 0, m);
                left -= m;
            }
            out.flush();
            int rinmSize = (int) pos;
            byte[] hdr = p.hdr.clone();
            for (int b = 0; b < 2; b++) {
                if (le(hdr, 32 + 12 * b) == TAG_RINM) put(hdr, 40 + 12 * b, rinmSize);
                else put(hdr, 36 + 12 * b, 56 + rinmSize);
            }
            byte[] table = p.table.clone();                     // RINM header and keys as they were, new records
            int recs = 32 + 24 * p.n;
            for (int k = 0; k < p.n; k++) { put(table, recs + 12 * k + 4, off[k]); put(table, recs + 12 * k + 8, size[k]); }
            o.seek(0);
            o.write(hdr);
            o.write(table);
            o.getFD().sync();
            System.out.println(changed + " of " + p.n + " images in ccNC style, " + o.length() + " bytes");
            return 0;
        } finally { o.close(); }
    }

    /** The written pack parses, has the same keys, ids, image sizes, kinds and stretch data, and the same scenes. */
    static String verify(Pack in, File outFile) throws IOException {
        Pack q;
        try { q = Pack.open(outFile); } catch (Unsupported u) { return "re-parse: " + u.getMessage(); }
        try {
            if (q.n != in.n) return "count";
            if (!range(in.table, 0, q.table, 0, 32 + 24 * in.n)) return "keys";
            for (int k = 0; k < in.n; k++) {
                if (q.id[k] != in.id[k]) return "id " + k;
                byte[] ra = in.record(k), rb = q.record(k);
                Image a = image(ra, k), b = image(rb, k);
                if (a.w != b.w || a.h != b.h || a.kind != b.kind || a.bpp != b.bpp || b.px.length != a.px.length) return "image " + k;
                if (a.headLen != b.headLen || !range(ra, 0, rb, 0, 8) || !range(ra, 12, rb, 12, a.headLen - 12)) return "stretch data " + k;
            }
            if (q.rsnmSize != in.rsnmSize) return "scenes";
            byte[] x = new byte[1 << 16], y = new byte[1 << 16];
            for (long at = 0; at < in.rsnmSize; at += x.length) {
                int m = (int) Math.min(x.length, in.rsnmSize - at);
                in.f.seek(in.rsnmOff + at); in.f.readFully(x, 0, m);
                q.f.seek(q.rsnmOff + at); q.f.readFully(y, 0, m);
                if (!range(x, 0, y, 0, m)) return "scenes";
            }
            return null;
        } catch (Unsupported u) {
            return "re-read: " + u.getMessage();
        } finally { q.close(); }
    }

    private static boolean range(byte[] a, int ao, byte[] b, int bo, int len) {
        for (int i = 0; i < len; i++) if (a[ao + i] != b[bo + i]) return false;
        return true;
    }

    /** Sequential writes to a RandomAccessFile through a 256 KB buffer. */
    static final class BufferedOut {
        final RandomAccessFile f;
        final byte[] buf = new byte[1 << 18];
        int n;
        BufferedOut(RandomAccessFile f) { this.f = f; }
        void write(byte[] b, int o, int len) throws IOException {
            if (len >= buf.length) { flush(); f.write(b, o, len); return; }
            if (n + len > buf.length) flush();
            System.arraycopy(b, o, buf, n, len);
            n += len;
        }
        void flush() throws IOException { f.write(buf, 0, n); n = 0; }
    }

    // ------------------------------------------------------------------ colours

    /*
     * Stock: neutral greys (#141416 backgrounds, #2a2a2e .. #4a4a50 bevelled buttons, keys and bars) and a teal accent.
     * ccNC: the same darkness on the slate-blue palette of ccNC Home (BG #101922, card #1E2A36, Palette.java) and the
     * accent #00AAD2. Only UI chrome is recoloured: an image whose opaque pixels are mostly dark neutral greys or mostly
     * the teal accent, with (almost) no other colour. Icons with their own colours (signs, flags, weather, POIs, lane
     * pictures, the car marker) don't qualify and stay exactly as they are. In a chrome image:
     *   - a dark neutral pixel keeps its brightness and takes ccNC's slate tint (full below L 0.30, none from L 0.50,
     *     so white text and the light-mode art stay as they are);
     *   - a saturated cyan/teal pixel (hue 172..205) takes the accent hue, keeping its saturation and value (one already
 *     within 2 degrees of it is left alone, so a second run changes nothing);
     *   - alpha never changes.
     */
    static final float TR = 0.70f, TG = 1.06f, TB = 1.42f; // ccNC BG #101922 relative to its luminance
    static final float ACCENT_HUE = 191.4f;                 // #00AAD2

    /** Recolours RGB(A) pixels in place when the image is UI chrome; true when any pixel changed. */
    static boolean recolour(byte[] px, int bpp) {
        int opaque = 0, dark = 0, accent = 0, other = 0;
        for (int i = 0; i + bpp <= px.length; i += bpp) {
            if (bpp == 4 && (px[i + 3] & 0xFF) <= 24) continue;
            opaque++;
            int r = px[i] & 0xFF, g = px[i + 1] & 0xFF, b = px[i + 2] & 0xFF;
            int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
            float sat = max == 0 ? 0 : (max - min) / (float) max;
            float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
            if (sat < 0.18f) { if (lum < 0.45f) dark++; }
            else if (isAccent(r, g, b, max, min, sat)) accent++;
            else other++;
        }
        if (opaque == 0 || other > opaque * 0.03f || (dark <= opaque * 0.5f && accent <= opaque * 0.5f)) return false;
        boolean any = false;
        for (int i = 0; i + bpp <= px.length; i += bpp) {
            if (bpp == 4 && px[i + 3] == 0) continue;
            int r = px[i] & 0xFF, g = px[i + 1] & 0xFF, b = px[i + 2] & 0xFF;
            int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
            float sat = max == 0 ? 0 : (max - min) / (float) max;
            float lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
            int nr = r, ng = g, nb = b;
            if (sat < 0.18f && lum < 0.50f) {
                float w = (1f - sat / 0.18f) * Math.min(1f, (0.50f - lum) / 0.20f);
                float L = lum * 255f;
                nr = clamp(r + (L * TR - r) * w);
                ng = clamp(g + (L * TG - g) * w);
                nb = clamp(b + (L * TB - b) * w);
            } else if (isAccent(r, g, b, max, min, sat) && Math.abs(hue(r, g, b, max, min) - ACCENT_HUE) > 2f) {
                int[] c = hsv(ACCENT_HUE, sat, max / 255f);
                nr = c[0]; ng = c[1]; nb = c[2];
            }
            if (nr != r || ng != g || nb != b) {
                px[i] = (byte) nr; px[i + 1] = (byte) ng; px[i + 2] = (byte) nb;
                any = true;
            }
        }
        return any;
    }

    private static boolean isAccent(int r, int g, int b, int max, int min, float sat) {
        if (sat <= 0.35f || max <= 60) return false;
        float h = hue(r, g, b, max, min);
        return h >= 172f && h <= 205f;
    }

    private static int clamp(float v) { return v < 0 ? 0 : v > 255 ? 255 : Math.round(v); }

    private static float hue(int r, int g, int b, int max, int min) {
        float c = max - min, h;
        if (c == 0) return 0;
        if (max == r) h = ((g - b) / c) % 6f;
        else if (max == g) h = (b - r) / c + 2f;
        else h = (r - g) / c + 4f;
        h *= 60f;
        return h < 0 ? h + 360f : h;
    }

    private static int[] hsv(float h, float s, float v) {
        float c = v * s, x = c * (1 - Math.abs((h / 60f) % 2 - 1)), m = v - c, r, g, b;
        if (h < 60) { r = c; g = x; b = 0; } else if (h < 120) { r = x; g = c; b = 0; }
        else if (h < 180) { r = 0; g = c; b = x; } else if (h < 240) { r = 0; g = x; b = c; }
        else if (h < 300) { r = x; g = 0; b = c; } else { r = c; g = 0; b = x; }
        return new int[]{clamp((r + m) * 255), clamp((g + m) * 255), clamp((b + m) * 255)};
    }

    // ------------------------------------------------------------------ bytes

    static int le(byte[] d, int i) { return (d[i] & 0xFF) | (d[i + 1] & 0xFF) << 8 | (d[i + 2] & 0xFF) << 16 | (d[i + 3] & 0xFF) << 24; }
    static int u16(byte[] d, int i) { return (d[i] & 0xFF) | (d[i + 1] & 0xFF) << 8; }
    static void put(byte[] d, int i, int v) { d[i] = (byte) v; d[i + 1] = (byte) (v >> 8); d[i + 2] = (byte) (v >> 16); d[i + 3] = (byte) (v >> 24); }

    static byte[] inflate(byte[] d, int o, int len, int expect) throws IOException {
        Inflater inf = new Inflater();
        inf.setInput(d, o, len);
        byte[] out = new byte[expect];
        try {
            int got = 0;
            while (got < expect && !inf.finished()) {
                int n = inf.inflate(out, got, expect - got);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                got += n;
            }
            if (got != expect || !inf.finished()) throw new Unsupported("pixel data length");
            return out;
        } catch (DataFormatException e) {
            throw new Unsupported("zlib: " + e.getMessage());
        } finally {
            inf.end();
        }
    }

    static byte[] deflate(Deflater def, byte[] px) {
        def.reset();
        def.setInput(px);
        def.finish();
        ByteArrayOutputStream o = new ByteArrayOutputStream(px.length / 4 + 64);
        byte[] buf = new byte[65536];
        while (!def.finished()) { int n = def.deflate(buf); o.write(buf, 0, n); }
        return o.toByteArray();
    }
}
