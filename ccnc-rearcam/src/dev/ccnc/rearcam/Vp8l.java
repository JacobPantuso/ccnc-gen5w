package dev.ccnc.rearcam;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * WebP lossless (VP8L) in plain Java, written from the published WebP lossless bitstream specification, for the
 * unit's dalvikvm (no android.graphics there). {@link #decode} reads any VP8L stream (all transforms, colour cache,
 * meta prefix codes); {@link #encode} writes a plain one (no transforms, no cache, one prefix-code group) that any
 * libwebp decodes. Images are int[] ARGB, row by row; {@code decode} returns {w, h, pixels...} packed as an Img.
 */
final class Vp8l {
    private Vp8l() {}

    static final class Img {
        final int w, h;
        final int[] px;
        Img(int w, int h, int[] px) { this.w = w; this.h = h; this.px = px; }
    }

    /** True when {@code b} is a RIFF/WEBP file whose only image chunk is VP8L (no VP8X, no lossy VP8). */
    static boolean isVp8l(byte[] b) {
        return b.length >= 21 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P'
                && b[12] == 'V' && b[13] == 'P' && b[14] == '8' && b[15] == 'L' && (b[20] & 0xFF) == 0x2F;
    }

    /** Width and height from a VP8L header, or null. */
    static int[] size(byte[] b) {
        if (!isVp8l(b) || b.length < 25) return null;
        int v = (b[21] & 0xFF) | (b[22] & 0xFF) << 8 | (b[23] & 0xFF) << 16 | (b[24] & 0xFF) << 24;
        return new int[]{(v & 0x3FFF) + 1, ((v >>> 14) & 0x3FFF) + 1};
    }

    // ------------------------------------------------------------------------------------------------ decoding

    static Img decode(byte[] b) throws IOException {
        if (!isVp8l(b)) throw new IOException("not a VP8L WebP");
        int chunk = le32(b, 16);
        if (chunk < 5 || 20 + chunk > b.length) throw new IOException("bad VP8L chunk size");
        Bits r = new Bits(b, 21, 20 + chunk);
        int w = r.read(14) + 1, h = r.read(14) + 1;
        r.read(1); // alpha hint
        if (r.read(3) != 0) throw new IOException("unknown VP8L version");
        return new Img(w, h, new Decoder(r).image(w, h));
    }

    private static final int[] CL_ORDER = {17, 18, 0, 1, 2, 3, 4, 5, 16, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15};
    private static final int[] DIST = {
            0, 1, 1, 0, 1, 1, -1, 1, 0, 2, 2, 0, 1, 2, -1, 2, 2, 1, -2, 1, 2, 2, -2, 2, 0, 3, 3, 0, 1, 3, -1, 3, 3, 1, -3, 1,
            2, 3, -2, 3, 3, 2, -3, 2, 0, 4, 4, 0, 1, 4, -1, 4, 4, 1, -4, 1, 3, 3, -3, 3, 2, 4, -2, 4, 4, 2, -4, 2, 0, 5,
            3, 4, -3, 4, 4, 3, -4, 3, 5, 0, 1, 5, -1, 5, 5, 1, -5, 1, 2, 5, -2, 5, 5, 2, -5, 2, 4, 4, -4, 4, 3, 5, -3, 5,
            5, 3, -5, 3, 0, 6, 6, 0, 1, 6, -1, 6, 6, 1, -6, 1, 2, 6, -2, 6, 6, 2, -6, 2, 4, 5, -4, 5, 5, 4, -5, 4, 3, 6,
            -3, 6, 6, 3, -6, 3, 0, 7, 7, 0, 1, 7, -1, 7, 5, 5, -5, 5, 7, 1, -7, 1, 4, 6, -4, 6, 6, 4, -6, 4, 2, 7, -2, 7,
            7, 2, -7, 2, 3, 7, -3, 7, 7, 3, -7, 3, 5, 6, -5, 6, 6, 5, -6, 5, 8, 0, 4, 7, -4, 7, 7, 4, -7, 4, 8, 1, 8, 2,
            6, 6, -6, 6, 8, 3, 5, 7, -5, 7, 7, 5, -7, 5, 8, 4, 6, 7, -6, 7, 7, 6, -7, 6, 8, 5, 7, 7, -7, 7, 8, 6, 8, 7};

    private static final class Bits {
        final byte[] b;
        int pos;
        final int end;
        long buf;
        int n;

        Bits(byte[] b, int pos, int end) { this.b = b; this.pos = pos; this.end = end; }

        private void fill() {
            while (n <= 56 && pos < end) { buf |= (long) (b[pos++] & 0xFF) << n; n += 8; }
        }

        int read(int k) throws IOException {
            if (k == 0) return 0;
            if (n < k) { fill(); if (n < k) throw new IOException("VP8L stream ends early"); }
            int v = (int) (buf & ((1L << k) - 1));
            buf >>>= k;
            n -= k;
            return v;
        }

        /** The next 8 bits without using them (zeros past the end). */
        int peek8() {
            if (n < 8) fill();
            return (int) (buf & 0xFF);
        }

        void skip(int k) throws IOException {
            if (n < k) throw new IOException("VP8L stream ends early");
            buf >>>= k;
            n -= k;
        }
    }

    /** A canonical prefix code, decoded one bit at a time (codes are at most 15 bits). */
    private static final class Code {
        int single = -1;            // the only symbol (read with no bits), or -1
        int[] count = new int[16];  // codes of each length
        int[] sym;                  // symbols in canonical order
        int[] fast;                 // the next 8 bits -> symbol << 4 | length, or -1 for longer codes

        static Code of(int[] len) throws IOException {
            Code c = new Code();
            int used = 0, last = -1;
            for (int s = 0; s < len.length; s++) if (len[s] > 0) { c.count[len[s]]++; used++; last = s; }
            if (used == 0) throw new IOException("empty prefix code");
            if (used == 1) { c.single = last; return c; }
            int left = 1;
            for (int l = 1; l < 16; l++) { left <<= 1; left -= c.count[l]; if (left < 0) throw new IOException("over-full prefix code"); }
            if (left != 0) throw new IOException("incomplete prefix code");
            int[] off = new int[16];
            for (int l = 1; l < 15; l++) off[l + 1] = off[l] + c.count[l];
            c.sym = new int[used];
            for (int s = 0; s < len.length; s++) if (len[s] > 0) c.sym[off[len[s]]++] = s;
            c.fast = new int[256];
            java.util.Arrays.fill(c.fast, -1);
            int code = 0, k = 0;
            for (int l = 1; l < 16; l++) {
                for (int j = 0; j < c.count[l]; j++, k++, code++) {
                    if (l > 8) continue;
                    int rev = 0;
                    for (int q = 0, cc = code; q < l; q++) { rev = (rev << 1) | (cc & 1); cc >>>= 1; }
                    for (int idx = rev; idx < 256; idx += 1 << l) c.fast[idx] = c.sym[k] << 4 | l;
                }
                code <<= 1;
            }
            return c;
        }

        int read(Bits r) throws IOException {
            if (single >= 0) return single;
            int f = fast[r.peek8()];
            if (f >= 0) { r.skip(f & 15); return f >>> 4; }
            int code = 0, first = 0, index = 0;
            for (int l = 1; l < 16; l++) {
                code |= r.read(1);
                int cnt = count[l];
                if (code - first < cnt) return sym[index + code - first];
                index += cnt;
                first += cnt;
                first <<= 1;
                code <<= 1;
            }
            throw new IOException("bad prefix code");
        }
    }

    private static final class Decoder {
        final Bits r;
        Decoder(Bits r) { this.r = r; }

        /** The main image: transforms, then the spatially coded pixels, then the inverse transforms. */
        int[] image(int w, int h) throws IOException {
            int[][] tdata = new int[4][];
            int[] ttype = new int[4], tbits = new int[4], twidth = new int[4];
            int nt = 0, xs = w;
            boolean[] seen = new boolean[4];
            while (r.read(1) == 1) {
                int t = r.read(2);
                if (seen[t]) throw new IOException("repeated VP8L transform");
                seen[t] = true;
                ttype[nt] = t;
                twidth[nt] = xs;
                if (t == 0 || t == 1) {
                    int bits = r.read(3) + 2;
                    tbits[nt] = bits;
                    tdata[nt] = entropy(div(xs, bits), div(h, bits), false);
                } else if (t == 3) {
                    int size = r.read(8) + 1;
                    int[] pal = entropy(size, 1, false);
                    for (int i = 1; i < size; i++) pal[i] = add(pal[i], pal[i - 1]);
                    int bits = size <= 2 ? 3 : size <= 4 ? 2 : size <= 16 ? 1 : 0;
                    tbits[nt] = bits;
                    tdata[nt] = pal;
                    xs = div(xs, bits);
                }
                nt++;
            }
            int[] px = entropy(xs, h, true);
            for (int i = nt - 1; i >= 0; i--) {
                int tw = twidth[i];
                switch (ttype[i]) {
                    case 0: predict(px, tw, h, tbits[i], tdata[i]); break;
                    case 1: cross(px, tw, h, tbits[i], tdata[i]); break;
                    case 2:
                        for (int k = 0; k < tw * h; k++) {
                            int p = px[k], g = (p >>> 8) & 0xFF;
                            px[k] = (p & 0xFF00FF00) | ((((p >>> 16) + g) & 0xFF) << 16) | ((p + g) & 0xFF);
                        }
                        break;
                    default: px = unpalette(px, tw, h, tbits[i], tdata[i]); break;
                }
            }
            return px;
        }

        int[] entropy(int w, int h, boolean main) throws IOException {
            int cacheBits = 0;
            if (r.read(1) == 1) {
                cacheBits = r.read(4);
                if (cacheBits < 1 || cacheBits > 11) throw new IOException("bad colour cache size");
            }
            int[] meta = null;
            int metaBits = 0, groups = 1, mw = 0;
            if (main && r.read(1) == 1) {
                metaBits = r.read(3) + 2;
                mw = div(w, metaBits);
                meta = entropy(mw, div(h, metaBits), false);
                for (int i = 0; i < meta.length; i++) {
                    meta[i] = (meta[i] >>> 8) & 0xFFFF;
                    if (meta[i] + 1 > groups) groups = meta[i] + 1;
                }
            }
            int cacheSize = cacheBits > 0 ? 1 << cacheBits : 0;
            Code[][] g = new Code[groups][];
            for (int i = 0; i < groups; i++) {
                g[i] = new Code[]{code(256 + 24 + cacheSize), code(256), code(256), code(256), code(40)};
            }
            int[] cache = cacheSize > 0 ? new int[cacheSize] : null;
            int[] px = new int[w * h];
            int n = w * h, i = 0, last = 0;  // last: pixels up to here are in the cache
            int x = 0, y = 0;                // the position of pixel i
            Code[] c = g[0];
            while (i < n) {
                if (meta != null && (x & ((1 << metaBits) - 1)) == 0) c = g[meta[(y >> metaBits) * mw + (x >> metaBits)]];
                int s = c[0].read(r);
                int step;
                if (s < 256) {
                    int red = c[1].read(r), blue = c[2].read(r), alpha = c[3].read(r);
                    px[i] = alpha << 24 | red << 16 | s << 8 | blue;
                    step = 1;
                } else if (s < 256 + 24) {
                    int len = prefixValue(s - 256);
                    int dsym = c[4].read(r);
                    int dcode = prefixValue(dsym);
                    int dist;
                    if (dcode > 120) dist = dcode - 120;
                    else {
                        dist = DIST[2 * (dcode - 1)] + DIST[2 * (dcode - 1) + 1] * w;
                        if (dist < 1) dist = 1;
                    }
                    if (dist > i || i + len > n) throw new IOException("bad VP8L back-reference");
                    for (int k = 0; k < len; k++) px[i + k] = px[i + k - dist];
                    step = len;
                } else {
                    if (cache == null) throw new IOException("colour cache symbol without a cache");
                    while (last < i) { int p = px[last++]; cache[(0x1E35A7BD * p) >>> (32 - cacheBits)] = p; }
                    px[i] = cache[s - 280];
                    step = 1;
                }
                i += step;
                x += step;
                if (x >= w) {
                    y += x / w;
                    x %= w;
                    if (meta != null && i < n) c = g[meta[(y >> metaBits) * mw + (x >> metaBits)]];
                }
                if (meta != null && step > 1 && i < n) c = g[meta[(y >> metaBits) * mw + (x >> metaBits)]];
                if (cache != null) while (last < i) { int p = px[last++]; cache[(0x1E35A7BD * p) >>> (32 - cacheBits)] = p; }
            }
            return px;
        }

        int prefixValue(int p) throws IOException {
            if (p < 4) return p + 1;
            int extra = (p - 2) >> 1;
            int off = (2 + (p & 1)) << extra;
            return off + r.read(extra) + 1;
        }

        Code code(int alphabet) throws IOException {
            int[] len = new int[alphabet];
            if (r.read(1) == 1) { // simple
                int num = r.read(1) + 1;
                int s0 = r.read(r.read(1) == 0 ? 1 : 8);
                if (s0 >= alphabet) throw new IOException("bad simple code symbol");
                if (num == 1) { Code c = new Code(); c.single = s0; return c; }
                int s1 = r.read(8);
                if (s1 >= alphabet) throw new IOException("bad simple code symbol");
                len[s0] = 1;
                len[s1] = 1;
                if (s0 == s1) { Code c = new Code(); c.single = s0; return c; }
                return Code.of(len);
            }
            int[] cl = new int[19];
            int ncl = r.read(4) + 4;
            if (ncl > 19) throw new IOException("bad code length count");
            for (int k = 0; k < ncl; k++) cl[CL_ORDER[k]] = r.read(3);
            Code clc = Code.of(cl);
            int max = alphabet;
            if (r.read(1) == 1) {
                int nb = 2 + 2 * r.read(3);
                max = 2 + r.read(nb);
                if (max > alphabet) throw new IOException("bad max symbol");
            }
            int prev = 8, s = 0;
            while (s < alphabet) {
                if (max-- == 0) break;
                int c = clc.read(r);
                if (c < 16) {
                    len[s++] = c;
                    if (c != 0) prev = c;
                } else {
                    int rep, val;
                    if (c == 16) { rep = 3 + r.read(2); val = prev; }
                    else if (c == 17) { rep = 3 + r.read(3); val = 0; }
                    else { rep = 11 + r.read(7); val = 0; }
                    if (s + rep > alphabet) throw new IOException("code lengths overrun");
                    for (int k = 0; k < rep; k++) len[s++] = val;
                }
            }
            return Code.of(len);
        }
    }

    private static int div(int v, int bits) { return (v + (1 << bits) - 1) >> bits; }

    /** Per-channel add, mod 256. */
    static int add(int a, int b) {
        int ag = (a & 0xFF00FF00) + (b & 0xFF00FF00);
        int rb = (a & 0x00FF00FF) + (b & 0x00FF00FF);
        return (ag & 0xFF00FF00) | (rb & 0x00FF00FF);
    }

    private static int avg(int a, int b) {
        return (((a ^ b) & 0xFEFEFEFE) >>> 1) + (a & b);
    }

    private static int ch(int p, int s) { return (p >>> s) & 0xFF; }

    private static int clamp(int v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

    private static int select(int l, int t, int tl) {
        int pl = 0, pt = 0;
        for (int s = 0; s < 32; s += 8) {
            int p = ch(l, s) + ch(t, s) - ch(tl, s);
            pl += Math.abs(p - ch(l, s));
            pt += Math.abs(p - ch(t, s));
        }
        return pl < pt ? l : t;
    }

    private static int full(int a, int b, int c) {
        int o = 0;
        for (int s = 0; s < 32; s += 8) o |= clamp(ch(a, s) + ch(b, s) - ch(c, s)) << s;
        return o;
    }

    private static int half(int a, int b) {
        int o = 0;
        for (int s = 0; s < 32; s += 8) { int x = ch(a, s); o |= clamp(x + (x - ch(b, s)) / 2) << s; }
        return o;
    }

    private static void predict(int[] px, int w, int h, int bits, int[] modes) {
        int bw = div(w, bits);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x, pred;
                if (y == 0) pred = x == 0 ? 0xFF000000 : px[i - 1];
                else if (x == 0) pred = px[i - w];
                else {
                    int L = px[i - 1], T = px[i - w], TL = px[i - w - 1], TR = px[i - w + 1];
                    switch ((modes[(y >> bits) * bw + (x >> bits)] >>> 8) & 0xF) {
                        case 0: pred = 0xFF000000; break;
                        case 1: pred = L; break;
                        case 2: pred = T; break;
                        case 3: pred = TR; break;
                        case 4: pred = TL; break;
                        case 5: pred = avg(avg(L, TR), T); break;
                        case 6: pred = avg(L, TL); break;
                        case 7: pred = avg(L, T); break;
                        case 8: pred = avg(TL, T); break;
                        case 9: pred = avg(T, TR); break;
                        case 10: pred = avg(avg(L, TL), avg(T, TR)); break;
                        case 11: pred = select(L, T, TL); break;
                        case 12: pred = full(L, T, TL); break;
                        case 13: pred = half(avg(L, T), TL); break;
                        default: pred = 0xFF000000; break;
                    }
                }
                px[i] = add(px[i], pred);
            }
        }
    }

    private static int delta(int t, int c) { return ((byte) t * (byte) c) >> 5; }

    private static void cross(int[] px, int w, int h, int bits, int[] m) {
        int bw = div(w, bits);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int e = m[(y >> bits) * bw + (x >> bits)];
                int g2r = e & 0xFF, g2b = (e >>> 8) & 0xFF, r2b = (e >>> 16) & 0xFF;
                int i = y * w + x, p = px[i];
                int g = (p >>> 8) & 0xFF;
                int red = ((p >>> 16) + delta(g2r, g)) & 0xFF;
                int blue = (p + delta(g2b, g)) & 0xFF;
                blue = (blue + delta(r2b, red)) & 0xFF;
                px[i] = (p & 0xFF00FF00) | red << 16 | blue;
            }
        }
    }

    /** Colour-indexing inverse: {@code px} is packed {@code div(w, bits)} wide; the result is {@code w} wide. */
    private static int[] unpalette(int[] px, int w, int h, int bits, int[] pal) {
        int[] out = new int[w * h];
        int per = 1 << bits, bpp = 8 >> bits, mask = (1 << bpp) - 1;
        int packedW = div(w, bits);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int g = (px[y * packedW + (x >> bits)] >>> 8) & 0xFF;
                int idx = bits == 0 ? g : (g >> (bpp * (x & (per - 1)))) & mask;
                out[y * w + x] = idx < pal.length ? pal[idx] : 0;
            }
        }
        return out;
    }

    private static int le32(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }

    // ------------------------------------------------------------------------------------------------ encoding

    private static final class Out {
        final ByteArrayOutputStream o = new ByteArrayOutputStream();
        long buf;
        int n;

        void put(int v, int k) {
            buf |= ((long) v & ((1L << k) - 1)) << n;
            n += k;
            while (n >= 8) { o.write((int) (buf & 0xFF)); buf >>>= 8; n -= 8; }
        }

        byte[] finish() { if (n > 0) { o.write((int) (buf & 0xFF)); buf = 0; n = 0; } return o.toByteArray(); }
    }

    /**
     * A plain VP8L file: the subtract-green transform only, no colour cache, one prefix-code group; literals and LZ77 copies
     * (the pixel above, the one to the left, or the longest of a short hash chain).
     */
    static byte[] encode(int w, int h, int[] src) {
        if (w < 1 || h < 1 || w > 16384 || h > 16384 || src.length != w * h) throw new IllegalArgumentException("size");
        int n = src.length;
        int[] px = new int[n]; // subtract-green transform: red and blue are stored minus green
        for (int k = 0; k < n; k++) {
            int p = src[k], g = (p >>> 8) & 0xFF;
            px[k] = (p & 0xFF00FF00) | ((((p >>> 16) - g) & 0xFF) << 16) | ((p - g) & 0xFF);
        }
        // tokens: >= 0 a literal pixel index; < 0 a copy, -(len << 16 | dcodeIndex) with lens/dcodes kept aside
        int[] tok = new int[n], clen = new int[n], cdist = new int[n];
        int nt = 0;
        final int HB = 15, DEPTH = 4, MAXLEN = 4096;
        int[] head = new int[1 << HB], prev = new int[n];
        java.util.Arrays.fill(head, -1);
        boolean alpha = false;
        for (int p : px) if ((p >>> 24) != 0xFF) { alpha = true; break; }
        int i = 0;
        while (i < n) {
            int bestLen = 0, bestDist = 0;
            if (i + 2 < n) {
                int[] cand = {1, w};
                for (int d : cand) {
                    if (d > i) continue;
                    int l = match(px, i, d, n, MAXLEN);
                    if (l > bestLen) { bestLen = l; bestDist = d; }
                }
                if (bestLen < MAXLEN) {
                    int hsh = hash(px, i);
                    for (int c = head[hsh], k = 0; c >= 0 && k < DEPTH; c = prev[c], k++) {
                        int d = i - c;
                        int l = match(px, i, d, n, MAXLEN);
                        if (l > bestLen + 1) { bestLen = l; bestDist = d; }
                    }
                }
            }
            int step;
            if (bestLen >= 3) {
                tok[nt] = -1;
                clen[nt] = bestLen;
                cdist[nt] = bestDist == w ? 1 : bestDist == 1 ? 2 : bestDist + 120;
                nt++;
                step = bestLen;
            } else {
                tok[nt++] = i;
                step = 1;
            }
            for (int k = 0; k < step; k++, i++) {
                if (i + 2 < n) { int hsh = hash(px, i); prev[i] = head[hsh]; head[hsh] = i; }
            }
        }
        int[][] hist = {new int[280], new int[256], new int[256], new int[256], new int[40]};
        for (int t = 0; t < nt; t++) {
            if (tok[t] >= 0) {
                int p = px[tok[t]];
                hist[0][(p >>> 8) & 0xFF]++;
                hist[1][(p >>> 16) & 0xFF]++;
                hist[2][p & 0xFF]++;
                hist[3][p >>> 24]++;
            } else {
                hist[0][256 + prefix(clen[t])[0]]++;
                hist[4][prefix(cdist[t])[0]]++;
            }
        }
        Out o = new Out();
        o.put(0x2F, 8);
        o.put(w - 1, 14);
        o.put(h - 1, 14);
        o.put(alpha ? 1 : 0, 1);
        o.put(0, 3);
        o.put(1, 1); // a transform:
        o.put(2, 2); //   subtract green
        o.put(0, 1); // no more transforms
        o.put(0, 1); // no colour cache
        o.put(0, 1); // no meta prefix codes
        int[][] lens = new int[5][], codes = new int[5][];
        for (int c = 0; c < 5; c++) {
            lens[c] = writeCode(o, hist[c], 15);
            codes[c] = canonical(lens[c]);
        }
        for (int t = 0; t < nt; t++) {
            if (tok[t] >= 0) {
                int p = px[tok[t]];
                sym(o, (p >>> 8) & 0xFF, lens[0], codes[0]);
                sym(o, (p >>> 16) & 0xFF, lens[1], codes[1]);
                sym(o, p & 0xFF, lens[2], codes[2]);
                sym(o, p >>> 24, lens[3], codes[3]);
            } else {
                int[] lp = prefix(clen[t]), dp = prefix(cdist[t]);
                sym(o, 256 + lp[0], lens[0], codes[0]);
                o.put(lp[2], lp[1]);
                sym(o, dp[0], lens[4], codes[4]);
                o.put(dp[2], dp[1]);
            }
        }
        byte[] data = o.finish();
        int chunk = data.length;
        int riff = 4 + 8 + chunk + (chunk & 1);
        ByteArrayOutputStream f = new ByteArrayOutputStream(riff + 8);
        f.write('R'); f.write('I'); f.write('F'); f.write('F');
        le(f, riff);
        f.write('W'); f.write('E'); f.write('B'); f.write('P');
        f.write('V'); f.write('P'); f.write('8'); f.write('L');
        le(f, chunk);
        f.write(data, 0, data.length);
        if ((chunk & 1) != 0) f.write(0);
        return f.toByteArray();
    }

    private static int hash(int[] px, int i) {
        int v = px[i] * 0x1E35A7BD + px[i + 1] * 0x2F0B3C5D + px[i + 2];
        return (v * 0x9E3779B1) >>> (32 - 15);
    }

    private static int match(int[] px, int i, int d, int n, int max) {
        int l = 0, lim = Math.min(max, n - i);
        while (l < lim && px[i + l] == px[i + l - d]) l++;
        return l;
    }

    /** The prefix-coded form of value {@code v} (>= 1): {symbol, extra bit count, extra bits}. */
    static int[] prefix(int v) {
        int x = v - 1;
        if (x < 4) return new int[]{x, 0, 0};
        int hb = 31 - Integer.numberOfLeadingZeros(x);
        int second = (x >>> (hb - 1)) & 1;
        int eb = hb - 1;
        return new int[]{2 * hb + second, eb, x & ((1 << eb) - 1)};
    }

    private static void le(ByteArrayOutputStream f, int v) {
        f.write(v & 0xFF); f.write((v >>> 8) & 0xFF); f.write((v >>> 16) & 0xFF); f.write((v >>> 24) & 0xFF);
    }

    private static void sym(Out o, int s, int[] len, int[] code) {
        int l = len[s];
        if (l > 0) o.put(code[s], l); // code[] is stored bit-reversed, LSB first
    }

    /**
     * Writes a prefix code for histogram {@code h} and returns its lengths (all 0 when it has one symbol: that one
     * is then read with no bits). Uses the simple form for one or two symbols under 256.
     */
    private static int[] writeCode(Out o, int[] h, int limit) {
        int used = 0, a = -1, b = -1;
        for (int s = 0; s < h.length; s++) if (h[s] > 0) { used++; if (a < 0) a = s; else if (b < 0) b = s; }
        if (used <= 1) {
            int s = used == 0 ? 0 : a;
            o.put(1, 1);           // simple
            o.put(0, 1);           // one symbol
            if (s < 2) { o.put(0, 1); o.put(s, 1); } else { o.put(1, 1); o.put(s, 8); }
            return new int[h.length];
        }
        if (used == 2 && b < 256) {
            o.put(1, 1);
            o.put(1, 1);           // two symbols
            if (a < 2) { o.put(0, 1); o.put(a, 1); } else { o.put(1, 1); o.put(a, 8); }
            o.put(b, 8);
            int[] len = new int[h.length];
            len[a] = 1;
            len[b] = 1;
            return len;
        }
        int[] len = lengths(h, limit);
        // Code-length code over symbols 0..15 (no repeat codes).
        int[] ch = new int[19];
        for (int l : len) ch[l]++;
        int nz = 0;
        for (int c : ch) if (c > 0) nz++;
        if (nz < 2) ch[ch[0] > 0 ? 1 : 0]++; // keep the code-length code at two symbols or more
        int[] cl = lengths(ch, 7);
        int[] clc = canonical(cl);
        o.put(0, 1);               // normal
        o.put(19 - 4, 4);
        for (int k = 0; k < 19; k++) o.put(cl[CL_ORDER[k]], 3);
        o.put(0, 1);               // max_symbol = alphabet size
        for (int l : len) o.put(clc[l], cl[l]);
        return len;
    }

    /** Huffman code lengths for {@code h}, at most {@code limit} bits (counts are flattened until they fit). */
    static int[] lengths(int[] h, int limit) {
        int n = h.length;
        long[] w = new long[n];
        for (int s = 0; s < n; s++) w[s] = h[s];
        for (int shift = 0; ; shift++) {
            int[] len = huffman(w, n);
            int max = 0;
            for (int l : len) if (l > max) max = l;
            if (max <= limit) return len;
            for (int s = 0; s < n; s++) if (h[s] > 0) w[s] = Math.max(1, (long) h[s] >> (shift + 1));
        }
    }

    private static int[] huffman(long[] w, int n) {
        int[] len = new int[n];
        int m = 0;
        for (int s = 0; s < n; s++) if (w[s] > 0) m++;
        if (m == 0) return len;
        if (m == 1) { for (int s = 0; s < n; s++) if (w[s] > 0) len[s] = 1; return len; }
        // nodes: leaves 0..n-1, internal n..; simple O(m^2) merge is fine for alphabets of a few hundred.
        long[] nw = new long[2 * n];
        int[] parent = new int[2 * n];
        boolean[] live = new boolean[2 * n];
        for (int s = 0; s < n; s++) { nw[s] = w[s]; live[s] = w[s] > 0; parent[s] = -1; }
        int next = n;
        for (int k = 0; k < m - 1; k++) {
            int a = -1, b = -1;
            for (int i = 0; i < next; i++) {
                if (!live[i]) continue;
                if (a < 0 || nw[i] < nw[a]) { b = a; a = i; }
                else if (b < 0 || nw[i] < nw[b]) b = i;
            }
            nw[next] = nw[a] + nw[b];
            live[a] = live[b] = false;
            live[next] = true;
            parent[a] = parent[b] = next;
            parent[next] = -1;
            next++;
        }
        for (int s = 0; s < n; s++) {
            if (w[s] <= 0) continue;
            int d = 0;
            for (int p = s; parent[p] >= 0; p = parent[p]) d++;
            len[s] = d;
        }
        return len;
    }

    /** Canonical codes for {@code len}, bit-reversed so they can be written LSB first. */
    static int[] canonical(int[] len) {
        int[] cnt = new int[16];
        for (int l : len) cnt[l]++;
        cnt[0] = 0;
        int[] next = new int[16];
        int code = 0;
        for (int l = 1; l < 16; l++) { code = (code + cnt[l - 1]) << 1; next[l] = code; }
        int[] out = new int[len.length];
        for (int s = 0; s < len.length; s++) {
            int l = len[s];
            if (l == 0) continue;
            int c = next[l]++, rev = 0;
            for (int k = 0; k < l; k++) { rev = (rev << 1) | (c & 1); c >>>= 1; }
            out[s] = rev;
        }
        return out;
    }
}
