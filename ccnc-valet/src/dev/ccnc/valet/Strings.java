package dev.ccnc.valet;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * In-place edits of strings in a resources.arsc's global string pool (UTF-8 pools only). A new string must be no
 * longer than the old one, in bytes: it's written over the old one's slot (its char and byte lengths, its bytes, a
 * NUL) and the rest of the slot is zero-filled. No offset, count or chunk size changes, so the file keeps its size and
 * every other string stays where it was. A string is edited only when its whole encoded form (lengths, bytes, NUL) is
 * found exactly once, at the start of a pool string with no style spans.
 */
final class Strings {
    private Strings() {}

    static final class Result {
        byte[] out;
        int edited, already;
        final List<String> notes = new ArrayList<String>();
    }

    static Result edit(byte[] arsc, List<String[]> pairs) throws IOException {
        Result r = new Result();
        Pool p = Pool.read(arsc);
        byte[] out = arsc.clone();
        List<Integer> changed = new ArrayList<Integer>();
        for (String[] pair : pairs) {
            byte[] oldEnc = encode(pair[0]), newEnc = encode(pair[1]);
            int at = p.find(arsc, oldEnc);
            if (at == -1) {
                if (p.find(arsc, newEnc) >= 0) { r.already++; r.notes.add("already: " + pair[1]); }
                else r.notes.add("not found: " + pair[0]);
                continue;
            }
            if (at == -2) { r.notes.add("found more than once: " + pair[0]); continue; }
            int index = p.indexAt(at);
            if (index < 0) { r.notes.add("not at a string start: " + pair[0]); continue; }
            if (p.styled(arsc, index)) { r.notes.add("has style spans: " + pair[0]); continue; }
            if (newEnc.length > oldEnc.length) { r.notes.add("longer than the old string: " + pair[1]); continue; }
            System.arraycopy(newEnc, 0, out, at, newEnc.length);
            Arrays.fill(out, at + newEnc.length, at + oldEnc.length, (byte) 0);
            changed.add(index);
            r.edited++;
        }
        // every other string must read the same as before, the edited ones as the new text
        Pool q = Pool.read(out);
        if (q.count != p.count) throw new IOException("string count changed");
        for (int i = 0; i < p.count; i++) {
            String a = p.get(arsc, i), b = q.get(out, i);
            if (!changed.contains(i) && !a.equals(b)) throw new IOException("string " + i + " changed");
        }
        for (String[] pair : pairs) {
            int at = q.find(out, encode(pair[1]));
            if (r.edited > 0 && at == -2) throw new IOException("new string found twice: " + pair[1]);
        }
        r.out = out;
        return r;
    }

    /** A pool string's encoded form: UTF-16 length, UTF-8 length (1 or 2 bytes each), the bytes, a NUL. */
    static byte[] encode(String s) throws UnsupportedEncodingException {
        byte[] u = s.getBytes("UTF-8");
        byte[] a = len(s.length()), b = len(u.length);
        byte[] o = new byte[a.length + b.length + u.length + 1];
        System.arraycopy(a, 0, o, 0, a.length);
        System.arraycopy(b, 0, o, a.length, b.length);
        System.arraycopy(u, 0, o, a.length + b.length, u.length);
        return o;
    }

    private static byte[] len(int n) {
        if (n > 0x7FFF) throw new IllegalArgumentException("string too long");
        return n > 0x7F ? new byte[]{(byte) (0x80 | (n >> 8)), (byte) n} : new byte[]{(byte) n};
    }

    /** The global string pool: the chunk right after the ResTable header. */
    static final class Pool {
        int base, count, styles, strings, end;
        int[] offsets, styleOffsets;
        int stylesAt;

        static Pool read(byte[] b) throws IOException {
            if (b.length < 12 + 28 || le16(b, 0) != 0x0002) throw new IOException("not a resource table");
            Pool p = new Pool();
            p.base = le16(b, 2);
            if (le16(b, p.base) != 0x0001) throw new IOException("no global string pool");
            int header = le16(b, p.base + 2), size = le32(b, p.base + 4);
            p.count = le32(b, p.base + 8);
            p.styles = le32(b, p.base + 12);
            int flags = le32(b, p.base + 16);
            p.strings = p.base + le32(b, p.base + 20);
            p.stylesAt = p.styles > 0 ? p.base + le32(b, p.base + 24) : 0;
            p.end = p.styles > 0 ? p.stylesAt : p.base + size;
            if ((flags & 0x100) == 0) throw new IOException("string pool isn't UTF-8");
            if (p.base + size > b.length || p.strings > p.end || p.count < 0 || p.styles < 0
                    || p.base + header + 4L * (p.count + p.styles) > p.strings) throw new IOException("bad string pool");
            p.offsets = new int[p.count];
            for (int i = 0; i < p.count; i++) p.offsets[i] = p.strings + le32(b, p.base + header + 4 * i);
            p.styleOffsets = new int[p.styles];
            for (int i = 0; i < p.styles; i++) p.styleOffsets[i] = p.stylesAt + le32(b, p.base + header + 4 * (p.count + i));
            return p;
        }

        /** Where {@code enc} starts in the pool's string data: -1 not found, -2 more than once. */
        int find(byte[] b, byte[] enc) {
            int at = -1;
            outer:
            for (int i = strings; i + enc.length <= end; i++) {
                for (int k = 0; k < enc.length; k++) if (b[i + k] != enc[k]) continue outer;
                if (at >= 0) return -2;
                at = i;
            }
            return at;
        }

        /** The index of the string that starts at {@code at}, or -1. */
        int indexAt(int at) {
            for (int i = 0; i < count; i++) if (offsets[i] == at) return i;
            return -1;
        }

        /** The string has style spans (its style entry doesn't start with the END marker). */
        boolean styled(byte[] b, int index) {
            return index < styles && le32(b, styleOffsets[index]) != 0xFFFFFFFF;
        }

        String get(byte[] b, int i) throws IOException {
            int o = offsets[i];
            o += (b[o] & 0x80) != 0 ? 2 : 1;                       // UTF-16 length
            int bytes = (b[o] & 0x80) != 0 ? (((b[o] & 0x7F) << 8) | (b[o + 1] & 0xFF)) : b[o];
            o += (b[o] & 0x80) != 0 ? 2 : 1;
            if (o + bytes > end) throw new IOException("string " + i + " runs past the pool");
            return new String(b, o, bytes, "UTF-8");
        }
    }

    static int le16(byte[] b, int i) { return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8); }

    static int le32(byte[] b, int i) {
        return (b[i] & 0xFF) | ((b[i + 1] & 0xFF) << 8) | ((b[i + 2] & 0xFF) << 16) | ((b[i + 3] & 0xFF) << 24);
    }
}
