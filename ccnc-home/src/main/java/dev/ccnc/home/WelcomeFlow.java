package dev.ccnc.home;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.ccnc.common.Lang;
import dev.ccnc.common.ProfileCache;
import dev.ccnc.common.Profiles;

import java.util.ArrayList;
import java.util.List;

/**
 * Welcome and What's New, over the moving gradient ({@link GlowField}):
 *   1 "Welcome to ccNC" and the version, then the title goes up and the release's cards ({@link Highlights}) come in
 *     under "Here's What's New" (a version without cards stays on the title);
 *   2 QR codes to the release notes and Buy Me a Coffee;
 *   3 "Welcome, name" with the driver's photo, which then flies to the profile chip as Home appears.
 * Continue goes on, the third goes by itself (a tap hurries it). Laid out for 480 dp of height.
 */
final class WelcomeFlow {
    interface Done {
        /** The driver has been through it: not shown again, even if the car goes off before Home is up. */
        void seen();
        /** Home is up: take the overlay away. */
        void gone();
    }

    private static final int CARDS = 0, CODES = 1, START = 2, LEAVING = 3;
    private static final int TITLE_MS = 1900, START_MS = 2600, FLY_MS = 620;
    private static final float AVATAR = 116, CHIP_PHOTO = 36;   // dp; the chip's photo starts 4 dp in (ProfileChip)

    private final Activity a;
    private final Intro in;
    private final FrameLayout o;
    private final GlowField glow;
    private final View home, chip;
    private final String version;
    private final Done done;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<View> cards = new ArrayList<View>();
    private final FrameLayout first, codes, start;   // one layer for each step
    private final TextView title, status, next;
    private final Avatar avatar;
    private TextView hello;
    private ValueAnimator sheen;
    private final float titleSp;
    private int step = CARDS;
    private long steppedAt;
    private boolean over, titleUp;
    private String name;   // the driver's, null for none or one of the car's own names

