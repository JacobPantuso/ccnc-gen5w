package dev.ccnc.naviskin;

/**
 * ccNC shapes for the navigation engine's own buttons, panels, list rows and keys (used by {@link Npkg}).
 *
 * Stock draws them as bevelled, gradient-filled, drop-shadowed grey shapes. ccNC draws a flat card: one fill from the
 * ccNC slate tones, a 1 px light border, a larger corner radius and no shadow; a focused shape (stock: teal outline)
 * gets a 2 px accent border, a selected one (stock: teal fill) the flat accent. Only a shape that is clearly a plain
 * surface is redrawn: a solid shape (most of its box opaque) with no content of its own (neutral greys or the teal
 * only, no light glyph or text, a narrow brightness range inside), dark (night art; light art stays), at least 8 px.
 * Everything else (icons, glyphs, toggles, sliders, gradients, lines) is left to {@link Npkg#recolour}.
 *
 * The image keeps its size, kind and stretch data. For a 9-patch the new corners must sit inside the fixed
 * (non-stretching) edges, so the radius is limited to them, and the drawing is uniform across every stretch region.
 * Alpha only changes where the stock shadow was (cleared) and at the new rounded corners.
 */
final class Restyle {
    private Restyle() {}

    // ccNC tones (Palette.java / ccNC Home): darkest surface .. lightest raised surface, the accent, the border.
    static final int[] LO = {0x14, 0x1D, 0x27}, HI = {0x2E, 0x3D, 0x4C}, ACCENT = {0x00, 0xAA, 0xD2};
    static final int BORDER_A = 0x21;   // white at 13 % (BORDER 0x21FFFFFF)
    static final int RADIUS = 24;       // ccNC card radius at this screen's scale

    /** Redraws im (RGBA) in place when it is a plain surface; true when it did. r is its stored record. */
    static boolean apply(Npkg.Image im, byte[] r) {
        if (im.bpp != 4 || (im.kind != 0 && im.kind != 1)) return false;
        int w = im.w, h = im.h;
        byte[] px = im.px;
        // the body: pixels at least half opaque
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if ((px[(y * w + x) * 4 + 3] & 0xFF) >= 128) {
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y;
            }
        }
        if (x1 < 0) return false;
        int bw = x1 - x0 + 1, bh = y1 - y0 + 1;
        if (bw < 8 || bh < 8) return false;

