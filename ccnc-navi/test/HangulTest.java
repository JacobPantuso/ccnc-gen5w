package dev.ccnc.navi;

/** Off-car test of Hangul (hangul-test.sh). In the typed keys '<' is Delete and '|' finishes the syllable. */
public final class HangulTest {
    static int bad;

    static void type(String keys, String want) {
        Hangul h = new Hangul();
        String t = "";
        for (char c : keys.toCharArray()) {
            if (c == '<') t = h.delete(t);
            else if (c == '|') h.reset();
            else if (Hangul.jamo(c)) t = h.add(t, c);
            else { h.reset(); t += c; }
        }
        check(keys, t, want);
    }

    static void check(Object what, Object got, Object want) {
        if (!got.equals(want)) { bad++; System.out.println("FAIL " + what + ": " + got + " != " + want); }
    }

    static void match(String text, String q, boolean want) { check(text + " ~ " + q, Hangul.matches(text, q), want); }

    public static void main(String[] a) {
        type("ㄱㅏㅇㄴㅏㅁㅇㅕㄱ", "강남역");
        type("ㅅㅓㅇㅜㄹㅌㅡㄱㅂㅕㄹㅅㅣ", "서울특별시");
        type("ㅎㅗㅏㅅㅓㅇ", "화성"); type("ㅇㅡㅣㅇㅗㅏㅇ", "의왕");
        type("ㄷㅏㄹㄱ", "닭"); type("ㄷㅏㄹㄱㅣ", "달기"); type("ㅇㅏㄴㅈㅏ", "안자"); type("ㅇㅓㅂㅅㅇㅓ", "없어");
        type("ㅇㅣㅆㅓ", "이써"); type("ㅇㅣㅆㅇㅓ", "있어"); type("ㅃㅏㄹㄹㅏ", "빨라"); type("ㅇㅏㅃㅏ", "아빠"); type("ㄱㅏㄲㅏ", "가까");
        type("ㅋㅋㅋ", "ㅋㅋㅋ"); type("ㅏㅣ", "ㅏㅣ"); type("ㅗㅏ", "ㅘ"); type("ㄱㅅㅏ", "ㄱ사");
        type("ㄱㅏ|ㄴ", "가ㄴ"); type("ㄱㅏ ㄴㅏ", "가 나"); type("GSㅈㅜㅇㅠㅅㅗ2", "GS주유소2");
        type("ㄷㅏㄹㄱ<", "달"); type("ㄷㅏㄹㄱ<<<", "ㄷ"); type("ㄷㅏㄹㄱ<<<<", ""); type("ㅎㅗㅏ<", "호"); type("ㅗㅏ<", "ㅗ");
        type("ㄱㅏㄴㅏ<<<", ""); type("ㄱㅏㅇ|<", ""); type("ㄱㅏㅇ ㄴㅏ<<<<", ""); type("<", ""); type("ㄱ<ㅏ", "ㅏ");
        // all 11,172 syllables can be typed, and Delete alone takes each back to nothing
        String[] v = {"ㅏ","ㅐ","ㅑ","ㅒ","ㅓ","ㅔ","ㅕ","ㅖ","ㅗ","ㅗㅏ","ㅗㅐ","ㅗㅣ","ㅛ","ㅜ","ㅜㅓ","ㅜㅔ","ㅜㅣ","ㅠ","ㅡ","ㅡㅣ","ㅣ"};
        String[] f = {"","ㄱ","ㄲ","ㄱㅅ","ㄴ","ㄴㅈ","ㄴㅎ","ㄷ","ㄹ","ㄹㄱ","ㄹㅁ","ㄹㅂ","ㄹㅅ","ㄹㅌ","ㄹㅍ","ㄹㅎ","ㅁ","ㅂ","ㅂㅅ","ㅅ","ㅆ","ㅇ","ㅈ","ㅊ","ㅋ","ㅌ","ㅍ","ㅎ"};
        String cho = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
        for (int i = 0; i < 11172; i++) {
            String keys = cho.charAt(i / 588) + v[i / 28 % 21] + f[i % 28];
            type(keys, String.valueOf((char) ('가' + i)));
            type(keys + keys.replaceAll(".", "<"), "");
        }
        match("강남역", "강남", true); match("강남역", "강나", true); match("강남역", "강ㄴ", true); match("강남역", "ㄱㄴㅇ", true);
        match("서울 시청", "서울시", true); match("닭갈비", "달", true); match("GS칼텍스", "gs칼", true); match("강남역", "역삼", false);
        match("강남역", "ㄴㄱ", false); match("", "강", false); match("강남역", " ", false); match("집", "지", true); match("Home", "ㅎ", false);
        if (bad > 0) { System.out.println(bad + " failed"); System.exit(1); }
        System.out.println("HangulTest: OK");
    }
}