    /** o: the full-screen layer, with {@code glow} already in it. home: what grows into place at the end. */
    WelcomeFlow(Activity a, Intro in, FrameLayout o, GlowField glow, View home, View chip, String statusText, String version, boolean drive, Done done) {
        this.a = a; this.in = in; this.o = o; this.glow = glow; this.home = home; this.chip = chip; this.version = version; this.done = done;
        first = layer();
        codes = layer();
        start = layer();
        codes.setVisibility(View.GONE);
        start.setVisibility(View.GONE);

        buildCards(Highlights.of(version, drive));
        title = in.text("Welcome to ccNC", 62, Intro.FG, in.bold);
        title.setSingleLine(true);
        // Spanish is wider than the 8" screen at full size.
        titleSp = 62 * Math.min(1, (dev.ccnc.common.Screen.width(a) - px(80)) / title.getPaint().measureText(title.getText().toString()));
        title.setTextSize(titleSp);
        first.addView(title, at(-2, 158));
        status = in.text(statusText, 22, Intro.SUB, in.regular);
        status.setSingleLine(true);
        first.addView(status, at(-2, 246));

        avatar = new Avatar();
        next = in.pill("Continue", true);
        ((GradientDrawable) next.getBackground()).setColor(Intro.FG);   // the accent blue would sink into the gradient
        next.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (SystemClock.uptimeMillis() - steppedAt < 500) return;   // the second of a double tap
            in().beep();
            next();
        } });
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        np.bottomMargin = px(22);
        o.addView(next, np);
        next.setVisibility(View.INVISIBLE);
        loadDriver();
        open();
    }

    private Intro in() { return in; }

    /** Taken down before its end (Valet Mode, Home closing): Home is left as it was. */
    void cancel() {
        if (over) return;
        over = true;
        ui.removeCallbacksAndMessages(null);
        if (sheen != null) sheen.cancel();
        home.animate().cancel();
        home.setScaleX(1);
        home.setScaleY(1);
        chip.setAlpha(1);
    }

    /** Back: from the codes to the cards, otherwise as Continue. */
    void back() {
        if (step == CODES) showCards(); else next();
    }

    private void next() {
        if (over) return;
        if (step == CARDS) {
            if (!titleUp && !cards.isEmpty()) { ui.removeCallbacksAndMessages(null); raiseTitle(); return; }   // Back during the title
            showCodes();
        } else if (step == CODES) showStart();
        else if (step == START) leave();
    }

    private void to(int s) {
        step = s;
        steppedAt = SystemClock.uptimeMillis();
        glow.pulse();
    }

    // ---- 1: the title, then the cards ----

    private void open() {
        glow.pulse();
        rise(title, 40, 250, 900);
        rise(status, 24, 650, 700);
        // A light runs once across the title.
        final Matrix m = new Matrix();
        sheen = ValueAnimator.ofFloat(0, 1);
        sheen.setStartDelay(500);
        sheen.setDuration(1300);
        sheen.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            Shader s;
            @Override public void onAnimationUpdate(ValueAnimator v) {
                float w = title.getWidth(), f = v.getAnimatedFraction();
                if (w <= 0) return;
                if (f >= 1) { title.getPaint().setShader(null); title.invalidate(); return; }
                if (s == null) s = new LinearGradient(0, 0, w * 0.4f, 0, new int[]{Intro.FG, 0xFF7FD0FF, 0xFFB79BFF, Intro.FG}, null, Shader.TileMode.CLAMP);
                m.setTranslate(w * (1.5f * f - 0.45f), 0);
                s.setLocalMatrix(m);
                title.getPaint().setShader(s);
                title.invalidate();
            }
        });
        sheen.start();
        ui.postDelayed(new Runnable() { @Override public void run() {
            if (cards.isEmpty()) rise(next, 24, 0, 500); else raiseTitle();
        } }, TITLE_MS);
    }

    /** The big title becomes the small line over "Here's What's New", and the cards come in one after the other. */
    private void raiseTitle() {
        titleUp = true;
        steppedAt = SystemClock.uptimeMillis();
        glow.pulse();
        if (sheen != null) sheen.cancel();
        title.getPaint().setShader(null);
        title.invalidate();   // moving it doesn't draw it again: the light would stay on it
        status.animate().alpha(0).translationY(-px(30)).setStartDelay(0).setDuration(260).start();
        float k = 19 / titleSp;
        title.animate().alpha(0.8f).scaleX(k).scaleY(k).translationY(px(38) - (title.getTop() + title.getHeight() / 2f))
                .setStartDelay(0).setDuration(650).setInterpolator(new AccelerateDecelerateInterpolator()).start();
        rise(hello, 36, 380, 550);
        for (int i = 0; i < cards.size(); i++) {
            final View c = cards.get(i);
            long wait = 560 + 95 * i;
            c.setVisibility(View.VISIBLE);
            c.setAlpha(0);
            c.setTranslationY(px(70));
            c.setScaleX(0.9f);
            c.setScaleY(0.9f);
            c.animate().alpha(1).translationY(0).scaleX(1).scaleY(1).setStartDelay(wait).setDuration(620)
                    .setInterpolator(new OvershootInterpolator(0.9f)).withLayer().start();
            View icon = ((LinearLayout) c).getChildAt(0);
            icon.setScaleX(0);
            icon.setScaleY(0);
            icon.animate().scaleX(1).scaleY(1).setStartDelay(wait + 260).setDuration(480).setInterpolator(new OvershootInterpolator(2f)).start();
        }
        rise(next, 24, 560 + 95 * cards.size() + 200, 450);
    }

    private void buildCards(List<Highlights> news) {
        if (news.isEmpty()) return;
        hello = in.text("Here's What's New", 34, Intro.FG, in.bold);
        hello.setSingleLine(true);
        hello.setVisibility(View.INVISIBLE);
        first.addView(hello, at(-2, 56));
        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        for (int i = 0; i < news.size(); i += 3) {
            LinearLayout line = new LinearLayout(a);
            line.setClipChildren(false);
            for (int k = i; k < i + 3; k++) {
                View card = k < news.size() ? card(news.get(k)) : new View(a);
                if (k < news.size()) { cards.add(card); card.setVisibility(View.INVISIBLE); }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                if (k > i) lp.leftMargin = px(14);
                line.addView(card, lp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(118));
            if (i > 0) lp.topMargin = px(14);
            grid.addView(line, lp);
        }
        first.addView(grid, at(Math.min(px(1080), dev.ccnc.common.Screen.width(a) - px(narrow() ? 48 : 112)), 120));
    }

    /** One feature: icon, name and a line about it. */
    private View card(Highlights h) {
        LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(px(narrow() ? 14 : 20), 0, px(narrow() ? 6 : 14), 0);
        c.setClipToPadding(false);   // the icon grows past its size as it pops in
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(px(20));
        d.setColor(0x66070A12);   // darker than the gradient, so the text reads the same wherever the lights are
        d.setStroke(Math.max(1, px(1)), 0x26FFFFFF);
        c.setBackground(d);
        c.addView(new Highlights.Icon(a, h), new LinearLayout.LayoutParams(px(narrow() ? 38 : 48), px(narrow() ? 38 : 48)));
        LinearLayout words = new LinearLayout(a);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView n = in.text(h.title, narrow() ? 17 : 20, Intro.FG, in.bold), s = in.text(h.text, 16, 0xFFCDD6DF, in.regular);
        n.setSingleLine(true);
        s.setMaxLines(2);
        s.setLineSpacing(0, 1f);
        words.addView(n);
        words.addView(s, in.margins(-2, -2, 0, 5, 0, 0));
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(0, -2, 1);
        wp.leftMargin = px(narrow() ? 11 : 16);
        c.addView(words, wp);
        return c;
    }

    /** Back from the codes. */
    private void showCards() {
        to(CARDS);
        out(codes, px(80));
        in(first, -px(80));
    }

    // ---- 2: the QR codes ----

    private void showCodes() {
        to(CODES);
        out(first, -px(80));
        if (codes.getChildCount() == 0) {
            LinearLayout row = new LinearLayout(a);
            row.setClipChildren(false);
            row.addView(code(Intro.REPO + "/releases/tag/v" + version, "Release Notes"));
            row.addView(code(Intro.COFFEE, "Support the Project"), in.margins(-2, -2, narrow() ? 70 : 120, 0, 0, 0));
            codes.addView(row, at(-2, 72));   // centred above Continue
            for (int i = 0; i < 2; i++) {
                View c = row.getChildAt(i);
                c.setAlpha(0);
                c.setScaleX(0.8f);
                c.setScaleY(0.8f);
                c.animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(200 + 130 * i).setDuration(560)
                        .setInterpolator(new OvershootInterpolator(1.2f)).withLayer().start();
            }
        }
        in(codes, px(80));
    }

    private View code(String url, String label) {
        LinearLayout c = in.column();
        c.addView(in.qrCard(url), new LinearLayout.LayoutParams(px(220), px(220)));
        TextView cap = in.text(label, 19, Intro.FG, in.bold);
        cap.setSingleLine(true);
        c.addView(cap, in.margins(-2, -2, 0, 16, 0, 0));
        return c;
    }

    // ---- 3: the driver, then Home ----

    private void showStart() {
        to(START);
        done.seen();
        out(codes, -px(80));
        next.setEnabled(false);
        next.animate().alpha(0).translationY(px(24)).setStartDelay(0).setDuration(220).withEndAction(new Runnable() {
            @Override public void run() { next.setVisibility(View.GONE); }
        }).start();
        start.setVisibility(View.VISIBLE);
        start.addView(avatar, new FrameLayout.LayoutParams(px(AVATAR + 24), px(AVATAR + 24), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        ((FrameLayout.LayoutParams) avatar.getLayoutParams()).topMargin = px(98);
        TextView t = in.text(name == null ? "Welcome" : Lang.f("Welcome, {}", Lang.asIs(name)), 46, Intro.FG, in.bold);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(dev.ccnc.common.Screen.width(a) - px(80));
        start.addView(t, at(-2, 268));
        hello = t;
        avatar.setAlpha(0);
        avatar.setScaleX(0.4f);
        avatar.setScaleY(0.4f);
        avatar.animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(200).setDuration(700).setInterpolator(new OvershootInterpolator(1.4f)).start();
        rise(t, 34, 420, 650);
        start.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (step == START && SystemClock.uptimeMillis() - steppedAt > 700) leave();
        } });
        start.setSoundEffectsEnabled(false);
        ui.postDelayed(new Runnable() { @Override public void run() { leave(); } }, START_MS);
    }

    /** The gradient goes, Home grows into place and the photo lands on the profile chip. */
    private void leave() {
        if (over || step != START) return;
        step = LEAVING;
        ui.removeCallbacksAndMessages(null);
        in.uncover();
        home.setPivotX(home.getWidth() / 2f);
        home.setPivotY(home.getHeight() / 2f);
        home.setScaleX(0.93f);
        home.setScaleY(0.93f);
        home.animate().scaleX(1).scaleY(1).setStartDelay(0).setDuration(FLY_MS + 80).setInterpolator(new DecelerateInterpolator(1.8f)).start();
        glow.animate().alpha(0).setStartDelay(0).setDuration(FLY_MS - 100).start();
        hello.animate().alpha(0).translationY(-px(30)).setStartDelay(0).setDuration(240).start();
        boolean lands = chip.getVisibility() == View.VISIBLE && chip.getWidth() > 0;
        avatar.animate().cancel();
        if (lands) {
            chip.setAlpha(0);
            float x = chip.getLeft() + px(4) + px(CHIP_PHOTO) / 2f, y = chip.getTop() + chip.getHeight() / 2f, k = CHIP_PHOTO / AVATAR;
            avatar.fadeRing();
            avatar.animate().alpha(1).scaleX(k).scaleY(k).translationX(x - (avatar.getLeft() + avatar.getWidth() / 2f))
                    .translationY(y - (avatar.getTop() + avatar.getHeight() / 2f)).setStartDelay(0).setDuration(FLY_MS)
                    .setInterpolator(new AccelerateDecelerateInterpolator()).start();
            chip.animate().alpha(1).setStartDelay(FLY_MS - 140).setDuration(180).start();
        } else {
            avatar.animate().alpha(0).scaleX(1.2f).scaleY(1.2f).setStartDelay(0).setDuration(300).start();
        }
        ui.postDelayed(new Runnable() { @Override public void run() {
            if (over) return;
            chip.animate().cancel();
            cancel();
            done.gone();
        } }, FLY_MS + 100);
    }

    /** The active profile's name and photo, ready by the time they are shown. */
    private void loadDriver() {
        new Thread(new Runnable() { @Override public void run() {
            final int id = Profiles.active(a);
            final String full = id < 0 ? "" : Profiles.name(a, id), mine = Profiles.firstName(full);
            final Bitmap photo = id < 0 ? null : ProfileCache.photo(a.getApplicationContext(), id, false);
            ui.post(new Runnable() { @Override public void run() {
                if (over || step >= START) return;
                name = mine;
                avatar.set(photo, Lang.part(Lang.driver(full)));
            } });
        } }, "ccncWelcomeDriver").start();
    }

    /** The profile photo (or the name's first letter, as on the chip) in a turning ring of the gradient's colours. */
    private final class Avatar extends View {
        private final Paint img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
                letter = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix turn = new Matrix();
        private Bitmap photo;
        private String initial = "";
        private SweepGradient sweep;
        private long fadeAt;

        Avatar() {
            super(a);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(px(4));
            letter.setColor(Intro.FG);
            letter.setTypeface(in.bold);
            letter.setTextAlign(Paint.Align.CENTER);
            letter.setTextSize(px(52));
        }

        void set(Bitmap b, String label) {
            photo = b;
            initial = label == null || label.isEmpty() ? "" : label.substring(0, 1).toUpperCase(java.util.Locale.getDefault());
            img.setShader(null);
            invalidate();
        }

        void fadeRing() { fadeAt = SystemClock.uptimeMillis(); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, d = px(AVATAR);
            if (photo != null) {
                if (img.getShader() == null) {
                    BitmapShader s = new BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                    float k = d / Math.min(photo.getWidth(), photo.getHeight());
                    Matrix m = new Matrix();
                    m.setScale(k, k);
                    m.postTranslate(cx - photo.getWidth() * k / 2f, cy - photo.getHeight() * k / 2f);
                    s.setLocalMatrix(m);
                    img.setShader(s);
                }
                c.drawCircle(cx, cy, d / 2f, img);
            } else {
                img.setColor(0x33FFFFFF);
                c.drawCircle(cx, cy, d / 2f, img);
                c.drawText(initial, cx, cy + px(18), letter);
            }
            float show = fadeAt == 0 ? 1 : 1 - (SystemClock.uptimeMillis() - fadeAt) / 250f;
            if (show <= 0) return;
            if (sweep == null) sweep = new SweepGradient(cx, cy, new int[]{0xFF4FB3E8, 0xFF8F6BFF, 0xFFE05AA8, 0xFF2FD0C0, 0xFF4FB3E8}, null);
            turn.setRotate(SystemClock.uptimeMillis() % 4000 * 0.09f, cx, cy);
            sweep.setLocalMatrix(turn);
            ring.setShader(sweep);
            ring.setAlpha((int) (255 * show));
            c.drawCircle(cx, cy, d / 2f + px(7), ring);
            postInvalidateDelayed(16);
        }
    }

    // ---- helpers ----

    private FrameLayout layer() {
        FrameLayout f = new FrameLayout(a);
        f.setClipChildren(false);
        o.addView(f, new FrameLayout.LayoutParams(-1, -1));
        return f;
    }

    /** Centred across, {@code top} dp down. */
    private FrameLayout.LayoutParams at(int width, float top) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = px(top);
        return lp;
    }

    private void rise(View v, float from, long wait, long ms) {
        v.setVisibility(View.VISIBLE);
        v.setAlpha(0);
        v.setTranslationY(px(from));
        v.animate().alpha(1).translationY(0).setStartDelay(wait).setDuration(ms).setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    private void out(final View v, float x) {
        v.animate().alpha(0).translationX(x).setStartDelay(0).setDuration(240).withLayer().withEndAction(new Runnable() {
            @Override public void run() { v.setVisibility(View.GONE); }
        }).start();
    }

    private void in(View v, float x) {
        v.animate().cancel();
        v.setVisibility(View.VISIBLE);
        v.setAlpha(0);
        v.setTranslationX(x);
        v.animate().alpha(1).translationX(0).setStartDelay(120).setDuration(420).setInterpolator(new DecelerateInterpolator(2f)).withLayer().start();
    }

    private boolean narrow() { return dev.ccnc.common.Screen.narrow(a); }
    private int px(float d) { return in.px(d); }
}