        // inside: the body inset by 4 px (past the stock bevel and outline)
        int in = Math.min(4, Math.min(bw, bh) / 4);
        int solid = 0, n = 0, neutral = 0, accent = 0, bright = 0;
        long sa = 0, sr = 0, sg = 0, sb = 0;
        int[] lumHist = new int[256];
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            int i = (y * w + x) * 4, a = px[i + 3] & 0xFF;
            if (a >= 200) solid++;
            if (x < x0 + in || x > x1 - in || y < y0 + in || y > y1 - in || a < 200) continue;
            int cr = px[i] & 0xFF, cg = px[i + 1] & 0xFF, cb = px[i + 2] & 0xFF;
            int max = Math.max(cr, Math.max(cg, cb)), min = Math.min(cr, Math.min(cg, cb));
            float sat = max == 0 ? 0 : (max - min) / (float) max;
            int lum = (299 * cr + 587 * cg + 114 * cb) / 1000;
            n++;
            if (sat < 0.18f) neutral++;
            else if (isAccent(cr, cg, cb, max, min, sat)) accent++;
            if (lum > 180) bright++;
            lumHist[lum]++;
            sa += a; sr += cr; sg += cg; sb += cb;
        }
        int innerArea = Math.max(1, (bw - 2 * in) * (bh - 2 * in));
        if (n < 16 || solid < 0.80f * bw * bh) return false;              // not a solid shape
        if (n < 0.99f * innerArea) return false;                          // see-through glyph or hole inside
        if (neutral + accent < 0.97f * n || bright > 0.01f * n) return false; // has colours or a light glyph
        int p5 = pct(lumHist, n, 0.05f), p95 = pct(lumHist, n, 0.95f);
        boolean accentFill = accent > 0.5f * n;
        if (!accentFill && (p95 - p5 > 64 || sr / n + sg / n + sb / n > 3 * 128)) return false; // content, or light art

        // no content: inside, each row is one tone (a vertical gradient is fine; a glyph, picture or split isn't)
        int busy = 0, rows = 0, prev = -1, step = 0;
        for (int y = y0 + in; y <= y1 - in; y++) {
            int lo = 255, hi = 0, m = 0;
            for (int x = x0 + in; x <= x1 - in; x++) {
                int i = (y * w + x) * 4;
                if ((px[i + 3] & 0xFF) < 200) continue;
                int lum = (299 * (px[i] & 0xFF) + 587 * (px[i + 1] & 0xFF) + 114 * (px[i + 2] & 0xFF)) / 1000;
                if (lum < lo) lo = lum; if (lum > hi) hi = lum; m++;
            }
            if (m == 0) continue;
            rows++;
            int mid = (lo + hi) / 2;                    // a hard step between rows: two bands, a split, a line
            if (prev >= 0 && Math.abs(mid - prev) > 8) step++;
            prev = mid;
            if (hi - lo > 10) busy++;
        }
        if (rows == 0 || busy > rows / 20 || step > 0) return false;

        // a rounded rectangle: about the same radius at all four corners, and every row and column between the
        // corners opaque from edge to edge (no tail, notch, tab or one-sided rounding)
        int rTL = diag(px, w, x0, y0, 1, 1, bw, bh), rTR = diag(px, w, x1, y0, -1, 1, bw, bh);
        int rBL = diag(px, w, x0, y1, 1, -1, bw, bh), rBR = diag(px, w, x1, y1, -1, -1, bw, bh);
        int rMin = Math.min(Math.min(rTL, rTR), Math.min(rBL, rBR)), rMax = Math.max(Math.max(rTL, rTR), Math.max(rBL, rBR));
        if (rMax - rMin > 3) return false;
        int edge = (int) Math.ceil(rMax * 1.0f) + 1;
        for (int y = y0 + edge; y <= y1 - edge; y++)
            if (!opaque(px, w, x0, y) || !opaque(px, w, x1, y)) return false;
        for (int x = x0 + edge; x <= x1 - edge; x++)
            if (!opaque(px, w, x, y0) || !opaque(px, w, x, y1)) return false;

        // focus outline: the teal in the outer 3 px ring while the inside isn't
        int ring = 0, ringAccent = 0;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            if (x >= x0 + 3 && x <= x1 - 3 && y >= y0 + 3 && y <= y1 - 3) continue;
            int i = (y * w + x) * 4;
            if ((px[i + 3] & 0xFF) < 128) continue;
            int cr = px[i] & 0xFF, cg = px[i + 1] & 0xFF, cb = px[i + 2] & 0xFF;
            int max = Math.max(cr, Math.max(cg, cb)), min = Math.min(cr, Math.min(cg, cb));
            float sat = max == 0 ? 0 : (max - min) / (float) max;
            ring++;
            if (isAccent(cr, cg, cb, max, min, sat)) ringAccent++;
        }
        boolean focused = !accentFill && ring > 0 && ringAccent > 0.25f * ring;

        // square stock corners (a bar or a full panel) stay square
        boolean square = opaque(px, w, x0, y0) && opaque(px, w, x1, y0) && opaque(px, w, x0, y1) && opaque(px, w, x1, y1);
        // ccNC rounds a little more than stock (x1.5, at most the card radius or a pill)
        float rad = square ? 0 : Math.max(rMin, Math.min(rMax * 1.5f, Math.min(RADIUS, Math.min(bw, bh) / 2f)));
        if (im.kind == 1 && !square) rad = Math.min(rad, cornerRoom(r, w, h, x0, y0, x1, y1));
        if (rad < 0) return false;

        int fillA = (int) (sa / n);
        int[] fill;
        if (accentFill) fill = ACCENT;
        else {
            float l = (0.299f * sr + 0.587f * sg + 0.114f * sb) / n / 255f;
            float t = Math.max(0f, Math.min(1f, (l - 0.08f) / 0.27f));
            fill = new int[]{mix(LO[0], HI[0], t), mix(LO[1], HI[1], t), mix(LO[2], HI[2], t)};
        }
        int bwid = focused ? 2 : (square ? 0 : 1);
        int[] bc = focused ? ACCENT : new int[]{255, 255, 255};
        int ba = focused ? 255 : BORDER_A;

        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = (y * w + x) * 4;
            float cov = coverage(x + 0.5f, y + 0.5f, x0, y0, x1 + 1, y1 + 1, rad);
            if (cov <= 0f) { px[i] = px[i + 1] = px[i + 2] = px[i + 3] = 0; continue; }
            // inside the border band?
            float inner = bwid == 0 ? 1f : 1f - coverage(x + 0.5f, y + 0.5f, x0 + bwid, y0 + bwid, x1 + 1 - bwid, y1 + 1 - bwid, Math.max(0f, rad - bwid));
            float k = inner * ba / 255f;
            int cr = Math.round(fill[0] + (bc[0] - fill[0]) * k);
            int cg = Math.round(fill[1] + (bc[1] - fill[1]) * k);
            int cb = Math.round(fill[2] + (bc[2] - fill[2]) * k);
            int a = Math.round(cov * (focused && inner > 0 ? Math.max(fillA, 255 * inner) : fillA));
            px[i] = (byte) cr; px[i + 1] = (byte) cg; px[i + 2] = (byte) cb; px[i + 3] = (byte) Math.min(255, a);
        }
        return true;
    }

    /** Pixel coverage of a rounded rectangle [l, r) x [t, b) with corner radius rad at (x, y). */
    static float coverage(float x, float y, float l, float t, float r, float b, float rad) {
        if (x < l || x > r || y < t || y > b) return Math.max(0f, Math.min(1f, Math.min(Math.min(x - l, r - x), Math.min(y - t, b - y)) + 0.5f));
        float cx = x < l + rad ? l + rad : x > r - rad ? r - rad : x;
        float cy = y < t + rad ? t + rad : y > b - rad ? b - rad : y;
        float dx = x - cx, dy = y - cy;
        float edge = Math.min(Math.min(x - l, r - x), Math.min(y - t, b - y));
        float d = (dx == 0 && dy == 0) ? edge : rad - (float) Math.sqrt(dx * dx + dy * dy);
        return Math.max(0f, Math.min(1f, d + 0.5f));
    }

    /** Room for a corner inside a 9-patch's fixed edges: the radius must end before the first/last stretch region. */
    static float cornerRoom(byte[] r, int w, int h, int x0, int y0, int x1, int y1) {
        int nx = Npkg.u16(r, 12), ny = Npkg.u16(r, 14);
        if (16 + 2 * (nx + ny) > r.length - Npkg.le(r, 8) || nx < 1 || ny < 1) return -1;
        int[] fx = fixedEnds(r, 16, nx, w), fy = fixedEnds(r, 16 + 2 * nx, ny, h);
        if (fx == null || fy == null) return -1;
        return Math.min(Math.min(fx[0] - x0, (x1 + 1) - (w - fx[1])), Math.min(fy[0] - y0, (y1 + 1) - (h - fy[1])));
    }

    /** {fixed length at the start, fixed length at the end} of a segment list (u16 each, 0x8000 = stretches). */
    private static int[] fixedEnds(byte[] r, int at, int count, int total) {
        int sum = 0, start = -1, end = 0;
        for (int k = 0; k < count; k++) {
            int s = Npkg.u16(r, at + 2 * k), len = s & 0x7FFF;
            if ((s & 0x8000) != 0) { if (start < 0) start = sum; end = 0; }
            else end += len;
            sum += len;
        }
        if (sum != total) return null;
        if (start < 0) return new int[]{total, total};
        return new int[]{start, end};
    }

    private static boolean opaque(byte[] px, int w, int x, int y) { return (px[(y * w + x) * 4 + 3] & 0xFF) >= 128; }

    /** Steps along a corner's diagonal (from the box corner inwards) to the first opaque pixel: about 0.29 x radius. */
    private static int diag(byte[] px, int w, int x, int y, int dx, int dy, int bw, int bh) {
        int lim = Math.min(bw, bh) / 2;
        for (int k = 0; k < lim; k++) if (opaque(px, w, x + dx * k, y + dy * k)) return Math.round(k / 0.2929f);
        return lim * 4;
    }
    private static int mix(int a, int b, float t) { return Math.round(a + (b - a) * t); }
    private static int pct(int[] hist, int n, float q) {
        int want = (int) (n * q), c = 0;
        for (int i = 0; i < 256; i++) { c += hist[i]; if (c > want) return i; }
        return 255;
    }

    static boolean isAccent(int r, int g, int b, int max, int min, float sat) {
        if (sat <= 0.35f || max <= 60) return false;
        float c = max - min, hh;
        if (max == r) hh = ((g - b) / c) % 6f; else if (max == g) hh = (b - r) / c + 2f; else hh = (r - g) / c + 4f;
        hh *= 60f;
        if (hh < 0) hh += 360f;
        return hh >= 172f && hh <= 205f;
    }
}
