package dev.ccnc.voice;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.Locale;

/**
 * test/run.sh: each line of a conversation file is a sentence said to Voice, read as the car reads it (Brain, FollowUp)
 * and passed through Act's checks; what Voice would do is printed. A line "sentence => intent key=value ..." also
 * checks the result ("do" or "ask" or "missed" may stand for the outcome). "---" starts a new conversation; "wait 60"
 * moves the clock on 60 s; "#" lines are notes.
 */
final class Run {
    public static void main(String[] a) throws Exception {
        Brain b = Brain.read(new FileInputStream(a[0]), a[1]);
        BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(a[2]), "UTF-8"));
        int n = 0, bad = 0;
        String line;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#")) { System.out.println(line); continue; }
            if (line.equals("---")) { FollowUp.clear(); System.out.println(); continue; }
            if (line.startsWith("wait ")) { FollowUp.skewMs += Long.parseLong(line.substring(5).trim()) * 1000; System.out.println("   (" + line + " s)"); continue; }
            String said = line, want = null;
            int k = line.indexOf("=>");
            if (k >= 0) { said = line.substring(0, k).trim(); want = line.substring(k + 2).trim(); }
            Brain.Meaning m = b.understand(null, said);
            String outcome = outcome(m);
            String got = outcome + " " + m.intent + " side=" + m.side + (m.sideSaid ? "" : "?") + (m.level > 0 ? " level=" + m.level : "")
                    + (m.step != 0 ? " step=" + m.step : "") + (m.on != null ? " on=" + m.on : "")
                    + (Float.isNaN(m.number) ? "" : " n=" + (m.number == Math.round(m.number) ? String.valueOf(Math.round(m.number)) : String.valueOf(m.number)))
                    + (m.colour != null ? " colour=" + m.colour.replace(' ', '_') : "") + (m.mode != null ? " mode=" + m.mode : "")
                    + (m.windows != 0 ? " windows=" + m.windows + " cmd=" + m.windowCmd : "") + (m.ask != null ? " ask=" + m.ask : "");
            String mark = "  ";
            if (want != null) {
                n++;
                boolean ok = true;
                for (String w : want.split("\\s+")) if (!(" " + got + " ").contains(" " + w + " ")) ok = false;
                if (!ok) { bad++; mark = "✗ "; } else mark = "✓ ";
            }
            System.out.println(mark + String.format(Locale.US, "%-42s %.2f  %s", "\"" + said + "\"", m.confidence, got));
            if (want != null && mark.equals("✗ ")) System.out.println("      wanted: " + want);
        }
        System.out.println();
        System.out.println((n - bad) + " of " + n + " checks passed");
        System.exit(bad == 0 ? 0 : 1);
    }

    /** As Act.run decides: asks back, does it, or didn't catch / can't help; remembers as Act does. */
    private static String outcome(Brain.Meaning m) {
        String i = m.intent;
        boolean writes = i.startsWith("climate.") || i.startsWith("seat.") || i.equals("wheel.heat") || i.equals("ambient.color")
                || i.startsWith("nav.") || i.startsWith("ev.") || i.startsWith("window.");
        boolean search = i.equals("nav.place") && m.place != null && Brain.routeLike(m.text, m.lang);
        if (m.ask != null && m.confidence >= Brain.SURE) { FollowUp.remember(m); return "ask"; }
        if (writes && !search && m.confidence < Brain.SURE_TO_ACT && !"other".equals(i)) return "missed";
        if (!search && (m.confidence < Brain.SURE || "other".equals(i))) return m.confidence < Brain.SURE && !"other".equals(i) ? "missed" : "cant";
        FollowUp.remember(m);
        if (i.equals("ambient.color") && m.colour == null) return "ask";
        return "do";
    }
}
