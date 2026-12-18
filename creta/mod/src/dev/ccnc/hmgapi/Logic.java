package dev.ccnc.hmgapi;

/**
 * The decisions of ccNC's hooks, in plain Java (no Android, no HMG-API), so they are tested on a PC
 * (creta/test/hooks-test.sh). Every "no" here means the car's own behaviour.
 */
public final class Logic {
    private Logic() {}

    public static final String CLIMATE_PKG = "com.hkmc.telematics.service.apps.climate";
    public static final String CLIMATE_PANEL = CLIMATE_PKG + ".activities.NewClimateControl";
    public static final String SEAT_POPUP = CLIMATE_PKG + ".activities.SeatHeatVentPopup";
    public static final String CCNC_CLIMATE = "dev.ccnc.climate";

    /**
     * The climate app's startActivity: the action ccNC Climate should get instead, or null for stock. Only inside the
     * climate app's own climate/seat key handlers (depth > 0: ClimateManager.openClimate / openSeats on this thread),
     * only for the two stock screens those start, by exact component.
     */
    public static String climateAction(int depth, String pkg, String cls, String action) {
        if (depth <= 0 || !CLIMATE_PKG.equals(pkg) || action != null) return null;
        if (CLIMATE_PANEL.equals(cls) || SEAT_POPUP.equals(cls)) return cls;
        return null;
    }

    /** The ccNC welcome video file for a stock raw video's resource name, or null (goodbye and other videos stay stock). */
    public static String welcomeVideo(String entry) {
        if (entry == null) return null;
        if (entry.startsWith("welcome_hyundai")) return "welcome_hyundai.mp4";
        if (entry.startsWith("welcome_kia")) return "welcome_kia.mp4";
        return null;
    }

    // The optional banner hook only runs on a fresh unit boot. Reopening the panel
    // or restarting RightScreenHome later must not restart this window.
    public static final long STARTUP_BANNER_MS = 60000L;

    public static boolean startupBanner(Object[] args, long elapsedMs) {
        return elapsedMs >= 0 && elapsedMs < STARTUP_BANNER_MS && args != null && args.length == 0;
    }

    /** The stock USB Music popup that ccNC Home's own message replaces: only "No supported files" (PopupType name). */
    public static boolean usbHide(String type) { return "NOT_SUPPORTED_FILE".equals(type); }

    /** A ccNC switch (Settings.Global ccnc_change_<step>): on unless "0"; unreadable is off (stock). */
    public static boolean switchOn(String value, boolean readable) { return readable && !"0".equals(value); }

    /** ConsentScreen's window type (TYPE_SYSTEM_ERROR, 2033), also its loading popup's. */
    public static final int CONSENT_TYPE = 2033;

    // Exact SU2IEV 260902 startup window. Unknown firmware layouts keep their own renderer.
    public static boolean chooserWindow(Object container, Object view, int type, CharSequence title, int flags) {
        return container != null && container == view && type == CONSENT_TYPE
                && "ConsentScreen".equals(title) && flags == 0xa20;
    }
    /** How long after ccNC's chooser continued the stock loading popup may still come (stock: 15 s to the window's removal). */
    public static final long POPUP_MS = 20000;

    /**
     * The stock start-up screen's profile loading popup, under ccNC's chooser (labelled guess, see creta/README.md): made
     * invisible only when ccNC's chooser itself continued (confirm() through canClose) within POPUP_MS (elapsedRealtime:
     * it counts while the unit sleeps, so a car off/on never stays inside it), the window is the screen's type, it is not
     * a start-up screen's root, it is the loading dialog (its content holds the stock layout's id/loading_icon: only
     * individual_loading_popup has it on 260902), and the start-up screen's code is adding it.
     */
    public static boolean hideLoadingPopup(boolean chooserContinued, long sinceMs, int type, boolean isScreenRoot,
                                           boolean isLoadingDialog, boolean fromScreen) {
        return chooserContinued && sinceMs >= 0 && sinceMs < POPUP_MS && type == CONSENT_TYPE && !isScreenRoot
                && isLoadingDialog && fromScreen;
    }

    /**
     * The one-strike rule: the marker written when the chooser opened ("<boot id> <SystemUI pid>") is still there at the
     * next start-up screen, in the same boot, from another SystemUI process: SystemUI died with the chooser up. Another
     * boot (a power-off with the chooser up) or the same process (a new screen after a soft start) is no strike.
     */
    /** How many times one start-up screen may get the chooser back after it gave up (see {@link #reviveChooser}). */
    public static final int MAX_REVIVES = 5;

    /**
     * Whether the chooser comes back over a start-up screen it gave up on: the stock screen still up and its own canClose()
     * saying yes now (the car switched on, out of reverse; asked once a second after a give-up), nothing having continued
     * it, nothing having failed, and not more than {@link #MAX_REVIVES} times for that screen. The stock code builds the
     * next screen when the car is switched off (display dark): the chooser can't continue then and gives up after
     * {@link ConsentOps#GIVE_UP_MS}, and without this the car came back on to the stock picker. Likewise a start in reverse.
     */
    public static boolean reviveChooser(boolean gaveUp, boolean failed, boolean continued, boolean confirmSeen, boolean up,
                                        boolean canClose, int revived) {
        return gaveUp && !failed && !continued && !confirmSeen && up && canClose && revived < MAX_REVIVES;
    }

