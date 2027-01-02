package dev.ccnc.automation;

import dev.ccnc.common.Lang;

import java.util.Locale;

/**
 * What the screens say about triggers and steps, and the pickers' lists. Labels are Title Case. The tables are in English
 * and translated where they are drawn; whole lines (trigger, step, brief, condition...) come in the unit's language.
 */
final class Text {
    private Text() {}

    /** Temperatures shown in Fahrenheit (the car's weather says which; Store keeps the last answer). */
    static volatile boolean fahrenheit;

    // ---- triggers ----

    static final String[] TRIGGER_GROUPS = {"Car", "Climate", "Battery", "Phone", "Media", "Navigation", "Time and Weather", "Devices"};
    static final String[] TRIGGER_GROUP_ICONS = {"vehicle", "climate", "ev", "phone", "media", "navi", "weather", "deviceconnections"};

    static final int TRIGGER_BATTERY = 2;

    /** The trigger page, in order: group, type, a, label, icon. */
    static final Object[][] TRIGGERS = {
            {0, "car_on", 1, "Car Turned On", "vehicle"},
            {0, "car_off", 0, "Car Turned Off", "vehicle"},
            {0, "profile", 1, "Profile Chosen", "userprofile"},
            {0, "gear", 0, "Shifted Out of P", "drive"},
            {0, "gear", 1, "Shifted Into P", "drive"},
            {0, "reverse", 1, "Shifted Into Reverse", "drive"},
            {0, "belt_driver", 1, "Driver Seatbelt Engaged", "vehicle"},
            {0, "belt_driver", 0, "Driver Seatbelt Disengaged", "vehicle"},
            {0, "belt_passenger", 1, "Passenger Seatbelt Engaged", "vehicle"},
            {0, "belt_passenger", 0, "Passenger Seatbelt Disengaged", "vehicle"},
            {0, "star", 0, "Star Button Pressed", "vehicle"},
            {0, "star", 1, "Steering Wheel Star Button Pressed", "vehicle"},
            {0, "valet", 1, "Valet Mode On", "vehicle"},
            {0, "valet", 0, "Valet Mode Off", "vehicle"},
            {1, "hv_power", 1, "Climate", "climate"},
            {1, "hv_auto", 1, "Auto", "climate"},
            {1, "hv_ac", 1, "A/C", "climate"},
            {1, "hv_heat", 1, "Heat", "climate"},
            {1, "hv_temp", 1, "Temperature", "climate"},
            {1, "hv_fan", 1, "Fan Speed", "climate"},
            {1, "hv_flow", 1, "Air Flow", "climate"},
            {1, "hv_recirc", 1, "Recirculation", "climate"},
            {1, "hv_defrost", 1, "Front Defrost", "climate"},
            {1, "hv_rear_defog", 1, "Rear Defog", "climate"},
            {1, "hv_sync", 1, "Sync", "climate"},
            {1, "hv_driver_only", 1, "Driver Only", "climate"},
            {1, "hv_seat_heat", 1, "Seat Heat", "climate"},
            {1, "hv_seat_vent", 1, "Seat Ventilation", "climate"},
            {1, "hv_wheel", 1, "Steering Wheel Heat", "climate"},
            {2, "charge", 1, "Charging Started", "ev"},
            {2, "charge", 0, "Charging Stopped", "ev"},
            {2, "soc", 1, "Battery Reaches", "ev"},
            {2, "soc", 0, "Battery Falls Below", "ev"},
            {2, "range", 0, "Range Falls Below", "eco"},
            {3, "bt", 1, "Phone Connected", "phone"},
            {3, "bt", 0, "Phone Disconnected", "phone"},
            {3, "call", 1, "Call Started", "phone"},
            {3, "call", 0, "Call Ended", "phone"},
            {3, "carplay", 1, "CarPlay Connected", "carplay"},
            {3, "carplay", 0, "CarPlay Disconnected", "carplay"},
            {3, "aa", 1, "Android Auto Connected", "aa"},
            {3, "aa", 0, "Android Auto Disconnected", "aa"},
            {4, "source", 0x2, "Audio Source Changes", "media"},
            {5, "navi", 1, "Navigation Started", "navi"},
            {5, "navi", 2, "Arrived at Destination", "navi_search"},
            {5, "place", 1, "Arrive at a Place", "navi_home"},
            {5, "place", 0, "Leave a Place", "navi_poi"},
            {6, "time", 1, "Time of Day", "calendar"},
            {6, "daynight", 1, "Night Begins", "display"},
            {6, "daynight", 0, "Day Begins", "display"},
            {6, "outside", 1, "Outside Above", "weather"},
            {6, "outside", 0, "Outside Below", "weather"},
            {7, "wifi", 1, "Wi-Fi Connected", "set_wifi"},
            {7, "wifi", 0, "Wi-Fi Disconnected", "set_wifi"},
            {7, "usb", 1, "USB Drive Connected", "usb_music"},
    };

