package dev.ccnc.navi;

import java.util.Locale;

/**
 * Puts the Korean keys' jamo together into syllables (dubeolsik), and matches Korean searches. Plain Java, tested off the
 * car (test/hangul-test.sh). Only the last character of the text is ever being composed; once {@link #composing} is off
 * it is finished.
 */
final class Hangul {
    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    /** Index 0: no final consonant. */
    private static final String JONG = "\0ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";
    /** First, second, and the two combined. */
    private static final String[] PAIRS = {"ㅗㅏㅘ", "ㅗㅐㅙ", "ㅗㅣㅚ", "ㅜㅓㅝ", "ㅜㅔㅞ", "ㅜㅣㅟ", "ㅡㅣㅢ",
            "ㄱㅅㄳ", "ㄴㅈㄵ", "ㄴㅎㄶ", "ㄹㄱㄺ", "ㄹㅁㄻ", "ㄹㅂㄼ", "ㄹㅅㄽ", "ㄹㅌㄾ", "ㄹㅍㄿ", "ㄹㅎㅀ", "ㅂㅅㅄ"};

    private boolean composing;

    /** Finishes the syllable: the next jamo starts a new one. */
    void reset() { composing = false; }

    static boolean jamo(char c) { return c >= 'ㄱ' && c <= 'ㅣ'; }

    private static boolean vowel(char c) { return c >= 'ㅏ' && c <= 'ㅣ'; }

    private static boolean syllable(char c) { return c >= '가' && c <= '힣'; }

    private static char make(int cho, int jung, int jong) { return (char) ('가' + (cho * 21 + jung) * 28 + jong); }

    /** The two combined, 0 when they don't combine. */
    private static char join(char a, char b) {
        for (String p : PAIRS) if (p.charAt(0) == a && p.charAt(1) == b) return p.charAt(2);
        return 0;
    }

    /** The two jamo a compound one is made of, null for a single one. */
    private static String split(char c) {
        for (String p : PAIRS) if (p.charAt(2) == c) return p.substring(0, 2);
        return null;
    }

    /** text after one jamo is typed at its end. */
    String add(String text, char j) {
        boolean was = composing;
        composing = true;
        if (!was || text.isEmpty()) return text + j;
        String head = text.substring(0, text.length() - 1);
        char last = text.charAt(text.length() - 1);
        if (jamo(last)) {
            if (!vowel(j)) return text + j;
            if (!vowel(last)) return head + make(CHO.indexOf(last), JUNG.indexOf(j), 0);
            char v = join(last, j);
            return v != 0 ? head + v : text + j;
        }
        if (!syllable(last)) return text + j;
        int n = last - '가', cho = n / 588, jung = n / 28 % 21, jong = n % 28;
        if (vowel(j)) {
            if (jong == 0) {
                char v = join(JUNG.charAt(jung), j);
                return v != 0 ? head + make(cho, JUNG.indexOf(v), 0) : text + j;
            }
            // the final consonant moves on to start the next syllable (of a compound one, only its second half)
            String two = split(JONG.charAt(jong));
            char move = two != null ? two.charAt(1) : JONG.charAt(jong);
            int keep = two != null ? JONG.indexOf(two.charAt(0)) : 0;
            return head + make(cho, jung, keep) + make(CHO.indexOf(move), JUNG.indexOf(j), 0);
        }
        char f = jong == 0 ? j : join(JONG.charAt(jong), j);
        int to = f == 0 ? -1 : JONG.indexOf(f);
        return to > 0 ? head + make(cho, jung, to) : text + j;   // ㄸ ㅃ ㅉ can't end a syllable
    }

    /** One Delete: the last jamo while composing, else the whole character. */
    String delete(String text) {
        if (text.isEmpty()) { composing = false; return text; }
        String head = text.substring(0, text.length() - 1);
        char last = text.charAt(text.length() - 1);
        if (composing && syllable(last)) {
            int n = last - '가', cho = n / 588, jung = n / 28 % 21, jong = n % 28;
            if (jong > 0) {
                String two = split(JONG.charAt(jong));
                return head + make(cho, jung, two != null ? JONG.indexOf(two.charAt(0)) : 0);
            }
            String two = split(JUNG.charAt(jung));
            return head + (two != null ? make(cho, JUNG.indexOf(two.charAt(0)), 0) : CHO.charAt(cho));
        }
        if (composing && jamo(last)) {
            String two = split(last);
            if (two != null) return head + two.charAt(0);
        }
        composing = false;
        return head;
    }

    /**
     * Whether text has query in it, ignoring case and spaces. An unfinished syllable matches ("강나" finds 강남), and so do
     * first consonants alone ("ㄱㄴ" finds 강남).
     */
    static boolean matches(String text, String query) {
        String t = plain(text), q = plain(query);
        if (q.isEmpty()) return false;
        if (t.contains(q) || spell(t).contains(spell(q))) return true;
        for (int i = 0; i < q.length(); i++) if (CHO.indexOf(q.charAt(i)) < 0) return false;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < t.length(); i++) { char c = t.charAt(i); b.append(syllable(c) ? CHO.charAt((c - '가') / 588) : c); }
        return b.indexOf(q) >= 0;
    }

    private static String plain(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replace(" ", ""); }

    /** s spelled out in single jamo. */
    private static String spell(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!syllable(c)) { part(b, c); continue; }
            int n = c - '가';
            b.append(CHO.charAt(n / 588));
            part(b, JUNG.charAt(n / 28 % 21));
            if (n % 28 > 0) part(b, JONG.charAt(n % 28));
        }
        return b.toString();
    }

    private static void part(StringBuilder b, char c) {
        String two = split(c);
        if (two != null) b.append(two); else b.append(c);
    }
}
