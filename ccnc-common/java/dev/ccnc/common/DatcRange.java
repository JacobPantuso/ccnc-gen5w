package dev.ccnc.common;

import android.os.IBinder;
import android.os.Parcel;

/**
 * Reads the car's temperature range ({@link TempRange}) from the HKMC climate service ("com.hkmc.micom.datc"): its
 * isNewTempRange(), and the stock app's EV and region checks. Call it off the main thread.
 */
public final class DatcRange {

    private DatcRange() {}

    private static final String IFACE = "com.hkmc.datc.IDATCService";
    /** IDATCService$Stub TRANSACTION_isNewTempRange on the firmware the other recovered codes come from. */
    static final int T_IS_NEW_TEMP_RANGE = 0x21;

    /**
     * IDATCService.isNewTempRange(): 1 / 0, -1 when it can't be asked. Asked by method name through the unit's own
     * interface class. The raw transaction code is only used when that class isn't there at all: a firmware whose
     * interface lacks the method numbers its transactions differently, and 0x21 would be some other question there.
     */
    public static int isNewTempRange(IBinder service) {
        if (service == null) return -1;
        Class<?> iface;
        try {
            iface = Class.forName(IFACE);
        } catch (Throwable t) {
            iface = null;
        }
        if (iface != null) {
            try {
                java.lang.reflect.Method m;
                try { m = iface.getMethod("isNewTempRange"); } catch (NoSuchMethodException e) { return -1; }
                Object proxy = Class.forName(IFACE + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, service);
                Object v = m.invoke(proxy);
                return v instanceof Boolean ? (((Boolean) v) ? 1 : 0) : -1;
            } catch (Throwable t) {
                return -1;
            }
        }
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(IFACE);
            service.transact(T_IS_NEW_TEMP_RANGE, d, r, 0);
            r.readException();
            return r.readInt() != 0 ? 1 : 0;
        } catch (Throwable t) {
            return -1;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** The range for this car, and the answers it came from (for the log). */
    public static TempRange read(IBinder service, StringBuilder why) {
        int nr = isNewTempRange(service), ev = TempRange.isEv(), eu = TempRange.isEu();
        if (why != null) why.append("isNewTempRange=").append(nr).append(" ev=").append(ev).append(" eu=").append(eu);
        return TempRange.pick(nr, ev, eu);
    }
}
