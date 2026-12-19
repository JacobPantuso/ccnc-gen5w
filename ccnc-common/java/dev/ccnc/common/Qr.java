package dev.ccnc.common;

import java.nio.charset.Charset;

/**
 * A QR code (ISO/IEC 18004) for a short text such as a link: byte mode, error correction level M, versions 1 to 10
 * (up to 213 bytes). Written for ccNC from the standard; plain Java, tested off the car (ccnc-home/test/qr-test.sh).
 * Draw it with a quiet zone of 4 light modules around it.
 */
public final class Qr {
    /** Modules per side. */
    public final int size;
    private final boolean[][] dark;

    /** Dark module at column x, row y. */
    public boolean dark(int x, int y) { return dark[y][x]; }

    // Level M, per version (index 0 unused): error correction codewords per block, and the number of blocks.
    private static final int[] ECC = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[] BLOCKS = {0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};
    private static final int[][] ALIGN = {null, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
            {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}};
    private static final int MAX_VERSION = 10;

    private final boolean[][] fn;   // function modules (finders, timing, alignment, format and version areas)
    private final int version;

    private Qr(int version) {
        this.version = version;
        size = version * 4 + 17;
        dark = new boolean[size][size];
        fn = new boolean[size][size];
    }

    /** The QR code for this text (UTF-8). IllegalArgumentException when it's too long for version 10. */
    public static Qr encode(String text) {
        byte[] data = text.getBytes(Charset.forName("UTF-8"));
        int v = 1;
        while (v <= MAX_VERSION && 4 + countBits(v) + data.length * 8 > dataCodewords(v) * 8) v++;
        if (v > MAX_VERSION) throw new IllegalArgumentException("too long for a QR code: " + data.length + " bytes");
        Qr q = new Qr(v);
        q.drawFunctions();
        q.drawData(q.codewords(data));
        int best = 0, bestScore = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            q.mask(m);
            q.drawFormat(m);
            int s = q.penalty();
            if (s < bestScore) { bestScore = s; best = m; }
            q.mask(m);   // XOR again: undone
        }
        q.mask(best);
        q.drawFormat(best);
        return q;
    }

    private static int countBits(int v) { return v < 10 ? 8 : 16; }

    /** All codewords of a version (data and error correction), from the modules left for them. */
    static int rawCodewords(int v) {
        int r = (16 * v + 128) * v + 64;
        if (v >= 2) {
            int n = v / 7 + 2;
            r -= (25 * n - 10) * n - 55;
            if (v >= 7) r -= 36;
        }
        return r / 8;
    }

    static int dataCodewords(int v) { return rawCodewords(v) - ECC[v] * BLOCKS[v]; }

    // ---- codewords ----

    /** Mode, count, bytes, terminator and padding; split into blocks, error correction added, interleaved. */
    private byte[] codewords(byte[] data) {
        int cap = dataCodewords(version);
        byte[] buf = new byte[cap];
        int[] pos = {0};
        put(buf, pos, 0x4, 4);
        put(buf, pos, data.length, countBits(version));
        for (byte b : data) put(buf, pos, b & 0xFF, 8);
        put(buf, pos, 0, Math.min(4, cap * 8 - pos[0]));
        pos[0] = (pos[0] + 7) / 8 * 8;
        for (int i = pos[0] / 8, p = 0xEC; i < cap; i++, p ^= 0xEC ^ 0x11) buf[i] = (byte) p;

        int blocks = BLOCKS[version], ecc = ECC[version], raw = rawCodewords(version);
        int shortBlocks = blocks - raw % blocks, shortLen = raw / blocks - ecc;   // data codewords in a short block
        byte[][] d = new byte[blocks][], e = new byte[blocks][];
        int[] gen = generator(ecc);
        for (int b = 0, k = 0; b < blocks; b++) {
            int n = shortLen + (b < shortBlocks ? 0 : 1);
            d[b] = new byte[n];
            System.arraycopy(buf, k, d[b], 0, n);
            k += n;
            e[b] = remainder(d[b], gen);
        }
        byte[] out = new byte[raw];
        int o = 0;
        for (int i = 0; i <= shortLen; i++)
            for (int b = 0; b < blocks; b++) if (i < d[b].length) out[o++] = d[b][i];
        for (int i = 0; i < ecc; i++)
            for (int b = 0; b < blocks; b++) out[o++] = e[b][i];
        return out;
    }

    private static void put(byte[] buf, int[] pos, int value, int bits) {
        for (int i = bits - 1; i >= 0; i--, pos[0]++)
            if (((value >>> i) & 1) != 0) buf[pos[0] >>> 3] |= (byte) (0x80 >>> (pos[0] & 7));
    }

    /** GF(256) product, field polynomial x^8 + x^4 + x^3 + x^2 + 1. */
    static int mul(int a, int b) {
        int r = 0;
        while (b != 0) {
            if ((b & 1) != 0) r ^= a;
            a <<= 1;
            if ((a & 0x100) != 0) a ^= 0x11D;
            b >>>= 1;
        }
        return r;
    }

    /** Reed-Solomon generator (x + a^0)(x + a^1)...(x + a^(n-1)), highest power first, leading 1 included. */
    static int[] generator(int n) {
        int[] g = {1};
        int root = 1;
        for (int i = 0; i < n; i++) {
            int[] ng = new int[g.length + 1];
            for (int j = 0; j < ng.length; j++)
                ng[j] = (j < g.length ? g[j] : 0) ^ (j >= 1 ? mul(root, g[j - 1]) : 0);
            g = ng;
            root = mul(root, 2);
        }
        return g;
    }

    /** The error correction codewords: data * x^n mod generator. */
    static byte[] remainder(byte[] data, int[] gen) {
        int n = gen.length - 1;
        int[] r = new int[n];
        for (byte b : data) {
            int f = (b & 0xFF) ^ r[0];
            System.arraycopy(r, 1, r, 0, n - 1);
            r[n - 1] = 0;
            for (int k = 0; k < n; k++) r[k] ^= mul(gen[k + 1], f);
        }
        byte[] out = new byte[n];
        for (int k = 0; k < n; k++) out[k] = (byte) r[k];
        return out;
    }

    // ---- modules ----

    private void set(int x, int y, boolean d) { dark[y][x] = d; fn[y][x] = true; }

    private void drawFunctions() {
        for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);
        int[] a = ALIGN[version];
        int last = a.length - 1;
        for (int i = 0; i < a.length; i++)
            for (int j = 0; j < a.length; j++) {
                if ((i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0)) continue;   // the finders
                for (int dy = -2; dy <= 2; dy++)
                    for (int dx = -2; dx <= 2; dx++)
                        set(a[i] + dx, a[j] + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        drawFormat(0);   // reserves the format areas; drawn again for the chosen mask
        if (version >= 7) {
            int r = version;
            for (int i = 0; i < 12; i++) r = (r << 1) ^ ((r >>> 11) * 0x1F25);
            long bits = ((long) version << 12) | r;
            for (int i = 0; i < 18; i++) {
                boolean d = ((bits >>> i) & 1) != 0;
                int p = size - 11 + i % 3, q = i / 3;
                set(p, q, d);
                set(q, p, d);
            }
        }
    }

    /** A finder pattern centred here, with its light separator (clipped at the edges). */
    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++)
            for (int dx = -4; dx <= 4; dx++) {
                int x = cx + dx, y = cy + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) continue;
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                set(x, y, dist != 2 && dist != 4);
            }
    }

    /** Format information: level M (00) and the mask, both copies, and the dark module. */
    private void drawFormat(int mask) {
        int data = mask;   // level M's bits are 00
        int r = data;
        for (int i = 0; i < 10; i++) r = (r << 1) ^ ((r >>> 9) * 0x537);
        int bits = ((data << 10) | r) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
        set(8, 7, bit(bits, 6));
        set(8, 8, bit(bits, 7));
        set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
        set(8, size - 8, true);
    }

    private static boolean bit(int v, int i) { return ((v >>> i) & 1) != 0; }

    /** Codewords in the two-column zigzag, from the bottom right, skipping the timing column. */
    private void drawData(byte[] cw) {
        int i = 0, total = cw.length * 8;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            boolean up = ((right + 1) & 2) == 0;
            for (int v = 0; v < size; v++) {
                int y = up ? size - 1 - v : v;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (fn[y][x]) continue;
                    if (i < total) dark[y][x] = ((cw[i >>> 3] >>> (7 - (i & 7))) & 1) != 0;
                    i++;
                }
            }
        }
    }

    /** XORs the mask over the data modules (a second call undoes it). */
    private void mask(int m) {
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++) {
                if (fn[y][x]) continue;
                boolean flip;
                switch (m) {
                    case 0: flip = (x + y) % 2 == 0; break;
                    case 1: flip = y % 2 == 0; break;
                    case 2: flip = x % 3 == 0; break;
                    case 3: flip = (x + y) % 3 == 0; break;
                    case 4: flip = (y / 2 + x / 3) % 2 == 0; break;
                    case 5: flip = x * y % 2 + x * y % 3 == 0; break;
                    case 6: flip = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: flip = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (flip) dark[y][x] = !dark[y][x];
            }
    }

    /** The standard's mask penalty: runs, 2x2 blocks, finder look-alikes, dark balance. Lower reads better. */
    private int penalty() {
        int p = 0;
        for (int pass = 0; pass < 2; pass++)
            for (int a = 0; a < size; a++) {
                int run = 1;
                for (int b = 1; b <= size; b++) {
                    boolean same = b < size && at(pass, a, b) == at(pass, a, b - 1);
                    if (same) { run++; continue; }
                    if (run >= 5) p += run - 2;
                    run = 1;
                }
                for (int b = 0; b + 11 <= size; b++)
                    if (finderLike(pass, a, b, false) || finderLike(pass, a, b, true)) p += 40;
            }
        for (int y = 0; y + 1 < size; y++)
            for (int x = 0; x + 1 < size; x++) {
                boolean c = dark[y][x];
                if (c == dark[y][x + 1] && c == dark[y + 1][x] && c == dark[y + 1][x + 1]) p += 3;
            }
        int d = 0, total = size * size;
        for (boolean[] row : dark) for (boolean m : row) if (m) d++;
        int k = (Math.abs(d * 20 - total * 10) + total - 1) / total - 1;
        return p + Math.max(0, k) * 10;
    }

    /** Pass 0 reads rows (a = row), pass 1 columns (a = column). */
    private boolean at(int pass, int a, int b) { return pass == 0 ? dark[a][b] : dark[b][a]; }

    private static final boolean[] FINDER = {true, false, true, true, true, false, true, false, false, false, false};

    private boolean finderLike(int pass, int a, int b, boolean reversed) {
        for (int i = 0; i < 11; i++)
            if (at(pass, a, b + i) != FINDER[reversed ? 10 - i : i]) return false;
        return true;
    }
}
