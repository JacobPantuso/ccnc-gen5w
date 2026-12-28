package dev.ccnc.home;

/** Packs a single row per page. Each item occupies consecutive columns and never straddles pages. */
final class CardLayout {
    final int columns;
    final int[] pages, starts, spans;
    final int pageCount;

    CardLayout(int columns, int[] requested) {
        this.columns = Math.max(1, columns);
        pages = new int[requested.length];
        starts = new int[requested.length];
        spans = new int[requested.length];
        int page = 0, col = 0;
        for (int i = 0; i < requested.length; i++) {
            int span = Math.max(1, Math.min(this.columns, requested[i]));
            if (col + span > this.columns) { page++; col = 0; }
            pages[i] = page;
            starts[i] = col;
            spans[i] = span;
            col += span;
        }
        pageCount = page + 1;
    }

    int left(int i, int pageWidth, int side, int step) {
        return pages[i] * pageWidth + side + starts[i] * step;
    }

    int width(int i, int cardWidth, int step) {
        return cardWidth + (spans[i] - 1) * step;
    }

    /** First item after the given page, or count at the end. */
    int end(int page, int count) {
        for (int i = 0; i < count; i++) if (pages[i] > page) return i;
        return count;
    }

    /** Item covering a column, or the insertion index at the end of that page. */
    int at(int page, int column, int count) {
        int end = end(page, count);
        for (int i = 0; i < end; i++) {
            if (pages[i] == page && starts[i] <= column && column < starts[i] + spans[i]) return i;
        }
        return end;
    }
}
