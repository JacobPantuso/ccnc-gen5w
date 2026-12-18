import dev.ccnc.hmgapi.Logic;

/** Host tests of the hooks' decisions (Logic) and of the root service's command policy (RootServer.permit). */
public final class HooksTest {
    static int fails;

    static String sha(String hex) throws Exception {
        byte[] der = new byte[hex.length() / 2];
        for (int i = 0; i < der.length; i++) der[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        StringBuilder b = new StringBuilder();
        for (byte x : java.security.MessageDigest.getInstance("SHA-256").digest(der)) b.append(String.format("%02x", x & 0xff));
        return b.toString();
    }

    static void check(String what, Object want, Object got) {
        boolean ok = want == null ? got == null : want.equals(got);
        System.out.println((ok ? "ok    " : "FAIL  ") + what + (ok ? "" : ": wanted [" + want + "], got [" + got + "]"));
        if (!ok) fails++;
    }

    /** A stand-in start-up screen: what canClose answers, whether confirm() throws, what was called. */
    static final class Screen implements Logic.Screen {
        boolean up = true, can, throwOnConfirm, throwOnCanClose;
        int canCloseCalls, confirmCalls;
        public boolean up() { return up; }
        public boolean canClose() throws Exception { canCloseCalls++; if (throwOnCanClose) throw new IllegalStateException("canClose"); return can; }
        public void confirm() throws Exception { confirmCalls++; if (throwOnConfirm) throw new IllegalStateException("confirm"); }
    }

    public static void main(String[] a) throws Exception {
        check("startup timed media-off banner", true, Logic.startupBanner(new Object[0], 15000));
        check("never intercept panel enable", false, Logic.startupBanner(new Object[]{true}, 15000));
        check("last boot interval", true, Logic.startupBanner(new Object[0], 59999));
        check("invalid clock", false, Logic.startupBanner(new Object[0], -1));
        check("late media-off stays stock", false, Logic.startupBanner(new Object[0], 60000));
        Object rootView = new Object();
        check("stock chooser", true, Logic.chooserWindow(rootView, rootView, 2033, "ConsentScreen", 0xa20));
        check("other root", false, Logic.chooserWindow(rootView, new Object(), 2033, "ConsentScreen", 0xa20));
        check("missing root", false, Logic.chooserWindow(null, null, 2033, "ConsentScreen", 0xa20));
        check("other type", false, Logic.chooserWindow(rootView, rootView, 2032, "ConsentScreen", 0xa20));
        check("other title", false, Logic.chooserWindow(rootView, rootView, 2033, "Loading", 0xa20));
        check("different flags", false, Logic.chooserWindow(rootView, rootView, 2033, "ConsentScreen", 0xa21));
        check("already accelerated", false, Logic.chooserWindow(rootView, rootView, 2033, "ConsentScreen", 0x1000a20));
        for (int duration : new int[]{5000, 20000}) {
            Screen boot = new Screen();
            Logic.ConsentOps gate = new Logic.ConsentOps(boot);
            long start = -1;
            for (long now = 0; now <= duration + 3000; now += 250) {
                boot.can = now >= duration;
                boolean blocked = gate.handle(Logic.ConsentOps.BLOCKED, now);
                if (blocked != !boot.can) throw new AssertionError("readiness " + now);
                if (blocked) start = -1;
                else if (start == -1) start = now;
                else if (now - start >= 3000) gate.handle(Logic.ConsentOps.CONTINUE, now);
                if (now < duration + 3000 && boot.confirmCalls != 0) throw new AssertionError("early confirm");
            }
            check("host blocked " + duration + " ms: one full countdown", duration + 3000L, gate.continuedAt);
            check("readiness doesn't start the give-up timer", -1L, gate.refusedSince);
        }
        Screen broken = new Screen();
        broken.throwOnCanClose = true;
        Logic.ConsentOps probe = new Logic.ConsentOps(broken);
        check("readiness failure blocks", true, probe.handle(Logic.ConsentOps.BLOCKED, 0));
        check("readiness failure hands back to stock", false, probe.handle(Logic.ConsentOps.PENDING, 1));
        // ---- the chooser's continue: confirm() only when canClose() says yes ----
        Screen s = new Screen();
        Logic.ConsentOps o = new Logic.ConsentOps(s);
        check("chooser: screen up -> pending", true, o.handle(Logic.ConsentOps.PENDING, 0));
        check("chooser: canClose false -> not continued", false, o.handle(Logic.ConsentOps.CONTINUE, 1));
        check("chooser: canClose false -> confirm() not called", 0, s.confirmCalls);
        check("chooser: canClose false -> not confirming", false, o.handle(Logic.ConsentOps.CONFIRMING, 2));
        check("chooser: asks again later (still pending)", true, o.handle(Logic.ConsentOps.PENDING, 3));
        s.can = true;
        check("chooser: canClose true -> continued", true, o.handle(Logic.ConsentOps.CONTINUE, 4));
        check("chooser: canClose true -> confirm() once", 1, s.confirmCalls);
        check("chooser: confirming after continue", true, o.handle(Logic.ConsentOps.CONFIRMING, 5));
        check("chooser: a second continue doesn't confirm again", true, o.handle(Logic.ConsentOps.CONTINUE, 6));
        check("chooser: still one confirm()", 1, s.confirmCalls);
        check("chooser: continuedAt is the first continue", 4L, o.continuedAt);

        // the stock screen continued on its own (its timer, a key): no confirm() from the chooser
        s = new Screen(); s.can = true;
        o = new Logic.ConsentOps(s);
        o.confirmSeen = true;
        check("chooser: stock confirm seen -> confirming", true, o.handle(Logic.ConsentOps.CONFIRMING, 0));
        check("chooser: stock confirm seen -> continue does nothing", true, o.handle(Logic.ConsentOps.CONTINUE, 1));
        check("chooser: stock confirm seen -> no canClose, no confirm", "0/0", s.canCloseCalls + "/" + s.confirmCalls);

        // the screen went away (pv null / GONE): no confirm
        s = new Screen(); s.can = true; s.up = false;
        o = new Logic.ConsentOps(s);
        check("chooser: screen gone -> not pending", false, o.handle(Logic.ConsentOps.PENDING, 0));
        check("chooser: screen gone -> continue says no", false, o.handle(Logic.ConsentOps.CONTINUE, 1));
        check("chooser: screen gone -> canClose not even asked", 0, s.canCloseCalls);

        // failures fall back to the stock screen: PENDING says no, so the chooser leaves
        s = new Screen(); s.throwOnCanClose = true;
        o = new Logic.ConsentOps(s);
        check("fail: canClose throws -> no continue", false, o.handle(Logic.ConsentOps.CONTINUE, 0));
        check("fail: canClose throws -> no confirm()", 0, s.confirmCalls);
        check("fail: canClose throws -> chooser leaves (not pending)", false, o.handle(Logic.ConsentOps.PENDING, 1));
        s = new Screen(); s.can = true; s.throwOnConfirm = true;
        o = new Logic.ConsentOps(s);
        check("fail: confirm throws -> continue false", false, o.handle(Logic.ConsentOps.CONTINUE, 0));
        check("fail: confirm throws -> not marked continued", false, o.continued);
        check("fail: confirm throws -> chooser leaves (not pending)", false, o.handle(Logic.ConsentOps.PENDING, 1));
        check("fail: confirm throws -> not confirming", false, o.handle(Logic.ConsentOps.CONFIRMING, 2));
        check("chooser: an unknown request says no", false, new Logic.ConsentOps(new Screen()).handle(99, 0));

        // bounded wait: canClose() no for GIVE_UP_MS -> the stock screen (with its Done button), never confirm()
        s = new Screen();
        o = new Logic.ConsentOps(s);
        check("give-up: first refusal", false, o.handle(Logic.ConsentOps.CONTINUE, 1000));
        check("give-up: still choosing at 11.9 s", true, o.handle(Logic.ConsentOps.CONTINUE, 12900) == false && o.handle(Logic.ConsentOps.PENDING, 12900));
        check("give-up: at 12 s the chooser hands over (not pending)", false, o.handle(Logic.ConsentOps.CONTINUE, 13000) || o.handle(Logic.ConsentOps.PENDING, 13000));
        check("give-up: marked", true, o.gaveUp);
        check("give-up: no confirm() ever", 0, s.confirmCalls);
        s.can = true;
        check("give-up: canClose true afterwards doesn't confirm either", false, o.handle(Logic.ConsentOps.CONTINUE, 14000));
        check("give-up: still no confirm()", 0, s.confirmCalls);
        check("give-up: not a failure (no error)", false, o.failed);
        s = new Screen();
        o = new Logic.ConsentOps(s);
        o.handle(Logic.ConsentOps.CONTINUE, 0);
        s.can = true;
        check("give-up: canClose yes within the wait -> confirm()", true, o.handle(Logic.ConsentOps.CONTINUE, 11000) && s.confirmCalls == 1);

        check("chooser: left is acknowledged", true, new Logic.ConsentOps(new Screen()).handle(Logic.ConsentOps.LEFT, 0));

        // ---- one strike: only a SystemUI that died with the chooser up, in the same boot ----
        check("strike: same boot, another SystemUI -> stock once", true, Logic.crashedWithChooser("b1 100", "b1 200"));
        check("strike: another boot (power-off with it up) -> no strike", false, Logic.crashedWithChooser("b1 100", "b2 200"));
        check("strike: same SystemUI (soft start) -> no strike", false, Logic.crashedWithChooser("b1 100", "b1 100"));
        // the chooser back over a screen it gave up on (gaveUp, failed, continued, confirmSeen, up, canClose, revived)
        check("revive: gave up, screen up, can close now -> back", true, Logic.reviveChooser(true, false, false, false, true, true, 0));
        check("revive: still can't close (car off, reverse) -> not yet", false, Logic.reviveChooser(true, false, false, false, true, false, 0));
        check("revive: didn't give up (still up) -> no", false, Logic.reviveChooser(false, false, false, false, true, true, 0));
        check("revive: it failed -> stock stays", false, Logic.reviveChooser(true, true, false, false, true, true, 0));
        check("revive: already continued -> no", false, Logic.reviveChooser(true, false, true, false, true, true, 0));
        check("revive: someone confirmed -> no", false, Logic.reviveChooser(true, false, false, true, true, true, 0));
        check("revive: screen gone -> no", false, Logic.reviveChooser(true, false, false, false, false, true, 0));
        check("revive: the 5th time -> back", true, Logic.reviveChooser(true, false, false, false, true, true, 4));
        check("revive: a 6th time -> stock stays", false, Logic.reviveChooser(true, false, false, false, true, true, 5));
        check("strike: unreadable marker -> no strike", false, Logic.crashedWithChooser(null, "b1 100"));
        check("strike: unknown boot id -> no strike", false, Logic.crashedWithChooser("? 100", "? 200"));

        // ---- the stock loading popup under the chooser (labelled guess) ----
        check("popup: hidden after ccNC's continue", true, Logic.hideLoadingPopup(true, 1000, 2033, false, true, true));
        check("popup: not when ccNC didn't continue", false, Logic.hideLoadingPopup(false, 1000, 2033, false, true, true));
        check("popup: not after 20 s", false, Logic.hideLoadingPopup(true, 20000, 2033, false, true, true));
        check("popup: not before the continue", false, Logic.hideLoadingPopup(true, -1, 2033, false, true, true));
        check("popup: never a screen's own window", false, Logic.hideLoadingPopup(true, 1000, 2033, true, true, true));
        check("popup: not another window type", false, Logic.hideLoadingPopup(true, 1000, 2003, false, true, true));
        check("popup: not a window the screen's code doesn't add", false, Logic.hideLoadingPopup(true, 1000, 2033, false, true, false));
        check("popup: not another dialog (language, driving notice)", false, Logic.hideLoadingPopup(true, 1000, 2033, false, false, true));

        // ---- climate keys: the redirect's scope ----
        String P = Logic.CLIMATE_PKG;
        check("climate: panel in openClimate -> ccNC", Logic.CLIMATE_PANEL, Logic.climateAction(1, P, Logic.CLIMATE_PANEL, null));
        check("climate: seats in openSeats -> ccNC", Logic.SEAT_POPUP, Logic.climateAction(1, P, Logic.SEAT_POPUP, null));
        check("climate: outside the key handlers -> stock", null, Logic.climateAction(0, P, Logic.CLIMATE_PANEL, null));
        check("climate: another screen of the climate app -> stock", null, Logic.climateAction(1, P, P + ".activities.UIClimate", null));
        check("climate: another app's component -> stock", null, Logic.climateAction(1, "com.example", Logic.CLIMATE_PANEL, null));
        check("climate: an intent that already has an action -> stock", null, Logic.climateAction(1, P, Logic.CLIMATE_PANEL, "x"));
        check("climate: no component -> stock", null, Logic.climateAction(1, null, null, null));

        // ---- welcome video, USB popup, switches ----
        check("welcome: Hyundai video", "welcome_hyundai.mp4", Logic.welcomeVideo("welcome_hyundai_avnt"));
        check("welcome: Kia video", "welcome_kia.mp4", Logic.welcomeVideo("welcome_kia_avnt"));
        check("welcome: goodbye stays stock", null, Logic.welcomeVideo("goodbye_hyundai_avnt"));
        check("welcome: other brands stay stock", null, Logic.welcomeVideo("welcome_disney_1"));
        check("usb: No supported files hidden", true, Logic.usbHide("NOT_SUPPORTED_FILE"));
        check("usb: other popups stock", false, Logic.usbHide("NOT_EXIST_SUPPORTED_FILE"));
        check("usb: copy prompts stock", false, Logic.usbHide("COPY_YES_NO"));
        check("switch: unset = on", true, Logic.switchOn(null, true));
        check("switch: 1 = on", true, Logic.switchOn("1", true));
        check("switch: 0 = off", false, Logic.switchOn("0", true));
        check("switch: unreadable = off (stock)", false, Logic.switchOn(null, false));

        // ---- the root service's command policy ----
        java.lang.reflect.Method permit = Class.forName("dev.ccnc.common.RootServer").getDeclaredMethod("permit", String.class, String.class);
        permit.setAccessible(true);
        String home = "dev.ccnc.home", st = "dev.ccnc.storage";
        String[][] yes = {
            {"settings put global ccnc_change_consent 0", home},
            {"settings put global ccnc_hardkeys 1", "dev.ccnc.settings"},
            {"sh /data/data/dev.ccnc.storage/files/scan.sh /dev/ccnc-storage/scan.txt", st},
            {"sh /data/data/dev.ccnc.storage/files/usb-delete.sh /storage/usb0 /data/data/dev.ccnc.storage/cache/t", st},
            {"sh /data/data/dev.ccnc.storage/files/clean.sh /data/local/tmp/x.apk /data/data/com.example/cache", st},
            {"rm -rf /dev/ccnc-storage", st},
            {"sh /data/data/dev.ccnc.home/cache/ccnc-collect.sh /data/data/dev.ccnc.home/cache/ccnc-raw", home},
            {"sh /data/data/dev.ccnc.home/cache/ccnc-copy.sh /storage/usb0 2026-12-12_10-00-00 /data/data/dev.ccnc.home/cache/ccnc-clean /data/data/dev.ccnc.home/cache/ccnc-raw", home},
            {"rm -rf /data/data/dev.ccnc.home/cache/ccnc-raw /data/data/dev.ccnc.home/cache/ccnc-clean", home},
            {dev.ccnc.common.HomeChoice.command("/data/app/dev.ccnc.home-1.apk", "clear"), home},
        };
        for (String[] y : yes) check("root: allowed for " + y[1] + ": " + y[0].substring(0, Math.min(60, y[0].length())), true, permit.invoke(null, y[0], y[1]) != null);
        check("root: restart goes through hmgapid reboot", true, String.valueOf(permit.invoke(null, "ccnc:restart", home)).contains("hmgapid reboot"));
        check("root: restart retries an unknown gear, never takes it as P", true, String.valueOf(permit.invoke(null, "ccnc:restart", home)).contains("76"));
        String[][] no = {
            {"setprop sys.powerctl reboot", home},
            {"id", home},
            {"settings put global ccnc_change_consent 0; rm -rf /data", home},
            {"settings put secure enabled_notification_listeners x", home},
            {"sh /data/data/dev.ccnc.storage/files/scan.sh x", home},
            {"sh /data/data/dev.ccnc.storage/files/evil.sh", st},
            {"sh /data/data/dev.ccnc.storage/files/scan.sh /x;reboot", st},
            {"sh /data/data/dev.ccnc.storage/files/scan.sh $(reboot)", st},
            {"sh /data/data/dev.ccnc.storage/files/../../dev.ccnc.home/files/scan.sh", st},
            {"sh /data/local/tmp/scan.sh", st},
            {"rm -rf /data", st},
            {"rm -rf /dev/ccnc-storage /data", st},
            {dev.ccnc.common.HomeChoice.command("/data/local/tmp/evil.apk", "clear"), home},
            {dev.ccnc.common.HomeChoice.command("/data/app/dev.ccnc.storage-1.apk", "clear"), home},
            {dev.ccnc.common.HomeChoice.command("/data/app/dev.ccnc.home-1.apk", "clear; reboot"), home},
        };
        for (String[] n : no) check("root: refused for " + n[1] + ": " + n[0].substring(0, Math.min(60, n[0].length())), null, permit.invoke(null, n[0], n[1]));
        check("root: no package -> refused", null, permit.invoke(null, "settings put global ccnc_hardkeys 1", null));

        // ---- volume: the hook only reads the gate; not refreshed yet or a failed refresh = the stock strip ----
        Logic.BarGate g = new Logic.BarGate();
        check("volume gate: not refreshed yet -> stock strip", false, g.skip(true, 100));
        check("volume gate: refresh says running -> skipped", true, g.refresh(100, () -> true) && g.skip(true, 100));
        check("volume gate: one late poll", true, g.skip(true, 2599));
        check("volume gate: stale after sleep or stalled check", false, g.skip(true, 2600));
        check("volume gate: only one strip hook in -> stock strip", false, g.skip(false, 100));
        check("volume gate: refresh error -> stock strip", false, g.refresh(100, () -> { throw new IllegalStateException("binder"); }) || g.skip(true, 100));
        check("volume gate: the error is kept for the log", true, g.lastError instanceof IllegalStateException);
        g.refresh(100, () -> true);
        check("volume gate: bar stopped (or switched off) -> stock strip", false, g.refresh(100, () -> false) || g.skip(true, 100));
        check("volume gate: null answer -> stock strip", false, g.refresh(100, () -> null) || g.skip(true, 100));

        // ---- the root service: callers signed with ccNC's key only (packages.xml) ----
        java.lang.reflect.Method signed = Class.forName("dev.ccnc.common.RootServer").getDeclaredMethod("signedLikeUs", String.class, String.class, String.class);
        signed.setAccessible(true);
        String ours = "308201aa30820113a003020102", theirs = "3082019930820102a003020102";
        String ourSha = sha(ours);
        String xml = "<packages>\n"
                + "<package name=\"dev.ccnc.home\" codePath=\"/data/app/dev.ccnc.home-1.apk\" userId=\"10050\">\n<sigs count=\"1\">\n<cert index=\"4\" key=\"" + ours + "\" />\n</sigs>\n</package>\n"
                + "<package name=\"dev.ccnc.storage\" userId=\"10051\">\n<sigs count=\"1\">\n<cert index=\"4\" />\n</sigs>\n</package>\n"
                + "<package name=\"dev.ccnc.phev\" userId=\"10052\">\n<sigs count=\"1\">\n<cert index=\"5\" key=\"" + theirs + "\" />\n</sigs>\n</package>\n"
                + "<package name=\"dev.ccnc.media\" userId=\"10053\">\n<sigs count=\"2\">\n<cert index=\"4\" />\n<cert index=\"5\" />\n</sigs>\n</package>\n"
                + "<updated-package name=\"dev.ccnc.radio\" />\n</packages>\n";
        check("signer: ours (key on this package)", true, signed.invoke(null, xml, "dev.ccnc.home", ourSha));
        check("signer: ours (key by index from another package)", true, signed.invoke(null, xml, "dev.ccnc.storage", ourSha.toUpperCase()));
        check("signer: same name, another key -> refused", false, signed.invoke(null, xml, "dev.ccnc.phev", ourSha));
        check("signer: two certificates -> refused", false, signed.invoke(null, xml, "dev.ccnc.media", ourSha));
        check("signer: not installed -> refused", false, signed.invoke(null, xml, "dev.ccnc.radio", ourSha));
        check("signer: no expected signer (file missing) -> refused", false, signed.invoke(null, xml, "dev.ccnc.home", null));
        check("signer: packages.xml unreadable -> refused", false, signed.invoke(null, null, "dev.ccnc.home", ourSha));

        System.out.println(fails == 0 ? "all passed" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
