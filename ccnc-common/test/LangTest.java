package dev.ccnc.common;

import java.util.Locale;

/** What {@link Lang} gives in each language. Run by lang-test.sh. */
public final class LangTest {
    private static int fails, n;

    private static void eq(String want, String got) {
        n++;
        if (!want.equals(got)) { fails++; System.out.println("FAIL: want \"" + want + "\", got \"" + got + "\""); }
    }

    private static void lang(String l, String c) { Locale.setDefault(new Locale(l, c)); }

    public static void main(String[] a) {
        lang("en", "US");
        eq("Weather", Lang.t("Weather"));
        eq("Home", Lang.t(Lang.asIs("Home")));
        eq("To Home", Lang.f("To {}", Lang.asIs("Home")));
        eq("Departure 2", Lang.f("Departure {}", 2));

        lang("es", "US");
        eq("Clima", Lang.t("Climate"));
        eq("Climate", Lang.t(Lang.asIs("Climate")));               // the driver's own word stays
        eq("Salida 2", Lang.f("Departure {}", 2));
        eq("Radio (original)", Lang.t("Radio (stock)"));
        eq("Not in the list", Lang.t("Not in the list"));
        eq("", Lang.t(""));
        eq("a {}", Lang.f("to {}", "{}"));                         // an argument is never filled in again
        n++;
        if (Lang.t(null) != null) fails++;

        eq("Conductor 1", Lang.part(Lang.driver("Driver 1")));     // the car's own default name
        eq("Violet", Lang.part(Lang.driver("Violet")));            // a driver's name that is also a colour
        eq("Se detuvo el Modo mascota.", Lang.part("Dog Mode was stopped."));

        lang("fr", "CA");
        eq("Climatisation", Lang.t("Climate"));
        eq("Climate", Lang.part(Lang.asIs("Climate")));
        eq("Départ 1", Lang.f("Departure {}", 1));

        lang("ko", "KR");
        eq("날씨", Lang.t("Weather"));
        eq("Departure 1", Lang.f("Departure {}", 1));              // Korean has menu names only: a line stays in one language
        eq("Weather", Lang.part("Weather"));

        lang("de", "DE");
        eq("Weather", Lang.t("Weather"));

        for (String[] w : new String[][]{LangEs.WORDS, LangFr.WORDS}) {
            n++;
            if (w.length % 2 != 0) { fails++; System.out.println("FAIL: odd word list"); }
            for (int i = 0; i + 1 < w.length; i += 2) if (w[i + 1].trim().isEmpty()) { fails++; System.out.println("FAIL: no words for " + w[i]); }
        }
        System.out.println(fails == 0 ? "lang: " + n + " checks passed" : "lang: " + fails + " FAILED");
        if (fails > 0) System.exit(1);
    }
}
