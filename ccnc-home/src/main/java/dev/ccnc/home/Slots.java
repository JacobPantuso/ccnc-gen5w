package dev.ccnc.home;

/**
 * Where the cards on the app pages go: each takes one or more columns, in order, and never crosses a page's edge (a wide
 * card that doesn't fit in what's left of a page starts the next one, and the columns before it stay empty). A cell is a
 * column counted over all pages: page * per + column. Plain Java (test/SlotsTest).
 */
final class Slots {
    /** The two-column cards (WideCards). Named here so the app list needs no drawing code. */
    static final String MAP = "map", MEDIA = "media";

    final int per;
    private final int[] cell, span;

    Slots(int[] span, int per) {
        this.per = Math.max(1, per);
        this.span = new int[span.length];
        cell = new int[span.length];
        int at = 0;
        for (int i = 0; i < span.length; i++) {
            int s = this.span[i] = Math.max(1, Math.min(this.per, span[i]));
            if (at % this.per + s > this.per) at = (at / this.per + 1) * this.per;
            cell[i] = at;
            at += s;
        }
    }

    int cell(int i) { return cell[i]; }
    int page(int i) { return cell[i] / per; }
    int column(int i) { return cell[i] % per; }

    /** Pages the first {@code n} cards need, at least one. */
    int pages(int n) { return n <= 0 ? 1 : page(Math.min(n, cell.length) - 1) + 1; }

    /** The card on {@code c}, or -1 when it's empty. */
    int at(int c) {
        for (int i = 0; i < cell.length; i++) if (c >= cell[i] && c < cell[i] + span[i]) return i;
        return -1;
    }

    /** The first card after cell {@code c}, or the number of cards. */
    int next(int c) {
        for (int i = 0; i < cell.length; i++) if (cell[i] > c) return i;
        return cell.length;
    }

    /** Middle of card {@code i} in columns, over all pages. */
    float middle(int i) { return cell[i] + span[i] / 2f; }

    /** The spans with card {@code from} moved to place {@code to}. */
    static int[] moved(int[] span, int from, int to) {
        int[] out = new int[span.length];
        for (int i = 0, j = 0; i < span.length; i++) {
            if (i == to) { out[i] = span[from]; continue; }
            if (j == from) j++;
            out[i] = span[j++];
        }
        return out;
    }
}
