package dev.ccnc.voice;

import android.content.Context;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Understands a sentence on the head unit itself, with no network: which action it asks for (the intent model in
 * assets/brain.bin, trained on the Mac by model/train.py) and the values in it (rules below: numbers, seat side and
 * level, on or off, colour, place, app). tokens() and features() must match train.py exactly.
 */
final class Brain {
    static final String TAG = "ccncVoice";
    /** Below this the sentence isn't taken as any action. */
    static final float SURE = 0.45f;
    /** Higher for anything that changes the car or starts a route. */
    static final float SURE_TO_ACT = 0.7f;

    /** What a sentence asks for. */
    static final class Meaning {
        String intent = "other";
        float confidence;
        String text = "";
        /** A number in the sentence (temperature, amount), or NaN. */
        float number = Float.NaN;
        /** driver, passenger, both or rear. */
        String side = "driver";
        /** 1..3, or 0 when not said. */
        int level;
        /** true on, false off, null not said. */
        Boolean on;
        /** +1 up / more, -1 down / less, 0 not said. */
        int step;
        String colour, place, app;
        /** Air flow (climate.mode): face, face_feet, feet, feet_windshield; null when not said. */
        String mode;
        /** The side (or seat) was said, not the driver's by default: "the passenger", "both", "front", "mine". */
        boolean sideSaid;
        /** Windows (Windows.DRIVER...) and how far (its window commands), when known from a follow-up; 0 = from the words. */
        int windows, windowCmd;
        /** Voice asks back instead of acting (FollowUp.ASK_*): nothing to lean on, or which seat or window. */
        String ask;
        /** The language it was said in (VoiceFiles.EN, FR, ES; a pack's for FR and ES): the values above are still
         *  Brain's English ones. */
        String lang = VoiceFiles.EN;

        @Override public String toString() {
            return intent + " " + String.format(Locale.US, "%.2f", confidence) + " side=" + side + " level=" + level
                    + " on=" + on + " step=" + step + (Float.isNaN(number) ? "" : " n=" + number)
                    + (colour != null ? " colour=" + colour : "") + (app != null ? " app=" + app : "") + (mode != null ? " mode=" + mode : "")
                    + (place != null ? " place=" + place.length() + " chars" : "") + (sideSaid ? " sideSaid" : "")
                    + (windows != 0 ? " windows=" + windows + "/" + windowCmd : "") + (ask != null ? " ask=" + ask : "");
        }
    }

    private final int buckets;
    private final String[] labels;
    private final float[] scale, bias;
    private final byte[][] w;   // [intent][bucket]
    /** The language (VoiceFiles.EN, FR, ES): its words and values are BrainFr's / BrainEs's for FR / ES. */
    final String lang;
    private final boolean fr, es;

    private Brain(int buckets, String[] labels, float[] scale, float[] bias, byte[][] w, String lang) {
        this.buckets = buckets; this.labels = labels; this.scale = scale; this.bias = bias; this.w = w; this.lang = lang;
        fr = VoiceFiles.FR.equals(lang); es = VoiceFiles.ES.equals(lang);
    }

    private static Brain loaded;
    private static final Map<String, Brain> loadedPacks = new HashMap<String, Brain>();

    /** The English model, from the app's assets. */
    static Brain get(Context c) { return get(c, VoiceFiles.EN); }

    /** The model for a language (VoiceFiles.lang): English from the app's assets, French or Spanish from its pack's
     *  files (ccnc.voice.fr / ccnc.voice.es: brain/brain.bin); read once. Null if it can't be read. */
    static synchronized Brain get(Context c, String lang) {
        boolean pack = VoiceFiles.FR.equals(lang) || VoiceFiles.ES.equals(lang);
        if (!pack) lang = VoiceFiles.EN;
        if (!pack && loaded != null) return loaded;
        if (pack && loadedPacks.get(lang) != null) return loadedPacks.get(lang);
        InputStream in = null;
        try {
            if (pack) {
                java.io.File d = VoiceFiles.dir(c, lang, "brain");
                if (d == null) throw new IllegalStateException("no " + lang + " model");
                in = new java.io.FileInputStream(new java.io.File(d, "brain.bin"));
            } else in = c.getAssets().open("brain.bin");
            Brain made = read(in, lang);
            if (pack) loadedPacks.put(lang, made); else loaded = made;
            Log.i(TAG, "model" + (pack ? " (" + lang + ")" : "") + ": " + made.labels.length + " intents, " + made.buckets + " buckets");
        } catch (Throwable t) {
            Log.e(TAG, "model unreadable" + (pack ? " (" + lang + ")" : ""), t);
        } finally {
            if (in != null) try { in.close(); } catch (Throwable ignored) { }
        }
        return pack ? loadedPacks.get(lang) : loaded;
    }

