package dev.ccnc.voice;

import android.content.Context;

import java.text.Normalizer;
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
 * Brain's French (the ccnc.voice.fr pack): how a French sentence is cut into words for the intent model (tokens(),
 * which must match train.py --lang fr), French numbers ("soixante-douze", "vingt et un", "vingt-deux virgule cinq"),
 * and the values in a sentence (slots). The values come out as Brain's English ones ("passenger", "ocean blue", the
 * app's package), so Act and the ccNC apps take the same command whatever the language.
 *
 * Words are compared without accents, as cleanFr() writes them ("siege", "degres", "pare brise").
 */
final class BrainFr {
    private BrainFr() {}

    // ---- the intent model's words (same as train.py --lang fr) ----

    /** Number words that stand for '#' in the model; not "un" / "une", which are mostly articles. */
    private static final Set<String> NUMBER_WORDS = new HashSet<String>(Arrays.asList(("zero deux trois quatre cinq six sept huit "
            + "neuf dix onze douze treize quatorze quinze seize vingt vingts trente quarante cinquante soixante septante huitante "
            + "octante nonante cent cents").split(" ")));
    private static final Pattern DECIMAL = Pattern.compile("(?<=\\d)[.,](?=\\d)"), NOT_WORD = Pattern.compile("[^a-z0-9\\u0001]+"),
            NUMERIC = Pattern.compile("[0-9\\u0001]+"), MARKS = Pattern.compile("\\p{M}+");

