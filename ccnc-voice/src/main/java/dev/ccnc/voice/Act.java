package dev.ccnc.voice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.KeyEvent;

import java.util.Date;
import java.util.Locale;

import dev.ccnc.common.WeatherFeed;

/**
 * Carries out what Brain understood and says what happened. Car settings go to the ccNC app that owns them, as an
 * ordered broadcast only ccNC apps can send or receive (dev.ccnc.permission.VOICE): Climate for the climate, seats and
 * wheel, Home for the ambient light, Navigation for routes and chargers. That app answers with the sentence to say,
 * so the reply always matches what the car actually did. Media keys, opening apps, the time, the weather (the car's own
 * feed) and the arrival time (CarPlay's route guidance, through ccNC Home) are handled here.
 */
final class Act {
    static final String COMMAND = "dev.ccnc.action.VOICE_COMMAND", PERMISSION = "dev.ccnc.permission.VOICE";
    /** Result codes of a command: done, couldn't (the reply says why), not on this car or not set up. */
    static final int DONE = 1, FAILED = 0, UNAVAILABLE = 2, NO_ANSWER = -1;

    /** What to say and show. */
    static final class Answer {
        String reply, icon, title = "", sub = "", big = "";
        /** What's said, when it isn't the reply as shown: put together from ready-made pieces (tts/phrases.py), each
         *  piece marked off with | (see Phonemes.pieces). */
        String say;
        /** A colour shown in place of big, as a circle: 1 colour, 2 (upper / lower), empty = the car's custom colour. */
        int[] swatch;
        /** Close the voice screen once it's said (an app or the map is opening, or the driver said never mind). */
        boolean close;
        /** Runs once Voice has closed and handed the car's audio back (media commands: see MediaControl). */
        Runnable after;
        Answer(String reply) { this.reply = reply; }
        Answer say(String s) { say = s; return this; }
        String spoken() { return say != null ? say : reply; }
        Answer card(String icon, String title, String sub, String big) {
            this.icon = icon; this.title = title == null ? "" : title; this.sub = sub == null ? "" : sub; this.big = big == null ? "" : big;
            return this;
        }
        boolean hasCard() { return icon != null || !title.isEmpty(); }
    }

    interface Done { void answer(Answer a); }

    private final Context a;
    private final Handler main = new Handler(Looper.getMainLooper());

    Act(Context a) { this.a = a; }

    void run(final Brain.Meaning m, final Done done) {
        Log.i(Brain.TAG, "meaning: " + m);
        String i = m.intent;
        boolean writes = i.startsWith("climate.") || i.startsWith("seat.") || i.equals("wheel.heat") || i.equals("ambient.color") || i.startsWith("nav.")
                || i.startsWith("ev.");
        // a place search that plainly starts like one ("take me to ...") only opens a search the driver sees: it's done
        // whenever it's the best reading, however unusual the place name made the model
        boolean search = i.equals("nav.place") && m.place != null && Brain.routeLike(m.text);
        if (writes && !search && m.confidence < Brain.SURE_TO_ACT && !"other".equals(i)) { done.answer(new Answer("Sorry, I didn't catch that.")); return; }
        if (!search && (m.confidence < Brain.SURE || "other".equals(i))) {
            done.answer(new Answer(m.confidence < Brain.SURE && !"other".equals(i) ? "Sorry, I didn't catch that." : "Sorry, I can't help with that yet."));
            return;
        }
        if (i.startsWith("climate.") || i.startsWith("seat.") || i.equals("wheel.heat")) { command("dev.ccnc.climate", i, m, "climate", "Climate", done); return; }
        if (i.startsWith("ev.")) { command("dev.ccnc.settings", i, m, "ev", "Setup", done); return; }   // battery conditioning
        if (i.equals("ambient.color")) {
            if (m.colour == null) { done.answer(new Answer("Which colour would you like?")); return; }
            command("dev.ccnc.home", i, m, "customization_frs", "Ambient Light", done);
            return;
        }
        if (i.startsWith("nav.")) {
            if (i.equals("nav.place") && m.place == null) { done.answer(new Answer("Where would you like to go?")); return; }
            command("dev.ccnc.navi", i, m, i.equals("nav.home") ? "navi_home" : i.equals("nav.work") ? "navi_office"
                    : i.equals("nav.charger") ? "navi_station" : "navi", "Navigation", done);
            return;
        }
        if (i.startsWith("media.")) { done.answer(media(i)); return; }
        if (i.startsWith("window.") || i.equals("query.windows")) {
            final String wi = i;
            final Brain.Meaning wm = m;
            new Thread("ccncWindows") { @Override public void run() {   // waits to see the windows move
                final Answer x = Windows.run(a, wi, wm);
                main.post(new Runnable() { @Override public void run() { done.answer(x); } });
            } }.start();
            return;
        }
        if (i.equals("app.open")) { done.answer(open(m.app)); return; }
        if (i.equals("query.time")) { done.answer(time(m)); return; }
        if (i.equals("query.eta")) { done.answer(eta(m)); return; }
        if (i.equals("query.weather")) { weather(m, done); return; }
        if (i.equals("chat.hello")) { done.answer(new Answer("Hi! What can I do?")); return; }
        if (i.equals("chat.thanks")) { Answer x = new Answer("You're welcome."); x.close = true; done.answer(x); return; }
        if (i.equals("chat.help")) {
            done.answer(new Answer("Try “heat my seat”, “take me home” or “make the lights blue”.")
                    .card("voicerecognition", "Things to Try", "Find a charger · What’s the weather · Next song", ""));
            return;
        }
        if (i.equals("chat.cancel")) { Answer x = new Answer(""); x.close = true; done.answer(x); return; }
        done.answer(new Answer("Sorry, I can't help with that yet."));
    }

