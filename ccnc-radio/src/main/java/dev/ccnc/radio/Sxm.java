package dev.ccnc.radio;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** SiriusXM model and the backend that feeds it (the car's com.hkmc.media.sxm65h.Manager, or the demo). */
final class Sxm {
    private Sxm() {}

    /** The free "SiriusXM Preview" channel every radio can play without a subscription. */
    static final int PREVIEW = 1;

    // com.hkmc.media.sxm65h.Constants
    static final int SIGNAL_ACQUIRED = 0, SIGNAL_ACQUIRING = 1, SIGNAL_ANTENNA_ERROR = 2, SIGNAL_UNKNOWN = 3;
    static final int ANTENNA_DETECTED = 1, ANTENNA_NOT_DETECTED = 2, ANTENNA_SHORTED = 3;
    static final int MODULE_READY = 2, MODULE_ERROR = 4;
    static final int TUNE_TUNED = 0, TUNE_IN_PROGRESS = 1;

    static final class Channel {
        int number;
        String name = "";
        int category;
        String categoryName = "";
        String artist = "", title = "";
        boolean subscribed = true, skipped;
        String artFile;
    }

    static final class Category {
        int id;
        String name = "";
    }

    static final class State {
        boolean live;           // the SiriusXM service answered
        String error;           // the service can't be used at all
        final List<Channel> channels = new ArrayList<Channel>();       // by channel number
        final List<Category> categories = new ArrayList<Category>();   // as the module lists them
        int current;            // channel number playing, 0 = not known yet
        String name = "", categoryName = "", artist = "", title = "";
        boolean currentSubscribed = true;
        /** Radio subscription: -1 unknown, 0 not subscribed (only Preview plays), 1 subscribed. */
        int subscription = -1;
        String phone = "";
        int signal = -1, antenna = -1, module = -1, tuneState = -1;
        /** Channel art (logo) per channel number, as far as it has arrived. */
        final Map<Integer, Bitmap> art = new HashMap<Integer, Bitmap>();
        /** Album art of the song on channel {@link #albumChannel}, null when the song has none (then the logo shows). */
        Bitmap album;
        int albumChannel;
    }

    interface Listener { void onSxm(State s); }

    interface Backend {
        void start(Listener l);
        void stop();
        void tune(int channel);
        boolean isDemo();
    }

    static Channel find(State s, int number) {
        for (Channel c : s.channels) if (c.number == number) return c;
        return null;
    }

    /** The next / previous channel in the lineup from the current one (skipped channels left out), wrapping. */
    static int step(State s, boolean up) {
        List<Channel> l = new ArrayList<Channel>();
        for (Channel c : s.channels) if (!c.skipped) l.add(c);
        if (l.isEmpty()) return 0;
        int i = 0;
        while (i < l.size() && l.get(i).number < s.current) i++;
        if (up) {
            if (i < l.size() && l.get(i).number == s.current) i++;
            return l.get(i % l.size()).number;
        }
        i--;
        return l.get(i < 0 ? l.size() - 1 : i).number;
    }

    /** The channels of a category (id < 0: all), in lineup order. */
    static List<Channel> inCategory(State s, int id) {
        List<Channel> out = new ArrayList<Channel>();
        for (Channel c : s.channels) if (id < 0 || c.category == id) out.add(c);
        return out;
    }

    /** Sentence-case status line for what's wrong, or null when SiriusXM is playing normally. */
    static String problem(State s) {
        if (s.error != null) return s.error;
        if (!s.live) return "Connecting to SiriusXM…";
        if (s.antenna == ANTENNA_NOT_DETECTED || s.antenna == ANTENNA_SHORTED || s.signal == SIGNAL_ANTENNA_ERROR)
            return "Check the SiriusXM antenna.";
        if (s.module == MODULE_ERROR) return "SiriusXM isn't responding. Try again later.";
        if (s.signal == SIGNAL_ACQUIRING) return "Acquiring signal…";
        if (s.current != 0 && s.current != PREVIEW && !s.currentSubscribed)
            return s.phone.isEmpty() ? "This channel isn't part of your subscription."
                    : dev.ccnc.common.Lang.f("This channel isn't part of your subscription. Call {} to subscribe.", s.phone);
        return null;
    }
}
