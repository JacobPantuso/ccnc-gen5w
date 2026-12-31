package dev.ccnc.home;

/**
 * Tells a station change from a station's own changing text. Many stations send their slogan or the song as the
 * "name", a new line every few seconds: the frequency (or SiriusXM channel) says whether it is another station.
 * HD channels share a frequency, so their number counts too, but 0 only means no HD signal right now.
 */
final class StationSeen {
    private String station;
    private int hd;

    /** True when this isn't the station of the last call. station: frequency or channel, null for any other source. */
    boolean changed(String st, int hdNo) {
        boolean same = st != null && st.equals(station) && (hdNo <= 0 || hd <= 0 || hdNo == hd);
        if (!same) hd = 0;
        if (hdNo > 0) hd = hdNo;
        station = st;
        return !same;
    }
}