    // ---- other ccNC apps ----

    private void command(final String pkg, final String intent, Brain.Meaning m, final String icon, final String app, final Done done) {
        // foreground queue: the driver is waiting, so it mustn't sit behind boot or connectivity broadcasts
        Intent c = new Intent(COMMAND).setPackage(pkg).addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("cmd", intent).putExtra("side", m.side).putExtra("level", m.level).putExtra("step", m.step)
                .putExtra("text", m.text);
        if (m.on != null) c.putExtra("on", m.on.booleanValue());
        if (!Float.isNaN(m.number)) c.putExtra("number", m.number);
        if (m.colour != null) c.putExtra("colour", m.colour);
        if (m.place != null) c.putExtra("place", m.place);
        if (m.mode != null) c.putExtra("mode", m.mode);
        final boolean[] answered = {false};
        final Runnable late = new Runnable() { @Override public void run() {
            if (answered[0]) return;
            answered[0] = true;
            Log.w(Brain.TAG, pkg + " didn't answer " + intent);
            done.answer(new Answer(app + " didn't answer."));
        } };
        try {
            a.sendOrderedBroadcast(c, PERMISSION, new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) {
                    if (answered[0]) return;
                    answered[0] = true;
                    main.removeCallbacks(late);
                    int code = getResultCode();
                    String said = getResultData();
                    Bundle x = getResultExtras(false);
                    Log.i(Brain.TAG, pkg + " answered " + intent + ": " + code);
                    if (code == NO_ANSWER) { done.answer(new Answer("That needs the latest ccNC " + app + ".")); return; }
                    Answer ans = new Answer(said == null || said.isEmpty() ? (code == DONE ? "Done." : "That didn't work.") : said);
                    if (x != null && code == DONE && x.getString("title") != null) {
                        ans.card(x.getString("icon", icon), x.getString("title"), x.getString("sub"), x.getString("big"));
                        ans.swatch = x.getIntArray("swatch");
                    }
                    ans.close = x != null && x.getBoolean("close");
                    done.answer(ans);
                }
            }, main, NO_ANSWER, null, null);
        } catch (Throwable t) {
            Log.w(Brain.TAG, "command " + intent, t);
            answered[0] = true;
            done.answer(new Answer("That didn't work."));
            return;
        }
        main.postDelayed(late, 12000);   // the receivers answer within 10 s (Android's limit for a broadcast)
    }

    // ---- handled here ----

    private Answer media(String i) {
        final Context c = a;
        final String intent = i;
        Answer x = new Answer("");   // the music answers for itself
        x.close = true;
        // after Voice lets go of the audio: while its channel is up the source may be paused (and resumed after) or
        // ignore keys, so a pause or a skip sent then gets undone or lost
        x.after = new Runnable() { @Override public void run() {
            String failed = MediaControl.run(c, intent);   // the car's own way: CarPlay, Bluetooth, the panel's SEEK keys
            if (failed != null) Log.w(Brain.TAG, "media: " + failed);
        } };
        return x;
    }

    private Answer open(String pkg) {
        if (pkg == null) return new Answer("Which app?");
        Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return new Answer("That app isn't installed.");
        try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Throwable t) { return new Answer("That didn't open."); }
        Answer x = new Answer("");
        x.close = true;
        return x;
    }

    private Answer time(Brain.Meaning m) {
        Date now = new Date();
        boolean date = m.text.toLowerCase(Locale.US).matches(".*\\b(date|day)\\b.*");
        String clock = DateFormat.getTimeFormat(a).format(now);
        String day = DateFormat.format("EEEE, MMMM d", now).toString();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        String month = DateFormat.format("MMMM", now).toString(), weekday = DateFormat.format("EEEE", now).toString();
        return date ? new Answer("It's " + day + ".").say("It's|" + weekday + ",|" + month + " " + ordinal(cal.get(java.util.Calendar.DAY_OF_MONTH)) + ".").card("calendar", day, clock, "")
                : new Answer("It's " + clock + ".").say("It's|" + clock12(now) + ".").card("calendar", clock, day, "");
    }

    /** Arrival time and distance from CarPlay's route guidance (ccNC Home's CarPlay feed). */
    private Answer eta(Brain.Meaning m) {
        Cursor c = null;
        try {
            c = a.getContentResolver().query(Uri.parse("content://dev.ccnc.home.carplay/route"), null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int state = c.getInt(c.getColumnIndex("state"));
                if (state == 1 || state >= 3) {   // CarPlay RouteGuidanceState: 1 active, 3 loading, 4 locating, 5 rerouting, 6 proceed to route
                    String dest = c.getString(c.getColumnIndex("destination"));
                    long eta = c.getLong(c.getColumnIndex("eta"));
                    String dist = c.getString(c.getColumnIndex("distance_left_text"));
                    String units = unitName(c.getInt(c.getColumnIndex("distance_left_units")));
                    boolean turn = m.text.toLowerCase(Locale.US).contains("turn");
                    String next = turn ? nextManeuver() : null;
                    if (turn && next != null && !next.isEmpty()) {
                        String to = c.getString(c.getColumnIndex("to_next_text"));
                        String tu = unitName(c.getInt(c.getColumnIndex("to_next_units")));
                        String when = to == null || to.isEmpty() ? "" : "In " + to + " " + tu + ", ";
                        String say = (when.isEmpty() ? "" : "In|" + to + "|" + unitWords(tu) + ",|") + lower(next) + ".";
                        return new Answer(when + lower(next) + ".").say(say).card("navi", next, when.isEmpty() ? "" : to + " " + tu, "");
                    }
                    String at = eta > 0 ? DateFormat.getTimeFormat(a).format(new Date(eta)) : null;
                    String left = dist == null || dist.isEmpty() ? null : dist + " " + units;
                    if (at == null && left == null) return new Answer("I don't have an arrival time yet.");
                    String say = (at != null ? "You'll arrive at " + at : "You're " + left + " away")
                            + (at != null && left != null ? ", " + left + " to go." : ".");
                    String words = dist == null || dist.isEmpty() ? null : dist.trim() + "|" + unitWords(units);
                    String spoken = at != null ? "You'll arrive at|" + clock12(new Date(eta)) + "." + (words != null ? " " + words + " to go." : "")
                            : "You're|" + words + " away.";
                    return new Answer(say).say(spoken).card("navi", dest == null || dest.isEmpty() ? "Destination" : dest, left == null ? "" : left + " to go", at == null ? "" : at);
                }
                if (state == 2) return new Answer("You've arrived.");
            }
        } catch (Throwable t) {
            Log.i(Brain.TAG, "CarPlay route unavailable: " + t);
        } finally {
            if (c != null) c.close();
        }
        return new Answer("No route is set.");
    }

    /** The description of the current maneuver (the provider marks it current = 1), or null. */
    private String nextManeuver() {
        Cursor c = null;
        try {
            c = a.getContentResolver().query(Uri.parse("content://dev.ccnc.home.carplay/maneuvers"), null, null, null, null);
            if (c == null) return null;
            int cur = c.getColumnIndex("current"), desc = c.getColumnIndex("description");
            while (c.moveToNext()) if (c.getInt(cur) == 1) { String d = c.getString(desc); return d == null || d.isEmpty() ? null : d; }
        } catch (Throwable t) {
            Log.i(Brain.TAG, "CarPlay maneuvers unavailable: " + t);
        } finally {
            if (c != null) c.close();
        }
        return null;
    }

    /** The screen is going: no late answers, no timers holding it. */
    void cancel() { main.removeCallbacksAndMessages(null); }

    private static String unitName(int u) {
        switch (u) { case 0: return "km"; case 1: return "miles"; case 2: return "metres"; case 3: return "yards"; case 4: return "feet"; default: return ""; }
    }

    /** 15 → "15th" (as tts/phrases.py writes the dates). */
    private static String ordinal(int d) {
        return d + (d % 100 >= 10 && d % 100 <= 20 ? "th" : d % 10 == 1 ? "st" : d % 10 == 2 ? "nd" : d % 10 == 3 ? "rd" : "th");
    }

    /** A distance unit as it's said. */
    private static String unitWords(String u) { return "km".equals(u) ? "kilometres" : u; }

    /** The time as the ready-made replies say it (12-hour, whatever the screen shows): "5:42 PM". */
    private static String clock12(Date d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTime(d);
        int h = c.get(java.util.Calendar.HOUR);
        return String.format(Locale.US, "%d:%02d %s", h == 0 ? 12 : h, c.get(java.util.Calendar.MINUTE),
                c.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM ? "AM" : "PM");
    }

    /** The weather service's condition codes 1..40, as said (as ccNC Weather shows them). */
    private static final String[] CONDITION = {"", "Clear", "Few clouds", "Broken clouds", "Overcast", "Cloudy, clearing later",
            "Clear, cloudy later", "Showers", "Showers", "Showers", "Rain", "Rain", "Rain", "Rain", "Rain",
            "Rain, clear later", "Rain, clear later", "Rain, clear later", "Snow", "Snow", "Snow", "Snow", "Snow",
            "Snow, clear later", "Snow, clear later", "Snow, clear later", "Sleet", "Sleet", "Sleet", "Sleet", "Sleet",
            "Sleet", "Sleet", "Sleet", "Sleet", "Sleet", "Sleet, clear later", "Sleet, clear later", "Sleet, clear later",
            "Thunderstorms", "Misty"};

    /** " Overcast." for a code, or the service's own words; "" for none. */
    private static String condition(int code, String shown) {
        String c = code >= 1 && code < CONDITION.length ? CONDITION[code] : shown;
        return c == null || c.isEmpty() ? "" : " " + c + ".";
    }

    /** "2 degrees" / "minus 5 degrees" in the unit the car shows (as WeatherFeed.Report.temp rounds). */
    private static String degrees(WeatherFeed.Report r, double c) {
        long t = r.fahrenheit ? Math.round(c * 1.8 + 32) : Math.round(c);
        return (t < 0 ? "minus " + (-t) : String.valueOf(t)) + " degrees";
    }

    private static String lower(String s) { return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1); }

    /** The car's own weather (the stock weather service): now, or tomorrow when asked. */
    private void weather(final Brain.Meaning m, final Done done) {
        final boolean[] answered = {false};
        final WeatherFeed[] feed = new WeatherFeed[1];
        final Runnable none = new Runnable() { @Override public void run() {
            if (answered[0]) return;
            answered[0] = true;
            feed[0].stop();
            done.answer(new Answer("The weather isn't available right now."));
        } };
        feed[0] = new WeatherFeed(a, new WeatherFeed.Listener() {
            @Override public void onReport(final WeatherFeed.Report r) {
                main.post(new Runnable() { @Override public void run() {
                    if (answered[0]) return;
                    answered[0] = true;
                    main.removeCallbacks(none);
                    feed[0].stop();
                    done.answer(describe(r, m));
                } });
            }
        });
        main.postDelayed(none, 5000);
        feed[0].start();
    }

    private static Answer describe(WeatherFeed.Report r, Brain.Meaning m) {
        String t = m.text.toLowerCase(Locale.US);
        String place = r.place.isEmpty() ? "Weather" : r.place;
        if (t.contains("tomorrow") && r.days.size() > 1) {
            // ASSUMPTION: the forecast list starts with today (unconfirmed on the car)
            WeatherFeed.Day d = r.days.get(1);
            String cond = d.condition.isEmpty() ? "" : d.condition.toLowerCase(Locale.US);
            String say = "Tomorrow: " + (cond.isEmpty() ? "" : cond + ", ") + "a high of " + r.temp(d.maxC) + " and a low of " + r.temp(d.minC) + ".";
            String spoken = "Tomorrow." + condition(d.code, d.condition) + " A high of|" + degrees(r, d.maxC) + "." + " A low of|" + degrees(r, d.minC) + ".";
            return new Answer(say).say(spoken).card("weather", place + " · Tomorrow", d.condition, r.temp(d.maxC));
        }
        if (!r.hasTemp()) return new Answer("The weather isn't available right now.");
        String cond = r.condition.isEmpty() ? "" : " and " + r.condition.toLowerCase(Locale.US);
        String rain = !Double.isNaN(r.rain) && r.rain >= 40 ? " There's a " + Math.round(r.rain) + "% chance of rain." : "";
        String spoken = "It's|" + degrees(r, r.tempC) + "." + condition(r.code, r.condition)
                + (rain.isEmpty() ? "" : " There's a " + Math.round(r.rain) + " percent chance of rain.");
        return new Answer("It's " + r.temp(r.tempC) + cond + "." + rain).say(spoken).card("weather", place, r.condition, r.temp(r.tempC));
    }
}
