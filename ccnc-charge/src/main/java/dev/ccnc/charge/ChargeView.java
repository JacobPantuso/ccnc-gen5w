package dev.ccnc.charge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;

import dev.ccnc.common.Charge;
import dev.ccnc.common.ChargePage;

/** {@link ChargePage} on the whole black screen: 720 high, 1920 wide on the 10.25" unit and 1280 on the 8" one. */
final class ChargeView extends View {
    private final ChargePage page;
    private boolean running;

    ChargeView(Context c) {
        super(c);
        page = new ChargePage(c);
        setBackgroundColor(Color.BLACK);
    }

    void run(boolean on) { running = on; if (on) invalidate(); }

    void set(Charge c) { page.set(c); invalidate(); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { page.width(w * 720f / h); }

    @Override protected void onDraw(Canvas c) {
        c.save();
        c.scale(getHeight() / 720f, getHeight() / 720f);
        page.draw(c);
        c.restore();
        if (running) postInvalidateOnAnimation();
    }
}
