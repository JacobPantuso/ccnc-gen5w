package dev.ccnc.home;

import java.util.Locale;

/**
 * The car body the drive mode popup draws ({@link DriveScene}), and which one this car has. Generic shapes, in metres:
 * x is ahead of the car's middle, z up.
 */
enum DriveBody {
    SEDAN(1.42f, -1.42f, 0.35f, 0.30f, 0.93f, 1.02f, 0.665f, 0.90f, 1.10f, -2.05f, new float[]{0.84f, -0.45f}, new float[]{-0.38f}, new float[][]{
            {2.10f, 0.56f, 0.80f, 0.26f, 0.9f}, {2.06f, 0.72f, 0.84f, 0.24f, 0.45f}, {1.75f, 0.88f, 0.87f, 0.20f, 0}, {1.08f, 1.02f, 0.85f, 0.20f, 0.9f},
            {0.10f, 1.42f, 0.64f, 0.12f, 0.6f}, {-0.55f, 1.47f, 0.63f, 0, 0}, {-1.30f, 1.33f, 0.62f, -0.06f, 0.6f}, {-2.05f, 1.08f, 0.74f, -0.14f, 0},
            {-2.20f, 1.02f, 0.78f, -0.16f, 0.9f}, {-2.17f, 0.72f, 0.82f, -0.16f, 0.9f}}),
    HATCH(1.33f, -1.27f, 0.35f, 0.30f, 0.92f, 1.04f, 0.68f, 0.93f, 1.07f, -1.92f, new float[]{0.86f, -0.38f}, new float[]{-0.32f, -1.22f}, new float[][]{
            {2.00f, 0.58f, 0.80f, 0.25f, 0.9f}, {1.96f, 0.74f, 0.84f, 0.23f, 0.45f}, {1.67f, 0.91f, 0.87f, 0.19f, 0}, {1.05f, 1.05f, 0.85f, 0.19f, 0.9f},
            {0.18f, 1.45f, 0.66f, 0.12f, 0.6f}, {-0.50f, 1.51f, 0.65f, 0, 0}, {-1.42f, 1.45f, 0.63f, -0.05f, 0.9f}, {-1.90f, 1.12f, 0.75f, -0.12f, 0.6f},
            {-2.00f, 1.00f, 0.79f, -0.14f, 0}, {-1.98f, 0.70f, 0.82f, -0.14f, 0.9f}}),
    SUV(1.38f, -1.38f, 0.39f, 0.36f, 0.95f, 1.13f, 0.80f, 1.02f, 1.13f, -2.06f, new float[]{0.86f, -0.42f}, new float[]{-0.36f, -1.40f}, new float[][]{
            {2.10f, 0.68f, 0.83f, 0.22f, 0.9f}, {2.07f, 0.90f, 0.87f, 0.20f, 0.45f}, {1.80f, 1.04f, 0.90f, 0.17f, 0}, {1.12f, 1.14f, 0.88f, 0.17f, 0.9f},
            {0.40f, 1.61f, 0.71f, 0.10f, 0.6f}, {-0.45f, 1.70f, 0.70f, 0, 0}, {-1.70f, 1.64f, 0.67f, -0.06f, 0.9f}, {-2.05f, 1.22f, 0.79f, -0.12f, 0.6f},
            {-2.17f, 1.08f, 0.83f, -0.13f, 0}, {-2.15f, 0.74f, 0.86f, -0.13f, 0.9f}}),
    WAGON(1.42f, -1.42f, 0.35f, 0.30f, 0.93f, 1.02f, 0.665f, 0.92f, 1.10f, -2.14f, new float[]{0.84f, -0.45f}, new float[]{-0.38f, -1.38f}, new float[][]{
            {2.10f, 0.56f, 0.80f, 0.26f, 0.9f}, {2.06f, 0.72f, 0.84f, 0.24f, 0.45f}, {1.75f, 0.88f, 0.87f, 0.20f, 0}, {1.08f, 1.02f, 0.85f, 0.20f, 0.9f},
            {0.10f, 1.41f, 0.65f, 0.12f, 0.6f}, {-0.60f, 1.47f, 0.64f, 0, 0}, {-1.78f, 1.41f, 0.62f, -0.05f, 0.9f}, {-2.14f, 1.10f, 0.74f, -0.12f, 0.6f},
            {-2.24f, 1.00f, 0.79f, -0.14f, 0}, {-2.21f, 0.70f, 0.82f, -0.14f, 0.9f}}),
    MPV(1.50f, -1.45f, 0.37f, 0.30f, 0.96f, 1.13f, 0.76f, 1.05f, 1.52f, -2.16f, new float[]{1.12f, 0.12f, -1.00f}, new float[]{0.16f, -0.98f}, new float[][]{
            {2.16f, 0.62f, 0.84f, 0.22f, 0.9f}, {2.14f, 0.84f, 0.88f, 0.20f, 0.45f}, {1.94f, 1.01f, 0.90f, 0.17f, 0}, {1.50f, 1.13f, 0.89f, 0.17f, 0.9f},
            {0.72f, 1.68f, 0.75f, 0.10f, 0.6f}, {-0.20f, 1.80f, 0.75f, 0, 0}, {-1.92f, 1.75f, 0.73f, -0.04f, 0.9f}, {-2.16f, 1.26f, 0.83f, -0.09f, 0.6f},
            {-2.24f, 1.06f, 0.86f, -0.10f, 0}, {-2.22f, 0.70f, 0.88f, -0.10f, 0.9f}}),
    /** A pickup with four doors (Santa Cruz): the last rows after the cab are the bed's rails. */
    PICKUP(1.42f, -1.42f, 0.39f, 0.37f, 0.95f, 1.13f, 0.80f, 0.98f, 1.15f, -1.06f, new float[]{0.92f, -0.26f, -1.06f}, new float[]{-0.20f}, new float[][]{
            {2.14f, 0.68f, 0.83f, 0.22f, 0.9f}, {2.11f, 0.90f, 0.87f, 0.20f, 0.45f}, {1.84f, 1.04f, 0.90f, 0.17f, 0}, {1.16f, 1.14f, 0.88f, 0.17f, 0.9f},
            {0.46f, 1.59f, 0.71f, 0.10f, 0.6f}, {-0.20f, 1.67f, 0.70f, 0, 0}, {-0.78f, 1.62f, 0.68f, -0.03f, 0.9f, 1}, {-1.06f, 1.16f, 0.86f, -0.03f, 0.9f, 1},
            {-2.22f, 1.10f, 0.86f, -0.05f, 0.9f, 1}, {-2.20f, 0.70f, 0.87f, -0.05f, 0.9f, 1}}),
    /** A one-ton truck (Porter, Bongo): the cab over the front wheels, then a flat bed. */
    TRUCK(1.42f, -1.30f, 0.34f, 0.44f, 0.90f, 1.14f, 0.72f, 0.70f, 2.02f, 0.62f, new float[]{1.62f, 0.72f}, new float[0], new float[][]{
            {2.14f, 0.60f, 0.84f, 0.12f, 0.9f}, {2.16f, 0.88f, 0.86f, 0.12f, 0.45f}, {2.05f, 1.13f, 0.85f, 0.12f, 0.9f}, {1.60f, 1.79f, 0.76f, 0.09f, 0.6f},
            {1.22f, 1.90f, 0.75f, 0, 0}, {0.62f, 1.88f, 0.75f, 0, 0.9f, 1}, {0.56f, 0.93f, 0.90f, 0, 0.9f, 1}, {-2.26f, 0.93f, 0.90f, 0, 0.9f, 1}, {-2.27f, 0.58f, 0.90f, 0, 0.9f, 1}});

