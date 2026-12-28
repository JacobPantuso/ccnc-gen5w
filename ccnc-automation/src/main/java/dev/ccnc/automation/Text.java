package dev.ccnc.automation;

import java.util.Locale;

/** What the screens say about triggers and steps, and the pickers' lists. Labels are Title Case. */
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
        String base = triggerName(t);
        String y = t.type;
        if (y.equals("time")) return clock(t.a) + " " + days(t.b);
        if (y.equals("hv_flow")) return "Air Flow Changes to " + airflow(t.a);
        if (y.equals("hv_fan")) return "Fan Speed" + way(t.a) + t.b;
        if (y.equals("hv_temp")) return tempSide(t.label) + " Temperature" + way(t.a) + degrees(t.b);
        if (Hvac.is(y)) return climate(y, t.b) + (t.a == 1 ? " Turned On" : " Turned Off");
        if (y.equals("outside")) return outside(t.label) + (t.a == 1 ? " Above " : " Below ") + degrees(t.b * 10);
        if (y.equals("place")) return (t.a == 1 ? "Arrive at " : "Leave ") + place(t);
        if (y.equals("soc")) return base + " " + t.b + "%";
        if (y.equals("range")) return base + " " + t.b + " " + rangeUnit();
        if (y.equals("source")) return "Audio Source Changes to " + sourceName(t.a);
        if (y.equals("charge") && t.a == 1 && t.b != 0) return (t.b == 2 ? "DC Fast" : "AC") + " Charging Started";
        String named = t.label == null ? "" : t.label.trim();
        if (y.equals("bt") && !named.isEmpty()) return "“" + named + "” " + (t.a == 1 ? "Connected" : "Disconnected");
        if (y.equals("profile") && t.b > 0 && !named.isEmpty()) return named + " Chosen";
        if (device(y) != null && !named.isEmpty()) return base + " · “" + named + "”";
        return base;
    }

    private static String way(int above) { return above == 1 ? " Above " : " Below "; }

    static String airflow(int a) { return AIRFLOW[a >= 1 && a < AIRFLOW.length ? a : 1]; }

    /** Whose temperature: "Driver" or "Passenger". */
    static String tempSide(String side) { return "passenger".equals(side) ? "Passenger" : "Driver"; }

    static final String[] SEAT_NAMES = {"Driver", "Passenger", "Rear"};   // Hvac.SEATS

    /** A climate switch by its key: "Auto", "Passenger Seat Heat". */
    static String climate(String key, int seat) {
        for (Object[] x : TRIGGERS) if (x[1].equals(key))
            return (Hvac.seat(key) ? SEAT_NAMES[Math.max(0, Math.min(2, seat))] + " " : "") + x[3];
        return "Climate";
    }

    /** A climate trigger's value, beside its name: "On", "Above 4", "Rear Off", "Passenger Above 22°", "Feet". */
    static String climateValue(Model.Trigger t) {
        if (t.type.equals("hv_flow")) return airflow(t.a);
        if (t.type.equals("hv_fan")) return way(t.a).trim() + " " + t.b;
        if (t.type.equals("hv_temp")) return tempSide(t.label) + way(t.a) + degrees(t.b);
        return (Hvac.seat(t.type) ? SEAT_NAMES[Math.max(0, Math.min(2, t.b))] + " " : "") + onOff(t.a);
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
        return n.isEmpty() ? "Any " + device(t.type) : n;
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
    static String delay(int min) { return min <= 0 ? "Right Away" : min + " min Later"; }

    static String place(Model.Trigger t) {
        if (t.b == 0) return "Home";
        if (t.b == 1) return "Work";
        return t.label == null || t.label.trim().isEmpty() ? "Saved Spot" : t.label.trim();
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
        if (mask == 0x7f || mask == 0) return "Every Day";
        if (mask == 0x3e) return "Weekdays";
        if (mask == 0x41) return "Weekends";
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 7; i++) { int d = i % 7; if ((mask & (1 << d)) != 0) b.append(b.length() == 0 ? "" : " ").append(DAY[d]); }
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

    static final String[] WINDOW_SIDES = {"driver", "passenger", "both"};
    static final String[] WINDOW_NAMES = {"Driver's Window", "Passenger's Window", "Both Front Windows"};

    static String windowName(String s) {
        for (int i = 0; i < WINDOW_SIDES.length; i++) if (WINDOW_SIDES[i].equals(s)) return WINDOW_NAMES[i];
        return WINDOW_NAMES[2];
    }

    /** One line for a step: "Seat Heat · Driver · High". */
    static String step(Model.Step x) {
        String y = x.type;
        if (y.equals("climate")) return x.a != 0 ? "Climate On (Auto)" : "Climate Off";
        if (y.equals("temp")) return "Temperature " + degrees(x.a) + " · " + (x.s.equals("both") ? "Both Sides" : sideName(x.s));
        if (y.equals("fan")) return "Fan Speed " + x.a;
        if (y.equals("ac")) return "A/C " + onOff(x.a);
        if (y.equals("auto")) return "Auto " + onOff(x.a);
        if (y.equals("heat_mode")) return "Heat " + onOff(x.a);
        if (y.equals("recirc")) return "Recirculation " + onOff(x.a);
        if (y.equals("window")) {
            int c = Windows.cmd(x.a);
            return (c == Windows.UP ? "Close " : "Open ") + windowName(x.s) + (c == Windows.QUARTER ? " · A Little" : c == Windows.HALF ? " · Halfway" : "");
        }
        if (y.equals("airflow")) return "Air Flow · " + airflow(x.a);
        if (y.equals("defrost")) return "Front Defrost " + onOff(x.a);
        if (y.equals("sync")) return "Sync " + onOff(x.a);
        if (y.equals("driver_only")) return "Driver Only " + onOff(x.a);
        if (y.equals("seat_heat") || y.equals("seat_vent"))
            return (y.equals("seat_heat") ? "Seat Heat" : "Seat Ventilation") + " · " + sideName(x.s) + " · " + LEVELS[Math.max(0, Math.min(3, x.a))];
        if (y.equals("wheel")) return "Steering Wheel Heat " + onOff(x.a);
        if (y.equals("set") || y.equals("ext")) {
            String v = CarSettings.value(x);
            return CarSettings.label(x) + (v.isEmpty() ? "" : " · " + v);
        }
        if (y.equals("battery")) return x.a != 0 ? "Start Battery Conditioning" : "Stop Battery Conditioning";
        if (y.equals("source")) return "Source · " + sourceName(x.a);
        if (y.equals("play")) return x.a != 0 ? "Play" : "Pause";
        if (y.equals("volume")) return "Volume " + x.a;
        if (y.equals("app")) return "Open " + (x.t.isEmpty() ? "an App" : x.t);
        if (y.equals("notice")) return x.s.isEmpty() ? "Show a Notice" : "Notice · “" + x.s + "”";
        if (y.equals("wait")) return "Wait " + duration(x.a);
        if (y.equals("if")) return condition(x);
        if (y.equals("else")) return "Otherwise";
        if (y.equals("end")) return "End If";
        return y;
    }

    /**
     * A step's line on a routine card (about 22 characters fit): what it sets first, then where, so the end that gets
     * cut off is the least important part. The editor shows step()'s full wording.
     */
    static String brief(Model.Step x) {
        String y = x.type;
        if (y.equals("temp")) return "Temp " + degrees(x.a) + " · " + (x.s.equals("both") ? "Both Sides" : sideName(x.s));
        if (y.equals("seat_heat") || y.equals("seat_vent"))
            return (y.equals("seat_heat") ? "Seat Heat " : "Seat Vent ") + LEVELS[Math.max(0, Math.min(3, x.a))] + " · " + sideName(x.s).replace("Both Front", "Both");
        if (y.equals("wheel")) return "Wheel Heat " + onOff(x.a);
        if (y.equals("window")) {
            int c = Windows.cmd(x.a);
            String which = x.s.equals("driver") ? "Driver Window" : x.s.equals("passenger") ? "Passenger Window" : "Front Windows";
            if (c == Windows.UP) return "Close " + which;
            if (c == Windows.DOWN) return "Open " + which;
            return "Open " + (c == Windows.QUARTER ? "a Little" : "Halfway") + " · " + which;
        }
        if (y.equals("set") || y.equals("ext")) {
            String l = CarSettings.label(x), v = CarSettings.value(x);
            return v.isEmpty() ? l : l.length() + v.length() < 22 ? l + " " + v : v + " · " + l;
        }
        if (y.equals("battery")) return "Battery Conditioning " + onOff(x.a);
        if (y.equals("if")) {
            boolean not = x.s.startsWith("!");
            String k = not ? x.s.substring(1) : x.s;
            if (k.equals("carplay")) return not ? "If No CarPlay" : "If CarPlay";
            if (k.equals("aa")) return not ? "If No Android Auto" : "If Android Auto";
            if (k.equals("belt_driver")) return not ? "If No Driver Belt" : "If Driver Belt";
            if (k.equals("belt_passenger")) return not ? "If No Passenger Belt" : "If Passenger Belt";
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
        boolean not = x.s.startsWith("!");
        String k = not ? x.s.substring(1) : x.s;
        if (k.equals("night")) return "If It's Night";
        if (k.startsWith("hv_fan")) return "If Fan Speed" + way(k.endsWith("_above") ? 1 : 0) + x.a;
        if (k.startsWith("hv_temp")) return "If " + tempSide(x.t) + " Temperature" + way(k.endsWith("_above") ? 1 : 0) + degrees(x.a);
        if (k.equals("hv_flow")) return "If Air Flow Is " + airflow(x.a);
        if (Hvac.is(k)) return "If " + climate(k, x.a) + (not ? " Is Off" : " Is On");
        if (k.equals("day")) return "If It's Day";
        if (k.equals("above") || k.equals("below")) return "If " + outside(x.t) + (k.equals("below") ? " Below " : " Above ") + degrees(x.a);
        if (k.equals("soc_above")) return "If Battery Above " + x.a + "%";
        if (k.equals("soc_below")) return "If Battery Below " + x.a + "%";
        if (k.equals("range_above")) return "If Range Above " + x.a + " " + rangeUnit();
        if (k.equals("range_below")) return "If Range Below " + x.a + " " + rangeUnit();
        if (k.equals("time")) return "If " + clock(x.a / 1440) + " to " + clock(x.a % 1440);
        if (k.equals("days")) return "If " + days(x.a);
        if (k.equals("navi")) return not ? "If Not Navigating" : "If Navigating";
        if (k.equals("wifi")) return not ? "If Not on Wi-Fi" : "If on Wi-Fi";
        if (k.equals("parked")) return not ? "If Not in P" : "If in P";
        if (k.equals("belt_driver")) return "If Driver Seatbelt " + (not ? "Disengaged" : "Engaged");
        if (k.equals("belt_passenger")) return "If Passenger Seatbelt " + (not ? "Disengaged" : "Engaged");
        if (k.equals("charging")) return not ? "If Not Charging" : "If Charging";
        if (k.equals("carplay")) return not ? "If CarPlay Isn't Connected" : "If CarPlay Is Connected";
        if (k.equals("aa")) return not ? "If Android Auto Isn't Connected" : "If Android Auto Is Connected";
        if (k.equals("call")) return not ? "If Not on a Call" : "If on a Call";
        if (k.startsWith("ext/")) return "If " + (not ? CarSettings.value(x) : CarSettings.label(x));
        return "If";
    }

    /** The two ways an on / off condition can be asked, for its picker: {yes, no}. */
    static String[] conditionChoices(String k) {
        Model.Step yes = new Model.Step("if", 0, k), no = new Model.Step("if", 0, "!" + k);
        return new String[]{cap(condition(yes).substring(3)), cap(condition(no).substring(3))};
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
