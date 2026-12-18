# ccNC with HMG-API 2.0

This target builds the shared ccNC applications with HMG-API 2.0 hooks, a
launcher entry, the notification listener and a root service. It builds
on the integration in [release/hmg-api](https://github.com/JacobPantuso/ccnc-gen5w/tree/627b8e84bea4210e053a01209ae434296ea7778c).
The existing NEMESIS build keeps its own source sets and LivePatch tools.
Use only one package at a time. The packages share app IDs and data.

The manifest initially targets Creta Electric India SU2IEV 260902. The
front panel uses vehicle-specific encodings and the settings bridge uses
the stock option tables for this firmware. Check the map, climate data,
equipment and settings before adding other targets. The UI changes use
the existing per-feature switches under General → ccNC System Changes.
Recognized features default on. There is no global opt-in.

## Scope

- The same launcher, Setup, profile, climate, media, phone, EV, PHEV,
  navigation, radio, weather, voice memo, storage and automation apps ship
  in the mod. Home installs last.
- The startup profile chooser runs in the factory consent window. Volume,
  USB, side popups, welcome video and the climate and seat keys use the
  hooks below. The side popup switch also suppresses the Media Off
  refresh for the first 60 seconds of boot, leaving page activation alone.
- HMG-API handles vehicle readings and commands including conditioning and
  ambient colour. AC and DC charge targets are read-only here. Use the
  vehicle EV screen to change them. Automation omits the direct BCM
  window implementation and applies its own action policy.
- The separate Voice companion and the camera theme are outside this
  change. The factory camera runs unchanged. No camera mod hooks or
  artwork declarations are included.

A development fork ran on one car with an earlier version of these
changes. This upstream SDK variant still needs an on-car test. The test
firmware, keys, fonts, artwork and build outputs are private inputs.

## The six system changes, as hooks (`creta/mod/src/dev/ccnc/hmgapi/CcncHooks.java`)

Every hook: optional point (`"optional": true`: missing on a car = that change stays stock); switched in ccNC Setup >
General > ccNC System Changes (`Settings.Global ccnc_change_<step>`, "0" = off, read each time the hook acts, unreadable
= off); any error = the car's own behaviour; no ccNC mod hook in the rear camera's, eCall's or telematics' processes.

| Step | Where (process) | Points | What |
|---|---|---|---|
| volume | system_server | `framework.HkmcLoader.automotiveService` (observe), `framework.MicomVolumePanel.onShowVolumeChanged` / `…New` (replace) | The stock strip is skipped only while ccNC Home's bar can draw: both strip methods hooked (then `sys.ccnc.volume_hook=1`, without which Home draws no bar), the switch on, and Home's `VolumeBarAlive` marker running (VolumeOsdService starts it once it reads the car's volume, stops it when it can't; checked about once a second on the mod's own background thread; the hook on the volume path only reads that volatile answer, never a binder call; not checked yet or a failed check = stock strip). Otherwise the stock strip shows: never both, never neither. The bar service starts at boot (StartupProfile's BOOT_COMPLETED and start signals), not only when Home's screen opens; a mute change always shows. The AV-off ("Media off") OSD: `showNotification` is change-only and every other id is shown too on this firmware (SUPPORTED_OSD_PRIORITY: stepofspec 110 > 44), so it's left alone; ccNC Home's notification listener removes it as soon as it's posted (upstream's way) |
| sideosd | RightScreenHome | `rightscreen.SplitScreenService.canShowSsOsd` (replace) | Answers false (all its variants and the binder stub end there), as the NEMESIS step did |
| climate | HKMC_Climate | `climate.ClimateManager.openClimate` / `openSeats` (observe), `framework.ContextImpl.startActivity` (change) | Only on that thread while the key handler runs, only for the exact stock components NewClimateControl / SeatHeatVentPopup, only when ccNC Climate is installed, signed with our key and resolves the stock action: the intent goes to ccNC Climate (same action, extras and flags). The seat key opens ccNC's SeatOverlayActivity (an activity start, as the stock one is; the NEMESIS step's broadcast form isn't possible with a change-only point) |
| welcome | com.mobis.welcome | `framework.VideoView.setVideoUri` (change) | `android.resource://com.mobis.welcome/<welcome_hyundai*>` becomes `/data/ccnc/video/welcome_hyundai.mp4` (setup.sh copies it, 644 in a 755 root folder); goodbye and other videos stay stock |
| consent | SystemUI | `systemui.ConsentScreen.init` / `confirm` (observe), `framework.WindowManagerImpl.addView` (change); called/read: `ConsentScreen.canClose`, `ConsentScreen.container` | The start-up profile chooser inside the stock window (below) |
| usbfiles | USB Music | `usbmusic.AlertPopupView.show` (replace); read: `.type`, `.dismissListener` | For PopupType NOT_SUPPORTED_FILE only: the popup's own close step (onDismiss) without the popup, as the NEMESIS step did; ccNC Home's UsbWatch shows its message |

### Start-up profile chooser (camera-safe design)

- After `ConsentScreen.init()` (SystemUI's main thread, the window just added, no frame drawn yet) the hook loads ccNC
  Home's code from its APK (only when Home is signed with our key) and calls `StartupChooser.host(...)`. The chooser is
  added as the **last child of the stock window's root view** (`container`, a FrameLayout), MATCH_PARENT, opaque and
  clickable: it is in the window's first frame and covers the stock content completely; no touch reaches the stock
  buttons. If the stock screen rebuilds its content (language/layout change: removeAllViews + new content), a hierarchy
  listener puts the chooser back on top in the same pass.
- The existing addView hook requests hardware drawing for the whole stock startup window.
  Only during init, with the chooser enabled and Home verified, the exact stock container (title ConsentScreen,
  type 2033, flags 0xa20) gets FLAG_HARDWARE_ACCELERATED. This leaves window order, input and confirmation alone.
  The observation-only windowParams point is unused. A same-boot crash marker suppresses the request on recovery.
  Check ccncStartup for first draw canvasHardware and windowHardware, then compare draw timings.
  The chooser reads no gear, ACC or reverse state.
- Continue (countdown end or a tap): the selection with the stock CHANGE_FOCUS_CONSENT broadcast, 600 ms later
  `Points.call(canClose)`; only if it answers true, `Points.call(confirm)`. Otherwise "Continuing as X once the car is
  ready…" and it asks again every 2 s. canClose is the stock timer's own gate (screen enabled, no early camera, no
  reverse, power/call state, ACC 0, no locale dialog, no update view, no valet, profile known). The stock 10 s timer
  keeps running underneath. Never HIDE_CONSENT_SCREEN, never CLOSE_CONSENTSCREEN_FORCE.
- Bounded: canClose() also needs the stock screen's ACC status to be 0 (it starts at 5 and changes only on the ACC
  broadcast), no valet, power on or a call, a known profile and no language dialog. The stock Done button doesn't ask
  it, but the chooser covers that button: so when canClose() has said no for 12 s after the tap or countdown, the
  chooser leaves and the stock screen (profile already selected) is what's seen, with its own Done button. The mod
  log then lists the stock screen's own int/boolean fields (canClose()'s inputs among them) for the car visit.
