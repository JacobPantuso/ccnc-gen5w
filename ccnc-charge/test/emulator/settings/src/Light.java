package com.android.vehiclesettings;

import android.content.*;
import android.util.Log;

/**
 * The light and the stock app that chooses its colour. Every change is logged (tag FakeLight) and answered as the car
 * does. "mute": reports go to the log only. "asleep": the stock app doesn't answer. "empty": the settings table has no rows yet. "refuse": the green isn't taken. A custom colour comes back as the stock app
 * last knew it (1,2,3), not as it was set directly. A custom dual colour (779) comes back as after a restart of the stock
 * app: black in both zones, which the upper one drops. "losetop": the upper zone misses the next dual theme (20774), and
 * the stock app then calls what's left a custom dual colour.
 */
public class Light extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        SharedPreferences p = c.getSharedPreferences("light", 0);
        String a = i.getAction(), w = i.getStringExtra("what");
        int key = p.getInt("key", 20769), bright = p.getInt("bright", 9);
        String rgb = p.getString("rgb", "e9,3e,3e");
        if (a.endsWith("_REQ")) {
            if (p.getBoolean("asleep", false)) return;
            if (a.contains("_SET_")) {
                int v = i.getIntExtra("statusValue", -1);
                if (!(v == 20767 && p.getBoolean("refuse", false))) {
                    key = v;
                    if (v == 779) p.edit().putString("lower", "0,0,0").commit();
                    else if (v == 20774) {
                        p.edit().putString("lower", "7,7,7").commit();
                        if (p.getBoolean("losetop", false)) { key = 779; p.edit().putBoolean("losetop", false).commit(); } else rgb = "0,0,26";
                    } else rgb = v == 772 ? "1,2,3" : "0,0," + Integer.toHexString(v & 0xff);
                }
                Log.i("FakeLight", "colour " + key + " rgb " + rgb);
                p.edit().putInt("key", key).putString("rgb", rgb).commit();
                status(c, p, rgb, bright);
            }
            c.sendBroadcast(new Intent(a.replace("_REQ", "_RES")).putExtra("keyID", 10753).putExtra("type", 678).putExtra("statusValue", key));
            return;
        }
        if (w.equals("set")) {   // the test, or the owner in the stock menu
            SharedPreferences.Editor e = p.edit();
            if (i.hasExtra("key")) e.putInt("key", key = i.getIntExtra("key", 0));
            if (i.hasExtra("bright")) e.putInt("bright", bright = i.getIntExtra("bright", 0));
            if (i.hasExtra("rgb")) e.putString("rgb", rgb = i.getStringExtra("rgb"));
            if (i.hasExtra("lower")) e.putString("lower", i.getStringExtra("lower"));
            for (String f : new String[]{"mute", "refuse", "asleep", "empty", "losetop"}) if (i.hasExtra(f)) e.putBoolean(f, i.getBooleanExtra(f, false));
            e.commit();
            Log.i("FakeLight", "owner colour " + key + " bright " + bright + " rgb " + rgb);
        } else if (w.equals("bright")) {
            if (i.getIntExtra("mode", 0) != 5) { Log.i("FakeLight", "WRONG MODE"); return; }
            p.edit().putInt("bright", bright = i.getIntExtra("v", 0)).commit();
            Log.i("FakeLight", "bright " + bright);
        } else if (w.equals("rgb")) {
            byte[] b = i.getByteArrayExtra("rgb");
            rgb = Integer.toHexString((b[0] & 255) << 8 | b[1] & 255) + "," + Integer.toHexString((b[2] & 255) << 8 | b[3] & 255) + "," + Integer.toHexString((b[4] & 255) << 8 | b[5] & 255);
            if (key == 772 || key == 761 || key == 779) p.edit().putString("rgb", rgb).commit();
            Log.i("FakeLight", "direct rgb " + rgb);
            if (key == 779 && rgb.equals("0,0,26")) p.edit().putInt("key", key = 20774).commit();   // the theme is whole again
        } else if (w.equals("lower")) {
            p.edit().putString("lower", i.getStringExtra("rgb")).commit();
            Log.i("FakeLight", "lower " + i.getStringExtra("rgb"));
        }
        status(c, p, rgb, bright);
    }

    private static void status(Context c, SharedPreferences p, String rgb, int bright) {
        byte[] b = new byte[9];
        String[] v = rgb.split(",");
        for (int i = 0; i < 3; i++) { int x = Integer.parseInt(v[i], 16); b[2 * i] = (byte) (x >> 8); b[2 * i + 1] = (byte) x; }
        b[6] = (byte) bright; b[7] = 1; b[8] = 1;
        StringBuilder s = new StringBuilder("SYS_SML_STATUS_M_RESP: ");
        for (byte x : b) s.append(String.format("0x%02x ", x));
        Log.d("SystemService", s.toString());
        if (!p.getBoolean("mute", false)) c.sendBroadcast(new Intent("com.mobis.intent.action.SML_STATUS_CHANGED").putExtra("com.mobis.intent.extra.SML_STATUS", b));
    }
}
