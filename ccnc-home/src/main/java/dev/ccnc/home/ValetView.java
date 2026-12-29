package dev.ccnc.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

/**
 * ccNC Home's Valet Mode face: a banner and four tiles (Navigation, Media, Radio, Climate) over the Home background.
 * Everything else on Home (phone, messages, profiles, Setup, the cards and the edit mode) is covered and takes no
 * touches while it is up. It has no exit of its own: valet mode ends only through the stock PIN or Bluelink
 * (see {@link Valet}), and the face goes when the stock state says off.
 *
 * Today the stock lock view (layer 19) is drawn over Home while valet is on, so on the car this face is what Home
 * shows behind it. It becomes the visible valet screen only if the stock lock window is ever made smaller than
 * the screen. The `valet` LivePatch step (ccnc-valet) only restyles the stock lock and keeps its full-screen window.
 */
final class ValetView extends FrameLayout {
    /** Each tile: label, icon, and the apps to try in order (ccNC's first, then stock). */
    private static final Object[][] TILES = {
            {"Navigation", Icons.Kind.NAVIGATION, new String[]{"dev.ccnc.navi/.MainActivity", "com.mnsoft.navi/.NaviApp"}},
            {"Media", Icons.Kind.MEDIA, new String[]{"dev.ccnc.media/.MainActivity", "com.hkmc.av.app.mediagate/.MediaGateActivity"}},
            {"Radio", Icons.Kind.RADIO, new String[]{"dev.ccnc.radio/.MainActivity", "com.hkmc.av.app.radiona/.RadioMainActivity"}},
            {"Climate", Icons.Kind.CLIMATE, new String[]{"dev.ccnc.climate/.MainActivity",
                    "com.hkmc.telematics.service.apps.climate/.activities.UIClimate"}},
    };

    private final float dp;
    private final Typeface bold, regular;
    private final Face face;
    private Valet.Mode mode = Valet.Mode.PIN;

    ValetView(Context c, Typeface bold, Typeface regular) {
        super(c);
        this.bold = bold;
        this.regular = regular;
        dp = c.getResources().getDisplayMetrics().density;
        addView(new ChromeViews.Background(c), new LayoutParams(-1, -1));
        face = new Face(c);
        addView(face, new LayoutParams(-1, -1));
        setClickable(true);   // nothing under it gets a touch
    }

    void setMode(Valet.Mode m) {
        mode = m;
        face.invalidate();
    }

    /** What ends this valet session, as the stock unit does it. */
    private String endsWith() {
        switch (mode) {
            case REMOTE: return "Ends from Bluelink";
            case DIGITAL_KEY: return "Ends with the Digital Key";
            default: return "Ends with the Valet PIN";
        }
    }

    private float px(float d) { return d * dp; }

    private void open(int tile) {
        String label = (String) TILES[tile][0];
        for (String flat : (String[]) TILES[tile][2]) {
            ComponentName cn = ComponentName.unflattenFromString(flat);
            Intent i = new Intent(Intent.ACTION_MAIN).setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (getContext().getPackageManager().resolveActivity(i, 0) == null) continue;
            try {
                getContext().startActivity(i);
                return;
            } catch (RuntimeException ignored) { }
        }
        dev.ccnc.common.Notice.warn(getContext(), dev.ccnc.common.Lang.f("{} is not available", label));
    }

