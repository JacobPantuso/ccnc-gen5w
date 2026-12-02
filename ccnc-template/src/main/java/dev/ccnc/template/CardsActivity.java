package dev.ccnc.template;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import dev.ccnc.common.Art;
import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.Popup;
import dev.ccnc.common.Themes;

/**
 * A free-form ccNC screen (not a menu): the theme background, the top bar and a row of painted cards. Shows the
 * rules for drawing your own views so user themes apply: colours from Palette read in onDraw, icons from Art.icon
 * (the theme pack's own when it has them), white art inked for light themes (Art.ink), fonts from Fonts.
 */
public final class CardsActivity extends Activity {
    private static final String[][] CARDS = {
            {"Trip", "set_vehicle", "Distance, time and average speed."},
            {"Charging", "set_ev", "Charge limit and departure times."},
            {"Sound", "set_sound", "Volume, tone and chimes."},
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Themes.apply(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        col.addView(Chrome.topBar(this, "Card Screen"));

        LinearLayout row = new LinearLayout(this);
        row.setPadding(64, 38, 64, 0);
        for (String[] c : CARDS) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 440, 1f);
            lp.leftMargin = lp.rightMargin = 12;
            row.addView(new Card(this, c[0], c[1], c[2]), lp);
        }
        col.addView(row);
        setContentView(root);
    }

    /** One card: the theme's card colour, an icon, a title and a sentence. */
    private static final class Card extends android.view.View {
        private final String title, iconName, text;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG),
                icon = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();

        Card(Context c, String title, String icon, String text) {
            super(c);
            this.title = title; this.iconName = icon; this.text = text;
            setClickable(true);
            final String t = title;
            setOnClickListener(new OnClickListener() {
                @Override public void onClick(android.view.View v) {
                    new Popup((Activity) getContext(), t, null)
                            .options(new String[]{"Open", "Pin to Home", "Hide"}, 0, new Popup.Pick() {
                                @Override public void onPick(int i) { }
                            }).show();
                }
            });
        }

        @Override public boolean onTouchEvent(MotionEvent e) { boolean h = super.onTouchEvent(e); invalidate(); return h; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), rad = 28;
            r.set(0, 0, w, h);
            // 1. Background: the theme's card colour (translucent over the wallpaper / gradient).
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Palette.CARD);
            c.drawRoundRect(r, rad, rad, fill);
            if (isPressed()) { fill.setStyle(Paint.Style.FILL); fill.setColor(Palette.PRESS); c.drawRoundRect(r, rad, rad, fill); }
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(2);
            fill.setColor(Palette.BORDER);
            r.inset(1, 1);
            c.drawRoundRect(r, rad, rad, fill);

            // 2. Icon: the theme pack's override or ccNC's own; white art is redrawn dark on light themes.
            Bitmap ic = Art.icon(getContext(), iconName);
            if (ic != null) c.drawBitmap(Art.ink(ic), null, new RectF(40, 40, 130, 130), icon);

            // 3. Text: theme colours and the owner's font, read now (the theme can change while the app runs).
            ink.setTypeface(Fonts.get(getContext(), Fonts.SEMIBOLD));
            ink.setTextSize(40);
            ink.setColor(Palette.TEXT);
            c.drawText(title, 40, 210, ink);
            ink.setTypeface(Fonts.get(getContext(), Fonts.REGULAR));
            ink.setTextSize(28);
            ink.setColor(Palette.SUBTEXT);
            c.drawText(text, 40, 260, ink);

            // 4. Accent: the owner's accent colour, for the one thing that should stand out.
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Palette.ACCENT);
            c.drawRoundRect(new RectF(40, h - 64, 120, h - 56), 4, 4, fill);
        }
    }
}