    /** Triggers whose {@code a} is a value (a time, a source), not which way it goes: any a is the same entry. */
    private static final String[] ANY_A = {"time", "car_on", "car_off", "profile", "source", "range", "reverse", "usb"};

    /** Whether the page's entry {@code x} is this trigger. */
    static boolean is(Object[] x, Model.Trigger t) {
        if (!x[1].equals(t.type)) return false;
        if (t.type.equals("ext")) return x[5].equals(t.key);
        if (Hvac.is(t.type)) return true;   // on or off, above or below: chosen after
        for (String y : ANY_A) if (y.equals(t.type)) return true;
        return (Integer) x[2] == t.a;
    }

    /** The trigger's name on the page ("Battery Reaches"), without its value. */
    static String triggerName(Model.Trigger t) {
        if (t.type.equals("ext")) return t.label;
        for (Object[] x : TRIGGERS) if (is(x, t)) return (String) x[3];
        return t.type;
    }

    /** The whole trigger in one line: "Battery Reaches 80%", "“Pixel 8” Connected". */
    static String trigger(Model.Trigger t) {
        String base = Lang.part(triggerName(t));
        String y = t.type;
        if (y.equals("time")) return clock(t.a) + " " + days(t.b);
        if (y.equals("hv_flow")) return Lang.f("Air Flow Changes to {}", airflow(t.a));
        if (y.equals("hv_fan")) return way("Fan Speed", t.a == 1, String.valueOf(t.b));
        if (y.equals("hv_temp")) return way(tempSide(t.label) + " Temperature", t.a == 1, degrees(t.b));
        if (t.a == 1 && Hvac.seat(y) && Hvac.level(t.label) > 0) return Lang.f("{} Set to {}", climate(y, t.b), LEVELS[Hvac.level(t.label)]);
        if (Hvac.is(y)) return Lang.f(t.a == 1 ? "{} Turned On" : "{} Turned Off", climate(y, t.b));
        if (y.equals("outside")) return way(outside(t.label), t.a == 1, degrees(t.b * 10));
        if (y.equals("place")) return Lang.f(t.a == 1 ? "Arrive at {}" : "Leave {}", place(t));
        if (y.equals("soc")) return base + " " + t.b + "%";
        if (y.equals("range")) return base + " " + t.b + " " + rangeUnit();
        if (y.equals("source")) return Lang.f("Audio Source Changes to {}", sourceName(t.a));
        if (y.equals("charge") && t.a == 1 && t.b != 0) return Lang.part(t.b == 2 ? "DC Fast Charging Started" : "AC Charging Started");
        String named = t.label == null ? "" : t.label.trim();
        if (y.equals("bt") && !named.isEmpty()) return Lang.f(t.a == 1 ? "“{}” Connected" : "“{}” Disconnected", Lang.asIs(named));
        if (y.equals("profile") && t.b > 0 && !named.isEmpty()) return Lang.f("{} Chosen", Lang.driver(named));
        if (device(y) != null && !named.isEmpty()) return base + " · “" + named + "”";
        return base;
    }

    /** "Fan Speed Above 4". */
    private static String way(String what, boolean above, String value) { return Lang.f(above ? "{} Above {}" : "{} Below {}", what, value); }

