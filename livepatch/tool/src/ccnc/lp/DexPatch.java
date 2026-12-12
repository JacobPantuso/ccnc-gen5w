/*
 * ccnc-lp: name-based odex patcher for NEMESIS LivePatch's `exec` engine (bin/lp-ccnc runs it).
 *
 *   DexPatch <mode> <in.odex> <out.odex>   (or an .apk: its classes.dex is patched, every other entry copied raw)
 *                                          exit 0 written, 10 already patched, 1 doesn't fit this build
 *                                          (nothing written), 3 tool error (bad file, crash, patch didn't take)
 *   DexPatch check <mode> <in.odex>        exit 0 patchable, 10 already patched, 1 doesn't fit, 3 error
 *
 * modes:
 *   volume   Lcom/hkmc/micom/MicomVolumePanel; onShowVolumeChanged(..)V and onShowVolumeChangedNew(..)V
 *            -> insns[0] = return-void; and ModeManagerService.handleAvOff's AV off OSD (showNotification(1000)
 *            after "show AV off OSD") -> nops, when that shape is there (else left as it is)
 *   avoff    only volume's ModeManagerService.handleAvOff edit (the volume step turned off in ccNC Setup while the
 *            side-popups step is on: the strip stays stock, the boot AV off OSD sideosd causes is still skipped)
 *   sideosd  every class under Lcom/mobis/splitscreen/right/ that declares canShowSSOsd()Z,
 *            canShowSSOsd(ZZZ)Z (also the binder stub's), canShowSSOsdWithoutVR()Z or canShowSSOsdWithDispOff()Z
 *            -> "const/4 v0, 0; return v0". (ZZZ) has to go too: track-change popups ask through it. The
 *            system's own AV off OSD that this causes at boot is removed by the volume step.
 *   climate  every launch site under Lcom/hkmc/telematics/service/apps/climate/ of the shape
 *              new-instance vA, Intent; invoke-direct {vA}, Intent.<init>()V;
 *              const-string vB, "<pkg>"; const-string vC, "<pkg>.activities.(NewClimateControl|SeatHeatVentPopup)";
 *              invoke-virtual[-quick] {vA, vB, vC}, setClassName; move-result-object vA
 *            -> new-instance vA, Intent; const-string vB, "<pkg>"; const-string vC, "<cls>";
 *               invoke-direct {vA, vC}, Intent.<init>(String); nop...
 *            (same registers hold the same values afterwards as in stock; the intent's action is the
 *             stock class name, which ccNC Climate claims)
 *   consent  SystemUI's start-up profile screen (Lcom/android/systemui/consentscreen/, found by its log strings),
 *            so ccNC's start-up chooser is the screen the driver sees and the stock one only works behind it. Six
 *            edits, all or none (see consent() below and private/systemui/DESIGN.txt):
 *              1. its window type 2033 -> 2003 (TYPE_SYSTEM_ALERT): one layer lower, still under the rear camera
 *              2. handleMessage: message 1 keeps calling confirm(); unused message 4 becomes
 *                 "if (<the stock timer's gate>()) confirm()" in the room of message 1's log line
 *              3. the HIDE_CONSENT_SCREEN broadcast sends message 4 instead of calling confirm() directly
 *              4. init(): the screen's root view starts INVISIBLE (not drawn, no taps; its logic all runs)
 *              5. init(): posts MSG_REVEAL (-1) for REVEAL_MS later, with the screen's own delayed-message helper
 *              6. handleMessage: a message outside its switch (only MSG_REVEAL) makes the root view VISIBLE again,
 *                 in the room of message 2's log line. ccNC's chooser is above it by then, so the stock screen is
 *                 only seen when the chooser isn't there (not installed, failed, closed): the car never waits
 *                 behind an invisible screen for longer than REVEAL_MS. Nothing happens when the screen has closed
 *                 (root view null). The first version had no such check and crashed SystemUI when the driver
 *                 continued within REVEAL_MS; its output is recognised and repaired to the same bytes as from stock.
 *   usbfiles the stock USB Music app's "No supported files" dialog (popup/a.show(), the branch with that string's id)
 *            -> the dialog's own close step (its listener's onDismiss) without the dialog. ccNC Home shows the message.
 *   lowbattery the EV app's low-battery popup (HKMC_TAppEV3.apk, a plain dex in an APK: see Apk below). Its one launch
 *            site (EV_Service, "lunch Battery Warning Activity") becomes a broadcast with the same extras that ccNC Home
 *            answers with its own popup (see lowbattery() below), and its request that CarPlay give up the screen first
 *            becomes nops (ccNC's popup is an overlay over CarPlay).
 *
 * Classes and methods are found by stable names, string constants and code shape, never by the
 * obfuscated names (ClimateManager.aa/mD, RightScreenHome k/r), so one tool fits any firmware where
 * the shapes hold. Anything that does not fit exactly -> exit 1 and nothing is written (bin/lp-ccnc then
 * leaves that file stock and the rest of the package installs).
 *
 * The output depends only on the input bytes and the mode (LivePatch rule). Only code units inside
 * existing methods change, plus the dex adler32 checksum. The SHA-1 signature is kept (it is the dex's
 * identity in odex dependency lists); odex deps/opt data untouched.
 * Plain Java 7, no libraries, so it runs under the unit's dalvikvm (see bin/lp-ccnc).
 */
package ccnc.lp;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.zip.Adler32;

public final class DexPatch {
    static final int PATCHABLE = 0, DONE = 10, NOFIT = 1, ERROR = 3;

    byte[] b;
    int base;           // dex start inside the odex (0 for a plain dex)
    int strOff, strN, typeOff, typeN, protoOff, protoN, methOff, methN, cdefOff, cdefN, fileSize;

    // ---------------------------------------------------------------- main

    public static void main(String[] a) {
        try {
            if (a.length == 3 && a[0].equals("check")) {
                DexPatch d = new DexPatch(load(new File(a[2]), null));
                System.exit(d.run(a[1], false));
            }
            if (a.length != 3) {
                System.out.println("usage: DexPatch <volume|sideosd|climate|consent|avoff|usbfiles|lowbattery> <in> <out> | check <mode> <in>");
                System.exit(2);
            }
            Apk[] apk = new Apk[1];
            DexPatch d = new DexPatch(load(new File(a[1]), apk));
            int rc = d.run(a[0], true);
            if (rc == PATCHABLE) {
                d.fixSums();
                if (apk[0] != null) apk[0].rebuild(d.b, new File(a[2]));
                else {
                    FileOutputStream o = new FileOutputStream(a[2]);
                    try { o.write(d.b); } finally { o.close(); }
                }
                int back;                                            // re-read the output: must now be "done"
                try { back = new DexPatch(load(new File(a[2]), null)).run(a[0], false); } catch (RuntimeException e) { back = -1; }
                if (back != DONE) { new File(a[2]).delete(); throw new IllegalStateException("patch did not take"); }
                System.out.println(a[0] + ": patched");
            }
            System.exit(rc);
        } catch (Fail f) {                       // the file is fine but this build doesn't have the shape
            System.out.println(f.getMessage());
            System.exit(NOFIT);
        } catch (Throwable t) {                  // bad/truncated file, crash, or the patch didn't verify
            System.out.println("ccnc-lp: error: " + t);
            System.exit(ERROR);
        }
    }

    int run(String mode, boolean write) {
        if (mode.equals("volume")) return volume(write);
        if (mode.equals("sideosd")) return sideosd(write);
        if (mode.equals("climate")) return climate(write);
        if (mode.equals("consent")) return consent(write);
        if (mode.equals("avoff")) return avoff(write);
        if (mode.equals("usbfiles")) return usbfiles(write);
        if (mode.equals("lowbattery")) return lowbattery(write);
        throw new Fail("unknown mode " + mode);
    }

    // ---------------------------------------------------------------- modes

    int volume(boolean write) {
        int cls = classDef("Lcom/hkmc/micom/MicomVolumePanel;");
        if (cls < 0) throw new Fail("volume: no MicomVolumePanel in this file");
        List<int[]> ms = new ArrayList<int[]>();
        for (int[] m : methods(cls)) {
            String n = methName(m[0]);
            if ((n.equals("onShowVolumeChanged") || n.equals("onShowVolumeChangedNew")) && retType(m[0]).equals("V") && m[2] != 0)
                ms.add(m);
        }
        if (ms.size() < 1) throw new Fail("volume: no onShowVolumeChanged* method");
        int osd = avOffOsd(write);   // 1 already, 0 patched/patchable, -1 not on this build (left as it is)
        int done = osd == 0 ? -1 : 0;
        for (int[] m : ms) {
            int insns = m[2] + 16;
            if (u2(insns) == 0x000e) { done++; continue; }
            if (write) p2(insns, 0x000e);
            say("volume: " + methName(m[0]) + protoStr(m[0]) + (write ? " -> return-void" : " patchable"));
        }
        if (osd < 0) say("volume: no AV off OSD call found on this build; left as it is");
        return done == ms.size() ? DONE : PATCHABLE;
    }

    /**
     * The volume step turned off in ccNC Setup while the side-popups step stays on: the Gen5W volume strip stays
     * stock, but the boot AV off OSD that sideosd causes is still skipped (only that edit of the volume mode).
     */
    int avoff(boolean write) {
        if (classDef("Lcom/hkmc/micom/MicomVolumePanel;") < 0) throw new Fail("avoff: not automotive-service (no MicomVolumePanel)");
        int osd = avOffOsd(write);
        if (osd < 0) throw new Fail("avoff: no AV off OSD call found on this build");
        return osd == 1 ? DONE : PATCHABLE;
    }

