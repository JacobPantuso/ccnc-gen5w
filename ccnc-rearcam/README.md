# ccnc-rearcam: the camera screen's look

LivePatch step `rearcam` (`livepatch/gen5w/template/bin/lp-rearcam`, NEMESIS `patch.8`) rewrites images in a copy of
the stock `HKMC_RearCamera.apk` (reverse camera, surround view, parking assist). Nothing else in the app changes: the
odex (so the gear trigger, timing, warnings and tones are all stock code), the manifest, `resources.arsc`, layouts,
text and META-INF keep their content (stored entries are copied as they are and stay 4-byte aligned; deflated ones are
compressed again). The step is on by default; the owner can turn it off in Setup > ccNC System Changes > ccNC Camera
Screen.

- **Controls** in the ccNC style, day (light) and night (dark): the camera-view buttons' plate and selection glow,
  back, plus / minus, zoom, brightness bars, check boxes and radio buttons; and the camera settings screens (page,
  title bar, list rows and dividers, popup card and title strip, bottom buttons, the brightness slider's knob, value
  bubble and centre mark, settings plus / minus). The stock text colours stay, so surfaces keep their stock
  lightness, except the popup title and value bubble: slate, day and night. The popup card and bottom buttons are
  shared with the parking-assist guide popup, which changes look with them (its text and pictures stay stock). Drawn
  by `Art.java` at build time from the ccNC palette (no firmware art in the repository). Older camera apps (Korean
  V039, US V015, Kia V016) have one dark image set in other sizes and get art of their own (groups ending `@older`),
  picked by whether the app has a night image folder. A group goes in only when every stock entry in it has the same kind
  (PNG / lossless WebP), size and 9-patch layout as ours; otherwise that group stays stock.
- **Car colour**: the white car pictures (the parking-sensor top view and the camera-view pictures) are recoloured on
  the unit (`Paint.java`). Only white cars: a render whose car is dark or silver is left stock, and a car's day and
  night pictures change together or not at all. Parking-assist frames are never painted. The colour is chosen in
  Setup > ccNC System Changes > Car Colour (`/data/ccnc/rearcam/paint`: black, grey, silver, red, blue, teal, green,
  gold; none = stock).

Can't change: the camera image and everything drawn in it (the 3D surround-view car, its colour, the guide lines) come
from the camera module as video; the parking tones are played outside Android. Warning, sensor, door, cross-traffic,
error and parking-assist images are never touched (`SkinTest` checks this). A failure in this step leaves the app
stock (exit 10) rather than stopping ccNC's install.

`Vp8l.java` / `Png.java` are a lossless WebP and PNG codec written for this (Android 4.4 has no lossless WebP encoder,
and the patcher runs under plain `dalvikvm`, without `android.graphics`).

## Build and test

    ./build.sh          # build/art + build/rearcam.jar, then ./offline-test.sh

`offline-test.sh` needs the stock app (`CCNC_STOCK=<dir with HKMC_RearCamera.apk>`) and, for the reference checks,
`dwebp` (libwebp). It checks that every stock image decodes exactly as libwebp reads it, that libwebp reads every WebP we
write, and the patcher's output (only listed art and car pictures change, stock kind and size, nothing protected,
exit codes, a group that doesn't fit stays stock, truncated input is an error).

When the jar or the art changes, raise the revision in `bin/lp-rearcam` (NEMESIS caches by the script's md5).