    /** Lower case, accents off (é -> e, œ -> oe), apostrophes and hyphens as spaces ("l'air" -> "l air", "vingt-deux" ->
     *  "vingt deux"), the degrees sign as a word, a decimal point or comma between digits kept. */
    static String clean(String text) {
        String s = text.toLowerCase(Locale.US).replace("œ", "oe").replace("æ", "ae");
        s = MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("").replace("°", " degres ");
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

    // ---- numbers ----

    private static final List<String> UNITS = Arrays.asList("zero", "un", "deux", "trois", "quatre", "cinq", "six", "sept",
            "huit", "neuf", "dix", "onze", "douze", "treize", "quatorze", "quinze", "seize");
    private static final Map<String, Integer> TENS = new HashMap<String, Integer>();
    static {
        TENS.put("vingt", 20); TENS.put("trente", 30); TENS.put("quarante", 40); TENS.put("cinquante", 50);
        TENS.put("soixante", 60); TENS.put("septante", 70); TENS.put("huitante", 80); TENS.put("octante", 80);
        TENS.put("nonante", 90);
    }

    private static String at(String[] t, int i) { return i < t.length ? t[i] : ""; }

    /** 1..19 at t[i] ("un", "douze", "dix sept"): {value, words used}, or null. */
    private static int[] small(String[] t, int i) {
        String w = at(t, i);
        if (w.equals("dix")) {
            int u = UNITS.indexOf(at(t, i + 1));
            if (u >= 7 && u <= 9) return new int[]{10 + u, 2};
            return new int[]{10, 1};
        }
        int u = UNITS.indexOf(w.equals("une") ? "un" : w);
        return u >= 1 ? new int[]{u, 1} : null;
    }

    /** 0..99 at t[i], in French words (hyphens already spaces): {value, words used}, or null. */
    private static int[] below100(String[] t, int i) {
        String w = at(t, i);
        Integer tens = TENS.get(w);
        if (w.equals("quatre") && (at(t, i + 1).equals("vingt") || at(t, i + 1).equals("vingts"))) tens = 80;
        if (tens != null) {
            int j = i + (tens == 80 && w.equals("quatre") ? 2 : 1), v = tens;
            boolean et = at(t, j).equals("et");
            int[] u = small(t, et ? j + 1 : j);
            // "vingt et un", "soixante et onze", "soixante douze", "quatre vingt dix neuf"; "vingt deux"
            if (u != null && (et ? u[0] == 1 || u[0] == 11 : true) && (u[0] <= 9 || tens == 60 || tens == 80)) {
                v += u[0];
                j += u[1] + (et ? 1 : 0);
            }
            return new int[]{v, j - i};
        }
        if (w.equals("zero")) return new int[]{0, 1};
        return small(t, i);
    }

    /** A whole number at t[i] (digits, or words up to 999: "cent vingt", "deux cents"): {value, words used}, or null. */
    private static int[] whole(String[] t, int i) {
        String w = at(t, i);
        if (w.matches("[0-9]+")) {
            try { return new int[]{Integer.parseInt(w), 1}; } catch (NumberFormatException e) { return null; }
        }
        int[] v = w.equals("cent") ? new int[]{1, 0} : below100(t, i);
        if (v == null) return null;
        int j = i + v[1];
        String c = at(t, j);
        if ((c.equals("cent") || c.equals("cents")) && v[0] >= 1 && v[0] <= 9) {
            int[] rest = below100(t, j + 1);
            int value = v[0] * 100 + (rest != null ? rest[0] : 0);
            return new int[]{value, j + 1 + (rest != null ? rest[1] : 0) - i};
        }
        return v[1] == 0 ? null : v;
    }

    /** A number with its decimals, said or written ("vingt deux virgule cinq", "22,5", "vingt et un et demi"):
     *  {value, words used}, or null. */
    private static float[] decimal(String[] t, int i) {
        String w = at(t, i).replace('\u0001', '.');
        if (w.matches("[0-9]+\\.[0-9]+")) {
            try { return new float[]{Float.parseFloat(w), 1}; } catch (NumberFormatException e) { return null; }
        }
        int[] n = whole(t, i);
        if (n == null) return null;
        float v = n[0];
        int j = i + n[1];
        if (at(t, j).equals("virgule")) {
            int d = UNITS.indexOf(at(t, j + 1));
            if (d >= 0 && d <= 9) { v += d / 10f; j += 2; }
            else if (at(t, j + 1).matches("[0-9]")) { v += Integer.parseInt(at(t, j + 1)) / 10f; j += 2; }
        } else if (at(t, j).equals("et") && (at(t, j + 1).equals("demi") || at(t, j + 1).equals("demie"))) {
            v += 0.5f; j += 2;
        }
        return new float[]{v, j - i};
    }

    /** The first number in a cleaned sentence, or NaN. "un" / "une" alone count only after "niveau", "a", "sur" or
     *  "vitesse" ("niveau un"), not as the article ("un peu", "une borne"). */
    static float number(String cleaned) {
        String[] t = cleaned.split(" ");
        for (int i = 0; i < t.length; i++) {
            if ((t[i].equals("un") || t[i].equals("une")) && !setting(t, i)) continue;
            float[] v = decimal(t, i);
            if (v != null) return v[0];
        }
        return Float.NaN;
    }

    private static boolean setting(String[] t, int i) {
        String before = i > 0 ? t[i - 1] : "";
        return before.equals("niveau") || before.equals("vitesse") || before.equals("a") || before.equals("sur");
    }

    /** The words as the screen shows them: numbers of ten or more, or with decimals, as digits with a French decimal
     *  comma ("règle la température à vingt-deux virgule cinq" -> "règle la température à 22,5"); small ones stay
     *  words unless said as a setting ("niveau 2", "ventilation à 5"). Accents and the rest are kept. */
    static String digits(String text) {
        if (text == null || text.isEmpty()) return text;
        // the words as shown, cut where clean() cuts them, so word i here is word i there
        String[] shown = text.trim().split("\\s+");
        List<String> out = new ArrayList<String>();
        List<String> plain = new ArrayList<String>();   // clean() of each word shown, split at hyphens
        List<Integer> owner = new ArrayList<Integer>(); // which shown word each plain word is part of
        for (int k = 0; k < shown.length; k++) {
            String c = clean(shown[k]);
            if (c.isEmpty()) continue;
            for (String p : c.split(" ")) { plain.add(p); owner.add(k); }
        }
        String[] t = plain.toArray(new String[0]);
        boolean fan = Arrays.asList(t).contains("ventilation") || Arrays.asList(t).contains("ventilateur");
        int nextShown = 0;
        for (int i = 0; i < t.length; ) {
            boolean set = setting(t, i) || (i > 0 && (t[i - 1].equals("ventilation") || t[i - 1].equals("ventilateur")))
                    || fan && i > 0 && (t[i - 1].equals("a") || t[i - 1].equals("sur"));
            float[] v = (t[i].equals("un") || t[i].equals("une")) && !set ? null : decimal(t, i);
            int startWord = owner.get(i);
            int end = v == null ? i + 1 : i + (int) v[1];
            boolean frac = v != null && v[0] != Math.floor(v[0]);
            // only whole shown words: a number that ends part-way through one ("soixante-dix-huit" heard short) stays
            boolean whole = end >= t.length || !owner.get(end).equals(owner.get(end - 1));
            if (v != null && whole && startWord >= nextShown && (v[0] >= 10 || frac || set && v[0] >= 1)) {
                out.add(frac ? String.format(Locale.US, "%.1f", v[0]).replace('.', ',') : String.valueOf((int) v[0]));
                nextShown = owner.get(end - 1) + 1;
                i = end;
            } else {
                int last = owner.get(Math.min(end, t.length) - 1);
                for (int k = Math.max(startWord, nextShown); k <= last; k++) out.add(shown[k]);
                nextShown = Math.max(nextShown, last + 1);
                i = end;
                while (i < t.length && owner.get(i) < nextShown) i++;
            }
        }
        StringBuilder b = new StringBuilder();
        for (String s : out) { if (b.length() > 0) b.append(' '); b.append(s); }
        return b.toString();
    }

    // ---- values in the sentence ----

    /** words without these phrases (each a run of words). */
    private static List<String> without(List<String> words, String... phrases) {
        List<String> out = new java.util.ArrayList<String>(words);
        for (String ph : phrases) {
            String[] p = ph.split(" ");
            for (int i = 0; i + p.length <= out.size(); ) {
                boolean at = true;
                for (int j = 0; j < p.length && at; j++) at = out.get(i + j).equals(p[j]);
                if (at) for (int j = 0; j < p.length; j++) out.remove(i); else i++;
            }
        }
        return out;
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

    /** French colour names (as cleaned) to Brain's English ones, longest first so "bleu ocean" wins over "bleu". */
    static final String[][] COLOURS = {{"rouge soleil levant", "sunrise red"}, {"violet aurore", "aurora purple"},
            {"violet eclair", "lightning violet"}, {"jaune freesia", "freesia yellow"}, {"vert orchidee", "orchid green"},
            {"blanc polaire", "polar white"}, {"blanc lunaire", "moon white"}, {"bleu ocean", "ocean blue"},
            {"bleu glace", "ice blue"}, {"bleu ciel", "sky blue"}, {"vert jade", "jade green"}, {"violet", "purple"},
            {"mauve", "violet"}, {"jaune", "yellow"}, {"orange", "orange"}, {"vert", "green"}, {"blanc", "white"},
            {"bleu", "blue"}, {"rose", "pink"}, {"cyan", "cyan"}, {"rouge", "red"}};

    /** Spoken app names to ccNC packages. */
    static final String[][] APPS = {
            {"climatisation", "dev.ccnc.climate"}, {"clim", "dev.ccnc.climate"}, {"navigation", "dev.ccnc.navi"},
            {"carte", "dev.ccnc.navi"}, {"cartes", "dev.ccnc.navi"}, {"plan", "dev.ccnc.navi"}, {"medias", "dev.ccnc.media"},
            {"media", "dev.ccnc.media"}, {"musique", "dev.ccnc.media"}, {"radio", "dev.ccnc.radio"},
            {"telephone", "dev.ccnc.phone"}, {"meteo", "dev.ccnc.weather"}, {"reglages", "dev.ccnc.settings"},
            {"parametres", "dev.ccnc.settings"}, {"configuration", "dev.ccnc.settings"}, {"energie", "dev.ccnc.ev"},
            {"ev", "dev.ccnc.ev"}, {"memo vocal", "dev.ccnc.voicememo"}, {"memos vocaux", "dev.ccnc.voicememo"},
    };

    private static final String POLITE = "(?:(?:s il te plait|s il vous plait|est ce que tu peux|est ce que vous pouvez|peux tu|pouvez vous|"
            + "pourrais tu|pourriez vous|tu peux|he|ok|okay|euh|bon|alors|je veux|je voudrais|j aimerais) )*";
    /** How a route request starts: the words before the place ("emmene moi a", "itineraire vers", "trouve"). */
    private static final Pattern PLACE_LEAD = Pattern.compile("^" + POLITE
            + "(?:(?:emmene|amene|ramene|conduis|guide|trouve|montre) moi|emmenez moi|conduisez moi|itineraire|navigation|navigue|"
            + "direction|directions|va|allons|aller|allez|je vais|on va|comment aller|comment je vais|cherche|recherche|"
            + "trouve|trouvez|ou est|ou se trouve|ou sont|y a t il|il y a|montre)"
            + "(?: (?:a|au|aux|vers|chez|jusqu a|jusqu au|pour|en|dans))? ");
    /** Sentences that start like a route request: heard again with the whole vocabulary whatever the first hearing
     *  seemed to ask (see Brain.ROUTE_LEAD). */
    private static final Pattern ROUTE_LEAD = Pattern.compile("^" + POLITE
            + "(?:(?:emmene|amene|conduis|guide) moi (?:a|au|aux|vers|chez|jusqu)|emmenez moi|conduisez moi|itineraire (?:vers|pour)|"
            + "navigation vers|navigue vers|va a|va au|allons a|allons au|je veux aller|je voudrais aller|comment aller|"
            + "trouve|cherche|recherche|ou est|ou se trouve) ");
    private static final Pattern PLACE_TAIL = Pattern.compile(" (?:s il te plait|s il vous plait|maintenant|tout de suite|"
            + "pres d ici|pres de moi|dans le coin|a proximite|merci|pour moi|(?:le|la|les) plus proche?s?)$");
    /** The saved home or work right after a going word: "rentre a la maison", "chez moi", "au bureau", "au boulot". */
    private static final Pattern SAVED_HOME = Pattern.compile("(?:^|(?:^| )(?:a|vers|direction|rentre|rentrons|rentrer|maison|"
            + "moi|va|aller|on rentre) )(?:la maison|maison|chez moi|chez nous|mon domicile|domicile)$|^(?:on )?rentr(?:e|ons|er)$|"
            + "(?:^| )chez moi$"),
            SAVED_WORK = Pattern.compile("(?:^|(?:^| )(?:a|au|vers|direction|va|aller|vais) )(?:le |mon )?(?:travail|bureau|boulot)$");
    private static final Pattern GOING = Pattern.compile("^(?:a la maison|maison|chez moi|au travail|au bureau|travail|bureau)$"
            + "|(?:^| )(?:emmene|amene|ramene|conduis|guide|rentre|rentrons|rentrer|va|vais|aller|allons|navigation|itineraire|"
            + "direction|chemin|route|retour|on rentre)(?: |$)");

    static final Pattern FAN_LEVEL = Pattern.compile("(?:^| )(?:(?:a|sur|au) (?:niveau |vitesse )?|(?:niveau|vitesse|ventilation|ventilateur) )"
            + "(?:\\d+(?:\\u0001\\d)?|un|une|deux|trois|quatre|cinq|six|sept|huit)(?: |$)");

    static boolean routeLike(String text) { return text != null && ROUTE_LEAD.matcher(clean(text)).find(); }

    static void slots(Context c, Brain.Meaning m) {
        String cleaned = clean(m.text);
        List<String> words = new ArrayList<String>(Arrays.asList(cleaned.split(" ")));
        m.number = number(cleaned);

        if (has(words, "eteins", "eteindre", "eteint", "eteinte", "eteignez", "arrete", "arreter", "arretez", "desactive",
                "desactiver", "desactivez", "desactivee", "coupe", "couper", "coupez", "stop", "off", "annule",
                "ne mets pas", "n allume pas", "ne mets plus", "pas de", "sans")) m.on = Boolean.FALSE;
        else if (has(words, "allume", "allumer", "allumez", "allumee", "active", "activer", "activez", "activee", "demarre",
                "demarrer", "en marche", "mets", "mettez", "lance", "on")) m.on = Boolean.TRUE;

        if (has(words, "monte", "monter", "montez", "augmente", "augmenter", "augmentez", "plus fort", "plus chaud", "rechauffe",
                "plus vite", "plus haut", "plus haute", "plus d air", "plus de", "accelere", "hausse")) m.step = 1;
        else if (has(words, "baisse", "baisser", "baissez", "diminue", "diminuer", "diminuez", "moins", "plus frais", "plus froid",
                "plus bas", "plus basse", "refroidis", "ralentis", "descends", "plus doux")) m.step = -1;

        boolean rhd = dev.ccnc.common.Drive.rhd(c);
        if (has(words, "arriere", "derriere")) m.side = "rear";
        else if (has(words, "les deux", "tout le monde", "tous les sieges", "les sieges", "sieges", "deux sieges", "les deux sieges"))
            m.side = "both";
        else if (has(words, "passager", "passagere") && has(words, "mon siege", "moi", "le mien", "conducteur", "conductrice")) m.side = "both";   // mine and the passenger's
        else if (has(words, "passager", "passagere", "ma femme", "mon mari", "ma conjointe", "mon conjoint", "ma blonde", "mon chum"))
            m.side = "passenger";
        // the driver named ("et moi", "mon siège"); "avant" alone is both front seats (sièges avant)
        else if (has(words, "conducteur", "conductrice", "moi", "mon siege", "le mien", "ma place", "mon cote")) m.side = "driver";
        else if (has(words, "avant")) m.side = "both";
        else if (has(words, "droite", "droit") && !has(words, "tout droit")) m.side = rhd ? "driver" : "passenger";
        else if (has(words, "gauche")) m.side = rhd ? "passenger" : "driver";
        m.sideSaid = !"driver".equals(m.side) || has(words, "conducteur", "conductrice", "moi", "mon siege", "le mien", "ma place",
                "mon cote", "droite", "droit", "gauche") && !has(words, "tout droit");

        // "les deux" is both sides, not level 2: the level words are looked for without it
        List<String> lw = without(words, "tous les deux", "toutes les deux", "les deux", "deux sieges", "deux cotes", "deux places");
        if (has(words, "a fond") && m.step < 0) m.on = Boolean.FALSE;   // à fond vers le bas: off
        else if (has(lw, "fort", "forte", "max", "maximum", "au maximum", "eleve", "haut", "a fond", "niveau 3",
                "niveau trois", "sur 3", "sur trois", "a 3", "a trois", "3", "trois")) m.level = 3;
        else if (has(lw, "moyen", "moyenne", "milieu", "intermediaire", "niveau 2", "niveau deux", "sur 2", "sur deux",
                "a 2", "a deux", "2", "deux")) m.level = 2;
        else if (has(lw, "faible", "bas", "doux", "minimum", "au minimum", "niveau 1", "niveau un", "sur 1", "sur un",
                "a 1", "a un", "1", "un peu")) m.level = 1;
        // "plus fort" is a step up, not the highest level
        if (m.level == 3 && m.step > 0 && has(words, "plus fort") && !has(words, "maximum", "max", "a fond", "trois", "3")) m.level = 0;

        // air flow: where the air goes
        boolean face = has(words, "visage", "figure", "aerateurs", "aerateur", "tableau de bord", "buste", "en haut", "vers le haut"),
                feet = has(words, "pieds", "pied", "plancher", "sol", "jambes", "en bas", "vers le bas"),
                glass = has(words, "pare brise", "vitre", "vitres", "fenetre", "fenetres");
        if (face && feet) m.mode = "face_feet";
        else if (feet && glass) m.mode = "feet_windshield";
        else if (face) m.mode = "face";
        else if (feet) m.mode = "feet";
        else if (glass) m.mode = "windshield";
        else if (has(words, "les deux", "deux niveaux")) m.mode = "face_feet";

        String padded = " " + cleaned + " ";
        for (String[] col : COLOURS) if (padded.contains(" " + col[0] + " ")) { m.colour = col[1]; break; }
        for (String[] a : APPS) if (padded.contains(" " + a[0] + " ")) { m.app = a[1]; break; }

        float unsure = Brain.SURE - 0.01f;
        // a seat or wheel command names the seat or the wheel
        if (m.intent.startsWith("seat.") && !has(words, "siege", "sieges", "fesses", "dos", "assise", "dossier"))
            m.confidence = Math.min(m.confidence, unsure);
        if ("wheel.heat".equals(m.intent) && !has(words, "volant", "mains"))
            m.confidence = Math.min(m.confidence, unsure);
        // battery conditioning names the battery or conditioning
        if (m.intent.startsWith("ev.") && !has(words, "batterie", "conditionnement", "conditionne", "conditionner", "prechauffage",
                "prechauffer", "preconditionnement"))
            m.confidence = Math.min(m.confidence, unsure);
        // a fan number is a level only when said as one ("ventilation à cinq"), not "un peu plus"
        if (m.intent.startsWith("climate.fan_") && !Float.isNaN(m.number) && !FAN_LEVEL.matcher(cleaned).find()) m.number = Float.NaN;
        if (m.intent.startsWith("climate.fan_") && Float.isNaN(m.number)) {
            if (has(words, "max", "maximum", "a fond", "au maximum")) m.number = 8;
            else if (has(words, "min", "minimum", "au minimum")) m.number = 1;
        }
        if ("climate.temp_set".equals(m.intent) && !Float.isNaN(m.number)
                && !(m.number >= 14 && m.number <= 32) && !(m.number >= 57 && m.number <= 90))
            m.confidence = Math.min(m.confidence, unsure);
        boolean setpoint = "climate.temp_set".equals(m.intent) && !Float.isNaN(m.number) && has(words, "degres", "temperature");
        if (Brain.CHANGES_CAR.matcher(m.intent).find() && !setpoint && routeLike(m.text))
            m.confidence = Math.min(m.confidence, unsure);
        if ("nav.home".equals(m.intent) || "nav.work".equals(m.intent)) {
            String end = cleaned;
            for (int i = 0; i < 3; i++) end = PLACE_TAIL.matcher(end).replaceAll("");
            boolean saved = "nav.home".equals(m.intent) ? SAVED_HOME.matcher(end).find() : SAVED_WORK.matcher(end).find();
            if (!saved && PLACE_LEAD.matcher(cleaned).find()) m.intent = "nav.place";   // "la maison du peuple", "bureau en gros"
            else if (!GOING.matcher(end).find()) m.confidence = Math.min(m.confidence, unsure);
        }
        if ("nav.place".equals(m.intent)) m.place = place(m.text);
    }

    /** The place in a route request, as said (accents kept): the words after the lead, without the polite end. */
    static String place(String text) {
        String[] shown = text.trim().toLowerCase(Locale.FRENCH).replace('’', '\'').split("[^\\p{L}0-9,.]+");
        List<String> keep = new ArrayList<String>();
        List<String> plain = new ArrayList<String>();
        for (String s : shown) {
            String c = clean(s);
            if (c.isEmpty()) continue;
            if (c.indexOf(' ') >= 0) continue;   // can't happen: the split above cuts where clean() does
            keep.add(s); plain.add(c);
        }
        String p = join(plain, 0, plain.size());
        Matcher lead = PLACE_LEAD.matcher(p);
        int from = 0;
        if (lead.find()) from = count(p.substring(0, lead.end()));
        int to = plain.size();
        for (int i = 0; i < 3; i++) {
            Matcher tail = PLACE_TAIL.matcher(join(plain, from, to));
            if (!tail.find()) break;
            to -= count(tail.group().trim()) ;
        }
        if (from >= to) return null;
        String out = join(keep, from, to);
        // the elisions the split took apart: "l hôpital" -> "l'hôpital"
        out = out.replaceAll("(^| )([ldjnmstc]|qu) (?=[aeiouyhâàéèêëîïôûù])", "$1$2'").replaceAll("(\\p{L}) s(?= |$)", "$1's");
        return out.trim().isEmpty() ? null : out.trim();
    }

    private static int count(String s) { String t = s.trim(); return t.isEmpty() ? 0 : t.split(" ").length; }

    private static String join(List<String> w, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) { if (b.length() > 0) b.append(' '); b.append(w.get(i)); }
        return b.toString();
    }
}
