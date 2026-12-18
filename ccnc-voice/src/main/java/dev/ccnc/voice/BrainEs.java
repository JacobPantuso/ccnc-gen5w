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
 * Brain's Spanish (the ccnc.voice.es pack), the sibling of BrainFr: how a Spanish sentence is cut into words for the
 * intent model (tokens(), which must match train.py --lang es), Spanish numbers ("setenta y dos", "veintiuno",
 * "veintidós coma cinco", "veintidós y medio"), and the values in a sentence (slots). The values come out as Brain's
 * English ones ("passenger", "ocean blue", the app's package), so Act and the ccNC apps take the same command whatever
 * the language.
 *
 * Words are compared without accents, as clean() writes them ("calefaccion", "parabrisas", "nino" for "niño").
 */
final class BrainEs {
    private BrainEs() {}

    // ---- the intent model's words (same as train.py --lang es) ----

    /** Number words that stand for '#' in the model; not "un" / "una", which are mostly articles. */
    private static final Set<String> NUMBER_WORDS = new HashSet<String>(Arrays.asList(("cero uno dos tres cuatro cinco seis siete "
            + "ocho nueve diez once doce trece catorce quince dieciseis diecisiete dieciocho diecinueve veinte veintiuno veintidos "
            + "veintitres veintiun veintiuna veinticuatro veinticinco veintiseis veintisiete veintiocho veintinueve treinta cuarenta cincuenta "
            + "sesenta setenta ochenta noventa cien ciento").split(" ")));
    private static final Pattern DECIMAL = Pattern.compile("(?<=\\d)[.,](?=\\d)"), NOT_WORD = Pattern.compile("[^a-z0-9\\u0001]+"),
            NUMERIC = Pattern.compile("[0-9\\u0001]+"), MARKS = Pattern.compile("\\p{M}+");

    /** Lower case, accents off (é -> e, ñ -> n), apostrophes and hyphens as spaces, the degrees sign as a word, a decimal
     *  point or comma between digits kept. */
    static String clean(String text) {
        String s = text.toLowerCase(Locale.US).replace("œ", "oe").replace("æ", "ae");
        s = MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("").replace("°", " grados ");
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

    /** 0..29: each one word in Spanish ("veintidos"); "un" / "una" / "veintiun" / "veintiuna" as their number. */
    private static final Map<String, Integer> SMALL = new HashMap<String, Integer>();
    private static final Map<String, Integer> TENS = new HashMap<String, Integer>();
    private static final Map<String, Integer> HUNDREDS = new HashMap<String, Integer>();
    static {
        String[] s = ("cero uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciseis "
                + "diecisiete dieciocho diecinueve veinte veintiuno veintidos veintitres veinticuatro veinticinco veintiseis "
                + "veintisiete veintiocho veintinueve").split(" ");
        for (int i = 0; i < s.length; i++) SMALL.put(s[i], i);
        SMALL.put("un", 1); SMALL.put("una", 1); SMALL.put("veintiun", 21); SMALL.put("veintiuna", 21);
        TENS.put("treinta", 30); TENS.put("cuarenta", 40); TENS.put("cincuenta", 50); TENS.put("sesenta", 60);
        TENS.put("setenta", 70); TENS.put("ochenta", 80); TENS.put("noventa", 90);
        HUNDREDS.put("cien", 100); HUNDREDS.put("ciento", 100); HUNDREDS.put("doscientos", 200); HUNDREDS.put("doscientas", 200);
        HUNDREDS.put("trescientos", 300); HUNDREDS.put("trescientas", 300); HUNDREDS.put("cuatrocientos", 400);
        HUNDREDS.put("cuatrocientas", 400); HUNDREDS.put("quinientos", 500); HUNDREDS.put("quinientas", 500);
        HUNDREDS.put("seiscientos", 600); HUNDREDS.put("seiscientas", 600); HUNDREDS.put("setecientos", 700);
        HUNDREDS.put("setecientas", 700); HUNDREDS.put("ochocientos", 800); HUNDREDS.put("ochocientas", 800);
        HUNDREDS.put("novecientos", 900); HUNDREDS.put("novecientas", 900);
    }

    private static String at(String[] t, int i) { return i < t.length ? t[i] : ""; }

    /** 0..99 at t[i] ("veintidos", "setenta y dos", "treinta"): {value, words used}, or null. */
    private static int[] below100(String[] t, int i) {
        String w = at(t, i);
        Integer tens = TENS.get(w);
        if (tens != null) {
            if (at(t, i + 1).equals("y")) {
                Integer u = SMALL.get(at(t, i + 2));
                if (u != null && u >= 1 && u <= 9) return new int[]{tens + u, 3};
            }
            return new int[]{tens, 1};
        }
        Integer s = SMALL.get(w);
        return s != null ? new int[]{s, 1} : null;
    }

    /** A whole number at t[i] (digits, or words up to 999: "ciento veinte", "doscientos"): {value, words used}, or null. */
    private static int[] whole(String[] t, int i) {
        String w = at(t, i);
        if (w.matches("[0-9]+")) {
            try { return new int[]{Integer.parseInt(w), 1}; } catch (NumberFormatException e) { return null; }
        }
        Integer h = HUNDREDS.get(w);
        if (h != null) {
            int[] rest = h == 100 && w.equals("cien") ? null : below100(t, i + 1);
            return rest != null ? new int[]{h + rest[0], 1 + rest[1]} : new int[]{h, 1};
        }
        return below100(t, i);
    }

    /** A number with its decimals, said or written ("veintidos coma cinco", "22,5", "veintidos y medio"):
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
        if (at(t, j).equals("coma") || at(t, j).equals("punto")) {
            Integer d = SMALL.get(at(t, j + 1));
            if (d != null && d <= 9) { v += d / 10f; j += 2; }
            else if (at(t, j + 1).matches("[0-9]")) { v += Integer.parseInt(at(t, j + 1)) / 10f; j += 2; }
        } else if (at(t, j).equals("y") && at(t, j + 1).equals("medio")) {
            v += 0.5f; j += 2;
        }
        return new float[]{v, j - i};
    }

    /** True when an "un" / "una" at t[i] is said as a setting ("nivel uno", "en una"), not as the article ("un poco",
     *  "a una temperatura"): after "a" / "en" only when nothing but a unit or a polite end follows. */
    private static boolean setting(String[] t, int i) {
        String before = i > 0 ? t[i - 1] : "";
        if (before.equals("nivel") || before.equals("velocidad")) return true;
        if (!before.equals("a") && !before.equals("en")) return false;
        String next = at(t, i + 1);
        return next.isEmpty() || next.equals("grado") || next.equals("grados") || next.equals("por") || next.equals("ya")
                || next.equals("ahora") || next.equals("gracias");
    }

    /** "dos" that counts things, not a setting: "los dos lados", "las dos ventanas", "ambos". */
    private static boolean counting(String[] t, int i) {
        String before = i > 0 ? t[i - 1] : "", next = at(t, i + 1);
        return t[i].equals("dos") && (before.equals("los") || before.equals("las") || next.equals("lados")
                || next.equals("asientos") || next.equals("ventanas"));
    }

    private static boolean article(String w) { return w.equals("un") || w.equals("una"); }

    /** The first number in a cleaned sentence, or NaN. */
    static float number(String cleaned) {
        String[] t = cleaned.split(" ");
        for (int i = 0; i < t.length; i++) {
            if (article(t[i]) && !setting(t, i) || counting(t, i)) continue;
            float[] v = decimal(t, i);
            if (v != null) return v[0];
        }
        return Float.NaN;
    }

    /** The words as the screen shows them: numbers of ten or more, or with decimals, as digits with a decimal point
     *  ("pon la temperatura a veintidós coma cinco" -> "pon la temperatura a 22.5", as Mexico and the US write it);
     *  small ones stay words unless said as a setting ("nivel 2", "ventilador en 5"). Accents and the rest are kept. */
    static String digits(String text) {
        if (text == null || text.isEmpty()) return text;
        String[] shown = text.trim().split("\\s+");
        List<String> out = new ArrayList<String>();
        List<String> plain = new ArrayList<String>();
        List<Integer> owner = new ArrayList<Integer>();
        for (int k = 0; k < shown.length; k++) {
            String c = clean(shown[k]);
            if (c.isEmpty()) continue;
            for (String p : c.split(" ")) { plain.add(p); owner.add(k); }
        }
        if (plain.isEmpty()) return text;
        String[] t = plain.toArray(new String[0]);
        boolean fan = Arrays.asList(t).contains("ventilacion") || Arrays.asList(t).contains("ventilador");
        int nextShown = 0;
        for (int i = 0; i < t.length; ) {
            boolean set = setting(t, i) && (fan || !t[i - 1].equals("en") && !t[i - 1].equals("a"))
                    || (i > 0 && (t[i - 1].equals("ventilacion") || t[i - 1].equals("ventilador")))
                    || fan && i > 0 && (t[i - 1].equals("a") || t[i - 1].equals("en"));
            float[] v = article(t[i]) && !set || counting(t, i) ? null : decimal(t, i);
            int startWord = owner.get(i);
            int end = v == null ? i + 1 : i + (int) v[1];
            boolean frac = v != null && v[0] != Math.floor(v[0]);
            boolean whole = end >= t.length || !owner.get(end).equals(owner.get(end - 1));
            if (v != null && whole && startWord >= nextShown && (v[0] >= 10 || frac || set && v[0] >= 1)) {
                out.add(frac ? String.format(Locale.US, "%.1f", v[0]) : String.valueOf((int) v[0]));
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

    /** Spanish colour names (as cleaned) to Brain's English ones, longest first so "azul oceano" wins over "azul". */
    static final String[][] COLOURS = {{"rojo amanecer", "sunrise red"}, {"morado aurora", "aurora purple"},
            {"violeta relampago", "lightning violet"}, {"amarillo fresia", "freesia yellow"}, {"verde orquidea", "orchid green"},
            {"blanco polar", "polar white"}, {"blanco luna", "moon white"}, {"azul oceano", "ocean blue"},
            {"azul hielo", "ice blue"}, {"azul cielo", "sky blue"}, {"verde jade", "jade green"}, {"morado", "purple"},
            {"purpura", "purple"}, {"violeta", "violet"}, {"amarillo", "yellow"}, {"naranja", "orange"}, {"verde", "green"},
            {"blanco", "white"}, {"azul", "blue"}, {"rosa", "pink"}, {"rosado", "pink"}, {"cian", "cyan"}, {"rojo", "red"}};

    /** Feminine and plural colour words to the masculine singular the table above uses ("luces azules", "iluminación
     *  morada", "luces rojas"). */
    private static final Pattern COLOUR_FORMS = Pattern.compile("\\b(roj|blanc|amarill|morad|rosad)(?:a|as|os)\\b");
    private static final Pattern COLOUR_PLURALS = Pattern.compile("\\b(azul|verde|violeta|naranja|rosa|cian)(?:es|s)\\b");

    /** Spoken app names to ccNC packages, for app.open only ("abre el clima"); "clima" can also mean the weather, which
     *  the intent model tells apart. */
    static final String[][] APPS = {
            {"climatizacion", "dev.ccnc.climate"}, {"aire acondicionado", "dev.ccnc.climate"}, {"navegacion", "dev.ccnc.navi"},
            {"mapa", "dev.ccnc.navi"}, {"mapas", "dev.ccnc.navi"}, {"medios", "dev.ccnc.media"}, {"multimedia", "dev.ccnc.media"},
            {"musica", "dev.ccnc.media"}, {"radio", "dev.ccnc.radio"}, {"telefono", "dev.ccnc.phone"},
            {"el tiempo", "dev.ccnc.weather"}, {"pronostico", "dev.ccnc.weather"}, {"configuracion", "dev.ccnc.settings"},
            {"ajustes", "dev.ccnc.settings"}, {"energia", "dev.ccnc.ev"}, {"ev", "dev.ccnc.ev"},
            {"notas de voz", "dev.ccnc.voicememo"}, {"nota de voz", "dev.ccnc.voicememo"}, {"clima", "dev.ccnc.climate"},
    };

    private static final String POLITE = "(?:(?:por favor|puedes|podrias|puede|podria|me puedes|me podrias|oye|ok|okay|vale|"
            + "eh|este|bueno|a ver|quiero|quisiera|me gustaria) )*";
    /** How a route request starts: the words before the place ("llevame a", "ruta a", "busca"). */
    private static final Pattern PLACE_LEAD = Pattern.compile("^" + POLITE
            + "(?:llevame|lleveme|llevanos|conduce|conduceme|maneja|manejame|guiame|navega|navegacion|ruta|rumbo|indicaciones|vamos|vamonos|"
            + "ir|ve|voy|dirigete|como llego|como voy|busca|buscame|busque|encuentra|encuentrame|donde esta|donde queda|"
            + "donde hay|hay|muestrame|muestra)"
            + "(?: (?:a|al|hacia|hasta|para|por|en|con))? ");
    /** Sentences that start like a route request: heard again with the whole vocabulary whatever the first hearing
     *  seemed to ask (see Brain.ROUTE_LEAD). */
    private static final Pattern ROUTE_LEAD = Pattern.compile("^" + POLITE
            + "(?:llevame (?:a|al|hasta|hacia)|llevanos (?:a|al)|conduce (?:a|al|hasta)|maneja (?:a|al|hasta|hacia)|manejame (?:a|al)|"
            + "guiame (?:a|al|hasta)|ruta (?:a|al|hacia|para)|"
            + "navega (?:a|al|hacia)|navegacion (?:a|al|hacia)|vamos (?:a|al)|quiero ir|me gustaria ir|como llego|busca|buscame|"
            + "encuentra|donde esta|donde queda|indicaciones para) ");
    private static final Pattern PLACE_TAIL = Pattern.compile(" (?:por favor|ahora|ahora mismo|ya|cerca de aqui|cerca de mi|"
            + "por aqui|cerca|gracias|para mi|(?:el|la|los|las) mas cercan[oa]s?|mas cercan[oa]s?)$");
    /** The saved home or work right after a going word: "llevame a casa", "a mi casa", "al trabajo", "a la oficina". */
    private static final Pattern SAVED_HOME = Pattern.compile("(?:^|(?:^| )(?:a|hacia|rumbo|para|vamos|volvamos|regresa|regresemos|"
            + "vuelve|ir|de vuelta) )(?:mi casa|casa|nuestra casa|la casa)$"),
            SAVED_WORK = Pattern.compile("(?:^|(?:^| )(?:a|al|hacia|rumbo|para|ir|voy) )(?:el |mi |la )?(?:trabajo|oficina|chamba)$");
    private static final Pattern GOING = Pattern.compile("^(?:a casa|casa|a mi casa|al trabajo|a la oficina|trabajo|oficina)$"
            + "|(?:^| )(?:llevame|llevanos|lleveme|conduce|maneja|manejame|guiame|regresa|regresemos|regresamos|volvamos|volvemos|vuelve|"
            + "vuelvo|volver|regresar|vamos|vamonos|ve|ir|voy|navega|navegacion|ruta|rumbo|camino|vuelta|como llego)(?: |$)");

    static final Pattern FAN_LEVEL = Pattern.compile("(?:^| )(?:(?:a|en|al) (?:nivel |velocidad )?|(?:nivel|velocidad|ventilacion|ventilador) )"
            + "(?:\\d+(?:\\u0001\\d)?|un|una|uno|dos|tres|cuatro|cinco|seis|siete|ocho)(?: |$)");

    static boolean routeLike(String text) { return text != null && ROUTE_LEAD.matcher(clean(text)).find(); }

    static void slots(Context c, Brain.Meaning m) {
        String cleaned = clean(m.text);
        List<String> words = new ArrayList<String>(Arrays.asList(cleaned.split(" ")));
        m.number = number(cleaned);

        // "quita el vaho" asks for the defroster; "para" is "stop" at the start or before the thing ("para la calefacción"),
        // not "for" ("el aire para el conductor")
        boolean clearing = has(words, "vaho", "niebla", "hielo", "empanado", "empanados");
        boolean stop = words.size() > 0 && words.get(0).equals("para") && !has(words, "para mi", "para el conductor",
                "para el pasajero", "para todos");
        if (stop || has(words, "apaga", "apagar", "apague", "apagado", "apagada", "apagalo", "apagala", "apagalos", "apagalas",
                "desactiva", "desactivar", "desactive", "desactivado", "desactivada", "parar", "deten", "detener", "corta",
                "stop", "off", "cancela", "no enciendas", "no prendas", "no pongas", "sin", "desconecta", "deja de")
                || !clearing && has(words, "quita", "quitar", "quite", "quitale", "quitalo", "quitala")) m.on = Boolean.FALSE;
        else if (has(words, "enciende", "encender", "encienda", "encendido", "encendida", "prende", "prender", "prenda",
                "activa", "activar", "active", "activado", "activada", "conecta", "pon", "ponga", "ponle", "ponlo", "inicia",
                "empieza", "arranca", "on") || clearing && has(words, "quita", "quitar", "quite", "quitale")) m.on = Boolean.TRUE;

        if (has(words, "sube", "subir", "suba", "aumenta", "aumentar", "aumente", "mas fuerte", "mas calor", "mas caliente",
                "calienta", "mas rapido", "mas alto", "mas alta", "mas aire", "mas de", "acelera", "subele")) m.step = 1;
        else if (has(words, "baja", "bajar", "baje", "bajale", "reduce", "reducir", "reduzca", "disminuye", "menos", "mas fresco",
                "mas frio", "mas fria", "mas bajo", "mas baja", "enfria", "refresca", "frena", "mas suave")) m.step = -1;

        boolean rhd = dev.ccnc.common.Drive.rhd(c);
        // a bare "trasero" is also the backside ("tengo el trasero frío"): rear only with a seat, side or row word
        if (has(words, "trasera", "traseros", "traseras", "atras", "de atras", "detras", "asiento trasero", "lado trasero",
                "fila trasera")) m.side = "rear";
        else if (has(words, "ambos", "ambos lados", "los dos", "todos", "todos los asientos", "los asientos", "asientos"))
            m.side = "both";
        else if (has(words, "pasajero", "pasajera", "copiloto") && has(words, "mi asiento", "yo", "el mio", "conductor", "conductora")) m.side = "both";   // mine and the passenger's
        else if (has(words, "pasajero", "pasajera", "copiloto", "mi esposa", "mi esposo", "mi mujer", "mi marido", "mi novia",
                "mi novio")) m.side = "passenger";
        // the driver named ("y yo", "mi asiento"); "delanteros" alone is both front seats
        else if (has(words, "conductor", "conductora", "yo", "mi asiento", "el mio", "mi lado")) m.side = "driver";
        else if (has(words, "delantero", "delanteros", "delantera", "delanteras", "adelante")) m.side = "both";
        else if (has(words, "derecho", "derecha") && !has(words, "todo derecho")) m.side = rhd ? "driver" : "passenger";
        else if (has(words, "izquierdo", "izquierda")) m.side = rhd ? "passenger" : "driver";
        m.sideSaid = !"driver".equals(m.side) || has(words, "conductor", "conductora", "yo", "mi asiento", "el mio", "mi lado",
                "derecho", "derecha", "izquierdo", "izquierda") && !has(words, "todo derecho");

        // levels; "baja" alone is the verb (a step), "en baja" the level
        if (has(words, "a tope") && m.step < 0) m.on = Boolean.FALSE;   // bajado a tope: off
        else if (has(words, "alto", "alta", "fuerte", "max", "maximo", "al maximo", "a tope", "nivel 3", "nivel tres", "en 3",
                "en tres", "a 3", "a tres", "3", "tres")) m.level = 3;
        else if (has(words, "medio", "media", "mediano", "intermedio", "nivel 2", "nivel dos", "en 2", "en dos", "a 2", "a dos",
                "2", "dos") && !has(words, "los dos", "las dos")) m.level = 2;
        else if (has(words, "bajo", "en baja", "a baja", "nivel baja", "suave", "minimo", "al minimo", "nivel 1", "nivel uno",
                "en 1", "en uno", "a 1", "a uno", "1", "uno")) m.level = 1;
        // "más fuerte" / "menos fuerte" / "más alto" are steps, not the top level
        if (m.level == 3 && has(words, "mas fuerte", "menos fuerte", "mas alto", "mas alta", "mas baja", "mas bajo")
                && !has(words, "maximo", "max", "a tope", "tres", "3"))
            m.level = 0;

        // air flow: where the air goes
        boolean face = has(words, "cara", "rostro", "rejillas", "tablero", "pecho", "arriba", "hacia arriba"),
                feet = has(words, "pies", "pie", "piso", "suelo", "piernas", "abajo", "hacia abajo"),
                glass = has(words, "parabrisas", "vidrio", "vidrios", "cristal", "cristales", "ventana", "ventanas");
        if (face && feet) m.mode = "face_feet";
        else if (feet && glass) m.mode = "feet_windshield";
        else if (face) m.mode = "face";
        else if (feet) m.mode = "feet";
        else if (glass) m.mode = "windshield";
        else if (has(words, "ambos", "los dos")) m.mode = "face_feet";

        String padded = " " + cleaned + " ";
        String colours = " " + COLOUR_PLURALS.matcher(COLOUR_FORMS.matcher(cleaned).replaceAll("$1o")).replaceAll("$1") + " ";
        for (String[] col : COLOURS) if (colours.contains(" " + col[0] + " ")) { m.colour = col[1]; break; }
        for (String[] a : APPS) if (padded.contains(" " + a[0] + " ")) { m.app = a[1]; break; }

        float unsure = Brain.SURE - 0.01f;
        // a seat or wheel command names the seat or the wheel
        if (m.intent.startsWith("seat.") && !has(words, "asiento", "asientos", "trasero", "espalda", "respaldo", "nalgas"))
            m.confidence = Math.min(m.confidence, unsure);
        if ("wheel.heat".equals(m.intent) && !has(words, "volante", "manos"))
            m.confidence = Math.min(m.confidence, unsure);
        // battery conditioning names the battery or conditioning
        if (m.intent.startsWith("ev.") && !has(words, "bateria", "acondicionamiento", "acondicionar", "acondiciona"))
            m.confidence = Math.min(m.confidence, unsure);
        // a fan number is a level only when said as one ("ventilador en cinco"), not "un poco más"
        if (m.intent.startsWith("climate.fan_") && !Float.isNaN(m.number) && !FAN_LEVEL.matcher(cleaned).find()) m.number = Float.NaN;
        if (m.intent.startsWith("climate.fan_") && Float.isNaN(m.number)) {
            if (has(words, "max", "maximo", "al maximo", "a tope")) m.number = 8;
            else if (has(words, "min", "minimo", "al minimo")) m.number = 1;
        }
        if ("climate.temp_set".equals(m.intent) && !Float.isNaN(m.number)
                && !(m.number >= 14 && m.number <= 32) && !(m.number >= 57 && m.number <= 90))
            m.confidence = Math.min(m.confidence, unsure);
        boolean setpoint = "climate.temp_set".equals(m.intent) && !Float.isNaN(m.number) && has(words, "grados", "temperatura");
        if (Brain.CHANGES_CAR.matcher(m.intent).find() && !setpoint && routeLike(m.text))
            m.confidence = Math.min(m.confidence, unsure);
        if ("nav.home".equals(m.intent) || "nav.work".equals(m.intent)) {
            String end = cleaned;
            for (int i = 0; i < 3; i++) end = PLACE_TAIL.matcher(end).replaceAll("");
            boolean saved = "nav.home".equals(m.intent) ? SAVED_HOME.matcher(end).find() : SAVED_WORK.matcher(end).find();
            if (!saved && PLACE_LEAD.matcher(cleaned).find()) m.intent = "nav.place";   // "la casa de mi mamá", "casa blanca"
            else if (!GOING.matcher(end).find()) m.confidence = Math.min(m.confidence, unsure);
        }
        if ("nav.place".equals(m.intent)) m.place = place(m.text);
    }

    /** The place in a route request, as said (accents kept): the words after the lead, without the polite end. */
    static String place(String text) {
        String[] shown = text.trim().toLowerCase(new Locale("es")).replace('’', '\'').split("[^\\p{L}0-9,.]+");
        List<String> keep = new ArrayList<String>();
        List<String> plain = new ArrayList<String>();
        for (String s : shown) {
            String c = clean(s);
            if (c.isEmpty() || c.indexOf(' ') >= 0) continue;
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
            to -= count(tail.group().trim());
        }
        if (from >= to) return null;
        // the apostrophe the split took apart: "mcdonald s" -> "mcdonald's"
        String out = join(keep, from, to).replaceAll("(\\p{L}) s(?= |$)", "$1's").trim();
        return out.isEmpty() ? null : out;
    }

    private static int count(String s) { String t = s.trim(); return t.isEmpty() ? 0 : t.split(" ").length; }

    private static String join(List<String> w, int from, int to) {
        StringBuilder b = new StringBuilder();
        for (int i = from; i < to; i++) { if (b.length() > 0) b.append(' '); b.append(w.get(i)); }
        return b.toString();
    }
}
