# ccNC Camera

The surround-view picture in a ccNC screen, in P, R and D (the camview LivePatch step hands stock's screen to it; stock
still runs the camera and shows its own screen if ccNC Camera isn't in front in time). In the ccNC package since 2.1.1.

- Left rail: Home, Front / Rear, the module's three layouts (Wide, Top View, Corners: the stock view buttons'
  requestSelectMenu codes), Car Colour (a see-through colour over the top-view car, placed once by hand),
  Settings (camera brightness for day or night, and a link to ccNC Settings > Display > Camera Settings).
- The picture: 1780 x 720 at x 140, where the stock reverse screen puts it.
- Safety rules: see the CameraActivity class comment.
- Off the car it shows a stand-in picture (Demo). On a debuggable demo build, `--es card parked|failed|paused`
  shows a status card.

Build: `./build.sh` (car) or `TARGET_SDK=30 DEBUGGABLE=1 ./build.sh` (emulator).

Car test (car in P, adb connected):

    adb install -r build/ccnc-camera.apk
    adb shell am start -n dev.ccnc.camera/.CameraActivity
    adb logcat -s ccnc.camera

Don't shift and don't press the car's camera or parking buttons while it's open. Remove with
`adb uninstall dev.ccnc.camera`.

## How the picture works on this car (learned on the car, 2026-12-15)

- The picture is a hardware video layer under all windows. It shows only where every window above it is see-through,
  so this screen's window is translucent (like the stock camera windows) and draws nothing over the picture area.
- This car has surround view (`PgsManager.getCameraVariantCode() == 3`; `isSVideoSVM()` only picks the cheaper
  S-Video system). The surround-view module sends a real picture only while one of its views is on
  (`getAvmStatus().getmViewMode() != 1`). Opening the camera while it's off gives a black picture.
- Any view turning on (the car's camera button, R, parking assist, or `AvmManager.requestSelectMenu`) makes the
  parking service set "rear view" on: `requestReverseStatus()` turns true and `REVERSE_ON` is broadcast even in P.
  Only `getGearPStatus()` tells P from R. The stock AvmMode then opens the camera and shows its screen (a type 2035
  overlay, above every app) on `onRearViewStatusChanged` and `onAvmStatus`.

## Replacing the stock screen (plan)

The approach: the stock app keeps doing all the work (its triggers, timing, the camera, the module, warnings and
tones), and a DexPatch mode (`livepatch/tool`, run by `lp-ccnc` on `HKMC_RearCamera.odex`) only stops its window
from drawing and taking touches while a gate holds. ccNC Camera draws its own screen with the picture area left
see-through, so the stock app's picture shows in ccNC's layout. ccNC Camera never holds the camera in this mode.

- **P (first step):** the gate is: ccNC Camera asked for the view, it's in front, and `getGearPStatus()` is true.
  Anything else, or anything the patch can't read, shows the stock screen as usual. The stock screen must come back
  the moment the gear leaves P: the patch needs a stock event that always fires then (the gear listener in
  AvmMode's `SystemListener`: `onGearPStatus` / `onReverseStatus`). Still to confirm on the car: which events fire,
  in which order, when the driver shifts P -> R while the module is already on.
- **R (later):** the same gate without the gear condition. The risks:
  - Reverse is a safety function: if ccNC Camera isn't drawing (not installed, crashed, slow to start, killed for
    memory) while the stock window is hidden, the driver sees no rear picture or no guide lines. The gate would
    have to fail to stock on its own (no ccNC heartbeat within a short time -> stock window back), not depend on
    ccNC to bring it back.
  - Timing: stock's screen is up within its own reverse deadline; ccNC Camera starting as an activity adds time,
    so it would have to already be running or be started by the stock trigger itself.
  - Warnings drawn by the stock window (parking-sensor alerts, cross-traffic, door and error messages, parking
    assist) would be hidden with it, so ccNC Camera would have to show every one of them, or the patch would have
    to keep the stock window for any warning state.
  - Every new firmware has to be checked by the patch's shape matching; anything that doesn't fit stays stock.
