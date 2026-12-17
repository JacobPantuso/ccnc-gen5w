package dev.ccnc.settings;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * A neutral connected-car tile icon (80x80, grey line art like the other Setup tiles): a car seen from the front with
 * two signal arcs. Used for the telematics tile on Kia (Kia Access / Kia Connect), where the Bluelink "B" doesn't
 * belong. Drawn here, so no brand artwork is involved.
 */
final class ConnectedIcon {
    private ConnectedIcon() { }

    static final String NAME = "ccnc:connected_car";

    private static Bitmap cached;

    static synchronized Bitmap bitmap() {
        if (cached != null) return cached;
        Bitmap b = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFD1D1D1);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);

        // body: roof line, windscreen, bonnet and the lower body, front view (fills the tile like the other icons)
        Path car = new Path();
        car.moveTo(6, 64);
        car.lineTo(6, 46);
        car.lineTo(14, 43);
        car.lineTo(22, 26);
        car.lineTo(48, 26);
        car.lineTo(56, 43);
        car.lineTo(64, 46);
        car.lineTo(64, 64);
        car.close();
        c.drawPath(car, p);
        c.drawLine(14, 43, 56, 43, p);                     // bonnet line
        c.drawLine(11, 64, 11, 72, p);                     // wheels
        c.drawLine(59, 64, 59, 72, p);
        Paint f = new Paint(p);
        f.setStyle(Paint.Style.FILL);
        c.drawCircle(17, 54, 3.5f, f);                     // lamps
        c.drawCircle(53, 54, 3.5f, f);

        // signal arcs above the roof, right
        c.drawArc(new RectF(58, 10, 72, 24), -90, 90, false, p);
        c.drawArc(new RectF(52, 4, 78, 30), -90, 90, false, p);
        cached = b;
        return b;
    }
}
