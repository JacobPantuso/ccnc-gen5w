package dev.ccnc.home;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Lang;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;

/**
 * Chooser for a welcome-page card (long-press a card): the cards as live previews in a row you scroll through,
 * the way they look on the page, then the apps as icons in a second row. The current choice has the accent
 * border. Dynamic is left out when the other card on the page is already Dynamic (one per page).
 */
final class CardChooser extends Dialog {

    interface Pick { void onPick(String key); }

    private final Activity a;
    private final float dp;
    private final long shownAt = SystemClock.uptimeMillis();

    /**
     * @param cards  card keys ("dynamic", "weather", "phone", "ev", "trip", another app's widget) with their names
     * @param apps   apps for the second row
     */
    CardChooser(Activity activity, String title, final WelcomePage welcome, final int slot, String[][] cards,
                List<AppRepo.Entry> apps, String selected, final Pick pick) {
        super(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        a = activity;
        dp = a.getResources().getDisplayMetrics().density;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setBackgroundDrawable(new ColorDrawable(Popup.scrimColor()));

        FrameLayout root = new FrameLayout(a);
        root.setSoundEffectsEnabled(false);
        root.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (SystemClock.uptimeMillis() - shownAt >= 3000) dismiss();   // as Popup: no accidental close
        } });

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Popup.panelColor());
        bg.setCornerRadius(24 * dp);
        bg.setStroke(Math.max(1, (int) dp), Palette.BORDER);
        box.setBackgroundDrawable(bg);
        box.setPadding(px(28), px(20), px(28), px(22));

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(title, 24, Palette.TEXT, Fonts.SEMIBOLD), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = text("✕", 24, Palette.TEXT, Fonts.REGULAR);
        close.setPadding(px(12), 0, px(4), 0);
        close.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Chrome.beep(a); dismiss(); } });
        head.addView(close);
        box.addView(head);

        // Row 1: the cards, as they look on the page (scaled down).
        float cw = welcome.cardWidth() > 0 ? welcome.cardWidth() : 330 * dp, ch = welcome.cardHeight() > 0 ? welcome.cardHeight() : 470 * dp;
        int screenH = a.getResources().getDisplayMetrics().heightPixels;
        final float scale = Math.min(1f, Math.min(px(200), screenH * 0.3f) / ch);   // leaves room for the apps row
        int th = Math.round(ch * scale);
        LinearLayout row = new LinearLayout(a);
        row.setPadding(0, px(16), 0, px(4));
        final List<View> ext = new java.util.ArrayList<View>();   // other apps' widgets: read while the chooser is open
        List<String> extKeys = new java.util.ArrayList<String>();
        for (final String[] cd : cards) {
            final String key = cd[0];
            final boolean wide = key.startsWith("wide:");
            final String raw = wide ? key.substring(5) : key;
            final String kind = raw.equals("dynamic") ? welcome.previewDynamic(slot) : raw;
            final float fcw = wide ? cw * 2 + 18f * dp : cw, fch = ch;
            final int previewW = Math.round(fcw * scale);
            View preview = new View(a) {
                private final RectF r = new RectF();
                @Override protected void onDraw(Canvas c) {
                    c.save();
                    c.scale(scale, scale);
                    r.set(0, 0, fcw, fch);
                    welcome.drawCard(c, r, kind, slot, false);
                    c.restore();
                }
            };
            if (raw.startsWith("ext/")) { ext.add(preview); extKeys.add(raw); }
            LinearLayout cell = new LinearLayout(a);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(px(6), px(6), px(6), px(6));
            cell.setBackgroundDrawable(ring(key.equals(selected)));
            cell.addView(preview, new LinearLayout.LayoutParams(previewW, th));
            TextView name = text(cd[1], 15, Palette.TEXT, key.equals(selected) ? Fonts.SEMIBOLD : Fonts.REGULAR);
            name.setPadding(0, px(8), 0, px(2));
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            cell.addView(name, new LinearLayout.LayoutParams(previewW, -2));
            cell.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Chrome.beep(a); dismiss(); pick.onPick(key);
            } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = px(10);
            row.addView(cell, lp);
        }
        final ExtWidgets feed = ExtWidgets.get(a);
        feed.show("chooser", extKeys, new Runnable() { @Override public void run() { for (View v : ext) v.invalidate(); } });
        setOnDismissListener(new OnDismissListener() { @Override public void onDismiss(android.content.DialogInterface d) {
            feed.show("chooser", new java.util.ArrayList<String>(), null);
        } });
        HorizontalScrollView cardScroll = new HorizontalScrollView(a);
        cardScroll.setHorizontalScrollBarEnabled(false);
        cardScroll.addView(row);
        box.addView(cardScroll, new LinearLayout.LayoutParams(-1, -2));

        // Row 2: apps (icon and name).
        if (!apps.isEmpty()) {
            TextView h = text(Lang.t("Apps"), 15, Palette.SUBTEXT, Fonts.SEMIBOLD);
            h.setPadding(px(4), px(14), 0, px(6));
            box.addView(h);
            LinearLayout appRow = new LinearLayout(a);
            for (final AppRepo.Entry e : apps) {
                final String key = "app:" + e.key();
                LinearLayout cell = new LinearLayout(a);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(px(6), px(8), px(6), px(6));
                cell.setBackgroundDrawable(ring(key.equals(selected)));
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                if (e.art != null) iv.setImageBitmap(e.art); else if (e.appIcon != null) iv.setImageDrawable(copy(e.appIcon));
                cell.addView(iv, new LinearLayout.LayoutParams(px(56), px(56)));
                TextView n = text(e.label, 14, Palette.TEXT, Fonts.REGULAR);
                n.setGravity(Gravity.CENTER);
                n.setMaxLines(2);
                n.setPadding(0, px(6), 0, 0);
                cell.addView(n, new LinearLayout.LayoutParams(px(104), -2));
                cell.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                    Chrome.beep(a); dismiss(); pick.onPick(key);
                } });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = px(6);
                appRow.addView(cell, lp);
            }
            HorizontalScrollView appScroll = new HorizontalScrollView(a);
            appScroll.setHorizontalScrollBarEnabled(false);
            appScroll.addView(appRow);
            box.addView(appScroll, new LinearLayout.LayoutParams(-1, -2));
        }

        int w = Math.min(a.getResources().getDisplayMetrics().widthPixels - px(120), px(1240));
        root.addView(box, new FrameLayout.LayoutParams(w, -2, Gravity.CENTER));
        setContentView(root);
    }

    /** Accent border for the current choice, nothing for the rest. */
    private GradientDrawable ring(boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(20 * dp);
        g.setColor(on ? Palette.alpha(Popup.mainColor(), 0x26) : 0);
        if (on) g.setStroke(Math.max(2, Math.round(2 * dp)), Popup.mainColor());
        return g;
    }

    private int px(float v) { return Math.round(v * dp); }

    private TextView text(String s, float size, int color, int face) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Fonts.get(a, face));
        t.setSoundEffectsEnabled(false);
        return t;
    }

    /** Its own copy: the card behind shares the app's icon and moves its bounds while drawing. */
    private static android.graphics.drawable.Drawable copy(android.graphics.drawable.Drawable d) {
        android.graphics.drawable.Drawable.ConstantState cs = d.getConstantState();
        return cs == null ? d : cs.newDrawable().mutate();
    }
}
