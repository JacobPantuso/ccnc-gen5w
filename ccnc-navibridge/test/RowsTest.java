import dev.ccnc.common.NaviRows;
import java.io.*;
import java.util.*;

public final class RowsTest {
    static int ok, bad;
    static void is(String w, Object got, Object want) { if (String.valueOf(got).equals(String.valueOf(want))) ok++; else { bad++; System.out.println("FAIL " + w + ": " + got); } }
    static List<Map<String, String>> read(byte[] b) throws IOException { return NaviRows.read(new DataInputStream(new ByteArrayInputStream(b))); }
    static boolean refuses(byte[] b) { try { read(b); return false; } catch (IOException e) { return true; } }
    public static void main(String[] a) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        char[] big = new char[5000]; Arrays.fill(big, 'é');
        NaviRows.write(new DataOutputStream(o), new String[]{"Info_Name", "Info_Tel"},
                Arrays.asList(new String[]{"Café", null}, new String[]{"", "1"}, new String[]{new String(big), "2"}, new String[]{"short"}));
        List<Map<String, String>> r = read(o.toByteArray());
        is("rows", r.size(), 4);
        is("text", r.get(0).get("Info_Name"), "Café");
        is("null", r.get(0).containsKey("Info_Tel"), false);
        is("empty", r.get(1).get("Info_Name"), "");
        is("cut", r.get(2).get("Info_Name").length(), NaviRows.MAX_TEXT);
        is("short row", r.get(3).containsKey("Info_Tel"), false);
        is("refused", refuses(new byte[]{NaviRows.REFUSED}), true);
        is("cut off", refuses(Arrays.copyOf(o.toByteArray(), 40)), true);
        is("too many columns", refuses(new byte[]{0, 0, 0, 9, 9}), true);
        is("no writes to others", NaviRows.TABLES.contains("NaviVersion"), false);
        System.out.println("bridge rows: " + ok + " passed, " + bad + " failed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
