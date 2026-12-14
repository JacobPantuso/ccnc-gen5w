package dev.ccnc.rearcam;

/**
 * Repaints the stock app's white car renders in another body colour, on the unit (plain Java, no android.graphics).
 *
 * The stock car is white paint over dark glass, tyres and trim, with coloured lamps, sensor waves and warning
 * marks. A pixel is paint when it is near-neutral (little saturation) and light; it keeps its alpha and takes the
 * body colour at a brightness that follows the stock shading (dark body, bright highlights stay bright, so the car
 * still reads on a dark panel). Dark neutral pixels (glass, tyres, shadows) and every saturated pixel (lamps, teal
 * sensor waves, red and amber marks) are left exactly as they are.
 */
final class Paint {
    private Paint() {}

    /** Ioniq 6 "Abyss Black Pearl"-like body: near-black with a little blue. */
    static final int BLACK = 0xFF15181E;

    /** Lightness below which a neutral pixel isn't paint (glass, tyres, panel gaps). */
    static final int MIN_PAINT = 120;
    /** Lightness down to which neutral body shading joined to the paint is painted too (doors in shadow). */
    static final int MIN_SHADE = 90;
    /** Most a paint pixel's channels may differ (stock white paint is grey with a faint cool cast). */
    static final int MAX_CHROMA = 30;

    static boolean paint(int p) {
        if ((p >>> 24) == 0) return false;
        int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, b = p & 0xFF;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max - min <= MAX_CHROMA && ((r * 77 + g * 150 + b * 29) >> 8) >= MIN_PAINT;
    }

    static boolean shade(int p) {
        if ((p >>> 24) <= 128) return false;
        int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, b = p & 0xFF;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max - min <= MAX_CHROMA && ((r * 77 + g * 150 + b * 29) >> 8) >= MIN_SHADE;
    }

