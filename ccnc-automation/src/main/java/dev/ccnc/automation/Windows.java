package dev.ccnc.automation;

import android.os.IBinder;
import android.os.Parcel;

/**
 * The front windows, through the car's body control module service (com.hkmc.micom.bcm, IBCMService), as ccNC Voice
 * moves them: requestWindowAndIMSCmd(driver, passenger, seat memory, rear left, rear right) with a command per window
 * (0 nothing, 3 open 25 %, 4 open 50 %, 5 all the way down, 6 all the way up, which keeps the car's anti-pinch). The
 * rear windows don't take it from the head unit (tested 2026-12-15), so only the front ones are offered. The car
 * doesn't answer the command, and nothing here follows the windows' positions (ccNC Voice's listener does that).
 */
final class Windows {
    private Windows() {}

    private static final String SERVICE = "com.hkmc.micom.bcm", DESCRIPTOR = "com.hkmc.bcm.IBCMService";
    private static final int T_COMMAND = 0x33;
    static final int QUARTER = 3, HALF = 4, DOWN = 5, UP = 6;

    /** A step's command: open 25 %, 50 % or all the way down, anything else closes (the same everywhere it's shown). */
    static int cmd(int a) { return a == QUARTER || a == HALF || a == DOWN ? a : UP; }

    /** Sends {@code cmd} to the driver's and / or passenger's window. */
    static void move(boolean driver, boolean passenger, int cmd) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, SERVICE);
        if (b == null) throw new IllegalStateException("no " + SERVICE);
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt(driver ? cmd : 0);
            data.writeInt(passenger ? cmd : 0);
            data.writeInt(0);   // seat memory: nothing
            data.writeInt(0);   // rear left
            data.writeInt(0);   // rear right
            b.transact(T_COMMAND, data, reply, 0);
            reply.readException();
        } finally { data.recycle(); reply.recycle(); }
    }
}
