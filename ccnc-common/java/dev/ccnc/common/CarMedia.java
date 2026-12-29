package dev.ccnc.common;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;
import android.view.KeyEvent;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The car's own routes for opening a media source and for its transport keys, for apps that are not system apps.
 * Everything is by reflection on the unit's mode manager ({@code com.hkmc.mode.ModeManager}, boot classpath) and
 * the Bluetooth app's AVRCP service; off the car every call just reports failure.
 *
 * <ul>
 * <li><b>Open a source</b>: {@code ModeManager.launchMode(mode, true)}, the call the stock home and the stock
 *     media list make. The mode service (system) then starts the source's own service with its SHORTCUT action,
 *     so it works for screens that are not exported (Bluetooth Audio's BtMusicMainActivity / MusicService).</li>
 * <li><b>Next / previous</b>: {@code ModeManager.handleKeyForService(action, keyCode, flags, deviceId, repeat,
 *     viewHandled)} with the panel's SEEK keys. The mode service hands the key to the key listener of the
 *     <i>current</i> source only (ModeKeyDispatcher.sendKeyEventToListener -> getCurrentRealMode), which is how
 *     every stock player takes its keys: none of them listens for Android media buttons.</li>
 * <li><b>Bluetooth play / pause</b>: the key pipeline has no play/pause key, so this goes to the AVRCP service
 *     the stock player itself uses ({@code IBluetoothAvrcpController.sendBTAudioCommand(MOBIS_PLAY_PAUSE, 0)} in
 *     com.android.bluetooth; exported, no permission on that call). The service ignores it while another
 *     source is playing.</li>
 * </ul>
 * {@code ModeManager.generateKeyEvent} is not used: it injects through InputManager under the caller's uid, and
 * only events from INJECT_EVENTS holders reach the car's key pipeline.
 */
public final class CarMedia {
    private CarMedia() {}

    private static final String TAG = "ccncCarMedia";

    /** ModeConstants.ModeType.BLUETOOTH. */
    public static final int MODE_BLUETOOTH = 0x36;
    /** ModeConstants.ModeType on this unit: FM1, FM2, AM, SiriusXM. */
    public static final int MODE_FM = 0x2, MODE_FM2 = 0x3, MODE_AM = 0x4, MODE_SXM = 0xd;

    /** The Korean cars' music streaming app (HKMC_MusicStreaming): Melon, Genie and VIBE. */
    public static boolean isStreamingMode(int m) { return m == 131 || m == 132 || m == 134; }

    public static boolean isRadioMode(int m) { return m == MODE_FM || m == MODE_FM2 || m == MODE_AM; }
    public static final String BT_AUDIO_PKG = "com.daudio.av.app.btaudio.ui";

    /** Results of {@link #launchMode}. */
    public static final int LAUNCHED = 0, NOT_AVAILABLE = 1, FAILED = 2;

    /** HKMC key codes of the panel's SEEK keys: up = next track / seek up, down = previous track / seek down. */
    private static final int KEY_SEEK_UP = 0xe1, KEY_SEEK_DOWN = 0xe2;
    /** ModeConstants.HKMCInputDevice.FRONTPANEL. */
    private static final int DEVICE_FRONT_PANEL = 1;

    /** BluetoothAvrcpController.MOBIS_PLAY_PAUSE. */
    private static final int MOBIS_PLAY_PAUSE = 3;
    private static final String BLUETOOTH_PKG = "com.android.bluetooth";
    private static final String AVRCP_IFACE = "com.broadcom.bt.avrcp.IBluetoothAvrcpController";
    private static final String BROADCOM_JAR = "/system/framework/com.broadcom.bt.jar";

    /** One thread for every call into the car, so the calls stay in order and off the UI thread. */
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private static Object modeManager;
    private static Class<?> modeManagerClass;

    private static synchronized Object modeManager(Context ctx) throws Exception {
        if (modeManager == null) {
            Class<?> c = Class.forName("com.hkmc.mode.ModeManager");
            Context app = ctx.getApplicationContext();
            modeManager = c.getConstructor(Context.class).newInstance(app != null ? app : ctx);
            modeManagerClass = c;
        }
        return modeManager;
    }

    /** The modes this car offers now (ModeManager.getAvailableMediaModes), or an empty array. */
    public static int[] availableModes(Context ctx) {
        try {
            Object mm = modeManager(ctx);
            Object r = modeManagerClass.getMethod("getAvailableMediaModes").invoke(mm);
            return r instanceof int[] ? (int[]) r : new int[0];
        } catch (Throwable t) { return new int[0]; }
    }

    /**
     * SiriusXM is fitted: the car lists it as a source (ModeType.SXM), or its SiriusXM tuner service is running
     * (com.hkmc.Service.SXM65H_SERVICE). A 2023 Sportage PHEV played SiriusXM fine but didn't list it among the
     * sources when ccNC Radio asked (issue #4), so the list alone hid SiriusXM there.
     */
    public static boolean hasSiriusXm(Context ctx) {
        int[] modes = availableModes(ctx);
        boolean listed = false;
        for (int m : modes) if (m == MODE_SXM) listed = true;
        boolean service = false;
        String name = null;
        try {
            Object v = Class.forName("com.hkmc.Service").getField("SXM65H_SERVICE").get(null);
            if (v instanceof String) name = (String) v;
        } catch (Throwable ignored) { }
        try {
            java.lang.reflect.Method get = Class.forName("android.os.ServiceManager").getMethod("getService", String.class);
            for (String n : name != null ? new String[]{name} : new String[]{"com.hkmc.micom.sxm65h", "com.hkmc.media.sxm65h"})
                if (get.invoke(null, n) != null) { service = true; name = n; break; }
        } catch (Throwable ignored) { }
        Log.i(TAG, "SiriusXM: listed=" + listed + " service=" + service + " (" + name + ") modes=" + java.util.Arrays.toString(modes));
        return listed || service;
    }

    public static boolean hasMode(Context ctx, int mode) { for (int m : availableModes(ctx)) if (m == mode) return true; return false; }

    /** The radio band the car last played (ModeManager.getLastRadioMode), or {@link #MODE_FM}. */
    public static int lastRadioMode(Context ctx) {
        try {
            Object mm = modeManager(ctx);
            Object r = modeManagerClass.getMethod("getLastRadioMode").invoke(mm);
            int m = r instanceof Integer ? (Integer) r : MODE_FM;
            return isRadioMode(m) ? m : MODE_FM;
        } catch (Throwable t) { return MODE_FM; }
    }

    /** The source that has the audio now (ModeConstants.ModeType), or -1 when the mode service can't be read. */
    public static int currentMode(Context ctx) {
        try {
            Object mm = modeManager(ctx);
            return (Integer) modeManagerClass.getMethod("getCurrentMode").invoke(mm);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static volatile int cachedMode = -1;
    private static volatile long cachedAt;   // sourceChanged() comes from other threads

    /**
     * Whether a now-playing feed ({@code com.hkmc.*.widgetupdate}) is from the source that has the audio. A source
     * that isn't playing still sends the odd update (CarPlay's cover or position while the radio plays), which would
     * otherwise take over the now-playing chip. Radio, SiriusXM and Bluetooth feeds count only while that source
     * plays; while one of those plays, the other feeds don't count. Anything else (CarPlay, Android Auto, USB) is
     * accepted unless radio or Bluetooth plays. True when the mode service can't be read. Cached for a second.
     * Blocks (it asks the car): off the UI thread, see {@link #readFeed}.
     */
    public static boolean isCurrentSource(Context ctx, String action) {
        if (action == null) return true;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - cachedAt > 1000) { cachedMode = currentMode(ctx); cachedAt = now; }
        if (matches(cachedMode, action)) return true;
        if (now - cachedAt > 150) { cachedMode = currentMode(ctx); cachedAt = now; }   // just switched? ask again
        return matches(cachedMode, action);
    }

    private static boolean matches(int m, String action) {
        if (m < 0) return true;
        boolean radioFeed = action.equals("com.hkmc.radio.widgetupdate"), sxmFeed = action.contains("sxmradio"),
                btFeed = action.contains("btaudio"), streamFeed = isStreamingFeed(action);
        if (isRadioMode(m)) return radioFeed;
        if (m == MODE_SXM) return sxmFeed;
        if (m == MODE_BLUETOOTH) return btFeed;
        if (isStreamingMode(m)) return streamFeed;
        return !radioFeed && !sxmFeed && !btFeed && !streamFeed && !action.contains("radio.dab");
    }

    /** Melon's or Genie's now-playing feed. Its playstate: 1 playing, 0 not, 2 "filename" is a message (no network...), -1 unchanged. */
    public static boolean isStreamingFeed(String action) { return action.contains("melon_music") || action.contains("genie_music"); }

    /** Forget the cached source (call when the source changes). */
    public static void sourceChanged() { cachedAt = 0; }

    /** What {@link #readFeed} and {@link #checkSource} found, on the UI thread and in the order they were called. */
    public interface FeedListener {
        /** An update from the source that has the audio; {@code cover} is its artwork (null: none, or unreadable). */
        void onFeed(Intent feed, android.graphics.Bitmap cover);
        /** The source of {@code action} no longer has the audio. */
        void onSourceGone(String action);
    }

    /**
     * The now-playing updates' own thread, made at the first one. One for all of them, so a tick can't overtake the
     * title or cover sent before it; not IO, where a slow answer would hold up the transport keys. With a Looper, as
     * the UI thread had: the mode manager may be created here.
     */
    private static final class Feeds {
        static final android.os.Handler WORK, UI = new android.os.Handler(android.os.Looper.getMainLooper());
        static {
            android.os.HandlerThread t = new android.os.HandlerThread("ccncFeed");
            t.start();
            WORK = new android.os.Handler(t.getLooper());
        }
    }

    /**
     * Reads a now-playing update off the UI thread: whether its source has the audio ({@link #isCurrentSource}, other
     * updates are dropped) and its cover, at 1/{@code sample} size. {@code to} is held weakly, so a car that doesn't
     * answer never keeps a closed screen: the caller holds it itself.
     */
    public static void readFeed(Context ctx, final Intent i, final int sample, FeedListener to) {
        final Context c = app(ctx);
        final java.lang.ref.WeakReference<FeedListener> ref = new java.lang.ref.WeakReference<FeedListener>(to);
        Feeds.WORK.post(new Runnable() { @Override public void run() {
            if (ref.get() == null) return;
            final android.graphics.Bitmap b;
            try {
                if (!isCurrentSource(c, i.getAction())) return;
                b = cover(i, sample);
            } catch (Throwable t) { Log.w(TAG, "feed", t); return; }
            Feeds.UI.post(new Runnable() { @Override public void run() {
                FeedListener l = ref.get();
                if (l != null) l.onFeed(i, b);
            } });
        } });
    }

    /** Asks, after the updates already being read, whether {@code action}'s source still has the audio. */
    public static void checkSource(Context ctx, final String action, FeedListener to) {
        final Context c = app(ctx);
        final java.lang.ref.WeakReference<FeedListener> ref = new java.lang.ref.WeakReference<FeedListener>(to);
        Feeds.WORK.post(new Runnable() { @Override public void run() {
            if (ref.get() == null || isCurrentSource(c, action)) return;
            Feeds.UI.post(new Runnable() { @Override public void run() {
                FeedListener l = ref.get();
                if (l != null) l.onSourceGone(action);
            } });
        } });
    }

    private static Context app(Context c) { return c.getApplicationContext() != null ? c.getApplicationContext() : c; }

    /** The update's cover; not for radio or valid_media=false, whose artwork nobody shows. */
    private static android.graphics.Bitmap cover(Intent i, int sample) {
        if (i.getAction().contains("radio") || !i.getBooleanExtra("valid_media", true)) return null;
        byte[] b = i.getByteArrayExtra("artwork_raw_image");
        if (b == null || b.length == 0) return null;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = sample;
            return android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
        } catch (Throwable t) { return null; }
    }

    /** The update brings a cover of its own (readable or not). */
    public static boolean hasCover(Intent i) {
        byte[] b = i.getByteArrayExtra("artwork_raw_image");
        return b != null && b.length > 0;
    }

    /**
     * Radio and SiriusXM feeds have no track title: {title, subtitle} for the station, or null when this update
     * carries none. FM/AM: the station name (broad_name) over "FM 103.5", or "FM 103.5" alone; SiriusXM: the
     * channel name over "Channel N".
     */
    public static String[] radioText(Intent i) {
        String act = i.getAction() == null ? "" : i.getAction();
        android.os.Bundle x = i.getExtras();
        if (x == null) return null;
        if (act.contains("sxm")) {
            String name = clean(i.getStringExtra("channel_name"));
            Object no = x.get("channel_no");
            if (name == null) return null;
            return new String[]{name, no != null ? "Channel " + no : ""};
        }
        String name = clean(i.getStringExtra("broad_name"));
        String mode = clean(i.getStringExtra("radio_mode"));
        Object f = x.get("frq_total");
        String freq = null;
        if (f instanceof Float || f instanceof Double) freq = String.format(java.util.Locale.US, "%.1f", ((Number) f).doubleValue());
        else if (f instanceof Number) freq = String.valueOf(((Number) f).intValue());
        else if (f != null) freq = clean(f.toString());
        String band = freq == null ? null : ((mode != null ? mode : "FM") + " " + freq);
        if (name != null) return new String[]{name, band != null ? band : ""};
        return band == null ? null : new String[]{band, ""};
    }

    /**
     * The playing station's logo from ccNC Radio (content://dev.ccnc.radio.logo/<kind>_<units>.png), or null: only
     * stations whose logo ccNC Radio has received (HD Radio) have one. Blocks: call off the UI thread.
     */
    public static android.graphics.Bitmap stationLogo(Context ctx, Intent feed, int sample) {
        String k = logoKey(feed);
        if (k == null) return null;
        java.io.InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(android.net.Uri.parse("content://dev.ccnc.radio.logo/" + k + ".png"));
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = Math.max(1, sample);
            return android.graphics.BitmapFactory.decodeStream(in, null, o);
        } catch (Throwable t) {
            return null;
        } finally { if (in != null) try { in.close(); } catch (Throwable ignored) { } }
    }

    /** How long to wait before asking for a missing logo again: 15 s for the first four tries, then 5 minutes. */
    public static long logoRetryMs(int tries) { return tries < 4 ? 15000 : 300000; }

    /** "<kind>_<units>" for a radio / SiriusXM feed (kinds as ccNC Radio: 1 AM, 2 FM, 3 SiriusXM), or null. */
    public static String logoKey(Intent feed) {
        android.os.Bundle x = feed.getExtras();
        String act = feed.getAction();
        if (x == null || act == null) return null;
        if (act.contains("sxm")) {
            Object no = x.get("channel_no");
            return no instanceof Number ? "3_" + ((Number) no).intValue() : null;
        }
        Object f = x.get("frq_total");
        if (!(f instanceof Number)) return null;
        double v = ((Number) f).doubleValue();
        boolean am = "AM".equalsIgnoreCase(clean(feed.getStringExtra("radio_mode")));
        return am ? "1_" + Math.round(v) : "2_" + Math.round(v * 100);
    }

    private static String clean(String s) { return s == null || s.trim().isEmpty() ? null : s.trim(); }

    /**
     * Switches to a source and shows its stock screen. {@link #NOT_AVAILABLE}: the car says the source can't be
     * used now (for Bluetooth: no phone connected for audio). {@link #FAILED}: no mode service, or it refused.
     */
    public static int launchMode(Context ctx, int mode) { return launchMode(ctx, mode, true); }

    /**
     * Makes {@code mode} the car's audio source without bringing up its stock screen: the mode service's
     * launchMode(mode, foreground = false). The source's own service takes over the sound, as when the steering
     * wheel's MODE key picks it; ccNC's screen stays in front. Off the UI thread.
     */
    public static int selectMode(Context ctx, int mode) { return launchMode(ctx, mode, false); }

    private static int launchMode(Context ctx, int mode, boolean foreground) {
        try {
            Object mm = modeManager(ctx);
            modeManagerClass.getMethod("launchMode", int.class, boolean.class)
                    .invoke(mm, Integer.valueOf(mode), Boolean.valueOf(foreground));
            Log.i(TAG, "launchMode(0x" + Integer.toHexString(mode) + ") sent");
            return LAUNCHED;
        } catch (InvocationTargetException e) {
            // The mode service throws IllegalArgumentException("Not available mode ...") for a source that isn't ready.
            Throwable cause = e.getCause();
            Log.w(TAG, "launchMode(0x" + Integer.toHexString(mode) + ") refused: " + cause);
            return cause instanceof IllegalArgumentException ? NOT_AVAILABLE : FAILED;
        } catch (Throwable t) {
            Log.w(TAG, "launchMode(0x" + Integer.toHexString(mode) + ") failed", t);
            return FAILED;
        }
    }

    /**
     * Next / previous on whatever source is playing: one press and release of the panel's SEEK key, given to that
     * source's key listener. False when the mode service isn't there (the caller may fall back to a media button).
     */
    public static boolean seek(Context ctx, final boolean next) {
        final Object mm;
        final Method m;
        try {
            mm = modeManager(ctx);
            m = modeManagerClass.getMethod("handleKeyForService",
                    int.class, int.class, int.class, int.class, int.class, boolean.class);
        } catch (Throwable t) {
            Log.w(TAG, "seek: no mode manager", t);
            return false;
        }
        IO.execute(new Runnable() {
            @Override public void run() {
                int key = next ? KEY_SEEK_UP : KEY_SEEK_DOWN;
                try {
                    // (action, keyCode, flags, deviceId, repeatCount, isViewHandled)
                    m.invoke(mm, KeyEvent.ACTION_DOWN, key, 0, DEVICE_FRONT_PANEL, 0, Boolean.FALSE);
                    m.invoke(mm, KeyEvent.ACTION_UP, key, 0, DEVICE_FRONT_PANEL, 0, Boolean.FALSE);
                    Log.i(TAG, "seek " + (next ? "up" : "down") + " sent");
                } catch (Throwable t) {
                    Log.w(TAG, "seek failed", t);
                }
            }
        });
        return true;
    }

    // ---- Bluetooth play / pause (AVRCP) ----

    private static IBinder avrcp;
    private static boolean avrcpBinding;
    private static boolean avrcpPending;
    private static Context avrcpCtx;

    private static final ServiceConnection AVRCP = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            boolean send;
            synchronized (CarMedia.class) {
                avrcp = service;
                avrcpBinding = false;
                send = avrcpPending;
                avrcpPending = false;
            }
            Log.i(TAG, "AVRCP service connected: " + name);
            if (send) sendPlayPause(service);
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            synchronized (CarMedia.class) { avrcp = null; avrcpBinding = false; }
        }
    };

    // ---- CarPlay play / pause ----
    // The CarPlay app (com.daudio.app.dipo) serves com.hkmc.remote.media.IRemoteCarPlayService for the action
    // android.intent.action.REMOTE_CARPLAY_SERVICE. Its sendCommand(cmd, arg) (transaction 1) runs the same
    // DipoService command the stock split screen's pause button sends (ISplitConnectivityListener.onDoCommand):
    // 3 = play when paused, pause when playing; 1 next, 2 previous. Its play() / pause() only log.
    private static final String CARPLAY_PKG = "com.daudio.app.dipo", CARPLAY_IFACE = "com.hkmc.remote.media.IRemoteCarPlayService";
    private static final int CARPLAY_PLAY_PAUSE = 3;
    private static IBinder carplay;
    private static boolean carplayBinding, carplayPending;

    private static final ServiceConnection CARPLAY = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            boolean send;
            synchronized (CarMedia.class) { carplay = service; carplayBinding = false; send = carplayPending; carplayPending = false; }
            Log.i(TAG, "CarPlay remote service connected");
            if (send) sendCarPlay(service, CARPLAY_PLAY_PAUSE);
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            synchronized (CarMedia.class) { carplay = null; carplayBinding = false; }
        }
    };

    /** Play / pause CarPlay's audio. False when the CarPlay app's remote service can't be bound. */
    public static boolean carPlayPlayPause(Context ctx) {
        IBinder b;
        synchronized (CarMedia.class) {
            b = carplay;
            if (b == null) {
                if (!carplayBinding) {
                    try {
                        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                        boolean ok = app.bindService(new Intent("android.intent.action.REMOTE_CARPLAY_SERVICE").setPackage(CARPLAY_PKG),
                                CARPLAY, Context.BIND_AUTO_CREATE);
                        Log.i(TAG, "CarPlay remote bind = " + ok);
                        if (!ok) return false;
                        carplayBinding = true;
                    } catch (Throwable t) {
                        Log.w(TAG, "CarPlay remote bind failed", t);
                        return false;
                    }
                }
                carplayPending = true;   // sent once connected
                return true;
            }
        }
        sendCarPlay(b, CARPLAY_PLAY_PAUSE);
        return true;
    }

    private static void sendCarPlay(final IBinder b, final int cmd) {
        IO.execute(new Runnable() { @Override public void run() {
            android.os.Parcel d = android.os.Parcel.obtain(), r = android.os.Parcel.obtain();
            try {
                d.writeInterfaceToken(CARPLAY_IFACE);
                d.writeInt(cmd);
                d.writeInt(0);
                b.transact(1, d, r, 0);
                r.readException();
                Log.i(TAG, "CarPlay command " + cmd + " sent");
            } catch (Throwable t) {
                Log.w(TAG, "CarPlay command " + cmd + " failed", t);
                synchronized (CarMedia.class) { if (carplay == b) carplay = null; }
            } finally { d.recycle(); r.recycle(); }
        } });
    }

    /** Connects to the Bluetooth app's AVRCP service ahead of the first press. Safe to call again. */
    public static synchronized boolean btConnect(Context ctx) {
        if (avrcp != null || avrcpBinding) return true;
        try {
            Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
            Intent i = new Intent(AVRCP_IFACE).setPackage(BLUETOOTH_PKG);
            boolean ok = app.bindService(i, AVRCP, Context.BIND_AUTO_CREATE);
            Log.i(TAG, "AVRCP bind = " + ok);
            if (!ok) return false;
            avrcpCtx = app;
            avrcpBinding = true;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "AVRCP bind failed", t);
            return false;
        }
    }

    /** Drops the AVRCP connection made by {@link #btConnect}. */
    public static synchronized void btDisconnect() {
        if (avrcpCtx != null) {
            try { avrcpCtx.unbindService(AVRCP); } catch (Throwable ignored) { }
        }
        avrcpCtx = null; avrcp = null; avrcpBinding = false; avrcpPending = false;
    }

    /**
     * Play / pause on the phone playing over Bluetooth. False when the AVRCP service can't be reached at all.
     * Call only while Bluetooth Audio is the source ({@link #currentMode} == {@link #MODE_BLUETOOTH}).
     */
    public static boolean btPlayPause(Context ctx) {
        IBinder b;
        synchronized (CarMedia.class) {
            b = avrcp;
            if (b == null) {
                if (!btConnect(ctx)) return false;
                avrcpPending = true;                    // sent from onServiceConnected
                return true;
            }
        }
        sendPlayPause(b);
        return true;
    }

    private static void sendPlayPause(final IBinder binder) {
        IO.execute(new Runnable() {
            @Override public void run() {
                try {
                    ClassLoader cl = broadcomLoader();
                    Object svc = Class.forName(AVRCP_IFACE + "$Stub", true, cl)
                            .getMethod("asInterface", IBinder.class).invoke(null, binder);
                    Object r = Class.forName(AVRCP_IFACE, true, cl)
                            .getMethod("sendBTAudioCommand", int.class, int.class)
                            .invoke(svc, MOBIS_PLAY_PAUSE, 0);
                    Log.i(TAG, "AVRCP play/pause sent, result " + r);
                } catch (Throwable t) {
                    Log.w(TAG, "AVRCP play/pause failed", t);
                }
            }
        });
    }

    private static ClassLoader broadcomLoader;

    /**
     * The loader that has the unit's Bluetooth library: the app's own when its manifest names
     * {@code <uses-library android:name="com.broadcom.bt" android:required="false"/>}, else the jar itself.
     */
    private static synchronized ClassLoader broadcomLoader() {
        if (broadcomLoader == null) {
            ClassLoader own = CarMedia.class.getClassLoader();
            try {
                Class.forName(AVRCP_IFACE, false, own);
                broadcomLoader = own;
            } catch (Throwable notInApp) {
                broadcomLoader = new dalvik.system.PathClassLoader(BROADCOM_JAR, own);
            }
        }
        return broadcomLoader;
    }
}
