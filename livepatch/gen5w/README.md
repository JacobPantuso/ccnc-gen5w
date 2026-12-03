# ccnc.gen5w: the ccNC for Gen5W package

Everything in one required NEMESIS package: the 11 ccNC apps (pm installed, /system untouched) plus the
LivePatch steps (NEMESIS mounts patched copies at boot; nothing is written to /system):

| step | target | tool | on a firmware it doesn't fit |
|---|---|---|---|
| patch.1 volume | /system/framework/automotive-service.odex | `bin/lp-ccnc volume` (volume strip + the system's boot AV-off OSD) | left stock (exit 10) |
| patch.2 sideosd | /system/app/RightScreenHome.odex | `bin/lp-ccnc sideosd` (canShowSSOsd(), canShowSSOsd(ZZZ), WithoutVR(), WithDispOff()) | left stock |
| patch.3 climate | /system/app/HKMC_Climate.odex | `bin/lp-ccnc climate` | left stock |
| patch.4 welcome | /system/app/WelcomeGoodbye.apk | `bin/lp-welcome` (Kia/Hyundai video by brand; only welcome_hyundai*/welcome_kia* entries) | left as it is |
| patch.6 navipopup | /system/app/HKMC_NaviPopupService.apk | `bin/lp-naviskin popup` (ccNC card, buttons, icons and spinners for the navigation's popups; PNG entries only) | left stock, per image group |
| patch.7 naviscreen | /system/app/HKMC_Navi_ExSL.apk | `bin/lp-naviskin navi` (ccNC start-up loading screen, searching spinner, OSD strip; PNG entries only) | left stock, per image group |
| patch.8 usbfiles | /system/app/HKMC_USBMusic.odex | `bin/lp-ccnc usbfiles` ("No supported files" dialog off; ccNC Home shows the message) | left stock |

One service, for a file LivePatch can't take (it is on the map storage, not /system):

| service | target | what | when it doesn't fit |
|---|---|---|---|
| service.0 navimap | /storage/navi2/navi/BIN/G4x/oem_std5_*.npkg (the pack the navigation has open) | `bin/navimap.sh` builds ccNC's copy (`Npkg skin`: map buttons, menus, search, lists, keyboard recoloured) into `/data/ccnc/naviskin` and bind-mounts it at boot, before the navigation starts and only over the exact pack it was built from | left stock (`unsupported`); stock in safe mode, after two navigation crashes (`crashed`), or with `/data/ccnc/naviskin/off` |

Build: `V=<version> ./mkgen5w.sh` (always a clean car build signed with keys/ccnc-apps.keystore; `NEMESIS_MIN=<x>` to change the minimum) -> dist/ (package zip, USB stick zip, .sha256, unpacked tree).

## Install, update and uninstall

| Phase | What happens |
|---|---|
| LivePatch prepare | NEMESIS runs each step's tool on the stock file. Doesn't fit → file left stock (exit 10); tool error → install stops, nothing committed. Each tool records its result in `/data/ccnc/livepatch/<step>` for the developer menu. |
| `scripts/pre.sh` | Installs the 11 apps (one `sys.boot_completed` toggle around all of them). If one fails, the apps this run added are removed again and the install stops **before** NEMESIS commits the patches. |
| commit | NEMESIS records the package; the patched files are mounted at the next restart. |
| `scripts/post.sh` | Starts the map skin's service (it builds its copy in the background), notification listener, developer-menu tools, missing step records (from `nemesis livepatch status`), HMG-API stock copies of `automotive-service.odex` and `RightScreenHome.odex` (from `nemesis livepatch stock`; recorded in `/data/ccnc/hmgapi-stock`, refreshed when stock changes). Never fails the install. |
| update | The old version's `preun.sh` sees the new version staged and keeps the apps; the new `pre.sh` installs over them. |
| uninstall (`preun.sh`) | Removes the other apps, the listener, our HMG-API stock copies, records and the map skin's copy now (a mounted copy stays readable until the restart). ccNC Climate and Home stay until the restart (the patched files stay mounted until then); Home removes both and `/data/ccnc` at the next boot (`UninstallCleanup`). |

## Turning steps off (ccNC Setup)

Setup > General > ccNC System Changes has a switch per step, all on by default (`dev.ccnc.common.SystemChanges`):

| switch | where | takes effect |
|---|---|---|
| a LivePatch step | `/data/ccnc/lp-off/<step>` exists: the step's tool passes the file through stock (exit 10) and records `off` | **Apply Changes** (asked when the page is left) runs `nemesis livepatch repair ccnc.gen5w` (every output rebuilt by the tools, no cache), then the restart |
| volume off, sideosd on | `lp-ccnc volume` runs `DexPatch avoff`: the strip stays stock, the boot AV off OSD the side-popups step causes is still skipped; ccNC Home's own volume bar stays out while the record says `off` | as above |
| navimap | `/data/ccnc/naviskin/off` (`bin/navimap.sh`'s own switch; on again clears an `off`/`crashed` record and starts the service) | the restart |
| NAV / MEDIA keys | `settings global ccnc_hardkeys` 0/1 (`HardKeyReceiver`) | at once |

The switches are written through NEMESIS root, kept over updates (an update's install runs the tools with them) and
removed on uninstall. `/data/ccnc/lp-off/.restart` lists the steps changed since the last restart, for Setup's status
lines. The exec rule "the output depends only on the input and the args" is bent here as `lp-welcome` already does with
the car's brand: the switch is a third input, so a change is only ever applied by a repair, which skips the cache.
Known gap: should another package that patches one of the same files be installed and later removed, NEMESIS may reuse
the output it cached before the switch changed; a repair (`nemesis livepatch repair ccnc.gen5w`) puts it right.

NEMESIS's cache key has the md5 of a step's script (`bin/lp-*`), not of the jar or files behind it. When `DexPatch`'s
output changes, raise the patcher revision in `bin/lp-ccnc`, or reinstalling the same package version reuses the old
patched file.

## Car test before a release

1. Install (or update) on the car; restart.
2. Developer menu: every step **Active**; HMG-API hooks on (`hmgapid engine map`).
3. Navigation: the loading screen at the first map open after a restart is ccNC's; a route question (for example a new
   destination while guiding) shows the ccNC card and buttons; guidance runs as
   before; `logcat -s NaviPopupService` shows no resource errors.
   Map skin: after the install, wait until the developer menu shows "Navigation Map Skin: Ready" (a few minutes), restart,
   and check it shows Active; the map buttons, menus, search, result lists and keyboard are ccNC slate with the ccNC
   accent, signs and map colours as before; guidance, search and the keyboard work as before for a full drive;
   `nemesis log service ccnc.gen5w/navimap` shows the mount and no crash.
4. Climate and seat buttons open ccNC Climate; no Gen5W volume strip; no side popups on track change; no "Media off"
   at boot; startup video; wireless CarPlay.
   Start-up screen, each after a full restart with `logcat -b crash -b main -v time` running for 40 s (the stock screen's
   hidden window shows itself 12 s after it opens, only if it's still open): continue within a few seconds; leave the
   chooser alone past 12 s; with another driver picked. No `com.android.systemui` crash, the stock screen never shows over
   ccNC's chooser. With ccNC Profile and Home's chooser unavailable, the stock screen must appear by itself after 12 s.
5. Setup > General > ccNC System Changes: turn off Climate Buttons and ccNC Volume Bar, leave the page, Apply Changes, restart: the
   buttons open the stock climate screens, the Gen5W volume strip shows and ccNC's bar doesn't, no "Media off" at boot,
   the developer menu shows both "Turned off in ccNC Setup". Turn them back on, apply, restart: as in 4. NAV key off:
   opens the stock navigation at once.
