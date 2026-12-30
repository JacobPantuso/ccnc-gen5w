package dev.ccnc.home;

import android.graphics.Color;
import android.opengl.GLES20;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * The drive mode popup's picture, drawn by the GPU (OpenGL ES 2, all the car has): a car in glowing lines on a moving
 * road, and what belongs to the mode around it (snow, leaves, speed streaks, mud, sand, air over the roof). Only lines,
 * points and one soft light on the ground, no full-screen effects. Everything is a function of the time, so there is no
 * state to keep. x is ahead of the car, y to its left, z up, in metres. GL thread only.
 */
final class DriveScene {
    private static final String EDGE = "precision mediump float; uniform vec2 uView;"
            + "float edge() { vec2 p = gl_FragCoord.xy / uView; vec2 e = smoothstep(vec2(0.0), vec2(0.14, 0.16), p) * smoothstep(vec2(0.0), vec2(0.14, 0.16), 1.0 - p); return e.x * e.y; }";

    // A line is a quad widened on the screen: position, the line's other end, side, alpha. Seen from the far end left and right
    // are swapped, so its side is given as 2 or -2 and turned round for the glow.
    private static final String LINE_V = "uniform mat4 uMvp; uniform vec2 uSize; uniform float uWidth, uScan, uFade; attribute vec3 aPos, aOther; attribute vec2 aSide;"
            + "varying float vSide, vA, vHot;"
            + "void main() { vec4 p = uMvp * vec4(aPos, 1.0), q = uMvp * vec4(aOther, 1.0);"
            + "vec2 d = (q.xy / q.w - p.xy / p.w) * uSize; d = d / max(length(d), 0.001);"
            + "vec2 o = (vec2(-d.y, d.x) * sign(aSide.x) - d * 0.06) * uWidth / uSize; p.xy += o * p.w; p.z -= 0.012 * p.w; gl_Position = p;"
            + "vSide = abs(aSide.x) > 1.5 ? -sign(aSide.x) : aSide.x; float s = aPos.x - uScan; vHot = exp(-s * s * 6.0);"
            + "vA = aSide.y * smoothstep(0.0, 0.25, s) * (1.0 - smoothstep(0.45, 1.0, length(aPos.xy) * uFade)); }";
    private static final String LINE_F = EDGE + "uniform vec3 uColor; varying float vSide, vA, vHot;"
            + "void main() { float d = abs(vSide), core = 1.0 - smoothstep(0.10, 0.30, d), glow = (1.0 - d) * (1.0 - d) * 0.45;"
            + "float a = (core + glow) * vA * edge(); vec3 c = mix(uColor, vec3(1.0), min(core * 0.35 + vHot, 1.0)); a = min(a * (1.0 + vHot), 1.0); gl_FragColor = vec4(c * a, a * 0.75); }";

    private static final String FILL_V = "uniform mat4 uMvp; attribute vec3 aPos; varying float vZ; void main() { gl_Position = uMvp * vec4(aPos, 1.0); vZ = aPos.z; }";
    private static final String FILL_F = EDGE + "uniform vec3 uColor, uBase; uniform float uIn; varying float vZ;"
            + "void main() { float a = 0.94 * uIn * edge(); gl_FragColor = vec4((uBase + uColor * 0.16 * smoothstep(0.3, 1.5, vZ)) * a, a); }";

    // Light on the road, with rings running out from the car.
    private static final String GLOW_V = "uniform mat4 uMvp; attribute vec3 aPos; varying vec2 vP; void main() { gl_Position = uMvp * vec4(aPos, 1.0); vP = aPos.xy; }";
    private static final String GLOW_F = EDGE + "uniform vec3 uColor; uniform float uT, uRing; varying vec2 vP;"
            + "float ring(float r, float p) { float d = (r - 0.25 - p) * 14.0; return exp(-d * d) * (1.0 - p) * p * 4.0; }"
            + "void main() { float r = length(vP * vec2(0.19, 0.30)); float a = max(0.0, 1.0 - r); a = a * a * 0.42;"
            + "a += uRing * (ring(r, fract(uT)) + ring(r, fract(uT + 0.5))) * 0.4; a *= edge() * (1.0 - smoothstep(0.8, 1.2, r)); gl_FragColor = vec4(uColor * a, a * 0.6); }";

