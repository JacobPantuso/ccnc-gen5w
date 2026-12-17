package dev.ccnc.automation;

import java.util.Locale;

/** What the screens say about triggers and steps, and the pickers' lists. Labels are Title Case. */
final class Text {
    private Text() {}

    /** Temperatures shown in Fahrenheit (the car's weather says which; Store keeps the last answer). */
    static volatile boolean fahrenheit;

    // ---- triggers ----

    /** Picker order: type, a, label. */
    static final Object[][] TRIGGERS = {
            {"car_on", 1, "Car Turned On"},
            {"profile", 1, "Profile Chosen"},
            {"gear", 0, "Shifted Out of P"},
            {"gear", 1, "Shifted Into P"},
            {"carplay", 1, "CarPlay Connected"},
            {"carplay", 0, "CarPlay Disconnected"},
            {"aa", 1, "Android Auto Connected"},
            {"aa", 0, "Android Auto Disconnected"},
            {"bt", 1, "Phone Connected"},
            {"bt", 0, "Phone Disconnected"},
            {"charge", 1, "Charging Started"},
            {"charge", 0, "Charging Stopped"},
            {"valet", 1, "Valet Mode On"},
            {"valet", 0, "Valet Mode Off"},
            {"time", 1, "Time of Day"},
            {"daynight", 1, "Night Begins"},
            {"daynight", 0, "Day Begins"},
            {"outside", 0, "Outside Below"},
            {"outside", 1, "Outside Above"},
            {"place", 1, "Arrive At"},
            {"place", 0, "Leave"},
    };

    static String trigger(Model.Trigger t) {
        String base = "";
        for (Object[] x : TRIGGERS) if (x[0].equals(t.type) && ((Integer) x[1] == t.a || t.type.equals("time") || t.type.equals("car_on") || t.type.equals("profile"))) { base = (String) x[2]; break; }
        if (t.type.equals("time")) return clock(t.a) + " " + days(t.b);
        if (t.type.equals("outside")) return base + " " + degrees(t.b * 10);
        if (t.type.equals("place")) return base + " " + place(t);
        return base;
    }

    /** The trigger's detail line: the delay, if any. */
    static String delay(int min) { return min <= 0 ? "Right Away" : min + " min Later"; }

    static String place(Model.Trigger t) {
        if (t.b == 0) return "Home";
        if (t.b == 1) return "Work";
        return t.label == null || t.label.trim().isEmpty() ? "Saved Spot" : t.label.trim();
    }

