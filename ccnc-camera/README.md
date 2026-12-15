# ccNC Camera

The surround-view picture in a ccNC screen, while parked. Reverse stays with the stock camera app (its warnings,
timing and gear trigger are untouched). Not part of the ccNC package yet: installed over adb for car testing.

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