    /**
     * Which pixels are the car's paint. Paint pixels are grouped into 8-connected regions. A region that fills most
     * of a box spanning most of the image is a plate or card behind the car, not the car, and is dropped. The car is
     * the largest region left; regions of at least 0.3 % of its size whose box sits inside the car's box (widened by
     * 8 %, for the mirrors) belong to it, unless at least 80 % of their edge is dark (a rim inside its tyre).
     * Everything else (signs, key fobs, lane marks, trailers) is left alone. Mid-grey shading joined to the car is
     * then added (see below). Returns null when there's no car-sized region (under {@code minCar} pixels).
     */
    static boolean[] car(int[] px, int w, int h, int minCar, double minShare) {
        int n = px.length;
        int[] lab = new int[n];
        java.util.Arrays.fill(lab, -1);
        int[] stack = new int[n];
        java.util.ArrayList<int[]> reg = new java.util.ArrayList<int[]>(); // {size, x0, y0, x1, y1}
        for (int i = 0; i < n; i++) {
            if (lab[i] >= 0 || !paint(px[i])) continue;
            int id = reg.size(), sp = 0, size = 0, x0 = w, y0 = h, x1 = -1, y1 = -1;
            lab[i] = id;
            stack[sp++] = i;
            while (sp > 0) {
                int k = stack[--sp], x = k % w, y = k / w;
                size++;
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx, yy = y + dy;
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    int q = yy * w + xx;
                    if (lab[q] < 0 && paint(px[q])) { lab[q] = id; stack[sp++] = q; }
                }
            }
            reg.add(new int[]{size, x0, y0, x1, y1});
        }
        int best = -1;
        boolean[] plate = new boolean[reg.size()];
        for (int k = 0; k < reg.size(); k++) {
            int[] r = reg.get(k);
            int bw = r[3] - r[1] + 1, bh = r[4] - r[2] + 1;
            if (bw > 0.6 * w && bh > 0.6 * h && r[0] > 0.85 * bw * bh) { plate[k] = true; continue; }
            if (best < 0 || r[0] > reg.get(best)[0]) best = k;
        }
        if (best < 0 || reg.get(best)[0] < minCar) return null;
        int[] c = reg.get(best);
        int mx = (int) Math.ceil(0.08 * (c[3] - c[1] + 1)), my = (int) Math.ceil(0.02 * (c[4] - c[2] + 1));
        // How much of each region's edge is dark and opaque (tyre, glass, trim) rather than see-through or paint.
        int[] darkEdge = new int[reg.size()], allEdge = new int[reg.size()];
        for (int i = 0; i < n; i++) {
            if (lab[i] < 0) continue;
            int x = i % w, y = i / w;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int xx = x + dx, yy = y + dy;
                if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                int q = yy * w + xx;
                if (lab[q] == lab[i]) continue;
                allEdge[lab[i]]++;
                if (lab[q] < 0 && (px[q] >>> 24) > 128 && lum(px[q]) < MIN_SHADE) darkEdge[lab[i]]++;
            }
        }
        boolean[] keep = new boolean[reg.size()];
        for (int k = 0; k < reg.size(); k++) {
            int[] r = reg.get(k);
            // a light part ringed by dark (a wheel rim inside its tyre) is not paint
            keep[k] = k == best || (!plate[k] && r[0] * 1000L >= 3L * c[0] && 10L * darkEdge[k] < 8L * allEdge[k]
                    && r[1] >= c[1] - mx && r[3] <= c[3] + mx && r[2] >= c[2] - my && r[4] <= c[4] + my);
        }
        boolean[] m = new boolean[n];
        for (int i = 0; i < n; i++) m[i] = lab[i] >= 0 && keep[lab[i]];
        // Only a white car is repainted. A render whose car is dark grey or silver has no large light region but its
        // highlights, roof, a glow or a light beam: the mask is then a small share of the picture (under minShare of
        // its opaque pixels) or mostly see-through (more mask pixels than opaque pixels in its box). Leave those stock.
        int opaque = 0, masked = 0, boxOpaque = 0, x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int i = 0; i < n; i++) {
            if ((px[i] >>> 24) > 128) opaque++;
            if (!m[i]) continue;
            masked++;
            int x = i % w, y = i / w;
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y;
        }
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) if ((px[y * w + x] >>> 24) > 128) boxOpaque++;
        if (masked < minShare * opaque || masked > boxOpaque) return null;
        // Panels turned away from the light (the doors on a side view) are mid grey, just under MIN_PAINT. A connected
        // area of neutral, opaque pixels down to MIN_SHADE joins the paint when at least 60 % of its edge is
        // paint (see-through edges, the shadow under the car, don't count). The grey reflections in the glass are
        // edged by dark glass and stay as they are. Paint regions dropped above are never grown into (and don't count
        // as edge), so a plate, sign or rim that was left out can't come back through the grey around it.
        int[] lab2 = new int[n];
        java.util.Arrays.fill(lab2, -1);
        int[] area = new int[n];
        for (int i = 0; i < n; i++) {
            if (m[i] || lab2[i] >= 0 || !shade(px[i])) continue;
            int sp = 0, cnt = 0, edgePaint = 0, edgeOther = 0;
            lab2[i] = i;
            stack[sp++] = i;
            while (sp > 0) {
                int k = stack[--sp], x = k % w, y = k / w;
                area[cnt++] = k;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    if (dx == 0 && dy == 0) continue;
                    int xx = x + dx, yy = y + dy;
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue;
                    int q = yy * w + xx;
                    if (m[q]) edgePaint++;
                    else if (lab[q] >= 0) continue;
                    else if (lab2[q] < 0 && shade(px[q])) { lab2[q] = i; stack[sp++] = q; }
                    else if (lab2[q] != i && (px[q] >>> 24) > 128) edgeOther++;
                }
            }
            if (edgePaint > 0 && 2 * edgePaint >= 3 * edgeOther) for (int j = 0; j < cnt; j++) m[area[j]] = true;
        }
        return m;
    }

    /**
     * Repaints the car's pixels ({@code mask}) of {@code px} in place in body colour {@code body}; returns how many
     * pixels changed. Shading follows the stock render relative to its own paint: the median paint lightness is the
     * body colour itself, darker paint is shaded towards black (to 45 % at the darkest), lighter paint lifts towards
     * white (up to 45 %, so highlights still read). Shading is measured from MIN_SHADE; pixels just above it blend
     * from the stock colour.
     */
    static int repaint(int[] px, boolean[] mask, int body) {
        int br = (body >>> 16) & 0xFF, bg = (body >>> 8) & 0xFF, bb = body & 0xFF;
        int[] hist = new int[256];
        int cnt = 0;
        for (int i = 0; i < px.length; i++) if (mask[i]) { hist[lum(px[i])]++; cnt++; }
        if (cnt == 0) return 0;
        int med = 0;
        for (int acc = 0; med < 255 && (acc += hist[med]) * 2 < cnt; med++) ;
        med = Math.max(med, MIN_PAINT + 1);
        int lo = MIN_SHADE;
        int changed = 0;
        for (int i = 0; i < px.length; i++) {
            if (!mask[i]) continue;
            int p = px[i], a = p >>> 24;
            int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, b = p & 0xFF;
            int l = lum(p);
            int nr, ng, nb;
            if (l <= med) {
                double k = 0.45 + 0.55 * Math.max(0, l - lo) / (double) (med - lo);
                nr = (int) Math.round(br * k); ng = (int) Math.round(bg * k); nb = (int) Math.round(bb * k);
            } else {
                double u = (l - med) / (double) Math.max(1, 255 - med);
                double lift = 0.45 * u * u;
                nr = ch(br, lift); ng = ch(bg, lift); nb = ch(bb, lift);
            }
            double edge = Math.min(1.0, Math.max(0, l - lo) / 12.0);
            nr = mix(r, nr, edge); ng = mix(g, ng, edge); nb = mix(b, nb, edge);
            int q = a << 24 | nr << 16 | ng << 8 | nb;
            if (q != p) { px[i] = q; changed++; }
        }
        return changed;
    }

    /**
     * The night entry of a car render: the same drawing as the day one, darker. Where the day entry is paint
     * ({@code mask}) and the night pixel is still neutral, the night pixel becomes the repainted day pixel
     * ({@code dayPainted}) darkened by the night/day lightness ratio of that pixel, so the night art keeps its own
     * dimming. Alpha and everything outside the mask stay as they are. Returns how many pixels changed.
     */
    static int repaintNight(int[] night, int[] dayStock, int[] dayPainted, boolean[] mask) {
        int changed = 0;
        for (int i = 0; i < night.length; i++) {
            if (!mask[i]) continue;
            int p = night[i], a = p >>> 24;
            if (a == 0) continue;
            int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, b = p & 0xFF;
            if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > MAX_CHROMA) continue;
            double k = Math.min(1.2, lum(p) / (double) Math.max(1, lum(dayStock[i])));
            int d = dayPainted[i];
            int q = a << 24 | scale((d >>> 16) & 0xFF, k) << 16 | scale((d >>> 8) & 0xFF, k) << 8 | scale(d & 0xFF, k);
            if (q != p) { night[i] = q; changed++; }
        }
        return changed;
    }

    private static int scale(int c, double k) { return Math.min(255, (int) Math.round(c * k)); }

    private static int lum(int p) {
        return ((((p >>> 16) & 0xFF) * 77 + ((p >>> 8) & 0xFF) * 150 + (p & 0xFF) * 29) >> 8);
    }

    private static int ch(int c, double lift) { return (int) Math.round(c + (255 - c) * lift); }

    private static int mix(int from, int to, double k) { return (int) Math.round(from + (to - from) * k); }
}
