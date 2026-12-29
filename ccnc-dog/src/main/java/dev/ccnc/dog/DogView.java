package dev.ccnc.dog;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import dev.ccnc.common.Chrome;
import dev.ccnc.common.Fonts;
import dev.ccnc.common.TempUnit;

/** Every Dog Mode screen, drawn on a 1920 x 720 design. The dog on the left, the message, a line, one big value. */
final class DogView extends View {
    private static final int SOFT = 0xFFDBE8EE, YELLOW = 0xFFFFD166, ACCENT = 0xFF00AAD2, INK = 0xFF04161C, BUTTON = 0xFF23424F;
    /** Temperature codes: half degrees above 14 °C, 17 to 27 °C. */
    private static final int MIN = 6, MAX = 26, USUAL = 14;
    private static final int NAP_AFTER_S = 600;
    /** Stopped for this long in all, the end screen says so in yellow with the worried dog. Shorter stops are only told. */
    private static final int LONG_STOP_S = 60;

    private final MainActivity a;
    private final Car car;
    private final String preview;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF start = new RectF(700, 540, 1250, 648), close = new RectF(1770, 40, 1870, 140),
            minus = new RectF(1390, 540, 1590, 648), plus = new RectF(1614, 540, 1814, 648), side = new RectF(1390, 440, 1650, 528);
    private final boolean fahrenheit;
    /** Light behind the dog, before and after a run. */
    private android.graphics.RadialGradient glow;
    private boolean shown;
    private String screen = "start", arg = "";
    private long read, startedAt, overAt;
    private int code, soc = Car.UNKNOWN;
    private boolean ready;
    private Boolean parked;
    private final Runnable tick = new Runnable() { @Override public void run() { invalidate(); } };
    /** The dog on screen: a still picture, or the frames of a loop. */
    private String dogName;
    private Bitmap[] dog = new Bitmap[0];
    private int fps = 1;

    DogView(MainActivity a, String preview) {
        super(a);
        this.a = a;
        this.preview = preview;
        car = new Car(a);
        code = Math.max(MIN, Math.min(MAX, MainActivity.prefs(a).getInt("code", USUAL)));
        Boolean f = TempUnit.fahrenheit(a);
        fahrenheit = f != null && f;
    }

    void show(boolean on) {
        shown = on; read = 0; overAt = 0;
        if (on) { invalidate(); return; }
        removeCallbacks(tick);
        for (Bitmap b : dog) if (b != null) b.recycle();
        dog = new Bitmap[0]; dogName = null;
    }

