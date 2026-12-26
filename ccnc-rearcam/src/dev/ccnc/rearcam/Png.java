package dev.ccnc.rearcam;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * PNG in plain Java (java.util.zip only) for the unit's dalvikvm: reads 8-bit, non-interlaced grey, RGB, palette,
 * grey+alpha and RGBA images (every PNG in the stock camera app), writes 8-bit RGBA. Also reads the parts the
 * layouts depend on (size, compiled 9-patch npTc chunk) without decoding.
 */
final class Png {
    private Png() {}

    static boolean isPng(byte[] b) {
        return b.length >= 33 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }

    /** {w, h} or null. */
    static int[] size(byte[] b) {
        if (!isPng(b)) return null;
        return new int[]{be(b, 16), be(b, 20)};
    }

    /** The npTc chunk's stretch divs and padding (numX, numY, pad l/r/t/b, divs...), or null for a plain PNG. */
    static int[] nine(byte[] b) throws IOException {
        int i = 8;
        while (i + 8 <= b.length) {
            int n = be(b, i);
            int d = i + 8;
            if (n < 0 || d + n + 4 > b.length) throw new IOException("bad PNG chunk");
            if (b[i + 4] == 'n' && b[i + 5] == 'p' && b[i + 6] == 'T' && b[i + 7] == 'c') {
                int nx = b[d + 1] & 0xFF, ny = b[d + 2] & 0xFF;
                int[] o = new int[6 + nx + ny];
                o[0] = nx;
                o[1] = ny;
                for (int k = 0; k < 4; k++) o[2 + k] = be(b, d + 12 + 4 * k);
                for (int k = 0; k < nx + ny; k++) o[6 + k] = be(b, d + 32 + 4 * k);
                return o;
            }
            if (b[i + 4] == 'I' && b[i + 5] == 'E' && b[i + 6] == 'N' && b[i + 7] == 'D') break;
            i = d + n + 4;
        }
        return null;
    }

