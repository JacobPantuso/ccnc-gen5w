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
 *            Also hands the drive mode popup to ccNC Home (see driveMode() below).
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
 *                 While the screen's own early-camera or reverse flag is set (the two the gate logs as
 *                 "mIsEarlyCamOn : " / "mIsReverseOn : "), MSG_REVEAL is posted again REVEAL_RETRY_MS later instead:
 *                 that check sits in the room of message 9's debug log line (see consentRoom). The 2.1 version had
 *                 no such wait and showed the stock screen over the rear camera picture in R (car, 2026-12-16); its
 *                 output is recognised and upgraded in place to the same bytes as from stock.
 *   usbfiles the stock USB Music app's "No supported files" dialog (popup/a.show(), the branch with that string's id)
 *            -> the dialog's own close step (its listener's onDismiss) without the dialog. ccNC Home shows the message.
 *   lowbattery the EV app's low-battery popup (HKMC_TAppEV3.apk, a plain dex in an APK: see Apk below). Its one launch
 *            site (EV_Service, "lunch Battery Warning Activity") becomes a broadcast with the same extras that ccNC Home
 *            answers with its own popup (see lowbattery() below), and its request that CarPlay give up the screen first
 *            becomes nops (ccNC's popup is an overlay over CarPlay).
 *   callpopup the stock phone app's incoming-call popup (HKMC_BtPhoneContacts.odex, InCallAlert) one window type lower:
 *            still above every app, but under ccNC's call screen. See callpopup() below.
 *   navimap  the stock navigation (HKMC_Navi_ExSL.odex) also draws its home-widget map while ccNC Home is in front, for
 *            ccNC Home's Map card. See navimap() below.
 *   drivemode the vehicle settings app (HKMC_VehicleSetting.odex) sends a drive mode change to the right screen on every
 *            screen, not only over CarPlay and Android Auto. See drivemode() below.
 *   drivealert drivemode, and whatever the car's own drive mode alert setting says. See drivealert() below.
 *   voicekey the stock voice app (HKMC_VoiceHandler.odex) no longer answers the steering wheel voice button
 *            (KEYCODE_SHORTCUT_PTT 264): ccNC Home opens ccNC Voice instead. See voicekey() below.
 *   camview  the stock camera app's surround-view screen (HKMC_RearCamera.odex, AvmMode) stays hidden in P, R and D
 *            while ccNC Camera is in front, which draws over the picture with RCTA and the door icon; stock still runs
 *            the camera and the module, and shows its screen if ccNC Camera isn't in front, for parking assist or a
 *            camera error. Finds everything by what it does, so one tool fits every Gen5W build whose camera app
 *            has stock's shape; anything else stays stock. See camview() below.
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
                System.out.println("usage: DexPatch <volume|sideosd|climate|consent|avoff|usbfiles|lowbattery|callpopup|navimap|drivemode|drivealert|voicekey|camview> <in> <out> | check <mode> <in>");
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
        if (mode.equals("callpopup")) return callpopup(write);
        if (mode.equals("navimap")) return navimap(write);
        if (mode.equals("drivemode")) return drivemode(write);
        if (mode.equals("drivealert")) return drivealert(write);
        if (mode.equals("handover")) {                               // check only: does RightScreenHome hand the drive mode popup to ccNC Home (sideosd), or can it
            int r = driveMode(false);
            if (write || r < 0) throw new Fail("handover: no drive mode hand-over in this file");
            return r == 1 ? DONE : PATCHABLE;
        }
        if (mode.equals("voicekey")) return voicekey(write);
        if (mode.equals("camview")) return camview(write);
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
        int phone = avOffPhone(write);  // same values
        int drive = driveMode(write);   // same values
        int done = view == 0 || phone == 0 || drive == 0 ? -1 : 0;
        for (int[] m : ms) {
            int insns = m[2] + 16;
            if (u2(insns) == 0x0012 && u2(insns + 2) == 0x000f) { done++; continue; }
            if (write) { p2(insns, 0x0012); p2(insns + 2, 0x000f); }
            say("sideosd: " + typeName(methClass(m[0])) + "->" + methName(m[0]) + protoStr(m[0]) + (write ? " -> false" : " patchable"));
        }
        if (view < 0) say("sideosd: no right-screen AV off view call found on this build; left as it is");
        if (phone < 0) say("sideosd: no CarPlay / Android Auto AV off popup call found on this build; left as it is");
        if (drive < 0) say("sideosd: the drive mode popup has another shape on this build; left as it is");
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

    /**
     * The CarPlay / Android Auto panel's own "Off" popup (audio muted with the volume button). It doesn't ask
     * canShowSSOsd: SplitScreenViewConnectivity's connectivitySplitScreenUpdate calls showOsd(3000) when the phone app
     * reports AV off, and showOsd(5000) for everything else (left as it is). Found by shape: in the one method with that
     * log string, a single const/16 vA, 3000 followed by a two-register call with vA as its argument; the call becomes
     * three nops. Returns 1 if already nops, 0 if patched (or patchable), -1 if the shape isn't there.
     */
    int avOffPhone(boolean write) {
        int str = stringIdx("connectivitySplitScreenUpdate isAvModeForeground =  ");
        if (str < 0) return -1;
        int at = -1, state = -1, sites = 0;
        String where = null;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith("Lcom/mobis/splitscreen/right/connectivity/")) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0) continue;
                int insns = m[2] + 16, n = u4(m[2] + 12);
                boolean here = false;
                for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
                    int[] cs = constString(insns, pc, n);
                    if (cs != null && cs[1] == str) here = true;
                    int w = u2(insns + pc * 2);
                    if (!here || (w & 0xff) != 0x13 || u2(insns + pc * 2 + 2) != 3000 || pc + 5 > n) continue;
                    int q = insns + (pc + 2) * 2, i = u2(q), op = i & 0xff;
                    boolean nops = i == 0 && u2(q + 2) == 0 && u2(q + 4) == 0;
                    boolean call = (op == 0x6e || op == 0xf8) && i >> 12 == 2 && (u2(q + 4) >> 4 & 15) == w >> 8;
                    if (op == 0x6e && call) call = protoStr(u2(q + 2)).equals("(I)V") && methClass(u2(q + 2)) == methClass(m[0]);
                    sites++;
                    state = nops ? 1 : call ? 0 : -1;
                    at = q;
                    where = typeName(methClass(m[0])) + "->" + methName(m[0]);
                }
            }
        }
        if (sites != 1 || state < 0) return -1;
        if (state == 1) return 1;
        if (write) { p2(at, 0); p2(at + 2, 0); p2(at + 4, 0); }
        say("sideosd: " + where + " CarPlay / Android Auto AV off popup -> " + (write ? "skipped" : "patchable"));
        return 0;
    }

    /** The drive mode popup's broadcast: its action (the stock class's log tag) and extras, all strings the file already has. */
    static final String DM_ACTION = "SplitScreenViewDriveMode", DM_IMG = "mDriveModeImg", DM_TYPE = "mModeType";
    /** Code units of the log line the hand-over takes the room of. */
    static final int DM_ROOM = 86;

    /*
     * The drive mode popup (SplitScreenViewDriveMode.onDriveModeStatusUpdate). The vehicle settings app decides when it
     * shows (the driver's own alert setting, emergencies, reverse, screen off) and sends the mode; this method copies
     * it into fields, logs them all in one long line, and shows the popup when mIsOsdDisplay is 20:
     *     const-string v0, TAG; ... "mModeTitle " ... invoke-static {v0, v3}, Log.d                      (86 units)
     *     iget v0, this, mIsOsdDisplay; const/16 v3, 20; if-ne v0, v3, +12 (+14 from V015); invoke this.show(); end: iput-boolean v2, ... (two from V015); goto return
     * The log line's room becomes
     *     if (mIsOsdDisplay == 20) { mContext.sendBroadcast(new Intent(DM_ACTION).putExtra(DM_IMG, status.mDriveModeImg)
     *             .putExtra(DM_TYPE, mModeType)); goto end; }
     * and ccNC Home's DriveModePopup answers it. Every other value takes stock's path. The field reads are copied from the
     * method itself. The calls sit where the odex's GC register maps have no line, or one that fits: cvRun checks that.
     * Returns 1 if already done, 0 if patched (or patchable), -1 if the shape isn't there.
     */
    int driveMode(boolean write) {
        int sTag = stringIdx(DM_ACTION), sImg = stringIdx(DM_IMG), sType = stringIdx(DM_TYPE), sTitle = stringIdx("mModeTitle ");
        int sSee = stringIdx("onDriveModeStatusUpdate == status.mDriveModeImg "), sDraw = stringIdx("drawable"), sLogType = stringIdx(" mModeType ");
        int tI = typeIdx("Landroid/content/Intent;"), mInit = methodIdx("Landroid/content/Intent;", "<init>", "(Ljava/lang/String;)V");
        int mPut = methodIdx("Landroid/content/Intent;", "putExtra", "(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;");
        int mSend = methodIdx("Landroid/content/Context;", "sendBroadcast", "(Landroid/content/Intent;)V");
        for (int i : new int[] {sTag, sImg, sType, sTitle, sSee, sDraw, sLogType, tI, mInit, mPut, mSend}) if (i < 0 || i > 0xffff) return -1;
        int cls = -1;
        int[] m = null;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith("Lcom/mobis/splitscreen/right/")) continue;
            for (int[] x : methods(c)) {
                if (x[2] == 0 || !protoStr(x[0]).equals("(Lcom/hkmc/splitaidl/DriveModeSplitStatus;)V") || !refsString(x, sSee)) continue;
                if (m != null) return -1;
                m = x; cls = c;
            }
        }
        if (m == null || u2(m[2]) != 8 || u2(m[2] + 2) != 2 || u2(m[2] + 6) != 0) return -1;   // this = v6, status = v7
        int at = m[2] + 16, n = u4(m[2] + 12), end = -1, img = -1, ctx = -1;
        if (u2(at) != 0x1112 || u2(at + 2) != 0x0212) return -1;                               // v1 = 1, v2 = 0 all through
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            int w = u2(at + 2 * pc);
            if ((w == 0x60f2 || w == 0x6052) && pc + 13 < n && u2(at + 2 * pc + 4) == 0x0313 && u2(at + 2 * pc + 6) == 20
                    && u2(at + 2 * pc + 8) == 0x3033 && (u2(at + 2 * pc + 10) == 12 || u2(at + 2 * pc + 10) == 14)) { if (end >= 0) return -1; end = pc; }
            int[] cs = constString(at, pc, n);
            if (cs == null) continue;
            if (cs[1] == sSee) img = pc + cs[2] + 4;                                              // append, move-result, then the read
            if (cs[1] == sDraw) ctx = pc + cs[2];
        }
        int s = end - DM_ROOM;
        if (s < 0 || img < 0 || ctx < 0 || !dmGet(at, img, 4, 7) || !dmGet(at, ctx, 5, 6)) return -1;
        int go = u2(at + 2 * end + 12), out = end + 9, fin = out;                                 // {this}.show(); then iput-boolean v2, this:
        while (u2(at + 2 * fin) == 0x62f5 || u2(at + 2 * fin) == 0x625c) fin += 2;                // one field to V014, two from V015
        if (go != 0x10f8 && go != 0x106e || u2(at + 2 * end + 16) != 6 || fin - out != u2(at + 2 * end + 10) - 10) return -1;
        // the way out must be the method's return: the units after it look the same but lead back up to the hand-over
        int back = fin + (short) u2(at + 2 * fin + 2);
        if (u2(at + 2 * fin) != 0x0029 || back < 0 || back >= n || u2(at + 2 * back) != 0x000e) return -1;
        int type = s + 25;
        boolean stock = u2(at + 2 * s) == 0x001a && u2(at + 2 * s + 2) == sTag && u2(at + 2 * (s + 7)) == 0x041a && u2(at + 2 * (s + 7) + 2) == sTitle
                && u2(at + 2 * (s + 19)) == 0x041a && u2(at + 2 * (s + 19) + 2) == sLogType && dmGet(at, type, 4, 6)
                && u2(at + 2 * (end - 3)) == 0x2071 && u2(at + 2 * (end - 1)) == 0x0030;
        int typeOp = stock ? u2(at + 2 * type) : u2(at + 2 * (s + 24)), typeF = stock ? u2(at + 2 * type + 2) : u2(at + 2 * (s + 24) + 2);
        if (!stock && !dmGet(at, s + 24, 4, 6)) return -1;
        int[] nu = new int[DM_ROOM], code = {
                u2(at + 2 * end), u2(at + 2 * end + 2), 0x0313, 20,                               // v0 = mIsOsdDisplay; v3 = 20
                0x0412, 0x3033, DM_ROOM - 2 - 5, 0,                                               // v4 = null; if (v0 != v3) goto the last two units
                0x0022, tI, 0x031a, sTag, 0x2070, mInit, 0x0030,                                  // v0 = new Intent(DM_ACTION)
                0x031a, sImg, u2(at + 2 * img), u2(at + 2 * img + 2), 0x306e, mPut, 0x0430,       // v0.putExtra(DM_IMG, status.mDriveModeImg)
                0x031a, sType, typeOp, typeF, 0x306e, mPut, 0x0430,                               // v0.putExtra(DM_TYPE, mModeType)
                u2(at + 2 * ctx) & 0xf0ff | 0x0300, u2(at + 2 * ctx + 2), 0x206e, mSend, 0x0003,  // mContext.sendBroadcast(v0)
                (out - s - 34 & 0xff) << 8 | 0x28};                                               // goto end
        System.arraycopy(code, 0, nu, 0, code.length);                                            // the rest: nops
        nu[DM_ROOM - 2] = 0x0012; nu[DM_ROOM - 1] = 0x0312;                                       // v0 = v3 = null, as stock's check's map line has them
        boolean done = true;
        for (int i = 0; i < nu.length; i++) if (u2(at + 2 * (s + i)) != nu[i]) done = false;
        if (done) return 1;
        if (!stock || !dmGcFits(cls, m, nu, s, end)) return -1;
        if (write) for (int i = 0; i < nu.length; i++) p2(at + 2 * (s + i), nu[i]);
        say("sideosd: drive mode popup -> " + (write ? "broadcast for ccNC Home" : "patchable"));
        return 0;
    }

    /** iget-object[-quick] vReg, vObj at unit pc. */
    private boolean dmGet(int at, int pc, int reg, int obj) {
        int w = u2(at + 2 * pc);
        return (w == (0xf4 | reg << 8 | obj << 12) || w == (0x54 | reg << 8 | obj << 12));
    }

    /** The GC register maps fit code nu at unit s of method m: no line calls a number a reference, none misses the new intent. */
    private boolean dmGcFits(int c, int[] m, int[] nu, int s, int end) {
        java.util.Map<Integer, Integer> map = cvMap(c, m);
        int[] code = new int[u4(m[2] + 12)], st = new int[16];
        for (int i = 0; i < code.length; i++) code[i] = u2(m[2] + 16 + 2 * i);
        System.arraycopy(nu, 0, code, s, nu.length);
        for (int r = 0; r < 8; r++) cvSet(st, r, r > 5 ? K_REF : K_UNK, 0);
        cvSet(st, 1, K_INT | K_KNOWN, 1);
        cvSet(st, 2, K_NUL | K_KNOWN, 0);
        List<String> bad = new ArrayList<String>();
        // iget-object unquickened (0x54) reads like 0xf4 for the check
        for (int i = s; i < end; i++) if ((code[i] & 0xff) == 0x54 && code[i] >> 12 >= 6) code[i] = code[i] & 0xff00 | 0xf4;
        for (int i : new int[] {s, end}) if ((code[i] & 0xff) == 0x52) code[i] = code[i] & 0xff00 | 0xf2;
        cvRun(code, s, end + 2, st, map, bad, new ArrayList<Object[]>(), m);
        for (String b : bad) say("sideosd: drive mode popup: GC map " + b);
        return bad.isEmpty();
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

    static final int POPUP_STOCK = 2008, POPUP_LOW = 2002;

    /*
     * The stock incoming-call popup (com.android.phone.utils InCallAlert). Its createWindow() has
     *     const/16 vX, #2008 (TYPE_SYSTEM_DIALOG); invoke-virtual[-quick] {window, vX}, Window.setType(I)V
     * On Gen5W's PhoneWindowManager that is layer 17, the same as ccNC's TYPE_SYSTEM_ALERT call screen, so whichever was
     * added last is on top. The number becomes 2002 (TYPE_PHONE, layer 3): above every app, under ccNC's windows. The
     * popup itself runs as before and is what the driver sees whenever ccNC's call screen isn't there. The app already
     * holds SYSTEM_ALERT_WINDOW, which that type needs. The method is found by the class's log tag and that shape: the one
     * method under com/android/phone that logs with the tag and sets that type.
     */
    int callpopup(boolean write) {
        int tag = stringIdx("BluetoothInCallAlert");
        if (tag < 0) throw new Fail("callpopup: not the stock phone app this step knows");
        int site = -1, value = 0;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith("Lcom/android/phone/")) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !refsString(m, tag)) continue;
                int at = m[2] + 16, n = u4(m[2] + 12);
                for (int pc = 0; pc < n; pc += width(at, pc, n)) {
                    int w = u2(at + 2 * pc);
                    if ((w & 0xff) != 0x13 || pc + 5 > n) continue;
                    int v = u2(at + 2 * pc + 2), x = w >> 8;
                    if (v != POPUP_STOCK && v != POPUP_LOW) continue;
                    int call = u2(at + 2 * pc + 4), args = u2(at + 2 * pc + 8);   // {window, vX}
                    boolean two = (call >> 12) == 2 && x < 16 && (args >> 4 & 0xf) == x;
                    boolean set = (call & 0xff) == 0xf8 || (call & 0xff) == 0x6e && methName(u2(at + 2 * pc + 6)).equals("setType");
                    if (!two || !set) throw new Fail("callpopup: another code shape");
                    if (site >= 0) throw new Fail("callpopup: the popup's type is set twice");
                    site = at + 2 * pc + 2; value = v;
                }
            }
        }
        if (site < 0) throw new Fail("callpopup: the popup's window type isn't where it should be");
        if (value == POPUP_LOW) return DONE;
        if (write) p2(site, POPUP_LOW);
        say("callpopup: InCallAlert window type " + POPUP_STOCK + (write ? " -> " + POPUP_LOW : " patchable"));
        return PATCHABLE;
    }

    /**
     * drivemode, and the car's own "Drive Mode Change Alert" (Detailed, Simple, None) no longer decides: ccNC Setup has a
     * switch for the popup (ccNC Home's DriveModePopup). An EV6 whose setting said None never showed one. In the same method
     *     packed-switch v0 {1: a small notification, 2: the popup}     (neither for None)
     * becomes "goto the popup". Everything before it stays: ignition or screen off, an emergency call, reverse. Only for
     * cars that send the popup to the right screen (lp-ccnc checks): on others the same way leads to stock's own popup,
     * which must keep to the driver's setting. Where the switch isn't found, the rest goes in alone.
     */
    int drivealert(boolean write) {
        int rest = drivemode(write), str = stringIdx("OSD would be showed up in working VR"), pop = stringIdx("show Popup for mode=");
        if (pop < 0) { say("drivealert: no such popup here; the car's own alert setting stays"); return rest; }
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith("Lcom/android/vehiclesettings/drivemode/")) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !refsString(m, str)) continue;
                int at = m[2] + 16, n = u4(m[2] + 12), site = -1, to = 0, prev = 0;
                boolean done = false;
                for (int pc = 0; pc < n; prev = u2(at + 2 * pc) & 0xff, pc += width(at, pc, n)) {
                    int op = u2(at + 2 * pc), off;
                    if (prev != 0x44 || pc + 3 > n) continue;                                     // after "aget v0, map, alert"
                    boolean sw = (op & 0xff) == 0x2b, go = op == 0x0029 && u2(at + 2 * pc + 4) == 0;
                    if (sw) {
                        int t = pc + u4(at + 2 * pc + 2);
                        if (t < 0 || t + 8 > n || u2(at + 2 * t) != 0x0100 || u2(at + 2 * t + 2) != 2 || u4(at + 2 * t + 4) != 1) continue;
                        off = u4(at + 2 * t + 12);                                                // case 2
                    } else if (go) off = (short) u2(at + 2 * pc + 2);
                    else continue;
                    if (off <= 0 || off > 0x7fff || !startsWith(at, pc + off, n, pop)) continue;
                    if (site >= 0) { say("drivealert: two such places; the car's own alert setting stays"); return rest; }
                    site = at + 2 * pc; to = off; done = go;
                }
                if (site < 0) { say("drivealert: another code shape; the car's own alert setting stays"); return rest; }
                if (done) return rest;
                if (write) { p2(site, 0x0029); p2(site + 2, to); p2(site + 4, 0); }
                say("drivealert: the drive mode popup " + (write ? "-> whatever the car's own alert setting" : "patchable"));
                return PATCHABLE;
            }
        }
        return rest;
    }

    /** The code at {@code pc} soon loads this string (its first few instructions). */
    private boolean startsWith(int at, int pc, int n, int str) {
        for (int k = 0; k < 6 && pc < n; k++) {
            int[] cs = constString(at, pc, n);
            if (cs != null) return cs[1] == str;
            pc += width(at, pc, n);
        }
        return false;
    }

    /**
     * The vehicle settings app's drive mode popup (DriveModeHandleService.showMode, the method with the "OSD would be
     * showed up in working VR" log). On the wide screen it sends the mode to the right screen, twice in the method, as
     *     if (SplitScreenManager.getInstance(ctx).canShowSSOsd() || isDipoForeground() || isGpmForeground()) { ... }
     * and sideosd makes that first answer no, so the popup only came over CarPlay and Android Auto. Here the answer is
     * taken as yes, in this method only: "move-result vX" after the call becomes "const/4 vX, 1" (whichever way it is tested). The call itself stays.
     * What comes before it in the method keeps deciding as in stock: ignition off, screen off, an emergency call and the
     * driver's own alert setting (which {@link #drivealert} takes out as well). The third canShowSSOsd in the class (isConstraintCase, "show it in reverse too", North America
     * only) is left alone. In other regions stock sends the mode in reverse as well, and ccNC Home refuses it there
     * (DriveModePopup.camera). That is why lp-ccnc puts this in only where sideosd's hand-over (driveMode) fits: stock's
     * own popup, which doesn't look, must never get this yes. Only the wide screen with specification 25 or later comes
     * through here; other cars keep stock's own popup activity.
     */
    int drivemode(boolean write) {
        int str = stringIdx("OSD would be showed up in working VR");
        if (str < 0) throw new Fail("drivemode: not the vehicle settings app this step knows");
        List<Integer> sites = new ArrayList<Integer>();
        int done = 0, methods = 0;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith("Lcom/android/vehiclesettings/drivemode/")) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !refsString(m, str)) continue;
                methods++;
                int at = m[2] + 16, n = u4(m[2] + 12);
                for (int pc = 0; pc < n; pc += width(at, pc, n)) {
                    if ((u2(at + 2 * pc) & 0xff) != 0x71 || pc + 9 > n) continue;
                    int mi = u2(at + 2 * pc + 2);
                    if (!typeName(methClass(mi)).equals("Lcom/hkmc/split/manager/SplitScreenManager;") || !methName(mi).equals("getInstance")) continue;
                    int obj = u2(at + 2 * pc + 6), call = u2(at + 2 * pc + 8), set = at + 2 * pc + 14, res = u2(set), test = u2(set + 2), x = res >> 8 & 0xf;
                    boolean asks = (obj & 0xff) == 0x0c && (call == 0x10f8 || call == 0x106e && methName(u2(at + 2 * pc + 10)).equals("canShowSSOsd"))
                            && u2(at + 2 * pc + 12) == obj >> 8 && (test & 0xfe) == 0x38 && test >> 8 == x;     // if-nez / if-eqz vX
                    boolean stock = res == (0x0a | x << 8), yes = res == (0x1012 | x << 8);
                    if (!asks || !stock && !yes) throw new Fail("drivemode: another code shape");
                    if (yes) done++;
                    sites.add(set);
                }
            }
        }
        if (methods != 1 || sites.size() != 2) throw new Fail("drivemode: " + sites.size() + " places in " + methods + " methods, not 2 in 1");
        if (done == 2) return DONE;
        if (write) for (int set : sites) p2(set, 0x1012 | u2(set) & 0x0f00);
        say("drivemode: the drive mode popup " + (write ? "-> on every screen" : "patchable"));
        return PATCHABLE;
    }

    /** What navimap leaves in the room of the launcher2 comparison: the front activity's class name is this long. */
    static final String HOME_CLASS = "dev.ccnc.home.HomeActivity";

    /*
     * The stock navigation draws a live map into the stock home screen's widget (InterfaceService.surfaceCreatedEx), but
     * its render thread only swaps those buffers while the activity in front has one of four class names. That check is a
     * private ()Z method of com/mnsoft/navi:
     *     name = <front activity's class>; if (name == null) return true;
     *     if (name.equals("...launcher3.view.Launcher") || name.equals(EV) || name.equals(N mode)
     *         || name.equals("com.android.launcher2.view.Launcher")) return true;
     *     return <the last activity was a popup>(context);
     * The launcher2 comparison (no Gen5W home screen has that name any more: bin/lp-ccnc checks for Launcher_WP3, whose
     * activity is launcher3's) becomes "name.length() == 26", ccNC Home's class name. The dex holds no string that names
     * ccNC, and one can't be added; another app's activity with a name that long passes too, which only matters while a
     * home screen has handed over a surface, and both homes take theirs back when they leave the front.
     *
     * Eight code units in place, every other check as in stock. The branch back stays at its address and there every
     * register holds the same kind of value as in stock (v1 a number, v2 the previous comparison's string), so the
     * odex's GC register maps stay right; the moved call has no map line.
     */
    int navimap(boolean write) {
        String[] names = {"com.android.launcher3.view.Launcher", "com.hkmc.daudio.app.ev.MainActivity",
                "com.hkmc.app.nmode.ui.NMode_MainActivity", "com.android.launcher2.view.Launcher"};
        int[] ids = new int[4];
        for (int i = 0; i < 4; i++) if ((ids[i] = stringIdx(names[i])) < 0) throw new Fail("navimap: not the stock navigation this step knows");
        int eq = methodIdx("Ljava/lang/String;", "equals", "(Ljava/lang/Object;)Z"), len = methodIdx("Ljava/lang/String;", "length", "()I");
        if (eq < 0 || len < 0) throw new Fail("navimap: no String.equals / length");
        int[] neu = {0x106e, len, 0x0001, 0x010a, 0x01d8, (-HOME_CLASS.length() & 0xff) << 8 | 0x01, 0x0138, 0xffe1};
        int site = -1, state = 0;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith("Lcom/mnsoft/navi/")) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !protoStr(m[0]).equals("()Z") || !refsString(m, ids[2])) continue;
                int at = m[2] + 16, n = u4(m[2] + 12);
                // const/4 v0, 1; context; name (v1); if-nez v1; return v0; then three comparisons, each back to that return
                boolean fits = n == 56 && u2(m[2]) == 4 && u2(m[2] + 2) == 1 && u2(m[2] + 6) == 0 && u2(at) == 0x1012
                        && u2(at + 16) == 0x010c && u2(at + 18) == 0x0139 && u2(at + 20) == 3 && u2(at + 22) == 0x000f;
                for (int i = 0; fits && i < 3; i++) fits = compares(at, 12 + 8 * i, ids[i], eq, 0x020a, 0x0239);
                if (!fits) throw new Fail("navimap: another code shape");
                boolean stock = compares(at, 36, ids[3], eq, 0x010a, 0x0139), done = true;
                for (int i = 0; i < 8; i++) if (u2(at + 2 * (36 + i)) != neu[i]) done = false;
                if (!stock && !done) throw new Fail("navimap: another last comparison");
                if (site >= 0) throw new Fail("navimap: two front-activity checks");
                site = at + 2 * 36; state = done ? DONE : PATCHABLE;
            }
        }
        if (site < 0) throw new Fail("navimap: no front-activity check");
        if (state == DONE) return DONE;
        if (write) for (int i = 0; i < 8; i++) p2(site + 2 * i, neu[i]);
        say("navimap: the widget map's front-activity check " + (write ? "also takes ccNC Home" : "patchable"));
        return PATCHABLE;
    }

    /** const-string v2, str; invoke-virtual {v1, v2}, equals; move-result; if-nez back to code unit 11. */
    private boolean compares(int at, int pc, int str, int eq, int moveResult, int ifNez) {
        int o = at + 2 * pc;
        return u2(o) == 0x021a && u2(o + 2) == str && u2(o + 4) == 0x206e && u2(o + 6) == eq && u2(o + 8) == 0x0021
                && u2(o + 10) == moveResult && u2(o + 12) == ifNez && (short) u2(o + 14) == 11 - (pc + 6);
    }

    static final int PTT = 0x108, PTT_REAR = 0x120, PTT_GONE = 0x7fff0108;

    /*
     * The stock voice app and the steering wheel voice button. The car (automotive-service, ModeKeyDispatcher.
     * handleKeyForService) sends every key, this one included, to every listener of mode 0x76 with metaState 3, and the
     * voice app acts on the button only there: its key listener posts a runnable whose execute()V (the one method with
     * the log line "onKeyForService - no return") switches on the key code,
     *     sparse-switch {0x6, 0x5b, 0x108 PTT, 0x120 rear PTT, 0x126}
     * The 0x108 case is taken out of that table: its key becomes PTT_GONE (no key code; still the largest, so the
     * keys stay sorted) with the same target. A front PTT then goes to the switch's default ("no return": nothing
     * happens); the rear seat's PTT and every other key are handled as before, and so is the button inside the voice
     * app's own screens (their own key handling). ccNC Home's VoiceKey opens ccNC Voice on the button.
     */
    int voicekey(boolean write) {
        final String P = "Lcom/mobis/voicehandler/";
        int sNo = stringIdx("onKeyForService - no return");
        if (sNo < 0) throw new Fail("voicekey: not the stock voice app");
        int[] exec = null;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith(P)) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !methName(m[0]).equals("execute") || !protoStr(m[0]).equals("()V") || !refsString(m, sNo)) continue;
                if (exec != null) throw new Fail("voicekey: two key handlers");
                exec = m;
            }
        }
        if (exec == null) throw new Fail("voicekey: no key handler");
        int at = exec[2] + 16, n = u4(exec[2] + 12), stock = -1, done = -1;
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            if (u2(at + 2 * pc) != 0x0200) continue;
            int k = u2(at + 2 * pc + 2);
            boolean front = false, rear = false, gone = false;
            for (int i = 0; i < k; i++) {
                int key = u2(at + 2 * pc + 4 + 4 * i) | u2(at + 2 * pc + 6 + 4 * i) << 16;
                if (key == PTT) front = true;
                if (key == PTT_REAR) rear = true;
                if (key == PTT_GONE) gone = true;
            }
            if (!rear) continue;
            if (front && !gone) { if (stock >= 0) throw new Fail("voicekey: two PTT switches"); stock = pc; }
            else if (gone && !front) { if (done >= 0) throw new Fail("voicekey: two PTT switches"); done = pc; }
            else if (front) throw new Fail("voicekey: partly patched");
        }
        if (stock < 0 && done >= 0) return DONE;
        if (stock < 0 || done >= 0) throw new Fail("voicekey: no PTT switch");
        int k = u2(at + 2 * stock + 2), ko = at + 2 * stock + 4, to = ko + 4 * k;
        int[] keys = new int[k], tg = new int[k];
        for (int i = 0; i < k; i++) { keys[i] = u2(ko + 4 * i) | u2(ko + 4 * i + 2) << 16; tg[i] = u2(to + 4 * i) | u2(to + 4 * i + 2) << 16; }
        for (int i = 1; i < k; i++) if (keys[i] <= keys[i - 1]) throw new Fail("voicekey: switch keys not sorted");
        if (keys[k - 1] >= PTT_GONE) throw new Fail("voicekey: another switch shape");
        int j = 0, t = 0;
        for (int i = 0; i < k; i++) if (keys[i] == PTT) t = tg[i]; else { if (write) { p4(ko + 4 * j, keys[i]); p4(to + 4 * j, tg[i]); } j++; }
        if (write) { p4(ko + 4 * j, PTT_GONE); p4(to + 4 * j, t); }
        say("voicekey: " + typeName(methClass(exec[0])) + "execute switch @" + stock + (write ? " -> PTT 0x108 not handled" : " patchable"));
        return PATCHABLE;
    }

    static final String LB_ACT = "Lcom/hkmc/daudio/app/ev3/service/popup/LowBatteryActivity;";

    /*
     * The EV app's low-battery popup (HKMC_TAppEV3.odex; the APK itself where another package put the dex back in it). EV_Service decides when (the car's low-SOC alert level rising to
     * 1 or 2 with the ignition on, not charging, no emergency; a short OSD instead in a call, with the rear camera or in valet
     * mode; over CarPlay it first sends DiPO's setoempopupstatus.ACTIVE, which carPlayLend() removes) and starts LowBatteryActivity from exactly one place:
     *     const-class vC, LowBatteryActivity; invoke-direct {vA, vB, vC}, Intent.<init>(Context, Class)V
     *     ... setFlags, the extras ...;      invoke-virtual {vX, vA}, Context.startActivity(Intent)V
     * becomes (same room, same registers)
     *     (in the odex the last one is invoke-virtual-quick {vX, vA}: it has no name, but in that stretch it is the only
     *     call that takes the intent as its argument, and nothing reads a result)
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
                        boolean arg = (x == 0x206e || x == 0x20f8) && r + 3 <= n && (u2(at + 2 * r + 4) >> 4 & 0xf) == va;
                        if (arg && x == 0x206e && u2(at + 2 * r + 2) == (stock ? mStart : mSend)) { call = r; break; }
                        if (arg && x == 0x20f8) {                               // odex: the first call given the intent
                            int nx = r + 3 < n ? u2(at + 2 * r + 6) & 0xff : 0;
                            if (stock && (nx < 0x0a || nx > 0x0c)) call = r;    // no move-result*: startActivity
                            break;
                        }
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
            p2(at + 2 * site[3], 0x206e); p2(at + 2 * site[3] + 2, mSend);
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
    /** While the screen's early-camera or reverse flag is set, MSG_REVEAL is posted again this much later instead of
     *  showing the screen (it would cover the camera picture, a video plane under every window, and can't confirm in R). */
    static final int REVEAL_RETRY_MS = 1000;
    /** Code units of message 9's log line, the room of the camera wait (see consentRoom). */
    static final int ROOM = 26;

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
     *   - the root view starts invisible and MSG_REVEAL shows it REVEAL_MS later, unless the screen has closed; while
     *     its early-camera or reverse flag is set it waits (MSG_REVEAL again in REVEAL_RETRY_MS), so it never covers
     *     the rear camera picture.
     * Everything is found by strings and shape. All edits must be in the stock shape (-> patch) or all in the
     * patched shape (-> done); ccNC's own older outputs (first version, 2.1) only have the reveal replaced; anything
     * else leaves the file alone.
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
        int cls = -1, mGate = -1, gateCode = 0;
        for (int c = 0; c < cdefN; c++) {
            if (!typeName(u4(cdefOff + c * 32)).startsWith(CS_PKG)) continue;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !protoStr(m[0]).equals("()Z") || !refsString(m, sGate)) continue;
                if (mGate >= 0) throw new Fail("consent: more than one gate method");
                cls = c; mGate = m[0]; gateCode = m[2];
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
        // the reveal waits while the rear camera is up: the gate's two camera flags, and message 9's log line as room
        int sEarly = stringIdx(", mIsEarlyCamOn : "), sReverse = stringIdx(", mIsReverseOn : ");
        int sForce = stringIdx("handleMessage : MSG_ENABLE_CONSENTSCREEN_FORCE mScreenEnabled=");
        if (sEarly < 0 || sReverse < 0 || sForce < 0) throw new Fail("consent: the gate's camera flags or message 9's log line are missing");
        int[] cam = consentCamFlags(gateCode, sEarly, sReverse);                  // {early op, early CCCC, reverse op, reverse CCCC}
        int[] room = consentRoom(handle, gate, inv[3], inv[4], cam, mPost, sForce);   // {L, state, A, W}
        int[] rev = consentReveal(handle, gate[0], gate[1], gate[2], inv[3], inv[4], mSetVis, sEnable,
                room[1] == 1 ? room[0] + 1 : -1);                                // {stub T2, A, R, ret, this, state, default target}

        // the reveal as a whole: 0 stock, 1 this version, 2 the 2.1 version (shows over the rear camera), 3 the first version
        int rs;
        if (rev[5] == 0 && room[1] == 0) rs = 0;
        else if (rev[5] == 1 && room[1] == 1 && rev[6] == room[0] + 1 && room[2] == rev[1]) rs = 1;
        else if (rev[5] == 1 && room[1] == 0) rs = 2;
        else if (rev[5] == 2 && room[1] == 0) rs = 3;
        else throw new Fail("consent: partly patched reveal (stub " + rev[5] + ", camera wait " + room[1] + "); left as it is");
        int st = type[1] + gate[6] + hide[3] + inv[6] + post[4] + (rs == 0 ? 0 : 1);   // each 0 stock, 1 patched
        if (st == 6 && rs == 1) return DONE;
        if (st == 6) {                                               // our own older versions: only the reveal changes
            if (write) {
                if (rs == 3) writeReveal(handle, gate, inv, rev, mSetVis);
                writeRoom(handle, gate, rev, room, cam, inv, mPost);
            }
            say("consent: " + E + " has ccNC's " + (rs == 3 ? "first version of the reveal (no null check)" : "2.1 reveal (shows over the rear camera)")
                    + (write ? "; repaired" : ", repairable"));
            return PATCHABLE;
        }
        if (st != 0) throw new Fail("consent: partly patched file (type " + type[1] + ", gate " + gate[6] + ", hide " + hide[3]
                + ", invisible " + inv[6] + ", reveal timer " + post[4] + ", reveal " + rs + "); left as it is");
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
            writeRoom(handle, gate, rev, room, cam, inv, mPost);
        }
        say("consent: " + E + " window type " + TYPE_CONSENT + " -> " + TYPE_SYSTEM_ALERT + (write ? "" : " patchable"));
        say("consent: handleMessage: message " + MSG_GATED + " = if (" + methName(mGate) + "()) " + methName(mConfirm) + "(); message 1 unchanged" + (write ? "" : " (patchable)"));
        say("consent: HIDE_CONSENT_SCREEN -> message " + MSG_GATED + " instead of " + methName(mConfirm) + "()" + (write ? "" : " (patchable)"));
        say("consent: the screen's root view starts invisible; message " + MSG_REVEAL + " shows it again after " + REVEAL_MS + " ms (every "
                + REVEAL_RETRY_MS + " ms more while the rear camera is up)" + (write ? "" : " (patchable)"));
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
     * Patched: message 1 ends with message 2's identical last two instructions, message 2 -> T2+7, the default -> T+11
     * (2.1) or to the camera wait in message 9's log line, which comes here when the camera is down (see consentRoom):
     *     T+10: goto T2+10
     *     T+11: iget-object[-quick] vA, this, root; if-eqz vA, <return vR>;
     *           invoke-virtual {vA, vR}, View.setVisibility(I)V; goto <return vR>      (8 units, up to T2+6)
     * i.e. any message the switch doesn't know (only MSG_REVEAL is ever sent) shows the root view again, or does nothing
     * when the screen has closed and dropped it, and returns false, as the default did. vR holds 0 there (zeroAt):
     * View.VISIBLE and false. Nothing after the default reads vA; message 2 writes vR before reading it.
     *
     * viaRoom: the camera wait's entry when message 9's log line holds it (else -1); the default may go there instead.
     * state: 0 stock, 1 patched, 2 the first version of this edit: no null check, the stub at T2 and message 1's end stock:
     *     T2:   const/4 vR, 0; iget-object[-quick] vA, this, root; invoke-virtual {vA, vR}, setVisibility; goto <return vR>
     */
    int[] consentReveal(int[] m, int T, int S, int pl, int rootOp, int rootC, int mSetVis, int sEnable, int viaRoom) {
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
        } else if (t2 == T2 + 7 && (dt == T + 11 || dt == viaRoom)) {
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
        return new int[] {T2, A, R, ret, self, state, dt};
    }

    /*
     * The gate's two start-up camera flags, from its log line:
     *     const-string vS, ", mIsEarlyCamOn : " (", mIsReverseOn : "); invoke{-quick} {vSB, vS}, append; move-result-object vSB;
     *     iget-boolean / iget-quick vX, this, <flag>; invoke{-quick} {vSB, vX}, append(Z)
     * Both appends must be the same call, and the gate must refuse while the flag is set (iget the same way; if-nez):
     * then the flag is the screen's own "the rear camera is up". -> {early op, early CCCC, reverse op, reverse CCCC}
     */
    int[] consentCamFlags(int code, int sEarly, int sReverse) {
        int insns = code + 16, n = u4(code + 12), self = u2(code) - u2(code + 2), app = -1;
        int[] out = {-1, -1, -1, -1};
        for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
            int[] cs = constString(insns, pc, n);
            if (cs == null || (cs[1] != sEarly && cs[1] != sReverse)) continue;
            int k = cs[1] == sEarly ? 0 : 2, q = pc + cs[2];
            if (out[k] >= 0) throw new Fail("consent: the gate logs a camera flag twice");
            if (q + 9 > n) throw new Fail("consent: the gate's camera flag is out of range");
            int a1 = u2(insns + q * 2), SB = u2(insns + q * 2 + 4) & 0xf;
            if (((a1 & 0xff) != 0x6e && (a1 & 0xff) != 0xf8) || (a1 >> 12) != 2 || u2(insns + q * 2 + 4) != (SB | cs[0] << 4)
                    || u2(insns + (q + 3) * 2) != (0x0c | SB << 8)) throw new Fail("consent: the gate's camera flag log has another shape");
            int ig = u2(insns + (q + 4) * 2), op = ig & 0xff, X = (ig >> 8) & 0xf, off = u2(insns + (q + 5) * 2);
            if ((op != 0xf2 && op != 0x55) || (ig >> 12) != self || self > 15) throw new Fail("consent: the gate doesn't read a camera flag of its own");
            if (op == 0x55 && !typeName(u2(u4(84) + 8 * off + 2)).equals("Z")) throw new Fail("consent: a camera flag isn't a boolean");
            int a2 = u2(insns + (q + 6) * 2);
            if (a2 != (a1 & 0xff | 2 << 12) || u2(insns + (q + 8) * 2) != (SB | X << 4) || (app >= 0 && u2(insns + (q + 7) * 2) != app))
                throw new Fail("consent: the gate's camera flags aren't appended the same way");
            app = u2(insns + (q + 7) * 2);
            out[k] = op; out[k + 1] = off;
        }
        if (out[0] < 0 || out[2] < 0) throw new Fail("consent: the gate doesn't log both camera flags");
        for (int k = 0; k < 4; k += 2) {
            boolean refuses = false;
            for (int pc = 0; pc + 4 <= n; pc += width(insns, pc, n)) {
                int ig = u2(insns + pc * 2), Y = (ig >> 8) & 0xf;
                if ((ig & 0xf0ff) == (out[k] | self << 12) && u2(insns + pc * 2 + 2) == out[k + 1] && (u2(insns + pc * 2 + 4) & 0xf0ff) == (0x39 | Y << 8)) refuses = true;
            }
            if (!refuses) throw new Fail("consent: the gate doesn't refuse while a camera flag is set");
        }
        return out;
    }

    /*
     * Message 9 (MSG_ENABLE_CONSENTSCREEN_FORCE), after its event-log call (c(IJ)V): the debug log line
     *     L:    const-string vT, tag; new-instance vSB, StringBuilder; invoke-direct {vSB}, <init>;
     *           const-string vC, "handleMessage : MSG_ENABLE_CONSENTSCREEN_FORCE mScreenEnabled=";
     *           append(vC); iget vC, this, mScreenEnabled; append(vC); toString; invoke-static {vT, vSB}, Slog.d     (ROOM units)
     *     L+26: iget vZ, this, mScreenEnabled; if-nez vZ, +5; invoke {this}, enable; move vR, vK; goto <return vR>
     * The log line only writes vT, vSB, vC and calls the StringBuilder and Slog.d; L+26 reads none of them before
     * writing it (vK is none of them). Patched (the camera wait, entered from the switch's default):
     *     L:    goto L+26                                                  (message 9 skips the room: only its log line is gone)
     *     L+1:  iget-object[-quick] vA, this, root; if-eqz vA, <return vR>  (the screen has closed: nothing, never re-posted)
     *     L+5:  iget vA, this, early camera; if-nez vA, L+13
     *     L+9:  iget vA, this, reverse; if-eqz vA, T+11                    (camera down: the 2.1 stub shows the root view)
     *     L+13: const/4 vA, MSG_REVEAL; const-wide/16 vW, REVEAL_RETRY_MS; invoke-direct {this, vA, vW, vW+1}, post(IJ)V;
     *           goto <return vR>; nop...
     * vA is the stub's register; vA, vW, vW+1 are locals other than vR. On the default's path only our own code runs,
     * which writes them before reading them, and "return vR" (0: false, as stock's default) reads vR only.
     * -> {L, state (0 stock, 1 patched), A, W} (A, W -1 when stock)
     */
    int[] consentRoom(int[] m, int[] gate, int rootOp, int rootC, int[] cam, int mPost, int sForce) {
        int insns = m[2] + 16, n = u4(m[2] + 12), S = gate[1], R = gate[3], self = gate[4], ret = gate[5], D = S + 3, stub = gate[0] + 11;
        int L = -1, state = -1, A = -1, V = -1;
        for (int pc = 0; pc < n; pc += width(insns, pc, n)) {
            int[] cs = constString(insns, pc, n);
            if (cs != null && cs[1] == sForce) {
                if (L >= 0) throw new Fail("consent: message 9's log line found twice");
                L = pc - 7; state = 0;
            }
            if (u2(insns + pc * 2) == (0x28 | ROOM << 8) && pc + ROOM <= n && (u2(insns + (pc + 1) * 2) & 0xf0ff) == (rootOp | self << 12)
                    && u2(insns + (pc + 2) * 2) == rootC) {
                if (L >= 0) throw new Fail("consent: message 9's log line found twice");
                L = pc; state = 1;
            }
        }
        if (L < 0 || L + ROOM + 10 > n) throw new Fail("consent: no message 9 log line in handleMessage");
        if (u2(m[2] + 4) < 4) throw new Fail("consent: handleMessage has fewer than 4 outgoing slots");
        if (L < gate[0] + 24 && L + ROOM > gate[0]) throw new Fail("consent: message 9's log line overlaps message 1 or 2");
        if (ret >= L && ret < L + ROOM || stub >= L && stub < L + ROOM) throw new Fail("consent: message 9's log line holds the return");
        Set<Integer> wr = new HashSet<Integer>();
        if (state == 0) {
            int pc = L, sb = -1;
            boolean log = false;
            while (pc < L + ROOM) {
                int w = u2(insns + pc * 2), op = w & 0xff, a = (w >> 8) & 0xff, wd = width(insns, pc, n);
                if (log) throw new Fail("consent: message 9's log line goes on after Slog.d");
                if (op == 0x1a && a != sb) wr.add(a);
                else if (op == 0x22 && sb < 0 && typeName(u2(insns + pc * 2 + 2)).equals("Ljava/lang/StringBuilder;")) { sb = a; wr.add(a); }
                else if (op == 0x0c && a == sb) wr.add(a);
                else if ((op == 0xf2 || op >= 0x52 && op <= 0x58) && (w >> 12) == self && (a & 0xf) != sb) wr.add(a & 0xf);
                else if ((op == 0x70 || op == 0x6e || op == 0xf8) && sb >= 0 && (u2(insns + pc * 2 + 4) & 0xf) == sb && (w >> 12) >= 1
                        && (op != 0x70 || typeName(methClass(u2(insns + pc * 2 + 2))).equals("Ljava/lang/StringBuilder;"))) { }
                else if (op == 0x71 && (w >> 12) == 2 && typeName(methClass(u2(insns + pc * 2 + 2))).equals("Landroid/util/Slog;")
                        && methName(u2(insns + pc * 2 + 2)).equals("d") && ((u2(insns + pc * 2 + 4) >> 4) & 0xf) == sb) log = true;
                else throw new Fail("consent: message 9's log line has another shape (0x" + Integer.toHexString(op) + ")");
                pc += wd;
            }
            if (pc != L + ROOM || !log || sb < 0) throw new Fail("consent: message 9's log line has another shape");
        }
        // L+ROOM, the rest of message 9 (the same in both states)
        int t = L + ROOM, ig = u2(insns + t * 2), Z = (ig >> 8) & 0xf, iv = u2(insns + (t + 4) * 2), mv = u2(insns + (t + 7) * 2), gt = u2(insns + (t + 8) * 2);
        if (!((ig & 0xff) == 0xf2 || (ig & 0xff) >= 0x52 && (ig & 0xff) <= 0x58) || (ig >> 12) != self
                || u2(insns + (t + 2) * 2) != (0x39 | Z << 8) || u2(insns + (t + 3) * 2) != 5
                || (iv >> 12) != 1 || W[iv & 0xff] != 3 || ((iv & 0xff) < 0x6e || (iv & 0xff) > 0x72) && ((iv & 0xff) < 0xf8 || (iv & 0xff) > 0xfa)
                || (u2(insns + (t + 6) * 2) & 0xf) != self || (mv & 0xff) != 0x01 || ((mv >> 8) & 0xf) != R || wr.contains(mv >> 12)
                || (gt & 0xff) != 0x28 || t + 8 + (byte) (gt >> 8) != ret)
            throw new Fail("consent: message 9 doesn't end with 'iget; if-nez; enable; move; goto return' after its log line");
        if (state == 1) {
            A = (u2(insns + (L + 1) * 2) >> 8) & 0xf; V = u2(insns + (L + 14) * 2) >> 8;
            int[] u = roomCode(L, A, V, R, self, ret, stub, D, rootOp, rootC, cam, mPost);
            for (int i = 0; i < ROOM; i++) if (u2(insns + (L + i) * 2) != u[i]) throw new Fail("consent: message 9's log line holds code that isn't ours");
        }
        for (int[] j : jumps(m)) {
            if (j[1] <= L || j[1] >= L + ROOM) continue;
            if (state == 1 && (j[0] == L + 7 && j[1] == L + 13 || j[0] == D && j[1] == L + 1)) continue;
            throw new Fail("consent: something jumps into message 9's log line");
        }
        return new int[] {L, state, A, V};
    }

    /* The camera wait's ROOM units at L (see consentRoom); Fail when a register or branch doesn't fit. */
    int[] roomCode(int L, int A, int W, int R, int self, int ret, int stub, int D, int rootOp, int rootC, int[] cam, int mPost) {
        if (A == R || A >= self || W == R || W + 1 == R || W == A || W + 1 == A || W + 1 >= self || W < 0 || self > 15)
            throw new Fail("consent: the camera wait's registers clash");
        if (L + 1 - D < -128 || L + 1 - D > 127 || ret - (L + 19) < -128 || ret - (L + 19) > 127
                || ret - (L + 3) < -32768 || stub - (L + 11) < -32768 || ret - (L + 3) > 32767 || stub - (L + 11) > 32767)
            throw new Fail("consent: message 9's log line is too far from the default");
        int[] u = new int[ROOM];
        u[0] = 0x28 | ROOM << 8;                                                    // goto L+26 (message 9)
        u[1] = rootOp | A << 8 | self << 12; u[2] = rootC;                          // iget-object[-quick] vA, this, root
        u[3] = 0x38 | A << 8; u[4] = (ret - (L + 3)) & 0xffff;                      // if-eqz vA, <return vR>
        u[5] = cam[0] | A << 8 | self << 12; u[6] = cam[1];                         // iget vA, this, early camera
        u[7] = 0x39 | A << 8; u[8] = 6;                                             // if-nez vA, L+13
        u[9] = cam[2] | A << 8 | self << 12; u[10] = cam[3];                        // iget vA, this, reverse
        u[11] = 0x38 | A << 8; u[12] = (stub - (L + 11)) & 0xffff;                  // if-eqz vA, <the stub: show the root view>
        u[13] = 0x12 | A << 8 | (MSG_REVEAL & 0xf) << 12;                           // const/4 vA, MSG_REVEAL
        u[14] = 0x16 | W << 8; u[15] = REVEAL_RETRY_MS;                             // const-wide/16 vW, REVEAL_RETRY_MS
        u[16] = 0x4070; u[17] = mPost; u[18] = self | A << 4 | W << 8 | (W + 1) << 12;   // invoke-direct {this, vA, vW, vW+1}, post(IJ)V
        u[19] = 0x28 | ((ret - (L + 19)) & 0xff) << 8;                              // goto <return vR>
        return u;                                                                   // nop...
    }

    /* The camera wait into message 9's log line, and the switch's default to it. */
    private void writeRoom(int[] handle, int[] gate, int[] rev, int[] room, int[] cam, int[] inv, int mPost) {
        int at = handle[2] + 16, L = room[0], A = rev[1], R = rev[2], self = rev[4], D = gate[1] + 3, W = 0;
        while (W == R || W + 1 == R || W == A || W + 1 == A) W++;
        int[] u = roomCode(L, A, W, R, self, rev[3], gate[0] + 11, D, inv[3], inv[4], cam, mPost);
        for (int i = 0; i < ROOM; i++) p2(at + 2 * (L + i), u[i]);
        p2(at + 2 * D, 0x28 | ((L + 1 - D) & 0xff) << 8);                            // the switch's default -> L+1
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

    // ---------------------------------------------------------------- camview

    static final String AVM = "Lcom/hkmc/system/app/rearcamera/services/AvmMode;";
    static final int CV_HIDDEN = 4;     // View.INVISIBLE: stock only ever sets 0 / 8 on the window, so 4 means "camview hid it"

    /* AvmMode.aI()V, the one place stock shows its window (from E(int), on the UI thread). Stock:
     *     if (fL()) c(17, 300) else aL.show-if-gone;  dJ();  if (mView GONE) mView.setVisibility(VISIBLE);  c(19, 500)
     * camview, same 54 units and registers (v5 = this):
     *     if (fL()) c(17, 300) else aL.setVisibility(VISIBLE);  dJ();
     *     mView.setVisibility(fL() ? VISIBLE : INVISIBLE);  c(36, 0);  c(19, 500)
     * fL() = vehicle-settings camera mode (left stock). Revisions 11..13 also left the parking-assist (RSPA) view (jX)
     * shown; revision 14 hides it too: ccNC Camera draws stock's own RSPA screens (Rspa.java). setVisibility(VISIBLE) on a visible view, and on a visible SurfaceView, changes nothing.
     * Message 36 starts the watchdog below. INVISIBLE takes the window off screen and out of touch like GONE does. */
    static final int[] CV_AI_STOCK = {
        0x0413, 0x0008, 0x0312, 0x1070, 0x08c5, 0x0005, 0x000a, 0x0038, 0x0021, 0x0013, 0x0011, 0x0116, 0x012c,
        0x4070, 0x0889, 0x2105, 0x1070, 0x089c, 0x0005, 0x50f4, 0x0084, 0x10f8, 0x00fd, 0x0000, 0x000a, 0x4033, 0x0007,
        0x50f4, 0x0084, 0x20f8, 0x023a, 0x0030, 0x0013, 0x0013, 0x0116, 0x01f4, 0x4070, 0x0889, 0x2105, 0x000e,
        0x50f4, 0x0070, 0x10f8, 0x00fd, 0x0000, 0x000a, 0x4033, 0xffe2, 0x50f4, 0x0070, 0x20f8, 0x023a, 0x0030, 0xdb28};
    static final int[] CV_AI_NEW = {
        0x0312,                                 //  0 const/4 v3, 0
        0x1070, 0x08c5, 0x0005,                 //  1 invoke-direct {v5} fL()Z
        0x040a,                                 //  4 move-result v4
        0x0438, 0x002b,                         //  5 if-eqz v4, 48
        0x0013, 0x0011, 0x0116, 0x012c,         //  7 v0 = 17, v1:v2 = 300
        0x4070, 0x0889, 0x2105,                 // 11 c(17, 300)
        0x1070, 0x089c, 0x0005,                 // 14 dJ()
        0x50f4, 0x0084,                         // 17 v0 = mView
        0x0439, 0x000b,                         // 19 if-nez v4 (settings camera), 30
        0x0000, 0x0000, 0x0000, 0x0000,         // 21 (was: P only) every gear
        0x0000, 0x0000,                         // 25 (was: v1 = jX) RSPA too: ccNC Camera draws it (revision 14)
        0x0000, 0x0000,                         // 27 (was: if-nez v1, 30)
        0x4312,                                 // 29 const/4 v3, INVISIBLE
        0x20f8, 0x023a, 0x0030,                 // 30 mView.setVisibility(v3)
        0x0313, 0x0024, 0x0116, 0x0000,         // 33 v3 = 36, v1:v2 = 0
        0x4070, 0x0889, 0x2135,                 // 37 c(36, 0): the watchdog's first tick, at once
        0x0313, 0x0013, 0x0116, 0x01f4,         // 40 v3 = 19, v1:v2 = 500
        0x4070, 0x0889, 0x2135,                 // 44 c(19, 500)
        0x000e,                                 // 47 return-void
        0x50f4, 0x0070,                         // 48 v0 = aL (the GL surface)
        0x20f8, 0x023a, 0x0030,                 // 50 aL.setVisibility(VISIBLE)
        0xd928};

    /* aI() as revisions 11..13 wrote it: the RSPA view (jX) left stock's window shown. */
    static final int[] CV_AI_V13 = {
        0x0312, 0x1070, 0x08c5, 0x0005, 0x040a, 0x0438, 0x002b, 0x0013, 0x0011, 0x0116, 0x012c, 0x4070, 0x0889,
        0x2105, 0x1070, 0x089c, 0x0005, 0x50f4, 0x0084, 0x0439, 0x000b, 0x0000, 0x0000, 0x0000, 0x0000, 0x51f2,
        0x0298, 0x0139, 0x0003, 0x4312, 0x20f8, 0x023a, 0x0030, 0x0313, 0x0024, 0x0116, 0x0000, 0x4070, 0x0889,
        0x2135, 0x0313, 0x0013, 0x0116, 0x01f4, 0x4070, 0x0889, 0x2135, 0x000e, 0x50f4, 0x0070, 0x20f8, 0x023a,
        0x0030, 0xd928};

    /* aI() as revisions 8..10 wrote it: hidden in P only, first watchdog tick after 200 ms. */
    static final int[] CV_AI_V10 = {
        0x0312, 0x1070, 0x08c5, 0x0005, 0x040a, 0x0438, 0x002b, 0x0013, 0x0011, 0x0116, 0x012c, 0x4070, 0x0889,
        0x2105, 0x1070, 0x089c, 0x0005, 0x50f4, 0x0084, 0x0439, 0x000b, 0x51f2, 0x03dc, 0x0138, 0x0007, 0x51f2,
        0x0298, 0x0139, 0x0003, 0x4312, 0x20f8, 0x023a, 0x0030, 0x0313, 0x0024, 0x0116, 0x00c8, 0x4070, 0x0889,
        0x2135, 0x0313, 0x0013, 0x0116, 0x01f4, 0x4070, 0x0889, 0x2135, 0x000e, 0x50f4, 0x0070, 0x20f8, 0x023a,
        0x0030, 0xd928};
                                // 53 goto 14

    /* AvmMode's UI handler (P.handleMessage), case 36: stock writes one EventLog entry (1555001) after startPreview.
     * camview revision 11, units T..T+145 (T+146, the case's goto/16 to return, is kept). On entry v0 is the message's
     * copy (Message.obtain(msg)), v8 = this; then v0 = AvmMode, v1 = mView, v2/v3 references or null, ints only in
     * v4..v7 (the GC register maps mark v1 and, at some points, v2/v3). v7 = msg.arg1 = ticks since the watchdog started:
     * aI() starts it at once (sendEmptyMessage: arg1 0), onGearPStatus kicks it when P ends, and it reposts itself every
     * 200 ms with arg1 + 1 (Handler.obtainMessage(III), vtable 0x16; sendMessageDelayed, 0x2a; Message.arg1 @0x2c).
     *   - window GONE: stop.
     *   - module off (aM == 1): the first 10 ticks (2 s) as PARK (it may not be on yet); in R (pg, the reverse signal)
     *     as PARK for as long as it lasts; in P and D the window is set GONE and the watchdog stops. Stock's own hide,
     *     aJ(), only hides a VISIBLE window, so a window camview left INVISIBLE when the camera closed would otherwise
     *     stay, and revision 11 showed it again in D with the module off (car, 2026-12-15 18:57).
     *   - RSPA (jX): no rule of its own since revision 14 (ccNC Camera draws stock's RSPA screens); before, shown.
     *   - error screen (jJ, no camera signal, which only stock's camera device can see): ERROR_SCREEN_ON is broadcast
     *     every tick (stock's own d(String)); ccNC Camera draws the error screen while they keep coming, and stock's own
     *     receiver only re-shows the error it already has (t(1)). The window stays as the other rules say.
     *   - revision 13: RCTA (cB, cC), the door / mirror icon and the emergency-text modes 22/23 (cX) no longer show it;
     *     ccNC Camera draws RCTA and the door icon from the same PgsStatusListener / AvmStatusListener callbacks.
     *   - P (pi): left as it is; isAlphaReady kept set while hidden.
     *   - R / D: ccNC Camera the top activity (stock's own
     *     isTopActivity z.a(Context, String), class name "com.hkmc.intent.action.CAMERA_APP_START"; this odex can't hold a
     *     new string): hidden. Otherwise, while hidden in the first 9 ticks (1.8 s, about 2 s from R; the grace for ccNC Camera to come up:
     *     0.3 s with its process running, 0.9 s from a cold start on the car): CAMERA_APP_START is broadcast (stock's own d(String); ccNC Camera drops repeats) and it stays hidden;
     *     after that it is shown, and the broadcast is sent while stock shows. Revision 17: each tick with ccNC Camera in
     *     front sets the count to 5, so stock shows only once it has been out of front for 4 ticks (0.8 s): an app that
     *     comes up over it in R (CarPlay connecting) and is pushed back at once doesn't flip the screens.
     * aI() hides the window from the start in every gear (but the vehicle-settings camera), so out of P stock's
     * screen shows only when ccNC Camera isn't in front 1.8 s after the camera starts, or later 0.6 to 0.8 s after it
     * goes (crash, close, focus; 200 ms before revision 17), from stock's own handler. Hidden, the window's GL clear surface never
     * draws and startPreview() waits for isAlphaReady (retry every 50 ms): the watchdog sets it from its first tick, so
     * the picture starts as fast as with the window shown. Message 13 is stock's cover-down retry, which skips while the
     * window isn't VISIBLE: resent when the window is shown again. */
    static final int CV_W_LEN = 146;
    static final int[] CV_W_NEW = {
        0x07f2, 0x002c,                             //   0 v7 = msg.arg1 (ticks since the watchdog started; 0 from aI / onGearPStatus)
        0x80f4, 0x001c,                             //   2 v0 = this.v (AvmMode)
        0x01f4, 0x0084,                             //   4 v1 = mView
        0x0212, 0x0312,                             //   6 v2 = v3 = null
        0x10f8, 0x00fd, 0x0001, 0x040a,             //   8 v4 = mView.getVisibility()
        0x0513, 0x0008,                             //  12 v5 = GONE
        0x5432, 0x0084,                             //  14 if-eq v4, v5, END (window closed)
        0x05f2, 0x0330, 0x1612,                     //  16 v5 = aM, v6 = 1
        0x6533, 0x0010,                             //  19 if-ne v5, v6, ON
        0x0613, 0x000a, 0x6734, 0x0039,             //  21 module off: the first 10 ticks (2 s, it may not be on yet) -> PARK
        0x05f2, 0x03d4, 0x0539, 0x0035,             //  25 R (pg, the reverse signal): keep watching -> PARK
        0x0513, 0x0008, 0x20f8, 0x023a, 0x0051,     //  29 P / D: mView.setVisibility(GONE), as stock's aJ() does only to a VISIBLE window
        0x7028,                                     //  34 goto END
        0x05f2, 0x0284, 0x0538, 0x0007,             //  35 jJ (camera error screen) off -> NOERR
        0x031a, 0x0767,                             //  39 v3 = "com.hkmc.intent.action.ERROR_SCREEN_ON"
        0x2071, 0x07ee, 0x0030,                     //  41 AvmMode.a(avm, v3): broadcast it; ccNC Camera draws the error screen (stock gets its own copy: t(1), already shown)
        0x05f2, 0x03dc, 0x0539, 0x0022,             //  44 pi (gear P) -> PARK
        0x031a, 0x075d,                             //  48 v3 = "com.hkmc.intent.action.CAMERA_APP_START"
        0x2071, 0x0dbd, 0x0030, 0x050a,             //  50 v5 = z.a(avm, v3): isTopActivity
        0x0538, 0x000c,                             //  54 if-eqz v5, NOTTOP
        0x3928, 0x0000, 0x0000,                     //  56 ccNC Camera in front -> TOP (the unit past the end)
        0x20f8, 0x023a, 0x0051,                     //  59 mView.setVisibility(INVISIBLE)
        0x1512, 0x05f5, 0x0338,                     //  62 aI (isAlphaReady) = true: hidden, the GL clear surface never draws and startPreview() waits for it
        0x1e28,                                     //  65 goto REPOST
        0x0438, 0x000a,                             //  66 visible -> BC
        0x0613, 0x0009, 0x6735, 0x000e,             //  68 hidden, grace (9 ticks, 1.8 s; about 2 s from R) over -> SHOW
        0x2071, 0x07ee, 0x0030,                     //  72 AvmMode.a(avm, v3): d(String), broadcast CAMERA_APP_START (opens ccNC Camera)
        0xf328,                                     //  75 goto SETAI
        0x2071, 0x07ee, 0x0030,                     //  76 stock showing: broadcast CAMERA_APP_START
        0x1028,                                     //  79 goto REPOST
        0x4512, 0x5432, 0xffed,                     //  80 hidden -> SETAI
        0x0c28,                                     //  83 goto REPOST
        0x0438, 0x000b,                             //  84 visible already -> REPOST
        0x0512, 0x20f8, 0x023a, 0x0051,             //  86 mView.setVisibility(VISIBLE)
        0x0413, 0x000d, 0x2071, 0x0896, 0x0040,     //  90 AvmMode.d(avm, 13): f(13), cover-down retry
        0x0413, 0x0024, 0x2071, 0x088c, 0x0040,     //  95 AvmMode.c(avm, 36): s(36), remove pending
        0x05d8, 0x0107, 0x0612,                     // 100 v5 = ticks + 1, v6 = 0
        0x40f8, 0x0016, 0x6548, 0x020c,             // 103 v2 = obtainMessage(36, ticks + 1, 0)
        0x0616, 0x00c8, 0x40f8, 0x002a, 0x7628,     // 107 sendMessageDelayed(v2, 200)
        0x2228,                                     // 112 goto END
        0x5712,                                     // 113 TOP: v7 = 5: stock shows only after 4 more ticks without ccNC Camera in front
        0x4512, 0x5432, 0xffcb,                     // 114 hidden already -> SETAI
        0xc628};                                    // 117 goto 59 (hide)
    /* case 36 as revisions 14..16 wrote it (stock shown 200 ms after ccNC Camera left the front). */
    static final int[] CV_W_V7 = {
        0x07f2, 0x002c, 0x80f4, 0x001c, 0x01f4, 0x0084, 0x0212, 0x0312, 0x10f8, 0x00fd, 0x0001, 0x040a, 0x0513,
        0x0008, 0x5432, 0x0084, 0x05f2, 0x0330, 0x1612, 0x6533, 0x0010, 0x0613, 0x000a, 0x6734, 0x0039, 0x05f2,
        0x03d4, 0x0539, 0x0035, 0x0513, 0x0008, 0x20f8, 0x023a, 0x0051, 0x7028, 0x05f2, 0x0284, 0x0538, 0x0007,
        0x031a, 0x0767, 0x2071, 0x07ee, 0x0030, 0x05f2, 0x03dc, 0x0539, 0x0022, 0x031a, 0x075d, 0x2071, 0x0dbd,
        0x0030, 0x050a, 0x0538, 0x000c, 0x4512, 0x5432, 0x0005, 0x20f8, 0x023a, 0x0051, 0x1512, 0x05f5, 0x0338,
        0x1e28, 0x0438, 0x000a, 0x0613, 0x0009, 0x6735, 0x000e, 0x2071, 0x07ee, 0x0030, 0xf328, 0x2071, 0x07ee,
        0x0030, 0x1028, 0x4512, 0x5432, 0xffed, 0x0c28, 0x0438, 0x000b, 0x0512, 0x20f8, 0x023a, 0x0051, 0x0413,
        0x000d, 0x2071, 0x0896, 0x0040, 0x0413, 0x0024, 0x2071, 0x088c, 0x0040, 0x05d8, 0x0107, 0x0612, 0x40f8,
        0x0016, 0x6548, 0x020c, 0x0616, 0x00c8, 0x40f8, 0x002a, 0x7628, 0x2228};
    /* case 36 as revision 13 wrote it (RSPA still showed stock's window). */
    static final int[] CV_W_V6 = {
        0x07f2, 0x002c, 0x80f4, 0x001c, 0x01f4, 0x0084, 0x0212, 0x0312, 0x10f8, 0x00fd, 0x0001, 0x040a, 0x0513,
        0x0008, 0x5432, 0x0084, 0x05f2, 0x0330, 0x1612, 0x6533, 0x0010, 0x0613, 0x000a, 0x6734, 0x003d, 0x05f2,
        0x03d4, 0x0539, 0x0039, 0x0513, 0x0008, 0x20f8, 0x023a, 0x0051, 0x7028, 0x05f2, 0x0298, 0x0539, 0x0033,
        0x05f2, 0x0284, 0x0538, 0x0007, 0x031a, 0x0767, 0x2071, 0x07ee, 0x0030, 0x05f2, 0x03dc, 0x0539, 0x0022,
        0x031a, 0x075d, 0x2071, 0x0dbd, 0x0030, 0x050a, 0x0538, 0x000c, 0x4512, 0x5432, 0x0005, 0x20f8, 0x023a,
        0x0051, 0x1512, 0x05f5, 0x0338, 0x1e28, 0x0438, 0x000a, 0x0613, 0x0009, 0x6735, 0x000e, 0x2071, 0x07ee,
        0x0030, 0xf328, 0x2071, 0x07ee, 0x0030, 0x1028, 0x4512, 0x5432, 0xffed, 0x0c28, 0x0438, 0x000b, 0x0512,
        0x20f8, 0x023a, 0x0051, 0x0413, 0x000d, 0x2071, 0x0896, 0x0040, 0x0413, 0x0024, 0x2071, 0x088c, 0x0040,
        0x05d8, 0x0107, 0x0612, 0x40f8, 0x0016, 0x6548, 0x020c, 0x0616, 0x00c8, 0x40f8, 0x002a, 0x7628, 0x1e28};
                                    // 116 goto END                                    // 114 goto END                                    // 140 goto END                                    // 144 goto END                                    // 140 goto END                                    // 141 goto END
                                                    // 113..145 nop; 146 = END (stock goto/16)

    /* case 36 as revision 12 wrote it (RCTA and the door / mirror icon showed stock's window). */
    static final int[] CV_W_V5 = {
        0x07f2, 0x002c, 0x80f4, 0x001c, 0x01f4, 0x0084, 0x0212, 0x0312, 0x10f8, 0x00fd, 0x0001, 0x040a, 0x0513,
        0x0008, 0x5432, 0x0084, 0x05f2, 0x0330, 0x1612, 0x6533, 0x0010, 0x0613, 0x000a, 0x6734, 0x0055, 0x05f2,
        0x03d4, 0x0539, 0x0051, 0x0513, 0x0008, 0x20f8, 0x023a, 0x0051, 0x7028, 0x05f2, 0x026c, 0x0539, 0x004b,
        0x05f2, 0x0264, 0x0539, 0x0047, 0x05f2, 0x0298, 0x0539, 0x0043, 0x05f2, 0x0284, 0x0539, 0x003f, 0x05f2,
        0x0234, 0x0539, 0x003b, 0x05f2, 0x03dc, 0x0539, 0x0033, 0x02f4, 0x0120, 0x10f8, 0x000b, 0x0002, 0x020c,
        0x10f8, 0x0030, 0x0002, 0x020c, 0x0238, 0x0008, 0x10f8, 0x00fd, 0x0002, 0x050a, 0x0538, 0x0025, 0x031a,
        0x075d, 0x2071, 0x0dbd, 0x0030, 0x050a, 0x0538, 0x000c, 0x4512, 0x5432, 0x0005, 0x20f8, 0x023a, 0x0051,
        0x1512, 0x05f5, 0x0338, 0x1d28, 0x0438, 0x0009, 0x5612, 0x6735, 0x000e, 0x2071, 0x07ee, 0x0030, 0xf428,
        0x2071, 0x07ee, 0x0030, 0x1028, 0x4512, 0x5432, 0xffee, 0x0c28, 0x0438, 0x000b, 0x0512, 0x20f8, 0x023a,
        0x0051, 0x0413, 0x000d, 0x2071, 0x0896, 0x0040, 0x0413, 0x0024, 0x2071, 0x088c, 0x0040, 0x05d8, 0x0107,
        0x0612, 0x40f8, 0x0016, 0x6548, 0x020c, 0x0616, 0x00c8, 0x40f8, 0x002a, 0x7628, 0x0628};

    /* case 36 as revision 11 wrote it (module off out of P for 1 s: a hidden window shown, which stock's aJ() never hides). */
    static final int[] CV_W_V4 = {
        0x07f2, 0x002c, 0x80f4, 0x001c, 0x01f4, 0x0084, 0x0212, 0x0312, 0x10f8, 0x00fd, 0x0001, 0x040a, 0x0513,
        0x0008, 0x5432, 0x0084, 0x05f2, 0x0330, 0x1612, 0x6533, 0x0011, 0x5612, 0x6734, 0x0057, 0x05f2, 0x03dc,
        0x0539, 0x0078, 0x4512, 0x5433, 0x0075, 0x0512, 0x20f8, 0x023a, 0x0051, 0x6f28, 0x05f2, 0x026c, 0x0539,
        0x004b, 0x05f2, 0x0264, 0x0539, 0x0047, 0x05f2, 0x0298, 0x0539, 0x0043, 0x05f2, 0x0284, 0x0539, 0x003f,
        0x05f2, 0x0234, 0x0539, 0x003b, 0x05f2, 0x03dc, 0x0539, 0x0033, 0x02f4, 0x0120, 0x10f8, 0x000b, 0x0002,
        0x020c, 0x10f8, 0x0030, 0x0002, 0x020c, 0x0238, 0x0008, 0x10f8, 0x00fd, 0x0002, 0x050a, 0x0538, 0x0025,
        0x031a, 0x075d, 0x2071, 0x0dbd, 0x0030, 0x050a, 0x0538, 0x000c, 0x4512, 0x5432, 0x0005, 0x20f8, 0x023a,
        0x0051, 0x1512, 0x05f5, 0x0338, 0x1d28, 0x0438, 0x0009, 0x5612, 0x6735, 0x000e, 0x2071, 0x07ee, 0x0030,
        0xf428, 0x2071, 0x07ee, 0x0030, 0x1028, 0x4512, 0x5432, 0xffee, 0x0c28, 0x0438, 0x000b, 0x0512, 0x20f8,
        0x023a, 0x0051, 0x0413, 0x000d, 0x2071, 0x0896, 0x0040, 0x0413, 0x0024, 0x2071, 0x088c, 0x0040, 0x05d8,
        0x0107, 0x0612, 0x40f8, 0x0016, 0x6548, 0x020c, 0x0616, 0x00c8, 0x40f8, 0x002a, 0x7628, 0x0528};

    /* case 36 as revision 10 wrote it (out of P stock's window shown first, hidden once ccNC Camera is in front). */
    static final int[] CV_W_V3 = {
        0x80f4, 0x001c, 0x01f4, 0x0084, 0x0212, 0x0312, 0x10f8, 0x00fd, 0x0001, 0x040a, 0x0513, 0x0008, 0x5432,
        0x0086, 0x05f2, 0x0330, 0x1612, 0x6533, 0x000e, 0x05f2, 0x03dc, 0x0539, 0x007d, 0x4512, 0x5433, 0x007a,
        0x0512, 0x20f8, 0x023a, 0x0051, 0x7428, 0x05f2, 0x026c, 0x0539, 0x0044, 0x05f2, 0x0264, 0x0539, 0x0040,
        0x05f2, 0x0298, 0x0539, 0x003c, 0x05f2, 0x0284, 0x0539, 0x0038, 0x05f2, 0x0234, 0x0539, 0x0034, 0x05f2,
        0x03dc, 0x0539, 0x002c, 0x02f4, 0x0120, 0x10f8, 0x000b, 0x0002, 0x020c, 0x10f8, 0x0030, 0x0002, 0x020c,
        0x0238, 0x0008, 0x10f8, 0x00fd, 0x0002, 0x050a, 0x0538, 0x001e, 0x031a, 0x075d, 0x2071, 0x0dbd, 0x0030,
        0x050a, 0x0538, 0x000c, 0x4512, 0x5432, 0x0005, 0x20f8, 0x023a, 0x0051, 0x1512, 0x05f5, 0x0338, 0x1628,
        0x0439, 0x000a, 0x2071, 0x07ee, 0x0030, 0x1028, 0x4512, 0x5432, 0xfff5, 0x0c28, 0x0438, 0x000b, 0x0512,
        0x20f8, 0x023a, 0x0051, 0x0413, 0x000d, 0x2071, 0x0896, 0x0040, 0x0413, 0x0024, 0x2071, 0x088c, 0x0040,
        0x0616, 0x00c8, 0x4071, 0x0854, 0x7640, 0x1828};

    /* case 36 as revision 9 wrote it (P only: the window shown again as soon as P ends). Rewritten to CV_W_NEW. */
    static final int[] CV_W_V2 = {
        0x80f4, 0x001c, 0x01f4, 0x0084, 0x0212, 0x0312, 0x10f8, 0x00fd, 0x0001, 0x040a, 0x4512, 0x5433, 0x0087,
        0x04f2, 0x03dc, 0x0438, 0x0024, 0x04f2, 0x026c, 0x0439, 0x0020, 0x04f2, 0x0264, 0x0439, 0x001c, 0x04f2,
        0x0298, 0x0439, 0x0018, 0x04f2, 0x0284, 0x0439, 0x0014, 0x04f2, 0x0330, 0x1512, 0x5432, 0x006e, 0x05f5,
        0x0338, 0x0413, 0x0024, 0x2071, 0x088c, 0x0040, 0x0616, 0x00c8, 0x4071, 0x0854, 0x7640, 0x6028, 0x0512,
        0x20f8, 0x023a, 0x0051, 0x0413, 0x000d, 0x2071, 0x0896, 0x0040};

    /* case 36 as the first camview (lp-ccnc revision 8, on the car 2026-12-15) wrote it: no isAlphaReady, so the picture
     * never started while hidden. Recognised and rewritten to CV_W_NEW. */
    static final int[] CV_W_V1 = {
        0x80f4, 0x001c, 0x01f4, 0x0084, 0x0212, 0x0312, 0x10f8, 0x00fd, 0x0001, 0x040a, 0x4512, 0x5433, 0x0087,
        0x04f2, 0x03dc, 0x0438, 0x0022, 0x04f2, 0x026c, 0x0439, 0x001e, 0x04f2, 0x0264, 0x0439, 0x001a,
        0x04f2, 0x0298, 0x0439, 0x0016, 0x04f2, 0x0284, 0x0439, 0x0012, 0x04f2, 0x0330, 0x1512, 0x5432, 0x006e,
        0x0413, 0x0024, 0x2071, 0x088c, 0x0040, 0x0616, 0x00c8, 0x4071, 0x0854, 0x7640, 0x6228,
        0x0512, 0x20f8, 0x023a, 0x0051, 0x0413, 0x000d, 0x2071, 0x0896, 0x0040};

    /* AvmMode's SystemListener (x.onGearPStatus(I)V, a binder thread): units 6..31 load the logger and build its log
     * line ("onGearPStatus : " + i). camview: if (i != 1) f(36), so the watchdog runs at once when P ends (it runs on the UI
     * thread; this one can't touch views). pi is set later in this method: if the watchdog runs first it sees P and
     * looks again 200 ms later. */
    static final int[] CV_G_STOCK = {
        0x0512, 0x1412, 0x0313, 0x001d, 0x60f4, 0x0014, 0x00f4, 0x004c,
        0x001a, 0x0168, 0x0122, 0x0199, 0x1070, 0x0e69, 0x0001, 0x021a, 0x0d26, 0x20f8, 0x003b, 0x0021, 0x010c,
        0x20f8, 0x0036, 0x0071, 0x010c, 0x10f8, 0x0007, 0x0001, 0x010c, 0x2071, 0x0712, 0x0010,
        0x4733, 0x0041};
    static final int[] CV_G_NEW = {
        0x0512, 0x1412, 0x0313, 0x001d, 0x60f4, 0x0014,      // 4: v0 = this.v (AvmMode)
        0x4732, 0x0007,                         //  6 if-eq v7(i), v4(1), 13
        0x0113, 0x0024,                         //  8 v1 = 36
        0x2071, 0x0896, 0x0010,                 // 10 AvmMode.d(avm, 36): f(36)
        0x0112, 0x0212,                         // 13 v1 = v2 = null (GC map: the log line's strings were here)
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,   // 15..31 nop
        0x4733, 0x0041};

    /*
     * Any firmware: the CV_* arrays above are the CEEV.CAN 250818 file's code units, kept as the reference. Their
     * operand units (method, string and type indexes, iget/iput-quick field offsets, invoke-virtual-quick vtable slots)
     * differ between firmwares, so each one becomes a symbol (CV_OP: its 250818 value -> what it is), and every symbol is
     * found in the file at hand: methods, strings and types by name; field offsets from stock's own accessor of that field
     * (named) or from the stock instruction that reads it; vtable slots from a stock call of the same method. Opcodes,
     * registers, branches and constants must match unit for unit, so the three methods have stock's shape exactly.
     * A few symbols are "bound": taken from the stock method being rewritten itself (aI's mView / aL reads and its
     * View calls, the log line's operands, the handler's Message.what), and they must then be the same at every use.
     *
     * GC: this odex carries precise register maps (RMAP). cvGc() checks the new code against the file's own maps on
     * every path: at each GC point a map line lists, every register it marks holds a reference or null, a fresh
     * reference (an invoke's result) that is still used is marked, and where the new code leaves stock code the
     * registers it changed are not read, nor marked while still holding an int, before stock writes them.
     * Anything not found, not the same, or not proven: no fit, the file stays stock.
     */
    static final int CV_M = 0, CV_S = 1, CV_T = 2, CV_F = 3, CV_V = 4;
    /* {kind, the CEEV.CAN 250818 value, bound from the rewritten stock code (1) or resolved first (0)} */
    static final int[][] CV_OP = {
        {CV_M, 0x08c5, 1}, {CV_M, 0x0889, 1}, {CV_M, 0x089c, 1}, {CV_M, 0x088c, 0}, {CV_M, 0x0896, 0},          //  0..4
        {CV_M, 0x0854, 0}, {CV_M, 0x00da, 0}, {CV_M, 0x0dbd, 0}, {CV_M, 0x07ee, 0}, {CV_M, 0x00c9, 0},          //  5..9
        {CV_M, 0x0e69, 0}, {CV_M, 0x0712, 1},                                                                   // 10, 11
        {CV_S, 0x075d, 0}, {CV_S, 0x0767, 0}, {CV_S, 0x0d26, 0}, {CV_S, 0x0168, 1}, {CV_T, 0x0199, 0},          // 12..16
        {CV_F, 0x0084, 1}, {CV_F, 0x0070, 1}, {CV_F, 0x03dc, 0}, {CV_F, 0x0298, 0}, {CV_F, 0x026c, 0},          // 17..21
        {CV_F, 0x0264, 0}, {CV_F, 0x0284, 0}, {CV_F, 0x0330, 0}, {CV_F, 0x0234, 0}, {CV_F, 0x03d4, 0},          // 22..26
        {CV_F, 0x0338, 0}, {CV_F, 0x0120, 0}, {CV_F, 0x004c, 1}, {CV_F, 0x001c, 0}, {CV_F, 0x0014, 1},          // 27..31
        {CV_F, 0x002c, 0}, {CV_F, 0x0030, 1},                                                                   // 32, 33
        {CV_V, 0x00fd, 1}, {CV_V, 0x023a, 1}, {CV_V, 0x0016, 0}, {CV_V, 0x002a, 0}, {CV_V, 0x000b, 0},          // 34..38
        {CV_V, 0x0030, 0}, {CV_V, 0x003b, 1}, {CV_V, 0x0036, 1}, {CV_V, 0x0007, 1}};                            // 39..42
    static final String[] CV_NAME = {
        "AvmMode.fL()Z", "AvmMode.c(IJ)V", "AvmMode.dJ()V", "AvmMode.c(AvmMode, I)", "AvmMode.d(AvmMode, I)",
        "AvmMode.b(AvmMode, I, J)", "EventLog.writeEvent", "isTopActivity z.a(Context, String)", "AvmMode.a(AvmMode, String)",
        "Message.obtain(Message)", "StringBuilder.<init>()", "onGearPStatus's log call",
        "CAMERA_APP_START", "ERROR_SCREEN_ON", "\"onGearPStatus : \"", "onGearPStatus's log tag", "StringBuilder",
        "mView", "aL", "pi (gear P)", "jX (RSPA)", "cB (RCTA)", "cC (RCTA)", "jJ (camera error)", "aM (view mode)",
        "cX", "pg (reverse)", "isAlphaReady", "cg (door icon)", "AvmMode's logger", "P's AvmMode", "x's AvmMode",
        "Message.arg1", "Message.what",
        "View.getVisibility", "View.setVisibility", "Handler.obtainMessage(III)", "Handler.sendMessageDelayed",
        "the door icon's iy()", "the door icon's hp()", "StringBuilder.append(String)", "StringBuilder.append(int)",
        "StringBuilder.toString()"};
    static final int CV_FL = 0, CV_CIJ = 1, CV_DJ = 2, CV_CAI = 3, CV_DAI = 4, CV_BAIJ = 5, CV_WE = 6, CV_TOP = 7, CV_BC = 8,
        CV_OBT = 9, CV_SBI = 10, CV_CAS = 12, CV_ESO = 13, CV_GPS = 14, CV_SB = 16, CV_PI = 19, CV_JX = 20, CV_CB = 21,
        CV_CC = 22, CV_JJ = 23, CV_AM = 24, CV_CX = 25, CV_PG = 26, CV_AR = 27, CV_CG = 28, CV_PV = 30, CV_XV = 31,
        CV_ARG1 = 32, CV_WHAT = 33, CV_MVIEW = 17, CV_AL = 18, CV_OMSG = 36, CV_SMD = 37, CV_IY = 38, CV_HP = 39,
        CV_GETVIS = 34, CV_SETVIS = 35;

    /* the handler's first 16 units on 250818: v7..v3 = 3, 2, 1, 8, 0; return if msg is null; v0 = Message.obtain(msg);
     * v1 = v0.what; packed-switch v1 */
    static final int[] CV_H_START = {0x3712, 0x2612, 0x1512, 0x0413, 0x0008, 0x0312, 0x0939, 0x0003, 0x000e, 0x1071, 0x00c9,
        0x0009, 0x000c, 0x01f2, 0x0030, 0x012b};

    /** template -> the same units with every operand unit replaced by 0x10000 | its symbol */
    static int[] cvSym(int[] t) { return cvSym(t, CV_OP); }

    static int[] cvSym(int[] t, int[][] ops) {
        int[] r = t.clone();
        for (int pc = 0; pc < t.length; ) {
            int op = t[pc] & 0xff, k = -1;
            if (op == 0x1a) k = CV_S;
            else if (op == 0x22) k = CV_T;
            else if (op >= 0x6e && op <= 0x72 || op >= 0x74 && op <= 0x78) k = CV_M;
            else if (op >= 0xf2 && op <= 0xf7) k = CV_F;
            else if (op >= 0xf8 && op <= 0xfb) k = CV_V;
            else if (op == 0x1b || op == 0x1c || op == 0x1f || op == 0x20 || op >= 0x23 && op <= 0x26 || op >= 0x52 && op <= 0x6d || op >= 0xe3)
                throw new IllegalStateException("camview template: op " + Integer.toHexString(op) + " has an operand with no symbol");
            if (k >= 0) {
                int s = -1;
                for (int i = 0; i < ops.length; i++) if (ops[i][0] == k && ops[i][1] == t[pc + 1]) s = i;
                if (s < 0) throw new IllegalStateException("camview template: no symbol for " + Integer.toHexString(t[pc + 1]));
                r[pc + 1] = 0x10000 | s;
            }
            pc += op == 0 ? 1 : W[op];
        }
        return r;
    }

    /** Does the code at <at> hold template t (len units, nops past its end)? Binds what it may; env changes only on a match. */
    boolean cvMatch(int at, int[] t, int len, int[] env) { return cvMatch(at, t, len, env, CV_OP); }

    boolean cvMatch(int at, int[] t, int len, int[] env, int[][] ops) {
        int[] e = env.clone();
        for (int i = 0; i < len; i++) {
            int want = i < t.length ? t[i] : 0, got = u2(at + 2 * i);
            if (want < 0x10000) { if (got != want) return false; continue; }
            int s = want & 0xffff;
            if (e[s] < 0) { if (ops[s][2] == 0) return false; e[s] = got; }
            else if (e[s] != got) return false;
        }
        System.arraycopy(e, 0, env, 0, e.length);
        return true;
    }

    /** template t's units for this file (len units, nops past its end) */
    int[] cvEmit(int[] t, int len, int[] env) { return cvEmit(t, len, env, CV_NAME); }

    int[] cvEmit(int[] t, int len, int[] env, String[] names) {
        int[] r = new int[len];
        for (int i = 0; i < len && i < t.length; i++) {
            if (t[i] < 0x10000) { r[i] = t[i]; continue; }
            int s = t[i] & 0xffff;
            if (env[s] < 0 || env[s] > 0xffff) throw new Fail("camview: " + names[s] + " not found in this firmware");
            r[i] = env[s];
        }
        return r;
    }

    /** template t with any operand not found as 0: for the GC check, which only looks at opcodes and registers */
    static int[] cvEmitLoose(int[] t, int[] env) {
        int[] r = new int[t.length];
        for (int i = 0; i < t.length; i++) r[i] = t[i] < 0x10000 ? t[i] : Math.max(0, env[t[i] & 0xffff]) & 0xffff;
        return r;
    }

    /** the one class that defines name+proto (with code) shaped like one of the templates (n units, regs registers, ins
     *  in) and holds an AvmMode as its only reference field, or -1 */
    int cvOwner(String name, String proto, int n, int regs, int ins, int[][] shapes, int[] env) {
        return cvOwner(AVM, CV_OP, name, proto, n, regs, ins, shapes, env);
    }

    int cvOwner(String owner, int[][] ops, String name, String proto, int n, int regs, int ins, int[][] shapes, int[] env) {
        int r = -1;
        for (int c = 0; c < cdefN; c++) {
            boolean like = false;
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !methName(m[0]).equals(name) || !protoStr(m[0]).equals(proto)) continue;
                if (n >= 0 && u4(m[2] + 12) != n || u2(m[2]) != regs || u2(m[2] + 2) != ins) continue;
                for (int[] t : shapes) like |= cvMatch(m[2] + 16, t, t.length, env.clone(), ops);
            }
            if (!like) continue;
            List<String> refs = cvRefFields(c);
            if (refs.size() != 1 || !refs.get(0).equals(owner)) continue;
            if (r >= 0) return -1;
            r = c;
        }
        return r;
    }

    /* Stock case 36, after startPreview: one EventLog entry (1555001) of the camera state, read through AvmMode's
     * getters; its op codes as on every known firmware. */
    static final String CV_W_OPS = "14 13 23 f4 71 0a 71 0c 4d f4 71 0c f8 0c 44 71 0c 4d f4 71 0c f8 0c 44 71 0c 4d f4 71 0c "
            + "f8 0c 44 71 0c 4d 12 f4 71 0c f8 0c 44 71 0c 4d 12 f4 71 0a 71 0c 4d 12 f4 71 0a 71 0c 4d 12 f4 71 0a 71 0c 4d f4 71 "
            + "0b 71 0c 4d 71";

    /** Is stock case 36 (units T..T+146 of handler h) that log line and nothing else? The op codes must be CV_W_OPS; its
     *  static calls only AvmMode getters (iget-quick off its argument, return it), valueOf boxing and writeEvent; its
     *  one-word virtual calls only on what a getter returned. Removing it then removes no side effect. */
    boolean cvEventOnly(int cA, int[] h, int T, int mWE) {
        int at = h[2] + 16, n = u4(h[2] + 12);
        StringBuilder ops = new StringBuilder();
        for (int pc = T; pc < T + CV_W_LEN; pc += width(at, pc, n)) {
            int w = u2(at + 2 * pc), op = w & 0xff;
            ops.append(ops.length() == 0 ? "" : " ").append(String.format("%02x", op));
            if (op == 0xf8 && (w >> 12 != 1 || (u2(at + 2 * (pc + 3)) & 0xff) != 0x0c)) return false;
            if (op != 0x71) continue;
            int mi = u2(at + 2 * pc + 2);
            String cl = typeName(methClass(mi)), nm = methName(mi);
            if (mi == mWE || nm.equals("valueOf") && (cl.equals("Ljava/lang/Integer;") || cl.equals("Ljava/lang/Long;") || cl.equals("Ljava/lang/Boolean;"))) continue;
            int[] g = null;
            if (methClass(mi) == u4(cdefOff + cA * 32)) for (int[] m : methods(cA)) if (m[0] == mi) g = m;
            if (g == null || g[2] == 0 || (g[1] & 8) == 0 || u4(g[2] + 12) != 3) return false;
            int u0 = u2(g[2] + 16), u2r = u2(g[2] + 20), arg = u2(g[2]) - u2(g[2] + 2), o = u0 & 0xff;   // vX = arg.f; return vX
            if (u2(g[2] + 2) != 1 || (u0 >> 8 & 15) != 0 || u0 >> 12 != arg
                    || !(o == 0xf2 && u2r == 0x000f || o == 0xf3 && u2r == 0x0010 || o == 0xf4 && u2r == 0x0011)) return false;
        }
        return ops.toString().equals(CV_W_OPS);
    }

    /** class c's instance field layout for a known superclass size base: offset -> "name:type" */
    java.util.Map<Integer, String> cvLayoutOf(int c, int base) {
        List<String> nm = new ArrayList<String>(), ty = new ArrayList<String>();
        int cd = u4(cdefOff + c * 32 + 24), fieldOff = u4(84);
        if (cd == 0) return new java.util.HashMap<Integer, String>();
        pos = cd;
        int sf = uleb(), inf = uleb();
        uleb(); uleb();
        for (int i = 0; i < sf; i++) { uleb(); uleb(); }
        int idx = 0;
        for (int i = 0; i < inf; i++) {
            idx += uleb(); uleb();
            int save = pos;
            nm.add(str(u4(fieldOff + 8 * idx + 4)));
            ty.add(typeName(u2(fieldOff + 8 * idx + 2)));
            pos = save;
        }
        return cvLayoutAt(nm.toArray(new String[0]), ty.toArray(new String[0]), base);
    }

    /** does method m call (invoke-static) one of the setters (method idx -> field) that writes field off? */
    boolean cvSets(int[] m, java.util.Map<Integer, Integer> setters, int off) {
        if (m == null || off < 0) return false;
        int at = m[2] + 16, n = u4(m[2] + 12);
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            Integer f = (u2(at + 2 * pc) & 0xff) == 0x71 ? setters.get(u2(at + 2 * pc + 2)) : null;
            if (f != null && f == off) return true;
        }
        return false;
    }

    /** does AvmMode's one method that loads string s write field off on this (iput-quick)? */
    boolean cvWrites(String s, int off) {
        int str = stringIdx(s), cA = classDef(AVM);
        int[] mm = null;
        for (int[] m : methods(cA)) {
            if (m[2] == 0 || !refsString(m, str)) continue;
            if (mm != null) return false;
            mm = m;
        }
        if (mm == null) return false;
        int at = mm[2] + 16, n = u4(mm[2] + 12), self = u2(mm[2]) - u2(mm[2] + 2);
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            int w = u2(at + 2 * pc);
            if ((w & 0xff) == 0xf5 && w >> 12 == self && u2(at + 2 * pc + 2) == off) return true;
        }
        return false;
    }

    /** the method index of the one method, in any class, with this proto that loads string s, or -1 */
    int cvByString(String s, String proto) {
        int str = stringIdx(s), r = -1;
        if (str < 0) return -1;
        for (int c = 0; c < cdefN; c++)
            for (int[] m : methods(c)) {
                if (m[2] == 0 || !protoStr(m[0]).equals(proto) || !refsString(m, str)) continue;
                if (r >= 0 || (m[1] & 8) == 0) return -1;            // static: the new code calls it with invoke-static
                r = m[0];
            }
        return r;
    }

    /** class c's one method (of proto, if not null) whose code starts with u (whole: is exactly u), -1 units = any; or null */
    int[] cvOnly(int c, String proto, int[] u, boolean whole) {
        int[] r = null;
        for (int[] m : methods(c)) {
            if (m[2] == 0 || proto != null && !protoStr(m[0]).equals(proto)) continue;
            int n = u4(m[2] + 12);
            if (whole && n != u.length) continue;
            if (proto != null ? !cvStarts(m, u) : cvFindIn(m, u) < 0) continue;
            if (r != null) return null;
            r = m;
        }
        return r;
    }

    boolean cvStarts(int[] m, int[] u) {
        if (u4(m[2] + 12) < u.length) return false;
        for (int i = 0; i < u.length; i++) if (u[i] >= 0 && u2(m[2] + 16 + 2 * i) != u[i]) return false;
        return true;
    }

    /** the one method in the whole file holding u once (-1 units = any): {method idx, access, code_off, where}, or null */
    int[] cvAny(int[] u) {
        int[] r = null;
        for (int c = 0; c < cdefN; c++)
            for (int[] m : methods(c)) {
                if (m[2] == 0) continue;
                int at = cvFindIn(m, u);
                if (at < 0) continue;
                if (r != null) return null;
                r = new int[] {m[0], m[1], m[2], at};
            }
        return r;
    }

    /** dump(): label; the field printed after it: const-string vX, label; invoke-virtual-quick append; move-result-object;
     *  iget-quick vY, this, @off. The offset, or -1 (none, or the label twice) */
    int cvDumped(int[] dump, String label) {
        int s = stringIdx(label), r = -1;
        if (dump == null || s < 0) return -1;
        int at = dump[2] + 16, n = u4(dump[2] + 12), self = u2(dump[2]) - u2(dump[2] + 2);
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            if ((u2(at + 2 * pc) & 0xff) != 0x1a || u2(at + 2 * pc + 2) != s) continue;
            int q = pc + 2;
            if (q + 6 > n || (u2(at + 2 * q) & 0xff) != 0xf8 || (u2(at + 2 * (q + 3)) & 0xff) != 0x0c) return -1;
            int w = u2(at + 2 * (q + 4));
            if ((w & 0xff) != 0xf2 || w >> 12 != self || r >= 0) return -1;
            r = u2(at + 2 * (q + 5));
        }
        return r;
    }

    /** In AvmMode's one method that loads string s: op 0xf5 = the one field it writes on this (from a const/4 0 register);
     *  op 0xf2 = the first field it reads on this right after the string (within 4 instructions). The offset, or -1. */
    int cvFieldNear(String s, int op) { return cvFieldNear(classDef(AVM), s, op); }

    int cvFieldNear(int cA, String s, int op) {
        int str = stringIdx(s);
        if (str < 0 || cA < 0) return -1;
        int[] mm = null;
        for (int[] m : methods(cA)) {
            if (m[2] == 0 || !refsString(m, str)) continue;
            if (mm != null) return -1;
            mm = m;
        }
        if (mm == null) return -1;
        int at = mm[2] + 16, n = u4(mm[2] + 12), self = u2(mm[2]) - u2(mm[2] + 2), r = -1, after = -1;
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            int w = u2(at + 2 * pc), o = w & 0xff;
            if (o == 0x1a && u2(at + 2 * pc + 2) == str) { after = 0; continue; }
            if (op == 0xf2) {
                if (after < 0) continue;
                if (o == 0xf2 && w >> 12 == self) return u2(at + 2 * pc + 2);
                if (++after > 4) return -1;
            } else if ((o == 0xf5 || o == 0xf4 || o == 0xf6 || o == 0xf7) && w >> 12 == self && o == 0xf5) {
                if (r >= 0) return -1;
                int A = (w >> 8) & 15;
                boolean zero = false;                                 // const/4 vA, 0 somewhere before
                for (int q = 0; q < pc; q += width(at, q, n)) if (u2(at + 2 * q) == (0x12 | A << 8)) zero = true;
                if (!zero) return -1;
                r = u2(at + 2 * pc + 2);
            } else if ((o == 0xf6 || o == 0xf7) && w >> 12 == self) return -1;
        }
        return r;
    }

    /**
     * AvmMode's instance fields as Dalvik lays them out (Class.cpp computeFieldOffsets: references first, then one
     * 32-bit field to align, then 64-bit fields, then the rest; swaps as it goes). The superclass's size isn't in this
     * file: it is the one that puts field <anchor> at offset <at>. offset -> "name:type"
     */
    java.util.Map<Integer, String> cvLayout(int c, String anchor, int at) {
        List<String> nm = new ArrayList<String>(), ty = new ArrayList<String>();
        int cd = u4(cdefOff + c * 32 + 24), fieldOff = u4(84);
        pos = cd;
        int sf = uleb(), inf = uleb();
        uleb(); uleb();
        for (int i = 0; i < sf; i++) { uleb(); uleb(); }
        int idx = 0;
        for (int i = 0; i < inf; i++) {
            idx += uleb(); uleb();
            int save = pos;
            nm.add(str(u4(fieldOff + 8 * idx + 4)));
            ty.add(typeName(u2(fieldOff + 8 * idx + 2)));
            pos = save;
        }
        java.util.Map<Integer, String> r = null;
        for (int base = 8; base <= 0x2000; base += 4) {
            java.util.Map<Integer, String> l = cvLayoutAt(nm.toArray(new String[0]), ty.toArray(new String[0]), base);
            String a = l.get(at);
            if (a == null || !a.startsWith(anchor + ":")) continue;
            if (r != null && !r.equals(l)) throw new Fail("camview: " + typeName(u4(cdefOff + c * 32)) + "'s field layout is ambiguous");
            r = l;
        }
        if (r == null) throw new Fail("camview: " + typeName(u4(cdefOff + c * 32)) + "'s field layout doesn't put " + anchor + " where stock reads it");
        return r;
    }

    static java.util.Map<Integer, String> cvLayoutAt(String[] nm, String[] ty, int base) {
        int n = ty.length, fo = base, i, j = n - 1;
        String[] t = ty.clone(), na = nm.clone();
        int[] off = new int[n];
        for (i = 0; i < n; i++) {
            char c = t[i].charAt(0);
            if (c != '[' && c != 'L') {
                while (j > i) {
                    int k = j--;
                    char rc = t[k].charAt(0);
                    if (rc == '[' || rc == 'L') { cvSwap(t, na, i, k); c = rc; break; }
                }
            }
            if (c != '[' && c != 'L') break;
            off[i] = fo; fo += 4;
        }
        if (i != n && (fo & 4) != 0) {
            char c = t[i].charAt(0);
            if (c != 'J' && c != 'D') { off[i] = fo; fo += 4; i++; }
            else {
                boolean found = false;
                j = n - 1;
                while (j > i) {
                    int k = j--;
                    char rc = t[k].charAt(0);
                    if (rc != 'J' && rc != 'D') { cvSwap(t, na, i, k); off[i] = fo; fo += 4; found = true; i++; break; }
                }
                if (!found) fo += 4;
            }
        }
        j = n - 1;
        for (; i < n; i++) {
            char c = t[i].charAt(0);
            if (c != 'D' && c != 'J') {
                while (j > i) {
                    int k = j--;
                    char rc = t[k].charAt(0);
                    if (rc == 'D' || rc == 'J') { cvSwap(t, na, i, k); c = rc; break; }
                }
            }
            off[i] = fo; fo += 4;
            if (c == 'J' || c == 'D') fo += 4;
        }
        java.util.Map<Integer, String> r = new java.util.HashMap<Integer, String>();
        for (i = 0; i < n; i++) r.put(off[i], na[i] + ":" + t[i]);
        return r;
    }

    static void cvSwap(String[] t, String[] na, int a, int b) {
        String x = t[a]; t[a] = t[b]; t[b] = x;
        x = na[a]; na[a] = na[b]; na[b] = x;
    }

    /** the field at offset off in layout l has type t */
    static boolean cvTyped(java.util.Map<Integer, String> l, int off, String t) {
        String f = l.get(off);
        return f != null && f.endsWith(":" + t);
    }

    /** where u (with -1 = any unit) occurs in method m: the code unit index of the only match, or -1 (none or several) */
    int cvFindIn(int[] m, int[] u) {
        if (m == null) return -1;
        int n = u4(m[2] + 12), at = m[2] + 16, r = -1;
        for (int i = 0; i + u.length <= n; i++) {
            int k = 0;
            while (k < u.length && (u[k] < 0 || u2(at + 2 * (i + k)) == u[k])) k++;
            if (k == u.length) { if (r >= 0) return -1; r = i; }
        }
        return r;
    }

    /** the type descriptors of class c's instance fields that hold references */
    List<String> cvRefFields(int c) {
        List<String> r = new ArrayList<String>();
        int cd = u4(cdefOff + c * 32 + 24), fieldOff = u4(84);
        if (cd == 0) return r;
        pos = cd;
        int sf = uleb(), inf = uleb();
        uleb(); uleb();
        for (int i = 0; i < sf; i++) { uleb(); uleb(); }
        int idx = 0;
        for (int i = 0; i < inf; i++) {
            idx += uleb(); uleb();
            int save = pos;
            String t = typeName(u2(fieldOff + 8 * idx + 2));
            pos = save;
            if (t.startsWith("L") || t.startsWith("[")) r.add(t);
        }
        return r;
    }

    /** the one offset every iget-object-quick on <this> in method m uses, or -1 */
    int cvThisField(int[] m) {
        int at = m[2] + 16, n = u4(m[2] + 12), self = u2(m[2]) - u2(m[2] + 2), r = -1;
        for (int pc = 0; pc < n; pc += width(at, pc, n)) {
            int w = u2(at + 2 * pc);
            if ((w & 0xff) != 0xf4 || w >> 12 != self) continue;
            int off = u2(at + 2 * pc + 2);
            if (r >= 0 && r != off) return -1;
            r = off;
        }
        return r;
    }

    /** Class c's own message helpers on its UI handler field H: s(i) = if (H.hasMessages(i)) H.removeMessages(i);
     *  f(i) = if (!H.sendEmptyMessage(i)) log; d(s) = send the broadcast Intent(s); and the static accessors that call
     *  them. {H's offset, s's accessor, f's accessor, d's accessor} (method indexes). */
    int[] cvMsgHelpers(int cA, String cls, String nm) { return cvMsgHelpers(cA, cls, nm, null, null); }

    /** the same, H's type given (lay: the class's field layout) when the class has two handlers with such helpers */
    int[] cvMsgHelpers(int cA, String cls, String nm, java.util.Map<Integer, String> lay, String hType) {
        // f on the UI handler H: the class has other handlers (RearMode: an f look-alike on another one), but only H
        // has s as well
        int[] fM = null, sM = null;
        int hF = -1;
        for (int[] m : methods(cA)) {
            if (m[2] == 0 || !protoStr(m[0]).equals("(I)V") || !cvStarts(m, new int[] {0x20f4, -1, 0x20f8, -1, 0x0030, 0x000a, 0x0039, 0x000b, 0x20f4})) continue;
            int f = u2(m[2] + 18);
            if (lay != null && !cvTyped(lay, f, hType)) continue;
            int[] s = cvOnly(cA, "(I)V", new int[] {0x10f4, f, 0x20f8, -1, 0x0020, 0x000a, 0x0038, 0x0007, 0x10f4, f, 0x20f8, -1, 0x0020, 0x000e}, true);
            if (s == null) continue;
            if (fM != null) throw new Fail("camview: " + nm + " has two message helper sets");
            fM = m; sM = s; hF = f;
        }
        int tIntent = typeIdx("Landroid/content/Intent;"), mIntent = methodIdx("Landroid/content/Intent;", "<init>", "(Ljava/lang/String;)V");
        int[] dM = tIntent < 0 || mIntent < 0 ? null : cvOnly(cA, "(Ljava/lang/String;)V",
                new int[] {0x0022, tIntent, 0x2070, mIntent, 0x0050, 0x10f8, -1, 0x0004, 0x010c, 0x20f8, -1, 0x0001}, false);
        if (sM == null || fM == null || dM == null) throw new Fail("camview: " + nm + "'s message helpers not found");
        int slotSend = u2(fM[2] + 22);                          // sendEmptyMessage is neither hasMessages nor removeMessages
        if (slotSend == u2(sM[2] + 22) || slotSend == u2(sM[2] + 38) || u2(sM[2] + 22) == u2(sM[2] + 38))
            throw new Fail("camview: " + nm + "'s message helpers call the same Handler method");
        int[] cM = cvOnly(cA, "(" + cls + "I)V", new int[] {0x2070, sM[0], 0x0010, 0x000e}, true);
        int[] dAM = cvOnly(cA, "(" + cls + "I)V", new int[] {0x2070, fM[0], 0x0010, 0x000e}, true);
        int[] aM = cvOnly(cA, "(" + cls + "Ljava/lang/String;)V", new int[] {0x2070, dM[0], 0x0010, 0x000e}, true);
        if (cM == null || dAM == null || aM == null) throw new Fail("camview: " + nm + "'s accessors of its message helpers not found");
        return new int[] {hF, cM[0], dAM[0], aM[0]};
    }

    int camview(boolean write) {
        try {
            return camview0(write);
        } catch (Fail f) {
            throw f;
        } catch (RuntimeException e) {
            throw new Fail("camview: unexpected code layout (" + e + "); left stock");
        }
    }

    private int camview0(boolean write) {
        int cA = classDef(AVM);
        if (cA < 0) throw new Fail("camview: not the stock camera app (no AvmMode)");
        int[] env = new int[CV_OP.length];
        java.util.Arrays.fill(env, -1);
        // framework methods, strings and types: by name
        env[CV_WE] = methodIdx("Landroid/util/EventLog;", "writeEvent", "(I[Ljava/lang/Object;)I");
        env[CV_OBT] = methodIdx("Landroid/os/Message;", "obtain", "(Landroid/os/Message;)Landroid/os/Message;");
        env[CV_SBI] = methodIdx("Ljava/lang/StringBuilder;", "<init>", "()V");
        env[CV_CAS] = stringIdx("com.hkmc.intent.action.CAMERA_APP_START");
        env[CV_ESO] = stringIdx("com.hkmc.intent.action.ERROR_SCREEN_ON");
        env[CV_GPS] = stringIdx("onGearPStatus : ");
        env[CV_SB] = typeIdx("Ljava/lang/StringBuilder;");
        env[CV_BAIJ] = methodIdx(AVM, "b", "(" + AVM + "IJ)V");    // revisions 8..10 only (they only ever ran on 250818)
        // ProGuard's names (classes x and P, AvmMode's methods and fields) differ between firmwares: everything below is
        // found by what it does. x: AvmMode's SystemListener; P: its UI handler (each holds the AvmMode, nothing else)
        int cP = cvOwner("handleMessage", "(Landroid/os/Message;)V", -1, 10, 2, new int[][] {cvSym(CV_H_START)}, env);
        if (cP < 0) throw new Fail("camview: AvmMode's UI handler not found");
        // stock's isTopActivity(Context, String): the method that logs "isTopActivity() : parameter error."
        env[CV_TOP] = cvByString("isTopActivity() : parameter error.", "(Landroid/content/Context;Ljava/lang/String;)Z");
        if (env[CV_TOP] < 0) throw new Fail("camview: isTopActivity is not in this firmware");
        // AvmMode's own message helpers on its handler field H: s(i) = if (H.hasMessages(i)) H.removeMessages(i);
        // f(i) = if (!H.sendEmptyMessage(i)) log; d(s) = send the broadcast Intent(s); and the static accessors that
        // call them (c(avm, i), d(avm, i), a(avm, s) on 250818)
        int[] mh = cvMsgHelpers(cA, AVM, "AvmMode");
        int hF = mh[0];
        env[CV_CAI] = mh[1]; env[CV_DAI] = mh[2]; env[CV_BC] = mh[3];
        int cX = cvOwner("onGearPStatus", "(I)V", 120, 8, 2, new int[][] {cvSym(CV_G_STOCK), cvSym(CV_G_NEW)}, env);
        if (cX < 0) throw new Fail("camview: AvmMode's gear listener not found");
        // fields, from AvmMode.dump()'s labels: pi, pg, aM; jX, cB, cC, cX for earlier revisions only
        String[][] lab = {{"\n mIsAutoGearP : ", "Z"}, {"\n isGearR : ", "Z"}, {"\n mPrevViewMode : ", "I"},
            {"\n isRspaView : ", "Z"}, {"\n mIsRctaLeftWarning : ", "I"}, {"\n mIsRctaRightWarning : ", "I"}, {"\n mDrivingRearModeOn : ", "Z"}};
        int[] labSym = {CV_PI, CV_PG, CV_AM, CV_JX, CV_CB, CV_CC, CV_CX};
        int[] dump = method(cA, "dump", "(Ljava/io/FileDescriptor;Ljava/io/PrintWriter;[Ljava/lang/String;)V");
        for (int i = 0; i < lab.length; i++) {
            env[labSym[i]] = cvDumped(dump, lab[i][0]);
            if (i < 3 && env[labSym[i]] < 0) throw new Fail("camview: AvmMode.dump() doesn't show" + lab[i][0].substring(2, lab[i][0].length() - 3));
        }
        // jJ (the camera error screen): the one field the "-hide Error Screen-" method writes (jJ = false);
        // isAlphaReady: the field "RearCamera.startPreview() retry. isAlphaReady is" logs
        env[CV_JJ] = cvFieldNear("-hide Error Screen-", 0xf5);
        env[CV_AR] = cvFieldNear("RearCamera.startPreview() retry. isAlphaReady is", 0xf2);
        if (env[CV_JJ] < 0 || env[CV_AR] < 0) throw new Fail("camview: the error screen / isAlphaReady fields not found");
        // the door icon (earlier revisions only): aQ() reads cg and calls iy(), hp(), getVisibility() on it
        int dI = cvFindIn(method(cA, "aQ", "()V"), new int[] {0x80f4, -1, 0x10f8, -1, 0x0000, 0x000c, 0x10f8, -1, 0x0000, 0x000c, 0x10f8});
        if (dI >= 0) {
            int[] aq = method(cA, "aQ", "()V");
            env[CV_CG] = u2(aq[2] + 16 + 2 * (dI + 1)); env[CV_IY] = u2(aq[2] + 16 + 2 * (dI + 3)); env[CV_HP] = u2(aq[2] + 16 + 2 * (dI + 7));
        }
        // the three methods: aI() is AvmMode's one ()V method shaped like stock's (or camview's) aI
        int[] ai = null;
        int[][] aiShapes = {cvSym(CV_AI_STOCK), cvSym(CV_AI_NEW), cvSym(CV_AI_V10), cvSym(CV_AI_V13)};
        for (int[] m : methods(cA)) {
            if (m[2] == 0 || !protoStr(m[0]).equals("()V") || u4(m[2] + 12) != CV_AI_STOCK.length) continue;
            boolean like = false;
            for (int[] t : aiShapes) like |= cvMatch(m[2] + 16, t, CV_AI_STOCK.length, env.clone());
            if (!like) continue;
            if (ai != null) throw new Fail("camview: two methods shaped like aI");
            ai = m;
        }
        int[] g = method(cX, "onGearPStatus", "(I)V"), h = method(cP, "handleMessage", "(Landroid/os/Message;)V");
        if (ai == null || g == null || h == null) throw new Fail("camview: aI / onGearPStatus / handleMessage not found");
        int aiAt = ai[2] + 16, gAt = g[2] + 16, hAt = h[2] + 16;
        if (u4(ai[2] + 12) != CV_AI_STOCK.length || u2(ai[2]) != 6 || u2(ai[2] + 2) != 1 || u4(g[2] + 12) != 120 || u2(g[2]) != 8
                || u2(g[2] + 2) != 2 || u2(h[2]) != 10 || u2(h[2] + 2) != 2)
            throw new Fail("camview: method sizes / registers differ");
        if (u2(ai[2] + 6) != 0 || u2(g[2] + 6) != 0) throw new Fail("camview: aI / onGearPStatus have try blocks");
        for (int[] j : jumps(g))                               // onGearPStatus: units 0..33 are rewritten, entered only at 0
            if (j[0] >= CV_G_NEW.length && j[1] >= 0 && j[1] < CV_G_NEW.length) throw new Fail("camview: a jump into onGearPStatus's log line");
        // the handler: v0 = Message.obtain(msg), switch on its what; P's AvmMode is the one field it reads off this
        if (!cvMatch(hAt, cvSym(CV_H_START), CV_H_START.length, env))
            throw new Fail("camview: the handler doesn't start as expected (v0 = the message's copy)");
        env[CV_PV] = cvThisField(h);
        if (env[CV_PV] < 0) throw new Fail("camview: P's AvmMode field not found");
        // Handler.obtainMessage(III) (AvmMode: H.obtainMessage(22, i, 0).sendToTarget()), and Message.arg1 and
        // Handler.sendMessageDelayed(Message, J) (m = Message.obtain(); m.arg1 = i; m.arg2 = j; h.sendMessageDelayed(m, 500));
        // what, arg1, arg2 lie 4 apart
        int[] obt = cvOnly(cA, null, new int[] {0x30f4, hF, 0x0113, 0x0016, 0x0212, 0x40f8, -1, 0x2410, 0x000c}, false);
        int mObt0 = methodIdx("Landroid/os/Message;", "obtain", "()Landroid/os/Message;");
        int[] aa = mObt0 < 0 ? null : cvAny(new int[] {0x0071, mObt0, 0x0000, 0x000c, 0x05f5, -1, 0x06f5, -1, 0x41f4, -1, 0x0216, -1, 0x40f8, -1, 0x3201});
        if (obt == null || aa == null) throw new Fail("camview: Handler / Message are not where this firmware has them");
        int iO = cvFindIn(obt, new int[] {0x30f4, hF, 0x0113, 0x0016, 0x0212, 0x40f8}), iA = aa[3];
        env[CV_OMSG] = u2(obt[2] + 16 + 2 * (iO + 6));
        env[CV_ARG1] = u2(aa[2] + 16 + 2 * (iA + 5));
        env[CV_SMD] = u2(aa[2] + 16 + 2 * (iA + 13));
        // its receiver is a Handler: the field read before the call (in a class straight off Object, so its layout is known)
        int cAa = classDef(typeName(methClass(aa[0])));
        if (cAa < 0 || !typeName(u4(cdefOff + cAa * 32 + 8)).equals("Ljava/lang/Object;")
                || !cvTyped(cvLayoutOf(cAa, 8), u2(aa[2] + 16 + 2 * (iA + 9)), "Landroid/os/Handler;"))
            throw new Fail("camview: sendMessageDelayed isn't called on a Handler");
        if (env[CV_ARG1] != env[CV_WHAT] - 4 || u2(aa[2] + 16 + 2 * (iA + 7)) != env[CV_WHAT] - 8)
            throw new Fail("camview: Message's what / arg1 / arg2 don't line up");
        // case 36 of the handler's packed switch
        int hN = u4(h[2] + 12), sw = -1;
        for (int pc = 0; pc < hN; pc += width(hAt, pc, hN)) {
            int op = u2(hAt + 2 * pc) & 0xff;
            if (op == 0x2b) { if (sw >= 0) throw new Fail("camview: two switches in the handler"); sw = pc; }
            if (op == 0x2c) throw new Fail("camview: sparse switch in the handler");
        }
        if (sw != 15) throw new Fail("camview: the handler's switch is not where expected");
        int pay = sw + (u2(hAt + 2 * sw + 2) | u2(hAt + 2 * sw + 4) << 16);
        if (u2(hAt + 2 * pay) != 0x0100) throw new Fail("camview: bad switch payload");
        int size = u2(hAt + 2 * pay + 2), first = u2(hAt + 2 * pay + 4) | u2(hAt + 2 * pay + 6) << 16;
        if (36 < first || 36 >= first + size) throw new Fail("camview: no case 36");
        int k = 36 - first, T = sw + (u2(hAt + 2 * pay + 8 + 4 * k) | u2(hAt + 2 * pay + 10 + 4 * k) << 16);
        if (T <= sw || T + CV_W_LEN + 2 > pay || u2(hAt + 2 * (T + CV_W_LEN)) != 0x0029) throw new Fail("camview: case 36 not where expected");
        if (inTry(h, T, T + CV_W_LEN + 2)) throw new Fail("camview: case 36 is inside a try block");
        // nothing else may jump into T .. T+146 (only the switch enters it)
        for (int[] j : jumps(h)) {
            boolean fromSwitch = j[0] == sw;
            if (j[0] >= T && j[0] < T + CV_W_LEN) continue;
            if (j[1] >= T && j[1] < T + CV_W_LEN && !(fromSwitch && j[1] == T)) throw new Fail("camview: a jump into case 36");
        }
        for (int i = 0; i < size; i++) {
            int t = sw + (u2(hAt + 2 * pay + 8 + 4 * i) | u2(hAt + 2 * pay + 10 + 4 * i) << 16);
            if (i != k && t >= T && t < T + CV_W_LEN) throw new Fail("camview: another case inside case 36");
        }
        int[] sAiStock = cvSym(CV_AI_STOCK), sAiNew = cvSym(CV_AI_NEW), sAiV10 = cvSym(CV_AI_V10), sAi13 = cvSym(CV_AI_V13);
        int[] sGStock = cvSym(CV_G_STOCK), sGNew = cvSym(CV_G_NEW), sWNew = cvSym(CV_W_NEW);
        int[][] sWOld = {cvSym(CV_W_V1), cvSym(CV_W_V2), cvSym(CV_W_V3), cvSym(CV_W_V4), cvSym(CV_W_V5), cvSym(CV_W_V6), cvSym(CV_W_V7)};
        // stock: aI and onGearPStatus as stock (binding mView, aL, the View calls and the log line's operands), case 36 =
        // one EventLog write, straight-line
        int[] eS = env.clone();
        boolean aiStock = cvMatch(aiAt, sAiStock, CV_AI_STOCK.length, eS), gStock = cvMatch(gAt, sGStock, CV_G_STOCK.length, eS);
        boolean wStock = eS[CV_WE] >= 0 && u2(hAt + 2 * T) == 0x0014 && u2(hAt + 2 * T + 2) == 0xba39 && u2(hAt + 2 * T + 4) == 0x0017
                && u2(hAt + 2 * (T + 143)) == 0x2071 && u2(hAt + 2 * (T + 144)) == eS[CV_WE] && u2(hAt + 2 * (T + 145)) == 0x0010;
        if (wStock) {                   // straight-line code with no branch from the const to the writeEvent
            for (int pc = T; pc < T + CV_W_LEN; pc += width(hAt, pc, hN)) {
                int op = u2(hAt + 2 * pc) & 0xff;
                if (op >= 0x27 && op <= 0x3d) { wStock = false; break; }
                if (pc + width(hAt, pc, hN) > T + CV_W_LEN) { wStock = false; break; }
            }
        }
        if (wStock) wStock = cvEventOnly(cA, h, T, eS[CV_WE]);
        // camview's own code (this revision, or an earlier one to upgrade): it binds what it uses
        int[] eN = env.clone();
        boolean done = cvMatch(aiAt, sAiNew, CV_AI_NEW.length, eN) && cvMatch(hAt + 2 * T, sWNew, CV_W_LEN, eN) && cvMatch(gAt, sGNew, CV_G_NEW.length, eN);
        if (done) {
            say("camview: AvmMode window already handed to ccNC Camera");
            List<int[]> rm = rearMode(eN);
            if (rm == null || rm.isEmpty()) return DONE;
            if (write) for (int[] p : rm) p2(p[0], p[1]);
            say("camview: RearMode" + (write ? " -> handed to ccNC Camera" : " patchable"));
            return PATCHABLE;
        }
        int rev = 0;
        int[] eU = null;
        for (int i = 0; i < sWOld.length && rev == 0; i++) {
            int[] e = env.clone();
            if (cvMatch(aiAt, i < 3 ? sAiV10 : i < 6 ? sAi13 : sAiNew, CV_AI_STOCK.length, e) && cvMatch(hAt + 2 * T, sWOld[i], CV_W_LEN, e)
                    && cvMatch(gAt, sGNew, CV_G_NEW.length, e)) { rev = new int[] {8, 9, 10, 11, 12, 13, 16}[i]; eU = e; }
        }
        if (rev > 0) { say("camview: revision " + rev + " found, upgrading"); env = eU; }
        else if (aiStock && wStock && gStock) env = eS;
        else throw new Fail("camview: not the stock shape (aI " + (aiStock ? "stock" : "other") + ", case 36 "
                    + (wStock ? "stock" : "other") + ", onGearPStatus " + (gStock ? "stock" : "other") + ")");
        // x's AvmMode: the one field onGearPStatus reads off this (stock binds it at unit 4; camview's code keeps that read)
        if (env[CV_XV] < 0 || cvThisField(g) != env[CV_XV]) throw new Fail("camview: x's AvmMode field not found");
        // second anchors for the fields the new code reads: x.onGearPStatus sets pi and x.onReverseStatus sets pg through
        // AvmMode's static setters (avm.f = z; return z), the method that logs "Error String : " sets jJ, and isAlphaReady
        // has such a setter (the other renderers' callbacks set it)
        java.util.Map<Integer, Integer> setters = new java.util.HashMap<Integer, Integer>();
        for (int[] m : methods(cA))
            if (m[2] != 0 && protoStr(m[0]).equals("(" + AVM + "Z)Z") && u4(m[2] + 12) == 3 && u2(m[2] + 16) == 0x01f5 && u2(m[2] + 20) == 0x010f)
                setters.put(m[0], u2(m[2] + 18));
        if (!cvSets(method(cX, "onGearPStatus", "(I)V"), setters, env[CV_PI]) || !cvSets(method(cX, "onReverseStatus", "(Z)V"), setters, env[CV_PG])
                || !setters.containsValue(env[CV_AR]) || !cvWrites("Error String : ", env[CV_JJ]))
            throw new Fail("camview: gear P / reverse / error screen / isAlphaReady don't check out against stock's setters");
        // Dalvik's own field layout of AvmMode, placed by mView (the field stock's aI reads, a name ProGuard kept): every
        // field found above must have the type it should
        java.util.Map<Integer, String> lay = cvLayout(cA, "mView", env[CV_MVIEW]);
        if (!cvTyped(lay, env[CV_AL], "Landroid/opengl/GLSurfaceView;") || !cvTyped(lay, env[CV_PI], "Z") || !cvTyped(lay, env[CV_PG], "Z")
                || !cvTyped(lay, env[CV_AM], "I") || !cvTyped(lay, env[CV_JJ], "Z") || !cvTyped(lay, env[CV_AR], "Z")
                || !cvTyped(lay, hF, typeName(u4(cdefOff + cP * 32))))
            throw new Fail("camview: a field found for the new code doesn't have the expected type");
        if (Boolean.getBoolean("ccnc.lp.camview.syms")) {                // host check: what was found, for review
            StringBuilder sb = new StringBuilder("camview symbols:");
            for (int i = 0; i < env.length; i++) if (env[i] >= 0) sb.append(' ').append(CV_NAME[i].replace(' ', '_')).append('=').append(Integer.toHexString(env[i]));
            say(sb.toString());
        }
        // c(IJ) (aI's c(17, 300) / c(19, 500), and the new c(36, 0)) posts to the UI handler H: AvmMode has look-alikes on others
        int[] cij = null;
        for (int[] m : methods(cA)) if (m[0] == env[CV_CIJ]) cij = m;
        if (cij == null || cij[2] == 0 || u2(cij[2] + 16) != (0xf4 | (u2(cij[2]) - u2(cij[2] + 2)) << 12) || u2(cij[2] + 18) != hF)
            throw new Fail("camview: aI's c(IJ) doesn't post to AvmMode's UI handler");
        int[] nAi = cvEmit(sAiNew, CV_AI_NEW.length, env), nW = cvEmit(sWNew, CV_W_LEN, env), nG = cvEmit(sGNew, CV_G_NEW.length, env);
        // GC register maps, checked on the new code; the stock onGearPStatus (operands don't matter) gives the registers
        // as stock leaves them where the new code rejoins it
        int[] stockG = cvEmitLoose(sGStock, env);
        cvGc("aI", cA, ai, nAi, 0, nAi.length, null);
        cvGc("onGearPStatus", cX, g, nG, 0, nG.length, stockG);
        cvGc("handler case 36", cP, h, nW, T, T + CV_W_LEN + 2, null);   // with the case's goto/16 to the return
        List<int[]> rm = rearMode(env);
        if (write) {
            for (int i = 0; i < nAi.length; i++) p2(aiAt + 2 * i, nAi[i]);
            for (int i = 0; i < CV_W_LEN; i++) p2(hAt + 2 * (T + i), nW[i]);
            for (int i = 0; i < nG.length; i++) p2(gAt + 2 * i, nG[i]);
            if (rm != null) for (int[] p : rm) p2(p[0], p[1]);
        }
        say("camview: AvmMode.aI @" + ai[2] + ", handler case 36 @" + T + ", onGearPStatus @" + g[2]
                + (write ? " -> handed to ccNC Camera (P; R / D while it is in front)" : " patchable"));
        return PATCHABLE;
    }

    // ---------------------------------------------------------------- camview: RearMode (rear-camera-only cars)

    /*
     * Cars with only a rear camera (PgsManager.getCameraVariantCode() 0 / 1) never use AvmMode: stock shows the RearMode
     * service's window. camview (lp-ccnc revision 17) hands that one to ccNC Camera too, the same way, in four places.
     * The arrays below are Kia USA V016.010.260903 code units (the Forte GT the first test runs on); like the CV_ ones
     * every operand is a symbol (RM_OP) found in the file at hand. All four are written together or none; anything not
     * found, not the same, or not proven leaves RearMode stock (AvmMode's part goes on alone).
     *   - du() (RearMode's show-window, from MSG_SHOW_WINDOW): its last mView.setVisibility(VISIBLE) becomes
     *     setVisibility(INVISIBLE), from the register that already holds 4 for setSystemUiVisibility. One unit.
     *   - UI handler case 0 (MSG_SHOW_WINDOW): its log line becomes "remove pending 44; post 44" (k(rm, 44), b(rm, 44)),
     *     so a fresh watchdog starts each time the window opens, its first tick right after du().
     *   - UI handler case 44 (stock: one EventLog entry after startPreview; startPreview also posts 44, a tick with
     *     arg1 0 that the repost's remove merges): the watchdog, every 250 ms while the window isn't GONE (dv(), the
     *     hide, sets GONE unconditionally: that ends it). arg1 = ticks; the handler's own Message.obtain(msg) copy
     *     is reposted (moved to v9, the message register, which every GC map line marks).
     *       stock's window shown when: gear P (y.getGearPStatus()), a view mode past plain rear view (gJ > 1: driving
     *       rear view, trailer, RSPA, extended views; stock counts 3 as a plain rear view too: to check on a car), the
     *       error screen (jJ); or ccNC Camera isn't the top activity 7 ticks (1.75 s) after the window opened
     *       (CAMERA_APP_START broadcast meanwhile; isTopActivity as AvmMode's watchdog uses it); after that, once it
     *       has been out of front for 4 ticks (1 s): each tick with it in front sets the count back to 3, so an app
     *       that comes up over it in R and is pushed back at once doesn't flip the screens.
     *       The parking-sensor view stock shows right of the picture (H.cE() 1 / 2, from getPASOption()) is no rule:
     *       ccNC Camera draws it (its Pdw) from the same sensor values.
     *       Otherwise hidden (INVISIBLE), isAlphaReady (aI) set: startPreview() waits for it and a hidden window never
     *       draws. Not sticky: stock's window is hidden again once none of that holds and ccNC Camera is in front.
     *   - case 13 (MSG_RETRY_COVERDOWN, driving rear view): skipped unless mView is VISIBLE; now skipped only when GONE
     *     (if-nez v0 -> if-eq v0, v5; v5 = 8 from the handler's start, no instruction before it in the case writes v5).
     */
    static final String RM = "Lcom/hkmc/system/app/rearcamera/services/RearMode;";
    static final int[][] RM_OP = {
        {CV_M, 0x0c00, 0}, {CV_M, 0x0b7b, 0}, {CV_M, 0x0b28, 0}, {CV_M, 0x0dcb, 0}, {CV_M, 0x0b1b, 1},   //  0..4
        {CV_M, 0x070f, 1}, {CV_M, 0x0b00, 1}, {CV_M, 0x0baf, 1}, {CV_M, 0x0bb4, 1}, {CV_M, 0x0bcb, 1},   //  5..9
        {CV_M, 0x00c9, 0}, {CV_S, 0x076c, 0}, {CV_S, 0x04a1, 1}, {CV_S, 0x0510, 0},                     // 10..13
        {CV_F, 0x001c, 0}, {CV_F, 0x0048, 1}, {CV_F, 0x003c, 1}, {CV_F, 0x0064, 1}, {CV_F, 0x0090, 0},   // 14..18
        {CV_F, 0x01d8, 0}, {CV_F, 0x021c, 0}, {CV_F, 0x00a4, 0}, {CV_F, 0x0378, 0}, {CV_F, 0x002c, 0},   // 19..23
        {CV_F, 0x0030, 1},                                                                               // 24
        {CV_V, 0x00fd, 0}, {CV_V, 0x023a, 1}, {CV_V, 0x022c, 1}, {CV_V, 0x000e, 0}, {CV_V, 0x0255, 0},   // 25..29
        {CV_V, 0x002a, 0}};                                                                              // 30
    static final String[] RM_NAME = {
        "RearMode.k(RearMode, I) (remove pending)", "RearMode.b(RearMode, I) (send)", "RearMode.a(RearMode, String) (broadcast)",
        "isTopActivity z.a(Context, String)", "RearMode.Y(RearMode) (du)", "case 0's log call", "du's I(Z)", "du's dE()", "du's dJ()",
        "du's dg()", "Message.obtain(Message)", "CAMERA_APP_START", "RearMode's log tag", "\"UiHandler::handleMessage.MSG_SHOW_WINDOW\"",
        "O's RearMode", "RearMode's logger", "mView", "aL", "c (PgsManager wrapper y)", "gJ (view mode)", "jJ (camera error)",
        "cI (split view)", "isAlphaReady", "Message.arg1", "Message.what",
        "View.getVisibility", "View.setVisibility", "View.setSystemUiVisibility", "y.getGearPStatus", "H.cE() (split view mode)",
        "Handler.sendMessageDelayed"};
    static final int RM_K = 0, RM_B = 1, RM_BC = 2, RM_TOP = 3, RM_Y = 4, RM_OBT = 10, RM_CAS = 11, RM_SHOW = 13, RM_OV = 14,
        RM_MVIEW = 16, RM_AL = 17, RM_YF = 18, RM_GJ = 19, RM_JJ = 20, RM_AR = 22, RM_ARG1 = 23, RM_WHAT = 24,
        RM_GETVIS = 25, RM_SETVIS = 26, RM_GPS = 28, RM_SMD = 30;   // 21, 29: not used since the parking-sensor rule went

    /* the UI handler's (services.O) first 16 units: v7, v6, v5, v4, v3 = 3, 4, 8, 1, 0; return if msg is null;
     * v0 = Message.obtain(msg); v1 = v0.what; packed-switch v1 */
    static final int[] RM_H_START = {0x3712, 0x4612, 0x0513, 0x0008, 0x1412, 0x0312, 0x0939, 0x0003, 0x000e, 0x1071, 0x00c9,
        0x0009, 0x000c, 0x01f2, 0x0030, 0x012b};

    /* du(): I(false); aL.setVisibility(VISIBLE); dE(); dJ(); dg(); mView.setSystemUiVisibility(4); mView.setVisibility(VISIBLE) */
    static final int[] RM_DU_STOCK = {0x0212, 0x2070, 0x0b00, 0x0023, 0x30f4, 0x0064, 0x20f8, 0x023a, 0x0020, 0x1070, 0x0baf, 0x0003,
        0x1070, 0x0bb4, 0x0003, 0x1070, 0x0bcb, 0x0003, 0x30f4, 0x003c, 0x4112, 0x20f8, 0x022c, 0x0010, 0x30f4, 0x003c,
        0x20f8, 0x023a, 0x0020, 0x000e};
    static final int[] RM_DU_NEW = {0x0212, 0x2070, 0x0b00, 0x0023, 0x30f4, 0x0064, 0x20f8, 0x023a, 0x0020, 0x1070, 0x0baf, 0x0003,
        0x1070, 0x0bb4, 0x0003, 0x1070, 0x0bcb, 0x0003, 0x30f4, 0x003c, 0x4112, 0x20f8, 0x022c, 0x0010, 0x30f4, 0x003c,
        0x20f8, 0x023a, 0x0010, 0x000e};                    // 26 mView.setVisibility(v1 = INVISIBLE)

    /* case 0, MSG_SHOW_WINDOW (17 units, ending with its goto to the return) */
    static final int[] RM_C0_STOCK = {0x80f4, 0x001c, 0x00f4, 0x0048, 0x001a, 0x04a1, 0x011a, 0x0510, 0x2071, 0x070f, 0x0010,
        0x80f4, 0x001c, 0x1071, 0x0b1b, 0x0000, 0xe528};
    static final int[] RM_C0_NEW = {
        0x80f4, 0x001c,                             //  0 v0 = this's RearMode
        0x0113, 0x002c,                             //  2 v1 = 44
        0x2071, 0x0c00, 0x0010,                     //  4 RearMode.k(rm, 44): aM(44), remove pending watchdog ticks
        0x2071, 0x0b7b, 0x0010,                     //  7 RearMode.b(rm, 44): aL(44), the watchdog's first tick (after du())
        0x0112,                                     // 10 v1 = null (the GC map marks v1 from 27 on)
        0x0000, 0x0000,                             // 11
        0x1071, 0x0b1b, 0x0000,                     // 13 RearMode.Y(rm): du(), as stock
        0xe528};                                    // 16 goto return (stock)

    /* case 44: units T..T+81 (T+82, the case's goto/16 to the return, is kept). On entry v0 = Message.obtain(msg),
     * v8 = this, v9 = msg; v5 = 8 and v6 = 4 from the handler's start. Refs only in v0..v3 and v9 (the GC maps mark v0
     * up to T+6, v1 from T+14, v2 / v3 at some points, v8 / v9 everywhere), ints in v4..v7. */
    static final int RM_W_LEN = 82;
    static final int[] RM_W_NEW = {
        0x07f2, 0x002c,                             //  0 v7 = copy.arg1: ticks since the window opened (0 from case 0)
        0x0907,                                     //  2 v9 = the copy (reposted below; v9 is marked by every map line)
        0x80f4, 0x001c,                             //  3 v0 = RearMode
        0x01f4, 0x003c,                             //  5 v1 = mView
        0x0212,                                     //  7 v2 = null
        0x10f8, 0x00fd, 0x0001, 0x040a,             //  8 v4 = mView.getVisibility()
        0x5432, 0x0046,                             // 12 if-eq v4, v5 (GONE), END: dv() closed the window
        0x30f4, 0x0090,                             // 14 v3 = c (PgsManager wrapper y)
        0x10f8, 0x000e, 0x0003, 0x050a,             // 16 v5 = y.getGearPStatus()
        0x04f2, 0x01d8, 0x04e1, 0x0104, 0x45b6,     // 20 v5 |= gJ >> 1 (view mode 2 and up: driving rear view, trailer, RSPA)
        0x04f2, 0x021c, 0x45b6,                     // 25 v5 |= jJ (error screen)
        0x0539, 0x001c,                             // 28 if-nez v5, STOCK
        0x0c28,                                     // 30 goto TOP (ccNC Camera draws the parking-sensor view: no rule for it)
        0x3712,                                     // 31 INFRONT: v7 = 3: stock shows only after 4 more ticks without ccNC Camera in front
        0x1c28,                                     // 32 goto HIDE
        0x0000, 0x0000, 0x0000, 0x0000, 0x0000,     // 33..41 nop
        0x0000, 0x0000, 0x0000, 0x0000,
        0x031a, 0x076c,                             // 42 TOP: v3 = "com.hkmc.intent.action.CAMERA_APP_START"
        0x2071, 0x0dcb, 0x0030, 0x050a,             // 44 v5 = z.a(rm, v3): isTopActivity
        0x0539, 0xffef,                             // 48 if-nez v5, INFRONT
        0x2071, 0x0b28, 0x0030,                     // 50 RearMode.a(rm, v3): d(String), broadcast CAMERA_APP_START (opens ccNC Camera)
        0x7512, 0x5734, 0x0009,                     // 53 if-lt v7, 7: grace (1.75 s) -> SETAI
        0x20f8, 0x023a, 0x0021,                     // 56 STOCK: mView.setVisibility(v2 = 0, VISIBLE)
        0x0728,                                     // 59 goto REPOST
        0x20f8, 0x023a, 0x0061,                     // 60 HIDE: mView.setVisibility(v6 = INVISIBLE)
        0x1512, 0x05f5, 0x0378,                     // 63 SETAI: isAlphaReady = true
        0x0513, 0x002c, 0x2071, 0x0c00, 0x0050,     // 66 REPOST: RearMode.k(rm, 44): remove pending
        0x07d8, 0x0107, 0x97f5, 0x002c,             // 71 copy.arg1 = ticks + 1
        0x0616, 0x00fa,                             // 75 v6:v7 = 250
        0x40f8, 0x002a, 0x7698};                    // 77 this.sendMessageDelayed(copy, 250)
                                                    // 80, 81 nop; 82 END = stock's goto/16 to the return

    /* stock case 44's op codes (Kia 260903, CEEV.CAN 250818): one EventLog entry (1555002) of getters' values */
    static final String RM_W_OPS = "f4 71 0c 38 14 12 23 f4 71 0a 71 0c 4d f4 71 0c f8 0a 71 0c 4d 12 f4 71 0a 71 0c 4d f4 71 0a "
            + "71 0c 4d f4 71 0b 71 0c 4d 71";

    boolean rmMixed;

    /** RearMode's part of camview: null = left stock (said why), empty = already done, else {offset, unit} to write. */
    List<int[]> rearMode(int[] cv) {
        if (!Boolean.parseBoolean(System.getProperty("ccnc.lp.camview.rearmode", "true"))) {
            say("camview: RearMode left stock (ccnc.lp.camview.rearmode=false)");
            return null;
        }
        rmMixed = false;
        try {
            return rearMode0(cv);
        } catch (Fail f) {
            if (rmMixed) throw f;
            say("camview: RearMode left stock: " + f.getMessage().replaceFirst("^camview: ", ""));
            return null;
        } catch (RuntimeException e) {
            say("camview: RearMode left stock: unexpected code layout (" + e + ")");
            return null;
        }
    }

    private List<int[]> rearMode0(int[] cv) {
        int cR = classDef(RM), cA = classDef(AVM);
        if (cR < 0) throw new Fail("camview: no RearMode");
        int[] env = new int[RM_OP.length];
        java.util.Arrays.fill(env, -1);
        env[RM_TOP] = cv[CV_TOP]; env[RM_OBT] = cv[CV_OBT]; env[RM_CAS] = cv[CV_CAS]; env[RM_ARG1] = cv[CV_ARG1];
        env[RM_SMD] = cv[CV_SMD]; env[RM_GETVIS] = cv[CV_GETVIS];
        env[RM_SHOW] = stringIdx("UiHandler::handleMessage.MSG_SHOW_WINDOW");
        if (env[RM_SHOW] < 0) throw new Fail("camview: RearMode's MSG_SHOW_WINDOW log line not found");
        // the UI handler (services.O on Kia 260903): handleMessage shaped like stock's start, RearMode its only reference field
        int[] sStart = cvSym(RM_H_START, RM_OP);
        int cO = cvOwner(RM, RM_OP, "handleMessage", "(Landroid/os/Message;)V", -1, 10, 2, new int[][] {sStart}, env);
        if (cO < 0) throw new Fail("camview: RearMode's UI handler not found");
        // du(): RearMode's one ()V method shaped like stock's (or camview's) du
        int[] sDuS = cvSym(RM_DU_STOCK, RM_OP), sDuN = cvSym(RM_DU_NEW, RM_OP);
        int[] du = null, eDu = null;
        boolean duNew = false;
        for (int[] m : methods(cR)) {
            if (m[2] == 0 || !protoStr(m[0]).equals("()V") || u4(m[2] + 12) != RM_DU_STOCK.length) continue;
            int[] e = env.clone();
            boolean st = cvMatch(m[2] + 16, sDuS, RM_DU_STOCK.length, e, RM_OP), nw = !st && cvMatch(m[2] + 16, sDuN, RM_DU_NEW.length, e, RM_OP);
            if (!st && !nw) continue;
            if (du != null) throw new Fail("camview: two methods shaped like RearMode.du");
            du = m; eDu = e; duNew = nw;
        }
        if (du == null) throw new Fail("camview: RearMode.du (show window) not found");
        if (u2(du[2]) != 4 || u2(du[2] + 2) != 1 || u2(du[2] + 6) != 0) throw new Fail("camview: RearMode.du's registers / try blocks differ");
        env = eDu;
        if (env[RM_SETVIS] != cv[CV_SETVIS]) throw new Fail("camview: du's setVisibility isn't View.setVisibility");
        // Dalvik's own field layout of RearMode, placed by du's mView (a name ProGuard kept)
        java.util.Map<Integer, String> lay = cvLayout(cR, "mView", env[RM_MVIEW]);
        int[] mh = cvMsgHelpers(cR, RM, "RearMode", lay, typeName(u4(cdefOff + cO * 32)));
        int hF = mh[0];
        env[RM_K] = mh[1]; env[RM_B] = mh[2]; env[RM_BC] = mh[3];
        int[] h = method(cO, "handleMessage", "(Landroid/os/Message;)V");
        int hAt = h[2] + 16, hN = u4(h[2] + 12);
        if (!cvMatch(hAt, sStart, RM_H_START.length, env, RM_OP)) throw new Fail("camview: RearMode's handler doesn't start as expected");
        if (env[RM_WHAT] != cv[CV_WHAT]) throw new Fail("camview: RearMode's handler doesn't switch on Message.what");
        env[RM_OV] = cvThisField(h);
        if (env[RM_OV] < 0) throw new Fail("camview: the handler's RearMode field not found");
        // its packed switch at 15: cases 0, 13, 44
        int sw = -1;
        for (int pc = 0; pc < hN; pc += width(hAt, pc, hN)) {
            int op = u2(hAt + 2 * pc) & 0xff;
            if (op == 0x2b) { if (sw >= 0) throw new Fail("camview: two switches in RearMode's handler"); sw = pc; }
            if (op == 0x2c) throw new Fail("camview: sparse switch in RearMode's handler");
        }
        if (sw != 15) throw new Fail("camview: RearMode's handler switch is not where expected");
        int pay = sw + (u2(hAt + 2 * sw + 2) | u2(hAt + 2 * sw + 4) << 16);
        if (pay <= sw || pay + 4 > hN || u2(hAt + 2 * pay) != 0x0100) throw new Fail("camview: bad switch payload in RearMode's handler");
        int size = u2(hAt + 2 * pay + 2), first = u2(hAt + 2 * pay + 4) | u2(hAt + 2 * pay + 6) << 16;
        if (first != 0 || size != 45) throw new Fail("camview: RearMode's handler doesn't switch on 0..44");
        int[] tgt = new int[size];
        for (int i = 0; i < size; i++) tgt[i] = sw + (u2(hAt + 2 * pay + 8 + 4 * i) | u2(hAt + 2 * pay + 10 + 4 * i) << 16);
        int T0 = tgt[0], T13 = tgt[13], T = tgt[44];
        List<int[]> hj = jumps(h);
        // fields: gJ from dump()'s label; jJ: the one field "-hide Error Screen-"'s method writes (false); isAlphaReady:
        // the field read right after "startPreview::isAlphaReady is "
        env[RM_GJ] = cvDumped(method(cR, "dump", "(Ljava/io/FileDescriptor;Ljava/io/PrintWriter;[Ljava/lang/String;)V"), "\n mPrevRvmViewMode : ");
        env[RM_JJ] = cvFieldNear(cR, "-hide Error Screen-", 0xf5);
        env[RM_AR] = cvFieldNear(cR, "startPreview::isAlphaReady is ", 0xf2);
        if (env[RM_GJ] < 0 || env[RM_JJ] < 0 || env[RM_AR] < 0) throw new Fail("camview: RearMode's view mode / error screen / isAlphaReady fields not found");
        // c, the PgsManager wrapper: RearMode's one static accessor (iget-object-quick v0, v1; return-object v0) of a type
        // that has getGearPStatus()Z; that method's vtable slot: the type comes straight off Object (11 virtual methods
        // on Dalvik 4.4) and overrides none of them, and AvmMode makes the same call (pi = c.getGearPStatus())
        int cY = -1;
        for (int[] m : methods(cR)) {
            if (m[2] == 0 || (m[1] & 8) == 0 || u4(m[2] + 12) != 3 || u2(m[2]) != 2 || u2(m[2] + 2) != 1) continue;
            String pr = protoStr(m[0]);
            if (!pr.startsWith("(" + RM + ")L") || u2(m[2] + 16) != 0x10f4 || u2(m[2] + 20) != 0x0011) continue;
            int c = classDef(pr.substring(RM.length() + 2));
            if (c < 0 || method(c, "getGearPStatus", "()Z") == null) continue;
            if (env[RM_YF] >= 0 && (env[RM_YF] != u2(m[2] + 18) || c != cY)) throw new Fail("camview: two PgsManager wrappers in RearMode");
            env[RM_YF] = u2(m[2] + 18); cY = c;
        }
        if (cY < 0) throw new Fail("camview: RearMode's PgsManager wrapper not found");
        env[RM_GPS] = cvSlotOffObject(cY, "getGearPStatus", "()Z");
        if (env[RM_GPS] < 0 || !cvCallsInto(cA, env[RM_GPS], cv[CV_PI])) throw new Fail("camview: getGearPStatus's vtable slot not proven");
        // Y(rm) = rm.du(): case 0's call
        int[] sC0S = cvSym(RM_C0_STOCK, RM_OP), sC0N = cvSym(RM_C0_NEW, RM_OP);
        int[] e0 = env.clone();
        boolean c0S = cvMatch(hAt + 2 * T0, sC0S, RM_C0_STOCK.length, e0, RM_OP), c0N = !c0S && cvMatch(hAt + 2 * T0, sC0N, RM_C0_NEW.length, e0, RM_OP);
        if (!c0S && !c0N) throw new Fail("camview: RearMode's MSG_SHOW_WINDOW case differs");
        env = e0;
        int[] y = null;
        for (int[] m : methods(cR)) if (m[0] == env[RM_Y]) y = m;
        if (y == null || y[2] == 0 || u4(y[2] + 12) != 4 || u2(y[2] + 16) != 0x1070 || u2(y[2] + 18) != du[0] || u2(y[2] + 20) != 0 || u2(y[2] + 22) != 0x000e)
            throw new Fail("camview: MSG_SHOW_WINDOW doesn't call du()");
        int end0 = T0 + RM_C0_STOCK.length - 1 + (byte) (RM_C0_STOCK[RM_C0_STOCK.length - 1] >> 8);
        if (u2(hAt + 2 * end0) != 0x000e) throw new Fail("camview: MSG_SHOW_WINDOW doesn't end in the return");
        // case 44: stock's EventLog line, or the watchdog
        if (T + RM_W_LEN + 2 > pay || u2(hAt + 2 * (T + RM_W_LEN)) != 0x0029) throw new Fail("camview: RearMode's case 44 not where expected");
        int[] sW = cvSym(RM_W_NEW, RM_OP);
        int[] eW = env.clone();
        boolean wN = cvMatch(hAt + 2 * T, sW, RM_W_LEN, eW, RM_OP), wS = !wN && rmEventOnly(cR, h, T, cv[CV_WE]);
        if (!wN && !wS) throw new Fail("camview: RearMode's case 44 differs");
        // case 13: its "mView.getVisibility() != VISIBLE -> return" (u(rm) = the mView accessor)
        int[] uM = cvOnly(cR, "(" + RM + ")Landroid/view/View;", new int[] {0x10f4, env[RM_MVIEW], 0x0011}, true);
        if (uM == null) throw new Fail("camview: RearMode's mView accessor not found");
        int site = -1;
        boolean s13N = false;
        for (int pc = T13; pc < T13 + 160 && pc + 12 <= hN; pc += width(hAt, pc, hN)) {
            int[] u = new int[12];
            for (int i = 0; i < 12; i++) u[i] = u2(hAt + 2 * (pc + i));
            if (u[0] != 0x80f4 || u[1] != env[RM_OV] || u[2] != 0x1071 || u[3] != uM[0] || u[4] != 0 || u[5] != 0x000c
                    || u[6] != 0x10f8 || u[7] != env[RM_GETVIS] || u[8] != 0 || u[9] != 0x000a || u[10] != 0x0039 && u[10] != 0x5032) continue;
            if (site >= 0) throw new Fail("camview: case 13 checks mView twice");
            site = pc + 10; s13N = u[10] == 0x5032;
        }
        if (site < 0) throw new Fail("camview: case 13's mView check not found");
        if (u2(hAt + 2 * (site + (short) u2(hAt + 2 * site + 2))) != 0x000e) throw new Fail("camview: case 13's check doesn't return");
        // v5 = 8 there: case 13 is entered only from the switch, at its start, and nothing before the check writes v5
        int[] hc = new int[hN];
        for (int i = 0; i < hN; i++) hc[i] = u2(hAt + 2 * i);
        for (int pc = T13; pc < site; pc += cvW(hc, pc)) if ((cvDefs(hc, pc) & 1 << 5) != 0) throw new Fail("camview: case 13 writes v5");
        for (int[] j : hj) {
            boolean in = j[0] >= T13 && j[0] < site;
            if (!in && j[1] >= T13 && j[1] <= site + 1 && j[0] != sw) throw new Fail("camview: a jump into case 13");
        }
        for (int i = 0; i < size; i++) if (tgt[i] > T13 && tgt[i] <= site + 1) throw new Fail("camview: another case inside case 13");
        if (inTry(h, T13, site + 2)) throw new Fail("camview: case 13 is inside a try block");
        // nothing else may jump into case 0's or case 44's units, nor any other case start there; no try blocks
        for (int[] j : hj) {
            if (j[0] == sw) continue;
            if (!(j[0] >= T0 && j[0] < T0 + RM_C0_STOCK.length) && j[1] >= T0 && j[1] < T0 + RM_C0_STOCK.length) throw new Fail("camview: a jump into case 0");
            if (!(j[0] >= T && j[0] < T + RM_W_LEN) && j[1] >= T && j[1] < T + RM_W_LEN + 1) throw new Fail("camview: a jump into case 44");
        }
        for (int i = 0; i < size; i++)
            if (i != 0 && tgt[i] > T0 && tgt[i] < T0 + RM_C0_STOCK.length || i != 44 && tgt[i] >= T && tgt[i] <= T + RM_W_LEN)
                throw new Fail("camview: another case inside case 0 / 44");
        if (inTry(h, T0, T0 + RM_C0_STOCK.length) || inTry(h, T, T + RM_W_LEN + 2)) throw new Fail("camview: case 0 / 44 inside a try block");
        if (cvFallsInto(hc, T0) || cvFallsInto(hc, T13) || cvFallsInto(hc, T)) throw new Fail("camview: code runs on into case 0 / 13 / 44");
        // done, stock, or a mix
        boolean[] nw = {duNew, c0N, wN, s13N};
        int nNew = 0;
        for (boolean x : nw) if (x) nNew++;
        if (nNew == 4) { say("camview: RearMode window already handed to ccNC Camera"); return new ArrayList<int[]>(); }
        if (nNew > 0) {
            rmMixed = true;
            throw new Fail("camview: RearMode partly handed over (du " + duNew + ", case 0 " + c0N + ", case 44 " + wN + ", case 13 " + s13N + ")");
        }
        // Dalvik's own field layout of RearMode, placed by mView: every field must have the type it should
        if (!cvTyped(lay, env[RM_GJ], "I") || !cvTyped(lay, env[RM_JJ], "Z") || !cvTyped(lay, env[RM_AR], "Z")
                || !cvTyped(lay, env[RM_YF], typeName(u4(cdefOff + cY * 32))) || !cvTyped(lay, hF, typeName(u4(cdefOff + cO * 32)))
                || !cvTyped(lay, env[RM_AL], "Landroid/opengl/GLSurfaceView;"))
            throw new Fail("camview: a RearMode field found for the new code doesn't have the expected type");
        if (Boolean.getBoolean("ccnc.lp.camview.syms")) {
            StringBuilder sb = new StringBuilder("camview RearMode symbols:");
            for (int i = 0; i < env.length; i++) if (env[i] >= 0) sb.append(' ').append(RM_NAME[i].replace(' ', '_')).append('=').append(Integer.toHexString(env[i]));
            say(sb.toString());
        }
        int[] nDu = cvEmit(sDuN, RM_DU_NEW.length, env, RM_NAME), nC0 = cvEmit(sC0N, RM_C0_NEW.length, env, RM_NAME), nW = cvEmit(sW, RM_W_LEN, env, RM_NAME);
        cvGc("RearMode.du", cR, du, nDu, 0, nDu.length, null);
        cvGc("RearMode handler case 0", cO, h, nC0, T0, T0 + nC0.length, null);
        cvGc("RearMode handler case 44", cO, h, nW, T, T + RM_W_LEN + 2, null);    // with the case's goto/16 to the return
        List<int[]> out = new ArrayList<int[]>();
        for (int i = 0; i < nDu.length; i++) out.add(new int[] {du[2] + 16 + 2 * i, nDu[i]});
        for (int i = 0; i < nC0.length; i++) out.add(new int[] {hAt + 2 * (T0 + i), nC0[i]});
        for (int i = 0; i < RM_W_LEN; i++) out.add(new int[] {hAt + 2 * (T + i), nW[i]});
        out.add(new int[] {hAt + 2 * site, 0x5032});
        say("camview: RearMode.du @" + du[2] + ", handler cases 0 @" + T0 + ", 44 @" + T + ", 13's check @" + site + " patchable");
        return out;
    }

    /** Is stock case 44 (units T..T+82 of handler h) that EventLog line and nothing else? Its op codes must be RM_W_OPS;
     *  its static calls only RearMode getters (iget*-quick off the argument, return it), valueOf boxing and writeEvent;
     *  its one-word virtual calls only on what a getter just returned; its one branch to a return. */
    boolean rmEventOnly(int cR, int[] h, int T, int mWE) {
        int at = h[2] + 16, n = u4(h[2] + 12);
        StringBuilder ops = new StringBuilder();
        boolean obj = false;
        for (int pc = T; pc < T + RM_W_LEN; pc += width(at, pc, n)) {
            int w = u2(at + 2 * pc), op = w & 0xff;
            if (pc + width(at, pc, n) > T + RM_W_LEN) return false;
            ops.append(ops.length() == 0 ? "" : " ").append(String.format("%02x", op));
            if (op == 0x38 && u2(at + 2 * (pc + (short) u2(at + 2 * pc + 2))) != 0x000e) return false;
            if (op == 0xf8) {
                int nx = u2(at + 2 * (pc + 3)) & 0xff;
                if (w >> 12 != 1 || !obj || nx != 0x0a && nx != 0x0b && nx != 0x0c) return false;
            }
            if (op == 0x71) {
                int mi = u2(at + 2 * pc + 2);
                String cl = typeName(methClass(mi)), nm = methName(mi);
                obj = false;
                if (mi == mWE || nm.equals("valueOf") && (cl.equals("Ljava/lang/Integer;") || cl.equals("Ljava/lang/Long;") || cl.equals("Ljava/lang/Boolean;"))) continue;
                int[] g = null;
                if (methClass(mi) == u4(cdefOff + cR * 32)) for (int[] m : methods(cR)) if (m[0] == mi) g = m;
                if (g == null || g[2] == 0 || (g[1] & 8) == 0 || u4(g[2] + 12) != 3) return false;
                int u0 = u2(g[2] + 16), u2r = u2(g[2] + 20), arg = u2(g[2]) - u2(g[2] + 2), o = u0 & 0xff;
                if (u2(g[2] + 2) != 1 || (u0 >> 8 & 15) != 0 || u0 >> 12 != arg
                        || !(o == 0xf2 && u2r == 0x000f || o == 0xf3 && u2r == 0x0010 || o == 0xf4 && u2r == 0x0011)) return false;
                obj = o == 0xf4;
            } else if (op != 0x0c) obj = false;
        }
        return ops.toString().equals(RM_W_OPS);
    }

    /** vtable slot of class c's own virtual method name+proto: c must come straight off Object (11 virtual methods on
     *  Dalvik 4.4) and override none of Object's. -1 if not so. */
    int cvSlotOffObject(int c, String name, String proto) {
        if (!typeName(u4(cdefOff + c * 32 + 8)).equals("Ljava/lang/Object;")) return -1;
        int cd = u4(cdefOff + c * 32 + 24);
        if (cd == 0) return -1;
        pos = cd;
        int sf = uleb(), inf = uleb(), dm = uleb(), vm = uleb();
        for (int i = 0; i < 2 * (sf + inf); i++) uleb();
        for (int i = 0; i < 3 * dm; i++) uleb();
        Set<String> obj = new HashSet<String>(java.util.Arrays.asList("clone", "equals", "finalize", "getClass", "hashCode",
                "notify", "notifyAll", "toString", "wait"));
        int idx = 0, r = -1;
        List<Integer> mi = new ArrayList<Integer>();
        for (int i = 0; i < vm; i++) { idx += uleb(); uleb(); uleb(); mi.add(idx); }
        for (int i = 0; i < mi.size(); i++) {
            String nm = methName(mi.get(i));
            if (obj.contains(nm)) return -1;
            if (nm.equals(name) && protoStr(mi.get(i)).equals(proto)) { if (r >= 0) return -1; r = 11 + i; }
        }
        return r;
    }

    /** Does a method of class c make a one-word virtual call at vtable slot <slot>, move its result and put it in field
     *  <field> of this (invoke-virtual-quick; move-result vX; iput-quick vX, this, field)? */
    boolean cvCallsInto(int c, int slot, int field) {
        if (c < 0 || slot < 0 || field < 0) return false;
        for (int[] m : methods(c)) {
            if (m[2] == 0) continue;
            int at = m[2] + 16, n = u4(m[2] + 12), self = u2(m[2]) - u2(m[2] + 2);
            for (int pc = 0; pc + 6 <= n; pc += width(at, pc, n)) {
                if (u2(at + 2 * pc) != 0x10f8 || u2(at + 2 * pc + 2) != slot) continue;
                int r = u2(at + 2 * pc + 6), p = u2(at + 2 * pc + 8);
                if ((r & 0xff) == 0x0a && p == (0xf5 | (r >> 8) << 8 | self << 12) && u2(at + 2 * pc + 10) == field) return true;
            }
        }
        return false;
    }

    /** Does the instruction before unit t of code run on into t (not a goto, return or throw)? */
    static boolean cvFallsInto(int[] code, int t) {
        int prev = -1;
        for (int pc = 0; pc < t; pc += cvW(code, pc)) prev = pc;
        if (prev < 0) return false;
        int op = code[prev] & 0xff;
        return !(op >= 0x0e && op <= 0x11 || op == 0x27 || op >= 0x28 && op <= 0x2a);
    }

    /** the registers instruction pc writes (a bit each); Fail: an op it doesn't know */
    static int cvDefs(int[] code, int pc) {
        int w = code[pc], op = w & 0xff, A = (w >> 8) & 15, AA = w >> 8;
        if (op == 0x01 || op == 0x07 || op == 0x12 || op == 0x20 || op == 0x21 || op == 0x23
                || op == 0x52 || op >= 0x54 && op <= 0x58 || op == 0xf2 || op == 0xf4 || op >= 0xb0 && op <= 0xba
                || op >= 0xc6 && op <= 0xca || op >= 0xd0 && op <= 0xd7) return 1 << A;
        if (op == 0x04 || op == 0x53 || op == 0xf3 || op >= 0xbb && op <= 0xc5 || op >= 0xcb && op <= 0xcf) return 3 << A;
        if (op == 0x02 || op == 0x08 || op == 0x0a || op == 0x0c || op == 0x0d || op >= 0x13 && op <= 0x15 || op == 0x1a || op == 0x1b
                || op == 0x1c || op == 0x1f || op == 0x22 || op == 0x60 || op >= 0x62 && op <= 0x66 || op == 0x44 || op >= 0x46 && op <= 0x4a
                || op >= 0x2d && op <= 0x31 || op >= 0x90 && op <= 0x9a || op >= 0xa6 && op <= 0xaa || op >= 0xd8 && op <= 0xe2) return 1 << AA;
        if (op == 0x05 || op == 0x0b || op >= 0x16 && op <= 0x19 || op == 0x61 || op == 0x45 || op >= 0x9b && op <= 0xa5 || op >= 0xab && op <= 0xaf) return 3 << AA;
        if (op == 0x00 || op >= 0x0e && op <= 0x11 || op == 0x1d || op == 0x1e || op >= 0x24 && op <= 0x2c || op >= 0x32 && op <= 0x3d
                || op >= 0x4b && op <= 0x51 || op >= 0x59 && op <= 0x5f || op >= 0x67 && op <= 0x72 || op >= 0x74 && op <= 0x78
                || op >= 0xf5 && op <= 0xfb || op >= 0xee && op <= 0xf0) return 0;
        throw new Fail("camview: can't tell what op " + Integer.toHexString(op) + " writes");
    }

    // ---------------------------------------------------------------- camview: GC register maps

    int rawU2(int o) { return (b[o] & 0xff) | (b[o + 1] & 0xff) << 8; }

    /** The precise register map of method m (of class def c): code unit address -> the registers it marks as references. */
    java.util.Map<Integer, Integer> cvMap(int c, int[] m) {
        if (base == 0) throw new Fail("camview: not an odex (no register maps)");
        int optOff = rawU4(24), optEnd = optOff + rawU4(28), p = optOff, pool = -1;
        while (p + 8 <= optEnd && p + 8 <= b.length) {
            int tag = rawU4(p), sz = rawU4(p + 4);
            if (tag == 0x524d4150) { pool = p + 8; break; }
            if (tag == 0x41454e44 || sz < 0) break;
            p += 8 + ((sz + 7) & ~7);
        }
        if (pool < 0) throw new Fail("camview: this odex has no register maps");
        if (c >= rawU4(pool) || rawU4(pool + 4 + 4 * c) == 0) throw new Fail("camview: no register maps for " + typeName(u4(cdefOff + c * 32)));
        int q = pool + rawU4(pool + 4 + 4 * c);
        List<int[]> ms = methods(c);
        if (rawU2(q) != ms.size()) throw new Fail("camview: register maps don't list the class's methods");
        q += 4;
        for (int[] x : ms) {
            int fmt = b[q] & 0xff, rw = b[q + 1] & 0xff, ne = rawU2(q + 2), sz;
            if (fmt == 1) sz = 4;
            else if (fmt == 2) sz = 4 + ne * (1 + rw);
            else if (fmt == 3) sz = 4 + ne * (2 + rw);
            else if (fmt == 4) { pos = q + 4 - base; int len = uleb(); sz = pos + base - q + len; }
            else throw new Fail("camview: unknown register map format " + fmt);
            if (x[0] != m[0]) { q += sz; continue; }
            if (fmt == 1 || rw > 4 || rw * 8 < u2(m[2])) throw new Fail("camview: no usable register map for " + methName(m[0]));
            java.util.Map<Integer, Integer> r = new java.util.HashMap<Integer, Integer>();
            if (fmt != 4) {
                int aw = fmt == 2 ? 1 : 2, e = q + 4;
                for (int i = 0; i < ne; i++, e += aw + rw) r.put(aw == 1 ? b[e] & 0xff : rawU2(e), cvBits(e + aw, rw));
                return r;
            }
            pos = q + 4 - base; uleb();
            int d = pos + base, addr = b[d] & 0x7f;
            d++;
            int bits = cvBits(d, rw);
            d += rw;
            r.put(addr, bits);
            for (int i = 1; i < ne; i++) {
                int key = b[d++] & 0xff, dl;
                if ((key & 7) == 7) { pos = d - base; dl = uleb(); d = pos + base; } else dl = (key & 7) + 1;
                addr += dl;
                int cnt = key >> 4;
                if ((key & 8) == 0) bits ^= 1 << cnt;
                else if (cnt == 15) { bits = cvBits(d, rw); d += rw; }
                else for (int j = 0; j < cnt; j++) { pos = d - base; int ix = uleb(); d = pos + base; if (ix >= 32) throw new Fail("camview: register map index"); bits ^= 1 << ix; }
                r.put(addr, bits);
            }
            if (d != q + sz) throw new Fail("camview: register map of " + methName(m[0]) + " doesn't decode");
            return r;
        }
        throw new Fail("camview: no register map for " + methName(m[0]));
    }

    int cvBits(int o, int rw) { int v = 0; for (int i = 0; i < rw; i++) v |= (b[o + i] & 0xff) << (8 * i); return v; }

    static int cvW(int[] c, int pc) {
        int w = c[pc], op = w & 0xff;
        if (op != 0) return W[op];
        if (w == 0x0100) return 4 + 2 * c[pc + 1];
        if (w == 0x0200) return 2 + 4 * c[pc + 1];
        if (w == 0x0300) return (int) (4 + ((long) (c[pc + 2] | c[pc + 3] << 16) * c[pc + 1] + 1) / 2);
        return 1;
    }

    /* the register kinds the GC check tracks */
    static final int K_UNK = 0, K_INT = 1, K_NUL = 2, K_REF = 3, K_FRESH = 4, K_ENTRY = 8, K_KNOWN = 16;

    /** Can a GC happen with the frame stopped here? Everything but nops, moves, constants and add-int/lit8 counts. */
    static boolean cvGcPoint(int op) { return !(op <= 0x0d || op >= 0x12 && op <= 0x19 && op != 0x1a || op == 0xd8); }

    /**
     * The GC check of new code nu, put at unit at of method m (class def c): every path through it from its first unit
     * (for case 36, from the method's start through the handler's prefix and switch). stockNu: the stock code it
     * replaces, when the new code falls back into stock code (onGearPStatus), to compare the registers there.
     */
    void cvGc(String what, int c, int[] m, int[] nu, int at, int hi, int[] stockNu) {
        java.util.Map<Integer, Integer> map = cvMap(c, m);
        int n = u4(m[2] + 12), regs = u2(m[2]), ins = u2(m[2] + 2);
        int[] code = new int[n];
        for (int i = 0; i < n; i++) code[i] = u2(m[2] + 16 + 2 * i);
        int[] st0 = new int[2 * regs];
        st0[2 * (regs - ins)] = K_REF | K_ENTRY;                     // this
        for (int r = regs - ins + 1; r < regs; r++) st0[2 * r] = (what.equals("onGearPStatus") ? K_INT : K_REF) | K_ENTRY;
        List<Object[]> exits = new ArrayList<Object[]>();
        if (at > 0) {                                           // case 36: the state the switch hands over (stock prefix)
            cvRun(code, 0, 15, st0, null, null, exits, m);
            if (exits.size() != 1 || (Integer) exits.get(0)[0] != 15) throw new Fail("camview: GC check: the handler's prefix");
            st0 = (int[]) exits.get(0)[1];
            exits.clear();
        }
        System.arraycopy(nu, 0, code, at, nu.length);
        List<String> bad = new ArrayList<String>();
        cvRun(code, at, hi, st0, map, bad, exits, m);
        List<Object[]> sExits = new ArrayList<Object[]>();
        if (stockNu != null) {
            int[] sc = code.clone();
            System.arraycopy(stockNu, 0, sc, at, stockNu.length);
            cvRun(sc, at, hi, st0, null, null, sExits, m);
        }
        for (Object[] x : exits) {
            int pc = (Integer) x[0];
            int[] st = (int[]) x[1], ss = null;
            for (Object[] y : sExits) if ((Integer) y[0] == pc) ss = (int[]) y[1];
            int diff = 0, ints = 0;
            for (int r = 0; r < regs; r++) {
                int kd = st[2 * r] & 3;
                if (kd == K_INT || kd == K_UNK) ints |= 1 << r;
                boolean same = ss != null && ((st[2 * r] & K_ENTRY) != 0 && st[2 * r] == ss[2 * r]
                        || (st[2 * r] & K_KNOWN) != 0 && st[2 * r] == ss[2 * r] && st[2 * r + 1] == ss[2 * r + 1]);
                if (!same) diff |= 1 << r;
            }
            String p = cvWalk(code, pc, diff, ints, map, m);
            if (p != null) bad.add("after the new code (" + pc + "): " + p);
        }
        if (!bad.isEmpty()) throw new Fail("camview: GC register maps don't fit the new " + what + ": " + bad.get(0));
    }

    /** Forward over every path of code [lo, hi) from state st0; leaving it records {pc, state} in exits. */
    void cvRun(int[] code, int lo, int hi, int[] st0, java.util.Map<Integer, Integer> map, List<String> bad, List<Object[]> exits, int[] m) {
        java.util.ArrayDeque<Object[]> work = new java.util.ArrayDeque<Object[]>();
        Set<String> seen = new HashSet<String>();
        work.push(new Object[] {lo, st0});
        int regs = st0.length / 2;
        while (!work.isEmpty()) {
            Object[] it = work.pop();
            int pc = (Integer) it[0];
            int[] st = (int[]) it[1];
            String key = pc + java.util.Arrays.toString(st);
            if (!seen.add(key)) continue;
            if (pc < lo || pc >= hi) { exits.add(new Object[] {pc, st}); continue; }
            if (seen.size() > 20000) throw new Fail("camview: GC check: too many paths");
            int w = code[pc], op = w & 0xff, A = (w >> 8) & 15, B = w >> 12, AA = w >> 8;
            Integer line = map == null ? null : map.get(pc);
            if (line != null && cvGcPoint(op)) {
                for (int r = 0; r < regs; r++) {
                    int kd = st[2 * r] & 3;
                    if ((line >> r & 1) != 0 && kd != K_REF && kd != K_NUL) bad.add("@" + pc + " v" + r + " is marked as a reference but holds " + (kd == K_INT ? "an int" : "anything"));
                    // only fresh references (an invoke's result, new-instance) are held by this frame alone; the ones read
                    // off fields (AvmMode, mView) stay reachable through their owners while this runs on the UI thread
                    if ((line >> r & 1) == 0 && kd == K_REF && (st[2 * r] & K_FRESH) != 0 && cvWalk(code, pc, 1 << r, 0, null, m) != null)
                        bad.add("@" + pc + " v" + r + " holds a new reference that is still used but isn't marked");
                }
            }
            int[] ns = st.clone();
            int[] next = {pc + (op == 0 ? 1 : W[op])};
            switch (op) {
                case 0x00: if (w != 0) throw new Fail("camview: GC check: payload in the new code"); break;
                case 0x01: case 0x07: ns[2 * A] = st[2 * B]; ns[2 * A + 1] = st[2 * B + 1]; break;
                case 0x0a: cvSet(ns, AA, K_INT, 0); break;
                case 0x0b: cvSet(ns, AA, K_INT, 0); cvSet(ns, AA + 1, K_INT, 0); break;
                case 0x0c: cvSet(ns, AA, K_REF | K_FRESH, 0); break;
                case 0x0e: next = new int[0]; break;
                case 0x12: { int v = B << 28 >> 28; cvSet(ns, A, (v == 0 ? K_NUL : K_INT) | K_KNOWN, v); break; }
                case 0x13: { int v = (short) code[pc + 1]; cvSet(ns, AA, (v == 0 ? K_NUL : K_INT) | K_KNOWN, v); break; }
                case 0x16: { int v = (short) code[pc + 1]; cvSet(ns, AA, K_INT | K_KNOWN, v); cvSet(ns, AA + 1, K_INT | K_KNOWN, v < 0 ? -1 : 0); break; }
                case 0x1a: cvSet(ns, AA, K_REF, 0); break;
                case 0x22: cvSet(ns, AA, K_REF | K_FRESH, 0); break;
                case 0x28: next = new int[] {pc + (byte) AA}; break;
                case 0x29: next = new int[] {pc + (short) code[pc + 1]}; break;
                case 0x2b: next = cvSwitch(code, pc); break;
                case 0xd8: cvSet(ns, AA, K_INT, 0); break;
                case 0xf2: cvSet(ns, A, K_INT, 0); break;
                case 0xf4: cvSet(ns, A, K_REF, 0); break;
                case 0xf5: case 0xf7: break;
                default:
                    if (op >= 0x32 && op <= 0x3d) next = new int[] {pc + 2, pc + (short) code[pc + 1]};
                    else if (op >= 0xb0 && op <= 0xba) cvSet(ns, A, K_INT, 0);                  // int ops, 2addr
                    else if (op >= 0xd0 && op <= 0xd7) cvSet(ns, A, K_INT, 0);
                    else if (op >= 0xd9 && op <= 0xe2) cvSet(ns, AA, K_INT, 0);
                    else if (!(op >= 0x6e && op <= 0x72 || op >= 0xf8 && op <= 0xf9)) throw new Fail("camview: GC check can't follow op " + Integer.toHexString(op));
            }
            for (int x : next) work.push(new Object[] {x, ns});
        }
    }

    static void cvSet(int[] st, int r, int kind, int v) { st[2 * r] = kind; st[2 * r + 1] = v; }

    static int[] cvSwitch(int[] code, int pc) {
        int p = pc + (code[pc + 1] | code[pc + 2] << 16), cnt = code[p + 1];
        boolean packed = (code[pc] & 0xff) == 0x2b;
        int[] r = new int[cnt + 1];
        r[0] = pc + 3;
        for (int i = 0; i < cnt; i++) {
            int e = packed ? p + 4 + 2 * i : p + 2 + 2 * cnt + 2 * i;
            r[i + 1] = pc + (code[e] | code[e + 1] << 16);
        }
        return r;
    }

    /**
     * Every path of code from pc: is a register of <reads> read, or one of <ints> marked by a map line at a GC point,
     * before it is written? The problem, or null. Stops at a return; any op it can't follow, or a try block: Fail.
     */
    String cvWalk(int[] code, int pc0, int reads, int ints, java.util.Map<Integer, Integer> map, int[] m) {
        java.util.ArrayDeque<int[]> work = new java.util.ArrayDeque<int[]>();
        Set<String> seen = new HashSet<String>();
        work.push(new int[] {pc0, reads, ints});
        while (!work.isEmpty()) {
            int[] it = work.pop();
            int pc = it[0], rd = it[1], in = it[2];
            if ((rd | in) == 0 || !seen.add(pc + ":" + rd + ":" + in)) continue;
            if (pc < 0 || pc >= code.length) throw new Fail("camview: GC check: walked off the method");
            if (inTry(m, pc, pc + 1)) throw new Fail("camview: GC check: stock code after the new code is in a try block");
            int w = code[pc], op = w & 0xff, A = (w >> 8) & 15, B = w >> 12, AA = w >> 8, R = 0, Wr = 0;
            int[] next = {pc + cvW(code, pc)};
            Integer line = map == null ? null : map.get(pc);
            if (line != null && cvGcPoint(op) && (line & in) != 0) return "@" + pc + " a map marks v" + Integer.numberOfTrailingZeros(line & in) + " while it holds an int";
            if (op == 0x00) { if (w != 0) throw new Fail("camview: GC check walked into a payload"); }
            else if (op == 0x0e) next = new int[0];
            else if (op == 0x0f || op == 0x11) { R = 1 << AA; next = new int[0]; }
            else if (op == 0x10) { R = 3 << AA; next = new int[0]; }
            else if (op == 0x27) { R = 1 << AA; next = new int[0]; }
            else if (op == 0x01 || op == 0x07) { R = 1 << B; Wr = 1 << A; }
            else if (op == 0x04) { R = 3 << B; Wr = 3 << A; }
            else if (op == 0x0a || op == 0x0c || op == 0x0d) Wr = 1 << AA;
            else if (op == 0x0b) Wr = 3 << AA;
            else if (op == 0x12) Wr = 1 << A;
            else if (op >= 0x13 && op <= 0x15 || op == 0x1a || op == 0x1b || op == 0x1c || op == 0x22 || op >= 0x60 && op <= 0x66 && op != 0x61) Wr = 1 << AA;
            else if (op >= 0x16 && op <= 0x19 || op == 0x61) Wr = 3 << AA;
            else if (op == 0x1d || op == 0x1e || op >= 0x67 && op <= 0x6d && op != 0x68 || op == 0x26) R = 1 << AA;
            else if (op == 0x68) R = 3 << AA;
            else if (op == 0x1f) { R = 1 << AA; Wr = 1 << AA; }
            else if (op == 0x20 || op == 0x21 || op == 0x23 || op >= 0x52 && op <= 0x58 && op != 0x53 || op == 0xf2 || op == 0xf4) { R = 1 << B; Wr = 1 << A; }
            else if (op == 0x53 || op == 0xf3) { R = 1 << B; Wr = 3 << A; }
            else if (op >= 0x59 && op <= 0x5f && op != 0x5a || op == 0xf5 || op == 0xf7) R = 1 << A | 1 << B;
            else if (op == 0x5a || op == 0xf6) R = 3 << A | 1 << B;
            else if (op == 0x28) next = new int[] {pc + (byte) AA};
            else if (op == 0x29) next = new int[] {pc + (short) code[pc + 1]};
            else if (op == 0x2a) next = new int[] {pc + (code[pc + 1] | code[pc + 2] << 16)};
            else if (op == 0x2b || op == 0x2c) { R = 1 << AA; next = cvSwitch(code, pc); }
            else if (op >= 0x32 && op <= 0x37) { R = 1 << A | 1 << B; next = new int[] {pc + 2, pc + (short) code[pc + 1]}; }
            else if (op >= 0x38 && op <= 0x3d) { R = 1 << AA; next = new int[] {pc + 2, pc + (short) code[pc + 1]}; }
            else if (op >= 0x6e && op <= 0x72 || op == 0x24 || op >= 0xf8 && op <= 0xf9 || op == 0xee) {
                int cnt = B, u = code[pc + 2];
                int[] rs = {u & 15, u >> 4 & 15, u >> 8 & 15, u >> 12 & 15, A};
                for (int i = 0; i < cnt; i++) R |= 1 << rs[i];
            }
            else if (op >= 0x74 && op <= 0x78 || op == 0x25 || op == 0xfa || op == 0xfb || op == 0xef || op == 0xf0) {
                for (int i = 0; i < AA; i++) { if (code[pc + 2] + i >= 32) throw new Fail("camview: GC check: register > 31"); R |= 1 << (code[pc + 2] + i); }
            }
            else if (op >= 0xd8 && op <= 0xe2) { R = 1 << (code[pc + 1] & 0xff); Wr = 1 << AA; }
            else if (op >= 0xd0 && op <= 0xd7) { R = 1 << B; Wr = 1 << A; }
            else if (op >= 0x90 && op <= 0x9a) { R = 1 << (code[pc + 1] & 0xff) | 1 << (code[pc + 1] >> 8); Wr = 1 << AA; }
            else if (op >= 0xb0 && op <= 0xba) { R = 1 << A | 1 << B; Wr = 1 << A; }
            else throw new Fail("camview: GC check can't follow op " + Integer.toHexString(op) + " in stock code");
            if ((R & rd) != 0) return "@" + pc + " stock code reads v" + Integer.numberOfTrailingZeros(R & rd) + ", which the new code changed";
            rd &= ~Wr; in &= ~Wr;
            for (int x : next) work.push(new int[] {x, rd, in});
        }
        return null;
    }

    /** Whether method m's code holds the code units u in a row. */
    boolean contains(int[] m, int[] u) {
        int n = u4(m[2] + 12), at = m[2] + 16;
        for (int i = 0; i + u.length <= n; i++) {
            int k = 0;
            while (k < u.length && u2(at + 2 * (i + k)) == u[k]) k++;
            if (k == u.length) return true;
        }
        return false;
    }

    boolean same(int at, int[] u) {
        for (int i = 0; i < u.length; i++) if (u2(at + 2 * i) != u[i]) return false;
        return true;
    }

    int[] method(int c, String name, String proto) {
        int[] r = null;
        for (int[] m : methods(c)) {
            if (m[2] == 0 || !methName(m[0]).equals(name) || !protoStr(m[0]).equals(proto)) continue;
            if (r != null) throw new Fail("camview: two " + name + proto);
            r = m;
        }
        return r;
    }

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
