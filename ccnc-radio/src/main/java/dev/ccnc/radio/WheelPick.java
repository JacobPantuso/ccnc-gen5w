package dev.ccnc.radio;

/** Which favourite the steering wheel's up / down button goes to. No Android here: test/wheel-pick-test.sh. */
final class WheelPick {
    private WheelPick() {}

    /**
     * The favourite after ({@code next}) or before the station playing, in the list's order, round the ends. A station
     * that is no favourite: the first, or the last. 0: nothing to go to (no favourites).
     */
    static int pick(int[] favourites, int playing, boolean next) {
        int n = favourites.length;
        if (n == 0) return 0;
        for (int i = 0; i < n; i++) if (favourites[i] == playing) return favourites[(i + (next ? 1 : n - 1)) % n];
        return favourites[next ? 0 : n - 1];
    }
}