    static Vp8l.Img decode(byte[] b) throws IOException {
        if (!isPng(b)) throw new IOException("not a PNG");
        int w = 0, h = 0, depth = 0, type = -1;
        int[] pal = null;
        byte[] trns = null;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        int i = 8;
        while (i + 8 <= b.length) {
            int n = be(b, i);
            int d = i + 8;
            if (n < 0 || d + n + 4 > b.length) throw new IOException("bad PNG chunk");
            String t = new String(b, i + 4, 4, "ISO-8859-1");
            if (t.equals("IHDR")) {
                w = be(b, d);
                h = be(b, d + 4);
                depth = b[d + 8] & 0xFF;
                type = b[d + 9] & 0xFF;
                if (b[d + 12] != 0) throw new IOException("interlaced PNG");
            } else if (t.equals("PLTE")) {
                pal = new int[n / 3];
                for (int k = 0; k < pal.length; k++)
                    pal[k] = 0xFF000000 | (b[d + 3 * k] & 0xFF) << 16 | (b[d + 3 * k + 1] & 0xFF) << 8 | (b[d + 3 * k + 2] & 0xFF);
            } else if (t.equals("tRNS")) {
                trns = Arrays.copyOfRange(b, d, d + n);
            } else if (t.equals("IDAT")) {
                idat.write(b, d, n);
            } else if (t.equals("IEND")) break;
            i = d + n + 4;
        }
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192) throw new IOException("bad PNG size");
        if (depth != 8) throw new IOException("PNG depth " + depth);
        int ch;
        switch (type) {
            case 0: ch = 1; break;
            case 2: ch = 3; break;
            case 3: ch = 1; if (pal == null) throw new IOException("palette PNG without PLTE"); break;
            case 4: ch = 2; break;
            case 6: ch = 4; break;
            default: throw new IOException("PNG colour type " + type);
        }
        if (type == 3 && trns != null)
            for (int k = 0; k < trns.length && k < pal.length; k++) pal[k] = (pal[k] & 0xFFFFFF) | (trns[k] & 0xFF) << 24;
        int stride = w * ch;
        byte[] raw = new byte[(stride + 1) * h];
        Inflater inf = new Inflater();
        inf.setInput(idat.toByteArray());
        try {
            int got = 0;
            while (got < raw.length) {
                int k = inf.inflate(raw, got, raw.length - got);
                if (k == 0 && (inf.finished() || inf.needsInput() || inf.needsDictionary())) break;
                got += k;
            }
            if (got != raw.length) throw new IOException("PNG data is short");
        } catch (DataFormatException e) {
            throw new IOException("PNG data: " + e.getMessage());
        } finally {
            inf.end();
        }
        byte[] prev = new byte[stride], cur = new byte[stride];
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            int f = raw[y * (stride + 1)] & 0xFF;
            System.arraycopy(raw, y * (stride + 1) + 1, cur, 0, stride);
            for (int x = 0; x < stride; x++) {
                int a = x >= ch ? cur[x - ch] & 0xFF : 0, up = prev[x] & 0xFF, c = x >= ch ? prev[x - ch] & 0xFF : 0;
                int v = cur[x] & 0xFF;
                switch (f) {
                    case 0: break;
                    case 1: v += a; break;
                    case 2: v += up; break;
                    case 3: v += (a + up) >> 1; break;
                    case 4: {
                        int p = a + up - c, pa = Math.abs(p - a), pb = Math.abs(p - up), pc = Math.abs(p - c);
                        v += pa <= pb && pa <= pc ? a : pb <= pc ? up : c;
                        break;
                    }
                    default: throw new IOException("PNG filter " + f);
                }
                cur[x] = (byte) v;
            }
            for (int x = 0; x < w; x++) {
                int o = x * ch, p;
                switch (type) {
                    case 0: { int g = cur[o] & 0xFF; p = 0xFF000000 | g << 16 | g << 8 | g;
                        if (trns != null && trns.length >= 2 && be16(trns, 0) == g) p &= 0xFFFFFF; break; }
                    case 2: { int r = cur[o] & 0xFF, g = cur[o + 1] & 0xFF, bl = cur[o + 2] & 0xFF;
                        p = 0xFF000000 | r << 16 | g << 8 | bl;
                        if (trns != null && trns.length >= 6 && be16(trns, 0) == r && be16(trns, 2) == g && be16(trns, 4) == bl) p &= 0xFFFFFF;
                        break; }
                    case 3: { int k = cur[o] & 0xFF; p = k < pal.length ? pal[k] : 0xFF000000; break; }
                    case 4: { int g = cur[o] & 0xFF; p = (cur[o + 1] & 0xFF) << 24 | g << 16 | g << 8 | g; break; }
                    default: p = (cur[o + 3] & 0xFF) << 24 | (cur[o] & 0xFF) << 16 | (cur[o + 1] & 0xFF) << 8 | (cur[o + 2] & 0xFF);
                }
                px[y * w + x] = p;
            }
            byte[] t = prev; prev = cur; cur = t;
        }
        return new Vp8l.Img(w, h, px);
    }

    /** 8-bit RGBA, filter "sub" on every row, deflated at the default level (the best one takes several times as long on the unit for a few % less). */
    static byte[] encode(int w, int h, int[] px) throws IOException {
        int stride = w * 4;
        byte[] raw = new byte[(stride + 1) * h];
        for (int y = 0; y < h; y++) {
            int o = y * (stride + 1);
            raw[o] = 1;
            int pr = 0, pg = 0, pb = 0, pa = 0;
            for (int x = 0; x < w; x++) {
                int p = px[y * w + x];
                int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, b = p & 0xFF, a = p >>> 24;
                int k = o + 1 + x * 4;
                raw[k] = (byte) (r - pr);
                raw[k + 1] = (byte) (g - pg);
                raw[k + 2] = (byte) (b - pb);
                raw[k + 3] = (byte) (a - pa);
                pr = r; pg = g; pb = b; pa = a;
            }
        }
        Deflater d = new Deflater();
        d.setInput(raw);
        d.finish();
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        while (!d.finished()) { int n = d.deflate(buf); z.write(buf, 0, n); }
        d.end();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        byte[] ihdr = new byte[13];
        put(ihdr, 0, w);
        put(ihdr, 4, h);
        ihdr[8] = 8;
        ihdr[9] = 6;
        chunk(o, "IHDR", ihdr);
        chunk(o, "IDAT", z.toByteArray());
        chunk(o, "IEND", new byte[0]);
        return o.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream o, String t, byte[] data) throws IOException {
        byte[] len = new byte[4];
        put(len, 0, data.length);
        o.write(len);
        byte[] tb = t.getBytes("ISO-8859-1");
        o.write(tb);
        o.write(data);
        CRC32 c = new CRC32();
        c.update(tb);
        c.update(data);
        byte[] crc = new byte[4];
        put(crc, 0, (int) c.getValue());
        o.write(crc);
    }

    private static void put(byte[] b, int i, int v) {
        b[i] = (byte) (v >>> 24); b[i + 1] = (byte) (v >>> 16); b[i + 2] = (byte) (v >>> 8); b[i + 3] = (byte) v;
    }

    static int be(byte[] b, int i) {
        return ((b[i] & 0xFF) << 24) | ((b[i + 1] & 0xFF) << 16) | ((b[i + 2] & 0xFF) << 8) | (b[i + 3] & 0xFF);
    }

    private static int be16(byte[] b, int i) { return ((b[i] & 0xFF) << 8) | (b[i + 1] & 0xFF); }
}