    // ---- what to show ----

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        glow = new android.graphics.RadialGradient(w * 0.18f, h * 0.5f, w * 0.42f, 0xFF25697F, 0xFF0F2630, android.graphics.Shader.TileMode.CLAMP);
    }

    private void poll() {
        long now = SystemClock.elapsedRealtime();
        if (read != 0 && now - read < 400) return;
        read = now;
        if (preview != null) {
            String[] f = preview.split(" ", 2);
            screen = f[0]; arg = f.length > 1 ? f[1] : "";
            car.ev = true;
            String[] g = arg.split(" ");   // "start 18", "start 76 drive", "start 76 off"
            soc = !screen.equals("start") || arg.length() == 0 ? 152 : num(g[0]) * 2; ready = screen.equals("start") && (g.length < 2 || !g[1].equals("off")); parked = g.length < 2;
            return;
        }
        String[] s = a.status(car);
        if (s != null) {
            if (startedAt != 0 && (s[0].equals("over") || s[0].equals("failed")) && now - startedAt < 1500) return;   // the last run's, not this one's
            startedAt = 0;
            screen = s[0]; arg = s[1];
            ready = car.ready();
            soc = car.soc();
            if (!screen.equals("over")) overAt = 0;
            else if (overAt == 0) overAt = now;
            else if (arg.startsWith("back") && now - overAt > 60000) leave();
            return;
        }
        if (startedAt != 0) {
            if (now - startedAt < 15000) { screen = "starting"; return; }
            startedAt = 0;
            a.couldNotStart();
        }
        screen = "start"; arg = "";
        soc = car.soc();
        ready = car.ready();
        parked = car.parked();
    }

    private boolean canStart() { return car.ev && ready && Boolean.TRUE.equals(parked) && soc >= Car.MIN_SOC; }

    private void leave() { a.seen(); a.finish(); }

    /** The red end screen stays while the car is off: the dog can reach the button. */
    private boolean closable() { return screen.equals("over") || screen.equals("stuck") || screen.equals("failed") && ready; }

    void back() {
        if (screen.equals("start")) a.finish();
        else if (closable()) leave();
        else if (screen.equals("leave") || screen.equals("locking")) a.cancel();
        // while the climate runs nothing on the screen ends it: the dog can reach it
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        float k = getWidth() / 1920f, x = e.getX() / k, y = (e.getY() - (getHeight() - 720 * k) / 2) / k;
        if (screen.equals("start")) {
            if (minus.contains(x, y)) step(-1);
            else if (plus.contains(x, y)) step(1);
            else if (close.contains(x, y)) { Chrome.beep(a); back(); }
            else if (start.contains(x, y) && canStart()) {
                Chrome.beep(a);
                startedAt = SystemClock.elapsedRealtime();
                screen = "starting";
                a.begin(code, new Runnable() { @Override public void run() { startedAt = 0; read = 0; a.couldNotStart(); } });
            }
        } else if ((screen.equals("leave") || screen.equals("stuck") ? side : start).contains(x, y) && (screen.equals("leave") || closable())) {
            Chrome.beep(a);
            back();
        }
        invalidate();
        return true;
    }

    private void step(int by) {
        int c = code;
        if (fahrenheit) c = code(f(code) + by); else c += by;
        if (c < MIN || c > MAX) return;
        Chrome.beep(a);
        code = c;
        MainActivity.prefs(a).edit().putInt("code", code).commit();
    }

    /** A code in whole °F, and the code nearest to a °F temperature. */
    static int f(int code) { return Math.round((14 + code / 2f) * 9 / 5 + 32); }
    static int code(int f) { return Math.round(((f - 32) * 5 / 9f - 14) * 2); }

    private String temp() {
        return fahrenheit ? f(code) + "°" : (14 + code / 2) + (code % 2 == 0 ? "" : ".5") + "°";
    }

    // ---- drawing ----

    @Override protected void onDraw(Canvas c) {
        poll();
        boolean check = screen.equals("check"), run = check || screen.equals("run"), wrong = screen.equals("stopped") || screen.equals("lost") || screen.equals("stuck") || screen.equals("failed");
        String[] f = arg.split(" ");
        boolean nap = run && num(f[0]) >= NAP_AFTER_S;
        c.drawColor(wrong ? 0xFF8C2418 : run ? 0xFF0F3A48 : 0xFF0F2630);
        float k = getWidth() / 1920f;
        if (!run && !wrong) { p.setShader(glow); c.drawPaint(p); p.setShader(null); }
        c.save();
        c.translate(0, (getHeight() - 720 * k) / 2);
        c.scale(k, k);
        boolean stopped = arg.startsWith("back") && f.length > 3 && num(f[3]) >= LONG_STOP_S;   // it had stopped for a while
        dog(c, wrong || stopped ? "dog_hot" : nap ? "sleep" : run || screen.equals("wait") || screen.equals("start") ? "pant" : "dog_happy");
        if (screen.equals("start")) startScreen(c);
        else if (screen.equals("starting")) text(c, "Starting\nDog Mode", 700, 330, 104, Fonts.BOLD, Color.WHITE);
        else if (screen.equals("leave")) {
            text(c, "First,\nleave the\nvehicle", 700, 200, 104, Fonts.BOLD, Color.WHITE);
            text(c, "Switch it off and get out.\nThen the doors will lock.", 700, 550, 44, Fonts.REGULAR, SOFT);
            line(c);
            text(c, "You must take both", 1390, 210, 40, Fonts.BOLD, YELLOW);
            text(c, "Your Phone", 1390, 280, 44, Fonts.SEMIBOLD, Color.WHITE);
            text(c, "Your Key", 1390, 345, 44, Fonts.SEMIBOLD, Color.WHITE);
            text(c, "Unlock with the key fob\nwhen you’re back.", 1390, 385, 30, Fonts.REGULAR, SOFT);
            button(c, side, "Cancel", BUTTON, Color.WHITE);
        } else if (screen.equals("locking")) {
            boolean counting = num(arg) > 0;
            text(c, "Locking in", 700, 300, 104, Fonts.BOLD, Color.WHITE);
            text(c, "Got your phone and key?\nIf not, open a door to stop.", 700, 410, 44, Fonts.REGULAR, SOFT);
            line(c);
            if (counting) text(c, arg, 1470, 440, 260, Fonts.SEMIBOLD, Color.WHITE);
            else text(c, "Locking…", 1390, 380, 64, Fonts.BOLD, Color.WHITE);
        } else if (screen.equals("wait")) {
            text(c, "Starting\nthe climate", 700, 300, 104, Fonts.BOLD, Color.WHITE);
            text(c, "Please wait until it’s running.", 700, 520, 44, Fonts.REGULAR, SOFT);
        } else if (run) {
            text(c, "My human\nwill be\nright back", 700, 200, 104, Fonts.BOLD, Color.WHITE);
            text(c, "Please don’t worry.", 700, 550, 44, Fonts.REGULAR, SOFT);
            line(c);
            // "check": the car is being unlocked, or the climate's power use has been 0 for longer than usual: don't say it's running
            text(c, check ? "Climate is\nset to" : "Climate is running\nand is set to", 1390, 204, 44, Fonts.REGULAR, SOFT);
            text(c, temp(), 1380, 510, code % 2 == 0 || fahrenheit ? 230 : 170, Fonts.SEMIBOLD, Color.WHITE);
        } else if (screen.equals("over") || screen.equals("failed") || screen.equals("ending")) {
            endScreen(c, f, wrong);
        } else if (screen.equals("stuck")) {
            text(c, "Climate may\nstill be on", 700, 300, 104, Fonts.BOLD, Color.WHITE);
            text(c, "Switch the vehicle on, then off.", 700, 520, 44, Fonts.REGULAR, Color.WHITE);
            button(c, side, "Close", BUTTON, Color.WHITE);
        } else {   // stopped, lost
            text(c, "Please help me,\nI may be too\nhot or cold", 700, 200, 104, Fonts.BOLD, Color.WHITE);
            text(c, screen.equals("stopped") ? dev.ccnc.common.Lang.f("The climate stopped at {}.", clock(arg)) : "The climate may have stopped.", 700, 560, 44, Fonts.BOLD, Color.WHITE);
        }
        c.restore();
        removeCallbacks(tick);
        if (shown) postDelayed(tick, dog.length > 1 ? 1000 / fps : 250);
    }

    private void startScreen(Canvas c) {
        boolean low = soc >= 0 && soc < Car.MIN_SOC;
        text(c, "Dog Mode", 700, 116, 40, Fonts.BOLD, ACCENT);
        dev.ccnc.common.Chip.draw(c, dev.ccnc.common.Chip.EXPERIMENTAL, 700 + p.measureText(dev.ccnc.common.Lang.part("Dog Mode")) + 20, 103, 20, 260, Fonts.get(a, Fonts.SEMIBOLD), ACCENT);
        if (soc >= 0) battery(c, 1744, 104, soc / 2, low ? YELLOW : SOFT);
        text(c, "I’ll wait\nright here", 700, 234, 96, Fonts.BOLD, Color.WHITE);
        text(c, "The climate stays on for me.\nTake your phone and key.", 700, 430, 40, Fonts.REGULAR, SOFT);
        // What's in the way is said in the button's place, one thing at a time.
        String why = !ready ? "Turn the Car On to Start" : parked == null ? "Gear Not Available" : !parked ? "Shift to P to Start" : low ? "Charge to 20% to Start"
                : soc < 0 ? "Battery Level Not Available" : null;
        if (why == null) button(c, start, "Start Dog Mode", ACCENT, INK);
        else button(c, start, why, 0xFF1B3540, YELLOW);
        // close
        p.setColor(BUTTON);
        c.drawOval(new RectF(close.left + 10, close.top + 10, close.right - 10, close.bottom - 10), p);
        p.setColor(Color.WHITE); p.setStrokeWidth(5); p.setStrokeCap(Paint.Cap.ROUND);
        float x = close.centerX(), y = close.centerY();
        c.drawLine(x - 12, y - 12, x + 12, y + 12, p);
        c.drawLine(x - 12, y + 12, x + 12, y - 12, p);

        line(c);
        middle(c, "Climate", 1602, 204, 40, Fonts.REGULAR, SOFT);
        middle(c, temp(), 1616, 446, code % 2 == 0 || fahrenheit ? 230 : 170, Fonts.SEMIBOLD, Color.WHITE);
        button(c, minus, "−", BUTTON, code > MIN ? Color.WHITE : 0xFF6B8490, 64);
        button(c, plus, "+", BUTTON, code < MAX ? Color.WHITE : 0xFF6B8490, 64);
    }

    /** The end: "back <seconds it ran> <battery used, %> <seconds it had stopped> <stops> <first stop, 14:05>", or why Dog Mode is off. */
    private void endScreen(Canvas c, String[] f, boolean red) {
        boolean back = f[0].equals("back"), ending = screen.equals("ending");
        int ran = back && f.length > 1 ? num(f[1]) : 0, used = f.length > 2 ? num(f[2]) : 0, off = f.length > 3 ? num(f[3]) : 0, stops = f.length > 4 ? num(f[4]) : 0;
        text(c, "Dog Mode", 700, 116, 40, Fonts.BOLD, red ? Color.WHITE : ACCENT);
        if (soc >= 0) battery(c, 1250, 116, soc / 2, red ? Color.WHITE : SOFT);
        text(c, back ? "Welcome\nback!" : "Dog Mode\nis off", 700, 234, 96, Fonts.BOLD, Color.WHITE);
        if (!back) text(c, wrap(dev.ccnc.common.Lang.part(arg), 40, 560), 700, 430, 40, Fonts.REGULAR, red ? Color.WHITE : SOFT);
        else if (ran < 1) text(c, off < LONG_STOP_S ? "The climate hadn’t started yet." : "The climate didn’t start.", 700, 430, 40,
                off < LONG_STOP_S ? Fonts.REGULAR : Fonts.BOLD, off < LONG_STOP_S ? SOFT : YELLOW);
        else if (stops > 0) {
            boolean lng = off >= LONG_STOP_S;
            String time = off < 60 ? dev.ccnc.common.Lang.f("{} sec", Math.max(1, off)) : Math.round(off / 60f) + " min";
            text(c, (stops == 1 ? dev.ccnc.common.Lang.f("The climate stopped at\n{} for {}.", f.length > 5 ? clock(f[5]) : "", time) : dev.ccnc.common.Lang.f("The climate stopped\n{} times, for {} in all.", stops, time)),
                    700, 430, 40, lng ? Fonts.BOLD : Fonts.REGULAR, lng ? YELLOW : SOFT);
        } else text(c, dev.ccnc.common.Lang.f("The climate ran until now.\nIt used {}% of the battery.", used < 1 ? "under 1" : used), 700, 430, 40, Fonts.REGULAR, SOFT);
        if (closable()) button(c, start, "Close", red ? Color.WHITE : ACCENT, INK);
        else button(c, start, ending ? "Turning the Climate Off…" : "Switch the Vehicle On to Close", red ? 0xFF6E1B12 : 0xFF1B3540, red ? Color.WHITE : SOFT);
        line(c);
        if (ran > 0) {
            int m = Math.max(1, ran / 60);
            middle(c, "Climate ran for", 1602, 204, 40, Fonts.REGULAR, SOFT);
            middle(c, m < 60 ? "" + m : m / 60 + ":" + (m % 60 < 10 ? "0" : "") + m % 60, 1602, 446, m < 60 ? 230 : m < 600 ? 180 : 150, Fonts.SEMIBOLD, Color.WHITE);
            middle(c, m == 1 ? "minute" : m < 60 ? "minutes" : "hours", 1602, 520, 44, Fonts.REGULAR, SOFT);
        } else {
            middle(c, "Climate", 1602, 204, 40, Fonts.REGULAR, red ? Color.WHITE : SOFT);
            middle(c, temp(), 1616, 446, code % 2 == 0 || fahrenheit ? 230 : 170, Fonts.SEMIBOLD, red ? 0x80FFFFFF : 0xFF6B8490);
            middle(c, "Not started", 1602, 520, 44, Fonts.REGULAR, red ? Color.WHITE : SOFT);
        }
    }

    /** A battery and its level, ending at x. */
    private void battery(Canvas c, float x, float y, int percent, int color) {
        String s = percent + "%";
        p.setTypeface(Fonts.get(a, Fonts.SEMIBOLD)); p.setTextSize(36); p.setColor(color);
        x -= p.measureText(s);
        c.drawText(s, x, y, p);
        x -= 74;
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4);
        c.drawRoundRect(new RectF(x, y - 28, x + 52, y), 7, 7, p);
        p.setStyle(Paint.Style.FILL);
        c.drawRect(x + 55, y - 19, x + 60, y - 9, p);
        c.drawRect(x + 7, y - 21, x + 7 + 38 * percent / 100f, y - 7, p);
    }

    private void middle(Canvas c, String s, float x, float y, float size, int font, int color) {
        s = dev.ccnc.common.Lang.part(s);
        p.setTypeface(Fonts.get(a, font)); p.setTextSize(size); p.setColor(color);
        size = fit(s, size, 2 * (x - 1330));
        c.drawText(s, x - p.measureText(s) / 2, y, p);
    }

    private void text(Canvas c, String s, float x, float y, float size, int font, int color) {
        s = dev.ccnc.common.Lang.part(s);
        p.setTypeface(Fonts.get(a, font)); p.setTextSize(size); p.setColor(color);
        size = fit(s, size, (x < 1300 ? 1300 : 1880) - x);
        for (String l : s.split("\n")) { c.drawText(l, x, y, p); y += size * 1.14f; }
    }

    /** Spanish and French run longer: the size at which the widest line of {@code s} stays within {@code w}, set on the paint. */
    private float fit(String s, float size, float w) {
        if (!dev.ccnc.common.Lang.french() && !dev.ccnc.common.Lang.spanish()) return size;
        float widest = 1;
        for (String l : s.split("\n")) widest = Math.max(widest, p.measureText(l));
        if (widest > w) { size *= w / widest; p.setTextSize(size); }
        return size;
    }

    /** The script's reasons vary in length: broken into lines no wider than w. */
    private String wrap(String s, float size, float w) {
        p.setTypeface(Fonts.get(a, Fonts.REGULAR)); p.setTextSize(size);
        String out = "", l = "";
        for (String word : s.split(" ")) {
            String t = l.length() == 0 ? word : l + " " + word;
            if (l.length() > 0 && p.measureText(t) > w) { out += l + "\n"; l = word; } else l = t;
        }
        return out + l;
    }

    private void button(Canvas c, RectF r, String s, int bg, int fg) { button(c, r, s, bg, fg, 38); }

    private void button(Canvas c, RectF r, String s, int bg, int fg, float size) {
        s = dev.ccnc.common.Lang.part(s);
        p.setColor(bg);
        c.drawRoundRect(r, 24, 24, p);
        p.setTypeface(Fonts.get(a, Fonts.BOLD)); p.setTextSize(size); p.setColor(fg);
        size = Math.min(size, size * (r.width() - 40) / p.measureText(s));
        p.setTextSize(size);
        c.drawText(s, r.centerX() - p.measureText(s) / 2, r.centerY() + size * 0.35f, p);
    }

    private void line(Canvas c) { p.setColor(0xFF3B6472); c.drawRect(1310, 180, 1312, 540, p); }

    /** The dog: loads its pictures when it changes (one loop is about 27 MB, so only the one on screen is kept). */
    private void dog(Canvas c, String name) {
        if (!name.equals(dogName)) {
            dogName = name;
            fps = name.equals("pant") ? 12 : 10;
            int n = name.equals("pant") ? 24 : name.equals("sleep") ? 30 : 1;
            for (Bitmap b : dog) if (b != null) b.recycle();
            dog = new Bitmap[n];
        }
        int i = dog.length == 1 ? 0 : (int) (SystemClock.uptimeMillis() * fps / 1000 % dog.length);
        if (dog[i] == null) {
            String res = dog.length == 1 ? name : name + (i < 10 ? "_0" : "_") + i;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            dog[i] = BitmapFactory.decodeResource(getResources(), getResources().getIdentifier(res, "drawable", a.getPackageName()), o);
        }
        if (dog[i] == null) return;
        p.setColor(Color.WHITE);
        c.drawBitmap(dog[i], name.equals("sleep") ? 70 : 90, name.equals("sleep") ? 170 : 96, p);
    }

    private static int num(String s) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return -1; } }

    /** "14:05" as this unit writes times. */
    private String clock(String hm) {
        String[] f = hm.split(":");
        if (f.length != 2 || android.text.format.DateFormat.is24HourFormat(a)) return hm;
        int h = num(f[0]);
        return (h % 12 == 0 ? 12 : h % 12) + ":" + f[1] + (h < 12 ? " AM" : " PM");
    }
}
