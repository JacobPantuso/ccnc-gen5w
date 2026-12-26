package dev.ccnc.common;

import android.content.Context;
import android.os.IInterface;

import java.lang.reflect.Method;

/** Whether the car is in P. */
public final class Gear {
    private Gear() {}

    /**
     * TRUE in P, FALSE in another gear, null when it can't be read. PgsManager itself says "not P" while its service
     * isn't up and "P" when the service dies, so the service is checked first; and a manager made before the service
     * was up never finds it, so there's a new one each time.
     */
    public static Boolean inP(Context c) {
        try {
            Class<?> k = Class.forName("com.hkmc.pgs.PgsManager");
            Object pgs = k.getConstructor(Context.class).newInstance(c.getApplicationContext());
            Method service = k.getDeclaredMethod("getService");
            service.setAccessible(true);
            IInterface s = (IInterface) service.invoke(null);
            if (s == null || !s.asBinder().pingBinder()) return null;
            return (Boolean) k.getMethod("getGearPStatus").invoke(pgs);
        } catch (Throwable t) { return null; }
    }
}