    /** A model file (brain.bin) in a language; test/run.sh reads them on the computer. */
    static Brain read(InputStream in, String lang) throws java.io.IOException {
        DataInputStream d = new DataInputStream(new BufferedInputStream(in));
        byte[] magic = new byte[4];
        d.readFully(magic);
        if (!"CCNB".equals(new String(magic, "US-ASCII"))) throw new IllegalStateException("not a ccNC model");
        int version = d.readInt(), b = d.readInt(), k = d.readInt();
        if (version != 1 || b <= 0 || b > 1 << 20 || k <= 0 || k > 512) throw new IllegalStateException("model " + version + "/" + b + "/" + k);
        String[] labels = new String[k];
        float[] scale = new float[k], bias = new float[k];
        byte[][] w = new byte[k][b];
        for (int i = 0; i < k; i++) {
            labels[i] = d.readUTF();
            scale[i] = d.readFloat();
            bias[i] = d.readFloat();
            d.readFully(w[i]);
        }
        return new Brain(b, labels, scale, bias, w, lang);
    }

    /** The words as the screen shows them, numbers as digits (digits(), or BrainFr / BrainEs.digits). */
    String display(String words) { return fr ? BrainFr.digits(words) : es ? BrainEs.digits(words) : digits(words); }

    /** Starts like a route request, in this model's language. */
    boolean routeLikeHere(String text) { return routeLike(text, lang); }

    static boolean routeLike(String text, String lang) {
        return VoiceFiles.FR.equals(lang) ? BrainFr.routeLike(text) : VoiceFiles.ES.equals(lang) ? BrainEs.routeLike(text) : routeLike(text);
    }

    // ---- the intent model (same as train.py) ----

    private static final Set<String> NUMBER_WORDS = new HashSet<String>(Arrays.asList(("zero one two three four five six seven "
            + "eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty thirty forty "
            + "fifty sixty seventy eighty ninety hundred").split(" ")));
    private static final Pattern DECIMAL = Pattern.compile("(?<=\\d)\\.(?=\\d)"), NOT_WORD = Pattern.compile("[^a-z0-9\\u0001]+"),
            NUMERIC = Pattern.compile("[0-9\\u0001]+");

    /** Lower case, apostrophes dropped, the degrees sign as a word, other symbols as spaces. */
    static String clean(String text) {
        String s = text.toLowerCase(Locale.US).replace("’", "").replace("'", "").replace("°", " degrees ");
        s = DECIMAL.matcher(s).replaceAll("\u0001");
        return NOT_WORD.matcher(s).replaceAll(" ").trim();
    }

    static List<String> tokens(String text) {
        List<String> out = new ArrayList<String>();
        String s = clean(text);
        if (s.isEmpty()) return out;
        for (String t : s.split(" ")) {
            if (t.isEmpty()) continue;
            out.add(NUMERIC.matcher(t).matches() || NUMBER_WORDS.contains(t) ? "#" : t);
        }
        return out;
    }

    private static final Charset UTF8 = Charset.forName("UTF-8");

    static int fnv(String s) {
        int h = 0x811C9DC5;
        for (byte b : s.getBytes(UTF8)) { h ^= (b & 0xFF); h *= 0x01000193; }
        return h;
    }

    Map<Integer, Float> features(String text) {
        List<String> t = fr ? BrainFr.tokens(text) : es ? BrainEs.tokens(text) : tokens(text);
        List<String> f = new ArrayList<String>();
        for (String x : t) f.add("w|" + x);
        List<String> seq = new ArrayList<String>();
        seq.add("<s>"); seq.addAll(t); seq.add("</s>");
        for (int i = 0; i + 1 < seq.size(); i++) f.add("b|" + seq.get(i) + " " + seq.get(i + 1));
        for (String x : t) {
            if (x.length() < 3 || x.equals("#")) continue;
            String p = "<" + x + ">";
            for (int i = 0; i + 4 <= p.length(); i++) f.add("c|" + p.substring(i, i + 4));
        }
        Map<Integer, Float> v = new HashMap<Integer, Float>();
        for (String x : f) {
            int k = (fnv(x) & 0x7FFFFFFF) % buckets;
            Float o = v.get(k);
            v.put(k, (o == null ? 0f : o) + 1f);
        }
        double n = 0;
        for (float x : v.values()) n += x * x;
        n = n == 0 ? 1 : Math.sqrt(n);
        for (Map.Entry<Integer, Float> e : v.entrySet()) e.setValue((float) (e.getValue() / n));
        return v;
    }

