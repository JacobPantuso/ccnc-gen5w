package dev.ccnc.radio;

import android.os.Handler;
import android.os.Looper;

/** Off-car SiriusXM: a sample lineup with categories, songs and some channel art, for the emulator. */
final class SxmDemoBackend implements Sxm.Backend {
    private final Sxm.State s = new Sxm.State();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Sxm.Listener out;

    private static final Object[][] LINEUP = {
        // channel, name, category id, artist, title
        {1, "SiriusXM Preview", 0, "", "Hear a sample of SiriusXM"},
        {2, "SiriusXM Hits 1", 1, "Dua Lipa", "Houdini"},
        {3, "Venus", 1, "Tate McRae", "Greedy"},
        {4, "Pitbull's Globalization", 1, "Pitbull", "Hotel Room Service"},
        {5, "50s on 5", 2, "Elvis Presley", "Jailhouse Rock"},
        {6, "60s on 6", 2, "The Beatles", "Help!"},
        {7, "70s on 7", 2, "Fleetwood Mac", "Dreams"},
        {8, "80s on 8", 2, "a-ha", "Take On Me"},
        {9, "90s on 9", 2, "Oasis", "Wonderwall"},
        {20, "Tom Petty Radio", 3, "Tom Petty", "Free Fallin'"},
        {26, "Classic Vinyl", 3, "Led Zeppelin", "Ramble On"},
        {33, "1st Wave", 3, "The Cure", "Just Like Heaven"},
        {36, "Alt Nation", 3, "Arctic Monkeys", "Do I Wanna Know?"},
        {45, "Shade 45", 4, "Eminem", "Lose Yourself"},
        {46, "Hip-Hop Nation", 4, "Kendrick Lamar", "Not Like Us"},
        {51, "BPM", 5, "Calvin Harris", "Feel So Close"},
        {56, "The Highway", 6, "Morgan Wallen", "Last Night"},
        {59, "Y2Kountry", 6, "Shania Twain", "Man! I Feel Like a Woman!"},
        {80, "ESPN Radio", 7, "", "SportsCenter AllNight"},
        {85, "Sports Talk", 7, "", "Live from the rink"},
        {116, "CNN", 8, "", "CNN Newsroom"},
        {167, "Canada Talks", 8, "", "The Morning Show"},
        {168, "Canada Laughs", 9, "", "Comedy from coast to coast"},
    };
    private static final String[] CATS = {"Featured", "Pop", "Decades", "Rock", "Hip-Hop/R&B", "Dance/Electronic", "Country", "Sports", "News & Talk", "Comedy"};

    SxmDemoBackend() {
        s.live = true;
        s.subscription = 1;
        s.signal = Sxm.SIGNAL_ACQUIRED;
        s.antenna = Sxm.ANTENNA_DETECTED;
        s.module = Sxm.MODULE_READY;
        for (int i = 1; i < CATS.length; i++) {
            Sxm.Category c = new Sxm.Category();
            c.id = i; c.name = CATS[i];
            s.categories.add(c);
        }
        for (Object[] r : LINEUP) {
            Sxm.Channel c = new Sxm.Channel();
            c.number = (Integer) r[0];
            c.name = (String) r[1];
            c.category = (Integer) r[2];
            c.categoryName = CATS[c.category];
            c.artist = (String) r[3];
            c.title = (String) r[4];
            c.subscribed = c.number != 85;   // one channel outside the subscription, to see that message
            s.channels.add(c);
        }
        // Channel art for some channels (the rest show the fallback tile).
        s.art.put(2, DemoBackend.logo("HITS", "1", 0xFF7B1FA2, 0xFF2A0A4A));
        s.art.put(8, DemoBackend.logo("80s", "on 8", 0xFFFF6F00, 0xFF8A1C00));
        s.art.put(26, DemoBackend.logo("VINYL", "CLASSIC", 0xFF5D4037, 0xFF1B0F0B));
        s.art.put(36, DemoBackend.logo("ALT", "NATION", 0xFF00897B, 0xFF003D33));
        s.art.put(56, DemoBackend.logo("HWY", "THE HIGHWAY", 0xFF1976D2, 0xFF0A2C5C));
        tuneNow(2);
    }

    private void tuneNow(int ch) {
        Sxm.Channel c = Sxm.find(s, ch);
        if (c == null) return;
        s.current = ch;
        s.name = c.name;
        s.categoryName = c.number == Sxm.PREVIEW ? "" : c.categoryName;
        s.artist = c.artist;
        s.title = c.title;
        s.currentSubscribed = c.subscribed;
    }

    @Override public void start(Sxm.Listener l) { out = l; l.onSxm(s); }
    @Override public void stop() { out = null; }

    @Override public void tune(int ch) {
        tuneNow(ch);
        ui.post(new Runnable() { @Override public void run() { if (out != null) out.onSxm(s); } });
    }

    @Override public boolean isDemo() { return true; }
}
