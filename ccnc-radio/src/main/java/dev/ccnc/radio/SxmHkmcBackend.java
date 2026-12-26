package dev.ccnc.radio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.hkmc.media.sxm65h.Category;
import com.hkmc.media.sxm65h.Channel;
import com.hkmc.media.sxm65h.ChannelArt;
import com.hkmc.media.sxm65h.ContentDescription;
import com.hkmc.media.sxm65h.Listener;
import com.hkmc.media.sxm65h.Manager;
import com.hkmc.media.sxm65h.State;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SiriusXM through the framework's {@code com.hkmc.media.sxm65h.Manager} (automotive.jar; compile-time stubs here),
 * used the way the stock radio (HKMC_RadioNA SXMRadioAppService) and the voice handler use it: {@code new
 * Manager(context)} (= the control service too), {@code addListener} (which replays the current state, channel and
 * category name, song and antenna state at once), {@code requestAllAvailableCategories / Channels / ChannelsImg} for
 * the lineup, {@code tuneDirect(channel, true)} to tune (the stock app's directChannel passes true), and
 * {@code requestContentDescription / requestChannelArt} for the channel playing. The source itself (MODE_SXM) is
 * switched by MainActivity through the mode manager, like FM/AM.
 *
 * Callbacks come on the main thread (the Manager's handler runs on the context's main looper); the binder calls go
 * on a worker so a slow module never stalls the screen.
 */
final class SxmHkmcBackend implements Sxm.Backend {
    private static final String TAG = "ccncSxm";
    private static final int INVALID = 0x7fff; // Constants.CHANNEL_INVALID_ID / CATEGORY_INVALID_ID

    private final Context ctx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Sxm.State s = new Sxm.State();
    private final Set<Integer> artAsked = new HashSet<Integer>();
    /** Channels whose logo is being read (main thread): the lineup comes several times at the start. */
    private final Set<Integer> artLoading = new HashSet<Integer>();
    private Manager mgr;
    private Sxm.Listener out;

    SxmHkmcBackend(Context ctx) { this.ctx = ctx; }

    private final Listener listener = new Listener() {
        @Override public void onStateChanged(State st) {
            if (st == null) return;
            s.live = true;
            s.tuneState = st.mTuneState;
            if (st.mCurrentChannelID > 0 && st.mCurrentChannelID != INVALID && st.mCurrentChannelID != s.current) setCurrent(st.mCurrentChannelID);
            s.currentSubscribed = st.mIsCurrentChannelSubscribed != 0;
            if (st.mCurrentCategoryID != INVALID) { String n = categoryName(st.mCurrentCategoryID); if (!n.isEmpty()) s.categoryName = n; }
            Log.i(TAG, "state ch=" + st.mCurrentChannelID + " cat=" + st.mCurrentCategoryID + " tune=" + st.mTuneState + " sub=" + st.mIsCurrentChannelSubscribed);
            emit();
        }

        @Override public void onChannelNameReceived(int ch, int sid, String shortName, String longName) {
            if (ch != s.current) return;
            s.name = pick(longName, shortName, s.name);
            emit();
        }

        @Override public void onCategoryNameReceived(int id, String shortName, String longName) {
            s.categoryName = pick(longName, shortName, s.categoryName);
            emit();
        }

        @Override public void onContentDescriptionReceived(ContentDescription cd) {
            if (cd == null) return;
            Sxm.Channel c = Sxm.find(s, cd.mChannelID);
            if (c != null) { c.artist = trim(cd.mArtist); c.title = trim(cd.mTitle); }
            if (cd.mChannelID == s.current) song(trim(cd.mArtist), trim(cd.mTitle));
            emit();
        }

        @Override public void onCurrentChannelUpdated(Channel c) {
            if (c == null || c.mChannelID <= 0 || c.mChannelID == INVALID) return;
            s.live = true;
            if (c.mChannelID != s.current) setCurrent(c.mChannelID);
            s.name = pick(c.mChannelLongName, c.mChannelShortName, s.name);
            s.categoryName = pick(c.mCategoryLongName, c.mCategoryShortName, s.categoryName);
            song(trim(c.mArtist), trim(c.mTitle));
            s.currentSubscribed = c.mIsSubscribed != 0;
            merge(c);
            emit();
        }

        @Override public void onAllAvailableChannelsReceived(Channel[] all, int result) {
            Log.i(TAG, "channels: " + (all == null ? "none" : all.length) + " result=" + result);
            if (all == null) return;
            s.live = true;
            s.channels.clear();
            for (Channel c : all) merge(c);
            sort();
            Sxm.Channel cur = Sxm.find(s, s.current);
            if (cur != null && s.name.isEmpty()) s.name = cur.name;
            emit();
        }

        @Override public void onAllAvailableChannelsImgReceived(Channel[] all, int result) {
            // The lineup again, with each channel's art file (mImageName).
            if (all == null) return;
            for (Channel c : all) merge(c);
            sort();
            emit();
        }

        @Override public void onUpdatedChannelsReceived(Channel[] list) {
            if (list == null) return;
            for (Channel c : list) merge(c);
            sort();
            emit();
        }

        @Override public void onRemovedChannelsReceived(Channel[] list) {
            if (list == null) return;
            for (Channel c : list) { Sxm.Channel have = Sxm.find(s, c.mChannelID); if (have != null) s.channels.remove(have); }
            emit();
        }

        @Override public void onAllAvailableCategoriesReceived(Category[] all, int result) {
            Log.i(TAG, "categories: " + (all == null ? "none" : all.length) + " result=" + result);
            if (all == null) return;
            s.categories.clear();
            for (Category c : all) {
                if (c == null || c.mCategoryID == INVALID) continue;
                Sxm.Category k = new Sxm.Category();
                k.id = c.mCategoryID;
                k.name = pick(c.mCategoryLongName, c.mCategoryShortName, "Category " + c.mCategoryID);
                s.categories.add(k);
            }
            emit();
        }

        @Override public void onChannelArtsReceived(int ch, ChannelArt[] arts) {
            if (arts == null) return;
            String file = null;
            for (ChannelArt a : arts) if (a != null && a.mFilename != null && a.mImageType == 0) { file = a.mFilename; break; } // logo
            if (file == null) for (ChannelArt a : arts) if (a != null && a.mFilename != null) { file = a.mFilename; break; }
            if (file != null) loadArt(ch, file);
        }

        /** The song's album art, as the stock radio shows it; no file name = the song has none. */
        @Override public void onAlbumArtsReceived(final int ch, ChannelArt[] arts) {
            if (ch != s.current) return;   // setCurrent asks for the new channel's
            String file = "";
            if (arts != null) for (ChannelArt a : arts) if (a != null && !trim(a.mFilename).isEmpty()) { file = trim(a.mFilename); break; }
            final String f = file;
            io.execute(new Runnable() { @Override public void run() { loadAlbum(ch, f); } });
        }

        @Override public void onSignalQualityChanged(int state, int composite, int satellite, int terrestrial) {
            s.signal = state;
            emit();
        }

        @Override public void onAntennaStateChanged(int antenna, int state) {
            s.antenna = state;
            Log.i(TAG, "antenna " + antenna + " state " + state);
            emit();
        }

        @Override public void onModuleStateChanged(int state, int errorCode) {
            s.module = state;
            Log.i(TAG, "module state " + state + " error " + errorCode);
            emit();
        }

        @Override public void onSubscriptionChanged(int status, int reasonCode, long utc, String reason, String phone, int state,
                String shortMsg, String shortPhone, String longMsg, String longPhone, int opMode) {
            s.subscription = status;   // Constants.MODULE_SUBSTATUS_*: 0 not subscribed, 1 subscribed
            s.phone = pick(phone, shortPhone, s.phone);
            Log.i(TAG, "subscription " + status + " reason " + reasonCode + " state " + state);
            emit();
        }

        @Override public void onServiceDied() {
            Log.w(TAG, "SiriusXM service died");
            s.live = false;
            emit();
            ui.postDelayed(new Runnable() { @Override public void run() { if (out != null) { Sxm.Listener l = out; stop(); start(l); } } }, 3000);
        }
    };

    @Override public void start(Sxm.Listener l) {
        out = l;
        emit();
        io.execute(new Runnable() { @Override public void run() {
            try {
                Manager m = new Manager(ctx);
                final int last = m.getLastTunedChannelID();
                synchronized (SxmHkmcBackend.this) { mgr = m; }
                // addListener replays the state on the calling thread: hand it over to the main thread first.
                ui.post(new Runnable() { @Override public void run() {
                    if (out == null) return;
                    if (s.current == 0 && last > 0 && last != INVALID) setCurrent(last);
                    try { mgr.addListener(listener); } catch (Throwable t) { fail(t); return; }
                    io.execute(new Runnable() { @Override public void run() {
                        Manager m2 = mgr();
                        if (m2 == null) return;
                        try {
                            m2.requestAllAvailableCategories();
                            m2.requestAllAvailableChannels();
                            m2.requestAllAvailableChannelsImg();
                            int ch = s.current;
                            if (ch > 0) { m2.requestContentDescription(ch); m2.requestChannelArt(ch); }
                        } catch (Throwable t) { Log.w(TAG, "lineup request failed", t); }
                    } });
                    emit();
                } });
                Log.i(TAG, "connected, last channel " + last);
            } catch (final Throwable t) {
                ui.post(new Runnable() { @Override public void run() { fail(t); } });
            }
        } });
    }

    private void fail(Throwable t) {
        Log.w(TAG, "SiriusXM unavailable", t);
        s.error = "SiriusXM isn't available on this car right now.";
        emit();
    }

    private synchronized Manager mgr() { return mgr; }

    @Override public void stop() {
        out = null;
        final Manager m;
        synchronized (this) { m = mgr; mgr = null; }
        if (m != null) io.execute(new Runnable() { @Override public void run() {
            try { m.removeListener(listener); } catch (Throwable ignored) { }
        } });
    }

    @Override public void tune(final int ch) {
        if (ch <= 0) return;
        setCurrent(ch);
        emit();
        io.execute(new Runnable() { @Override public void run() {
            Manager m = mgr();
            if (m == null) return;
            try {
                int r = m.tuneDirect(ch, true);
                Log.i(TAG, "tuneDirect " + ch + " -> " + r);
                m.requestContentDescription(ch);
                m.requestChannelArt(ch);
            } catch (Throwable t) { Log.w(TAG, "tune failed", t); }
        } });
    }

    @Override public boolean isDemo() { return false; }

    /** A new channel playing: name / song from the lineup until the module sends its own. */
    private void setCurrent(final int ch) {
        s.current = ch;
        Sxm.Channel c = Sxm.find(s, ch);
        s.name = c != null ? c.name : "";
        s.categoryName = c != null ? c.categoryName : "";
        s.artist = c != null ? c.artist : "";
        s.title = c != null ? c.title : "";
        s.currentSubscribed = c == null || c.subscribed || ch == Sxm.PREVIEW;
        s.album = null;
        requestAlbum(ch);
        if (!s.art.containsKey(ch) && artAsked.add(ch)) {
            final Manager m = mgr();
            if (m != null) io.execute(new Runnable() { @Override public void run() {
                try { m.requestChannelArt(ch); } catch (Throwable ignored) { }
            } });
        }
    }

    /** Artist and title of the channel playing; a new song asks for its album art. */
    private void song(String artist, String title) {
        boolean changed = !artist.equals(s.artist) || !title.equals(s.title);
        s.artist = artist;
        s.title = title;
        if (changed) requestAlbum(s.current);
    }

    private void requestAlbum(final int ch) {
        if (ch <= 0) return;
        io.execute(new Runnable() { @Override public void run() {
            Manager m = mgr();
            if (m == null) return;
            try { loadAlbum(ch, trim(m.requestAlbumArt(ch))); }
            catch (Throwable t) { Log.i(TAG, "no album art: " + t); }
        } });
    }

    /** On the worker. Always decoded again: the service may reuse a file name for the next song. */
    private void loadAlbum(final int ch, String file) {
        Bitmap d = null;
        if (!file.isEmpty()) {
            try { d = BitmapFactory.decodeFile(file); } catch (Throwable ignored) { }
            if (d == null) Log.i(TAG, "album art not readable: " + file);
        }
        final Bitmap b = d;
        ui.post(new Runnable() { @Override public void run() {
            if (ch != s.current) return;
            s.album = b;
            s.albumChannel = ch;
            emit();
        } });
    }

    private void merge(Channel c) {
        if (c == null || c.mChannelID <= 0 || c.mChannelID == INVALID) return;
        Sxm.Channel k = Sxm.find(s, c.mChannelID);
        if (k == null) { k = new Sxm.Channel(); k.number = c.mChannelID; s.channels.add(k); }
        k.name = pick(c.mChannelLongName, c.mChannelShortName, k.name);
        k.category = c.mCategoryID;
        k.categoryName = pick(c.mCategoryLongName, c.mCategoryShortName, k.categoryName);
        if (c.mArtist != null) k.artist = trim(c.mArtist);
        if (c.mTitle != null) k.title = trim(c.mTitle);
        k.subscribed = c.mIsSubscribed != 0;
        k.skipped = c.mIsSkipped != 0;
        if (c.mImageName != null && c.mImageName.startsWith("/") && !s.art.containsKey(k.number) && !artLoading.contains(k.number)) loadArt(k.number, c.mImageName);
    }

    private void sort() {
        Collections.sort(s.channels, new Comparator<Sxm.Channel>() {
            @Override public int compare(Sxm.Channel a, Sxm.Channel b) { return a.number - b.number; }
        });
    }

    private String categoryName(int id) {
        for (Sxm.Category c : s.categories) if (c.id == id) return c.name;
        for (Sxm.Channel c : s.channels) if (c.category == id && !c.categoryName.isEmpty()) return c.categoryName;
        return "";
    }

    /** Channel art is a file of the SiriusXM service (/data/data/com.hkmc.media.sxm65h/sms_hb/channelart/...). */
    private void loadArt(final int ch, final String file) {
        artLoading.add(ch);
        io.execute(new Runnable() { @Override public void run() {
            Bitmap d = null;
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file, o);
                o.inJustDecodeBounds = false;
                o.inSampleSize = 1;
                while (Math.max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= ART_PX) o.inSampleSize *= 2;
                d = BitmapFactory.decodeFile(file, o);
            } catch (Throwable ignored) { }
            final Bitmap b = d;
            if (b == null) Log.i(TAG, "channel art not readable: " + file);
            ui.post(new Runnable() { @Override public void run() {
                artLoading.remove(ch);
                if (b != null) { s.art.put(ch, b); emitSoon(); }
            } });
        } });
    }

    /** The largest a channel's logo is drawn (SxmView's now-playing picture, 240 px): there can be some 300 of them. */
    private static final int ART_PX = 240;

    private boolean emitPosted;

    /** One update for the logos that arrive close together (the whole lineup's at the start), not one each. */
    private void emitSoon() {
        if (emitPosted) return;
        emitPosted = true;
        ui.postDelayed(new Runnable() { @Override public void run() { emitPosted = false; if (out != null) out.onSxm(s); } }, 150);
    }

    private static String trim(String v) { return v == null ? "" : v.trim(); }

    private static String pick(String a, String b, String fallback) {
        if (a != null && !a.trim().isEmpty()) return a.trim();
        if (b != null && !b.trim().isEmpty()) return b.trim();
        return fallback;
    }

    private void emit() {
        ui.post(new Runnable() { @Override public void run() { if (out != null) out.onSxm(s); } });
    }
}