    /** The intent and how sure the model is (softmax over every intent). */
    Meaning understand(Context c, String text) {
        Meaning m = new Meaning();
        m.text = text == null ? "" : text.trim();
        Map<Integer, Float> f = features(m.text);
        int k = labels.length, best = 0;
        double[] z = new double[k];
        for (int i = 0; i < k; i++) {
            double s = bias[i];
            byte[] row = w[i];
            for (Map.Entry<Integer, Float> e : f.entrySet()) s += row[e.getKey()] * scale[i] * e.getValue();
            z[i] = s;
            if (s > z[best]) best = i;
        }
        double sum = 0;
        for (int i = 0; i < k; i++) sum += Math.exp(z[i] - z[best]);
        m.intent = labels[best];
        m.confidence = (float) (1 / sum);
        m.lang = lang;
        if (fr) BrainFr.slots(c, m); else if (es) BrainEs.slots(c, m); else slots(c, m);
        FollowUp.resolve(c, m);   // "higher", "and the passenger": the last command's meaning
        return m;
    }

    // ---- values in the sentence ----

    private static final String[] UNITS = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
    private static final String[] TENS = {"", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};

    /** The first number said, as digits or words ("twenty one and a half", "21.5", "72"). */
    static float number(String cleaned) {
        String[] t = cleaned.replace('\u0001', '.').split(" ");
        for (int i = 0; i < t.length; i++) {
            float v = Float.NaN;
            int used = 1;
            try { if (t[i].matches("[0-9]+(\\.[0-9]+)?")) v = Float.parseFloat(t[i]); } catch (NumberFormatException ignored) { }
            if (Float.isNaN(v)) {
                int u = Arrays.asList(UNITS).indexOf(t[i]), te = Arrays.asList(TENS).indexOf(t[i]);
                if (te >= 2) {
                    v = te * 10;
                    int u2 = i + 1 < t.length ? Arrays.asList(UNITS).indexOf(t[i + 1]) : -1;
                    if (u2 >= 1 && u2 <= 9) { v += u2; used = 2; }
                } else if (u >= 0) v = u;
            }
            if (Float.isNaN(v)) continue;
            int j = i + used;
            if (j + 2 < t.length && t[j].equals("and") && t[j + 1].equals("a") && t[j + 2].equals("half")) v += 0.5f;
            else if (j + 1 < t.length && t[j].equals("point") && t[j + 1].equals("five")) v += 0.5f;
            return v;
        }
        return Float.NaN;
    }