- The screen goes away by its own removal (`dD`: confirm flag, window removed): the chooser goes with it.
- Fail-safe: any point missing, the switch off, Home missing or not ours, an error while opening, drawing or
  continuing → the chooser removes itself and the stock screen is what's seen. One strike: a marker in SystemUI's files
  ("<boot id> <SystemUI pid>") is written when the chooser opens and removed when it leaves or confirm() runs; if
  SystemUI restarted in the same boot with the marker still there (it died with the chooser up), the next start-up
  screen is the stock one, once. A power-off or a soft start with the chooser up is no strike.
- Labelled guess: after the chooser itself continued with another profile, the stock screen shows its "loading"
  popup (individual_loading_popup, an AlertDialog window of the same type) for up to 15 s over everything. The
  `WindowManagerImpl.addView` hook makes only that window invisible and untouchable (alpha 0, no dim): within 20 s
  (elapsedRealtime, so a car off/on never stays inside it) of the chooser's own confirm(), type 2033, a dialog whose
  content holds SystemUI's `id/loading_icon` (only that layout has it on 260902; not the language dialog or the driving
  notice), never a start-up screen's root, added from ConsentScreen's code. A new start-up screen's init() clears the
  last chooser's state first. The chooser
  shows "Continuing as X…" meanwhile.
- Data: ccNC Profile's provider (photos, default profile, auto-advance), the stock UserProfileManager (names,
  passwords). Theme: last start's copy (no binder call on SystemUI's main thread), refreshed off it for next time.
  Theme packs' own colours/fonts aren't readable from SystemUI (Home's private files): built-in themes only there.
- ccNC Home does nothing of its own at start-up under HMG-API (no default-profile broadcast that could land after
  the driver's tap).

## Root service (least privilege)

`dev.ccnc.common.RootServer` (mod service, root, abstract socket `@ccnc-root`): only ccNC apps' uids (packages.list)
whose package is signed with ccNC's key alone (packages.xml's certificate against the mod's `bin/app-signer`, written
by the build: an app installed later under a removed ccNC app's name is refused),
and only these command shapes (`RootServer.permit`, host-tested): a ccNC setting (`settings put global
ccnc_hardkeys|ccnc_callscreen|ccnc_change_<step> 0|1`); a restart through HMG-API's gear check (`hmgapid reboot`,
exit 75 not in P; an unknown gear is asked again for ~15 s, never taken as P); the requesting app's own scripts in
its own data folder (Storage's scan/clean/usb-delete, the developer menu's log collect/copy) with plain-path
arguments; removing its own temporary folders; the default-home tool from the requesting app's own APK. Anything else:
exit 13, logged. Residual: those scripts' contents are written by the apps themselves, so a compromised ccNC app could
still run its own script as root.

## Build and test

Run `sh creta/test/hooks-test.sh` and `bash ccnc-climate/test/front-panel-test.sh` with a JDK and Android SDK.
The firmware-specific test scripts take locally provided stock files. [NOTES.md](NOTES.md) describes historical
observations from earlier firmware.

For local builds, keep licensed assets in ignored folders. The helper `creta/private-assets.sh` takes
a local unpacked upstream release directory with `files/apks`. Only use assets you have permission to use.
Keep the resulting build private.

Export `ANDROID_HOME`, `HMGAPI_SDK` (unpacked HMG-API 2.0 SDK), `MOD_KEY` (with its adjacent .pub), `MOD_UUID`,
`SIGN_KS` (PKCS12), `SIGN_ALIAS`, `SIGN_PASS_FILE`, `STOCK` (local stock system directory for comparison)
and optionally `CAR_MODS` (space-separated paths without spaces for the coexistence test).
Run `bash creta/build.sh` to build and validate locally. The script runs the mod plan on the Creta map
and checks signer identity and coexistence with the supplied mods.