    /**
     * The system's own "AV off" OSD at boot (ModeManagerService.handleAvOff: Slog "show AV off OSD", then
     * this.showNotification(1000)). It is shown when the right screen answers canShowSSOsd=false, which sideosd
     * makes it do. Found by shape: after that string, "const/16 vX, #1000" then "invoke-virtual-quick {this, vX}";
     * the invoke becomes three nops. Returns 1 if already nops, 0 if patched (or patchable), -1 if not found.
     */
    int avOffOsd(boolean write) {
        int cls = classDef("Lcom/hkmc/micom/ModeManagerService;");
        int str = stringIdx("show AV off OSD");
        if (cls < 0 || str < 0) return -1;
        for (int[] m : methods(cls)) {
            if (!methName(m[0]).equals("handleAvOff") || m[2] == 0) continue;
            int regs = u2(m[2]), ins = u2(m[2] + 2), self = regs - ins, insns = m[2] + 16, n = u4(m[2] + 12);
            for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
                int w0 = u2(insns + pc * 2);
                if ((w0 & 0xff) != 0x1a || u2(insns + pc * 2 + 2) != str) continue;
                for (int q = pc, k = 0; q < n && k < 12; q += width(insns, q, n), k++) {
                    int c = u2(insns + q * 2);
                    if ((c & 0xff) != 0x13 || u2(insns + q * 2 + 2) != 1000) continue;
                    int vx = c >> 8, at = q + 2;
                    if (u2(insns + at * 2) == 0 && u2(insns + at * 2 + 2) == 0 && u2(insns + at * 2 + 4) == 0) return 1;
                    int i0 = u2(insns + at * 2), args = u2(insns + at * 2 + 4);
                    if ((i0 & 0xff) != 0xf8 || (i0 >> 12) != 2 || (args & 0xf) != self || ((args >> 4) & 0xf) != vx) return -1;
                    if (write) { p2(insns + at * 2, 0); p2(insns + at * 2 + 2, 0); p2(insns + at * 2 + 4, 0); }
                    say("volume: ModeManagerService.handleAvOff AV off OSD (showNotification 1000) -> " + (write ? "skipped" : "patchable"));
                    return 0;
                }
                return -1;
            }
        }
        return -1;
    }

    int sideosd(boolean write) {
        List<int[]> ms = new ArrayList<int[]>();
        boolean plain = false;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith("Lcom/mobis/splitscreen/right/")) continue;
            for (int[] m : methods(c)) {
                String n = methName(m[0]);
                if (!(n.equals("canShowSSOsd") || n.equals("canShowSSOsdWithoutVR") || n.equals("canShowSSOsdWithDispOff"))) continue;
                String pr = protoStr(m[0]);
                if (m[2] == 0 || !(pr.equals("()Z") || (n.equals("canShowSSOsd") && pr.equals("(ZZZ)Z")))) continue;
                if (u2(m[2]) < 1 || u4(m[2] + 12) < 2) throw new Fail("sideosd: " + n + " too small to stub");
                if (n.equals("canShowSSOsd") && pr.equals("()Z")) plain = true;
                ms.add(m);
            }
        }
        if (!plain) throw new Fail("sideosd: no canShowSSOsd()Z in this file");
        int view = avOffView(write);   // 1 already, 0 patched/patchable, -1 not on this build (left as it is)
        int done = view == 0 ? -1 : 0;
        for (int[] m : ms) {
            int insns = m[2] + 16;
            if (u2(insns) == 0x0012 && u2(insns + 2) == 0x000f) { done++; continue; }
            if (write) { p2(insns, 0x0012); p2(insns + 2, 0x000f); }
            say("sideosd: " + typeName(methClass(m[0])) + "->" + methName(m[0]) + protoStr(m[0]) + (write ? " -> false" : " patchable"));
        }
        if (view < 0) say("sideosd: no right-screen AV off view call found on this build; left as it is");
        return done == ms.size() ? DONE : PATCHABLE;
    }

    /**
     * The right screen's own "Media off" panel (SplitScreenHome.avOff: log " avOff() AvOff View Osd Show", then
     * nN.f(true) and nN.v() on the SplitScreenViewAvOff view). Found by shape: between that string and the next goto,
     * exactly two calls on that view (invoke-virtual r.f(Z)/r.v(), or their invoke-virtual-quick form); both become three nops, so the panel keeps showing what it showed. Nothing
     * else in avOff changes (the AV off state itself, the radio/media views, the log). Returns 1 if already nops,
     * 0 if patched (or patchable), -1 if the shape isn't there.
     */
    int avOffView(boolean write) {
        int cls = classDef("Lcom/mobis/splitscreen/right/SplitScreenHome;");
        int str = stringIdx(" avOff() AvOff View Osd Show");
        if (cls < 0 || str < 0) return -1;
        for (int[] m : methods(cls)) {
            if (m[2] == 0) continue;
            int insns = m[2] + 16, n = u4(m[2] + 12);
            for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
                int[] cs = constString(insns, pc, n);
                if (cs == null || cs[1] != str) continue;
                List<Integer> calls = new ArrayList<Integer>();
                int nopRuns = 0, run = 0;
                for (int q = pc + cs[2], k = 0; q < n && k < 16; k++) {
                    int w = u2(insns + q * 2), op = w & 0xff;
                    if (w == 0) { run++; q++; continue; }
                    if (run > 0) { if (run == 3) nopRuns++; run = 0; }
                    if (op == 0x28 || op == 0x29 || op == 0x2a || op == 0x0e) break;   // goto / return: end of the branch
                    if (op == 0xf8) calls.add(q);                       // optimised: vtable call
                    else if (op == 0x6e) {                                 // plain: must be SplitScreenViewAvOff.f(Z) / v()
                        int mi = u2(insns + q * 2 + 2);
                        String nm = methName(mi), pr = protoStr(mi);
                        if (typeName(methClass(mi)).equals("Lcom/mobis/splitscreen/right/r;")
                                && ((nm.equals("f") && pr.equals("(Z)V")) || (nm.equals("v") && pr.equals("()V")))) calls.add(q);
                    }
                    q += width(insns, q, n);
                }
                if (calls.isEmpty() && nopRuns == 2) return 1;
                if (calls.size() != 2 || nopRuns != 0) return -1;
                for (int at : calls) {
                    if (write) { p2(insns + at * 2, 0); p2(insns + at * 2 + 2, 0); p2(insns + at * 2 + 4, 0); }
                }
                say("sideosd: SplitScreenHome." + methName(m[0]) + " AV off view (f(true), v()) -> " + (write ? "skipped" : "patchable"));
                return 0;
            }
        }
        return -1;
    }

    static final String CLIMATE_PKG = "com.hkmc.telematics.service.apps.climate";
    static final String[] CLIMATE_TARGETS = {CLIMATE_PKG + ".activities.NewClimateControl", CLIMATE_PKG + ".activities.SeatHeatVentPopup"};

    static final String UM = "Lcom/daudio/av/app/usbmusic/ui/popup/";
    /** string/popup_no_supported_file in HKMC_USBMusic.apk (250818). */
    static final int NO_FILES = 0x7f07005d;

    /*
     * popup/a.show(), one branch per message:
     *     iget[-quick] vA, this, type; const vB, NO_FILES; invoke a(type, string, 1); iget[-quick] vA, this, handler; invoke
     *     sendEmptyMessageDelayed(1, 3000); goto end                                          (2 + 3 + 3 + 2 + 3 units, goto)
     * becomes, in the same room (the goto stays):
     *     invoke-static {this}, a.a(a)h; move-result-object v0; if-eqz v0, +5; invoke-interface {v0}, h.onDismiss(); nop x 4
     * The stock close path (handler, 3 s later) does the same onDismiss, plus clearing a dialog that isn't there.
     */
    int usbfiles(boolean write) {
        int cls = classDef(UM + "a;");
        int acc = methodIdx(UM + "a;", "a", "(" + UM + "a;)" + UM + "h;"), dis = methodIdx(UM + "h;", "onDismiss", "()V");
        if (cls < 0 || acc < 0 || dis < 0) throw new Fail("usbfiles: not the USB Music app this step knows");
        int[] show = null;
        for (int[] m : methods(cls)) if (methName(m[0]).equals("show") && protoStr(m[0]).equals("()V") && m[2] != 0) show = m;
        if (show == null) throw new Fail("usbfiles: no show()");
        int at = show[2] + 16, n = u4(show[2] + 12), self = u2(show[2]) - u2(show[2] + 2), site = -1, done = -1;
        if (self < 1 || self > 15) throw new Fail("usbfiles: register layout");
        int[] neu = {0x1071, acc, self, 0x000c, 0x0038, 5, 0x1072, dis, 0, 0, 0, 0, 0};
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            int w = u2(at + 2 * pc);
            if ((w & 0xff) == 0x14 && pc + 12 <= n && u2(at + 2 * pc + 2) == (NO_FILES & 0xffff) && u2(at + 2 * pc + 4) == NO_FILES >>> 16) {
                if (site >= 0) throw new Fail("usbfiles: the string is used twice");
                site = pc - 2;
            }
            if (w == 0x1071 && pc + 13 < n && u2(at + 2 * pc + 2) == acc && u2(at + 2 * pc + 4) == self) done = pc;
        }
        if (site < 0) {
            if (done >= 0) {
                for (int i = 0; i < neu.length; i++) if (u2(at + 2 * (done + i)) != neu[i]) throw new Fail("usbfiles: partly patched");
                return DONE;
            }
            throw new Fail("usbfiles: message not found");
        }
        if (done >= 0 || site < 0 || site + 13 >= n) throw new Fail("usbfiles: another code shape");
        int i0 = u2(at + 2 * site), iv = u2(at + 2 * (site + 5)), i2 = u2(at + 2 * (site + 8)), se = u2(at + 2 * (site + 10)), go = u2(at + 2 * (site + 13));
        boolean ok = iget(i0, self) && (iv & 0xff) == 0x6e | (iv & 0xff) == 0xf8 && iv >> 12 == 4 && iget(i2, self)
                && ((se & 0xff) == 0x6e || (se & 0xff) == 0xf8) && se >> 12 == 4 && ((go & 0xff) == 0x28 || (go & 0xff) == 0x29);
        if (!ok) throw new Fail("usbfiles: another code shape");
        if (write) for (int i = 0; i < neu.length; i++) p2(at + 2 * (site + i), neu[i]);
        say("usbfiles: popup/a.show @" + site + (write ? " -> no dialog, close step only" : " patchable"));
        return PATCHABLE;
    }

    static final String LB_ACT = "Lcom/hkmc/daudio/app/ev3/service/popup/LowBatteryActivity;";

    /*
     * The EV app's low-battery popup (HKMC_TAppEV3.apk). EV_Service decides when (the car's low-SOC alert level rising to
     * 1 or 2 with the ignition on, not charging, no emergency; a short OSD instead in a call, with the rear camera or in valet
     * mode; over CarPlay it first sends DiPO's setoempopupstatus.ACTIVE, which carPlayLend() removes) and starts LowBatteryActivity from exactly one place:
     *     const-class vC, LowBatteryActivity; invoke-direct {vA, vB, vC}, Intent.<init>(Context, Class)V
     *     ... setFlags, the extras ...;      invoke-virtual {vX, vA}, Context.startActivity(Intent)V
     * becomes (same room, same registers)
     *     const-string vC, "<LB_ACT>";       invoke-direct {vA, vC}, Intent.<init>(String)V
     *     ... unchanged ...;                 invoke-virtual {vX, vA}, Context.sendBroadcast(Intent)V
     * so the intent, with every extra, is a broadcast whose action is the activity's type descriptor: ccNC Home's
     * LowBatteryPopup claims it. On a broadcast its flags 0x30010000 read as FLAG_RECEIVER_FOREGROUND|REPLACE_PENDING.
     * ccNC's popup sends the stock CREATE / DESTROY, so EV_Service tracks it as its own; if nothing answers, 1 s later
     * EV_Service sees "launched but not created" and goes back to idle, as when its popup can't open. The OSD
     * it shows instead in some states (a call, the rear camera) is a notification ccNC Home's listener replaces.
     */
    int lowbattery(boolean write) {
        final String I = "Landroid/content/Intent;", C = "Landroid/content/Context;";
        int tLB = typeIdx(LB_ACT), sLB = stringIdx(LB_ACT);
        if (tLB < 0 || sLB < 0) throw new Fail("lowbattery: not the EV app (no LowBatteryActivity)");
        int mInitCC = methodIdx(I, "<init>", "(" + C + "Ljava/lang/Class;)V"), mInitS = methodIdx(I, "<init>", "(Ljava/lang/String;)V");
        int mStart = methodIdx(C, "startActivity", "(" + I + ")V"), mSend = methodIdx(C, "sendBroadcast", "(" + I + ")V");
        if (mInitS < 0 || mSend < 0 || sLB > 0xffff) throw new Fail("lowbattery: this build has no Intent(String) / sendBroadcast to use; left stock");
        int[] site = null;   // {insns, const pc, init pc, call pc, A, C}
        int found = 0, done = 0;
        for (int c = 0; c < cdefN; c++) {
            for (int[] m : methods(c)) {
                if (m[2] == 0) continue;
                int at = m[2] + 16, n = u4(m[2] + 12);
                for (int pc = 0; pc < n; pc += width(at, pc, n)) {
                    int w = u2(at + 2 * pc), op = w & 0xff;
                    boolean stock = op == 0x1c && u2(at + 2 * pc + 2) == tLB, ours = op == 0x1a && u2(at + 2 * pc + 2) == sLB;
                    if (!stock && !ours) continue;
                    found++;
                    int vc = w >> 8, q = pc + 2;
                    if (vc > 15 || q + 3 > n) throw new Fail("lowbattery: another code shape");
                    int iv = u2(at + 2 * q), mi = u2(at + 2 * q + 2), rg = u2(at + 2 * q + 4), va = rg & 0xf;
                    if (stock ? !(iv == 0x3070 && mi == mInitCC && (rg >> 8 & 0xf) == vc)
                              : !(iv == 0x2070 && mi == mInitS && rg == (va | vc << 4))) throw new Fail("lowbattery: another code shape");
                    int call = -1;
                    for (int r = q + 3, k = 0; r < n && k < 80; r += width(at, r, n), k++) {
                        int x = u2(at + 2 * r), xo = x & 0xff;
                        if (xo == 0x0e || xo == 0x0f || xo == 0x10 || xo == 0x11 || xo == 0x27) break;   // return* / throw
                        if (x == 0x206e && u2(at + 2 * r + 2) == (stock ? mStart : mSend) && (u2(at + 2 * r + 4) >> 4 & 0xf) == va) { call = r; break; }
                    }
                    if (call < 0) throw new Fail("lowbattery: no " + (stock ? "startActivity" : "sendBroadcast") + " of that intent");
                    if (ours) { done++; continue; }
                    site = new int[] {at, pc, q, call, va, vc};
                    say("lowbattery: " + typeName(u4(cdefOff + c * 32)) + "->" + methName(m[0]) + protoStr(m[0]) + " @" + pc);
                }
            }
        }
        if (found == 0) throw new Fail("lowbattery: no launch of LowBatteryActivity found");
        if (found > 1) throw new Fail("lowbattery: " + found + " launch sites; left stock");
        int[] cp = carPlayLend();   // {offset of the call, 1 if already nops}
        if (cp == null) throw new Fail("lowbattery: the CarPlay hand-over call isn't where it should be; left stock");
        if (done == 1 && cp[1] == 1) return DONE;
        if (done == 1 || cp[1] == 1) throw new Fail("lowbattery: partly patched; left as it is");
        if (write) {
            p2(cp[0], 0); p2(cp[0] + 2, 0); p2(cp[0] + 4, 0);
            int at = site[0];
            p2(at + 2 * site[1], 0x1a | site[5] << 8); p2(at + 2 * site[1] + 2, sLB);
            p2(at + 2 * site[2], 0x2070); p2(at + 2 * site[2] + 2, mInitS); p2(at + 2 * site[2] + 4, site[4] | site[5] << 4);
            p2(at + 2 * site[3] + 2, mSend);
        }
        say("lowbattery: popup launch -> broadcast for ccNC Home, CarPlay keeps its screen" + (write ? "" : " (patchable)"));
        return PATCHABLE;
    }

    /*
     * Over CarPlay, EV_Service's low-battery branch first asks CarPlay to give up its screen (log " CarPlayForeGroundActivated
     * TRUE ", then invoke-direct {this} of the one-line method that broadcasts DIPO_ACTIVE). ccNC draws its popup as an
     * overlay over CarPlay, as ccNC Climate's seat popup does, so that call becomes three nops and CarPlay never lends
     * its screen. Only in the method that also logs " send BatteryWarningMessage To OSD " (the EV app's other two popups
     * keep theirs). Returns {file offset of the call, 1 if it is already nops}, or null when the shape isn't there.
     */
    int[] carPlayLend() {
        int sOsd = stringIdx(" send BatteryWarningMessage To OSD "), sCp = stringIdx(" CarPlayForeGroundActivated TRUE "), sAct = stringIdx(DIPO_ACTIVE);
        if (sOsd < 0 || sCp < 0 || sAct < 0) return null;
        int[] hit = null;
        for (int c = 0; c < cdefN; c++) {
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !refsString(m, sOsd) || !refsString(m, sCp)) continue;
                int at = m[2] + 16, n = u4(m[2] + 12), self = u2(m[2]) - u2(m[2] + 2);
                for (int pc = 0; pc < n; pc += width(at, pc, n)) {
                    int[] cs = constString(at, pc, n);
                    if (cs == null || cs[1] != sCp) continue;
                    int q = pc + cs[2];
                    if (q + 6 > n) return null;                                 // log + invoke-direct must fit in the method
                    int lg = u2(at + 2 * q);                                    // invoke-static {vX}, log(String)
                    if (lg != (0x1071 | 0) || (u2(at + 2 * q + 4) & 0xf) != cs[0]) return null;
                    q += 3;
                    int w0 = u2(at + 2 * q), mi = u2(at + 2 * q + 2), w2 = u2(at + 2 * q + 4);
                    if (w0 == 0 && mi == 0 && w2 == 0) { if (hit != null) return null; hit = new int[] {at + 2 * q, 1}; continue; }
                    if (w0 != 0x1070 || (w2 & 0xf) != self || !sendsActive(mi, sAct)) return null;
                    if (hit != null) return null;
                    hit = new int[] {at + 2 * q, 0};
                }
            }
        }
        return hit;
    }

    /* The method mi is defined here and its code references the string sAct (EV_Service's DIPO_ACTIVE sender). */
    boolean sendsActive(int mi, int sAct) {
        int cls = -1;
        for (int c = 0; c < cdefN; c++) if (u4(cdefOff + c * 32) == methClass(mi)) cls = c;
        if (cls < 0) return false;
        for (int[] m : methods(cls)) if (m[0] == mi && m[2] != 0) return refsString(m, sAct);
        return false;
    }

    static boolean iget(int w, int self) { return ((w & 0xff) == 0xf4 || (w & 0xff) == 0x54) && w >> 12 == self; }

    int climate(boolean write) {
        int tIntent = typeIdx("Landroid/content/Intent;");
        int sPkg = stringIdx(CLIMATE_PKG);
        if (tIntent < 0 || sPkg < 0) throw new Fail("climate: not the climate app (no Intent type / package string)");
        int[] sCls = new int[CLIMATE_TARGETS.length];
        for (int i = 0; i < sCls.length; i++) sCls[i] = stringIdx(CLIMATE_TARGETS[i]);
        int mInit0 = methodIdx("Landroid/content/Intent;", "<init>", "()V");
        int mInitS = methodIdx("Landroid/content/Intent;", "<init>", "(Ljava/lang/String;)V");
        int mSetCls = methodIdx("Landroid/content/Intent;", "setClassName", "(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;");
        if (mInitS < 0) throw new Fail("climate: this build never calls new Intent(String); can't rewrite in place (use the dex-engine draft)");
        int todo = 0, done = 0;
        int[] seen = new int[sCls.length];
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith("Lcom/hkmc/telematics/service/apps/climate/")) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0) continue;
                int insns = m[2] + 16, n = u4(m[2] + 12);
                for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
                    int r = launchSite(insns, pc, n, tIntent, sPkg, sCls, mInit0, mInitS, mSetCls);
                    if (r < 0) continue;
                    int k = r & 0xff;
                    seen[k]++;
                    if ((r & 0x100) != 0) { done++; continue; }
                    todo++;
                    if (write) rewrite(insns, pc, mInitS);
                    say("climate: " + typeName(u4(cdefOff + c * 32)) + "->" + methName(m[0]) + protoStr(m[0]) + " @" + pc
                            + " " + CLIMATE_TARGETS[k].substring(CLIMATE_PKG.length() + 1) + (write ? " -> implicit" : " patchable"));
                }
            }
        }
        if (todo + done == 0) throw new Fail("climate: no explicit launch of NewClimateControl/SeatHeatVentPopup found");
        // Both launchers or none: one alone would leave one button on the stock screen.
        for (int k = 0; k < seen.length; k++)
            if (seen[k] == 0) throw new Fail("climate: no launch of " + CLIMATE_TARGETS[k] + " found; left stock");
        todo += climateSeat(write, sCls[1]);
        return todo == 0 ? DONE : PATCHABLE;
    }

    static final String DIPO_ACTIVE = "com.daudio.app.dipo.setoempopupstatus.ACTIVE";

    /*
     * The seat key over CarPlay. Stock: np() tells CarPlay a car popup is opening (it gives up its screen and starts Home),
     * 100 ms later mD() starts the popup; Home's start could drop ccNC's. Patched, both or neither (else the launch stays):
     *     mD:  const/high16 vF, 0x54010000 -> 0x10000000 (FLAG_RECEIVER_FOREGROUND); startActivity -> np's sendBroadcast
     *     np:  return-void at its start
     * so the intent mD built reaches ccNC Climate's SeatKeyReceiver, which draws its overlay over CarPlay. Both methods end in
     * "iget-object[-quick] vB, this, ctx; invoke {vB, vA}; return-void" with the same field. Returns the edits still to do.
     */
    int climateSeat(boolean write, int sSeat) {
        int sAct = stringIdx(DIPO_ACTIVE);
        int[] np = null, md = null;
        for (int c = 0; sAct >= 0 && c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).equals("Lcom/hkmc/telematics/service/apps/climate/ClimateManager;")) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !protoStr(m[0]).equals("()V")) continue;
                if (refsString(m, sAct)) { if (np != null) { say("climate: seat key left as a launch (two CarPlay messages)"); return 0; } np = m; }
                if (refsString(m, sSeat)) { if (md != null) { say("climate: seat key left as a launch (two launchers)"); return 0; } md = m; }
            }
        }
        int a = np == null ? -1 : tail(np), b = md == null ? -1 : tail(md);
        if (a < 0 || b < 0 || (u2(a) & 0xfff) != (u2(b) & 0xfff) || u2(a + 2) != u2(b + 2) || u2(a + 4) != u2(b + 4) || u2(a + 8) != u2(b + 8)) {
            say("climate: seat key left as a launch (another code shape)");
            return 0;
        }
        int at = md[2] + 16, n = u4(md[2] + 12), fl = -1, s = np[2] + 16, sn = u4(np[2] + 12);
        boolean off = u2(s) == 0x000e && u2(s + 2) == 0;
        int[] first = off ? null : constString(s, 0, sn);
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            int w = u2(at + 2 * pc), v = u2(at + 2 * pc + 2);
            if ((w & 0xff) == 0x15 && (v == 0x5401 || v == 0x1000)) { if (fl >= 0) return 0; fl = at + 2 * pc + 2; }
        }
        if (fl < 0 || !off && (first == null || first[2] != 2)) { say("climate: seat key left as a launch (flags or log line not found)"); return 0; }
        boolean flags = u2(fl) == 0x1000, call = u2(a + 6) == u2(b + 6);
        if (off && flags && call) return 0;
        if (off || flags || call) throw new Fail("climate: the seat key is partly patched; left as it is");
        if (write) { p2(fl, 0x1000); p2(b + 6, u2(a + 6)); p2(s, 0x000e); p2(s + 2, 0x0000); }
        say("climate: seat key -> broadcast, CarPlay keeps its screen" + (write ? "" : " (patchable)"));
        return 1;
    }

    /* File offset of "iget-object[-quick]; invoke-virtual[-quick] {2 regs}; return-void" at the end of method m, else -1. */
    int tail(int[] m) {
        int at = m[2] + 16, n = u4(m[2] + 12), q = n - 6;
        if (q < 0 || u2(m[2] + 6) != 0 || u2(at + 2 * (n - 1)) != 0x000e) return -1;
        int ig = u2(at + 2 * q), iv = u2(at + 2 * (q + 2));
        if ((ig & 0xff) != 0x54 && (ig & 0xff) != 0xf4 || iv != 0x206e && iv != 0x20f8 || ig >> 12 != u2(m[2]) - u2(m[2] + 2)) return -1;   // of this
        return at + 2 * q;
    }

    /* index of the matched target | 0x100 when the site is already rewritten; -1 no match */
    int launchSite(int at, int pc, int n, int tIntent, int sPkg, int[] sCls, int mInit0, int mInitS, int mSetCls) {
        if (pc + 13 > n) return -1;
        int w0 = u2(at + 2 * pc);
        if ((w0 & 0xff) != 0x22 || u2(at + 2 * pc + 2) != tIntent) return -1;
        int A = w0 >> 8;
        if (A > 15) return -1;
        int q = pc + 2;
        // stock: invoke-direct {vA}, Intent.<init>()V
        if (u2(at + 2 * q) == 0x1070 && u2(at + 2 * q + 2) == mInit0 && (u2(at + 2 * q + 4) & 0xf) == A) {
            q += 3;
            int[] s1 = constString(at, q, n); if (s1 == null || s1[1] != sPkg) return -1; int B = s1[0]; q += s1[2];
            int[] s2 = constString(at, q, n); if (s2 == null) return -1; int C = s2[0]; q += s2[2];
            int k = idxOf(sCls, s2[1]); if (k < 0 || B > 15 || C > 15) return -1;
            int iv = u2(at + 2 * q), op = iv & 0xff, regs = u2(at + 2 * q + 4);
            if (iv >> 12 != 3 || regs != (A | B << 4 | C << 8)) return -1;
            if (op == 0x6e) { if (u2(at + 2 * q + 2) != mSetCls) return -1; }
            else if (op != 0xf8) return -1;                       // invoke-virtual-quick: vtable index of setClassName on this framework
            q += 3;
            if (u2(at + 2 * q) != (0x0c | A << 8)) return -1;       // move-result-object vA
            return k;
        }
        // already rewritten: const-string vB pkg; const-string vC cls; invoke-direct {vA, vC} <init>(String); nops
        int[] s1 = constString(at, q, n); if (s1 == null || s1[1] != sPkg) return -1; q += s1[2];
        int[] s2 = constString(at, q, n); if (s2 == null) return -1; int C = s2[0]; q += s2[2];
        int k = idxOf(sCls, s2[1]); if (k < 0) return -1;
        if (u2(at + 2 * q) != 0x2070 || u2(at + 2 * q + 2) != mInitS || u2(at + 2 * q + 4) != (A | C << 4)) return -1;
        return k | 0x100;
    }

    void rewrite(int at, int pc, int mInitS) {
        int A = u2(at + 2 * pc) >> 8;
        int q = pc + 2;
        int len = 2 + 3;
        int[] s1 = constString(at, q + 3, Integer.MAX_VALUE);
        int[] s2 = constString(at, q + 3 + s1[2], Integer.MAX_VALUE);
        len += s1[2] + s2[2] + 3 + 1;
        int[] u = new int[len - 2];
        int o = 0;
        for (int i = 0; i < s1[2]; i++) u[o++] = u2(at + 2 * (q + 3 + i));
        for (int i = 0; i < s2[2]; i++) u[o++] = u2(at + 2 * (q + 3 + s1[2] + i));
        u[o++] = 0x2070; u[o++] = mInitS; u[o++] = A | s2[0] << 4;
        while (o < u.length) u[o++] = 0x0000;                        // nop
        for (int i = 0; i < u.length; i++) p2(at + 2 * (q + i), u[i]);
    }

    /* {register, string idx, width} for const-string / const-string/jumbo at unit q, else null */
    int[] constString(int at, int q, int n) {
        if (q + 2 > n) return null;
        int w = u2(at + 2 * q);
        if ((w & 0xff) == 0x1a) return new int[] {w >> 8, u2(at + 2 * q + 2), 2};
        if ((w & 0xff) == 0x1b && q + 3 <= n) return new int[] {w >> 8, u2(at + 2 * q + 2) | u2(at + 2 * q + 4) << 16, 3};
        return null;
    }

    static int idxOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v && v >= 0) return i;
        return -1;
    }

    // ---------------------------------------------------------------- consent (SystemUI start-up profile screen)

    static final String CS_PKG = "Lcom/android/systemui/consentscreen/";
    static final int TYPE_CONSENT = 2033, TYPE_SYSTEM_ALERT = 2003, MSG_GATED = 4, MSG_ENABLE = 2;
    /** Outside the screen's packed-switch (1..10): only the reveal timer sends it. */
    static final int MSG_REVEAL = -1;
    /** From init() (about 11 s after power-on) to the stock screen showing itself, unless confirmed first. ccNC's
     *  chooser opens about 3 s after init() and is drawn above it by then, so the reveal is only ever seen when the
     *  chooser isn't there. */
    static final int REVEAL_MS = 12000;

    /**
     * SystemUI's ConsentScreen (the agreement, the three profiles and Done at start-up). After this:
     *   - its window is TYPE_SYSTEM_ALERT (policy layer 17) instead of the car's type 2033 (layer 18), so an app's
     *     system-alert window added later (ccNC Profile's start-up chooser) is drawn above it. The rear camera's
     *     windows (type 2035, layer 20) stay above both. Without the chooser the stock screen shows and works.
     *   - HIDE_CONSENT_SCREEN no longer calls confirm() directly: it sends the screen's own handler message 4, and
     *     message 4 confirms only if the method the stock 10 s timer asks ("mScreenEnabled : ..", here: the gate)
     *     says yes at that moment: screen enabled, no early camera, no reverse, power on or a call, ACC state 0,
     *     no language dialog, no update view, no valet, profile known. Otherwise nothing happens.
     *   - message 1 (the stock timer, and the firmware-update path) calls confirm() as before; only its debug log
     *     line is gone, because the gate sits in those 7 code units.
     * Everything is found by strings and shape. All three edits must be in the stock shape (-> patch) or all in
     * the patched shape (-> done); anything else leaves the file alone.
     */
    int consent(boolean write) {
        try {
            return consent0(write);
        } catch (Fail f) {
            throw f;
        } catch (RuntimeException e) {       // an index ran off a method: not the layout this was written for
            throw new Fail("consent: unexpected code layout (" + e + "); left stock");
        }
    }

    private int consent0(boolean write) {
        int sGate = stringIdx("mScreenEnabled : "), sClose = stringIdx("handleMessage : MSG_CLOSE_CONSENT");
        int sHide = stringIdx("com.mobis.intent.action.HIDE_CONSENT_SCREEN"), sTitle = stringIdx("ConsentScreen");
        int sConfirm = stringIdx("confirm() : ConsentScreen is going to close");
        if (sGate < 0 || sClose < 0 || sHide < 0 || sTitle < 0 || sConfirm < 0) throw new Fail("consent: not SystemUI's consent screen (strings missing)");

        // the screen's class and its gate: the one ()Z method that logs "mScreenEnabled : "
        int cls = -1, mGate = -1;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith(CS_PKG)) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !protoStr(m[0]).equals("()Z") || !refsString(m, sGate)) continue;
                if (mGate >= 0) throw new Fail("consent: more than one gate method");
                cls = c; mGate = m[0];
            }
        }
        if (mGate < 0) throw new Fail("consent: no gate method (\"mScreenEnabled : \")");
        String E = typeName(u4(cdefOff + cls * 32));

        // confirm(): the ()V method of that class that logs "confirm() : ConsentScreen is going to close"
        int mConfirm = -1;
        int[] handle = null, params = null;
        int mSendAcc = -1, mConfirmAcc = -1;
        for (int[] m : methods(cls)) {
            if (m[2] == 0) continue;
            String n = methName(m[0]), pr = protoStr(m[0]);
            if (pr.equals("()V") && refsString(m, sConfirm)) { if (mConfirm >= 0) throw new Fail("consent: two confirm methods"); mConfirm = m[0]; }
            if (n.equals("handleMessage") && pr.equals("(Landroid/os/Message;)Z")) handle = m;
            if (pr.equals("()Landroid/view/WindowManager$LayoutParams;") && refsString(m, sTitle)) { if (params != null) throw new Fail("consent: two window-params methods"); params = m; }
        }
        if (mConfirm < 0 || handle == null || params == null) throw new Fail("consent: confirm / handleMessage / window params not found");
        // the two static bridges other classes use: X(E)V = { confirm() } and Y(E,I)V = { sendEmptyMessage(I) }
        for (int[] m : methods(cls)) {
            if (m[2] == 0 || (m[1] & 0x8) == 0 || u4(m[2] + 12) != 4) continue;
            int in = m[2] + 16;
            String pr = protoStr(m[0]);
            if (pr.equals("(" + E + ")V") && u2(in) == 0x1070 && u2(in + 2) == mConfirm && u2(in + 4) == 0 && u2(in + 6) == 0x000e) {
                if (mConfirmAcc >= 0) throw new Fail("consent: two confirm bridges"); mConfirmAcc = m[0];
            }
            if (pr.equals("(" + E + "I)V") && u2(in) == 0x2070 && u2(in + 4) == 0x0010 && u2(in + 6) == 0x000e) {
                int t = u2(in + 2);
                if (typeName(methClass(t)).equals(E) && methName(t).equals("sendEmptyMessage") && protoStr(t).equals("(I)V")) {
                    if (mSendAcc >= 0) throw new Fail("consent: two sendEmptyMessage bridges"); mSendAcc = m[0];
                }
            }
        }
        if (mConfirmAcc < 0 || mSendAcc < 0) throw new Fail("consent: confirm / sendEmptyMessage bridge not found");

        int[] type = consentType(params);                       // {offset of the value unit, state}
        int[] gate = consentGate(handle, mGate, mConfirm, sClose);   // {T (old case 1), S (switch), payload, R, this, ret, state}
        int[] hide = consentHide(E, sHide, mConfirmAcc, mSendAcc);   // {offset of the first changed unit, object reg, spare reg, state}

        // the screen kept out of sight (see consentInvisible): View.setVisibility(I)V and the delayed-message helper
        int mSetVis = methodIdx("Landroid/view/View;", "setVisibility", "(I)V");
        int mEwm = methodIdx("Landroid/view/ExtendedWindowManager;", "<init>", "(Landroid/content/Context;)V");
        int sAddView = stringIdx("ConsentScreen addView Timing"), sListen = stringIdx("registerEnableScreenListener");
        int sEnable = stringIdx("handleMessage : MSG_ENABLE_CONSENTSCREEN"), sQueue = stringIdx("sendEmptyMessageDelayed - Message queueing failure : ");
        if (mSetVis < 0 || mEwm < 0 || sAddView < 0 || sListen < 0 || sEnable < 0 || sQueue < 0)
            throw new Fail("consent: a reference the hidden screen needs is missing (setVisibility, ExtendedWindowManager, log strings)");
        int mPost = -1;
        for (int[] m : methods(cls)) {
            if (m[2] == 0 || (m[1] & 0x8) != 0 || !protoStr(m[0]).equals("(IJ)V") || !refsString(m, sQueue)) continue;
            if (mPost >= 0) throw new Fail("consent: two delayed-message helpers"); mPost = m[0];
        }
        if (mPost < 0) throw new Fail("consent: no delayed-message helper (\"sendEmptyMessageDelayed - ..\")");
        int[] inv = consentInvisible(cls, params[0], mSetVis, sAddView);          // {site, A, B, pt op, pt CCCC, this, state, init code_off}
        int[] post = consentPost(inv[7], mEwm, mPost, sListen);                  // {site, I, W, this, state}
        int[] rev = consentReveal(handle, gate[0], gate[1], gate[2], inv[3], inv[4], mSetVis, sEnable);   // {stub T2, A, R, ret, this, state}

        int st = type[1] + gate[6] + hide[3] + inv[6] + post[4] + (rev[5] == 0 ? 0 : 1);   // each 0 stock, 1 patched
        if (st == 6 && rev[5] == 1) return DONE;
        if (st == 6) {                                               // our own first version: only the reveal stub is replaced
            if (write) writeReveal(handle, gate, inv, rev, mSetVis);
            say("consent: " + E + " has ccNC's first version of the reveal (no null check)" + (write ? "; repaired" : ", repairable"));
            return PATCHABLE;
        }
        if (st != 0) throw new Fail("consent: partly patched file (type " + type[1] + ", gate " + gate[6] + ", hide " + hide[3]
                + ", invisible " + inv[6] + ", reveal timer " + post[4] + ", reveal " + rev[5] + "); left as it is");
        if (write) {
            p2(type[0], TYPE_SYSTEM_ALERT);
            int at = handle[2] + 16, T = gate[0], S = gate[1], pl = gate[2], R = gate[3];
            p2(at + 2 * T, 0x1070); p2(at + 2 * (T + 1), mGate); p2(at + 2 * (T + 2), gate[4]);   // invoke-direct {this}, gate()Z
            p2(at + 2 * (T + 3), 0x0a | R << 8);                                                  // move-result vR
            p2(at + 2 * (T + 4), 0x38 | R << 8); p2(at + 2 * (T + 5), (gate[5] - (T + 4)) & 0xffff);  // if-eqz vR, <return vR>
            p2(at + 2 * (T + 6), 0x12 | R << 8);                                                  // const/4 vR, 0
            p4(at + 2 * pl + 8, T + 7 - S);                                                       // message 1 -> confirm()
            p4(at + 2 * pl + 8 + 4 * (MSG_GATED - 1), T - S);                                     // message 4 -> gate, then confirm()
            int h = hide[0];
            p2(h, 0x12 | hide[2] << 8 | MSG_GATED << 12);                                         // const/4 vK, 4
            p2(h + 2, 0x2071); p2(h + 4, mSendAcc); p2(h + 6, hide[1] | hide[2] << 4);            // invoke-static {vO, vK}, Y(E,I)V
            p2(h + 8, 0x000e);                                                                    // return-void
            // init(): the screen's root view starts INVISIBLE (its window is added, works and takes no taps)
            int v = inv[0], A = inv[1], B = inv[2];
            p2(v, inv[3] | A << 8 | inv[5] << 12); p2(v + 2, inv[4]);                             // iget-object[-quick] vA, this, root
            p2(v + 4, 0x12 | B << 8 | 4 << 12);                                                   // const/4 vB, 4 (View.INVISIBLE)
            p2(v + 6, 0x206e); p2(v + 8, mSetVis); p2(v + 10, A | B << 4);                        // invoke-virtual {vA, vB}, setVisibility
            p2(v + 12, 0x0000);                                                                   // nop
            // init(): message MSG_REVEAL in REVEAL_MS (the stock screen's own delayed-message helper)
            int q = post[0], I = post[1], W = post[2];
            p2(q, 0x12 | I << 8 | (MSG_REVEAL & 0xf) << 12);                                      // const/4 vI, MSG_REVEAL
            p2(q + 2, 0x16 | W << 8); p2(q + 4, REVEAL_MS);                                       // const-wide/16 vW, REVEAL_MS
            p2(q + 6, 0x4070); p2(q + 8, mPost); p2(q + 10, post[3] | I << 4 | W << 8 | (W + 1) << 12);   // invoke-direct {this, vI, vW, vW+1}
            p2(q + 12, 0x0000);                                                                   // nop
            writeReveal(handle, gate, inv, rev, mSetVis);
        }
        say("consent: " + E + " window type " + TYPE_CONSENT + " -> " + TYPE_SYSTEM_ALERT + (write ? "" : " patchable"));
        say("consent: handleMessage: message " + MSG_GATED + " = if (" + methName(mGate) + "()) " + methName(mConfirm) + "(); message 1 unchanged" + (write ? "" : " (patchable)"));
        say("consent: HIDE_CONSENT_SCREEN -> message " + MSG_GATED + " instead of " + methName(mConfirm) + "()" + (write ? "" : " (patchable)"));
        say("consent: the screen's root view starts invisible; message " + MSG_REVEAL + " shows it again after " + REVEAL_MS + " ms" + (write ? "" : " (patchable)"));
        return PATCHABLE;
    }

    /* handleMessage: any message outside the switch (only MSG_REVEAL is sent) -> show the root view if there is one (see consentReveal). */
    private void writeReveal(int[] handle, int[] gate, int[] inv, int[] rev, int mSetVis) {
        int at = handle[2] + 16, T2 = rev[0], A = rev[1], R = rev[2], ret = rev[3], S = gate[1], D = S + 3, q = T2 - 1;
        p2(at + 2 * (T2 - 2), 0x28 | 12 << 8);                                                   // message 1: goto T2+10 (move vR, vK; goto <return vR>)
        p2(at + 2 * q, inv[3] | A << 8 | rev[4] << 12); p2(at + 2 * (q + 1), inv[4]);             // iget-object[-quick] vA, this, root
        p2(at + 2 * (q + 2), 0x38 | A << 8); p2(at + 2 * (q + 3), (ret - (q + 2)) & 0xffff);      // if-eqz vA, <return vR>
        p2(at + 2 * (q + 4), 0x206e); p2(at + 2 * (q + 5), mSetVis); p2(at + 2 * (q + 6), A | R << 4);   // invoke-virtual {vA, vR}, setVisibility
        p2(at + 2 * (q + 7), 0x28 | ((ret - (q + 7)) & 0xff) << 8);                              // goto <return vR>
        p4(at + 2 * gate[2] + 8 + 4 * (MSG_ENABLE - 1), T2 + 7 - S);                              // message 2 -> after the stub
        p2(at + 2 * D, 0x28 | ((q - D) & 0xff) << 8);                                            // the switch's default -> the stub
    }

    boolean refsString(int[] m, int str) {
        int insns = m[2] + 16, n = u4(m[2] + 12);
        for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
            int[] cs = constString(insns, pc, n);
            if (cs != null && cs[1] == str) return true;
        }
        return false;
    }

    /* The main window's type: "const/16 vX, #type" feeding invoke-direct/range {v0..v7} LayoutParams.<init>(IIIIIII)V as its 5th int. */
    int[] consentType(int[] m) {
        int insns = m[2] + 16, n = u4(m[2] + 12), found = -1, state = -1;
        for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
            int w = u2(insns + pc * 2);
            if ((w & 0xff) != 0x76 || (w >> 8) != 8) continue;
            int t = u2(insns + pc * 2 + 2), first = u2(insns + pc * 2 + 4);
            if (!typeName(methClass(t)).equals("Landroid/view/WindowManager$LayoutParams;") || !methName(t).equals("<init>") || !protoStr(t).equals("(IIIIIII)V")) continue;
            int reg = first + 5, at = -1;                         // this, w, h, x, y, type
            for (int q = 0; q < pc; q += width(insns, q, n)) {     // the last "const/16 vReg" before the call
                int c = u2(insns + q * 2);
                if ((c & 0xff) == 0x13 && (c >> 8) == reg) at = q;
            }
            if (at < 0 || found >= 0) throw new Fail("consent: window type constant not found (or two windows)");
            int v = u2(insns + at * 2 + 2);
            if (v != TYPE_CONSENT && v != TYPE_SYSTEM_ALERT) throw new Fail("consent: window type is " + v + ", not " + TYPE_CONSENT);
            found = insns + at * 2 + 2; state = v == TYPE_SYSTEM_ALERT ? 1 : 0;
        }
        if (found < 0) throw new Fail("consent: no LayoutParams(w, h, x, y, type, flags, format) call");
        return new int[] {found, state};
    }

    /*
     * handleMessage's packed-switch (first key 1). Stock: key 4 has no case (falls to the instruction after the
     * switch) and key 1 is
     *     T:    const-string vR, tag; const-string vB, "handleMessage : MSG_CLOSE_CONSENT"; invoke-static {vR, vB}, log   (7 units)
     *     T+7:  invoke-direct {this}, confirm()V
     *     T+10: move vR, vTrue; goto <return vR>
     * Patched: key 4 -> T, key 1 -> T+7, and T is
     *     invoke-direct {this}, gate()Z; move-result vR; if-eqz vR, <return vR>; const/4 vR, 0                           (7 units)
     * vR is 0 again at T+7, where stock held the tag string in it; it is overwritten by the move at T+10 either way.
     */
    int[] consentGate(int[] m, int mGate, int mConfirm, int sClose) {
        int insns = m[2] + 16, n = u4(m[2] + 12), self = u2(m[2]) - u2(m[2] + 2), S = -1;
        if (u2(m[2] + 6) != 0) throw new Fail("consent: handleMessage has try blocks");
        for (int pc = 0; pc < n; pc += width(insns, pc, n)) if ((u2(insns + pc * 2) & 0xff) == 0x2b) { S = pc; break; }
        if (S < 0) throw new Fail("consent: handleMessage has no packed-switch");
        int pl = S + (u2(insns + S * 2 + 2) | u2(insns + S * 2 + 4) << 16);
        if (pl < 0 || pl + 4 > n || u2(insns + pl * 2) != 0x0100 || u2(insns + pl * 2 + 2) < MSG_GATED || u4(insns + pl * 2 + 4) != 1)
            throw new Fail("consent: handleMessage's switch doesn't start at message 1");
        int t1 = S + u4(insns + pl * 2 + 8), t4 = S + u4(insns + pl * 2 + 8 + 4 * (MSG_GATED - 1));
        boolean patched = t1 == t4 + 7;
        int T = patched ? t4 : t1;
        if (T < 0 || T + 12 > n) throw new Fail("consent: message 1's case is out of range");
        if (!patched && t4 != S + 3) throw new Fail("consent: message " + MSG_GATED + " already has a case");
        // T+7: invoke-direct {this}, confirm; move vR, vX; goto <return vR>
        if (u2(insns + (T + 7) * 2) != 0x1070 || u2(insns + (T + 8) * 2) != mConfirm || u2(insns + (T + 9) * 2) != self || self > 15)
            throw new Fail("consent: message 1 doesn't call confirm() where expected");
        // (edit 6 replaces that move with a goto to message 2's identical "move vR, vX; goto <return vR>")
        int tail = T + 10, tw = u2(insns + tail * 2);
        if ((tw & 0xff) == 0x28) tail += (byte) (tw >> 8);
        if (tail < 0 || tail + 2 > n) throw new Fail("consent: message 1's end is out of range");
        int mv = u2(insns + tail * 2), gt = u2(insns + (tail + 1) * 2);
        if ((mv & 0xff) != 0x01 || (gt & 0xff) != 0x28) throw new Fail("consent: message 1 doesn't end with move + goto");
        int R = (mv >> 8) & 0xf, ret = tail + 1 + (byte) (gt >> 8);
        if (ret < 0 || ret >= n || u2(insns + ret * 2) != (0x0f | R << 8)) throw new Fail("consent: message 1 doesn't end at 'return vR'");
        if (R == self || R >= self) throw new Fail("consent: result register is a parameter");
        if (patched) {
            if (u2(insns + T * 2) != 0x1070 || u2(insns + (T + 1) * 2) != mGate || u2(insns + (T + 2) * 2) != self
                    || u2(insns + (T + 3) * 2) != (0x0a | R << 8) || u2(insns + (T + 4) * 2) != (0x38 | R << 8)
                    || (short) u2(insns + (T + 5) * 2) != ret - (T + 4) || u2(insns + (T + 6) * 2) != (0x12 | R << 8))
                throw new Fail("consent: message " + MSG_GATED + " has a case that isn't ours");
            return new int[] {T, S, pl, R, self, ret, 1};
        }
        int[] s1 = constString(insns, T, n), s2 = constString(insns, T + 2, n);
        int lg = u2(insns + (T + 4) * 2);
        if (s1 == null || s2 == null || s1[2] != 2 || s2[2] != 2 || s2[1] != sClose || s1[0] != R || s2[0] > 15
                || lg != 0x2071 || u2(insns + (T + 6) * 2) != (s1[0] | s2[0] << 4))
            throw new Fail("consent: message 1 doesn't start with its log line");
        if (ret - (T + 4) < -32768 || ret - (T + 4) > 32767) throw new Fail("consent: return is too far");
        // nothing else may jump into the 7 units that change (T+1 .. T+6): every case target must be outside them
        for (int i = 0, cnt = u2(insns + pl * 2 + 2); i < cnt; i++) {
            int t = S + u4(insns + pl * 2 + 8 + 4 * i);
            if (t > T && t < T + 7) throw new Fail("consent: another case jumps into message 1's log line");
        }
        return new int[] {T, S, pl, R, self, ret, 0};
    }

    /*
     * The receiver's HIDE_CONSENT_SCREEN branch. Stock (after the string compare and its if-eqz):
     *     iget-object[-quick] vO, this, screen; invoke-static {vO}, X(E)V; goto/16 <return-void>          (2 + 3 + 2)
     * Patched:
     *     iget-object[-quick] vO, this, screen; const/4 vK, 4; invoke-static {vO, vK}, Y(E,I)V; return-void  (2 + 1 + 3 + 1)
     */
    int[] consentHide(String E, int sHide, int mConfirmAcc, int mSendAcc) {
        int[] out = null;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith(CS_PKG)) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0) continue;
                int insns = m[2] + 16, n = u4(m[2] + 12);
                for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
                    int[] cs = constString(insns, pc, n);
                    if (cs == null || cs[1] != sHide) continue;
                    int q = pc + cs[2];
                    int cmp = u2(insns + q * 2) & 0xff;
                    if (cmp != 0xee && cmp != 0x6e && cmp != 0xf8) continue;       // equals(): inline, virtual or quick (the intent filter's addAction isn't followed by a move-result)
                    q += 3;
                    if ((u2(insns + q * 2) & 0xff) != 0x0a) continue;              // move-result
                    int res = u2(insns + q * 2) >> 8;
                    q += 1;
                    if (u2(insns + q * 2) != (0x38 | res << 8)) continue;          // if-eqz
                    q += 2;
                    if (out != null) throw new Fail("consent: HIDE_CONSENT_SCREEN is handled in two places");
                    if (!methName(m[0]).equals("onReceive") || !protoStr(m[0]).equals("(Landroid/content/Context;Landroid/content/Intent;)V") || u2(m[2] + 6) != 0)
                        throw new Fail("consent: HIDE_CONSENT_SCREEN isn't handled in a plain onReceive");
                    int ig = u2(insns + q * 2), op = ig & 0xff, self = u2(m[2]) - u2(m[2] + 2), locals = self;
                    if ((op != 0xf4 && op != 0x54) || ((ig >> 12) & 0xf) != self || q + 7 > n) throw new Fail("consent: HIDE branch doesn't load the screen first");
                    int O = (ig >> 8) & 0xf, K = O == 1 ? 2 : 1;
                    if (locals <= K || O >= locals || u2(m[2] + 4) < 2) throw new Fail("consent: no spare register / outgoing slots in onReceive");
                    int a = insns + (q + 2) * 2;
                    if (u2(a) == 0x1071 && u2(a + 2) == mConfirmAcc && u2(a + 4) == O && u2(a + 6) == 0x0029) {
                        int tgt = q + 5 + (short) u2(a + 8);
                        if (tgt < 0 || tgt >= n || u2(insns + tgt * 2) != 0x000e) throw new Fail("consent: HIDE branch doesn't end at return-void");
                        out = new int[] {a, O, K, 0};
                    } else if ((u2(a) & 0xf0ff) == (0x12 | MSG_GATED << 12) && u2(a + 2) == 0x2071 && u2(a + 4) == mSendAcc
                            && u2(a + 6) == (O | ((u2(a) >> 8) & 0xf) << 4) && u2(a + 8) == 0x000e) {
                        out = new int[] {a, O, (u2(a) >> 8) & 0xf, 1};
                    } else throw new Fail("consent: HIDE branch has another shape");
                }
            }
        }
        if (out == null) throw new Fail("consent: no HIDE_CONSENT_SCREEN branch");
        return out;
    }

    /*
     * init(): where the screen's root view is added to the window manager.
     *     c-12: iget-object[-quick] vX, this, wm;   if-eqz vX, :none
     *     c-8:  iget-object[-quick] vX, this, root; if-eqz vX, :none
     *     c-4:  iget-object[-quick] vWm, this, wm;  iget-object[-quick] vRoot, this, root
     *     c:    invoke-direct {this}, params()LayoutParams; move-result-object vP; invoke {vWm, vRoot, vP}, addView
     * and the 7 units just before c-12 are the log line "ConsentScreen addView Timing" (const-string vA, tag;
     * const-string vB, ..; invoke-static {vA, vB}, log). Patched, those 7 units are
     *     iget-object[-quick] vA, this, root; const/4 vB, 4; invoke-virtual {vA, vB}, View.setVisibility(I)V; nop
     * so the window is added with its root view INVISIBLE: the window manager neither shows it nor gives it taps,
     * while everything the screen does (timer, broadcasts, confirm, profile switch) runs as before. vA and vB are
     * written again before they are read on every path (vX/vWm/vRoot, and :none starts with two const-strings).
     */
    int[] consentInvisible(int cls, int mParams, int mSetVis, int sAddView) {
        int[] out = null;
        for (int[] m : methods(cls)) {
            if (m[2] == 0) continue;
            int insns = m[2] + 16, n = u4(m[2] + 12), self = u2(m[2]) - u2(m[2] + 2);
            for (int c = 0; c < n; c += width(insns, c, n)) {
                if (u2(insns + c * 2) != 0x1070 || u2(insns + c * 2 + 2) != mParams || u2(insns + c * 2 + 4) != self) continue;
                if (c < 19 || c + 7 > n || self > 15) continue;
                int gW = u2(insns + (c - 4) * 2), gR = u2(insns + (c - 2) * 2);
                if (!igetObj(gW, self) || !igetObj(gR, self) || (gW & 0xff) != (gR & 0xff)) continue;
                int op = gR & 0xff, wmC = u2(insns + (c - 3) * 2), rootC = u2(insns + (c - 1) * 2), Rwm = (gW >> 8) & 0xf, Rroot = (gR >> 8) & 0xf;
                int mr = u2(insns + (c + 3) * 2), ad = u2(insns + (c + 4) * 2), P = (mr >> 8) & 0xff;
                if ((mr & 0xff) != 0x0c || ((ad & 0xff) != 0xf8 && (ad & 0xff) != 0x6e) || (ad >> 12) != 3
                        || u2(insns + (c + 6) * 2) != (Rwm | Rroot << 4 | P << 8)) continue;
                int x1 = u2(insns + (c - 12) * 2), x2 = u2(insns + (c - 8) * 2), X = (x1 >> 8) & 0xf;
                if (x1 != (op | X << 8 | self << 12) || u2(insns + (c - 11) * 2) != wmC || x2 != x1 || u2(insns + (c - 7) * 2) != rootC
                        || u2(insns + (c - 10) * 2) != (0x38 | X << 8) || u2(insns + (c - 6) * 2) != (0x38 | X << 8)) continue;
                int none = c - 10 + (short) u2(insns + (c - 9) * 2);
                if (c - 6 + (short) u2(insns + (c - 5) * 2) != none) continue;
                if (out != null) throw new Fail("consent: the screen's window is added in two places");
                int v = c - 19;
                int[] s1 = constString(insns, v, n), s2 = constString(insns, v + 2, n);
                int A, B, state;
                if (s1 != null && s2 != null && s1[2] == 2 && s2[2] == 2 && s2[1] == sAddView && u2(insns + (v + 4) * 2) == 0x2071) {
                    A = s1[0]; B = s2[0];
                    if (A > 15 || B > 15 || u2(insns + (v + 6) * 2) != (A | B << 4)) throw new Fail("consent: init's log line has another shape");
                    state = 0;
                } else if ((u2(insns + v * 2) & 0xf0ff) == (op | self << 12) && u2(insns + (v + 1) * 2) == rootC
                        && (u2(insns + (v + 2) * 2) & 0xf0ff) == (0x12 | 4 << 12) && u2(insns + (v + 3) * 2) == 0x206e
                        && u2(insns + (v + 4) * 2) == mSetVis && u2(insns + (v + 6) * 2) == 0x0000) {
                    A = (u2(insns + v * 2) >> 8) & 0xf; B = (u2(insns + (v + 2) * 2) >> 8) & 0xf;
                    if (u2(insns + (v + 5) * 2) != (A | B << 4)) throw new Fail("consent: init has a setVisibility call that isn't ours");
                    state = 1;
                } else throw new Fail("consent: no \"ConsentScreen addView Timing\" log line before the window is added");
                // vA and vB: overwritten on both paths before any read
                if (A == B || A == self || B == self || !(A == X || A == Rwm || A == Rroot) || !(B == X || B == Rwm || B == Rroot))
                    throw new Fail("consent: init's log registers stay live");
                int[] n1 = constString(insns, none, n), n2 = n1 == null ? null : constString(insns, none + n1[2], n);
                if (n1 == null || n2 == null || !((n1[0] == A && n2[0] == B) || (n1[0] == B && n2[0] == A)))
                    throw new Fail("consent: init's no-window branch doesn't start by writing the log registers");
                if (inTry(m, v, v + 7) || jumpsInto(m, v, v + 7)) throw new Fail("consent: init's log line is inside a try block or a jump target");
                out = new int[] {insns + v * 2, A, B, op, rootC, self, state, m[2]};
            }
        }
        if (out == null) throw new Fail("consent: the screen's window isn't added the way it was on 250818");
        return out;
    }

    static boolean igetObj(int w, int self) { return ((w & 0xff) == 0xf4 || (w & 0xff) == 0x54) && (w >> 12) == self; }

    /*
     * init(), right after new ExtendedWindowManager(context): the log line "registerEnableScreenListener"
     * (const-string vA, tag; const-string vB, ..; invoke-static {vA, vB}, log), on straight code that ends at
     * return-void. Patched:
     *     const/4 vI, MSG_REVEAL; const-wide/16 vA, REVEAL_MS; invoke-direct {this, vI, vA, vA+1}, post(IJ)V; nop
     * with vB == vA+1, and vA, vB, vI never read before written in the rest of init (checked instruction by instruction).
     */
    int[] consentPost(int code, int mEwm, int mPost, int sListen) {
        int insns = code + 16, n = u4(code + 12), self = u2(code) - u2(code + 2);
        int[] out = null;
        for (int d = 0; d < n; d += width(insns, d, n)) {
            if ((u2(insns + d * 2) & 0xf0ff) != 0x2070 || u2(insns + d * 2 + 2) != mEwm) continue;
            if (out != null) throw new Fail("consent: two ExtendedWindowManagers in init");
            int q = d + 3;
            if (q + 7 > n) throw new Fail("consent: init ends after the ExtendedWindowManager");
            int[] s1 = constString(insns, q, n), s2 = constString(insns, q + 2, n);
            int I, W, state;
            if (s1 != null && s2 != null && s1[2] == 2 && s2[2] == 2 && s2[1] == sListen && u2(insns + (q + 4) * 2) == 0x2071) {
                W = s1[0];
                if (s2[0] != W + 1 || W + 1 >= self || u2(insns + (q + 6) * 2) != (W | (W + 1) << 4)) throw new Fail("consent: init's listener log line has another shape");
                Set<Integer> rd = readsAhead(insns, q + 7, n);
                if (rd.contains(W) || rd.contains(W + 1)) throw new Fail("consent: init reads the listener log's registers later");
                I = -1;
                for (int r = 0; r < self && I < 0; r++) if (r != W && r != W + 1 && !rd.contains(r)) I = r;
                if (I < 0 || I > 15) throw new Fail("consent: no spare register for the reveal timer");
                state = 0;
            } else if ((u2(insns + q * 2) & 0xf0ff) == (0x12 | (MSG_REVEAL & 0xf) << 12) && (u2(insns + (q + 1) * 2) & 0xff) == 0x16
                    && u2(insns + (q + 2) * 2) == (REVEAL_MS & 0xffff) && u2(insns + (q + 3) * 2) == 0x4070 && u2(insns + (q + 4) * 2) == mPost
                    && u2(insns + (q + 6) * 2) == 0x0000) {
                I = (u2(insns + q * 2) >> 8) & 0xf; W = u2(insns + (q + 1) * 2) >> 8;
                if (u2(insns + (q + 5) * 2) != (self | I << 4 | W << 8 | (W + 1) << 12)) throw new Fail("consent: init posts a message that isn't ours");
                Set<Integer> rd = readsAhead(insns, q + 7, n);
                if (rd.contains(W) || rd.contains(W + 1) || rd.contains(I)) throw new Fail("consent: init reads the reveal timer's registers later");
                state = 1;
            } else throw new Fail("consent: no \"registerEnableScreenListener\" log line after the ExtendedWindowManager");
            int[] m = {0, 0, code};
            if (inTry(m, q, q + 7) || jumpsInto(m, q, q + 7)) throw new Fail("consent: init's listener log line is inside a try block or a jump target");
            out = new int[] {insns + q * 2, I, W, self, state};
        }
        if (out == null) throw new Fail("consent: no ExtendedWindowManager in init");
        return out;
    }

    /*
     * Registers read before they are written from unit q to the return-void that ends straight code. Only the
     * instructions found there on 250818 are understood; anything else (a branch included) is a Fail.
     */
    Set<Integer> readsAhead(int insns, int q, int n) {
        Set<Integer> rd = new HashSet<Integer>(), wr = new HashSet<Integer>();
        for (int pc = q; pc < n; pc += width(insns, pc, n)) {
            int w = u2(insns + pc * 2), op = w & 0xff, A = (w >> 8) & 0xff;
            int[] reads, writes;
            if (op == 0x0e) return rd;                                                    // return-void
            if (op == 0x22 || op == 0x1a || op == 0x13) { reads = new int[0]; writes = new int[] {A}; }   // new-instance, const-string, const/16
            else if (op == 0x12) { reads = new int[0]; writes = new int[] {A & 0xf}; }
            else if (op == 0x16) { reads = new int[0]; writes = new int[] {A, A + 1}; }
            else if (op == 0x0a || op == 0x0c) { reads = new int[0]; writes = new int[] {A}; }
            else if (op == 0xf4 || op == 0x54 || op == 0xf2 || op == 0x52) { reads = new int[] {w >> 12}; writes = new int[] {A & 0xf}; }
            else if (op == 0x6e || op == 0x6f || op == 0x70 || op == 0x71 || op == 0x72 || op == 0xf8 || op == 0xf9 || op == 0xfa) {
                int cnt = w >> 12, regs = u2(insns + pc * 2 + 4);
                if (cnt > 4) throw new Fail("consent: unexpected 5-register call in init");
                reads = new int[cnt];
                for (int k = 0; k < cnt; k++) reads[k] = (regs >> (4 * k)) & 0xf;
                writes = new int[0];
            } else throw new Fail("consent: unexpected instruction 0x" + Integer.toHexString(op) + " at the end of init");
            for (int r : reads) if (!wr.contains(r)) rd.add(r);
            for (int r : writes) wr.add(r);
        }
        throw new Fail("consent: init doesn't end in return-void");
    }

    /*
     * handleMessage: the switch's default (the unit after packed-switch, a goto to "return vR"), message 1's end and
     * message 2, which follows it:
     *     T+10: move vR, vK; goto <return vR>                                          (message 1, after confirm())
     *     T2:   const-string vR, tag; const-string vA, "handleMessage : MSG_ENABLE_CONSENTSCREEN"; invoke-static {vR, vA}, log
     *     T2+7: invoke{-quick} {this}, enable; move vR, vK; goto <return vR>           (T2 = T+12)
     * Patched: message 1 ends with message 2's identical last two instructions, message 2 -> T2+7, the default -> T+11:
     *     T+10: goto T2+10
     *     T+11: iget-object[-quick] vA, this, root; if-eqz vA, <return vR>;
     *           invoke-virtual {vA, vR}, View.setVisibility(I)V; goto <return vR>      (8 units, up to T2+6)
     * i.e. any message the switch doesn't know (only MSG_REVEAL is ever sent) shows the root view again, or does nothing
     * when the screen has closed and dropped it, and returns false, as the default did. vR holds 0 there (zeroAt):
     * View.VISIBLE and false. Nothing after the default reads vA; message 2 writes vR before reading it.
     *
     * state: 0 stock, 1 patched, 2 the first version of this edit: no null check, the stub at T2 and message 1's end stock:
     *     T2:   const/4 vR, 0; iget-object[-quick] vA, this, root; invoke-virtual {vA, vR}, setVisibility; goto <return vR>
     */
    int[] consentReveal(int[] m, int T, int S, int pl, int rootOp, int rootC, int mSetVis, int sEnable) {
        int insns = m[2] + 16, n = u4(m[2] + 12), self = u2(m[2]) - u2(m[2] + 2), D = S + 3, T2 = T + 12;
        if (u2(insns + pl * 2 + 2) < MSG_ENABLE) throw new Fail("consent: handleMessage has no message 2");
        if (T2 + 12 > n) throw new Fail("consent: message 2 is out of range");
        int t2 = S + u4(insns + pl * 2 + 8 + 4 * (MSG_ENABLE - 1)), dw = u2(insns + D * 2);
        if ((dw & 0xff) != 0x28) throw new Fail("consent: handleMessage's default isn't a goto");
        int dt = D + (byte) (dw >> 8);
        // the end of message 2, the same in every state: invoke {this}, enable (3 units, quick or not); move vR, vK; goto <return vR>
        int iv = u2(insns + (T2 + 7) * 2), mv = u2(insns + (T2 + 10) * 2), gt = u2(insns + (T2 + 11) * 2);
        int R = (mv >> 8) & 0xf, ret = T2 + 11 + (byte) (gt >> 8), A, state;
        if ((iv >> 12) != 1 || W[iv & 0xff] != 3 || ((iv & 0xff) < 0x6e || (iv & 0xff) > 0x72) && ((iv & 0xff) < 0xf8 || (iv & 0xff) > 0xfa)
                || (u2(insns + (T2 + 9) * 2) & 0xf) != self || (mv & 0xff) != 0x01 || (gt & 0xff) != 0x28)
            throw new Fail("consent: message 2 isn't 'enable; move; goto return' right after message 1");
        if (ret < 0 || ret >= n || u2(insns + ret * 2) != (0x0f | R << 8)) throw new Fail("consent: message 2 doesn't end at 'return vR'");
        int e0 = u2(insns + (T + 10) * 2), e1 = u2(insns + (T + 11) * 2);
        boolean ownEnd = e0 == mv && (e1 & 0xff) == 0x28 && T + 11 + (byte) (e1 >> 8) == ret;         // message 1's stock end
        int[] s1 = constString(insns, T2, n), s2 = constString(insns, T2 + 2, n);
        if (t2 == T2 && dt == ret && ownEnd && s1 != null && s2 != null && s1[2] == 2 && s2[2] == 2 && s2[1] == sEnable
                && u2(insns + (T2 + 4) * 2) == 0x2071) {
            A = s2[0];
            if (A > 15 || s1[0] != R || u2(insns + (T2 + 6) * 2) != (R | A << 4)) throw new Fail("consent: message 2's log line has another shape");
            state = 0;
        } else if (t2 == T2 + 7 && dt == T + 11) {
            int g = u2(insns + (T2 + 6) * 2);
            A = (e1 >> 8) & 0xf;
            if (e0 != (0x28 | 12 << 8) || (e1 & 0xf0ff) != (rootOp | self << 12) || u2(insns + T2 * 2) != rootC
                    || u2(insns + (T2 + 1) * 2) != (0x38 | A << 8) || (short) u2(insns + (T2 + 2) * 2) != ret - (T2 + 1)
                    || u2(insns + (T2 + 3) * 2) != 0x206e || u2(insns + (T2 + 4) * 2) != mSetVis || u2(insns + (T2 + 5) * 2) != (A | R << 4)
                    || (g & 0xff) != 0x28 || T2 + 6 + (byte) (g >> 8) != ret) throw new Fail("consent: handleMessage's default has a case that isn't ours");
            state = 1;
        } else if (t2 == T2 + 7 && dt == T2 && ownEnd) {
            int w1 = u2(insns + (T2 + 1) * 2), g = u2(insns + (T2 + 6) * 2);
            A = (w1 >> 8) & 0xf;
            if (u2(insns + T2 * 2) != (0x12 | R << 8) || (w1 & 0xf0ff) != (rootOp | self << 12) || u2(insns + (T2 + 2) * 2) != rootC
                    || u2(insns + (T2 + 3) * 2) != 0x206e || u2(insns + (T2 + 4) * 2) != mSetVis || u2(insns + (T2 + 5) * 2) != (A | R << 4)
                    || (g & 0xff) != 0x28 || T2 + 6 + (byte) (g >> 8) != ret) throw new Fail("consent: handleMessage's default has a case that isn't ours");
            state = 2;
        } else throw new Fail("consent: message 2 doesn't start with its log line right after message 1");
        if (A == R || A == self || R == self || self > 15 || (mv >> 12) == A) throw new Fail("consent: message 2's log registers clash");
        if (ret - (T2 + 6) < -128 || ret - (T2 + 6) > 127 || T + 11 - D > 127 || T + 11 - D < -128) throw new Fail("consent: the stub is too far from the default");
        zeroAt(m, R, S, ret);
        // T+11 .. T2+6 change: the only way in is message 2's own case (stock) or the default (patched), once
        int in = 0, at = state == 1 ? T + 11 : T2;
        for (int[] j : jumps(m)) {
            if (j[1] < T + 11 || j[1] > T2 + 6) continue;
            if (j[1] != at) throw new Fail("consent: something jumps into message 2's log line");
            in++;
        }
        if (in != 1) throw new Fail("consent: " + in + " ways into message 2's log line");
        return new int[] {T2, A, R, ret, self, state};
    }

    /*
     * vR is 0 whenever the switch at S is reached: one "const/4 vR, 0" before it, no other write (only the instructions
     * found there on 250818 are understood), no branch over it, and nothing after S jumps back except to "return vR".
     */
    void zeroAt(int[] m, int R, int S, int ret) {
        int insns = m[2] + 16, n = u4(m[2] + 12), z = -1, branch = -1;
        for (int pc = 0; pc < S; pc += width(insns, pc, n)) {
            int w = u2(insns + pc * 2), op = w & 0xff, A = (w >> 8) & 0xff, wr = -1, wr2 = -1;
            if (op == 0x12) { wr = A & 0xf; if (wr == R && (w >> 12) == 0 && z < 0) { z = pc; continue; } }
            else if (op == 0x16) { wr = A; wr2 = A + 1; }
            else if (op == 0x13 || op == 0x0a || op == 0x0c) wr = A;
            else if (op == 0x52 || op == 0x54 || op == 0xf2 || op == 0xf4) wr = A & 0xf;
            else if (op == 0x38 || op == 0x39 || op == 0x28) { if (branch < 0) branch = pc; }
            else if (op != 0x0f && op != 0x71) throw new Fail("consent: unexpected instruction 0x" + Integer.toHexString(op) + " before handleMessage's switch");
            if (wr == R || wr2 == R) throw new Fail("consent: the result register isn't 0 at handleMessage's switch");
        }
        if (z < 0 || branch >= 0 && branch < z) throw new Fail("consent: the result register isn't 0 at handleMessage's switch");
        for (int[] j : jumps(m)) if (j[0] >= S && j[1] <= S && j[1] != ret) throw new Fail("consent: handleMessage loops back to its switch");
    }

    /* Is any unit in [lo, hi) covered by a try block of method m? */
    boolean inTry(int[] m, int lo, int hi) {
        int tries = u2(m[2] + 6), n = u4(m[2] + 12);
        int t = m[2] + 16 + 2 * n + ((n & 1) == 1 ? 2 : 0);
        for (int i = 0; i < tries; i++) {
            int start = u4(t + 8 * i), cnt = u2(t + 8 * i + 4);
            if (start < hi && start + cnt > lo) return true;
        }
        return false;
    }

    /* Every branch, switch case and catch handler of method m: {from (-1 for a handler), to}. */
    List<int[]> jumps(int[] m) {
        int insns = m[2] + 16, n = u4(m[2] + 12);
        List<int[]> tg = new ArrayList<int[]>();
        for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
            int w = u2(insns + pc * 2), op = w & 0xff;
            if (op == 0x28) tg.add(new int[] {pc, pc + (byte) (w >> 8)});
            else if (op == 0x29) tg.add(new int[] {pc, pc + (short) u2(insns + pc * 2 + 2)});
            else if (op == 0x2a) tg.add(new int[] {pc, pc + u4(insns + pc * 2 + 2)});
            else if (op >= 0x32 && op <= 0x3d) tg.add(new int[] {pc, pc + (short) u2(insns + pc * 2 + 2)});
            else if (op == 0x2b || op == 0x2c) {
                int p = pc + (u2(insns + pc * 2 + 2) | u2(insns + pc * 2 + 4) << 16), cnt = u2(insns + p * 2 + 2);
                int first = op == 0x2b ? p + 4 : p + 2 + 2 * cnt;
                for (int i = 0; i < cnt; i++) tg.add(new int[] {pc, pc + u4(insns + (first + 2 * i) * 2)});
            }
        }
        int tries = u2(m[2] + 6);
        if (tries > 0) {
            int t = insns + 2 * n + ((n & 1) == 1 ? 2 : 0), h = t + 8 * tries;
            pos = h;
            int lists = uleb();
            for (int i = 0; i < lists; i++) {
                int size = sleb();
                for (int k = 0; k < Math.abs(size); k++) { uleb(); tg.add(new int[] {-1, uleb()}); }
                if (size <= 0) tg.add(new int[] {-1, uleb()});
            }
        }
        return tg;
    }

    /* Does any of them land strictly inside (lo, hi)? */
    boolean jumpsInto(int[] m, int lo, int hi) {
        for (int[] j : jumps(m)) if (j[1] > lo && j[1] < hi) return true;
        return false;
    }

    int sleb() {
        int r = 0, s = 0, x;
        do { x = b[base + pos++] & 0xff; r |= (x & 0x7f) << s; s += 7; } while ((x & 0x80) != 0);
        if (s < 32 && (x & 0x40) != 0) r |= -1 << s;
        return r;
    }

    void p4(int o, int v) { p2(o, v & 0xffff); p2(o + 2, v >>> 16); }

    /* Dalvik (4.4, odex) instruction width in code units, payload pseudo-instructions included */
    int width(int at, int pc, int n) {
        int w = u2(at + 2 * pc), op = w & 0xff;
        if (op == 0) {
            if (w == 0x0100) return 4 + 2 * u2(at + 2 * pc + 2);
            if (w == 0x0200) return 2 + 4 * u2(at + 2 * pc + 2);
            if (w == 0x0300) { int ew = u2(at + 2 * pc + 2); long cnt = u2(at + 2 * pc + 4) | (long) u2(at + 2 * pc + 6) << 16; return (int) (4 + (cnt * ew + 1) / 2); }
            return 1;
        }
        return W[op];
    }

    static final int[] W = new int[256];
    static {
        java.util.Arrays.fill(W, 1);
        int[][] r = {
            {0x02, 2}, {0x03, 3}, {0x05, 2}, {0x06, 3}, {0x08, 2}, {0x09, 3}, {0x13, 2}, {0x14, 3}, {0x15, 2}, {0x16, 2},
            {0x17, 3}, {0x18, 5}, {0x19, 2}, {0x1a, 2}, {0x1b, 3}, {0x1c, 2}, {0x1f, 2}, {0x20, 2}, {0x22, 2}, {0x23, 2},
            {0x24, 3}, {0x25, 3}, {0x26, 3}, {0x29, 2}, {0x2a, 3}, {0x2b, 3}, {0x2c, 3}};
        for (int[] x : r) W[x[0]] = x[1];
        for (int i = 0x2d; i <= 0x3d; i++) W[i] = 2;              // cmp*, if-*
        for (int i = 0x44; i <= 0x6d; i++) W[i] = 2;              // aget/aput/iget/iput/sget/sput
        for (int i = 0x6e; i <= 0x72; i++) W[i] = 3;              // invoke-*
        for (int i = 0x74; i <= 0x78; i++) W[i] = 3;              // invoke-*/range
        for (int i = 0x90; i <= 0xaf; i++) W[i] = 2;              // binop
        for (int i = 0xd0; i <= 0xe2; i++) W[i] = 2;              // binop/lit16, lit8
        for (int i = 0xe3; i <= 0xeb; i++) W[i] = 2;              // *-volatile
        W[0xed] = 2; W[0xee] = 3; W[0xef] = 3; W[0xf0] = 3;      // throw-verification-error, execute-inline*, invoke-object-init/range
        for (int i = 0xf2; i <= 0xf7; i++) W[i] = 2;              // iget/iput-quick
        for (int i = 0xf8; i <= 0xfb; i++) W[i] = 3;              // invoke-*-quick
        for (int i = 0xfc; i <= 0xfe; i++) W[i] = 2;              // more *-volatile
    }

    // ---------------------------------------------------------------- dex tables

    DexPatch(byte[] f) {
        b = f;
        if (f.length > 40 && f[0] == 'd' && f[1] == 'e' && f[2] == 'y' && f[3] == '\n') base = rawU4(8);
        else if (f.length > 112 && f[0] == 'd' && f[1] == 'e' && f[2] == 'x' && f[3] == '\n') base = 0;
        else throw new Fail("ccnc-lp: not an odex/dex file");
        if (!(b[base] == 'd' && b[base + 1] == 'e' && b[base + 2] == 'x')) throw new Fail("ccnc-lp: bad dex header");
        fileSize = u4(32);
        if (fileSize < 112 || base < 0 || (long) base + fileSize > f.length)
            throw new IllegalArgumentException("dex size " + fileSize + " at " + base + " doesn't fit the file (" + f.length + " bytes)");
        strN = u4(56); strOff = u4(60); typeN = u4(64); typeOff = u4(68); protoN = u4(72); protoOff = u4(76);
        methN = u4(88); methOff = u4(92); cdefN = u4(96); cdefOff = u4(100);
    }

    int rawU4(int o) { return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8 | (b[o + 2] & 0xff) << 16 | (b[o + 3] & 0xff) << 24; }
    int u4(int o) { return rawU4(base + o); }      // dex-relative
    int u2(int o) { return (b[base + o] & 0xff) | (b[base + o + 1] & 0xff) << 8; }
    void p2(int o, int v) { b[base + o] = (byte) v; b[base + o + 1] = (byte) (v >> 8); }

    int pos;
    int uleb() {
        int r = 0, s = 0, x;
        do { x = b[base + pos++] & 0xff; r |= (x & 0x7f) << s; s += 7; } while ((x & 0x80) != 0);
        return r;
    }

    String str(int i) {
        pos = u4(strOff + 4 * i);
        int n = uleb();
        StringBuilder sb = new StringBuilder(n);
        while (true) {                                           // MUTF-8
            int c = b[base + pos++] & 0xff;
            if (c == 0) break;
            if (c < 0x80) sb.append((char) c);
            else if ((c & 0xe0) == 0xc0) sb.append((char) ((c & 0x1f) << 6 | (b[base + pos++] & 0x3f)));
            else { int c2 = b[base + pos++] & 0x3f, c3 = b[base + pos++] & 0x3f; sb.append((char) ((c & 0x0f) << 12 | c2 << 6 | c3)); }
        }
        return sb.toString();
    }

    int stringIdx(String s) {                                    // string_ids are sorted, but a scan is cheap enough
        for (int i = 0; i < strN; i++) if (str(i).equals(s)) return i;
        return -1;
    }

    String typeName(int t) { return str(u4(typeOff + 4 * t)); }

    int typeIdx(String d) {
        for (int i = 0; i < typeN; i++) if (typeName(i).equals(d)) return i;
        return -1;
    }

    int methClass(int m) { return u2(methOff + 8 * m); }
    String methName(int m) { return str(u4(methOff + 8 * m + 4)); }
    String retType(int m) { return typeName(u4(protoOff + 12 * u2(methOff + 8 * m + 2) + 4)); }

    String protoStr(int m) {
        int p = protoOff + 12 * u2(methOff + 8 * m + 2);
        StringBuilder sb = new StringBuilder("(");
        int pl = u4(p + 8);
        if (pl != 0) for (int i = 0, n = u4(pl); i < n; i++) sb.append(typeName(u2(pl + 4 + 2 * i)));
        return sb.append(')').append(typeName(u4(p + 4))).toString();
    }

    int methodIdx(String cls, String name, String proto) {
        for (int i = 0; i < methN; i++)
            if (typeName(methClass(i)).equals(cls) && methName(i).equals(name) && protoStr(i).equals(proto)) return i;
        return -1;
    }

    int classDef(String d) {
        for (int c = 0; c < cdefN; c++) if (typeName(u4(cdefOff + c * 32)).equals(d)) return c;
        return -1;
    }

    /* {method idx, access, code_off (dex-relative)} for direct + virtual methods */
    List<int[]> methods(int c) {
        List<int[]> out = new ArrayList<int[]>();
        int cd = u4(cdefOff + c * 32 + 24);
        if (cd == 0) return out;
        pos = cd;
        int sf = uleb(), inf = uleb(), dm = uleb(), vm = uleb();
        for (int i = 0; i < 2 * (sf + inf); i++) uleb();
        for (int part = 0; part < 2; part++) {
            int idx = 0;
            for (int i = 0, n = part == 0 ? dm : vm; i < n; i++) {
                idx += uleb();
                int acc = uleb(), code = uleb();
                out.add(new int[] {idx, acc, code});
            }
        }
        return out;
    }

    /* Only the adler32 checksum is redone. The SHA-1 signature is kept on purpose: it is the dex's identity
     * in other odex files' dependency lists and in LivePatch's own odex_sig(), Dalvik never re-hashes it at
     * load, and the ccnc.volume / ccnc.sideosd byte patches that run on the car (CEEV.CAN 250818) kept it too.
     * (-Dccnc.lp.resign=true redoes it as well, like ccnc-climatebtn/patch.py does.) */
    void fixSums() throws Exception {
        if (Boolean.getBoolean("ccnc.lp.resign")) {
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            sha.update(b, base + 32, fileSize - 32);
            System.arraycopy(sha.digest(), 0, b, base + 12, 20);
        }
        Adler32 ad = new Adler32();
        ad.update(b, base + 12, fileSize - 12);
        int v = (int) ad.getValue();
        b[base + 8] = (byte) v; b[base + 9] = (byte) (v >> 8); b[base + 10] = (byte) (v >> 16); b[base + 11] = (byte) (v >> 24);
    }

    // ---------------------------------------------------------------- apk

    /* The dex to patch: the file itself (odex / dex), or an APK's classes.dex (then apk[0] is set, if apk isn't null). */
    static byte[] load(File f, Apk[] apk) throws IOException {
        byte[] m = new byte[4];
        java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r");
        try { if (r.length() >= 4) r.readFully(m); } finally { r.close(); }
        if (m[0] != 'P' || m[1] != 'K' || m[2] != 3 || m[3] != 4) return read(f);
        Apk z = new Apk(f);
        if (apk != null) apk[0] = z;
        return z.dex();
    }

    /*
     * An APK whose classes.dex is replaced while everything else stays byte-for-byte: each other entry's local header and
     * data are copied raw (same order, method, timestamps, extra fields), so AndroidManifest.xml, resources.arsc and
     * META-INF are unchanged. A system app's signature is only checked against its manifest (KitKat's PackageParser,
     * PARSE_IS_SYSTEM), as for lp-welcome's patched WelcomeGoodbye.apk. classes.dex keeps its method (deflated, or
     * stored), loses any data descriptor, and gets zero padding in its local extra field so the entries after it move
     * by a multiple of 4 (stored entries keep their alignment). Dalvik sees a new dex CRC and re-optimises it.
     * Streams from disk: the EV app is ~50 MB and the tool runs with -Xmx96m; only the directory and the dex are in memory.
     */
    static final class Apk {
        final File f;
        final long len;
        byte[] cd, tail;                // central directory; end record (with its comment)
        long cdOff, eocd, loc, end;     // offsets in the file; [loc, end) is classes.dex's local span
        int n, cen = -1, lh;            // entries; classes.dex's offset in cd; its local header length

        Apk(File f) throws IOException {
            this.f = f;
            java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r");
            try {
                len = r.length();
                int tl = (int) Math.min(len, 22 + 0xffff);
                byte[] t = new byte[tl];
                r.seek(len - tl); r.readFully(t);
                int e = -1;
                for (int i = tl - 22; i >= 0; i--) if (g4(t, i) == 0x06054b50) { e = i; break; }
                if (e < 0) throw new IOException("apk: no end of central directory");
                eocd = len - tl + e;
                tail = new byte[tl - e];
                System.arraycopy(t, e, tail, 0, tail.length);
                n = g2(tail, 10);
                long cs = g4(tail, 12) & 0xffffffffL;
                cdOff = g4(tail, 16) & 0xffffffffL;
                if (cdOff + cs > eocd || cs > 64 << 20) throw new IOException("apk: bad central directory");
                cd = new byte[(int) cs];
                r.seek(cdOff); r.readFully(cd);
                end = cdOff;
                for (int i = 0, p = 0; i < n; i++) {
                    if (p + 46 > cd.length || g4(cd, p) != 0x02014b50) throw new IOException("apk: bad central entry " + i);
                    int nl = g2(cd, p + 28);
                    if (new String(cd, p + 46, nl, "UTF-8").equals("classes.dex")) {
                        if (cen >= 0) throw new Fail("ccnc-lp: two classes.dex entries in this apk");
                        cen = p;
                    }
                    p += 46 + nl + g2(cd, p + 30) + g2(cd, p + 32);
                }
                if (cen < 0) throw new Fail("ccnc-lp: no classes.dex in this apk");
                loc = g4(cd, cen + 42) & 0xffffffffL;
                for (int i = 0, p = 0; i < n; i++) {                 // the span ends at the next local header
                    long lo = g4(cd, p + 42) & 0xffffffffL;
                    if (lo > loc && lo < end) end = lo;
                    p += 46 + g2(cd, p + 28) + g2(cd, p + 30) + g2(cd, p + 32);
                }
                byte[] h = new byte[30];
                r.seek(loc); r.readFully(h);
                if (g4(h, 0) != 0x04034b50) throw new IOException("apk: bad local header for classes.dex");
                lh = 30 + g2(h, 26) + g2(h, 28);
            } finally { r.close(); }
        }

        static int g2(byte[] b, int o) { return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8; }
        static int g4(byte[] b, int o) { return g2(b, o) | g2(b, o + 2) << 16; }
        static void put4(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24); }
        static void put2(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }

        byte[] dex() throws IOException {
            int method = g2(cd, cen + 10), cs = g4(cd, cen + 20), us = g4(cd, cen + 24);
            if (cs < 0 || us < 0 || us > 64 << 20 || loc + lh + cs > end) throw new IOException("apk: classes.dex out of bounds");
            byte[] raw = new byte[cs];
            java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r");
            try { r.seek(loc + lh); r.readFully(raw); } finally { r.close(); }
            byte[] out = new byte[us];
            if (method == 0) {
                if (cs != us) throw new IOException("apk: stored classes.dex with two sizes");
                out = raw;
            } else if (method == 8) {
                java.util.zip.Inflater inf = new java.util.zip.Inflater(true);
                inf.setInput(raw);
                int got = 0;
                try {
                    while (got < us && !inf.finished()) {
                        int k = inf.inflate(out, got, us - got);
                        if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                        got += k;
                    }
                } catch (java.util.zip.DataFormatException e) { throw new IOException("apk: " + e); }
                finally { inf.end(); }
                if (got != us) throw new IOException("apk: classes.dex inflated to " + got + " of " + us + " bytes");
            } else throw new Fail("ccnc-lp: classes.dex stored with method " + method);
            java.util.zip.CRC32 crc = new java.util.zip.CRC32();
            crc.update(out);
            if ((int) crc.getValue() != g4(cd, cen + 16)) throw new IOException("apk: classes.dex CRC mismatch");
            return out;
        }

        void rebuild(byte[] dex, File out) throws IOException {
            int method = g2(cd, cen + 10);
            byte[] data;
            if (method == 8) {
                java.util.zip.Deflater df = new java.util.zip.Deflater(9, true);
                df.setInput(dex);
                df.finish();
                ByteArrayOutputStream o = new ByteArrayOutputStream(dex.length / 2);
                byte[] buf = new byte[1 << 16];
                while (!df.finished()) { int k = df.deflate(buf); o.write(buf, 0, k); }
                df.end();
                data = o.toByteArray();
            } else data = dex;
            java.util.zip.CRC32 crc = new java.util.zip.CRC32();
            crc.update(dex);
            int crcV = (int) crc.getValue();
            java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r");
            java.io.OutputStream o = new java.io.BufferedOutputStream(new FileOutputStream(out), 1 << 16);
            try {
                byte[] h = new byte[lh];
                r.seek(loc); r.readFully(h);
                int xl = g2(h, 28);
                long oldSpan = end - loc, newSpan = lh + data.length;
                int pad = (int) (((oldSpan - newSpan) % 4 + 4) % 4);
                if (xl + pad > 0xffff) throw new IOException("apk: extra field too long");
                long delta = newSpan + pad - oldSpan;
                if (cdOff + delta > 0xffffffffL) throw new IOException("apk: too big");
                copy(r, 0, loc, o);
                put2(h, 6, g2(h, 6) & ~0x0008);
                put4(h, 14, crcV); put4(h, 18, data.length); put4(h, 22, dex.length);
                put2(h, 28, xl + pad);
                o.write(h);
                o.write(new byte[pad]);
                o.write(data);
                copy(r, end, cdOff, o);
                byte[] c = cd.clone();
                for (int i = 0, p = 0; i < n; i++) {
                    long lo = g4(c, p + 42) & 0xffffffffL;
                    if (lo > loc) put4(c, p + 42, (int) (lo + delta));
                    if (p == cen) {
                        put2(c, p + 8, g2(c, p + 8) & ~0x0008);
                        put4(c, p + 16, crcV); put4(c, p + 20, data.length); put4(c, p + 24, dex.length);
                    }
                    p += 46 + g2(c, p + 28) + g2(c, p + 30) + g2(c, p + 32);
                }
                o.write(c);
                copy(r, cdOff + cd.length, eocd, o);                    // anything between the directory and its end record
                byte[] e = tail.clone();
                put4(e, 16, (int) (cdOff + delta));
                o.write(e);
            } finally { o.close(); r.close(); }
        }

        static void copy(java.io.RandomAccessFile r, long from, long to, java.io.OutputStream o) throws IOException {
            byte[] buf = new byte[1 << 16];
            r.seek(from);
            for (long left = to - from; left > 0; ) {
                int k = r.read(buf, 0, (int) Math.min(buf.length, left));
                if (k <= 0) throw new IOException("apk: short read");
                o.write(buf, 0, k);
                left -= k;
            }
        }
    }

    // ---------------------------------------------------------------- util

    static final class Fail extends RuntimeException { Fail(String s) { super(s); } }
    static void fail(String s) { throw new Fail(s); }
    static void say(String s) { System.out.println(s); }

    static byte[] read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream((int) f.length());
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
            return o.toByteArray();
        } finally { in.close(); }
    }
}