    /** The words as the screen shows them: spoken numbers of ten or more, or with a point, as digits ("set temp to
     *  seventy two" -> "set temp to 72", "twenty one point five" -> "21.5"). Small ones stay words ("play that one
     *  again") unless said as a setting ("level 2", "set the fan to 5"). */
    static String digits(String text) {
        if (text == null || text.isEmpty()) return text;
        String[] t = text.trim().split("\\s+");
        List<String> units = Arrays.asList(UNITS), tens = Arrays.asList(TENS);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < t.length; ) {
            int u = units.indexOf(t[i]), te = tens.indexOf(t[i]), j = i + 1;
            int v = -1;
            if (te >= 2) {
                v = te * 10;
                int u2 = j < t.length ? units.indexOf(t[j]) : -1;
                if (u2 >= 1 && u2 <= 9) { v += u2; j++; }
            } else if (u >= 0) v = u;
            if (v >= 0 && j < t.length && t[j].equals("hundred") && v >= 1 && v <= 9) {   // "one hundred twenty"
                int rest = 0, k = j + 1;
                int te2 = k < t.length ? tens.indexOf(t[k]) : -1, u3 = k < t.length ? units.indexOf(t[k]) : -1;
                if (te2 >= 2) { rest = te2 * 10; k++; int u4 = k < t.length ? units.indexOf(t[k]) : -1; if (u4 >= 1 && u4 <= 9) { rest += u4; k++; } }
                else if (u3 >= 1) { rest = u3; k++; }
                v = v * 100 + rest; j = k;
            }
            String frac = null;
            if (v >= 0 && j + 1 < t.length && t[j].equals("point") && units.indexOf(t[j + 1]) >= 0 && units.indexOf(t[j + 1]) <= 9) {
                frac = String.valueOf(units.indexOf(t[j + 1])); j += 2;
            }
            String before = i > 0 ? t[i - 1] : "";
            boolean setting = before.equals("level") || before.equals("speed") || before.equals("fan")
                    || before.equals("to") && (" " + text + " ").contains(" fan ");   // "set the fan to 5", "level 2"
            if (v >= 0 && (v >= 10 || frac != null || setting && v >= 1)) {
                if (out.length() > 0) out.append(' ');
                out.append(v);
                if (frac != null) out.append('.').append(frac);
                i = j;
            } else {
                if (out.length() > 0) out.append(' ');
                out.append(t[i]);
                i++;
            }
        }
        return out.toString();
    }

    private static boolean has(List<String> words, String... any) {
        for (String a : any) {
            if (a.indexOf(' ') < 0) { if (words.contains(a)) return true; continue; }
            String[] p = a.split(" ");
            for (int i = 0; i + p.length <= words.size(); i++) {
                boolean ok = true;
                for (int j = 0; j < p.length && ok; j++) ok = words.get(i + j).equals(p[j]);
                if (ok) return true;
            }
        }
        return false;
    }

    /** Colour names the car's ambient light uses, longest first so "ocean blue" wins over "blue". */
    static final String[] COLOURS = {"lightning violet", "aurora purple", "freesia yellow", "orchid green", "sunrise red",
            "ocean blue", "polar white", "moon white", "jade green", "ice blue", "sky blue", "purple", "violet", "yellow",
            "orange", "green", "white", "blue", "pink", "cyan", "red"};

    /** Spoken app names to ccNC packages. */
    static final String[][] APPS = {
            {"climate", "dev.ccnc.climate"}, {"navigation", "dev.ccnc.navi"}, {"map", "dev.ccnc.navi"}, {"maps", "dev.ccnc.navi"},
            {"media", "dev.ccnc.media"}, {"music", "dev.ccnc.media"}, {"radio", "dev.ccnc.radio"}, {"phone", "dev.ccnc.phone"},
            {"weather", "dev.ccnc.weather"}, {"settings", "dev.ccnc.settings"}, {"setup", "dev.ccnc.settings"},
            {"ev", "dev.ccnc.ev"}, {"energy", "dev.ccnc.ev"}, {"voice memo", "dev.ccnc.voicememo"}, {"voice memos", "dev.ccnc.voicememo"},
    };

    private static final Pattern PLACE_LEAD = Pattern.compile("^(?:(?:please|can you|could you|would you|hey|ok|okay|um|uh|so|i want to|i need to) )*"
            + "(?:navigate(?: me)?|take me|directions|get directions|give me directions|drive(?: me)?|go|get me|route|bring me|head|lets go|let us go|"
            + "i want to go|start navigation|start navigating|how do i get|how do i go|search for|search|find me|find|look for|"
            + "show me|where is|wheres|is there)(?: to| for)?(?: the way to)? ");
    /** Sentences that start like a route request. The recogniser only knows ccNC's phrases, so a place name it doesn't
     *  list comes out as other words ("take me to the library" as "take me to the light red"): hear those again with
     *  the whole vocabulary whatever the first hearing seemed to ask. */
    private static final Pattern ROUTE_LEAD = Pattern.compile("^(?:(?:please|can you|could you|would you|hey|ok|okay|um|uh|so|"
            + "i need to|i want to) )*(?:navigate|take me to|directions to|get directions to|give me directions to|drive to|"
            + "drive me to|route to|bring me to|go to|head to|get me to|start navigation to|start navigating to|"
            + "how do i get to|lets go to|let us go to|i want to go to|find|search for|where is|wheres|look for) ");

    /** Intents that change something in the car. */
    /** A fan level said as one: "fan to 5", "to level 5", "fan speed five", "fan 5", "level 3", "on at 5"; not "fan up by
     *  two" or "fan up two on the driver side". */
    static final Pattern FAN_LEVEL = Pattern.compile("(?:^| )(?:(?:to|on|at) (?:level |speed )?|(?:level|speed|fan) )"
            + "(?:\\d+(?:\\.\\d)?|one|two|three|four|five|six|seven|eight)(?: |$)");

    static final Pattern CHANGES_CAR = Pattern.compile("^(?:climate\\.|seat\\.|wheel\\.|ambient\\.|ev\\.|window\\.)");

    static boolean routeLike(String text) { return text != null && ROUTE_LEAD.matcher(clean(text)).find(); }

    /** A route home or to work: a going word, or the destination alone ("home please"). */
    private static final Pattern GOING = Pattern.compile("^(?:home|work|the office|office|(?:my|our) (?:home|house|place))$|^to |(?:^| )(?:go|going|take me|take us|"
            + "navigate|navigation|drive|driving|directions|route|head|heading|get me|get us|get|bring me|bring us|way|lets go|"
            + "guide me|return|returning|back)(?: |$)");

    /** How a sentence ends when it means the saved home or work address: the destination right after a going word ("take
     *  me home", "drive to the office"), not after another word ("the nursing home", "the post office"). */
    private static final String BEFORE = "(?:^|(?:^| )(?:to|me|us|go|going|head|heading|navigate|navigation|drive|driving|route|"
            + "directions|get|bring|way|back|return|returning) )";
    private static final Pattern SAVED_HOME = Pattern.compile(BEFORE + "(?:home|(?:my|our) (?:home|house|place))$"),
            SAVED_WORK = Pattern.compile(BEFORE + "(?:work|office|(?:the|my) office|(?:the|my) work)$");
    private static final Pattern PLACE_TAIL = Pattern.compile(" (?:please|now|right now|nearby|near me|near here|around here|thanks|thank you|for me)$");

    private void slots(Context c, Meaning m) {
        String cleaned = clean(m.text);
        List<String> words = new ArrayList<String>(Arrays.asList(cleaned.split(" ")));
        m.number = number(cleaned);

        if (has(words, "off", "disable", "deactivate", "stop", "no more", "shut", "kill", "dont", "do not")) m.on = Boolean.FALSE;
        else if (has(words, "on", "enable", "activate", "start", "turn on", "switch on")) m.on = Boolean.TRUE;

        if (has(words, "up", "higher", "more", "increase", "raise", "warmer", "hotter", "faster", "stronger")) m.step = 1;
        else if (has(words, "down", "lower", "less", "decrease", "reduce", "cooler", "colder", "slower", "weaker")) m.step = -1;

        boolean rhd = dev.ccnc.common.Drive.rhd(c);
        // "right now", "right away" and "all right" aren't the right-hand side
        List<String> sideWords = new ArrayList<String>(Arrays.asList(
                (" " + cleaned + " ").replace(" right now ", " ").replace(" right away ", " ").replace(" all right ", " ").trim().split(" ")));
        // "my back is sweaty", "turn it back on", "go back": not the back seats
        boolean rear = has(sideWords, "rear", "back seat", "back seats", "backseat", "the back", "back row", "back left",
                "back right", "in back", "kids"),
                passenger = has(words, "passenger", "passengers", "wifes", "husbands", "partners", "my wife", "my husband"),
                driver = has(words, "driver", "drivers", "my seat", "my side", "mine", "me", "myself", "my butt", "my back"),
                // "front" alone, and plural seats or heaters, are both front seats unless one is named
                both = has(sideWords, "both", "front", "everyone", "all seats", "both seats", "the seats", "seats", "heaters",
                        "warmers", "coolers", "both of us");
        m.sideSaid = true;
        if (rear) m.side = "rear";
        else if (passenger && driver || passenger && has(words, "both")) m.side = "both";
        else if (passenger) m.side = "passenger";
        else if (driver && !has(words, "both")) m.side = "driver";
        else if (both) m.side = "both";
        else if (has(sideWords, "right")) m.side = rhd ? "driver" : "passenger";
        else if (has(sideWords, "left")) m.side = rhd ? "passenger" : "driver";
        else m.sideSaid = false;

        if (has(words, "all the way") && m.step < 0) m.on = Boolean.FALSE;   // all the way down: off
        else if (has(words, "high", "max", "maximum", "highest", "full", "all the way", "level 3", "level three", "to 3", "to three", "on 3", "on three", "3", "three"))
            m.level = 3;
        else if (has(words, "medium", "mid", "middle", "level 2", "level two", "to 2", "to two", "on 2", "on two", "2", "two"))
            m.level = 2;
        else if (has(words, "low", "lowest", "minimum", "level 1", "level one", "to 1", "to one", "on 1", "on one", "1", "one"))
            m.level = 1;

        // air flow: where the air goes
        boolean face = has(words, "face", "vents", "dash", "dashboard", "upper", "chest", "body"),
                feet = has(words, "feet", "foot", "floor", "legs", "lower"),
                glass = has(words, "windshield", "windscreen", "window", "windows");
        if (face && feet) m.mode = "face_feet";
        else if (feet && glass) m.mode = "feet_windshield";
        else if (face) m.mode = "face";
        else if (feet) m.mode = "feet";
        else if (glass) m.mode = "windshield";
        else if (has(words, "both", "bi level", "bilevel")) m.mode = "face_feet";

        String padded = " " + cleaned + " ";
        for (String col : COLOURS) if (padded.contains(" " + col + " ")) { m.colour = col; break; }
        for (String[] a : APPS) if (padded.contains(" " + a[0] + " ")) { m.app = a[1]; break; }

        // a seat or wheel command names the seat or the wheel: "call my mom" heard as "cool my mom" isn't one
        if (m.intent.startsWith("seat.") && !has(words, "seat", "seats", "butt", "bum", "back", "cushion"))
            m.confidence = Math.min(m.confidence, SURE - 0.01f);
        if ("wheel.heat".equals(m.intent) && !has(words, "wheel", "steering", "hands"))
            m.confidence = Math.min(m.confidence, SURE - 0.01f);
        // battery conditioning names the battery or conditioning ("precondition", "pre conditioning")
        if (m.intent.startsWith("ev.") && !has(words, "battery", "precondition", "conditioning", "condition", "preheat"))
            m.confidence = Math.min(m.confidence, SURE - 0.01f);
        // a fan number is a level only when said as one ("fan to 5", "fan speed 5"); "fan up two notches" is not level 2
        if (m.intent.startsWith("climate.fan_") && !Float.isNaN(m.number)
                && !FAN_LEVEL.matcher(cleaned).find()) m.number = Float.NaN;
        // the fan to its ends: a level for the climate app to set
        if (m.intent.startsWith("climate.fan_") && Float.isNaN(m.number)) {
            if (has(words, "max", "maximum", "full", "highest")) m.number = 8;
            else if (has(words, "min", "minimum", "lowest")) m.number = 1;
        }
        // a temperature no cabin is set to ("set a timer for ten minutes" heard as "set a time four ten"): not understood
        if ("climate.temp_set".equals(m.intent) && !Float.isNaN(m.number)
                && !(m.number >= 14 && m.number <= 32) && !(m.number >= 57 && m.number <= 90))
            m.confidence = Math.min(m.confidence, SURE - 0.01f);
        // a sentence that starts like a route request ("take me to the library" heard as "take me to the light red") is
        // never taken as a change to the car, except a setpoint ("go to twenty two degrees")
        boolean setpoint = "climate.temp_set".equals(m.intent) && !Float.isNaN(m.number)
                && (has(words, "degrees") || cleaned.matches("^(?:.* )?go to .*"));
        if (CHANGES_CAR.matcher(m.intent).find() && !setpoint && routeLike(m.text))
            m.confidence = Math.min(m.confidence, SURE - 0.01f);
        if ("nav.home".equals(m.intent) || "nav.work".equals(m.intent)) {
            // "take me to home depot", "grandma's house", "the office depot": a place, not the saved home or work
            String end = cleaned;
            for (int i = 0; i < 3; i++) end = PLACE_TAIL.matcher(end).replaceAll("");
            boolean saved = "nav.home".equals(m.intent) ? SAVED_HOME.matcher(end).find() : SAVED_WORK.matcher(end).find();
            if (!saved && PLACE_LEAD.matcher(cleaned).find()) m.intent = "nav.place";
            // and a route asks to go somewhere: "how much range do i have" heard as "...do i home" doesn't
            else if (!GOING.matcher(end).find()) m.confidence = Math.min(m.confidence, SURE - 0.01f);
        }
        if ("nav.place".equals(m.intent)) {
            String p = cleaned.replace('\u0001', '.');
            Matcher lead = PLACE_LEAD.matcher(p);
            if (lead.find()) p = p.substring(lead.end());
            for (int i = 0; i < 3; i++) p = PLACE_TAIL.matcher(p).replaceAll("");
            p = p.replaceFirst("^(?:the )?(?:nearest|closest) ", "");
            m.place = p.trim().isEmpty() ? null : p.trim();
        }
    }
}
