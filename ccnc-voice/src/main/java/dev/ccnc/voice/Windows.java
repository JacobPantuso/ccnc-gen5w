package dev.ccnc.voice;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import java.util.Locale;

/**
 * The power windows, through the car's body control module service (com.hkmc.micom.bcm, IBCMService), as the stock
 * BCMManager calls it: requestWindowAndIMSCmd(driver, passenger, seat memory, rear left, rear right) takes a
 * BCMConstants.WindowCmdType per window (0 nothing, 3 open 25 %, 4 open 50 %, 5 all the way down, 6 all the way up,
 * which keeps the car's own anti-pinch), and get*WdwOpenState reads each window (0 closed, 1 open). Tested on the car
 * 2026-12-15: the driver's window opened and closed. Windows move only with the car on.
 */
final class Windows {
    private static final String SERVICE = "com.hkmc.micom.bcm", DESCRIPTOR = "com.hkmc.bcm.IBCMService";
    private static final int T_IGN = 0x11, T_COMMAND = 0x33;
    private static final int OPEN_QUARTER = 3, OPEN_HALF = 4, DOWN = 5, UP = 6;
    static final int DRIVER = 1, PASSENGER = 2, REAR_LEFT = 4, REAR_RIGHT = 8, ALL = 15;

    private Windows() {}

    static Act.Answer run(Context c, String intent, Brain.Meaning m) {
        try {
            IBinder b = service();
            if (intent.equals("query.windows")) { watch(b); return status(); }
            if (!ignition(b)) return new Act.Answer("The car needs to be on to move the windows.");
            String t = " " + Brain.clean(m.text) + " ";
            int which = which(c, t);
            boolean open = intent.equals("window.open");
            // the rear windows don't take the command from the head unit (tested 2026-12-15: auto, 25 % and a
            // manual step all did nothing, lock off), so only the front ones move
            if ((which & (DRIVER | PASSENGER)) == 0)
                return new Act.Answer("The back windows can only be moved with their switches.").card("vehicle", "Windows", caption(which), "");
            which &= DRIVER | PASSENGER;
            int cmd = !open ? UP : has(t, "half", "halfway") ? OPEN_HALF
                    : has(t, "bit", "little", "crack", "slightly", "some", "quarter", "touch") ? OPEN_QUARTER : DOWN;
            watch(b);
            int before = openMask();
            command(b, which, cmd);
            Log.i(Brain.TAG, "windows: " + which + " command " + cmd + ", open before " + before);
            if (open) {
                // the car doesn't answer the command: see whether the windows opened (a closed one reads open in well
                // under a second once it starts down); a window that stays closed didn't take it (window lock, or no
                // power-window motor control from the head unit for that seat)
                int now = before;
                for (int i = 0; i < 10 && (now & which) != which; i++) { Thread.sleep(250); now = openMask(); }
                Log.i(Brain.TAG, "windows: open after " + now);
                if ((now & which) != which) return new Act.Answer("I couldn't open " + name(which) + ".")
                        .card("vehicle", "Windows", caption(which), "Closed");
            }
            String how = cmd == OPEN_HALF ? " halfway" : cmd == OPEN_QUARTER ? " a little" : "";
            String big = cmd == OPEN_HALF ? "50%" : cmd == OPEN_QUARTER ? "25%" : open ? "Open" : "Closed";
            return new Act.Answer((open ? "Opening " : "Closing ") + name(which) + how + ".")
                    .card("vehicle", "Windows", caption(which), big);
        } catch (Throwable e) {
            Log.w(Brain.TAG, "windows", e);
            return new Act.Answer("I can't reach the windows.");
        }
    }

    /** Which windows the words name: one, a pair, or all of them; the driver's by default. */
    static int which(Context c, String t) {
        boolean rhd = dev.ccnc.common.Drive.rhd(c);
        boolean left = has(t, "left"), right = has(t, "right");
        if (has(t, "back", "rear", "behind")) {
            // "driver('s) side rear", "behind me": the driver's side; "passenger rear", "behind the passenger": the other
            boolean driverSide = has(t, "driver", "drivers", "behind me", "my side") || (left && !rhd) || (right && rhd);
            boolean passengerSide = has(t, "passenger", "passengers") || (right && !rhd) || (left && rhd);
            if (driverSide == passengerSide) return REAR_LEFT | REAR_RIGHT;
            return driverSide != rhd ? REAR_LEFT : REAR_RIGHT;
        }
        if (has(t, "front")) return left || right ? ((left ^ rhd) ? DRIVER : PASSENGER) : DRIVER | PASSENGER;
        if (has(t, "all", "every", "everyone")) return ALL;
        if (has(t, "passenger", "passengers")) return PASSENGER;
        if (has(t, "driver", "drivers", "my window", "my side")) return DRIVER;
        if (left || right) return (left ^ rhd) ? DRIVER : PASSENGER;
        if (has(t, "windows")) return ALL;
        return DRIVER;
    }