    static String airflow(int a) { return AIRFLOW[a >= 1 && a < AIRFLOW.length ? a : 1]; }

    /** Whose temperature: "Driver" or "Passenger". */
    static String tempSide(String side) { return "passenger".equals(side) ? "Passenger" : "Driver"; }

    static final String[] SEAT_NAMES = {"Driver", "Passenger", "Rear"};   // Hvac.SEATS

    /** A climate switch by its key: "Auto", "Passenger Seat Heat". */
    static String climate(String key, int seat) {
        for (Object[] x : TRIGGERS) if (x[1].equals(key))
            return Lang.part((Hvac.seat(key) ? SEAT_NAMES[Math.max(0, Math.min(2, seat))] + " " : "") + x[3]);
        return Lang.part("Climate");
    }

    /** A climate switch without its seat: "Seat Heat". */
    static String climateName(String key) {
        for (Object[] x : TRIGGERS) if (x[1].equals(key)) return Lang.part((String) x[3]);
        return Lang.part("Climate");
    }

    /** An on / off step's name: "Front Defrost". */
    static String stepName(String type) {
        for (Object[][] g : STEPS) for (Object[] x : g) if (x[0].equals(type)) return Lang.part((String) x[3]);
        return type;
    }

    /** A climate trigger's value, beside its name: "On", "Above 4", "Rear Off", "Passenger Above 22°", "Feet". */
    static String climateValue(Model.Trigger t) {
        if (t.type.equals("hv_flow")) return airflow(t.a);
        if (t.type.equals("hv_fan")) return Lang.f(t.a == 1 ? "Above {}" : "Below {}", t.b);
        if (t.type.equals("hv_temp")) return way(tempSide(t.label), t.a == 1, degrees(t.b));
        return Hvac.seat(t.type) ? pair(SEAT_NAMES[Math.max(0, Math.min(2, t.b))], t.a == 1 && Hvac.level(t.label) > 0 ? LEVELS[Hvac.level(t.label)] : onOff(t.a)) : Lang.part(onOff(t.a));
    }

    /** Triggers that can be for one phone or network: what the row is called, or null. */
    static String device(String type) {
        if (type.equals("bt") || type.equals("call") || type.equals("carplay") || type.equals("aa")) return "Phone";
        if (type.equals("wifi")) return "Network";
        return null;
    }

    /** "Any Phone" / "Any Network" when no device is named. */
    static String deviceValue(Model.Trigger t) {
        String n = t.label == null ? "" : t.label.trim();
        return n.isEmpty() ? Lang.part("Any " + device(t.type)) : Lang.asIs(n);
    }

    /** A Wi-Fi name as Android gives it ("\"Home\"", "<unknown ssid>"): the plain name, or "". */
    static String ssid(String s) {
        if (s == null) return "";
        s = s.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
        return s.equalsIgnoreCase("<unknown ssid>") || s.equals("0x") ? "" : s;
    }

    /** The car's distance unit, as its range is read (Signals keeps the last one). */
    static String rangeUnit() { return Signals.miles ? "mi" : "km"; }

    /** Charging start: which kind. */
    static final String[] CHARGE_KINDS = {"Any Charging", "AC Charging", "DC Fast Charging"};

    /** The trigger's detail line: the delay, if any. */
    static String delay(int min) { return min <= 0 ? Lang.part("Right Away") : Lang.f("{} min Later", min); }

    static String place(Model.Trigger t) {
        if (t.b == 0) return "Home";
        if (t.b == 1) return "Work";
        return t.label == null || t.label.trim().isEmpty() ? "Saved Spot" : Lang.asIs(t.label.trim());
    }

    static String icon(Model.Trigger t) {
        if (t.type.equals("ext")) return APP_ICON;
        if (t.type.equals("place")) return t.b == 0 ? "navi_home" : t.b == 1 ? "navi_office" : "navi_poi";
        for (Object[] x : TRIGGERS) if (is(x, t)) return (String) x[4];
        return "setup";
    }

