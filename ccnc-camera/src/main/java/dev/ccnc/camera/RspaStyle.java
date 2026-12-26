package dev.ccnc.camera;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.util.WeakHashMap;

import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;

/**
 * ccNC's look for stock's parking-assist screens (Rspa): the chrome only. Stock's view keeps setting its own pictures as
 * it changes screens, so this runs before every frame and puts ccNC's back wherever stock put one of its own:
 *   - the screen backgrounds (left panel, right sub view): ccNC Camera's dark gradient; left see-through where stock
 *     leaves it see-through (the camera picture behind, views 26 / 27).
 *   - the title plate: hidden; title, guidance and button text in ccNC's fonts.
 *   - Cancel, Back, the popup and sub-view buttons: ccNC Camera's text buttons (dark outlined box, accent while pressed),
 *     Back with ccNC Camera's back icon.
 *   - the two instruction cards (Remote / Smart Parking) and the help popup: ccNC cards.
 * Unchanged: every picture with meaning (cars, parking slots, STOP, doors, warnings) and all text and colours of text.
 */
final class RspaStyle implements ViewTreeObserver.OnPreDrawListener {
    private static final int[] BG = {0xFF0B1117, 0xFF101922, 0xFF15212C, 0xFF0A1016};   // ccNC's dark gradient
    private static final int CARD = 0xFF17222D, CARD_LINE = 0x4DFFFFFF, BUTTON = 0x14FFFFFF;

    private final Context c;
    private final View root;
    private final Context sc;
    private final WeakHashMap<View, Drawable> mine = new WeakHashMap<View, Drawable>();
    private final View panel, sub, plate, title, cancel, back, popup, popL, popR, subClose, cardR, cardS, info;
    private final Typeface regular, semibold;

    RspaStyle(Context c, Context sc, View root) {
        this.c = c;
        this.sc = sc;
        this.root = root;
        panel = find("rspa_layout");
        sub = find("rspa_sub_view_layout");
        plate = find("rspa_mode_txt_bg");
        title = find("rspa_mode_txt");
        cancel = find("rspa_cancel_btn");
        back = find("rspa_back_btn");
        popup = find("rspa_guide_popup_layout");
        popL = find("rspa_popup_left_btn");
        popR = find("rspa_popup_right_btn");
        subClose = find("rspa_sub_view_guide_close_ly");
        cardR = find("rspa_instruction_remote_park_ly");
        cardS = find("rspa_instruction_smart_park_ly");
        info = find("rspa_info_txt");
        regular = Fonts.get(c, Fonts.REGULAR);
        semibold = Fonts.get(c, Fonts.SEMIBOLD);
        if (plate != null) plate.setAlpha(0f);   // stock only ever changes its picture and visibility
        root.getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override public boolean onPreDraw() {
        try {
            restyle();
        } catch (Throwable ignored) { }   // never stop a frame
        return true;
    }

    private void restyle() {
        screen(panel);
        screen(sub);
        button(cancel, null);
        button(back, "cam_ic_back_n");
        button(popL, null);
        button(popR, null);
        button(subClose, null);
        card(cardR);
        card(cardS);
        if (popup != null) put(popup, round(CARD, 24, CARD_LINE));
        if (info != null) put(info, round(0x99000000, 28, 0));
        fonts(root);
    }

    /** A screen background: ccNC's gradient where stock draws one; see-through stays see-through. */
    private void screen(View v) {
        if (v == null || v.getBackground() == null) return;
        put(v, new GradientDrawable(GradientDrawable.Orientation.TL_BR, BG));
    }

    private void button(View v, String icon) {
        if (v == null || v.getBackground() == null || v.getBackground() == mine.get(v)) return;
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] { android.R.attr.state_pressed }, round(Palette.ACCENT, 16, 0));
        s.addState(new int[] { -android.R.attr.state_enabled }, round(0x0AFFFFFF, 16, 0x26FFFFFF));
        s.addState(new int[0], round(BUTTON, 16, CARD_LINE));
        Drawable d = s;
        Bitmap b = icon == null ? null : CamButton.art(c, icon);
        if (b != null) {
            BitmapDrawable i = new BitmapDrawable(c.getResources(), b);
            i.setGravity(Gravity.CENTER);
            d = new LayerDrawable(new Drawable[] { s, i });
        }
        put(v, d);
        if (v instanceof TextView) ((TextView) v).setTextColor(Palette.TEXT);
    }

    /** The instruction cards: ccNC cards, accent outline when selected, accent while pressed. */
    private void card(View v) {
        if (v == null || v.getBackground() == null || v.getBackground() == mine.get(v)) return;
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] { android.R.attr.state_pressed }, round(Palette.alpha(Palette.ACCENT, 0x66), 24, Palette.ACCENT));
        s.addState(new int[] { android.R.attr.state_selected }, round(CARD, 24, Palette.ACCENT));
        s.addState(new int[] { -android.R.attr.state_enabled }, round(0x800F161D, 24, 0x1FFFFFFF));
        s.addState(new int[0], round(CARD, 24, CARD_LINE));
        put(v, s);
    }

    private void put(View v, Drawable d) {
        Drawable cur = v.getBackground();
        if (cur != null && cur == mine.get(v)) return;
        mine.put(v, d);
        v.setBackgroundDrawable(d);
    }

    private void fonts(View v) {
        if (v instanceof TextView) {
            Typeface want = v == title ? semibold : regular;
            TextView t = (TextView) v;
            if (want != null && t.getTypeface() != want) t.setTypeface(want);
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) fonts(g.getChildAt(i));
        }
    }

    private View find(String name) {
        int id = sc.getResources().getIdentifier(name, "id", "com.hkmc.system.app.rearcamera");
        return id == 0 ? null : root.findViewById(id);
    }

    private static GradientDrawable round(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(2, stroke);
        return g;
    }
}
