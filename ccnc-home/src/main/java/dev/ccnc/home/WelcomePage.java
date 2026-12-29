package dev.ccnc.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * First home page, like ccNC's widget page: a greeting, the time and date large on the
 * left, and two cards on the right. Each card shows what the owner chose (long-press a card):
 *   weather       the weather
 *   phone         the connected phone and what it is playing (CarPlay / Android Auto / Bluetooth)
 *   ev            battery level and range; while charging, time to the charge limit
 *   trip          distance, drive time and battery used since the car was started
 *   dynamic       whichever of those matters now ({@link #shown}): charging, then the phone's music, then the
 *                 weather, the trip, the battery. Never what the other card already shows; one per page.
 *   app:<key>     any app: its icon and name
 *   ext/<pkg>/<id> another app's widget (ExtWidgets)
 * Default: weather, phone. Tapping a card opens it; the app cards follow on the next pages.
 */
final class WelcomePage extends View {

    interface Listener {
        void onSlotTapped(int slot, String kind);
        void onSlotLongPressed(int slot);
    }

    /** What each card shows (see the class comment). */
    final String[] slots = {"weather", "phone"};
    // EV card
    private int evSoc = -1, evRange = -1;
    private boolean evKm = true;
    /** Charging now, minutes left (-1 unknown) and the charge limit in % (-1 unknown). */
    private boolean evCharging;
    private int evRemMin = -1, evLimit = -1;
    // Trip card: since the car was started. Distance in the car's unit (-1 unknown), drive minutes, battery % used (-1 unknown).
    private int tripDist = -1, tripMin = -1, tripSocUsed = -1;
    private boolean tripKm = true;
    private Week.Summary week;   // the Weekly Trips card; null until the first refresh
    private final Paint weekBar = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** The phone's track is playing (not only paused on screen): the Dynamic card shows it. */
    private boolean npPlaying;
    // App cards
    private final Bitmap[] appArt = new Bitmap[2];
    private final AppRepo.Entry[] app = new AppRepo.Entry[2];
    private final Drawable[] appIcon = new Drawable[2];
    private final String[] appLabel = {"", ""};

    private final float dp;
    private final Listener listener;
    private final TextPaint greet = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint clock = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint ampm = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint date = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint big = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint press = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF[] boxes = {new RectF(), new RectF()};
    private final RectF tmp = new RectF();
    private Theme shaded;
    private boolean shadedKia;
    private String driver; // active user profile's name, if it has a real one
    private int pressed; // 0 none, 1 first card, 2 second card
    private boolean longFired;
    private final Runnable longPress = new Runnable() { @Override public void run() {
        if (pressed == 0) return;
        int p = pressed;
        longFired = true;
        pressed = 0;
        invalidate();
        listener.onSlotLongPressed(p - 1);
    } };

    // Weather widget
    private Bitmap weatherIcon;
    private String condition = "", temp = "", place = "";
    // Phone widget
    private Drawable phoneLogo;
    private Bitmap phoneArt;
    // What the phone is playing (CarPlay / Android Auto / Bluetooth audio): shown on the phone widget in place of the plain status.
    private String npTitle, npArtist;
    private Bitmap npArt;
    private android.graphics.BitmapShader npShader;
    private String phoneTitle = "Phone", phoneLine = "", phoneName;

    WelcomePage(Context c, Typeface bold, Typeface regular, Listener listener) {
        super(c);
        this.listener = listener;
        dp = c.getResources().getDisplayMetrics().density;
        greet.setTypeface(regular);
        clock.setTypeface(regular);
        ampm.setTypeface(bold);
        date.setTypeface(regular);
        big.setTypeface(regular);
        title.setTypeface(bold);
        sub.setTypeface(regular);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Math.max(1f, dp * 0.75f));
        setClickable(true);
    }

    void setWeather(Bitmap icon, String condition, String temp, String place) {
        weatherIcon = icon;
        this.condition = nz(condition);
        this.temp = nz(temp);
        this.place = nz(place);
        changed();
    }

    /** Called when a card's data changes: the same cards on the app pages redraw too. */
    Runnable onData;

    private void changed() {
        invalidate();
        if (onData != null) onData.run();
    }

    /** {@code logo} (real CarPlay/AA logo) or {@code art} (ccNC icon) is drawn; name may be null. */
    void setPhone(Drawable logo, Bitmap art, String title, String line, String name) {
        phoneLogo = logo;
        phoneArt = art;
        phoneTitle = dev.ccnc.common.Lang.part(nz(title));
        phoneLine = nz(line);
        phoneName = name;
        changed();
    }

    /** The track the connected phone is playing, or title == null for none; {@code playing}: not paused. */
    void setNowPlaying(String title, String artist, Bitmap art, boolean playing) {
        boolean on = title != null && playing;
        // The feed repeats itself as the song plays (its position): redrawn only when what a card shows changed.
        if (art == npArt && on == npPlaying && TextUtils.equals(title, npTitle) && TextUtils.equals(artist, npArtist)) return;
        if (art != npArt) { npArt = art; npShader = null; }
        npTitle = title;
        npArtist = artist;
        npPlaying = on;
        changed();
    }

    /** Battery % and range for the EV card (-1 = unknown); while charging, minutes left and the limit (-1 = unknown). */
    void setEv(int soc, int range, boolean km, boolean charging, int remMin, int limit) {
        evSoc = soc; evRange = range; evKm = km; evCharging = charging; evRemMin = remMin; evLimit = limit; changed();
    }

    /** The trip so far (see {@link #tripDist}). */
    void setTrip(int dist, boolean km, int minutes, int socUsed) {
        tripDist = dist; tripKm = km; tripMin = minutes; tripSocUsed = socUsed; changed();
    }

    /** The last 7 days for the Weekly Trips card. */
    void setWeek(Week.Summary s) { week = s; changed(); }

    /**
     * What card {@code i} draws now: its own kind, or for "dynamic" the first of charging, the phone's music, the
     * weather, the trip, the battery and the phone that has something to show and isn't on the other card already.
     */
    String shown(int i) {
        String k = slots[i];
        if (!k.equals("dynamic")) return k;
        String other = slots[1 - i];
        if (other.equals("dynamic")) other = i == 1 ? shown(0) : "";   // never both: the second avoids the first's pick
        return dynamic(java.util.Collections.singleton(other));
    }

    /**
     * Dynamic's pick, leaving out what the other cards on its page show ({@code others}): charging, the phone's
     * music, the weather, the trip, the battery, the phone.
     */
    String dynamic(java.util.Collection<String> others) {
        boolean otherEv = others.contains("ev") || others.contains("charging"), otherPhone = others.contains("phone") || others.contains("music");
        if (evCharging && evSoc >= 0 && !otherEv) return "charging";
        if (npPlaying && !otherPhone) return "music";
        if (!temp.isEmpty() && !others.contains("weather")) return "weather";
        if (tripMin > 0 && !others.contains("trip")) return "trip";
        if (evSoc >= 0 && !otherEv) return "ev";
        if (!otherPhone) return "phone";
        return others.contains("weather") ? "trip" : "weather";
    }

    /** What a tap on a card showing {@code shown} opens. */
    static String opens(String shown) {
        return shown.equals("charging") ? "ev" : shown.equals("music") ? "phone" : shown;
    }

    /** What card {@code slot} would show if it were Dynamic (the chooser's preview). */
    String previewDynamic(int slot) {
        String was = slots[slot];
        slots[slot] = "dynamic";
        try { return shown(slot); } finally { slots[slot] = was; }
    }

    /** The kind a tap on card {@code i} opens: Dynamic opens what it shows. */
    String tapKind(int i) {
        return opens(shown(i));
    }

    /** An app card's app (its picture: ccNC art, else the app's own icon; null: not installed) and name. */
    void setApp(int slot, AppRepo.Entry e, String label) {
        app[slot] = e; appArt[slot] = e == null ? null : e.art; appIcon[slot] = e == null ? null : e.appIcon;
        appLabel[slot] = nz(label); invalidate();
    }

    /** The active profile's name; the greeting uses it ahead of the phone owner. */
    void setDriver(String name) {
        driver = name;
        invalidate();
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static final Pattern OWNER = Pattern.compile("^\\s*([\\p{L}][\\p{L}\\-]{0,20})['’]s\\b");
    private final dev.ccnc.common.ClockText clockText = new dev.ccnc.common.ClockText();

    /** "Jacob's iPhone" → "Jacob"; null when the name doesn't say whose it is. */
    static String owner(String phone) {
        if (phone == null) return null;
        Matcher m = OWNER.matcher(phone);
        return m.find() ? m.group(1) : null;
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = boxes[0].contains(x, y) ? 1 : boxes[1].contains(x, y) ? 2 : 0;
                longFired = false;
                removeCallbacks(longPress);
                if (pressed != 0) postDelayed(longPress, android.view.ViewConfiguration.getLongPressTimeout());
                invalidate();
                return pressed != 0;
            case MotionEvent.ACTION_MOVE:
                if (pressed != 0 && !boxes[pressed - 1].contains(x, y)) { removeCallbacks(longPress); pressed = 0; invalidate(); }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                int p = pressed;
                pressed = 0;
                invalidate();
                if (!longFired && p != 0 && boxes[p - 1].contains(x, y)) listener.onSlotTapped(p - 1, tapKind(p - 1));
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                pressed = 0;
                invalidate();
                return true;
            default:
                return pressed != 0;
        }
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { shaded = null; }

    @Override protected void onDraw(Canvas c) {
        Theme t = Theme.current;
        float w = getWidth(), h = getHeight();
        float side = 56f * dp;

        // Right half: the two widgets, as tall as the app cards.
        boolean kia = dev.ccnc.common.CardStyle.kia();
        float gap = (kia ? 6f : 18f) * dp;
        float boxW = Math.min(330f * dp, (w * 0.56f - gap) / 2f);
        float right = w - 36f * dp;
        boxes[1].set(right - boxW, 0, right, h);
        boxes[0].set(right - 2 * boxW - gap, 0, right - boxW - gap, h);
        if (shaded != t || shadedKia != kia) {
            shaded = t; shadedKia = kia;
            card.setShader(CardView.panel(t, 0, h));
            border.setColor(t.border);
            press.setColor(t.press);
        }
        greet.setColor(t.subtitle);
        clock.setColor(t.title);
        ampm.setColor(t.title);
        date.setColor(t.subtitle);
        big.setColor(t.title);
        title.setColor(t.title);
        sub.setColor(t.subtitle);

        // Left: greeting, clock, date.
        float leftW = boxes[0].left - side - 24f * dp;
        clockText.update(getContext());
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String g = hour < 5 ? "Good night" : hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";
        String who = driver != null ? driver : owner(phoneName);
        g = dev.ccnc.common.Lang.part(g);
        if (who != null) g += ", " + who;
        greet.setTextSize(30f * dp);
        fit(greet, g, leftW);
        c.drawText(TextUtils.ellipsize(g, greet, leftW, TextUtils.TruncateAt.END).toString(), side, h * 0.22f, greet);

        String tm = clockText.time;
        clock.setTextSize(Math.min(132f * dp, h * 0.42f));
        float clockBase = h * 0.66f;
        String ap = clockText.ampm.isEmpty() ? null : clockText.ampm;
        if (ap != null) ampm.setTextSize(26f * dp);
        // The clock (and AM/PM) stays left of the cards: on the 8" screen the column is narrower than the
        // full-size clock, so the time is drawn smaller there. On the 10.25" screen it always fits as it is.
        float clockAvail = ap == null ? leftW + 4f * dp : leftW - 8f * dp - ampm.measureText(ap);   // the clock starts 4 dp left of the column
        float tw = clock.measureText(tm);
        if (tw > clockAvail && clockAvail > 0) clock.setTextSize(clock.getTextSize() * clockAvail / tw);
        c.drawText(tm, side - 4f * dp, clockBase, clock);
        if (ap != null) c.drawText(ap, side + clock.measureText(tm) + 8f * dp, clockBase, ampm);
        date.setTextSize(24f * dp);
        String d = clockText.longDate();
        fit(date, d, leftW);   // a long one ("Wednesday, December 23") is drawn smaller on the 8" screen, not cut off
        c.drawText(TextUtils.ellipsize(d, date, leftW, TextUtils.TruncateAt.END).toString(), side, h * 0.82f, date);

        for (int i = 0; i < 2; i++) drawCard(c, boxes[i], shown(i), i, pressed == i + 1);
    }

    /** One card: its box and what {@code kind} shows ({@link #shown}); {@code slot} picks an app card's app. */
    void drawCard(Canvas c, RectF b, String kind, int slot, boolean down) {
        boolean ext = kind.startsWith("ext/");
        drawBox(c, b, down, "welcome:" + kind);
        if (ext) { drawExt(c, b, kind); return; }
        if (kind.equals("weather")) drawWeather(c, b);
        else if (kind.equals("ev") || kind.equals("charging")) drawEv(c, b);
        else if (kind.equals("trip")) drawTrip(c, b);
        else if (kind.equals("week")) drawWeek(c, b);
        else if (kind.startsWith("app:")) drawApp(c, b, slot);
        else drawPhone(c, b);
    }

    /** Size of a welcome card, for the card chooser's previews (0 x 0 before the first layout). */
    float cardWidth() { return boxes[0].width(); }
    float cardHeight() { return boxes[0].height(); }

    /** Distance, drive time and battery used since the car was started. */
    private void drawTrip(Canvas c, RectF b) {
        float pad = 26f * dp, avail = b.width() - 2 * pad, icon = iconSize(b);
        Bitmap ic = dev.ccnc.common.Art.icon(getContext(), "navi");
        if (ic != null && !boxPicture) { tmp.set(b.left + pad, b.top + pad, b.left + pad + icon, b.top + pad + icon); c.drawBitmap(ic, null, tmp, bmp); }
        title.setTextSize(22f * dp);
        c.drawText(dev.ccnc.common.Lang.t("Trip"), b.left + pad, b.top + pad + icon + 34f * dp, title);
        big.setTextSize(64f * dp);
        String dv = tripDist < 0 ? duration(tripMin) : tripDist + (tripKm ? " km" : " mi");
        fit(big, dv, avail);
        c.drawText(dv, b.left + pad, bigBaseline(b, pad, icon), big);
        sub.setTextSize(18f * dp);
        if (tripDist >= 0) line(c, duration(tripMin), b.left + pad, b.bottom - pad - 26f * dp, avail);
        if (tripSocUsed >= 0) line(c, dev.ccnc.common.Lang.f("{}% battery used", tripSocUsed), b.left + pad, b.bottom - pad, avail);
    }

    /** The last 7 days: a bar per day (today in the accent colour) where the icon goes, the distance, trips and battery. */
    private void drawWeek(Canvas c, RectF b) {
        float pad = 26f * dp, avail = b.width() - 2 * pad, icon = iconSize(b);
        Week.Summary s = week;
        int max = 0;
        if (s != null) for (int d : s.dist) max = Math.max(max, d);
        {   // drawn over a theme's card picture too: the bars are this card's content
            float gap = 8f * dp, bw = (avail - gap * (Week.DAYS - 1)) / Week.DAYS, base = b.top + pad + icon, r = Math.min(bw / 2f, 4f * dp);
            Paint f = weekBar;
            for (int i = 0; i < Week.DAYS; i++) {
                float h = max > 0 && s != null ? Math.max(4f * dp, icon * s.dist[i] / max) : 4f * dp;
                float x = b.left + pad + i * (bw + gap);
                f.setColor(i == Week.DAYS - 1 ? Theme.current.accent() : (title.getColor() & 0x00ffffff) | 0x40000000);
                tmp.set(x, base - h, x + bw, base);
                c.drawRoundRect(tmp, r, r, f);
            }
        }
        title.setTextSize(22f * dp);
        c.drawText(dev.ccnc.common.Lang.t("Last 7 Days"), b.left + pad, b.top + pad + icon + 34f * dp, title);
        big.setTextSize(64f * dp);
        String dv = s == null || !s.known ? "--" : (int) (s.total / 10f * (tripKm ? 1f : 0.6213712f)) + (tripKm ? " km" : " mi");
        fit(big, dv, avail);
        c.drawText(dv, b.left + pad, bigBaseline(b, pad, icon), big);
        sub.setTextSize(18f * dp);
        if (s != null && s.known) line(c, dev.ccnc.common.Lang.f(s.trips == 1 ? "{} trip" : "{} trips", s.trips), b.left + pad, b.bottom - pad - 26f * dp, avail);
        if (s != null && s.used > 0) line(c, dev.ccnc.common.Lang.f("{}% battery used", s.used), b.left + pad, b.bottom - pad, avail);
    }

    /** "1 h 05 min", "12 min", "--". */
    static String duration(int min) {
        if (min < 0) return "--";
        return min >= 60 ? (min / 60) + " h " + String.format(Locale.US, "%02d", min % 60) + " min" : min + " min";
    }

    /** The big number's baseline above the card's bottom padding: room under it for the bar or the first line. */
    private static final float BIG_RISE = 64f;

    /** The big number's baseline: BIG_RISE up, but never closer than 56 dp under the title (short cards in edit mode). */
    private float bigBaseline(RectF b, float pad, float icon) {
        return Math.max(b.bottom - pad - BIG_RISE * dp, b.top + pad + icon + (34f + 56f) * dp);
    }

    private float iconSize(RectF b) { return Math.min(b.width() * 0.34f, 90f * dp); }

    private void drawWeather(Canvas c, RectF b) {
        float pad = 26f * dp, avail = b.width() - 2 * pad, icon = iconSize(b);
        if (weatherIcon != null) {
            tmp.set(b.left + pad, b.top + pad, b.left + pad + icon, b.top + pad + icon);
            c.drawBitmap(weatherIcon, null, tmp, bmp);
        }
        title.setTextSize(22f * dp);
        c.drawText(dev.ccnc.common.Lang.t("Weather"), b.left + pad, b.top + pad + icon + 34f * dp, title);
        big.setTextSize(64f * dp);
        String tv = temp.isEmpty() ? "--" : temp;
        fit(big, tv, avail);
        c.drawText(tv, b.left + pad, bigBaseline(b, pad, icon), big);
        sub.setTextSize(18f * dp);
        if (!condition.isEmpty()) line(c, dev.ccnc.common.Lang.part(condition), b.left + pad, b.bottom - pad - 26f * dp, avail);
        if (!place.isEmpty()) line(c, place, b.left + pad, b.bottom - pad, avail);
    }

    /** Battery level large, a level bar, and the range. */
    private void drawEv(Canvas c, RectF b) {
        float pad = 26f * dp, avail = b.width() - 2 * pad, icon = iconSize(b);
        Bitmap ic = dev.ccnc.common.Art.icon(getContext(), "ev");
        if (ic != null && !boxPicture) { tmp.set(b.left + pad, b.top + pad, b.left + pad + icon, b.top + pad + icon); c.drawBitmap(ic, null, tmp, bmp); }
        title.setTextSize(22f * dp);
        boolean chg = evCharging && evSoc >= 0;
        c.drawText(dev.ccnc.common.Lang.t(chg ? "Charging" : "Battery"), b.left + pad, b.top + pad + icon + 34f * dp, title);
        big.setTextSize(64f * dp);
        String sv = evSoc < 0 ? "--" : evSoc + "%";
        fit(big, sv, avail);
        c.drawText(sv, b.left + pad, bigBaseline(b, pad, icon), big);
        // level bar
        float by = b.bottom - pad - 40f * dp;
        tmp.set(b.left + pad, by, b.right - pad, by + 6f * dp);
        c.drawRoundRect(tmp, 3f * dp, 3f * dp, press);
        if (evSoc >= 0) {
            Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
            f.setColor(Theme.current.accent());
            tmp.set(b.left + pad, by, b.left + pad + (b.width() - 2 * pad) * Math.min(100, evSoc) / 100f, by + 6f * dp);
            c.drawRoundRect(tmp, 3f * dp, 3f * dp, f);
        }
        if (chg && evLimit > 0 && evLimit < 100) {   // the charge limit: a tick on the bar
            float lx = b.left + pad + (b.width() - 2 * pad) * evLimit / 100f;
            tmp.set(lx - 1.5f * dp, by - 4f * dp, lx + 1.5f * dp, by + 10f * dp);
            c.drawRoundRect(tmp, 1.5f * dp, 1.5f * dp, title);
        }
        sub.setTextSize(18f * dp);
        String bottom;
        if (chg) bottom = evRemMin > 0 ? evLimit > 0 ? dev.ccnc.common.Lang.f("{} to {}%", duration(evRemMin), evLimit) : dev.ccnc.common.Lang.f("{} left", duration(evRemMin)) : evLimit > 0 ? dev.ccnc.common.Lang.f("Limit {}%", evLimit) : dev.ccnc.common.Lang.part("Charging");
        else bottom = evRange < 0 ? dev.ccnc.common.Lang.part("Range --") : dev.ccnc.common.Lang.f("Range {}", evRange + (evKm ? " km" : " mi"));
        line(c, bottom, b.left + pad, b.bottom - pad, avail);
    }

    /** Another app's widget: its icon and name, its value large, a bar, two lines. An accent border when it's on. */
    private void drawExt(Canvas c, RectF b, String key) {
        ExtWidgets x = ExtWidgets.get(getContext());
        dev.ccnc.common.Extensions.Item it = ExtWidgets.item(getContext(), key);
        dev.ccnc.common.Extensions.State s = x.state(key);
        float pad = 26f * dp, avail = b.width() - 2 * pad, icon = iconSize(b);
        Bitmap ic = x.icon(key);
        if (ic != null && !boxPicture) {   // the app's picture can be any shape: kept, inside the icon's square
            float f = Math.min(icon / ic.getWidth(), icon / ic.getHeight()), w = ic.getWidth() * f, h = ic.getHeight() * f;
            tmp.set(b.left + pad, b.top + pad + (icon - h) / 2f, b.left + pad + w, b.top + pad + (icon + h) / 2f);
            c.drawBitmap(ic, null, tmp, bmp);
        }
        title.setTextSize(22f * dp);
        String name = it != null ? it.label : dev.ccnc.common.Extensions.installed(getContext(), key) ? "" : dev.ccnc.common.Lang.part("Not Installed");
        fit(title, name, avail);
        c.drawText(TextUtils.ellipsize(name, title, avail, TextUtils.TruncateAt.END).toString(), b.left + pad, b.top + pad + icon + 34f * dp, title);
        big.setTextSize(64f * dp);
        String v = s == null || s.value.isEmpty() ? (s == null ? "--" : "") : s.value;
        fit(big, v, avail);
        if (s != null && x.busy(key)) big.setColor(sub.getColor());
        c.drawText(TextUtils.ellipsize(v, big, avail, TextUtils.TruncateAt.END).toString(), b.left + pad, bigBaseline(b, pad, icon), big);
        big.setColor(title.getColor());
        if (s == null) return;
        boolean bar = s.progress >= 0;
        if (bar) {
            float by = b.bottom - pad - 40f * dp;
            tmp.set(b.left + pad, by, b.right - pad, by + 6f * dp);
            c.drawRoundRect(tmp, 3f * dp, 3f * dp, press);
            weekBar.setColor(Theme.current.accent());
            tmp.right = tmp.left + tmp.width() * s.progress / 100f;
            c.drawRoundRect(tmp, 3f * dp, 3f * dp, weekBar);
        }
        sub.setTextSize(18f * dp);
        if (!s.line1.isEmpty() && !bar) line(c, s.line1, b.left + pad, b.bottom - pad - (s.line2.isEmpty() ? 0 : 26f * dp), avail);
        String last = bar && s.line2.isEmpty() ? s.line1 : s.line2;   // the bar takes the first line's place
        if (!last.isEmpty()) line(c, last, b.left + pad, b.bottom - pad, avail);
        if (s.on) {
            float sw = 3f * dp, rad = 14f * dp;
            weekBar.setColor(Theme.current.accent());
            weekBar.setStyle(Paint.Style.STROKE);
            weekBar.setStrokeWidth(sw);
            tmp.set(b);
            tmp.inset(sw / 2f, sw / 2f);
            CardView.box(c, tmp, rad, dp, weekBar);
            weekBar.setStyle(Paint.Style.FILL);
        }
    }

    /** Any app: its picture and name. */
    private void drawApp(Canvas c, RectF b, int i) {
        float pad = 26f * dp, avail = b.width() - 2 * pad, icon = Math.min(b.width() * 0.42f, 110f * dp);
        float cx = b.centerX(), cy = b.top + b.height() * 0.42f;
        boolean kia = dev.ccnc.common.CardStyle.kia();
        if (kia) cy = b.top + b.height() * CardView.KIA_ART / 2f;
        if (kia && !boxPicture && app[i] != null)
            CardView.drawArt(c, app[i], b.left, b.top, b.width(), b.height() * CardView.KIA_ART, CardView.cut(b.width(), dp), Theme.current.light, bmp);
        if (kia) {   // the art covers the outline drawBox drew
            tmp.set(b);
            tmp.inset(border.getStrokeWidth() / 2, border.getStrokeWidth() / 2);
            CardView.box(c, tmp, 14f * dp, dp, border);
        }
        if (boxPicture) {
            // the theme's card picture is the widget's art
        } else if (appArt[i] != null) {
            tmp.set(cx - icon / 2f, cy - icon / 2f, cx + icon / 2f, cy + icon / 2f);
            if (!CardView.drawLineIcon(c, getContext(), app[i].artName, tmp, Theme.current.title, bmp)) c.drawBitmap(appArt[i], null, tmp, bmp);
        } else if (appIcon[i] != null) {
            appIcon[i].setBounds((int) (cx - icon / 2f), (int) (cy - icon / 2f), (int) (cx + icon / 2f), (int) (cy + icon / 2f));
            appIcon[i].draw(c);
        }
        title.setTextSize(26f * dp);
        String l = dev.ccnc.common.Lang.part(appLabel[i].isEmpty() ? "App" : appLabel[i]);
        fit(title, l, avail);
        if (kia) {   // the name at the left, at the top of its panel, as on the app cards
            c.drawText(TextUtils.ellipsize(l, title, avail, TextUtils.TruncateAt.END).toString(), b.left + pad, b.top + b.height() * 0.74f, title);
            return;
        }
        title.setTextAlign(Paint.Align.CENTER);
        c.drawText(TextUtils.ellipsize(l, title, avail, TextUtils.TruncateAt.END).toString(), cx, b.bottom - pad - 10f * dp, title);
        title.setTextAlign(Paint.Align.LEFT);
    }

    private void drawPhone(Canvas c, RectF phoneBox) {
        float pad = 26f * dp, avail = phoneBox.width() - 2 * pad, icon = iconSize(phoneBox);
        float lx = phoneBox.left + pad, ly = phoneBox.top + pad;
        if (npTitle != null && (phoneLogo != null || phoneArt != null)) {
            drawNowPlaying(c, phoneBox, lx, ly, avail, pad);
            return;
        }
        if (phoneLogo != null) {
            phoneLogo.setBounds((int) lx, (int) ly, (int) (lx + icon), (int) (ly + icon));
            phoneLogo.draw(c);
        } else if (phoneArt != null) {
            tmp.set(lx, ly, lx + icon, ly + icon);
            c.drawBitmap(phoneArt, null, tmp, bmp);
        }
        title.setTextSize(22f * dp);
        fit(title, phoneTitle, avail);
        c.drawText(TextUtils.ellipsize(phoneTitle, title, avail, TextUtils.TruncateAt.END).toString(),
                lx, phoneBox.top + pad + icon + 34f * dp, title);
        String nm = phoneName != null ? phoneName : "";
        if (!nm.isEmpty()) {
            big.setTextSize(30f * dp);
            fit(big, nm, avail);
            c.drawText(TextUtils.ellipsize(nm, big, avail, TextUtils.TruncateAt.END).toString(),
                    lx, phoneBox.bottom - pad - 30f * dp, big);
        }
        sub.setTextSize(18f * dp);
        if (!phoneLine.isEmpty()) line(c, phoneLine, lx, phoneBox.bottom - pad, avail);
    }

    /** Cover (or the phone's logo) on top, then the track and artist, then who it is playing from. */
    private void drawNowPlaying(Canvas c, RectF phoneBox, float lx, float ly, float avail, float pad) {
        float art = Math.min(avail, phoneBox.height() * 0.46f);
        float rad = 12f * dp;
        tmp.set(lx, ly, lx + art, ly + art);
        if (npArt != null) {
            if (npShader == null) npShader = new android.graphics.BitmapShader(npArt, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            android.graphics.Matrix m = new android.graphics.Matrix();
            float sc = Math.max(art / npArt.getWidth(), art / npArt.getHeight());
            m.setScale(sc, sc);
            m.postTranslate(lx + (art - npArt.getWidth() * sc) / 2f, ly + (art - npArt.getHeight() * sc) / 2f);
            npShader.setLocalMatrix(m);
            bmp.setShader(npShader);
            c.drawRoundRect(tmp, rad, rad, bmp);
            bmp.setShader(null);
        } else {
            // No cover from the phone: the CarPlay / Android Auto logo, centred in a plain tile.
            c.drawRoundRect(tmp, rad, rad, press);
            float s = art * 0.55f, cx = lx + art / 2f, cy = ly + art / 2f;
            if (phoneLogo != null) {
                phoneLogo.setBounds((int) (cx - s / 2f), (int) (cy - s / 2f), (int) (cx + s / 2f), (int) (cy + s / 2f));
                phoneLogo.draw(c);
            } else if (phoneArt != null) {
                tmp.set(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f);
                c.drawBitmap(phoneArt, null, tmp, bmp);
            }
        }
        float ty = ly + art + 40f * dp;
        title.setTextSize(23f * dp);
        fit(title, npTitle, avail);
        c.drawText(TextUtils.ellipsize(npTitle, title, avail, TextUtils.TruncateAt.END).toString(), lx, ty, title);
        sub.setTextSize(19f * dp);
        if (npArtist != null && !npArtist.isEmpty()) line(c, npArtist, lx, ty + 29f * dp, avail);
        sub.setTextSize(15f * dp);
        String from = phoneName != null && !phoneName.isEmpty() ? phoneTitle + "  \u00B7  " + phoneName : phoneTitle;
        line(c, from, lx, phoneBox.bottom - pad, avail);
    }

    private final Paint picPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), picShade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path picClip = new android.graphics.Path();

    /** The widget being drawn has a theme card picture: its own icon isn't drawn over it. */
    private boolean boxPicture;

    private void drawBox(Canvas c, RectF r, boolean down, String key) {
        float rad = 14f * dp;
        CardView.box(c, r, rad, dp, card);
        // Theme pack card picture (ccNC's widget card backgrounds): fills the widget, darkened for its text.
        android.graphics.Bitmap pic = dev.ccnc.common.Art.card(getContext(), key);
        boxPicture = pic != null;
        if (pic != null) {
            float pw = pic.getWidth(), ph = pic.getHeight(), s = Math.max(r.width() / pw, r.height() / ph);
            float cw = r.width() / s, ch = r.height() / s;
            android.graphics.Rect src = new android.graphics.Rect(Math.round((pw - cw) / 2f), Math.round((ph - ch) / 2f),
                    Math.round((pw + cw) / 2f), Math.round((ph + ch) / 2f));
            c.save();
            CardView.box(picClip, r, rad, dp);
            c.clipPath(picClip);
            c.drawBitmap(pic, src, r, picPaint);
            picShade.setColor(0x73000000);
            c.drawRect(r, picShade);
            c.restore();
        }
        tmp.set(r);
        tmp.inset(border.getStrokeWidth() / 2, border.getStrokeWidth() / 2);
        CardView.box(c, tmp, rad, dp, border);
        if (down) CardView.box(c, r, rad, dp, press);
    }

    private void line(Canvas c, String s, float x, float y, float avail) {
        float size = sub.getTextSize();
        fit(sub, s, avail);
        c.drawText(TextUtils.ellipsize(s, sub, avail, TextUtils.TruncateAt.END).toString(), x, y, sub);
        sub.setTextSize(size);
    }

    private static void fit(TextPaint p, String text, float avail) {
        float w = p.measureText(text);
        if (w > avail) p.setTextSize(p.getTextSize() * Math.max(0.6f, avail / w * 0.97f));
    }
}
