package dev.ccnc.radio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;

/** Off-car stand-in so the screen can be previewed and used on an emulator. */
final class DemoBackend implements Radio.Backend {
    private final Radio.State s = new Radio.State();
    private Radio.Listener out;
    private static final int[] FM = {881, 933, 977, 1011, 1039, 1071};
    private static final String[] NAMES = {"CBC 1", "CHUM", "CBC 2", "JAZZ", "KISS", "Q107"};

    DemoBackend(StationArt art) {
        s.live = true;
        s.band = Radio.FM1;
        s.frequency = FM[2];
        s.signal = 4;
        s.signalSeen = true;
        s.stereo = true;
        s.station = "CBC RADIO";
        s.text = "Now playing: Midnight City – M83";
        // Placeholder station logos for some stations (HD Radio logos on the car), the rest show the fallback tile.
        art.put(Radio.KIND_FM, Radio.units(Radio.FM1, FM[2]), logo("CBC", "RADIO 2", 0xFFD32F2F, 0xFF8E0000), null);
        art.put(Radio.KIND_FM, Radio.units(Radio.FM1, FM[5]), logo("Q107", "ROCKS", 0xFF1565C0, 0xFF0D2A5C), null);
        art.put(Radio.KIND_FM, Radio.units(Radio.FM1, FM[4]), logo("KiSS", "92.5", 0xFFE91E63, 0xFF6A0D35), null);
    }

    /** Seeds the demo's favourites the first time (the car starts from the stock radio's list). */
    static void seed(Favorites f) {
        if (f.count() > 0) return;
        for (int i = 0; i < FM.length; i++) f.add(Radio.KIND_FM, Radio.units(Radio.FM1, FM[i]), NAMES[i]);
        f.add(Radio.KIND_AM, 1010, "CFRB");
        f.add(Radio.KIND_SXM, 2, "SiriusXM Hits 1");
        f.add(Radio.KIND_SXM, 26, "Classic Vinyl");
    }

    static Bitmap logo(String a, String b, int c1, int c2) {
        Bitmap bm = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 240, 240, c1, c2, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, 240, 240, p);
        p.setShader(null);
        p.setColor(0xFFFFFFFF);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        p.setTextSize(78);
        c.drawText(a, 120, 130, p);
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        p.setTextSize(30);
        c.drawText(b, 120, 180, p);
        return bm;
    }

    @Override public void start(Radio.Listener l) { out = l; l.onRadio(s); }
    @Override public void stop() { out = null; }

    @Override public void seek(boolean up) {
        int i = 0;
        for (; i < FM.length; i++) if (FM[i] == s.frequency) break;
        i = Math.max(0, Math.min(FM.length - 1, i + (up ? 1 : -1)));
        s.frequency = FM[i];
        s.station = NAMES[i];
        if (out != null) out.onRadio(s);
    }

    @Override public void band(int band) {
        s.band = band;
        s.frequency = Radio.isAm(band) ? 1010 : FM[2];
        s.station = Radio.isAm(band) ? "CFRB" : "CBC RADIO";
        s.text = "";
        if (out != null) out.onRadio(s);
    }

    @Override public void follow(boolean am, long holdMs) { if (am != Radio.isAm(s.band)) band(am ? Radio.AM1 : Radio.FM1); }

    @Override public void selectPreset(Radio.Preset p) {
        if (p.isSxm()) return;
        s.band = p.isAm() ? Radio.AM1 : Radio.FM1;
        s.frequency = Radio.raw(p.isAm(), p.value, p.isAm() ? 0 : FM[0]);
        s.station = p.name;
        if (out != null) out.onRadio(s);
    }

    @Override public void tune(int raw) {
        s.frequency = raw;
        s.station = "";
        s.text = "";
        if (out != null) out.onRadio(s);
    }

    @Override public boolean isDemo() { return true; }
}
