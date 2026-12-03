import dev.ccnc.common.FontFiles;
import java.io.File;
import java.util.*;

public final class FontFilesTest {
    static int ok, bad;
    static void is(String w, Object g, Object x) { if (String.valueOf(g).equals(String.valueOf(x))) ok++; else { bad++; System.out.println("FAIL " + w + ": " + g); } }
    static String g(String... n) {
        List<File> l = new ArrayList<File>(); for (String s : n) l.add(new File("/u/" + s));
        StringBuilder b = new StringBuilder();
        for (FontFiles.Family f : FontFiles.group(l)) { b.append(f.name); for (File x : f.files) b.append('|').append(x == null ? "" : x.getName()); b.append(';'); }
        return b.toString();
    }
    public static void main(String[] a) {
        is("weights", g("My-Bold.otf", "My-Regular.otf", "My-SemiBold.otf", "My-Light.otf", "My-BoldItalic.otf"), "My|My-Regular.otf|My-SemiBold.otf|My-Bold.otf;");
        is("no weight", g("Plain.TTF"), "Plain|Plain.TTF||;");
        is("medium stands in", g("X-Medium.ttf", "X-Bold.ttf"), "X|X-Medium.ttf||X-Bold.ttf;");
        is("bold only", g("Y-Bold.ttf"), "");
        is("other files", g("._My-Regular.ttf", "a.ttc", "b.txt", ".ttf"), "");
        is("two fonts", g("B Regular.ttf", "A_Regular.ttf"), "A|A_Regular.ttf||;B|B Regular.ttf||;");
        is("just a weight", g("Bold.ttf"), "Bold|Bold.ttf||;");
        is("truetype", FontFiles.font(new byte[]{0, 1, 0, 0}), true);
        is("collection", FontFiles.font("ttcf".getBytes()), false);
        is("empty", FontFiles.font(new byte[0]), false);
        System.out.println("font files: " + ok + " passed, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
