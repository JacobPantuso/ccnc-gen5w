# ccnc.gen5w: the ccNC for Gen5W package

Everything in one required NEMESIS package: the 13 ccNC apps (pm installed, /system untouched) plus the
LivePatch steps (NEMESIS mounts patched copies at boot; nothing is written to /system):

| step | target | tool | on a firmware it doesn't fit |
|---|---|---|---|
| patch.1 volume | /system/framework/automotive-service.odex | `bin/lp-ccnc volume` (volume strip + the system's boot AV-off OSD) | left stock (exit 10) |
| patch.2 sideosd | /system/app/RightScreenHome.odex | `bin/lp-ccnc sideosd` (canShowSSOsd(), canShowSSOsd(ZZZ), WithoutVR(), WithDispOff(); the drive mode popup becomes a broadcast and ccNC Home draws its own, `DriveModePopup`) | left stock |
| patch.3 climate | /system/app/HKMC_Climate.odex | `bin/lp-ccnc climate` | left stock |
| patch.4 welcome | /system/app/WelcomeGoodbye.apk | `bin/lp-welcome` (Kia/Hyundai video by brand; only welcome_hyundai*/welcome_kia* entries) | left as it is |
| patch.6 usbfiles | /system/app/HKMC_USBMusic.odex | `bin/lp-ccnc usbfiles` ("No supported files" dialog off; ccNC Home shows the message) | left stock |
| patch.7 lowbattery | /system/app/HKMC_TAppEV3.odex | `bin/lp-ccnc lowbattery` (the EV app's low-battery popup launch becomes a broadcast and it no longer asks CarPlay for the screen; ccNC Home shows its own popup over whatever is on screen) | left stock |
| patch.8 rearcam | /system/app/HKMC_RearCamera.apk | `bin/lp-rearcam` (images only: ccNC-style camera controls, day and night, and the car pictures in the colour from `/data/ccnc/rearcam/paint`; warnings, sensor and state images, text, layouts and the odex stay stock; `ccnc-rearcam/`) | left stock |
| patch.9 valet | /system/app/HKMC_TAppVRM.apk | `bin/lp-valet` (the Valet Mode lock screen's three layouts, the app's keypad and PIN-box images day and night, and the guide text's "subscriber" → "owner"; the odex, so the PIN check, lockout and every way to end valet, stays stock; `ccnc-valet/`) | layouts left stock on another firmware; the rest by image size |
| patch.10 callpopup | /system/app/HKMC_BtPhoneContacts.odex | `bin/lp-ccnc callpopup` (the stock incoming-call popup's window type 2008 → 2002: above every app, under ccNC's call screen; no Setup switch, `lp-off/callpopup` works) | left stock; ccNC Home then waits for the stock popup and puts its screen on top again |
| patch.12 navimap | /system/app/HKMC_Navi_ExSL.odex | `bin/lp-ccnc navimap` (the stock navigation also draws its home-widget map while ccNC Home is in front, for the Map card: one comparison in the render thread's front-activity check, which named an old home screen; guidance, voice and the full map untouched). Not on a car yet | left stock, also where the stock home screen isn't Launcher_WP3; the Map card then shows no car map |
| patch.14 lowbattery | /system/app/HKMC_TAppEV3.apk | `bin/lp-ccnc lowbatteryapk` (the same as patch.7, only on a car where another package replaced the EV app and its .odex is gone) | left as it is |
| patch.13 drivemode | /system/app/HKMC_VehicleSetting.odex | `bin/lp-ccnc drivemode` (the vehicle settings app sends a drive mode change to the right screen everywhere, not only over CarPlay / Android Auto: in the method that shows the popup, its two canShowSSOsd answers count as yes; its checks for an emergency call, screen off, the driver's alert setting and, in North America, reverse stay; ccNC Home refuses reverse in every region). No Setup switch: goes with sideosd. Not on a car yet | left stock, also where sideosd can't hand the popup over: ccNC's popup then only comes over CarPlay and Android Auto, or stock's own shows. While sideosd is turned off: stock's popup. Cars without the wide screen, or below specification 25, never come through this code and keep stock's own popup |

Build: `V=<version> ./mkgen5w.sh` (always a clean car build signed with keys/ccnc-apps.keystore; `NEMESIS_MIN=<x>` to change the minimum) -> dist/ (package zip, USB stick zip, .sha256, unpacked tree).

## Install, update and uninstall

| Phase | What happens |
|---|---|
| LivePatch prepare | NEMESIS runs each step's tool on the stock file. Doesn't fit → file left stock (exit 10); tool error → install stops, nothing committed. Each tool records its result in `/data/ccnc/livepatch/<step>` for the developer menu. |
| `scripts/pre.sh` | Installs the 14 apps (one `sys.boot_completed` toggle around all of them). If one fails, the apps this run added are removed again and the install stops **before** NEMESIS commits the patches. |
| commit | NEMESIS records the package; the patched files are mounted at the next restart. |
| `scripts/post.sh` | Turns on the notification listener, developer-menu tools, missing step records (from `nemesis livepatch status`), HMG-API stock copies of `automotive-service.odex` and `RightScreenHome.odex` (from `nemesis livepatch stock`; recorded in `/data/ccnc/hmgapi-stock`, refreshed when stock changes). Never fails the install. |
| update | The old version's `preun.sh` sees the new version staged and keeps the apps; the new `pre.sh` installs over them. |
| uninstall (`preun.sh`) | Removes the other apps, the listener, our HMG-API stock copies, and records. ccNC Climate and Home stay until the restart (the patched files stay mounted until then); Home removes both and `/data/ccnc` at the next boot (`UninstallCleanup`). |

## Turning steps off (ccNC Setup)

Setup > General > ccNC System Changes has a switch per step, all on by default (`dev.ccnc.common.SystemChanges`):

| switch | where | takes effect |
|---|---|---|
| a LivePatch step | `/data/ccnc/lp-off/<step>` exists: the step's tool passes the file through stock (exit 10) and records `off` | **Apply Changes** (asked when the page is left) runs `nemesis livepatch repair ccnc.gen5w` (every output rebuilt by the tools, no cache), then the restart |
| volume off, sideosd on | `lp-ccnc volume` runs `DexPatch avoff`: the strip stays stock, the boot AV off OSD the side-popups step causes is still skipped; ccNC Home's own volume bar stays out while the record says `off` | as above |
| NAV / MEDIA / SETUP keys | `settings global ccnc_hardkeys` 0/1 (`HardKeyReceiver`) | at once |
| star buttons (☆ head unit, ★ steering wheel) opening a ccNC app | not a switch: Setup > Button stores `dev.ccnc.star.<app>` in the mode service, ccNC Home's `StarKeyReceiver` opens the app; `preun.sh` sets them back to None. The stock Custom Button page resets a ccNC choice to None when it opens, and on some firmware holding the button opens it, so while one is set the hold opens ccNC Setup's page instead (priority 1000, stock 0) | at once |
| ccNC Camera | LivePatch step `camview` on `/system/app/HKMC_RearCamera.odex`: stock runs the camera and module; its surround-view window starts INVISIBLE in every gear and stays so in P, and in R / D while stock's own `isTopActivity` says ccNC Camera's activity (class `com.hkmc.intent.action.CAMERA_APP_START`) is in front. A watchdog in stock's UI handler (message 36, at once and then every 200 ms, counting ticks in `arg1`) broadcasts `CAMERA_APP_START` and keeps isAlphaReady set while hidden, and shows the window only for ccNC Camera not in front (R / D) after the 1.8 s grace, or the vehicle-settings camera; while stock's camera error screen is set it broadcasts `ERROR_SCREEN_ON` every tick. RCTA, the door icon and the error screen are drawn by ccNC Camera (revision 13), and parking assist with stock's own RspaView loaded into ccNC Camera (revision 14). With the module off in P / D the window is set GONE. Revision 17, rear-camera-only cars (stock's RearMode screen): its window starts INVISIBLE too; a watchdog in RearMode's UI handler (message 44, from MSG_SHOW_WINDOW and then every 250 ms) keeps it hidden while ccNC Camera is in front and shows it in P, in view modes past plain rear view (driving rear view, trailer, RSPA), on the camera error screen, or when ccNC Camera isn't in front 1.75 s after the window opened or, after that, for 1 s; AvmMode's watchdog likewise shows stock only after 0.8 s without ccNC Camera in front, and ccNC Camera takes the front back at once when an app (CarPlay, Android Auto, a call) comes up over it in R; firmware whose RearMode differs (NEEV.CAN 231215) keeps RearMode stock. On those cars ccNC Camera draws stock's rear screen itself: the picture over 0..1280, RCTA, the caption, stock's static guide lines, and on the right the parking-sensor view (getPASOption 1..5, from onVehicleWarningStatus 9..17, values kept from start-up by KeepWarm) or the clock. ccNC Camera's `CamView` receiver opens ccNC Camera (draw only) on that or on `REVERSE_ON` while the record is `applied` | after a restart |
| ccNC Voice (only listed with ccNC Voice installed, or installable: NEMESIS's storage on /oem_data) | off = `nemesis uninstall ccnc.voice`; on = install it from the NEMESIS Store. The voice button's patch (`voicekey` on `/system/app/HKMC_VoiceHandler.odex`: the stock voice app stops answering a front PTT) is ccNC Voice's own (`voice/bin/lp-voicekey`), so it comes and goes with the package; ccNC Home's `VoiceKey` takes the voice-app key slot and opens ccNC Voice on a short press while the step's record is `applied`. Holds stay the phone's assistant | after a restart |

The switches are written through NEMESIS root, kept over updates (an update's install runs the tools with them) and
removed on uninstall. `/data/ccnc/lp-off/.restart` lists the steps changed since the last restart, for Setup's status
lines. The exec rule "the output depends only on the input and the args" is bent here as `lp-welcome` already does with
the car's brand (and `lp-rearcam` with the car colour): the switch is a third input, so a change is only ever applied by a repair, which skips the cache.
Known gap: should another package that patches one of the same files be installed and later removed, NEMESIS may reuse
the output it cached before the switch changed; a repair (`nemesis livepatch repair ccnc.gen5w`) puts it right.

NEMESIS's cache key has the md5 of a step's script (`bin/lp-*`), not of the jar or files behind it. When `DexPatch`'s
output changes, raise the patcher revision in `bin/lp-ccnc`, or reinstalling the same package version reuses the old
patched file.

## Car test before a release

1. Install (or update) on the car; restart.
2. Developer menu: every step **Active**; HMG-API hooks on (`hmgapid engine map`).
3. Climate and seat buttons open ccNC Climate; no Gen5W volume strip; no side popups on track change; no "Media off"
   at boot; startup video; wireless CarPlay.
   Start-up screen, each after a full restart with `logcat -b crash -b main -v time` running for 40 s (the stock screen's
   hidden window shows itself 12 s after it opens, only if it's still open): continue within a few seconds; leave the
   chooser alone past 12 s; with another driver picked. No `com.android.systemui` crash, the stock screen never shows over
   ccNC's chooser. With ccNC Profile and Home's chooser unavailable, the stock screen must appear by itself after 12 s.
4. Setup > General > ccNC System Changes: turn off Climate Buttons and ccNC Volume Bar, leave the page, Apply Changes, restart: the
   buttons open the stock climate screens, the Gen5W volume strip shows and ccNC's bar doesn't, no "Media off" at boot,
   the developer menu shows both "Turned off in ccNC Setup". Turn them back on, apply, restart: as in 3. NAV key off:
   opens the stock navigation at once.
