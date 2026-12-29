package dev.ccnc.common;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.util.Log;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * The head unit's telematics weather, in full (current conditions, humidity, wind, rain chance,
 * sun times and the forecast list). Same feed as the launcher's WeatherClient, which documents
 * how it was recovered from the stock home:
 * request broadcast {@code com.hkmc.intent.action.request_weather_update}, reply
 * {@code com.hkmc.intent.action.weather_update} with {@code ReadAndSaveWeatherParcelable}
 * (bootclasspath classes, read by reflection), unit from VehicleSettingProvider/tmu_info ({@link TempUnit}),
 * condition names from the stock launcher's own strings.
 * <p>
 * The current temperature is the car's own outside sensor ({@link CarTemp}) whenever it has a reading, so it is
 * there with no data connection: it replaces the weather service's value, and with no weather report after
 * {@link #CAR_ONLY_MS} a report with only the temperature is sent. A change of the sensor sends the report again.
 * <p>
 * The update is read on a worker (it asks the telematics provider for the unit and the stock launcher for its texts);
 * reports come on the UI thread.
 */
public final class WeatherFeed {

    public static final String TAG = "ccncWeather";

    public static final class Day {
        public String time = "";   // raw weatherTime from the service
        public int code;
        public String condition = "";
        public double minC = Double.NaN, maxC = Double.NaN, rain = Double.NaN;
    }

    public static final class Report {
        public String place = "", updated = "", sunrise = "", sunset = "";
        public int code, humidity = -1;
        public String condition = "";
        public double tempC = Double.NaN, windSpeed = Double.NaN, rain = Double.NaN;
        public boolean fahrenheit;
        /** tempC is the car's outside sensor, not the weather service's */
        public boolean fromCar;
        /** the weather service's own temperature whatever tempC is (NaN if none), and when it came (elapsedRealtime, 0 if none) */
        public double weatherC = Double.NaN;
        public long weatherAt;
        public final List<Day> days = new ArrayList<Day>();

        public boolean hasTemp() { return !Double.isNaN(tempC); }

        public String temp(double c) {
            if (Double.isNaN(c)) return "--";
            return fahrenheit ? Math.round(c * 1.8 + 32) + "°F" : Math.round(c) + "°C";
        }
    }

    public interface Listener { void onReport(Report r); }

    private static final String ACTION_UPDATE = "com.hkmc.intent.action.weather_update";
    private static final String ACTION_REQUEST = "com.hkmc.intent.action.request_weather_update";
    private static final String EXTRA_LIST = "ReadAndSaveWeatherParcelable";
    private static final String STOCK_LAUNCHER = "com.android.launcher3";
    private static final int STRINGS_CLASSIC = 0x7f0a00f5, STRINGS_NEW_GUI = 0x7f0a011d, CODES = 40;
    private static final double NONE = 9999.0;

    /** with no weather report this long after start(), the car's temperature alone is sent */
    private static final long CAR_ONLY_MS = 3000;

    /** One thread for every feed, so reports stay in order; ends when idle. */
    private static final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<Runnable>(), new ThreadFactory() {
                @Override public Thread newThread(Runnable r) { return new Thread(r, "ccncWeather"); }
            });
    static { worker.allowCoreThreadTimeOut(true); }

    private final Context ctx;
    private final Listener listener;
    private boolean registered;
    /** Goes up on stop(): a report still being read then is dropped. */
    private volatile int run;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    /** the last report sent (weather, or the car's temperature alone), sent again when the car's reading changes */
    private Report last;
    private final CarTemp car = new CarTemp(new CarTemp.Listener() {
        @Override public void onCarTemp(double c) {
            if (!registered) return;
            if (last != null) withCar(last);
            else if (waited) carOnly.run();   // the first reading came after the wait, still with no weather
        }
    });
    /** CAR_ONLY_MS has passed since start() */
    private boolean waited;
    private final Runnable carOnly = new Runnable() { @Override public void run() {
        waited = true;
        if (!registered || last != null || Double.isNaN(CarTemp.now())) return;
        final int mine = run;
        worker.execute(new Runnable() { @Override public void run() {
            final Report r = new Report();
            r.fahrenheit = useFahrenheit();
            main.post(new Runnable() { @Override public void run() {
                if (mine == run && last == null) withCar(r);   // else the weather came first
            } });
        } });
    } };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { handle(i); }
    };

    public WeatherFeed(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    public void start() {
        if (!registered) {
            Intent sticky = ctx.registerReceiver(receiver, new IntentFilter(ACTION_UPDATE));
            registered = true;
            if (sticky != null) handle(sticky);
            if (last == null) main.postDelayed(carOnly, CAR_ONLY_MS);
        }
        car.start();   // every time: does nothing once registered, else tries again
        ctx.sendBroadcast(new Intent(ACTION_REQUEST));
    }

    /** Sends r with the car's temperature in place of the weather's, when the car has a recent reading. */
    private void withCar(Report r) {
        double c = CarTemp.now();
        if (!Double.isNaN(c)) { r.tempC = c; r.fromCar = true; }
        if (!r.hasTemp()) return;
        last = r;
        listener.onReport(r);
    }

    public void stop() {
        if (registered) {
            try { ctx.unregisterReceiver(receiver); } catch (IllegalArgumentException ignored) {}
            registered = false;
            run++;
            car.stop();
            main.removeCallbacks(carOnly);
            last = null;
            waited = false;
        }
    }

    private void handle(final Intent i) {
        final int mine = run;
        worker.execute(new Runnable() { @Override public void run() {
            final Report r = read(i);
            if (r != null) main.post(new Runnable() { @Override public void run() { if (mine == run) report(r); } });
        } });
    }

    private void report(Report r) {
        main.removeCallbacks(carOnly);
        if (!Double.isNaN(CarTemp.now())) { withCar(r); return; }
        last = r;
        listener.onReport(r);
    }

    /** The update's report, null when it has none. On the worker. */
    private Report read(Intent i) {
        try {
            i.setExtrasClassLoader(ctx.getClassLoader());
            ArrayList<?> list = i.getParcelableArrayListExtra(EXTRA_LIST);
            if (list == null || list.isEmpty()) return null;
            Object info = first(call(list.get(0), "getmReadAndSaveWeatherInfoList"));
            Object present = info == null ? null : first(call(info, "getmReadAndSavePresentWeatherInfoList"));
            if (present == null) return null;
            Report r = new Report();
            r.fahrenheit = useFahrenheit();
            r.tempC = r.weatherC = valid(num(present, "getValue"));
            r.weatherAt = android.os.SystemClock.elapsedRealtime();
            r.code = (int) num(present, "getIcon");
            r.condition = conditionText(r.code);
            r.humidity = (int) num(present, "getHumidity");
            r.windSpeed = valid(num(present, "getWindspeed"));
            r.rain = valid(num(present, "getRainfallProbability"));
            r.sunrise = str(present, "getSunriseTime");
            r.sunset = str(present, "getSunsetTime");
            r.place = str(info, "getCurrentLocTitle").trim();
            r.updated = str(info, "getUpdatedTime");
            Object fl = call(info, "getmReadAndSaveForecastWeatherInfoList");
            if (fl instanceof List) for (Object f : (List<?>) fl) {
                Day d = new Day();
                d.time = str(f, "getWeatherTime");
                d.code = (int) num(f, "getIcon");
                d.condition = conditionText(d.code);
                d.minC = valid(num(f, "getValueMinTemp"));
                d.maxC = valid(num(f, "getValueMaxTemp"));
                d.rain = valid(num(f, "getRainfallproability"));
                r.days.add(d);
            }
            Log.i(TAG, "report: " + r.place + " " + r.condition + " " + r.tempC + "C hum=" + r.humidity
                    + " wind=" + r.windSpeed + " rain=" + r.rain + " days=" + r.days.size());
            return r;
        } catch (Throwable t) {
            Log.w(TAG, "could not read weather update", t);
            return null;
        }
    }

    private static double valid(double v) { return Double.isNaN(v) || Math.abs(v) >= NONE ? Double.NaN : v; }

    private static double num(Object o, String m) {
        try { return ((Number) call(o, m)).doubleValue(); } catch (Throwable t) { return Double.NaN; }
    }

    private static String str(Object o, String m) {
        try { Object v = call(o, m); return v == null ? "" : v.toString(); } catch (Throwable t) { return ""; }
    }

    private boolean useFahrenheit() {
        Boolean f = TempUnit.fahrenheit(ctx);
        return f != null ? f : Locale.US.getCountry().equals(Locale.getDefault().getCountry());
    }

    // Kept once found (worker only): asked for the current condition and again for every forecast day.
    private static Resources stock;
    private static Boolean newGui;

    private String conditionText(int code) {
        if (code < 1 || code > CODES) return "";
        try {
            if (stock == null) stock = ctx.createPackageContext(STOCK_LAUNCHER, 0).getResources();
            if (newGui == null) newGui = newGui();
            Resources r = stock;
            int[] bases = newGui ? new int[]{STRINGS_NEW_GUI, STRINGS_CLASSIC} : new int[]{STRINGS_CLASSIC, STRINGS_NEW_GUI};
            for (int base : bases) {
                int id = base + code - 1;
                try {
                    if (!"string".equals(r.getResourceTypeName(id))) continue;
                    String s = r.getString(id).replace('\n', ' ').trim();
                    if (!s.isEmpty()) return s;
                } catch (Resources.NotFoundException ignored) {
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "stock launcher strings unavailable", t);
        }
        return "";
    }

    private static boolean newGui() {
        try {
            Class<?> f = Class.forName("com.mobis.config.MobisBuildFeature");
            for (String n : new String[]{"USE_ADVANCEDUI_KIA", "USE_ADVANCEDUI_HYUNDAI",
                    "USE_NEW_GUI_4TH_HYUNDAI", "USE_NEW_GUI_4TH_KIA"}) {
                try {
                    Field fl = f.getField(n);
                    if (fl.getBoolean(null)) return true;
                } catch (NoSuchFieldException ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Object call(Object o, String m) throws Exception { return o.getClass().getMethod(m).invoke(o); }

    private static Object first(Object list) {
        if (!(list instanceof List)) return null;
        List<?> l = (List<?>) list;
        return l.isEmpty() ? null : l.get(0);
    }

    /** ccNC weather artwork per service condition code 1..40 (index 0 unused). */
    private static final String[] CODE_ICON = {"", "clear", "few_clouds", "broken_clouds", "overcast", "cloudy_clearing_later",
            "clear_cloudy_later", "showers", "showers", "showers", "showers", "showers", "showers",
            "getting_cloudy_rain_later", "getting_cloudy_rain_later", "rain_clear_later", "rain_clear_later", "rain_clear_later",
            "cloudy_snow_later", "cloudy_snow_later", "cloudy_snow_later", "getting_cloudy_snow_later", "getting_cloudy_snow_later",
            "snow_clear_later", "snow_clear_later", "snow_clear_later", "rain_snow", "rain_snow", "rain_snow",
            "getting_cloudy_rain_snow_later", "getting_cloudy_rain_snow_later", "snow_rain", "snow_rain", "snow_rain",
            "getting_cloudy_snow_rain_later", "getting_cloudy_snow_rain_later", "rain_snow_clear_later", "rain_snow_clear_later",
            "rain_snow_clear_later", "thunderstorms", "misty"};

    /** ccNC icon name for a service condition code (1..40); null when the code is unknown. */
    public static String iconName(int code) {
        return code >= 1 && code < CODE_ICON.length ? CODE_ICON[code] : null;
    }

    /**
     * ccNC icon name for a condition, matched on the (English) text the stock home shows.
     * Unknown text falls back to the generic overcast cloud.
     */
    public static String iconName(String condition) {
        String c = condition == null ? "" : condition.toLowerCase(Locale.US);
        boolean rain = c.contains("rain") || c.contains("shower") || c.contains("drizzle");
        boolean snow = c.contains("snow") || c.contains("flurr") || c.contains("sleet");
        boolean later = c.contains("later") || c.contains("then");
        if (c.contains("thunder") || c.contains("storm")) return "thunderstorms";
        if (rain && snow) return later ? "rain_snow_clear_later" : "rain_snow";
        if (snow) return c.contains("clear") ? "snow_clear_later" : later ? "cloudy_snow_later" : "snow_rain";
        if (rain) return c.contains("clear") ? "rain_clear_later" : later ? "getting_cloudy_rain_later" : "showers";
        if (c.contains("mist") || c.contains("fog") || c.contains("haze")) return "misty";
        if (c.contains("overcast")) return "overcast";
        if (c.contains("broken") || c.contains("mostly cloud") || c.contains("cloudy")) {
            if (c.contains("clear") && later) return c.startsWith("clear") ? "clear_cloudy_later" : "cloudy_clearing_later";
            return "broken_clouds";
        }
        if (c.contains("few") || c.contains("partly") || c.contains("scattered")) return "few_clouds";
        if (c.contains("clear") || c.contains("sun") || c.contains("fair")) return "clear";
        return "overcast";
    }
}