    static String clock(int minute) {
        int h = minute / 60, m = minute % 60;
        boolean h24 = android.text.format.DateFormat.is24HourFormat(App.ctx());
        if (h24) return String.format(Locale.US, "%02d:%02d", h, m);
        return String.format(Locale.US, "%d:%02d %s", h % 12 == 0 ? 12 : h % 12, m, h < 12 ? "AM" : "PM");
    }

    static final String[] DAY = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};

    static String days(int mask) {
        mask &= 0x7f;
        if (mask == 0x7f || mask == 0) return Lang.part("Every Day");
        if (mask == 0x3e) return Lang.part("Weekdays");
        if (mask == 0x41) return Lang.part("Weekends");
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 7; i++) { int d = i % 7; if ((mask & (1 << d)) != 0) b.append(b.length() == 0 ? "" : " ").append(Lang.part(DAY[d])); }
        return b.toString();
    }

    /** A temperature in tenths of C as the car shows it: "22.5°" or "72°". */
    static String degrees(int tenthsC) {
        if (fahrenheit) return Math.round(tenthsC / 10f * 1.8f + 32) + "°";
        return Model.tenths(tenthsC) + "°";
    }

    // ---- steps ----

    static final String[] GROUPS = {"Climate", "Seats and Windows", "Media and Sound", "Display", "Head-Up Display", "Lights", "Vehicle", "Battery", "Other", "Climate Conditions", "Conditions"};
    static final String[] GROUP_ICONS = {"climate", "customization_frs", "media", "display", "set_cluster_hud", "light", "vehicle", "ev", "setup", "climate", "general"};
    /** Per group: the page ccNC Settings files a car setting under (AutoSettings), "" for none. */
    static final String[] GROUP_KEYS = {"climate", "seats", "sound", "display", "hud", "lights", "vehicle", "ev", "", "", ""};
    static final int BATTERY = 7;
    /** Other apps' triggers, steps and conditions. */
    static final String APP_ICON = "general";

    /** Per group: type, a, s, label (a and s are the defaults the step starts with). */
    static final Object[][][] STEPS = {
            {
                    {"climate", 1, "", "Climate On or Off"},
                    {"auto", 1, "", "Auto"},
                    {"temp", 220, "both", "Temperature"},
                    {"fan", 4, "", "Fan Speed"},
                    {"ac", 1, "", "A/C"},
                    {"heat_mode", 1, "", "Heat"},
                    {"airflow", 1, "", "Air Flow"},
                    {"recirc", 1, "", "Recirculation"},
                    {"defrost", 1, "", "Front Defrost"},
                    {"rear_defog", 1, "", "Rear Defog"},
                    {"sync", 1, "", "Sync"},
                    {"driver_only", 1, "", "Driver Only"},
            },
            {
                    {"seat_heat", 3, "driver", "Seat Heat"},
                    {"seat_vent", 3, "driver", "Seat Ventilation"},
                    {"wheel", 1, "", "Steering Wheel Heat"},
                    // a: Windows.UP / QUARTER / HALF / DOWN; s: driver / passenger / both
                    {"window", 6, "both", "Close Front Windows"},
                    {"window", 5, "both", "Open Front Windows"},
            },
            {
                    {"source", 0x2, "", "Source"},
                    {"play", 1, "", "Play or Pause"},
                    {"volume", 12, "", "Volume"},
            },
            {}, {}, {}, {},   // Display, Head-Up Display, Lights, Vehicle: this car's own settings (CarSettings)
            {
                    {"battery", 1, "", "Battery Conditioning"},
            },
            {
                    {"wait", 30, "", "Wait"},
                    {"notice", 0, "", "Show a Notice"},
                    {"app", 0, "", "Open an App"},
            },
            {
                    // Hvac's keys
                    {"if", 0, "hv_power", "Climate"},
                    {"if", 0, "hv_auto", "Auto"},
                    {"if", 0, "hv_ac", "A/C"},
                    {"if", 0, "hv_heat", "Heat"},
                    {"if", 220, "hv_temp_above", "Temperature"},
                    {"if", 4, "hv_fan_above", "Fan Speed"},
                    {"if", 1, "hv_flow", "Air Flow"},
                    {"if", 0, "hv_recirc", "Recirculation"},
                    {"if", 0, "hv_defrost", "Front Defrost"},
                    {"if", 0, "hv_rear_defog", "Rear Defog"},
                    {"if", 0, "hv_sync", "Sync"},
                    {"if", 0, "hv_driver_only", "Driver Only"},
                    {"if", 0, "hv_seat_heat", "Seat Heat"},
                    {"if", 0, "hv_seat_vent", "Seat Ventilation"},
                    {"if", 0, "hv_wheel", "Steering Wheel Heat"},
            },
            {
                    // a: whole degrees C x 10; s: above / below / night / day
                    {"if", 200, "above", "Outside Temperature"},
                    {"if", 0, "night", "Day or Night"},
                    {"if", 0, "parked", "Gear"},
                    {"if", 0, "belt_driver", "Driver Seatbelt"},
                    {"if", 0, "belt_passenger", "Passenger Seatbelt"},
                    {"if", 0, "charging", "Charging"},
                    {"if", 50, "soc_above", "Battery Level"},
                    {"if", 0, Model.FRONT, "App on Screen"},
                    {"if", 0, "carplay", "CarPlay"},
                    {"if", 0, "aa", "Android Auto"},
                    {"if", 0, "call", "Phone Call"},
                    {"if", Model.between(22 * 60, 7 * 60), "time", "Time of Day"},
                    {"if", 0x3e, "days", "Day of the Week"},
                    {"if", 100, "range_below", "Range"},
                    {"if", 0, "navi", "Navigation"},
                    {"if", 0, "wifi", "Wi-Fi"},
            },
    };

    static final String[] SIDES = {"driver", "passenger", "both", "rear"};
    static final String[] SIDE_NAMES = {"Driver", "Passenger", "Both Front", "Rear"};
    static final String[] LEVELS = {"Off", "Low", "Medium", "High"};
    static final String[] AIRFLOW = {"", "Face", "Face and Feet", "Feet", "Feet and Windshield"};
    /** Source picker: car mode (or a screen) and name. */
    static final int[] SOURCES = {0x2, 0x4, 0xd, 0x36, 0x73, 0x74, Model.USB_APP, Model.SCREEN_CARPLAY, Model.SCREEN_AA};
    static final String[] SOURCE_NAMES = {"FM Radio", "AM Radio", "SiriusXM", "Bluetooth Audio", "CarPlay Audio", "Android Auto Audio",
            "USB Music", "CarPlay Screen", "Android Auto Screen"};

    static String sideName(String s) {
        for (int i = 0; i < SIDES.length; i++) if (SIDES[i].equals(s)) return SIDE_NAMES[i];
        return SIDE_NAMES[0];
    }

    static String sourceName(int mode) {
        for (int i = 0; i < SOURCES.length; i++) if (SOURCES[i] == mode) return SOURCE_NAMES[i];
        return "Source";
    }

    static String onOff(int a) { return a != 0 ? "On" : "Off"; }

    /** "Rear Off": each word in the unit's language. */
    private static String pair(String a, String b) { return Lang.part(a) + " " + Lang.part(b); }

    /** "Seat Heat · Driver · High": each part in the unit's language. */
    private static String dots(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (!p.isEmpty()) b.append(b.length() == 0 ? "" : " · ").append(Lang.part(p));
        return b.toString();
    }

    static final String[] WINDOW_SIDES = {"driver", "passenger", "both"};
    static final String[] WINDOW_NAMES = {"Driver's Window", "Passenger's Window", "Both Front Windows"};

    static String windowName(String s) {
        for (int i = 0; i < WINDOW_SIDES.length; i++) if (WINDOW_SIDES[i].equals(s)) return WINDOW_NAMES[i];
        return WINDOW_NAMES[2];
    }

    /** One line for a step: "Seat Heat · Driver · High". */
    static String step(Model.Step x) {
        String y = x.type;
        if (y.equals("climate")) return Lang.part(x.a != 0 ? "Climate On (Auto)" : "Climate Off");
        if (y.equals("temp")) return dots(pair("Temperature", degrees(x.a)), x.s.equals("both") ? "Both Sides" : sideName(x.s));
        if (y.equals("fan")) return pair("Fan Speed", String.valueOf(x.a));
        if (y.equals("ac")) return pair("A/C", onOff(x.a));
        if (y.equals("auto")) return pair("Auto", onOff(x.a));
        if (y.equals("heat_mode")) return pair("Heat", onOff(x.a));
        if (y.equals("recirc")) return pair("Recirculation", onOff(x.a));
        if (y.equals("window")) {
            int c = Windows.cmd(x.a);
            return dots(Lang.f(c == Windows.UP ? "Close {}" : "Open {}", windowName(x.s)), c == Windows.QUARTER ? "A Little" : c == Windows.HALF ? "Halfway" : "");
        }
        if (y.equals("airflow")) return dots("Air Flow", airflow(x.a));
        if (y.equals("defrost")) return pair("Front Defrost", onOff(x.a));
        if (y.equals("rear_defog")) return pair("Rear Defog", onOff(x.a));
        if (y.equals("sync")) return pair("Sync", onOff(x.a));
        if (y.equals("driver_only")) return pair("Driver Only", onOff(x.a));
        if (y.equals("seat_heat") || y.equals("seat_vent"))
            return dots(y.equals("seat_heat") ? "Seat Heat" : "Seat Ventilation", sideName(x.s), LEVELS[Math.max(0, Math.min(3, x.a))]);
        if (y.equals("wheel")) return pair("Steering Wheel Heat", onOff(x.a));
        if (y.equals("set") || y.equals("ext")) {
            return dots(CarSettings.label(x), CarSettings.value(x));
        }
        if (y.equals("battery")) return Lang.part(x.a != 0 ? "Start Battery Conditioning" : "Stop Battery Conditioning");
        if (y.equals("source")) return dots("Source", sourceName(x.a));
        if (y.equals("play")) return Lang.part(x.a != 0 ? "Play" : "Pause");
        if (y.equals("volume")) return pair("Volume", String.valueOf(x.a));
        if (y.equals("app")) return Lang.f("Open {}", x.t.isEmpty() ? "an App" : Lang.asIs(Lang.t(x.t)));
        if (y.equals("notice")) return x.s.isEmpty() ? Lang.part("Show a Notice") : Lang.part("Notice") + " · “" + x.s + "”";
        if (y.equals("wait")) return pair("Wait", duration(x.a));
        if (y.equals("if")) return condition(x);
        if (y.equals("else")) return Lang.part("Otherwise");
        if (y.equals("end")) return Lang.part("End If");
        return y;
    }

    /**
     * A step's line on a routine card (about 22 characters fit): what it sets first, then where, so the end that gets
     * cut off is the least important part. The editor shows step()'s full wording.
     */
    static String brief(Model.Step x) {
        String y = x.type;
        if (y.equals("temp")) return dots(pair("Temp", degrees(x.a)), x.s.equals("both") ? "Both Sides" : sideName(x.s));
        if (y.equals("seat_heat") || y.equals("seat_vent"))
            return dots(pair(y.equals("seat_heat") ? "Seat Heat" : "Seat Vent", LEVELS[Math.max(0, Math.min(3, x.a))]), x.s.equals("both") ? "Both" : sideName(x.s));
        if (y.equals("wheel")) return pair("Wheel Heat", onOff(x.a));
        if (y.equals("window")) {
            int c = Windows.cmd(x.a);
            String which = x.s.equals("driver") ? "Driver Window" : x.s.equals("passenger") ? "Passenger Window" : "Front Windows";
            if (c == Windows.UP) return Lang.f("Close {}", which);
            if (c == Windows.DOWN) return Lang.f("Open {}", which);
            return dots(c == Windows.QUARTER ? "Open a Little" : "Open Halfway", which);
        }
        if (y.equals("set") || y.equals("ext")) {
            String l = Lang.part(CarSettings.label(x)), v = Lang.part(CarSettings.value(x));
            return v.isEmpty() ? l : l.length() + v.length() < 22 ? l + " " + v : v + " · " + l;
        }
        if (y.equals("battery")) return pair("Battery Conditioning", onOff(x.a));
        if (y.equals("if")) {
            boolean not = x.s.startsWith("!");
            String k = not ? x.s.substring(1) : x.s;
            if (k.equals("carplay")) return Lang.part(not ? "If No CarPlay" : "If CarPlay");
            if (k.equals("aa")) return Lang.part(not ? "If No Android Auto" : "If Android Auto");
            if (k.equals("belt_driver")) return Lang.part(not ? "If No Driver Belt" : "If Driver Belt");
            if (k.equals("belt_passenger")) return Lang.part(not ? "If No Passenger Belt" : "If Passenger Belt");
        }
        return step(x);
    }

    /** Where an outside temperature comes from: the choices, and what is kept for each. */
    static final String[] TEMP_FROM = {"Automatic", "Car Sensor", "Weather"};
    static final String[] TEMP_FROM_KEYS = {"", Model.SENSOR, Model.WEATHER};

    /** The index of a kept choice in TEMP_FROM; anything unknown is Automatic. */
    static int tempFrom(String key) { return Math.max(0, java.util.Arrays.asList(TEMP_FROM_KEYS).indexOf(key)); }

    /** What a line calls the temperature: "Outside", or its chosen source first so a card doesn't cut it off. */
    private static String outside(String key) { int i = tempFrom(key); return i == 0 ? "Outside" : TEMP_FROM[i]; }

    /** An If step's line. A condition key with "!" in front is its opposite. */
    static String condition(Model.Step x) {
        String p = phrase(x);
        return p.isEmpty() ? Lang.part("If") : Lang.part("If") + " " + p;
    }

    /** What an If asks, without the "If": "in P", "Fan Speed Above 4". */
    private static String phrase(Model.Step x) {
        boolean not = x.s.startsWith("!");
        String k = not ? x.s.substring(1) : x.s;
        if (k.equals("night")) return Lang.part("It's Night");
        if (k.startsWith("hv_fan")) return way("Fan Speed", k.endsWith("_above"), String.valueOf(x.a));
        if (k.startsWith("hv_temp")) return way(tempSide(x.t) + " Temperature", k.endsWith("_above"), degrees(x.a));
        if (k.equals("hv_flow")) return Lang.f("Air Flow Is {}", airflow(x.a));
        if (!not && Hvac.seat(k) && Hvac.level(x.t) > 0) return Lang.f("{} Is {}", climate(k, x.a), LEVELS[Hvac.level(x.t)]);
        if (Hvac.is(k)) return Lang.f(not ? "{} Is Off" : "{} Is On", climate(k, x.a));
        if (k.startsWith(Model.FRONT)) return Lang.f("{} Is on Screen", x.t.isEmpty() ? "App" : Lang.asIs(Lang.t(x.t)));
        if (k.equals("day")) return Lang.part("It's Day");
        if (k.equals("above") || k.equals("below")) return way(outside(x.t), k.equals("above"), degrees(x.a));
        if (k.equals("soc_above")) return way("Battery", true, x.a + "%");
        if (k.equals("soc_below")) return way("Battery", false, x.a + "%");
        if (k.equals("range_above")) return way("Range", true, x.a + " " + rangeUnit());
        if (k.equals("range_below")) return way("Range", false, x.a + " " + rangeUnit());
        if (k.equals("time")) return Lang.f("{} to {}", clock(x.a / 1440), clock(x.a % 1440));
        if (k.equals("days")) return days(x.a);
        if (k.equals("navi")) return Lang.part(not ? "Not Navigating" : "Navigating");
        if (k.equals("wifi")) return Lang.part(not ? "Not on Wi-Fi" : "on Wi-Fi");
        if (k.equals("parked")) return Lang.part(not ? "Not in P" : "in P");
        if (k.equals("belt_driver")) return Lang.part(not ? "Driver Seatbelt Disengaged" : "Driver Seatbelt Engaged");
        if (k.equals("belt_passenger")) return Lang.part(not ? "Passenger Seatbelt Disengaged" : "Passenger Seatbelt Engaged");
        if (k.equals("charging")) return Lang.part(not ? "Not Charging" : "Charging");
        if (k.equals("carplay")) return Lang.part(not ? "CarPlay Isn't Connected" : "CarPlay Is Connected");
        if (k.equals("aa")) return Lang.part(not ? "Android Auto Isn't Connected" : "Android Auto Is Connected");
        if (k.equals("call")) return Lang.part(not ? "Not on a Call" : "on a Call");
        if (k.startsWith("ext/")) return Lang.part(not ? CarSettings.value(x) : CarSettings.label(x));
        return "";
    }

    /** The two ways an on / off condition can be asked, for its picker: {yes, no}. */
    static String[] conditionChoices(String k) {
        Model.Step yes = new Model.Step("if", 0, k), no = new Model.Step("if", 0, "!" + k);
        return new String[]{cap(phrase(yes)), cap(phrase(no))};
    }

    private static String cap(String s) { return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1); }

    /** A condition's name on the step page ("Gear", "Phone Call"). */
    static String conditionTitle(String k) {
        for (Object[] x : STEPS[STEPS.length - 1]) if (x[2].equals(k)) return (String) x[3];
        return "If";
    }

    /** A car setting's icon, from its id and its page (null: looked up). */
    static String settingIcon(String id, String group) {
        if (id.startsWith("ev:")) return "ev";
        if (id.startsWith("hud:")) return "set_cluster_hud";
        if (id.startsWith("snd:") || id.startsWith("sound:")) return "sound";
        if (id.equals("theme:ccnc") || id.equals("theme:accent")) return "themelayout";
        if (id.startsWith("theme:")) return "set_cluster_hud";
        if (id.startsWith("disp:")) return "display";
        if (group == null) { CarSettings.Item x = CarSettings.find(App.ctx(), id); group = x == null ? "vehicle" : x.group; }
        for (int g = 0; g < GROUP_KEYS.length; g++) if (GROUP_KEYS[g].equals(group)) return g == 2 ? "sound" : GROUP_ICONS[g];
        return "vehicle";
    }

    static String duration(int s) {
        if (s < 60) return s + " s";
        return s % 60 == 0 ? s / 60 + " min" : s / 60 + " min " + s % 60 + " s";
    }

    static String icon(Model.Step x) {
        String y = x.type;
        if (y.equals("seat_heat") || y.equals("seat_vent") || y.equals("wheel")) return "climate";
        if (y.equals("battery")) return "ev";
        if (y.equals("set")) return settingIcon(x.s, null);
        if (y.equals("window")) return "vehicle";
        if (y.equals("source") && x.a == Model.SCREEN_CARPLAY) return "carplay";
        if (y.equals("source") && x.a == Model.SCREEN_AA) return "aa";
        if (y.equals("source") || y.equals("play")) return "media";
        if (y.equals("volume")) return "sound";
        if (y.equals("app")) return "general";
        if (y.equals("ext")) return APP_ICON;
        if (y.equals("notice")) return "notifications";
        if (y.equals("wait")) return "calendar";
        if (y.equals("if")) {
            String k = x.s.startsWith("!") ? x.s.substring(1) : x.s;
            if (Hvac.is(k)) return "climate";
            if (k.startsWith(Model.FRONT)) return Apps.androidAuto(k.substring(Model.FRONT.length())) ? "aa" : Apps.projection(k.substring(Model.FRONT.length())) ? "carplay" : APP_ICON;
            if (k.equals("night") || k.equals("day")) return "display";
            if (k.equals("parked")) return "drive";
            if (k.startsWith("belt_")) return "vehicle";
            if (k.equals("charging") || k.startsWith("soc")) return "ev";
            if (k.startsWith("range")) return "eco";
            if (k.equals("time") || k.equals("days")) return "calendar";
            if (k.equals("navi")) return "navi";
            if (k.equals("wifi")) return "set_wifi";
            if (k.equals("carplay")) return "carplay";
            if (k.equals("aa")) return "aa";
            if (k.equals("call")) return "phone";
            if (k.startsWith("ext/")) return APP_ICON;
            return "weather";
        }
        if (y.equals("else") || y.equals("end")) return null;
        return "climate";
    }
}
