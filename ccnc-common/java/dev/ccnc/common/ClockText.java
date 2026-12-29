package dev.ccnc.common;

import android.content.Context;
import android.text.format.DateFormat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The date and clock texts of one view, made again only when the minute, the language, the time zone or the
 * 12/24-hour setting has changed, not on every draw. Call {@link #update} at the start of a draw (UI thread).
 */
public final class ClockText {
    /** "Tue, Dec. 23" (Korean: "12월 23일 (화)"), "9:41" (or "21:41") and "AM" / "PM" ("" with the 24-hour clock). */
    public String date = "", time = "", ampm = "";

    private long minute = Long.MIN_VALUE;
    private Locale locale;
    private String zone, longDate;
    private boolean h24;
    private Date now;

    public void update(Context c) {
        long ms = System.currentTimeMillis(), m = ms / 60000L;
        Locale l = Locale.getDefault();
        String z = TimeZone.getDefault().getID();
        boolean h = DateFormat.is24HourFormat(c);
        if (m == minute && h == h24 && l.equals(locale) && z.equals(zone)) return;
        minute = m; locale = l; zone = z; h24 = h;
        now = new Date(ms);
        longDate = null;
        date = Lang.korean() ? new SimpleDateFormat("M월 d일 (E)", l).format(now)
                : Lang.french() || Lang.spanish() ? new SimpleDateFormat("EEE d MMM", l).format(now)
                : new SimpleDateFormat("EEE, MMM", l).format(now) + ". " + new SimpleDateFormat("d", l).format(now);
        time = new SimpleDateFormat(h ? "H:mm" : "h:mm", l).format(now);
        ampm = h ? "" : new SimpleDateFormat("a", Locale.US).format(now).toUpperCase(Locale.US);
    }

    /** "Tuesday, December 23" (Korean: "12월 23일 화요일"), after {@link #update}. */
    public String longDate() {
        if (longDate == null) longDate = new SimpleDateFormat(Lang.korean() ? "M월 d일 EEEE" : Lang.french() ? "EEEE d MMMM" : Lang.spanish() ? "EEEE d 'de' MMMM" : "EEEE, MMMM d", locale).format(now);
        return longDate;
    }
}
