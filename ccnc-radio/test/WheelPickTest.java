package dev.ccnc.radio;

public final class WheelPickTest {
    private static int fails;
    private static void is(String what, int got, int want) { if (got != want) { fails++; System.out.println("FAIL " + what + ": " + got + ", not " + want); } }

    public static void main(String[] a) {
        int[] f = {9770, 10350, 8850}, one = {9770}, none = {};
        is("next", WheelPick.pick(f, 9770, true), 10350);
        is("previous", WheelPick.pick(f, 10350, false), 9770);
        is("next past the end", WheelPick.pick(f, 8850, true), 9770);
        is("previous past the start", WheelPick.pick(f, 9770, false), 8850);
        is("next from another station", WheelPick.pick(f, 9000, true), 9770);
        is("previous from another station", WheelPick.pick(f, 9000, false), 8850);
        is("the only one, playing", WheelPick.pick(one, 9770, true), 9770);
        is("the only one, playing, previous", WheelPick.pick(one, 9770, false), 9770);
        is("no favourites", WheelPick.pick(none, 9770, true), 0);
        System.out.println(fails == 0 ? "wheel pick: all passed" : fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
