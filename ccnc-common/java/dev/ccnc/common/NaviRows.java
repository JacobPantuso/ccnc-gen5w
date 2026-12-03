package dev.ccnc.common;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What ccNC Navigation and the navigation bridge (ccnc-navibridge, a root-side read-only service) say to each other:
 * one table name per connection, answered with its rows. Plain Java, tested off the car (ccnc-navibridge/test).
 */
public final class NaviRows {
    private NaviRows() {}

    /** Abstract local socket. The client checks that root is on the other side, the bridge that a ccNC app is. */
    public static final String SOCKET = "ccnc.navibridge";
    /** The only tables the bridge reads. */
    public static final List<String> TABLES = Arrays.asList("State_Table", "Search_Table", "NonSearch_Table",
            "RegistPnt_Special_Table", "RegistPnt_G1_Table", "RegistPnt_G2_Table", "RegistPnt_G3_Table",
            "MemoryPoint_Table", "CurrentLoc_Table");
    public static final int MAX_ROWS = 300, MAX_COLS = 40, MAX_TEXT = 1000;
    public static final int OK = 0, REFUSED = 1, FAILED = 2, NOT_RUNNING = 3;

    public static void write(DataOutputStream out, String[] cols, List<String[]> rows) throws IOException {
        out.writeByte(OK);
        out.writeInt(cols.length);
        for (String c : cols) out.writeUTF(c);
        out.writeInt(rows.size());
        for (String[] r : rows) for (int i = 0; i < cols.length; i++) {
            String v = i < r.length ? r[i] : null;
            out.writeBoolean(v != null);
            if (v != null) out.writeUTF(v.length() > MAX_TEXT ? v.substring(0, MAX_TEXT) : v);
        }
        out.flush();
    }

    /** Each row as column name -> text (no entry for null). Throws when the bridge refused or failed. */
    public static List<Map<String, String>> read(DataInputStream in) throws IOException {
        int s = in.readByte();
        if (s != OK) throw new IOException("bridge answered " + s);
        int n = in.readInt();
        if (n < 0 || n > MAX_COLS) throw new IOException("columns: " + n);
        String[] cols = new String[n];
        for (int i = 0; i < n; i++) cols[i] = in.readUTF();
        int count = in.readInt();
        if (count < 0 || count > MAX_ROWS) throw new IOException("rows: " + count);
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        for (int r = 0; r < count; r++) {
            Map<String, String> m = new HashMap<String, String>();
            for (int i = 0; i < n; i++) if (in.readBoolean()) m.put(cols[i], in.readUTF());
            out.add(m);
        }
        return out;
    }
}