    static String icon(Model.Trigger t) {
        String y = t.type;
        if (y.equals("car_on") || y.equals("gear") || y.equals("valet")) return "vehicle";
        if (y.equals("profile")) return "userprofile";
        if (y.equals("carplay")) return "carplay";
        if (y.equals("aa")) return "pp";
        if (y.equals("bt")) return "phone";
        if (y.equals("charge")) return "ev";
        if (y.equals("time")) return "calendar";
        if (y.equals("daynight")) return "display";
        if (y.equals("outside")) return "weather";
        if (y.equals("place")) return t.b == 0 ? "navi_home" : t.b == 1 ? "navi_office" : "navi_poi";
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

    static final String[] GROUPS = {"Climate", "Seats and Wheel", "Media", "Battery", "Other", "If"};

    /** Per group: type, a, s, label (a and s are the defaults the step starts with). */
    static final Object[][][] STEPS = {
            {
                    {"climate", 1, "", "Climate On or Off"},
                    {"temp", 220, "both", "Temperature"},
                    {"fan", 4, "", "Fan Speed"},
                    {"ac", 1, "", "A/C"},
                    {"airflow", 1, "", "Air Flow"},
                    {"defrost", 1, "", "Front Defrost"},
                    {"sync", 1, "", "Sync"},
                    {"driver_only", 1, "", "Driver Only"},
            },
            {
                    {"seat_heat", 3, "driver", "Seat Heat"},
                    {"seat_vent", 3, "driver", "Seat Ventilation"},
                    {"wheel", 1, "", "Steering Wheel Heat"},
            },
            {
                    {"source", 0x2, "", "Source"},
                    {"play", 1, "", "Play or Pause"},
                    {"volume", 12, "", "Volume"},
            },
            {
                    {"battery", 1, "", "Battery Conditioning"},
            },
            {
                    {"wait", 30, "", "Wait"},
                    {"notice", 0, "", "Show a Notice"},
                    {"app", 0, "", "Open an App"},
            },
            {
                    // a: whole degrees C x 10; s: above / below / night / day
                    {"if", 200, "above", "Outside Temperature"},
                    {"if", 0, "night", "Day or Night"},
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

    /** One line for a step: "Seat Heat · Driver · High". */
    static String step(Model.Step x) {
        String y = x.type;
        if (y.equals("climate")) return x.a != 0 ? "Climate On (Auto)" : "Climate Off";
        if (y.equals("temp")) return "Temperature " + degrees(x.a) + " · " + (x.s.equals("both") ? "Both Sides" : sideName(x.s));
        if (y.equals("fan")) return "Fan Speed " + x.a;
        if (y.equals("ac")) return "A/C " + onOff(x.a);
        if (y.equals("airflow")) return "Air Flow · " + (x.a >= 1 && x.a < AIRFLOW.length ? AIRFLOW[x.a] : AIRFLOW[1]);
        if (y.equals("defrost")) return "Front Defrost " + onOff(x.a);
        if (y.equals("sync")) return "Sync " + onOff(x.a);
        if (y.equals("driver_only")) return "Driver Only " + onOff(x.a);
        if (y.equals("seat_heat") || y.equals("seat_vent"))
            return (y.equals("seat_heat") ? "Seat Heat" : "Seat Ventilation") + " · " + sideName(x.s) + " · " + LEVELS[Math.max(0, Math.min(3, x.a))];
        if (y.equals("wheel")) return "Steering Wheel Heat " + onOff(x.a);
        if (y.equals("battery")) return x.a != 0 ? "Start Battery Conditioning" : "Stop Battery Conditioning";
        if (y.equals("source")) return "Source · " + sourceName(x.a);
        if (y.equals("play")) return x.a != 0 ? "Play" : "Pause";
        if (y.equals("volume")) return "Volume " + x.a;
        if (y.equals("app")) return "Open " + (x.t.isEmpty() ? "an App" : x.t);
        if (y.equals("notice")) return x.s.isEmpty() ? "Show a Notice" : "Notice · “" + x.s + "”";
        if (y.equals("wait")) return "Wait " + duration(x.a);
        if (y.equals("if")) {
            if (x.s.equals("night")) return "If It's Night";
            if (x.s.equals("day")) return "If It's Day";
            return "If Outside " + (x.s.equals("below") ? "Below " : "Above ") + degrees(x.a);
        }
        if (y.equals("else")) return "Otherwise";
        if (y.equals("end")) return "End If";
        return y;
    }

    static String duration(int s) {
        if (s < 60) return s + " s";
        return s % 60 == 0 ? s / 60 + " min" : s / 60 + " min " + s % 60 + " s";
    }

    static String icon(Model.Step x) {
        String y = x.type;
        if (y.equals("seat_heat") || y.equals("seat_vent") || y.equals("wheel")) return "climate";
        if (y.equals("battery")) return "ev";
        if (y.equals("source") || y.equals("play")) return "media";
        if (y.equals("volume")) return "sound";
        if (y.equals("app")) return "general";
        if (y.equals("notice")) return "notifications";
        if (y.equals("wait")) return "calendar";
        if (y.equals("if")) return x.s.equals("night") || x.s.equals("day") ? "display" : "weather";
        if (y.equals("else") || y.equals("end")) return null;
        return "climate";
    }
}
