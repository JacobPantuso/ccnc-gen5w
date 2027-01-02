package dev.ccnc.home;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import dev.ccnc.common.Art;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Lang;
import dev.ccnc.common.Screen;

import java.util.List;

/** Add Widget in the look of the Welcome screen ({@link WelcomeFlow}): the moving gradient, and a card for each widget. */
final class WidgetMenu extends Dialog {
    interface Pick { void onPick(AppRepo.Entry e); }

    private static final int COLUMNS = 3, CARD_H = 96, GAP = 14;

    private final Activity a;
    private final float dp;
    private final FrameLayout root;
    private boolean leaving;

    WidgetMenu(Activity a, List<AppRepo.Entry> list, final Pick pick) {
        super(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        this.a = a;
        dp = a.getResources().getDisplayMetrics().density;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setBackgroundDrawable(new ColorDrawable(0));
        root = new FrameLayout(a);
        root.setClickable(true);
        root.setSoundEffectsEnabled(false);
        GlowField glow = new GlowField(a);
        root.addView(glow, new FrameLayout.LayoutParams(-1, -1));

        TextView title = text("Add Widget", 34, Fonts.BOLD);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tp.topMargin = px(30);
        root.addView(title, tp);
        title.setAlpha(0);
        title.setTranslationY(px(30));
        title.animate().alpha(1).translationY(0).setDuration(450).setInterpolator(new DecelerateInterpolator(2f)).start();

        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(px(8), px(8), px(8), px(24));
        for (int i = 0; i < list.size(); i += COLUMNS) {
            LinearLayout line = new LinearLayout(a);
            line.setClipChildren(false);
            for (int k = i; k < i + COLUMNS; k++) {
                View card = k < list.size() ? card(list.get(k), k, pick) : new View(a);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
                if (k > i) lp.leftMargin = px(GAP);
                line.addView(card, lp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(CARD_H));
            if (i > 0) lp.topMargin = px(GAP);
            grid.addView(line, lp);
        }
        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(grid);
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(Math.min(px(1096), Screen.width(a) - px(narrow() ? 32 : 96)), -1, Gravity.CENTER_HORIZONTAL);
        gp.topMargin = px(92);
        root.addView(scroll, gp);

        TextView close = text("✕", 26, Fonts.REGULAR);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(WidgetMenu.this.a); leave(null); } });
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(px(72), px(72), Gravity.TOP | Gravity.RIGHT);
        cp.topMargin = px(14);
        cp.rightMargin = px(14);
        root.addView(close, cp);
        setContentView(root);
        root.setAlpha(0);
        root.animate().alpha(1).setDuration(220).start();
        glow.pulse();
    }

    private View card(final AppRepo.Entry e, int at, final Pick pick) {
        final LinearLayout c = new LinearLayout(a);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(px(narrow() ? 14 : 20), 0, px(narrow() ? 8 : 16), 0);
        c.setClipToPadding(false);   // the icon grows past its size as it pops in
        c.setSoundEffectsEnabled(false);
        final GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(px(20));
        d.setColor(0x66070A12);   // as the Welcome screen's cards
        d.setStroke(Math.max(1, px(1)), 0x26FFFFFF);
        c.setBackground(d);
        ImageView icon = new ImageView(a);
        Bitmap b = Art.icon(a, icon(e.widget));
        if (b != null) icon.setImageBitmap(b);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int size = px(narrow() ? 44 : 56);
        c.addView(icon, new LinearLayout.LayoutParams(size, size));
        TextView name = text(e.label, narrow() ? 18 : 21, Fonts.SEMIBOLD);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = px(narrow() ? 10 : 14);
        c.addView(name, np);
        c.setOnTouchListener(new View.OnTouchListener() { @Override public boolean onTouch(View v, MotionEvent m) {
            int k = m.getActionMasked();
            if (k == MotionEvent.ACTION_DOWN) d.setColor(0x40FFFFFF);
            else if (k == MotionEvent.ACTION_UP || k == MotionEvent.ACTION_CANCEL) d.setColor(0x66070A12);
            return false;
        } });
        c.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (leaving) return;
            Chrome.beep(a);
            c.animate().cancel();
            c.setAlpha(1);
            c.animate().scaleX(1.06f).scaleY(1.06f).setStartDelay(0).setDuration(200).start();
            leave(new Runnable() { @Override public void run() { pick.onPick(e); } });
        } });
        long wait = 120 + 55 * Math.min(at, 9);
        c.setAlpha(0);
        c.setTranslationY(px(60));
        c.setScaleX(0.9f);
        c.setScaleY(0.9f);
        c.animate().alpha(1).translationY(0).scaleX(1).scaleY(1).setStartDelay(wait).setDuration(520)
                .setInterpolator(new OvershootInterpolator(0.9f)).withLayer().start();
        icon.setScaleX(0);
        icon.setScaleY(0);
        icon.animate().scaleX(1).scaleY(1).setStartDelay(wait + 180).setDuration(420).setInterpolator(new OvershootInterpolator(2f)).start();
        return c;
    }

    /** The widget's icon in ccNC's artwork. */
    private static String icon(String kind) {
        if (kind.equals("weather") || kind.equals("phone") || kind.equals("ev")) return kind;
        if (kind.equals("trip")) return "drive";
        if (kind.equals("week")) return "calendar";
        if (kind.equals(Slots.MAP)) return "navi";
        if (kind.equals(Slots.MEDIA)) return "media";
        return kind.equals("dynamic") ? "themelayout" : "general";
    }

    /** Fades out, then {@code then}; another tap meanwhile does nothing. */
    private void leave(final Runnable then) {
        if (leaving) return;
        leaving = true;
        root.animate().alpha(0).setStartDelay(then == null ? 0 : 120).setDuration(200).withEndAction(new Runnable() { @Override public void run() {
            if (!isShowing()) return;   // closed with edit mode or Home meanwhile
            dismiss();
            if (then != null) then.run();
        } }).start();
    }

    @Override public void onBackPressed() { leave(null); }

    private TextView text(String s, float sp, int face) {
        TextView t = new TextView(a);
        t.setText(Lang.part(s));
        t.setTextSize(sp);
        t.setTextColor(0xFFFFFFFF);
        t.setTypeface(Fonts.get(a, face));
        t.setSoundEffectsEnabled(false);
        return t;
    }

    private boolean narrow() { return Screen.narrow(a); }
    private int px(float v) { return Math.round(v * dp); }
}
