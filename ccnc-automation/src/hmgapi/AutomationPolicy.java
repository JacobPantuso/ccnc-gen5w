package dev.ccnc.automation;

import android.content.Context;
import android.os.IBinder;

/** Only signed commands understood by the Creta receivers, plus local logic and notices.
 * The editor and the executor use the same list, including for saved routines.
 */
final class AutomationPolicy {
    private AutomationPolicy() {}

    static boolean reverseTrigger() { return false; }

    static boolean supports(String type) {
        return "if".equals(type) || "else".equals(type) || "end".equals(type)
                || "wait".equals(type) || "notice".equals(type)
                || "temp".equals(type) || "fan".equals(type) || "ac".equals(type)
                || "sync".equals(type) || "driver_only".equals(type) || "battery".equals(type);
    }

    // Only invoked on the routine worker, never on idle ticks or from the UI.
    static boolean canRun(Context c) {
        try {
            if (Runner.reversing || !Signals.onCar(c)) return false;
            // ModeManager.isRearViewOn() masks a missing service or RemoteException as false.
            // Read the same named method through the typed interface to distinguish failure.
            Object binder = Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "com.hkmc.micom.mode");
            if (binder == null) return false;
            Object svc = Class.forName("com.hkmc.mode.IModeManager$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            return svc != null && Boolean.FALSE.equals(Class.forName("com.hkmc.mode.IModeManager")
                    .getMethod("isRearViewOn").invoke(svc)) && !Runner.reversing;
        } catch (Exception | LinkageError unavailable) {
            return false;
        }
    }
}
