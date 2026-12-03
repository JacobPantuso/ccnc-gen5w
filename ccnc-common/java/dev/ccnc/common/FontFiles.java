package dev.ccnc.common;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Font files on a USB stick, grouped into fonts by their names. Plain Java, tested off the car (ccnc-settings/test). */
public final class FontFiles {
    private FontFiles() {}

    public static final long MAX = 8 * 1024 * 1024;
    /** The folder on the stick. */
    public static final String FOLDER = "ccNC Fonts";

    /** One font: its regular, semibold and bold files (the last two may be null). */
    public static final class Family {
        public final String name;
        public final File[] files = new File[3];
        Family(String name) { this.name = name; }
    }

    private static final Pattern WEIGHT = Pattern.compile("(?i)^(.*?)[-_ ]*(regular|book|roman|medium|semi-?bold|demi-?bold|bold)$");
    private static final Pattern OTHER = Pattern.compile("(?i).*(italic|oblique|thin|light|black|heavy|condensed)$");

    /** Fonts with a file usable as the regular weight. */
    public static List<Family> group(List<File> files) {
        Map<String, Family> all = new TreeMap<String, Family>(String.CASE_INSENSITIVE_ORDER);
        Map<String, File> medium = new TreeMap<String, File>(String.CASE_INSENSITIVE_ORDER);
        for (File f : files) {
            String n = f.getName(), l = n.toLowerCase(Locale.US);
            if (n.startsWith(".") || !(l.endsWith(".ttf") || l.endsWith(".otf"))) continue;
            String base = n.substring(0, n.length() - 4).trim();
            if (base.length() == 0 || OTHER.matcher(base).matches()) continue;
            Matcher m = WEIGHT.matcher(base);
            String w = "regular", stem = base;
            if (m.matches() && m.group(1).length() > 0) { stem = m.group(1); w = m.group(2).toLowerCase(Locale.US).replace("-", ""); }
            if (w.equals("medium")) { medium.put(stem, f); }
            Family fam = all.get(stem);
            if (fam == null) all.put(stem, fam = new Family(stem.length() > 40 ? stem.substring(0, 40) : stem));
            int i = w.equals("bold") ? 2 : w.startsWith("semi") || w.startsWith("demi") ? 1 : w.equals("medium") ? -1 : 0;
            if (i >= 0 && fam.files[i] == null) fam.files[i] = f;
        }
        List<Family> out = new ArrayList<Family>();
        for (Map.Entry<String, Family> e : all.entrySet()) {
            Family f = e.getValue();
            if (f.files[0] == null) f.files[0] = medium.get(e.getKey());
            if (f.files[0] != null) out.add(f);
        }
        return out;
    }

    /** A TrueType or OpenType font by its first bytes (not a collection: Android 4.4 can't pick from one). */
    public static boolean font(byte[] h) {
        if (h == null || h.length < 4) return false;
        return (h[0] == 0 && h[1] == 1 && h[2] == 0 && h[3] == 0) || (h[0] == 'O' && h[1] == 'T' && h[2] == 'T' && h[3] == 'O')
                || (h[0] == 't' && h[1] == 'r' && h[2] == 'u' && h[3] == 'e');
    }
}