    public static boolean crashedWithChooser(String marker, String now) {
        if (marker == null || now == null) return false;
        String[] a = marker.trim().split(" "), b = now.trim().split(" ");
        if (a.length != 2 || b.length != 2 || "?".equals(a[0])) return false;
        return a[0].equals(b[0]) && !a[1].equals(b[1]);
    }

    /**
     * Whether the volume hook skips the stock strip. The hook (on the volume path in system_server) only reads the
     * volatile answer; a background thread of the mod's own, holding no system lock, refreshes it about once a second
     * (the switch, then the activity manager's running services). Not refreshed yet, or the refresh failing: the stock
     * strip shows.
     */
    public static final class BarGate {
        private volatile long validUntil;
        public volatile Throwable lastError;

        /** The hook's question: skip the stock strip now? Never blocks. */
        public boolean skip(boolean bothHooked, long now) { return bothHooked && now < validUntil; }

        /** The background thread's refresh: {@code check} answers "ccNC's bar runs and the switch is on"; an error is no. */
        public boolean refresh(long started, java.util.concurrent.Callable<Boolean> check) {
            boolean r;
            try {
                r = Boolean.TRUE.equals(check.call());
            } catch (Throwable t) {
                r = false;
                lastError = t;
            }
            // Two missed polls or a stalled check must restore the factory strip.
            validUntil = r ? started + 2500 : 0;
            return r;
        }
    }

    /** What the chooser's continue needs from the car's start-up screen. */
    public interface Screen {
        /** The screen is still up (its root view is the one the chooser is in). */
        boolean up();
        /** The screen's own check (ConsentScreen.canClose: power, ACC, no reverse or early camera, valet, dialogs). */
        boolean canClose() throws Exception;
        /** ConsentScreen.confirm(). */
        void confirm() throws Exception;
    }

    /**
     * The chooser's requests to the stock start-up screen (StartupChooser.OP_*): 1 is the screen still up, 2 continue
     * (confirm() only when canClose() says yes; never without it, never by broadcast), 3 has confirm() run (by anyone).
     * Reads nothing of the car itself: no gear, no ACC.
     * Bounded: when canClose() has said no for GIVE_UP_MS since the first refusal, the chooser hands over to the stock
     * screen (PENDING says no, the chooser leaves): its own Done button doesn't ask canClose(), and the chooser covers
     * it. The profile is already selected there. confirm() is still never called without canClose().
     */
    public static final class ConsentOps {
        public static final int PENDING = 1, CONTINUE = 2, CONFIRMING = 3, LEFT = 4, BLOCKED = 5;
        /** How long canClose() may say no (after a tap or the countdown) before the stock screen is shown instead. */
        public static final long GIVE_UP_MS = 12000;
        /** When canClose() first said no (-1: not yet); the hand-over to the stock screen happened. */
        public volatile long refusedSince = -1;
        public volatile boolean gaveUp;
        /** The chooser has gone (any reason). */
        public volatile boolean left;
        private final Screen screen;
        /** confirm() called by this chooser; confirm() seen (anyone's). */
        public volatile boolean continued, confirmSeen;
        public volatile long continuedAt = -1;
        public volatile String lastError;
        /** Something failed: the chooser leaves (PENDING says no) and the stock screen is what's seen. */
        public volatile boolean failed;

        public ConsentOps(Screen s) { screen = s; }

        public boolean handle(int what, long now) {
            try {
                switch (what) {
                    case PENDING: return !failed && !gaveUp && screen.up();
                    case BLOCKED:
                        // Probing readiness must not request confirmation or start the refusal timer.
                        if (continued || confirmSeen) return false;
                        if (failed || gaveUp || left || !screen.up() || !screen.canClose()) return true;
                        refusedSince = -1;
                        return false;
                    case CONFIRMING: return continued || confirmSeen;
                    case LEFT: left = true; return true;
                    case CONTINUE:
                        if (continued || confirmSeen) return true;
                        if (!screen.up()) return false;
                        if (failed || gaveUp || left) return false;
                        if (!screen.canClose()) {
                            if (refusedSince < 0) refusedSince = now;
                            else if (now - refusedSince >= GIVE_UP_MS) gaveUp = true;
                            return false;
                        }
                        continued = true;
                        continuedAt = now;
                        try {
                            screen.confirm();
                        } catch (Throwable t) {
                            continued = false;
                            throw t;
                        }
                        return true;
                    default: return false;
                }
            } catch (Throwable t) {
                lastError = String.valueOf(t);
                failed = true;
                return what == BLOCKED;
            }
        }
    }
}