    private final class Face extends View {
        private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG), sub = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG), card = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG), badge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF[] tiles = new RectF[TILES.length];
        private int pressed = -1;

        Face(Context c) {
            super(c);
            title.setTypeface(bold);
            title.setTextSize(px(46));
            sub.setTypeface(regular);
            sub.setTextSize(px(26));
            label.setTypeface(bold);
            label.setTextSize(px(30));
            label.setTextAlign(Paint.Align.CENTER);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Math.max(1f, px(1.5f)));
            for (int i = 0; i < tiles.length; i++) tiles[i] = new RectF();
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            // Below the banner (it ends at 154 dp), with a 40 dp margin at the bottom, centred in what is left.
            float gap = px(40), band = px(190);
            float size = Math.min(px(300), Math.min((w - px(96) - gap * (TILES.length - 1)) / TILES.length, h - band - gap));
            float total = size * TILES.length + gap * (TILES.length - 1);
            float x = (w - total) / 2f, top = band + Math.max(0f, (h - band - gap - size) / 2f);
            for (int i = 0; i < tiles.length; i++) {
                tiles[i].set(x, top, x + size, top + size);
                x += size + px(40);
            }
        }

        @Override protected void onDraw(Canvas c) {
            Theme t = Theme.current;
            int accent = t.accent();
            float left = tiles[0].left;

            // Banner: shield badge, "Valet Mode", how it ends.
            float bx = left, by = px(70), bs = px(84);
            badge.setColor(accent);
            c.drawPath(shield(bx, by, bs), badge);
            badge.setColor(0xFFFFFFFF);
            badge.setStyle(Paint.Style.STROKE);
            badge.setStrokeWidth(px(5));
            badge.setStrokeCap(Paint.Cap.ROUND);
            badge.setStrokeJoin(Paint.Join.ROUND);
            Path tick = new Path();
            tick.moveTo(bx + bs * 0.32f, by + bs * 0.52f);
            tick.lineTo(bx + bs * 0.46f, by + bs * 0.66f);
            tick.lineTo(bx + bs * 0.70f, by + bs * 0.40f);
            c.drawPath(tick, badge);
            badge.setStyle(Paint.Style.FILL);

            float tx = bx + bs + px(28);
            title.setColor(t.title);
            c.drawText(dev.ccnc.common.Lang.part("Valet Mode"), tx, by + px(40), title);
            sub.setColor(t.subtitle);
            c.drawText(dev.ccnc.common.Lang.part(endsWith()), tx, by + px(80), sub);

            // Tiles.
            float r = px(28);
            for (int i = 0; i < tiles.length; i++) {
                RectF b = tiles[i];
                card.setShader(new LinearGradient(0, b.top, 0, b.bottom, t.cardTop, t.cardBottom, Shader.TileMode.CLAMP));
                c.drawRoundRect(b, r, r, card);
                if (i == pressed) { card.setShader(null); card.setColor(t.press); c.drawRoundRect(b, r, r, card); }
                edge.setColor(t.border);
                c.drawRoundRect(b, r, r, edge);
                Icons.Kind k = (Icons.Kind) TILES[i][1];
                Icons.draw(c, k, b.centerX(), b.top + b.height() * 0.42f, b.width() * 0.38f, Icons.color(k));
                label.setColor(t.title);
                String name = dev.ccnc.common.Lang.part((String) TILES[i][0]);
                float w = label.measureText(name), size = label.getTextSize();
                if (w > b.width() * 0.88f) label.setTextSize(size * b.width() * 0.88f / w);
                c.drawText(name, b.centerX(), b.bottom - b.height() * 0.14f, label);
                label.setTextSize(size);
            }
        }

        /** A rounded shield in a size x size box. */
        private Path shield(float x, float y, float s) {
            Path p = new Path();
            p.moveTo(x + s * 0.5f, y);
            p.cubicTo(x + s * 0.68f, y + s * 0.1f, x + s * 0.86f, y + s * 0.12f, x + s * 0.94f, y + s * 0.12f);
            p.cubicTo(x + s * 0.96f, y + s * 0.6f, x + s * 0.8f, y + s * 0.86f, x + s * 0.5f, y + s);
            p.cubicTo(x + s * 0.2f, y + s * 0.86f, x + s * 0.04f, y + s * 0.6f, x + s * 0.06f, y + s * 0.12f);
            p.cubicTo(x + s * 0.14f, y + s * 0.12f, x + s * 0.32f, y + s * 0.1f, x + s * 0.5f, y);
            p.close();
            return p;
        }

        private int hit(float x, float y) {
            for (int i = 0; i < tiles.length; i++) if (tiles[i].contains(x, y)) return i;
            return -1;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressed = hit(e.getX(), e.getY());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (pressed >= 0 && hit(e.getX(), e.getY()) != pressed) { pressed = -1; invalidate(); }
                    return true;
                case MotionEvent.ACTION_UP:
                    int p = pressed;
                    pressed = -1;
                    invalidate();
                    if (p >= 0 && hit(e.getX(), e.getY()) == p) open(p);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    pressed = -1;
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }
    }
}