    private static final String DOT_V = "uniform mat4 uMvp; uniform float uScale; attribute vec3 aPos, aLook; varying float vA; varying vec2 vRot;"
            + "void main() { gl_Position = uMvp * vec4(aPos, 1.0); gl_PointSize = clamp(aLook.x * uScale / gl_Position.w, 2.0, 90.0); vA = aLook.z; vRot = vec2(cos(aLook.y), sin(aLook.y)); }";
    private static final String DOT_HEAD = EDGE + "uniform vec3 uColor; varying float vA; varying vec2 vRot;"
            + "void main() { vec2 p = gl_PointCoord * 2.0 - 1.0; p = vec2(p.x * vRot.x - p.y * vRot.y, p.x * vRot.y + p.y * vRot.x); float r = length(p), a;";
    private static final String DOT_TAIL = "a *= vA * edge(); gl_FragColor = vec4(uColor * a, a * 0.8); }";
    private static final String SOFT_F = DOT_HEAD + "a = max(0.0, 1.0 - r); a = a * a;" + DOT_TAIL;
    private static final String FLAKE_F = DOT_HEAD + "float t = mod(atan(p.y, p.x + 0.0001), 1.0472) - 0.5236; vec2 q = r * vec2(cos(t), abs(sin(t)));"
            + "float arm = q.y, barb = abs(dot(q - vec2(0.45, 0.0), vec2(-0.866, 0.5))) + step(0.75, q.x) + step(q.x, 0.45);"
            + "a = (1.0 - smoothstep(0.05, 0.15, min(arm, barb))) * (1.0 - smoothstep(0.80, 0.95, r)) + max(0.0, 0.35 - r * 0.35);" + DOT_TAIL;
    private static final String LEAF_F = DOT_HEAD + "float w = 0.42 * (1.0 - p.x * p.x); float d = abs(p.y);"
            + "a = (1.0 - smoothstep(w - 0.10, w, d)) * (0.55 + 0.45 * smoothstep(0.02, 0.09, d)) * step(abs(p.x), 0.98);" + DOT_TAIL;

    private static final int LINE = 8, DOT = 6, MAX_LINES = 900, MAX_DOTS = 120;
    private final FloatBuffer lineBuf = buf(MAX_LINES * 6 * LINE), dotBuf = buf(MAX_DOTS * DOT), glowBuf = buf(18);
    private FloatBuffer shape, wheel, fill;
    private int shapeN, wheelN, fillN;
    private final float[] v = new float[MAX_LINES * 6 * LINE], d = new float[MAX_DOTS * DOT];
    private int vn, dn;

    private Prog line, solid, glow, soft, flake, leaf;
    private final float[] proj = new float[16], view = new float[16], vp = new float[16], model = new float[16], mvp = new float[16];
    /** Half the view's width a metre ahead of the camera: the car keeps its share of the panel's width at any height. */
    private static final float SIDE = 0.36f;
    private int w, h;
    private float top;
    private final float[] rgb = new float[3], base = new float[3];

    private static FloatBuffer buf(int n) { return ByteBuffer.allocateDirect(4 * n).order(ByteOrder.nativeOrder()).asFloatBuffer(); }

    private final DriveBody car;

    DriveScene(DriveBody car) { this.car = car; }

