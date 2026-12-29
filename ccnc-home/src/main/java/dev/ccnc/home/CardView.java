package dev.ccnc.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

/** One ccNC home card: frosted panel, line icon, title and optional subtitle. */
final class CardView extends View {

    interface Listener {
        void onOpen(AppRepo.Entry e);
        void onGear(AppRepo.Entry e);
        void onEdit(AppRepo.Entry e, CardView v);
        /** A tap on a two-column card (WideCards), at that point of it. */
        void onWide(AppRepo.Entry e, CardView v, float x, float y);
    }

    final AppRepo.Entry entry;
    private final Listener listener;
    private final float dp;
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint press = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF artDst = new RectF();
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    /** Day theme: the ccNC icons are pale line art for dark screens; darken them to ~40%. */
    private static final android.graphics.ColorFilter LIGHT_FILTER =
            new android.graphics.ColorMatrixColorFilter(new float[]{
                    0.4f, 0, 0, 0, 0,
                    0, 0.4f, 0, 0, 0,
                    0, 0, 0.4f, 0, 0,
                    0, 0, 0, 1, 0});
    private final Path bandPath = new Path();
    private float downX, downY;
    private Theme drawnTheme;
    private boolean gearDown;
    private boolean editMode;
    private boolean lifted; // dragged card: full opacity, no dimming