    static String name(int which) {
        switch (which) {
            case DRIVER: return "your window";
            case PASSENGER: return "the passenger window";
            case DRIVER | PASSENGER: return "the front windows";
            case REAR_LEFT | REAR_RIGHT: return "the back windows";
            case REAR_LEFT: return "the back left window";
            case REAR_RIGHT: return "the back right window";
            default: return "all the windows";
        }
    }

    /** The card's caption: which windows, as the car's own screens name them. */
    static String caption(int which) {
        switch (which) {
            case DRIVER: return "Driver";
            case PASSENGER: return "Passenger";
            case DRIVER | PASSENGER: return "Front";
            case REAR_LEFT | REAR_RIGHT: return "Rear";
            case REAR_LEFT: return "Rear Left";
            case REAR_RIGHT: return "Rear Right";
            default: return "All Windows";
        }
    }

    private static Act.Answer status() {
        int open = 0;
        StringBuilder sub = new StringBuilder();
        String[] names = {"Driver", "Passenger", "Rear Left", "Rear Right"};
        for (int w = 0; w < 4; w++) {
            if (position[w] > 0) { open |= 1 << w; sub.append(sub.length() > 0 ? " · " : "").append(names[w]); }
        }
        Log.i(Brain.TAG, "windows open: " + open);
        String reply;
        if (open == 0) reply = "All the windows are closed.";
        else if (open == ALL) reply = "All the windows are open.";
        else if (open == DRIVER || open == PASSENGER || open == REAR_LEFT || open == REAR_RIGHT) reply = title(name(open)) + " is open.";
        else if (open == (DRIVER | PASSENGER) || open == (REAR_LEFT | REAR_RIGHT)) reply = title(name(open)) + " are open.";
        else reply = "Some windows are open.";
        return new Act.Answer(reply).card("vehicle", "Windows", open == 0 ? "" : reply.startsWith("Some") ? sub.toString() : caption(open), open == 0 ? "Closed" : "Open");
    }

    private static IBinder service() throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SERVICE);
        if (b == null) throw new IllegalStateException("no " + SERVICE);
        return b;
    }

    /** Which windows read open now (bits as DRIVER..REAR_RIGHT). */
    /** Which windows are open, from the positions the car last reported (bits as DRIVER..REAR_RIGHT). */
    private static int openMask() {
        int mask = 0;
        for (int w = 0; w < 4; w++) if (position[w] > 0) mask |= 1 << w;
        return mask;
    }

    // ---- the windows' positions ----
    // get*WdwOpenState stays 0 on this car: the service fills it from a message the car doesn't send. The position
    // comes as RES_C_*WdwDetailOpenState (0 closed, rising as the window goes down), passed on to listeners only:
    // IBCMListener.onWindowDetailOpenStateChanged(driver, passenger, rear left, rear right), sent on a change. So Voice
    // listens from its start (KeepWarm, at boot); a window that hasn't moved since then reads closed, as the car's own
    // value starts.

    private static final int T_REGISTER = 0x1, L_DETAIL = 0x1a;
    private static final String LISTENER = "com.hkmc.bcm.IBCMListener";
    private static final int[] position = new int[4];
    private static Binder listener;

    /** Starts following the windows' positions (once; again if the car's service restarted). */
    static void watch(Context c) {
        try { watch(service()); } catch (Throwable t) { Log.w(Brain.TAG, "windows: can't follow", t); }
    }

    private static synchronized void watch(IBinder b) throws Exception {
        if (listener != null && b.isBinderAlive()) return;
        Binder l = new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                if (code == L_DETAIL) {
                    data.enforceInterface(LISTENER);
                    synchronized (Windows.class) { for (int w = 0; w < 4; w++) position[w] = data.readInt(); }
                    Log.i(Brain.TAG, "windows: positions " + position[0] + " " + position[1] + " " + position[2] + " " + position[3]);
                }
                if (reply != null && (flags & FLAG_ONEWAY) == 0) reply.writeNoException();
                return true;
            }
        };
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeStrongBinder(l);
            data.writeStrongBinder(new Binder());
            b.transact(T_REGISTER, data, reply, 0);
            reply.readException();
        } finally { data.recycle(); reply.recycle(); }
        listener = l;
        Log.i(Brain.TAG, "windows: following");
    }

    private static boolean ignition(IBinder b) throws Exception { return read(b, T_IGN) != 0; }

    private static int read(IBinder b, int code) throws Exception {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            b.transact(code, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } finally { data.recycle(); reply.recycle(); }
    }

    private static void command(IBinder b, int which, int cmd) throws Exception {
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt((which & DRIVER) != 0 ? cmd : 0);
            data.writeInt((which & PASSENGER) != 0 ? cmd : 0);
            data.writeInt(0);   // seat memory: nothing
            data.writeInt((which & REAR_LEFT) != 0 ? cmd : 0);
            data.writeInt((which & REAR_RIGHT) != 0 ? cmd : 0);
            b.transact(T_COMMAND, data, reply, 0);
            reply.readException();
        } finally { data.recycle(); reply.recycle(); }
    }

    private static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(" " + w + " ")) return true;
        return false;
    }

    private static String title(String s) { return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1); }
}