    void create(int w, int h) {
        this.w = w; this.h = h;
        line = program(LINE_V, LINE_F); solid = program(FILL_V, FILL_F); glow = program(GLOW_V, GLOW_F);
        soft = program(DOT_V, SOFT_F); flake = program(DOT_V, FLAKE_F); leaf = program(DOT_V, LEAF_F);
        buildCar();
        glowBuf.put(new float[]{-6, -4, 0, 6, -4, 0, 6, 4, 0, -6, -4, 0, 6, 4, 0, -6, 4, 0}).position(0);
        top = SIDE * h / w;
        Matrix.frustumM(proj, 0, -SIDE, SIDE, -top, top, 1f, 40f);
        GLES20.glViewport(0, 0, w, h);
        GLES20.glClearColor(0, 0, 0, 0);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);   // the colours are premultiplied
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
    }

    /**
     * One frame. {@code t}: seconds since the popup opened; {@code since}: since this mode began; {@code dist}: metres
     * driven; {@code color}, {@code panel}: the mode's colour and the popup's.
     */
    void draw(DriveKind k, float t, float since, float dist, int color, int panel) {
        rgb(color, rgb, 1f); rgb(panel, base, 0.45f);
        boolean fast = k.speed > 10, rough = k == DriveKind.MUD || k == DriveKind.SAND;
        float in = ease(Math.min(1, since / 1.1f));
        // the camera comes in and swings a little
        double az = Math.toRadians(-37 + 5 * Math.sin(t * 0.45) + 16 * (1 - in));
        float far = (fast ? 9.0f : 9.6f) + 1.6f * (1 - in), up = fast ? 1.75f : 2.35f;
        Matrix.setLookAtM(view, 0, (float) (far * Math.cos(az)), (float) (far * Math.sin(az)), up, -0.1f, 0, 0.62f + 0.3f * Math.max(0, car.height() - 1.47f), 0, 0, 1);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);

        GLES20.glDepthMask(true);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        boolean rings = k == DriveKind.NORMAL || k == DriveKind.SMART || k == DriveKind.CUSTOM;
        ground(t, rings ? 1 : 0);
        road(dist, k);

        float shake = fast ? 0.006f * (float) Math.sin(t * 47) : rough ? 0.035f * (float) Math.sin(t * 7.3) + 0.02f * (float) Math.sin(t * 11.9) : 0;
        Matrix.setIdentityM(model, 0);
        Matrix.translateM(model, 0, 0, 0, shake);
        if (rough) Matrix.rotateM(model, 0, 1.3f * (float) Math.sin(t * 5.1), 0, 1, 0);
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0);
        float scan = 2.8f - 5.6f * in;   // the lines draw themselves from nose to tail
        GLES20.glDepthMask(true);
        body(in * in);
        GLES20.glDepthMask(false);
        lines(shape, shapeN, mvp, 7f, scan, 0f, rgb);
        for (int i = 0; i < 4; i++) {
            float x = i < 2 ? car.front : car.rear;
            if (scan > x) continue;
            Matrix.translateM(model, 0, vp, 0, x, i % 2 == 0 ? car.half : -car.half, car.wheel);
            Matrix.rotateM(model, 0, (float) Math.toDegrees(dist / car.wheel % (2 * Math.PI)), 0, 1, 0);
            lines(wheel, wheelN, model, 5f, -9f, 0f, rgb);
        }
        around(k, t, dist, Math.min(1, since / 0.7f));
        lamps(in, fast);
    }

    /** What belongs to the mode. */
    private void around(DriveKind k, float t, float dist, float a) {
        vn = 0; dn = 0;
        Prog look = soft;
        float[] c = rgb;
        switch (k) {
            case ECO:
                air(t, 0.55f, 5, a);
                for (int i = 0; i < 26; i++) {
                    float s = 0.7f + 0.6f * r(i, 1), x = wrap(r(i, 2) * 9 - t * 1.7f * s, 9) - 5f;
                    dot(x, r(i, 3) * 5.6f - 2.8f + 0.3f * (float) Math.sin(t * 1.3f + i), 0.35f + r(i, 4) * 1.9f + 0.22f * (float) Math.sin(t * 1.9f * s + i * 2),
                            0.24f + 0.16f * r(i, 5), t * (0.8f + r(i, 6)) + i, a * ends(x, -5, 4));
                }
                look = leaf;
                break;
            case SNOW:
                for (int i = 0; i < 90; i++) {
                    float s = 0.6f + 0.8f * r(i, 1), x = wrap(r(i, 2) * 9 - t * 0.9f * s, 9) - 5f, z = wrap(r(i, 3) * 3f - t * 0.55f * s, 3f);
                    dot(x + 0.15f * (float) Math.sin(t + i), r(i, 4) * 6.4f - 3.2f, z, 0.07f + 0.20f * r(i, 5) * r(i, 5), t * (r(i, 6) - 0.5f) * 1.6f + i,
                            a * ends(x, -5, 4) * ends(z, 0, 3f));
                }
                for (int side = -1; side <= 1; side += 2) for (int e = 0; e < 2; e++) {   // tyre tracks
                    float y = side * (0.72f + 0.2f * e);
                    seg(-1.6f, y, 0.01f, -4.6f, y, 0.01f, 0.7f * a, 0);
                }
                look = flake;
                c = new float[]{0.92f, 0.97f, 1f};
                break;
            case SPORT: case SPORT_PLUS: case N: case GT:
                int n = k == DriveKind.SPORT ? 34 : 54;
                for (int i = 0; i < n; i++) {
                    float s = 0.8f + 0.5f * r(i, 1), len = 0.9f + 1.8f * r(i, 2), x = wrap(r(i, 3) * 12 - t * k.speed * 0.75f * s, 12) - 7f;
                    float y = (1.15f + 2.1f * r(i, 4)) * (i % 2 == 0 ? 1 : -1), z = 0.06f + 1.7f * r(i, 5) * r(i, 5);
                    float q = a * 0.9f * ends(x, -7, 5);
                    seg(x, y, z, x - len, y, z, q, 0);
                }
                for (int i = -1; i <= 1; i += 2) for (int e = 0; e < 3; e++) seg(car.end() - 0.19f, i * (0.45f + 0.13f * e), car.tail, -5.4f - 0.4f * (float) Math.sin(t * 9 + e), i * (0.45f + 0.13f * e), car.tail, a, 0);
                if (k != DriveKind.SPORT) for (int i = 0; i < 40; i++) {   // sparks from the rear wheels
                    float p = wrap(r(i, 6) + t * (1.1f + r(i, 7)), 1), y = (i % 2 == 0 ? 0.95f : -0.95f) * (1 + 0.5f * p * r(i, 8));
                    dot(car.rear - 0.13f - p * (2.2f + 2 * r(i, 9)), y, 0.06f + 1.5f * r(i, 10) * p * (1 - p) * 2, 0.07f, 0, a * (1 - p));
                }
                // N: blue car, red streaks
                if (k == DriveKind.N) c = new float[]{1f, 0.22f, 0.25f};
                break;
            case MUD:
                for (int i = 0; i < 90; i++) {
                    float p = wrap(r(i, 1) + t * (0.9f + 0.5f * r(i, 2)), 1), up = 1.4f + 2.4f * r(i, 3);
                    float x = (i % 3 == 0 ? car.front : car.rear) - 0.2f - p * (0.9f + 1.7f * r(i, 4)), y = (i % 2 == 0 ? 1 : -1) * (0.95f + 0.6f * p * r(i, 5));
                    float z = 0.08f + up * p - 2.9f * p * p;
                    if (z > 0) dot(x, y, z, 0.12f + 0.26f * r(i, 6), 0, a * (1 - p * p));
                }
                break;
            case SAND:
                for (int i = 0; i < 110; i++) {
                    float s = 0.7f + 0.7f * r(i, 1), x = wrap(r(i, 2) * 10 - t * 3.6f * s, 10) - 5.5f, z = 0.05f + 1.1f * r(i, 3) * r(i, 3);
                    dot(x, r(i, 4) * 6 - 3, z + 0.08f * (float) Math.sin(t * 2 + i), i % 4 == 0 ? 1.5f : 0.12f, 0, a * ends(x, -5.5f, 4.5f) * (i % 4 == 0 ? 0.30f : 1f));
                }
                for (int i = 0; i < 12; i++) {
                    float x = wrap(r(i, 7) * 10 - t * 4.5f, 10) - 5.5f, y = (1.1f + 1.8f * r(i, 8)) * (i % 2 == 0 ? 1 : -1);
                    seg(x, y, 0.05f, x - 1.1f, y, 0.05f, a * 0.45f * ends(x, -5.5f, 4.5f), 0);
                }
                break;
            default:
                air(t, k == DriveKind.NORMAL ? 0.8f : 0.6f, k == DriveKind.NORMAL ? 5 : 3, a);
                if (k != DriveKind.NORMAL) for (int i = 0; i < 30; i++) {   // Smart, Custom: lights circling the car
                    double g = t * 1.5 + i * (i % 2 == 0 ? 0.09 : 0.09) + (i % 2) * Math.PI;
                    dot(2.9f * (float) Math.cos(g), 1.75f * (float) Math.sin(g), 0.25f + 0.18f * (float) Math.sin(2 * g), 0.16f, 0, a * i / 30f);
                }
        }
        if (vn > 0) { put(lineBuf, v, vn); lines(lineBuf, vn / LINE, vp, k.speed > 10 ? 6f : 7f, -99f, 0f, c); }
        if (dn > 0) { put(dotBuf, d, dn); dots(look, dn / DOT, c); }
    }

    /** Air flowing over the car, with a light running along each line. */
    private void air(float t, float speed, int lanes, float a) {
        for (int l = 0; l < lanes; l++) {
            float y = lanes == 1 ? 0 : -0.62f + 1.24f * l / (lanes - 1), px = 0, pz = 0;
            for (int i = 0; i <= 40; i++) {
                float x = 3.4f - 8f * i / 40, z = roof(x) + 0.13f + 0.03f * (float) Math.sin(3 * x + 4 * t);
                if (i > 0) {
                    float p = wrap(i / 40f - t * speed - r(l, 11), 1);   // 1 at the light's head, falling behind it
                    seg(px, y, pz, x, y, z, a * (0.10f + 0.9f * p * p * p) * ends(x, -4.8f, 3.5f), 0);
                }
                px = x; pz = z;
            }
        }
    }

    private float roof(float x) {
        if (x >= car.nose()) return car.top[0][1] + 0.1f * Math.max(0, 1 - (x - car.nose()));
        float last = car.top[car.top.length - 2][0];
        return x < last ? car.at(last, 1) + 0.06f * (last - x) : car.at(x, 1);
    }

    // ---- the car ----

    private void buildCar() {
        float[] f = new float[14000];
        int n = 0;
        vn = 0;
        int parts = 5, last = (car.top.length - 1) * parts;
        for (int i = 0; i <= last; i++) {
            float[] p = top(i, parts), q = top(Math.min(i + 1, last), parts);
            if (i % parts == 0 && car.top[i / parts][4] > 0) across(p, car.top[i / parts][4]);
            if (i == last) break;
            for (int j = 0; j < 6; j++) {
                float a = -1 + j / 3f, b = a + 1 / 3f;
                n = quad(f, n, bow(p, a), a * p[2], p[1], bow(p, b), b * p[2], p[1], bow(q, b), b * q[2], q[1], bow(q, a), a * q[2], q[1]);
            }
            for (int s = -1; s <= 1; s += 2) {   // the side: glass down to the belt, the door to the sill
                float bp = belt(p[0], p[1]), bq = belt(q[0], q[1]), hp = half(p[0]), hq = half(q[0]);
                n = quad(f, n, p[0], s * p[2], p[1], q[0], s * q[2], q[1], q[0], s * hq, bq, p[0], s * hp, bp);
                n = quad(f, n, p[0], s * hp, bp, q[0], s * hq, bq, q[0], s * hq, car.sill, p[0], s * hp, car.sill);
                seg(p[0], s * p[2], p[1], q[0], s * q[2], q[1], 1, 0);
                if (p[0] <= car.glassFrom && q[0] >= car.glassTo - 0.01f) seg(p[0], s * hp, bp, q[0], s * hq, bq, 0.7f, 0);   // under the glass
            }
        }
        for (int e = 0; e < 2; e++) {   // nose and tail, down to the sill
            float[] p = car.top[e == 0 ? 0 : car.top.length - 1], q = {p[0] - (e == 0 ? 0.04f : -0.06f), car.sill, half(p[0]), p[3]};
            for (int j = 0; j < 6; j++) {
                float a = -1 + j / 3f, b = a + 1 / 3f;
                n = quad(f, n, bow(p, a), a * p[2], p[1], bow(p, b), b * p[2], p[1], bow(q, b), b * q[2], q[1], bow(q, a), a * q[2], q[1]);
            }
            across(q, 0.9f);
            for (int s = -1; s <= 1; s += 2) seg(p[0], s * p[2], p[1], q[0], s * q[2], q[1], 0.6f, 0);
            float[] lamp = {p[0] + (e == 0 ? 0.01f : -0.02f), e == 0 ? car.lamp : car.tail, p[2] + 0.01f, p[3]};
            for (int j = 0; j < 12; j++) {   // slim lamps at the front, one bar across the tail
                float a = -1 + j / 6f, b = a + 1 / 6f;
                if (e == 0 && Math.abs(a + b) < 0.9f) continue;
                seg(bow(lamp, a), a * lamp[2], lamp[1], bow(lamp, b), b * lamp[2], lamp[1], 1.4f, 0);
            }
        }
        for (int s = -1; s <= 1; s += 2) {
            float y = s * car.half, arch = car.wheel + 0.09f;
            // sill and wheel arches
            float[] xs = {car.nose(), car.front + arch, car.front - arch, car.rear + arch, car.rear - arch, car.end()};
            for (int i = 0; i < 6; i += 2) seg(xs[i], s * half(xs[i]), car.sill, xs[i + 1], s * half(xs[i + 1]), car.sill, 0.9f, 0);
            float rise = 2 * car.wheel + 0.06f - car.sill;
            for (float x : new float[]{car.front, car.rear}) for (int i = 0; i < 10; i++) {
                double g = Math.PI * i / 10, g2 = Math.PI * (i + 1) / 10;
                seg(x + arch * (float) Math.cos(g), y, car.sill + rise * (float) Math.sin(g), x + arch * (float) Math.cos(g2), y, car.sill + rise * (float) Math.sin(g2), 0.9f, 0);
            }
            for (float x : car.pillars) seg(x, s * (car.at(x, 2) + 0.005f), car.at(x, 1), x - 0.07f, y, belt(x - 0.07f, 9), 0.5f, 0);
            for (float x : car.doors) if (Math.abs(x - car.front) > arch && Math.abs(x - car.rear) > arch) seg(x, y, belt(x, car.at(x, 1)), x, y, car.sill, 0.3f, 0);
                else seg(x, y, belt(x, car.at(x, 1)), x, y, car.sill + rise * (float) Math.sqrt(Math.max(0, 1 - sq((x - (Math.abs(x - car.front) > arch ? car.rear : car.front)) / arch))), 0.3f, 0);
            float mid = (car.front + car.rear) / 2;
            if (car != DriveBody.TRUCK) seg(mid + 0.75f, y, car.sill + 0.20f, mid - 0.85f, y, car.sill + 0.26f, 0.35f, 0);   // crease
            else for (float x = -0.38f; x > -2; x -= 0.94f) seg(x, s * 0.90f, 0.93f, x, s * 0.90f, 0.62f, 0.5f, 0);          // the bed's drop sides
            if (car == DriveBody.TRUCK) seg(0.56f, s * 0.90f, 0.62f, -2.26f, s * 0.90f, 0.62f, 0.7f, 0);
            if (car == DriveBody.PICKUP) seg(-1.14f, s * 0.70f, 1.16f, -2.12f, s * 0.70f, 1.11f, 0.6f, 0);                     // the bed inside its rails
        }
        if (car == DriveBody.PICKUP) for (float x = -1.14f; x > -2.2f; x -= 0.98f) seg(x, -0.70f, car.at(x, 1) + 0.01f, x, 0.70f, car.at(x, 1) + 0.01f, 0.6f, 0);
        if (car == DriveBody.TRUCK) for (float x = 0.09f; x > -2.1f; x -= 0.47f) seg(x, -0.90f, 0.935f, x, 0.90f, 0.935f, 0.3f, 0);
        shapeN = vn / LINE; shape = buf(vn); put(shape, v, vn);
        fillN = n / 3; fill = buf(n); put(fill, f, n);

        vn = 0;
        float rim = car.wheel, hub = 0.69f * rim;
        for (int i = 0; i < 20; i++) {
            double g = 2 * Math.PI * i / 20, g2 = 2 * Math.PI * (i + 1) / 20;
            for (float r : new float[]{rim, hub}) seg(r * (float) Math.cos(g), 0, r * (float) Math.sin(g), r * (float) Math.cos(g2), 0, r * (float) Math.sin(g2), r == rim ? 1f : 0.6f, 0);
        }
        for (int i = 0; i < 5; i++) { double g = 2 * Math.PI * i / 5; seg(0.05f * (float) Math.cos(g), 0, 0.05f * (float) Math.sin(g), hub * (float) Math.cos(g), 0, hub * (float) Math.sin(g), 0.9f, 0); }
        wheelN = vn / LINE; wheel = buf(vn); put(wheel, v, vn);
    }

    /** Point {@code i} of the top line with {@code parts} between its corners, rounded (Catmull-Rom). */
    private float[] top(int i, int parts) {
        float[][] top = car.top;
        int k = Math.min(i / parts, top.length - 2);
        float t = (float) i / parts - k;
        float[] a = top[Math.max(0, k - 1)], b = top[k], c = top[k + 1], d = top[Math.min(top.length - 1, k + 2)], o = new float[4];
        if (b.length > 5 || c.length > 5) { for (int j = 0; j < 4; j++) o[j] = b[j] + (c[j] - b[j]) * t; return o; }   // a hard corner
        for (int j = 0; j < 4; j++) o[j] = 0.5f * (2 * b[j] + (c[j] - a[j]) * t + (2 * a[j] - 5 * b[j] + 4 * c[j] - d[j]) * t * t + (3 * b[j] - a[j] - 3 * c[j] + d[j]) * t * t * t);
        return o;
    }

    /** x at {@code y} (-1 to 1 of the width) of a cross line. */
    private static float bow(float[] p, float y) { return p[0] + p[3] * (1 - y * y * y * y); }

    private void across(float[] p, float a) {
        for (int j = 0; j < 12; j++) { float y = -1 + j / 6f, y2 = y + 1 / 6f; seg(bow(p, y), y * p[2], p[1], bow(p, y2), y2 * p[2], p[1], a, 0); }
    }

    private float half(float x) { float e = Math.max(0, Math.abs(x) - 1.70f) / 0.5f; return car.half - (car == DriveBody.TRUCK ? 0 : 0.10f) * e * e; }
    private float belt(float x, float top) { return Math.min(top, x > car.glassFrom ? top : car.belt + 0.02f * (car.glassFrom - x)); }
    private static float sq(float x) { return x * x; }

    private static int quad(float[] f, int n, float... p) {
        for (int i : new int[]{0, 1, 2, 0, 2, 3}) { f[n++] = p[3 * i]; f[n++] = p[3 * i + 1]; f[n++] = p[3 * i + 2]; }
        return n;
    }

    private void body(float in) {
        GLES20.glUseProgram(solid.id);
        common(solid, mvp, rgb);
        GLES20.glUniform3fv(at(solid, "uBase"), 1, base, 0);
        GLES20.glUniform1f(at(solid, "uIn"), in);
        attr(solid, "aPos", fill, 0, 3, 3);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, fillN);
    }

    private void lamps(float in, boolean fast) {
        dn = 0;
        for (int s = -1; s <= 1; s += 2) { dot(car.nose() + 0.14f, s * 0.68f, car.lamp, fast ? 1.0f : 0.8f, 0, 0.75f * in); dot(car.nose() + 0.16f, s * 0.68f, car.lamp, 0.28f, 0, in); }
        put(dotBuf, d, dn);
        dots(soft, dn / DOT, new float[]{0.85f + 0.15f * rgb[0], 0.85f + 0.15f * rgb[1], 0.85f + 0.15f * rgb[2]});
    }

    // ---- the road ----

    private void ground(float t, float ring) {
        GLES20.glUseProgram(glow.id);
        common(glow, vp, rgb);
        GLES20.glUniform1f(at(glow, "uT"), t * 0.45f % 1f);
        GLES20.glUniform1f(at(glow, "uRing"), ring);
        attr(glow, "aPos", glowBuf, 0, 3, 3);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);
    }

    private void road(float dist, DriveKind k) {
        vn = 0;
        float off = dist % 1f;
        for (int i = -6; i <= 6; i++) seg(i - off + 0.5f, -4, 0, i - off + 0.5f, 4, 0, 0.42f, 6);
        for (int i = -4; i <= 4; i++) seg(-6, i, 0, 6, i, 0, 0.42f, 12);
        put(lineBuf, v, vn);
        lines(lineBuf, vn / LINE, vp, 4f, -99f, 1 / 6f, rgb);
    }

    // ---- drawing ----

    /** A line, in {@code parts} pieces so its fade with the distance follows it (0: one). */
    private void seg(float x, float y, float z, float x2, float y2, float z2, float a, int parts) {
        int n = Math.max(1, parts);
        for (int i = 0; i < n; i++) {
            if (vn + 6 * LINE > v.length) return;
            float f = (float) i / n, g = (float) (i + 1) / n;
            float ax = x + (x2 - x) * f, ay = y + (y2 - y) * f, az = z + (z2 - z) * f, bx = x + (x2 - x) * g, by = y + (y2 - y) * g, bz = z + (z2 - z) * g;
            end(ax, ay, az, bx, by, bz, 1, a); end(ax, ay, az, bx, by, bz, -1, a); end(bx, by, bz, ax, ay, az, 2, a);
            end(ax, ay, az, bx, by, bz, 1, a); end(bx, by, bz, ax, ay, az, 2, a); end(bx, by, bz, ax, ay, az, -2, a);
        }
    }

    private void end(float x, float y, float z, float ox, float oy, float oz, float side, float a) {
        v[vn++] = x; v[vn++] = y; v[vn++] = z; v[vn++] = ox; v[vn++] = oy; v[vn++] = oz; v[vn++] = side; v[vn++] = a;
    }

    private void dot(float x, float y, float z, float size, float rot, float a) {
        if (dn + DOT > d.length || a <= 0) return;
        d[dn++] = x; d[dn++] = y; d[dn++] = z; d[dn++] = size; d[dn++] = rot; d[dn++] = a;
    }

    private void lines(FloatBuffer b, int n, float[] m, float width, float scan, float fade, float[] c) {
        GLES20.glUseProgram(line.id);
        common(line, m, c);
        GLES20.glUniform1f(at(line, "uWidth"), width * 2 * w / 620f);
        GLES20.glUniform1f(at(line, "uScan"), scan);
        GLES20.glUniform1f(at(line, "uFade"), fade);
        attr(line, "aPos", b, 0, 3, LINE); attr(line, "aOther", b, 3, 3, LINE); attr(line, "aSide", b, 6, 2, LINE);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, n);
    }

    private void dots(Prog p, int n, float[] c) {
        GLES20.glUseProgram(p.id);
        common(p, vp, c);
        GLES20.glUniform1f(at(p, "uScale"), h / (2 * top));
        attr(p, "aPos", dotBuf, 0, 3, DOT); attr(p, "aLook", dotBuf, 3, 3, DOT);
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, n);
    }

    private void common(Prog p, float[] m, float[] c) {
        GLES20.glUniformMatrix4fv(at(p, "uMvp"), 1, false, m, 0);
        GLES20.glUniform2f(at(p, "uSize"), w, h);   // the vertex shader's
        GLES20.glUniform2f(at(p, "uView"), w, h);   // the fragment shader's: one name with two precisions doesn't link
        GLES20.glUniform3fv(at(p, "uColor"), 1, c, 0);
    }

    /** A program and its variables' places, asked for once: asking the driver on every frame is slow. */
    private static final class Prog {
        final int id;
        final java.util.HashMap<String, Integer> uniforms = new java.util.HashMap<String, Integer>(), attrs = new java.util.HashMap<String, Integer>();
        Prog(int id) { this.id = id; }
    }

    private static int at(Prog p, String name) {
        Integer i = p.uniforms.get(name);
        if (i == null) p.uniforms.put(name, i = GLES20.glGetUniformLocation(p.id, name));
        return i;
    }

    private static void attr(Prog p, String name, FloatBuffer b, int off, int n, int stride) {
        Integer a = p.attrs.get(name);
        if (a == null) p.attrs.put(name, a = GLES20.glGetAttribLocation(p.id, name));
        if (a < 0) return;
        b.position(off);
        GLES20.glEnableVertexAttribArray(a);
        GLES20.glVertexAttribPointer(a, n, GLES20.GL_FLOAT, false, 4 * stride, b);
    }

    private static void put(FloatBuffer b, float[] f, int n) { b.clear(); b.put(f, 0, n); b.position(0); }

    private static Prog program(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        int[] ok = new int[1];
        for (int i = 0; i < 2; i++) {
            int s = GLES20.glCreateShader(i == 0 ? GLES20.GL_VERTEX_SHADER : GLES20.GL_FRAGMENT_SHADER);
            GLES20.glShaderSource(s, i == 0 ? vs : fs);
            GLES20.glCompileShader(s);
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("shader: " + GLES20.glGetShaderInfoLog(s));
            GLES20.glAttachShader(p, s);
        }
        GLES20.glLinkProgram(p);
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("program: " + GLES20.glGetProgramInfoLog(p));
        return new Prog(p);
    }

    // ---- numbers ----

    /** A fixed "random" number from 0 to 1. */
    private static float r(int i, int k) { double s = Math.sin(i * 12.9898 + k * 78.233) * 43758.5453; return (float) (s - Math.floor(s)); }
    private static float wrap(float x, float n) { float r = x % n; return r < 0 ? r + n : r; }
    /** Fades out near both ends of a range. */
    private static float ends(float x, float lo, float hi) { float m = (hi - lo) * 0.18f; return Math.max(0, Math.min(1, Math.min(x - lo, hi - x) / m)); }
    static float ease(float t) { float u = 1 - t; return 1 - u * u * u; }
    private static void rgb(int c, float[] o, float f) { o[0] = Color.red(c) / 255f * f; o[1] = Color.green(c) / 255f * f; o[2] = Color.blue(c) / 255f * f; }
}
