package dev.ccnc.voice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a reply into the phonemes Kokoro reads: misaki's US English (diphthongs as single letters, A = eɪ, I = aɪ,
 * O = oʊ, W = aʊ, Y = ɔɪ; stress marks before the vowel), without espeak (GPL). Words are looked up in tts/lexicon.bin
 * (misaki's dictionaries, Apache 2.0, with CMUdict, BSD, for the rest), built by tts/lexicon.py. A plural or -ed / -ing
 * form is made from its stem; anything else the dictionary doesn't have (a street name, say) is sounded out by a few
 * spelling rules. Plain Java, so the build can run it on a computer (tts/Ipa.java).
 */
final class Phonemes {
    // lexicon.bin: "CLX2", the word count, that many offsets, then for each word its lower-case ASCII spelling, a 0,
    // its phonemes in UTF-8 and a 0. Sorted by spelling, byte order.

    /** Short words, as they're said unstressed in a sentence. */
    private static final Map<String, String> WEAK = new HashMap<String, String>();
    /** Letters said on their own (P M, U S B). */
    private static final String[] LETTER = { "ˈA", "bˈi", "sˈi", "dˈi", "ˈi", "ˈɛf", "ʤˈi", "ˈAʧ", "ˈI", "ʤˈA", "kˈA",
            "ˈɛl", "ˈɛm", "ˈɛn", "ˈO", "pˈi", "kjˈu", "ˈɑɹ", "ˈɛs", "tˈi", "jˈu", "vˈi", "dˈʌbəlju", "ˈɛks", "wˈI", "zˈi" };
    private static final String VOWEL_SOUNDS = "ɑæʌɔWIɛAɪiOYʊuəɜɐ";
    static {
        String[] w = { "a", "ɐ", "an", "ɐn", "the", "ðə", "to", "tə", "i", "ˌI",
                // names the dictionary doesn't have
                "ioniq", "Iˈɑnɪk", "hyundai", "hˈʌndA", "carplay", "kˈɑɹplˌA" };
        for (int i = 0; i < w.length; i += 2) WEAK.put(w[i], w[i + 1]);
    }

    private final byte[] lex;
    private final int count;

    Phonemes(byte[] lexicon) {
        if (lexicon == null || lexicon.length < 8 || lexicon[0] != 'C' || lexicon[1] != 'L' || lexicon[2] != 'X' || lexicon[3] != '2')
            throw new IllegalArgumentException("not a lexicon");
        lex = lexicon;
        count = readInt(4);
    }

    /** The phonemes for one reply: words separated by spaces, with the punctuation the voice pauses at. */
    String ipa(String text) {
        StringBuilder out = new StringBuilder();
        String said = words(text);
        Matcher m = TOKEN.matcher(said);
        List<String> toks = new ArrayList<String>();
        while (m.find()) toks.add(m.group());
        for (int t = 0; t < toks.size(); t++) {
            String tok = toks.get(t);
            char c = tok.charAt(0);
            if (c == ',' || c == '.' || c == '?' || c == '!') {
                // right after the last word: "fˈæn, spˈid." (one mark where text has several)
                int end = out.length();
                while (end > 0 && out.charAt(end - 1) == ' ') end--;
                out.setLength(end);
                if (end > 0 && ",.?!".indexOf(out.charAt(end - 1)) < 0) out.append(c);
                if (end > 0) out.append(' ');
                continue;
            }
            String p = word(tok);
            // "the" before a vowel sound: ði
            if (p.equals("ðə") && t + 1 < toks.size()) {
                String next = word(toks.get(t + 1)).replace("ˈ", "").replace("ˌ", "");
                if (next.length() > 0 && VOWEL_SOUNDS.indexOf(next.charAt(0)) >= 0) p = "ði";
            }
            if (p.length() > 0) out.append(p).append(' ');
        }
        String s = out.toString().trim();
        if (s.endsWith(",")) s = s.substring(0, s.length() - 1);
        if (s.length() > 0 && ",.?!".indexOf(s.charAt(s.length() - 1)) < 0) s += ".";
        return s;
    }

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z']+_?|[,.?!]");

    /** One word's phonemes: the dictionary, then a form of a word it has, then spelling them out by rule. */
    String word(String w) {
        String low = w.toLowerCase(Locale.US);
        while (low.startsWith("'")) low = low.substring(1);
        while (low.endsWith("'")) low = low.substring(0, low.length() - 1);
        if (low.isEmpty()) return "";
        if (w.endsWith("_")) return letters(low.replace("_", ""));
        String weak = WEAK.get(low);
        if (weak != null) return weak;
        String s = lookup(low);
        // an abbreviation in capitals (P M, U S B): its letters; a longer one the dictionary has (AUTO) is a word
        if (w.length() >= 2 && w.length() <= 5 && w.equals(w.toUpperCase(Locale.US)) && w.matches("[A-Z]+")
                && !"OK".equals(w) && (w.length() < 4 || s == null)) return letters(low);
        if (s != null) return s;
        s = inflected(low);
        if (s != null) return s;
        if (low.length() == 1) return letters(low);
        return spell(low);
    }

    /** degrees, cars', turned, heading: the stem's sound and the ending's. */
    private String inflected(String w) {
        String b;
        if (w.endsWith("'s") || w.endsWith("s'")) w = w.substring(0, w.length() - 2) + "s";
        if (w.length() > 3 && w.endsWith("s") && !w.endsWith("ss")) {
            if (w.endsWith("ies") && (b = lookup(w.substring(0, w.length() - 3) + "y")) != null) return b + "z";
            if (w.endsWith("es") && (b = lookup(w.substring(0, w.length() - 2))) != null && sibilant(b)) return b + "ᵻz";
            if ((b = lookup(w.substring(0, w.length() - 1))) != null) return b + (sibilant(b) ? "ᵻz" : voiceless(b) ? "s" : "z");
        }
        if (w.length() > 4 && w.endsWith("ed")) {
            String stem = w.substring(0, w.length() - 2);
            if ((b = lookup(stem)) == null) b = lookup(stem + "e");
            if (b == null && doubled(stem)) b = lookup(stem.substring(0, stem.length() - 1));   // stopped
            if (b != null) {
                char e = b.charAt(b.length() - 1);
                return b + (e == 't' || e == 'd' ? "ᵻd" : voiceless(b) ? "t" : "d");
            }
        }
        if (w.length() > 5 && w.endsWith("ing")) {
            String stem = w.substring(0, w.length() - 3);
            if ((b = lookup(stem)) == null) b = lookup(stem + "e");
            if (b == null && doubled(stem)) b = lookup(stem.substring(0, stem.length() - 1));   // stopping
            if (b != null) return b + "ɪŋ";
        }
        return null;
    }

    private static boolean sibilant(String p) { char e = p.charAt(p.length() - 1); return "szʃʒʧʤ".indexOf(e) >= 0; }
    private static boolean voiceless(String p) { char e = p.charAt(p.length() - 1); return "ptkfθsʃʧ".indexOf(e) >= 0; }
    private static boolean doubled(String w) {
        int n = w.length();
        return n > 2 && w.charAt(n - 1) == w.charAt(n - 2) && "aeiouy".indexOf(w.charAt(n - 1)) < 0;
    }

    private static String letters(String low) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < low.length(); i++) {
            char c = low.charAt(i);
            if (c >= 'a' && c <= 'z') {
                String l = LETTER[c - 'a'];
                // only the last letter keeps its main stress: "jˌu ˌɛs bˈi"
                if (i < low.length() - 1) l = l.replace('ˈ', 'ˌ');
                if (b.length() > 0) b.append(' ');
                b.append(l);
            }
        }
        return b.toString();
    }

    // ---- words the dictionary doesn't have: a few English spelling rules ----

    private static final String[][] RULES = {
            { "tion", "ʃən" }, { "sion", "ʒən" }, { "ough", "O" }, { "augh", "ɔ" }, { "eigh", "A" }, { "igh", "I" },
            { "tch", "ʧ" }, { "sch", "sk" }, { "ch", "ʧ" }, { "sh", "ʃ" }, { "th", "θ" }, { "ph", "f" }, { "wh", "w" },
            { "ck", "k" }, { "ng", "ŋ" }, { "qu", "kw" }, { "gh", "ɡ" }, { "kn", "n" }, { "wr", "ɹ" },
            { "ee", "i" }, { "ea", "i" }, { "oo", "u" }, { "ou", "W" }, { "ow", "O" }, { "oi", "Y" }, { "oy", "Y" },
            { "ai", "A" }, { "ay", "A" }, { "au", "ɔ" }, { "aw", "ɔ" }, { "ie", "i" }, { "ei", "A" }, { "ey", "i" },
            { "ue", "u" }, { "ew", "u" }, { "oa", "O" },
            { "er", "əɹ" }, { "ar", "ɑɹ" }, { "or", "ɔɹ" }, { "ir", "ɜɹ" }, { "ur", "ɜɹ" }, { "yr", "ɜɹ" },
            { "x", "ks" }, { "j", "ʤ" }, { "q", "k" }, { "c", "k" }, { "g", "ɡ" }, { "y", "i" }, { "r", "ɹ" },
            { "a", "æ" }, { "e", "ɛ" }, { "i", "ɪ" }, { "o", "ɑ" }, { "u", "ʌ" },
    };
    private static final String VOWELS = "aeiouy";

    static String spell(String w) {
        w = w.replace("'", "");
        StringBuilder b = new StringBuilder();
        boolean stressed = false;
        int n = w.length();
        // a final silent e makes the vowel before it long: "lane", "pike", "rome"
        boolean magic = n > 3 && w.charAt(n - 1) == 'e' && VOWELS.indexOf(w.charAt(n - 2)) < 0
                && VOWELS.indexOf(w.charAt(n - 3)) >= 0 && (n < 4 || VOWELS.indexOf(w.charAt(n - 4)) < 0);
        if (n > 3 && w.charAt(n - 1) == 'e' && VOWELS.indexOf(w.charAt(n - 2)) < 0) n--;
        for (int i = 0; i < n; ) {
            char c = w.charAt(i);
            if (i + 1 < n && c == w.charAt(i + 1) && VOWELS.indexOf(c) < 0) { i++; continue; }   // doubled letter
            String out = null;
            int len = 1;
            if (c == 'c' && i + 1 < n && "eiy".indexOf(w.charAt(i + 1)) >= 0) out = "s";
            else if (c == 'y' && i == 0) out = "j";
            else if (magic && i == n - 2 && VOWELS.indexOf(c) >= 0) {
                out = c == 'a' ? "A" : c == 'i' || c == 'y' ? "I" : c == 'o' ? "O" : c == 'u' ? "u" : "i";
            } else {
                for (String[] r : RULES) {
                    if (w.startsWith(r[0], i) && i + r[0].length() <= n) { out = r[1]; len = r[0].length(); break; }
                }
            }
            if (out == null) { out = (c >= 'a' && c <= 'z') ? String.valueOf(c) : ""; }
            boolean v = out.length() > 0 && VOWEL_SOUNDS.indexOf(out.charAt(0)) >= 0;
            if (v && !stressed) { b.append('ˈ'); stressed = true; }
            b.append(out);
            i += len;
        }
        return b.toString();
    }

    // ---- the dictionary ----

    private int readInt(int at) {
        return ((lex[at] & 0xFF) << 24) | ((lex[at + 1] & 0xFF) << 16) | ((lex[at + 2] & 0xFF) << 8) | (lex[at + 3] & 0xFF);
    }

    /** The word's phonemes, or null. */
    String lookup(String w) {
        byte[] key;
        try { key = w.getBytes("US-ASCII"); } catch (java.io.UnsupportedEncodingException e) { return null; }
        for (byte k : key) if (k == '?') return null;
        int lo = 0, hi = count - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int at = readInt(8 + mid * 4);
            int cmp = compare(key, at);
            if (cmp == 0) {
                int s = at + key.length + 1, e = s;
                while (lex[e] != 0) e++;
                try { return new String(lex, s, e - s, "UTF-8"); } catch (java.io.UnsupportedEncodingException x) { return null; }
            }
            if (cmp < 0) hi = mid - 1; else lo = mid + 1;
        }
        return null;
    }

    private int compare(byte[] key, int at) {
        for (int i = 0; ; i++) {
            int a = i < key.length ? key[i] & 0xFF : 0, b = lex[at + i] & 0xFF;
            if (a != b) return a - b;
            if (a == 0) return 0;
        }
    }

    // ---- the text as words: numbers, times, units and symbols spelled out ----

    private static final Pattern TIME = Pattern.compile("\\b(\\d{1,2}):(\\d{2})\\s*([AaPp])\\.?\\s?[Mm]\\b\\.?|\\b(\\d{1,2}):(\\d{2})\\b");
    private static final Map<String, String> SHORT = new HashMap<String, String>();
    static {
        String[] w = { "LO", "low", "HI", "high", "Hwy", "Highway", "St", "Street", "Ave", "Avenue", "Rd", "Road",
                "Blvd", "Boulevard", "Dr", "Drive", "Ln", "Lane", "Ct", "Court", "Cres", "Crescent", "Pkwy", "Parkway",
                "Expy", "Expressway", "Fwy", "Freeway", "Hwys", "Highways", "Mt", "Mount", "Ft", "Fort" };
        for (int i = 0; i < w.length; i += 2) SHORT.put(w[i], w[i + 1]);
    }
    private static final Pattern SAINT = Pattern.compile("(?<![A-Z][A-Za-z']{0,30} )(^|[^A-Za-z])St\\.? (?=[A-Z][a-z])");
    private static final Pattern DOCTOR = Pattern.compile("(?<![A-Z][A-Za-z']{0,30} )(^|[^A-Za-z])Dr\\.? (?=[A-Z][a-z])");
    /** Shortened words, as whole words (a full stop after one is dropped). Capitalised only: "st" in "1st" stays. */
    private static final Pattern ABBREVIATION = Pattern.compile(
            "\\b(LO|HI|Hwys?|St|Ave|Rd|Blvd|Dr|Ln|Ct|Cres|Pkwy|Expy|Fwy|Mt|Ft)\\b\\.?(?=\\s|$|,)");
    private static final Pattern HOUR = Pattern.compile("\\b(\\d{1,2})\\s*([AaPp])\\.?\\s?[Mm]\\b\\.?");
    private static final Pattern RANGE = Pattern.compile("(\\d)\\s*-\\s*(\\d)");
    private static final Pattern GLUED = Pattern.compile("(\\d)([A-Za-z]+)");
    private static final java.util.Set<String> UNITS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "km", "mph", "kWh", "kW", "min", "mi", "m", "ft", "hrs", "hr", "h", "st", "nd", "rd", "th"));
    private static final Pattern NUMBER_UNIT = Pattern.compile("((?<![A-Za-z0-9])-?(?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d+)?)\\s*(%|km/h|mph|kWh|kW|km|min|mi|m|ft|hrs?|h|°|st|nd|rd|th)?(?![A-Za-z])");

    static String words(String text) {
        String t = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "")   // café
                .replace('’', '\'').replace('‘', '\'').replace("“", "").replace("”", "").replace("\"", "")
                .replace("°C", "°").replace("°F", "°").replace("&", " and ").replace("+", " plus ")
                .replace("·", ",").replace("…", ".").replace("—", ", ").replace("–", " to ");
        // words the screen shortens: A/C, LO / HI (the climate's ends), Hwy, St, Ave; 22.0°; ccNC said as letters
        t = t.replace("_", " ").replace("A/C", "AC").replace("ccNC", "CCNC").replaceAll("(\\d)\\.0(?=°)", "$1");
        // St and Dr before a name, not after one: St. Clair, Dr. Smith (but Main St, Maple Dr)
        t = SAINT.matcher(t).replaceAll("$1Saint ");
        t = DOCTOR.matcher(t).replaceAll("$1Doctor ");
        Matcher m = ABBREVIATION.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(SHORT.get(m.group(1))));
        m.appendTail(sb);
        t = sb.toString();
        // 3:45 PM, 14:05
        m = TIME.matcher(t);
        sb = new StringBuffer();
        while (m.find()) {
            int h = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(4));
            int min = Integer.parseInt(m.group(2) != null ? m.group(2) : m.group(5));
            String ampm = m.group(3) == null ? null : (m.group(3).equalsIgnoreCase("a") ? "AM" : "PM");
            String said = number(h) + (min == 0 ? (ampm == null ? " hundred" : "") : min < 10 ? " oh " + number(min) : " " + number(min));
            if (ampm == null && min == 0 && h <= 12) said = number(h == 0 ? 12 : h) + " o'clock";
            else if (h == 0) said = "twelve" + said.substring(4);   // 00:05
            m.appendReplacement(sb, Matcher.quoteReplacement(ampm == null ? said : said + " " + ampm));
        }
        m.appendTail(sb);
        // 4pm, 18-22°, Exit 12B (the number, then the letters)
        m = HOUR.matcher(sb.toString());
        sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, m.group(1) + (m.group(2).equalsIgnoreCase("a") ? " AM" : " PM"));
        m.appendTail(sb);
        String r = RANGE.matcher(sb.toString()).replaceAll("$1 to $2");
        m = GLUED.matcher(r);
        sb = new StringBuffer();
        while (m.find()) {
            String l = m.group(2);
            // 12B, 12A: a letter after a number is said as a letter (marked _ for word())
            m.appendReplacement(sb, m.group(1) + (UNITS.contains(l) ? "" : " ") + l + (l.length() == 1 ? "_" : ""));
        }
        m.appendTail(sb);
        // 72°, 5 km, 40%, 1st
        m = NUMBER_UNIT.matcher(sb.toString());
        sb = new StringBuffer();
        while (m.find()) {
            String num = m.group(1).replace(",", "");
            String unit = m.group(2);
            String said;
            if (unit != null && (unit.equals("st") || unit.equals("nd") || unit.equals("rd") || unit.equals("th"))) {
                said = ordinal(num);
            } else {
                said = spoken(num);
                boolean one = num.equals("1");
                if (unit != null) {
                    if (unit.equals("%")) said += " percent";
                    else if (unit.equals("°")) said += one ? " degree" : " degrees";
                    else if (unit.equals("km/h")) said += " kilometers an hour";
                    else if (unit.equals("mph")) said += " miles an hour";
                    else if (unit.equals("kWh")) said += one ? " kilowatt hour" : " kilowatt hours";
                    else if (unit.equals("kW")) said += one ? " kilowatt" : " kilowatts";
                    else if (unit.equals("km")) said += one ? " kilometer" : " kilometers";   // the dictionary's spelling
                    else if (unit.equals("m")) said += one ? " meter" : " meters";
                    else if (unit.equals("ft")) said += one ? " foot" : " feet";
                    else if (unit.equals("mi")) said += one ? " mile" : " miles";
                    else if (unit.equals("min")) said += one ? " minute" : " minutes";
                    else said += one ? " hour" : " hours";
                }
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(" " + said + " "));
        }
        m.appendTail(sb);
        t = sb.toString().replace("°", " degrees").replace("%", " percent");
        // the rest of the punctuation: pauses at ; : ( ), nothing for other symbols
        t = t.replaceAll("[;:()\\[\\]]", ",").replace('-', ' ').replace('/', ' ');
        return t.replaceAll("[^A-Za-z_',.?! ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static String spoken(String num) {
        boolean neg = num.startsWith("-");
        if (neg) num = num.substring(1);
        String whole = num, frac = null;
        int dot = num.indexOf('.');
        if (dot >= 0) { whole = num.substring(0, dot); frac = num.substring(dot + 1); }
        String s;
        try { s = whole.isEmpty() ? "zero" : number(Long.parseLong(whole)); } catch (NumberFormatException e) { return digits(whole); }
        if (frac != null && !frac.isEmpty()) s += " point " + digits(frac);
        return neg ? "minus " + s : s;
    }

    private static String digits(String d) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < d.length(); i++) {
            if (b.length() > 0) b.append(' ');
            b.append(ONES[d.charAt(i) - '0']);
        }
        return b.toString();
    }

    private static final String[] ONES = { "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen" };
    private static final String[] TENS = { "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety" };

    static String number(long n) {
        if (n < 0) return "minus " + number(-n);
        if (n < 20) return ONES[(int) n];
        if (n < 100) return TENS[(int) (n / 10)] + (n % 10 != 0 ? " " + ONES[(int) (n % 10)] : "");
        if (n < 1000) return ONES[(int) (n / 100)] + " hundred" + (n % 100 != 0 ? " " + number(n % 100) : "");
        String[] big = { " thousand", " million", " billion", " trillion" };
        long unit = 1000;
        for (String name : big) {
            if (n < unit * 1000 || name.equals(" trillion")) {
                return number(n / unit) + name + (n % unit != 0 ? " " + number(n % unit) : "");
            }
            unit *= 1000;
        }
        return String.valueOf(n);
    }

    private static String ordinal(String num) {
        String w;
        try { w = number(Long.parseLong(num)); } catch (NumberFormatException e) { return num; }
        int sp = w.lastIndexOf(' ');
        String last = w.substring(sp + 1), head = w.substring(0, sp + 1);
        String[][] irregular = { { "one", "first" }, { "two", "second" }, { "three", "third" }, { "five", "fifth" },
                { "eight", "eighth" }, { "nine", "ninth" }, { "twelve", "twelfth" } };
        for (String[] r : irregular) if (last.equals(r[0])) return head + r[1];
        if (last.endsWith("y")) return head + last.substring(0, last.length() - 1) + "ieth";
        return head + last + "th";
    }

    /** A reply as the voice says it, sentence by sentence and, inside a sentence, piece by piece where it's marked |
     *  (a time or a number said on its own, so the replies built from them can be ready-made): each is made and
     *  stored on its own. */
    static List<String> pieces(String text) {
        List<String> out = new ArrayList<String>();
        for (String chunk : text.split("\\|")) out.addAll(sentences(chunk));
        return out;
    }

    /** What a sentence's ready-made sound is found by (tts/bank.idx): its words, in lower case, spaces evened out. */
    static String key(String sentence) {
        return sentence.trim().replaceAll("\\s+", " ").toLowerCase(Locale.US);
    }

    /** Splits a reply where the voice can take a breath, so the first part plays while the rest is made. */
    static List<String> sentences(String text) {
        List<String> out = new ArrayList<String>();
        // not inside 21.5, nor after "p.m." mid-sentence, nor after St. / Dr. (St. Clair)
        for (String s : text.split("(?<=[.?!])(?<!\\b(?:St|Dr|Mt|Ft)\\.)\\s+(?=[\\p{Lu}0-9“\"«])")) {   // also É, À, « (French)
            s = s.trim();
            if (s.length() > 0) out.add(s);
        }
        return out;
    }
}
