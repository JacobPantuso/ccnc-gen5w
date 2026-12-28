package dev.ccnc.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import dev.ccnc.common.Art;
import dev.ccnc.common.Palette;

/**
 * Icons for other people's apps in the style of ccNC's own ({@link Curated#MOD_ICONS}). A theme pack's icon comes
 * first, then a file in assets/ccnc/&lt;brand&gt;/icons, as for any icon; one that has neither can be drawn here, so it
 * needs no artwork file. Each app's shapes are its own logo, from its author.
 */
final class ModIcons {
    private ModIcons() {}

    /** ccNC's icons are 90 x 90, with about 50 px of line art 2 px wide in the middle. */
    private static final int SIZE = 90;
    /** Kilowatch's own colour, muted to sit with ccNC's tinted icons. Cards darken it on ccNC's light themes, as they do those. */
    private static final int TEAL = 0xFF6CA6AF;

    private static Bitmap kilowatch;
    private static int kilowatchInk;

    /** The icon called {@code name}; null when there's none, and the app keeps its own. */
    static Bitmap icon(Context c, String name) {
        Bitmap b = Art.icon(c, name);
        return b == null && "kilowatch".equals(name) ? kilowatch() : b;
    }

    private static synchronized Bitmap kilowatch() {
        // With a theme pack's icons on, cards draw every icon as it is: on a light pack, its text colour is sure to show.
        int ink = Palette.ICONS != null && Palette.LIGHT ? Palette.TEXT : TEAL;
        if (kilowatch == null || kilowatchInk != ink) { kilowatch = drawKilowatch(ink); kilowatchInk = ink; }
        return kilowatch;
    }

    /** Kilowatch (github.com/zpoon/gen5w-kilowatch): a ring three quarters round, from the top, and a bolt in it. */
    private static Bitmap drawKilowatch(int ink) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.2f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(ink);
        float mid = SIZE / 2f;
        c.drawArc(new android.graphics.RectF(mid - 25, mid - 25, mid + 25, mid + 25), -90, 270, false, p);
        float[] bolt = {1.86f, -14.61f, -10.57f, 2.18f, -1.55f, 2.18f, -3.41f, 14.61f, 10.57f, -2.48f, 1.55f, -2.48f};
        Path z = new Path();
        z.moveTo(mid + bolt[0], mid + bolt[1]);
        for (int i = 2; i < bolt.length; i += 2) z.lineTo(mid + bolt[i], mid + bolt[i + 1]);
        z.close();
        c.drawPath(z, p);
        return b;
    }
}
