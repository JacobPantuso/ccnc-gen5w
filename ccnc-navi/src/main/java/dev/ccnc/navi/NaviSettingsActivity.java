package dev.ccnc.navi;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.io.File;

import dev.ccnc.common.Bg;
import dev.ccnc.common.Chrome;
import dev.ccnc.common.DevMenu;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.Palette;
import dev.ccnc.common.SystemChanges;

/**
 * ccNC Navigation's settings: voice guidance (the engine's own message service, with the values its voice recognition
 * uses), ccNC's map bar and the navigation bridge. The engine's other settings stay in its own screen.
 */
public final class NaviSettingsActivity extends Activity {
    private static final String TOKEN = "com.mnsoft.navi.IInterfaceService";
    private static final int MESSAGE = 4, GUIDANCE = 2, GET_MUTE = 0x1605351, ON = 1, OFF = 2;
    private static final String ON_FILE = "/data/ccnc/navibridge/on";

    private final Handler handler = new Handler();
    private IBinder navi;
    private boolean bound, busy;
    /** Null while the engine can't be asked. */
    private Boolean guidance;
    private Rows rows;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) { navi = b; read(); }
        @Override public void onServiceDisconnected(ComponentName n) { navi = null; guidance = null; rows.invalidate(); }
    };

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        dev.ccnc.common.Themes.apply(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(new Bg(this), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        content.addView(Chrome.topBar(this, "Navigation Settings"));
        rows = new Rows(this);
        content.addView(rows, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    @Override protected void onStart() {
        super.onStart();
        try { bound = bindService(new Intent().setClassName(StockNavi.PKG, StockNavi.PKG + ".InterfaceService"), conn, 0); }
        catch (Throwable t) { Log.w(StockNavi.TAG, "settings: " + t); }
    }

    @Override protected void onStop() {
        if (bound) try { unbindService(conn); } catch (Throwable ignored) { }
        bound = false;
        navi = null;
        handler.removeCallbacksAndMessages(null);
        super.onStop();
    }

    private void read() {
        Boolean muted = message(GET_MUTE, 0);
        guidance = muted == null ? null : (Boolean) !muted;
        rows.invalidate();
    }

    /** sendMessageNavi(type, false, value, 0, 0, "", "", "", ""); null when it can't be sent. */
    private Boolean message(int type, int value) {
        if (navi == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(TOKEN);
            for (int i : new int[]{type, 0, value, 0, 0}) d.writeInt(i);
            for (int i = 0; i < 4; i++) d.writeString("");
            if (!navi.transact(MESSAGE, d, r, 0)) return null;
            r.readException();
            return r.readInt() != 0;
        } catch (Throwable t) { Log.w(StockNavi.TAG, "message: " + t); return null; }
        finally { d.recycle(); r.recycle(); }
    }

    private void setGuidance(boolean on) {
        Log.i(StockNavi.TAG, "guidance " + (on ? "on" : "off") + ": " + message(GUIDANCE, on ? ON : OFF));
        guidance = on;
        handler.postDelayed(new Runnable() { @Override public void run() { read(); } }, 800);   // what the engine made of it
    }

    /** A switch that needs root; done off the main thread, one at a time. */
    private void root(final boolean mapBar, final boolean on) {
        if (busy) return;
        busy = true;
        rows.invalidate();
        new Thread(new Runnable() { @Override public void run() {
            final String err;
            if (mapBar) err = SystemChanges.set(SystemChanges.step("mapbar"), on);
            else {
                String r = DevMenu.root(on ? "mkdir -p /data/ccnc/navibridge && chmod 755 /data/ccnc/navibridge && echo on > " + ON_FILE + " && chmod 644 " + ON_FILE
                        + " && rm -f /data/ccnc/livepatch/navibridge; nemesis service start ccnc.gen5w/navibridge >/dev/null 2>&1; true"
                        : "rm -f " + ON_FILE + "; kill $(cat /data/ccnc/navibridge/bridge.pid) 2>/dev/null; true", 20000);
                err = r.startsWith("Ran through") ? null : r;
            }
            runOnUiThread(new Runnable() { @Override public void run() {
                busy = false;
                if (err != null && !isFinishing()) dev.ccnc.common.Notice.warn(NaviSettingsActivity.this, "Couldn't change the setting.");
                if (err != null) Log.w(StockNavi.TAG, "settings: " + err);
                rows.invalidate();
            } });
        } }, "ccncNaviSet").start();
    }

    private final class Rows extends Board {
        Rows(Context c) { super(c); }

        @Override protected void paint(Canvas c) {
            float t = 24;
            t = row(c, t, "Voice Guidance", guidance, guidance == null ? null : new Runnable() { @Override public void run() { setGuidance(!guidance); } });
            final boolean bar = SystemChanges.mapBarOn(getContext()), bridge = new File(ON_FILE).exists();
            t = row(c, t, "ccNC Map Bar", bar, busy ? null : new Runnable() { @Override public void run() { root(true, !bar); } });
            t = row(c, t, "Search Results in ccNC", bridge, busy ? null : new Runnable() { @Override public void run() { root(false, !bridge); } });
            row(c, t, "More Map Settings", null, new Runnable() { @Override public void run() { StockNavi.openMap(NaviSettingsActivity.this, "ACTION_NAVI_SETUP"); } });
        }

        /** A row with a switch (on != null) or just a tap; no tap = dimmed. */
        private float row(Canvas c, float t, String label, Boolean on, Runnable tap) {
            float l = 60, w = W() - 120, h = 100;
            int b = box(l, t, w, h, tap, null);
            card(c, l, t, w, h, 20, tap != null && isDown(b), Palette.CARD);
            txtMid(c, label, l + 32, t + h / 2f, 30, tap == null ? Palette.SUBTEXT : Palette.TEXT, Fonts.SEMIBOLD, Paint.Align.LEFT, w - 200);
            if (on != null) {
                float sw = 92, sh = 48, sx = l + w - sw - 32, sy = t + (h - sh) / 2f;
                r.set(X(sx), X(sy), X(sx + sw), X(sy + sh));
                fill.setColor(on ? Palette.ACCENT : Palette.alpha(Palette.TEXT, 0x44));
                c.drawRoundRect(r, X(sh / 2), X(sh / 2), fill);
                fill.setColor(0xFFFFFFFF);
                c.drawCircle(X(on ? sx + sw - sh / 2 : sx + sh / 2), X(sy + sh / 2), X(sh / 2 - 5), fill);
            }
            return t + h + 16;
        }
    }
}