    /** The axles, the wheels, the bottom edge, half the width, the line under the windows, and the lamps' heights. */
    final float front, rear, wheel, sill, half, belt, lamp, tail;
    /** The side windows reach from here to there. */
    final float glassFrom, glassTo;
    /** The doors' shut lines, and the pillars between the windows. */
    final float[] doors, pillars;
    /** The top line from nose to tail: x, z, half its width, how far its middle bows ahead, a line across it (0: none), and 1 for a hard corner. */
    final float[][] top;

    DriveBody(float front, float rear, float wheel, float sill, float half, float belt, float lamp, float tail, float glassFrom, float glassTo, float[] doors, float[] pillars, float[][] top) {
        this.front = front; this.rear = rear; this.wheel = wheel; this.sill = sill; this.half = half; this.belt = belt; this.lamp = lamp; this.tail = tail;
        this.glassFrom = glassFrom; this.glassTo = glassTo; this.doors = doors; this.pillars = pillars; this.top = top;
    }

    /**
     * This car's body. Stock's settings app works it out from the car's own coding and picks the picture by it, so the
     * picture's name says it: split_bg_mode_eco_n_suv_ev. Two gaps: a Santa Cruz gets the sedan's picture (stock has none
     * for a pickup), and some terrain pictures name no body.
     *
     * @param product {@code ro.product.name}: wp_daudioplus_nx4ob_us
     * @param type {@code ro.product.opt.vehicletype}: 3 SUV, 4 MPV, 5 wagon, 2 hatchback; 1 or none says nothing
     */
    static DriveBody of(String img, String product, int type) {
        String s = img == null ? "" : img.toLowerCase(Locale.US), p = product == null ? "" : product.toLowerCase(Locale.US);
        if (p.contains("nx4ob") || s.contains("_ptruck")) return PICKUP;
        if (s.contains("_1ttruck")) return TRUCK;
        if (s.contains("_sedan")) return SEDAN;
        if (s.contains("_hatch")) return HATCH;
        if (s.contains("_suv")) return SUV;
        if (s.contains("_mpv")) return MPV;
        if (s.contains("_wagon")) return WAGON;
        switch (type) {
            case 2: return HATCH;
            case 3: return SUV;
            case 4: return MPV;
            case 5: return WAGON;
            default: return DriveKind.terrain(img) ? SUV : SEDAN;
        }
    }

    float nose() { return top[0][0]; }
    float end() { return top[top.length - 1][0]; }
    float height() { float z = 0; for (float[] r : top) z = Math.max(z, r[1]); return z; }

    /** The height (1) or half width (2) of the top line at {@code x}, straight between its corners. */
    float at(float x, int what) {
        for (int i = 1; i < top.length; i++) if (x >= top[i][0] && top[i][0] < top[i - 1][0]) {
            float f = Math.min(1, (x - top[i][0]) / (top[i - 1][0] - top[i][0]));
            return top[i][what] + f * (top[i - 1][what] - top[i][what]);
        }
        return top[top.length - 2][what];
    }
}