    CardView(Context ctx, AppRepo.Entry entry, Typeface bold, Typeface regular, Listener listener) {
        super(ctx);
        this.entry = entry;
        this.listener = listener;
        this.dp = ctx.getResources().getDisplayMetrics().density;
        band.setColor(0x16FFFFFF);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Math.max(1f, dp * 0.75f));
        border.setColor(0x24FFFFFF);
        press.setColor(0x26FFFFFF);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2f * dp);
        ring.setColor(0xFFE39A5B);
        title.setColor(0xFFFFFFFF);
        title.setTypeface(bold);
        sub.setColor(0xFFB4BEC6);
        sub.setTypeface(regular);
        setClickable(true);
        setLongClickable(true);
        setContentDescription(entry.label);
        setOnLongClickListener(new OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                CardView.this.listener.onEdit(CardView.this.entry, CardView.this);
                return true;
            }
        });
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (CardView.this.entry.stackBack != null) {
                    // A stack is two half-height cards: the touch lands on the top or the bottom one.
                    CardView.this.listener.onOpen(downY > getHeight() / 2f ? CardView.this.entry.stackBack : CardView.this.entry);
                } else if (WideCards.is(CardView.this.entry.widget)) CardView.this.listener.onWide(CardView.this.entry, CardView.this, downX, downY);
                else if (gearDown && inGear(downX, downY)) CardView.this.listener.onGear(CardView.this.entry);
                else CardView.this.listener.onOpen(CardView.this.entry);
            }
        });
    }

    private float peekPx() { return 0f; }

    // ---- card style (Setup > Theme / Screen Layout > Card Style, dev.ccnc.common.CardStyle) ----

    /** Kia style: the art's share of the card's height; the name panel is below it. */
    static final float KIA_ART = 0.62f;
    private static final Path cutPath = new Path();

    /** Kia style: how much of the two corners is cut off a card {@code w} wide. */
    static float cut(float w, float dp) { return Math.min(w * 0.12f, 30f * dp); }

    /** Kia style: the name panel's colours (top, bottom): the theme's, deeper; a theme pack's own as they are. */
    static LinearGradient panel(Theme t, float top, float bottom) {
        boolean own = dev.ccnc.common.Palette.OWN_CARD || !dev.ccnc.common.CardStyle.kia();
        return new LinearGradient(0, top, 0, bottom, own ? t.cardTop : dev.ccnc.common.CardStyle.panel(t.cardTop, t.light),
                own ? t.cardBottom : dev.ccnc.common.CardStyle.panel(t.cardBottom, t.light), Shader.TileMode.CLAMP);
    }

    /** The card's outline in the style in use: rounded by {@code r}, or Kia's cut corners. */
    static void box(Canvas c, RectF b, float r, float dp, Paint p) {
        if (dev.ccnc.common.CardStyle.kia()) {
            dev.ccnc.common.CardStyle.shape(cutPath, b, cut(b.width(), dp));
            c.drawPath(cutPath, p);
        } else c.drawRoundRect(b, r, r, p);
    }

    /** The same outline as a path, to clip a picture to. */
    static void box(Path p, RectF b, float r, float dp) {
        if (dev.ccnc.common.CardStyle.kia()) dev.ccnc.common.CardStyle.shape(p, b, cut(b.width(), dp));
        else { p.reset(); p.addRoundRect(b, r, r, Path.Direction.CW); }
    }

    /** Kia's art for an app: its own where the video of Kia's screens shows one, else the same one of the six every time. */
    static int artFor(AppRepo.Entry e) {
        int hint;
        switch (e.kind) {
            case PROJECTION: hint = 0; break;
            case VOICE_MEMO: case MEDIA: hint = 1; break;
            case WEATHER: case PROFILE: hint = 2; break;
            case PHONE: case CLIMATE: hint = 3; break;
            case NAVIGATION: case EV: hint = 4; break;
            case SETTINGS: hint = 5; break;
            default: hint = -1;
        }
        return dev.ccnc.common.CardStyle.pick(hint, e.key());
    }

    /** Kia's pastel art over a card's top (or a half card's left) part; nothing when the theme fills its cards itself. */
    static void drawArt(Canvas c, AppRepo.Entry e, float x, float y, float w, float h, float cut, boolean light, Paint p) {
        if (!dev.ccnc.common.CardStyle.pastel()) return;
        android.graphics.Bitmap a = dev.ccnc.common.CardStyle.art(artFor(e), Math.round(w), Math.round(h), cut, light);
        if (a != null) c.drawBitmap(a, x, y, p);
    }

    /** Kia's line icon for the card in {@code color}; false when there's none (the caller draws the normal icon). */
    static boolean drawLineIcon(Canvas c, Context ctx, String name, RectF dst, int color, Paint p) {
        android.graphics.Bitmap b = dev.ccnc.common.CardStyle.icon(ctx, name);
        if (b == null) return false;
        p.setColorFilter(new android.graphics.PorterDuffColorFilter(color | 0xFF000000, android.graphics.PorterDuff.Mode.SRC_IN));
        c.drawBitmap(b, null, dst, p);
        p.setColorFilter(null);
        return true;
    }

    private boolean hasGear() {
        return entry.kind == Icons.Kind.PROJECTION && !Curated.PROJECTION_SETTINGS.equals(entry.key());
    }

    private float gearR() { return Math.min(getWidth() * 0.085f, 19f * dp); }

    private boolean inGear(float x, float y) {
        if (!hasGear()) return false;
        float cx = getWidth() / 2f, cy = peekPx() + (getHeight() - peekPx()) * 0.92f, r = gearR() * 1.8f;
        return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r;
    }

    /** Edit-mode "hide" badge, top-left corner. */
    float badgeCx() { return 26f * dp; }
    float badgeCy() { return 26f * dp; }
    float badgeR() { return 15f * dp; }

    boolean inBadge(float x, float y) {
        if (!editMode || entry.hiddenApp) return false;
        float dx = x - badgeCx(), dy = y - badgeCy();
        return dx * dx + dy * dy <= badgeR() * badgeR() * 2.25f;
    }

    /** Edit-mode "ungroup" badge on a stack, top-right corner. */
    float ungroupCx() { return getWidth() - 26f * dp; }

    boolean inUngroup(float x, float y) {
        if (!editMode || entry.hiddenApp || entry.stackBack == null) return false;
        float dx = x - ungroupCx(), dy = y - badgeCy();
        return dx * dx + dy * dy <= badgeR() * badgeR() * 2.25f;
    }

    /** Drawn while a dragged card is held over this one: dropping it here groups the two. */
    private boolean stackTarget;
    void setStackTarget(boolean on) { if (on != stackTarget) { stackTarget = on; invalidate(); } }

    void setEditMode(boolean on) {
        if (editMode == on && (on || !lifted)) return; // nothing to redraw (called for every card at once)
        editMode = on;
        if (!on) lifted = false;
        invalidate();
    }

    boolean isEditMode() { return editMode; }

    /** The dragged card stays lit while its siblings dim, like ccNC's edit mode. */
    void setLifted(boolean on) {
        if (lifted == on) return;
        lifted = on;
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = ev.getX();
            downY = ev.getY();
            gearDown = inGear(downX, downY);
            stackDown = downY > getHeight() / 2f ? 1 : 0;
        }
        return super.onTouchEvent(ev);
    }

    /** The live picture over this card (MapPane): it draws the pressed look too. */
    View over;
    float downX() { return downX; }
    float downY() { return downY; }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
        if (over != null) over.invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        rect.set(0, 0, w, h);
        drawnTheme = null;
        float r = 14f * dp;
        bandPath.reset();
        bandPath.addRoundRect(new RectF(0, h * 0.60f, w, h), new float[]{0, 0, 0, 0, r, r, r, r}, Path.Direction.CW);
    }

    /** Dog Mode's chip, in the line under its name (it has no subtitle). */
    private void experimental(Canvas c, float x, float cy, float size, float max, Theme t, boolean dim) {
        int color = t.accent();
        if (dim) color = color & 0x00FFFFFF | 0x80000000;
        dev.ccnc.common.Chip.draw(c, dev.ccnc.common.Chip.EXPERIMENTAL, x, cy, size, max,
                dev.ccnc.common.Fonts.get(getContext(), dev.ccnc.common.Fonts.SEMIBOLD), color);
    }

    @Override protected void onDraw(Canvas c) {
        if (entry.stackBack != null) { drawStack(c); return; }
        float peek = peekPx();
        float w = getWidth(), h = getHeight() - peek, r = 14f * dp;
        Theme t = Theme.current;
        c.save();
        c.translate(0, peek);
        rect.set(0, 0, w, h);
        bandPath.reset();
        bandPath.addRoundRect(new RectF(0, h * 0.60f, w, h), new float[]{0, 0, 0, 0, r, r, r, r}, Path.Direction.CW);
        if (drawnTheme != t) {
            drawnTheme = t;
            body.setShader(panel(t, 0, h));
            band.setColor(t.band);
            border.setColor(t.border);
            press.setColor(t.press);
            ring.setColor(t.accent());
            title.setColor(t.title);
            sub.setColor(t.subtitle);
        }
        if (entry.widget != null && widgets != null) {   // a welcome-page card on the app pages
            widgets.draw(c, rect, this, isPressed());
            if (editMode && !lifted) editOutline(c, r, t);
            c.restore();
            drawBadges(c, w, r, t);
            return;
        }
        boolean kia = dev.ccnc.common.CardStyle.kia(), dim = editMode && !lifted;
        box(c, rect, r, dp, body);
        // Theme pack card picture (dev.ccnc.common.Art.card): fills the card; the round icon isn't drawn over it.
        android.graphics.Bitmap pic = entry.hiddenApp ? null : dev.ccnc.common.Art.card(getContext(), entry.key());
        if (pic != null) drawPicture(c, pic, w, h, r);
        else if (kia) {
            artPaint.setAlpha(dim ? 128 : 255);
            artPaint.setColorFilter(null);
            drawArt(c, entry, 0, 0, w, h * KIA_ART, cut(w, dp), t.light, artPaint);
        }
        if (!kia) c.drawPath(bandPath, band);
        RectF inset = new RectF(rect);
        inset.inset(border.getStrokeWidth() / 2, border.getStrokeWidth() / 2);
        box(c, inset, r, dp, border);

        // ccNC edit mode: the card chrome dims to half strength and an edit
        // outline is drawn over it; the dragged card stays lit.
        int titleA = title.getAlpha(), subA = sub.getAlpha();
        if (dim) {
            // Dark ink fades faster on a light card than white does on a dark one: dim it less.
            title.setAlpha(t.light ? 170 : 128);
            sub.setAlpha(t.light ? 150 : 110);
        }

        float iconSize = Math.min(w * 0.44f, h * 0.26f);
        float iconCy = h * (kia ? KIA_ART / 2f : 0.30f);
        if (entry.hiddenApp) {
            // A hidden app: the crossed-out eye takes the icon's place (drawHiddenVeil).
        } else if (pic != null) {
            // the picture is the card's art
        } else if (entry.art != null) {
            // ccNC artwork: 90 px icons drawn on a 1920x720 screen like ours, so ~1:1 scale.
            float s = iconSize * 0.95f;
            artDst.set(w / 2f - s / 2f, iconCy - s / 2f, w / 2f + s / 2f, iconCy + s / 2f);
            artPaint.setAlpha(dim ? 128 : 255);
            // Built-in icons are light-on-dark: darken them on light themes. A theme pack's icons are made for its
            // own background, so they're drawn as they are.
            if (!drawLineIcon(c, getContext(), entry.artName, artDst, t.title, artPaint)) {
                if (t.light && dev.ccnc.common.Palette.ICONS == null) artPaint.setColorFilter(LIGHT_FILTER); else artPaint.setColorFilter(null);
                c.drawBitmap(entry.art, null, artDst, artPaint);
            }
        } else if (entry.appIcon != null) {
            // Projection logos are full app icons: draw them a bit larger than line icons.
            int s = (int) (iconSize * (entry.kind == Icons.Kind.PROJECTION ? 1.35f : 0.9f));
            int l = (int) (w / 2 - s / 2f), top = (int) (iconCy - s / 2f);
            entry.appIcon.setBounds(l, top, l + s, top + s);
            if (dim) entry.appIcon.setAlpha(128);
            entry.appIcon.draw(c);
            entry.appIcon.setAlpha(255);
        } else {
            int color = t.icon(entry.kind);
            if (dim) color = (color & 0x00FFFFFF) | 0x80000000;
            Icons.draw(c, entry.kind, w / 2f, iconCy, iconSize, color);
        }

        float pad = w * 0.12f;
        float avail = w - pad * 2;
        // Gear cards (CarPlay / Android Auto) keep the bottom for the gear: text sits higher.
        boolean lift = hasGear() && !TextUtils.isEmpty(entry.subtitle);
        title.setTextSize(Math.min(21f * dp, w * 0.115f) * (hasGear() ? 0.9f : 1f));
        sub.setTextSize(Math.min(15f * dp, w * 0.085f) * (hasGear() ? 0.92f : 1f));
        float titleY = h * 0.74f; // same line on every card; the subtitle and gear sit below it
        String name = dev.ccnc.common.Lang.part(entry.label);
        fit(title, name, avail);
        // Kia style: the name starts at the top of its panel, and a second line goes below the first.
        if (kia && title.measureText(name) > avail) titleY += title.getTextSize() * 0.75f;
        drawWrapped(c, name, title, pad, titleY, avail, 2);

        if (!TextUtils.isEmpty(entry.subtitle)) {
            String[] lines = words(entry.subtitle).split("\n");
            float y = h * (lift ? 0.80f : 0.855f);
            for (String line : lines) {
                float subSize = sub.getTextSize();
                fit(sub, line, avail);
                c.drawText(TextUtils.ellipsize(line, sub, avail, TextUtils.TruncateAt.END).toString(), pad, y, sub);
                sub.setTextSize(subSize);
                y += sub.getTextSize() * 1.25f;
            }
        }
        if (entry.experimental()) experimental(c, pad, h * 0.845f, 11.5f * dp, avail, t, dim);
        if (hasGear()) {
            float gx = w / 2f, gy = h * 0.92f, gr = gearR();
            c.drawCircle(gx, gy, gr, ring);
            Icons.draw(c, Icons.Kind.SETTINGS, gx, gy, gr * 1.15f, t.title);
        }

        if (isPressed()) box(c, rect, r, dp, press);

        if (dim) {
            title.setAlpha(titleA);
            sub.setAlpha(subA);
            editOutline(c, r, t);
        }

        c.restore();
        drawBadges(c, w, r, t);
    }

    /** Draws a welcome-page card (entry.widget) in {@code r}: set by HomeActivity. */
    interface WidgetDrawer { void draw(Canvas c, RectF r, CardView v, boolean down); }
    static WidgetDrawer widgets;

    private void editOutline(Canvas c, float r, Theme t) {
        Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(2f * dp);
        outline.setColor(t.light ? 0x66000000 : 0x8CFFFFFF);
        RectF o = new RectF(rect);
        o.inset(dp, dp);
        box(c, o, r - dp, dp, outline);
    }

    /** Hidden veil, or in edit mode the remove badge and the stack target. */
    private void drawBadges(Canvas c, float w, float r, Theme t) {
        if (entry.hiddenApp) { drawHiddenVeil(c, w, getHeight(), r, t); return; }
        if (editMode) {
            // ccNC-style remove badge: dark disc, pale ring, white minus.
            float bx = badgeCx(), by = badgeCy(), br = badgeR();
            Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
            badge.setColor(t.light ? 0xD9FFFFFF : 0xD9212B34);
            c.drawCircle(bx, by, br, badge);
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setColor(t.light ? 0x8C000000 : 0xB3FFFFFF);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(1.6f * dp);
            c.drawCircle(bx, by, br - 0.8f * dp, stroke);
            stroke.setStyle(Paint.Style.FILL);
            stroke.setStrokeWidth(0f);
            float m = br * 0.42f, th = 2.6f * dp;
            c.drawRect(bx - m, by - th / 2f, bx + m, by + th / 2f, stroke);
        }
        drawStackTarget(c);
    }

    /** A hidden app's card: a translucent veil and a crossed-out eye in the middle; tapping it shows the app again. */
    private void drawHiddenVeil(Canvas c, float w, float h, float r, Theme t) {
        Paint veil = new Paint(Paint.ANTI_ALIAS_FLAG);
        veil.setColor(t.light ? 0x8CFFFFFF : 0x99000000);
        box(c, new RectF(0, 0, w, h), r, dp, veil);
        float cx = w / 2f, cy = h * 0.42f, ew = Math.min(w * 0.30f, 58f * dp), eh = ew * 0.52f;
        Paint eye = new Paint(Paint.ANTI_ALIAS_FLAG);
        eye.setStyle(Paint.Style.STROKE);
        eye.setStrokeWidth(2.6f * dp);
        eye.setStrokeCap(Paint.Cap.ROUND);
        eye.setColor(t.light ? 0xD9000000 : 0xF2FFFFFF);
        // Eye outline: two arcs meeting at the corners, then the iris.
        Path p = new Path();
        p.moveTo(cx - ew, cy);
        p.quadTo(cx, cy - eh * 2f, cx + ew, cy);
        p.quadTo(cx, cy + eh * 2f, cx - ew, cy);
        c.drawPath(p, eye);
        c.drawCircle(cx, cy, eh * 0.55f, eye);
        // The slash through it.
        float sx = ew * 0.95f, sy = eh * 1.55f;
        c.drawLine(cx - sx, cy - sy, cx + sx, cy + sy, eye);
        TextPaint hint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        hint.setTextSize(Math.min(15f * dp, w * 0.085f));
        hint.setColor(eye.getColor());
        hint.setTypeface(title.getTypeface());
        String s = dev.ccnc.common.Lang.part("Tap to Show");
        c.drawText(s, cx - hint.measureText(s) / 2f, h * 0.93f, hint);
        if (entry.widget != null) {   // a card: its name at the top, as its preview may show something else (Dynamic)
            hint.setTextSize(Math.min(19f * dp, w * 0.1f));
            String n = TextUtils.ellipsize(dev.ccnc.common.Lang.part(entry.label), hint, w - 24f * dp, TextUtils.TruncateAt.END).toString();
            c.drawText(n, cx - hint.measureText(n) / 2f, h * 0.12f, hint);
        }
    }

    private final Paint picPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), picShade = new Paint();
    private final Path picClip = new Path();
    private final android.graphics.Rect picSrc = new android.graphics.Rect();

    /** {@code pic} cropped to fill the card (centre), darkened towards the bottom so the name stays readable. */
    private void drawPicture(Canvas c, android.graphics.Bitmap pic, float w, float h, float r) {
        float pw = pic.getWidth(), ph = pic.getHeight(), s = Math.max(w / pw, h / ph);
        float cw = w / s, ch = h / s;
        picSrc.set(Math.round((pw - cw) / 2f), Math.round((ph - ch) / 2f), Math.round((pw + cw) / 2f), Math.round((ph + ch) / 2f));
        c.save();
        box(picClip, new RectF(0, 0, w, h), r, dp);
        c.clipPath(picClip);
        c.drawBitmap(pic, picSrc, new RectF(0, 0, w, h), picPaint);
        picShade.setShader(new LinearGradient(0, h * 0.40f, 0, h, 0x00000000, 0xC0000000, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.40f, w, h, picShade);
        c.restore();
    }

    // ---- stacks: two half-height cards sharing one slot ----

    private int stackDown = -1; // 0 top, 1 bottom while pressed

    private void drawStack(Canvas c) {
        Theme t = Theme.current;
        float w = getWidth(), gap = (dev.ccnc.common.CardStyle.kia() ? 6f : 12f) * dp, hh = (getHeight() - gap) / 2f, r = 14f * dp;
        drawHalf(c, entry, 0, hh, w, r, t, isPressed() && stackDown == 0);
        drawHalf(c, entry.stackBack, hh + gap, hh, w, r, t, isPressed() && stackDown == 1);
        if (editMode) {
            // The same edit look as a single card: a dim veil (unless it's the one being dragged) and the edit
            // outline around each half, then ringed badges.
            Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
            outline.setStyle(Paint.Style.STROKE);
            outline.setStrokeWidth(2f * dp);
            outline.setColor(t.light ? 0x66000000 : 0x8CFFFFFF);
            Paint veil = new Paint(Paint.ANTI_ALIAS_FLAG);
            veil.setColor(t.light ? 0x59FFFFFF : 0x59000000);
            for (float top : new float[]{0, hh + gap}) {
                RectF o = new RectF(0, top, w, top + hh);
                if (!lifted) box(c, o, r, dp, veil);
                o.inset(dp, dp);
                box(c, o, r - dp, dp, outline);
            }
            float bx = badgeCx(), by = badgeCy(), br = badgeR();
            Paint ringP = new Paint(Paint.ANTI_ALIAS_FLAG);
            ringP.setStyle(Paint.Style.STROKE);
            ringP.setStrokeWidth(1.6f * dp);
            ringP.setColor(t.light ? 0x8C000000 : 0xB3FFFFFF);
            Paint badge = new Paint(Paint.ANTI_ALIAS_FLAG);
            badge.setColor(t.light ? 0xD9FFFFFF : 0xD9212B34);
            c.drawCircle(bx, by, br, badge);
            c.drawCircle(bx, by, br - 0.8f * dp, ringP);
            badge.setColor(t.light ? 0xFF16212A : 0xFFFFFFFF);
            float m = br * 0.42f, th = 2.6f * dp;
            c.drawRect(bx - m, by - th / 2f, bx + m, by + th / 2f, badge);
            // Ungroup: two small cards pulled apart.
            float ux = ungroupCx();
            badge.setColor(t.light ? 0xD9FFFFFF : 0xD9212B34);
            c.drawCircle(ux, by, br, badge);
            badge.setColor(t.light ? 0xFF16212A : 0xFFFFFFFF);
            float bw = br * 0.62f, bh = br * 0.30f, rr = 1.6f * dp;
            c.drawRoundRect(new RectF(ux - bw / 2f, by - bh - 2f * dp, ux + bw / 2f, by - 2f * dp), rr, rr, badge);
            c.drawRoundRect(new RectF(ux - bw / 2f, by + 2f * dp, ux + bw / 2f, by + bh + 2f * dp), rr, rr, badge);
            c.drawCircle(ux, by, br - 0.8f * dp, ringP);
        }
        drawStackTarget(c);
    }

    private void drawStackTarget(Canvas c) {
        if (!stackTarget) return;
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3f * dp);
        ring.setColor(Theme.current.accent());
        RectF o = new RectF(0, 0, getWidth(), getHeight());
        o.inset(2f * dp, 2f * dp);
        box(c, o, 14f * dp, dp, ring);
    }

    private void drawHalf(Canvas c, AppRepo.Entry e, float top, float hh, float w, float r, Theme t, boolean down) {
        RectF b = new RectF(0, top, w, top + hh);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(panel(t, top, top + hh));
        box(c, b, r, dp, p);
        Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
        ln.setStyle(Paint.Style.STROKE);
        ln.setStrokeWidth(Math.max(1f, dp * 0.75f));
        ln.setColor(t.border);
        RectF in = new RectF(b);
        in.inset(ln.getStrokeWidth() / 2, ln.getStrokeWidth() / 2);
        // Theme pack card picture: fills the half card, darkened so the name stays readable; no icon over it.
        android.graphics.Bitmap pic = dev.ccnc.common.Art.card(getContext(), e.key());
        if (pic != null) {
            c.save();
            c.translate(0, top);
            drawPicture(c, pic, w, hh, r);
            picShade.setShader(null);
            picShade.setColor(0x59000000);
            box(c, new RectF(0, 0, w, hh), r, dp, picShade);
            c.restore();
        }
        // Icon on the left, title and subtitle on the right (Kia style: the icon in a strip of art).
        boolean kia = dev.ccnc.common.CardStyle.kia();
        float is = Math.min(46f * dp, hh * 0.46f), ix = 14f * dp;
        if (kia && pic == null) {
            artPaint.setAlpha(255);
            artPaint.setColorFilter(null);
            drawArt(c, e, 0, top, is + 2 * ix, hh, cut(w, dp), t.light, artPaint);
        }
        box(c, in, r, dp, ln);

        float iy = top + (hh - is) / 2f - (kia || TextUtils.isEmpty(e.subtitle) && !e.experimental() ? 0 : 4f * dp);
        if (pic != null) {
            // the picture is the card's art
        } else if (e.art != null) {
            RectF d = new RectF(ix, iy, ix + is, iy + is);
            artPaint.setAlpha(255);
            if (!drawLineIcon(c, getContext(), e.artName, d, t.title, artPaint)) {
                if (t.light && dev.ccnc.common.Palette.ICONS == null) artPaint.setColorFilter(LIGHT_FILTER); else artPaint.setColorFilter(null);
                c.drawBitmap(e.art, null, d, artPaint);
            }
        } else if (e.appIcon != null) {
            e.appIcon.setBounds((int) ix, (int) iy, (int) (ix + is), (int) (iy + is));
            e.appIcon.draw(c);
        } else {
            Icons.draw(c, e.kind, ix + is / 2f, iy + is / 2f, is * 0.9f, t.icon(e.kind));
        }
        float tx = ix + is + (kia ? 26f : 12f) * dp, avail = w - tx - 12f * dp;
        title.setTextSize(Math.min(19f * dp, w * 0.105f));
        sub.setTextSize(Math.min(13f * dp, w * 0.075f));
        title.setColor(t.title);
        sub.setColor(t.subtitle);
        float ty = top + hh / 2f + (TextUtils.isEmpty(e.subtitle) && !e.experimental() ? title.getTextSize() * 0.35f : -2f * dp);
        float ts = title.getTextSize();
        String name = dev.ccnc.common.Lang.part(e.label);
        fit(title, name, avail);
        c.drawText(TextUtils.ellipsize(name, title, avail, TextUtils.TruncateAt.END).toString(), tx, ty, title);
        title.setTextSize(ts);
        if (e.experimental()) experimental(c, tx, ty + 17f * dp, 10.5f * dp, avail, t, false);
        if (!TextUtils.isEmpty(e.subtitle)) {
            String line = words(e.subtitle).split("\n")[0];
            float ss = sub.getTextSize();
            fit(sub, line, avail);
            c.drawText(TextUtils.ellipsize(line, sub, avail, TextUtils.TruncateAt.END).toString(), tx, ty + sub.getTextSize() * 1.5f, sub);
            sub.setTextSize(ss);
        }
        if (down) {
            Paint pr = new Paint(Paint.ANTI_ALIAS_FLAG);
            pr.setColor(t.press);
            box(c, b, r, dp, pr);
        }
    }

    /** A subtitle in the unit's language, line by line; the date of "Updated ..." stays as it is. */
    private static String words(String s) {
        if (s.startsWith("Updated ")) return dev.ccnc.common.Lang.f("Updated {}", s.substring(8));
        StringBuilder b = new StringBuilder();
        for (String l : s.split("\n")) b.append(b.length() > 0 ? "\n" : "").append(dev.ccnc.common.Lang.part(l));
        return b.toString();
    }

    /** Shrinks the paint (to 72% at most) so {@code text} fits on one line; wraps/ellipsizes after that. */
    private static void fit(TextPaint p, String text, float avail) {
        float w = p.measureText(text);
        if (w > avail) p.setTextSize(p.getTextSize() * Math.max(0.72f, avail / w * 0.97f));
    }

    /** Draws up to {@code maxLines} lines, growing upward so the last line sits on {@code baseY}. */
    private static void drawWrapped(Canvas c, String text, TextPaint p, float x, float baseY, float avail, int maxLines) {
        if (p.measureText(text) <= avail || maxLines == 1) {
            c.drawText(TextUtils.ellipsize(text, p, avail, TextUtils.TruncateAt.END).toString(), x, baseY, p);
            return;
        }
        int cut = p.breakText(text, true, avail, null);
        int space = text.lastIndexOf(' ', cut);
        if (space > 0) cut = space;
        String first = text.substring(0, cut).trim();
        String rest = text.substring(cut).trim();
        float lh = p.getTextSize() * 1.2f;
        c.drawText(first, x, baseY - lh, p);
        c.drawText(TextUtils.ellipsize(rest, p, avail, TextUtils.TruncateAt.END).toString(), x, baseY, p);
    }
}
