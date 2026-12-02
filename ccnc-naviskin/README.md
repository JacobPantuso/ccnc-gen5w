# ccnc-naviskin: ccNC look for the stock navigation

The stock navigation (`com.mnsoft.navi`) has two kinds of UI, and ccNC themes both without touching the engine code
(`libExSLNavi.so`, encrypted on the map storage) or anything that guidance depends on.

**Android views** (popups, loading screen): two PNG-only LivePatch steps.

| Step | File | What changes |
|---|---|---|
| `navipopup` (patch.6) | `/system/app/HKMC_NaviPopupService.apk` | The navigation's popups (route questions, alternative route, three-button, loading): ccNC card (24 px radius, `0xFA17212C`, 1 px light border, no title band), ccNC soft-pill buttons with the accent for pressed / jog-selected, line icons, accent arc spinners (generic, Hyundai, Kia; Genesis and eco keep theirs) |
| `naviscreen` (patch.7) | `/system/app/HKMC_Navi_ExSL.apk` | The start-up loading screen (`res/raw/loading_800x480.png`, and the home-widget one) on the ccNC Home background with the ccNC ring and arrow, the searching spinner, and the OSD strip (kept light: its text colour is dark in the binary layout) |

Not changed: `resources.arsc`, layouts, the manifest, META-INF, the odex files, and anything with text in it
(Korean loading screen, border-crossing digits, traffic icons).

**The engine's own UI** (map buttons, menus, search screens, result lists, keyboard, the engine's popups): the ExSL
engine draws it in GL from an image pack on the map storage, `/storage/navi2/navi/BIN/G45/oem_std5_<variant>.npkg`
(G40 on Kia; the Ioniq 6 uses `oem_std5_eco_hmc.npkg`, per its boot log). `Npkg` recolours that pack, and the
`navimap` service (`livepatch/gen5w/template/bin/navimap.sh`) puts the result in place:

- **Pack format** (STD5W.NAM 250807, no checksums; the image ids are name hashes): a `PRNM` header with two blocks,
  `RINM` (n keys, n {id, offset, size} records, then the images: u16 w, u16 h, u8 kind (0 plain, 1/2 9-patch), u8 bytes
  per pixel, u16 0, u32 zlib size, stretch data, zlib pixels) and `RSNM` (the screen layouts). Details in `Npkg.java`.
- **Recolour**: only images that are UI chrome (opaque pixels mostly dark neutral greys or mostly the stock teal, with
  under 3 % other colours). In those, dark greys take ccNC's slate tint at the same brightness and teal takes the
  ccNC accent `#00AAD2`; alpha, white text and light art stay. Signs, shields, flags, weather, POIs, lane pictures and
  the car marker have their own colours and are copied byte for byte, as are the keys, the layouts (`RSNM`), every
  image's size, kind and stretch data. On the 250807 packs: 1,492 of 8,296 images (eco) and 1,523 of 8,285 (Hyundai).
  The map colours themselves are in the layouts and stay stock.
- **Redrawn shapes** (`Restyle.java`, before the recolour): a plain surface (map buttons, menu and list panels, list
  rows, keyboard keys: a solid rounded rectangle, the same radius at all four corners, no glyph, picture, hole or
  band inside, dark) is drawn again as a ccNC card: one fill from the ccNC slate tones (a lighter stock grey, such as a
  pressed state, stays lighter), a 1 px light border, corners 1.5x the stock radius (at most 24 px or a pill), no
  bevel and no shadow; a teal outline becomes the 2 px accent border, a teal fill the flat accent. A 9-patch's corners
  stay inside its fixed edges, so the stretch data is unchanged. Square stock surfaces stay square. On the 250807
  packs this redraws about 135 shapes; icons, glyph buttons, toggles and sliders are recoloured only.
- **Safety**: the result is parsed again and compared with the stock pack before it's renamed into place. It is built
  on the unit from the unit's own pack (no map art in this repository), streamed one image at a time (runs in 48 MB).
  The service mounts it only at boot, before the navigation process exists, and only when the stock pack's `ls -l`
  line and the copy's own match what was recorded at build time; never in NEMESIS safe mode; off for good after the
  navigation dies twice within three minutes of a mount (unmounted while it's down); off with
  `/data/ccnc/naviskin/off`. A map update changes the stock pack, and a ccNC update changes `naviskin.jar`: either
  way the old copy is dropped, that start is stock, and a new copy is built for the next restart.

## How

- `src/dev/ccnc/naviskin/Art.java` (build machine, JDK headless AWT) draws every image from the ccNC palette, at the
  stock entry's pixel size. A compiled 9-patch gets the stock stretch divs and padding (written in `Art`) and colour
  hints recomputed from our pixels. Output: `build/art/<popup|navi>/…` and `build/art/<popup|navi>.list`.
- `src/dev/ccnc/naviskin/Skin.java` (unit, `dalvikvm`, `java.util.zip` only), run by
  `livepatch/gen5w/template/bin/lp-naviskin`: a group of images goes in only when every stock entry in it exists
  with the same size and 9-patch layout; otherwise that group stays stock. Everything else is copied byte for
  byte; the result is re-read and checked before exit 0. Exit 10 when nothing fits or the art is already there.
- `src/dev/ccnc/naviskin/Npkg.java` (unit, `dalvikvm`, `java.util.zip` only): `Npkg skin <in> <out>` (exit 0 written
  and checked, 10 not this layout / nothing to recolour, 3 check failed, 2 error) and `Npkg check <pack>`. It is in
  `naviskin.jar` too.
- `livepatch/gen5w/template/bin/navimap.sh` (NEMESIS `[service.0]`, `mode=background`): at boot, mount; otherwise,
  once the navigation has a pack open (`/proc/<pid>/fd`), build ccNC's copy of that pack for the next boot. Record in
  `/data/ccnc/livepatch/navimap` for the developer menu ("Navigation Map Skin"); log via
  `nemesis log service ccnc.gen5w/navimap`.
- KitKat takes a system app's certificates from `AndroidManifest.xml` only, so changed resource entries don't
  disturb the signature check; the same holds for the startup-video step (`lp-welcome`), which works the same way.
  Neither apk is in HMG-API's car map.

## Build and test

```
./build.sh                       # build/art, build/naviskin.jar, then offline-test.sh
CCNC_STOCK=<dir> CCNC_NAVI_BIN=<dir2> ./offline-test.sh
    # <dir>: the stock HKMC_NaviPopupService.apk and HKMC_Navi_ExSL.apk; <dir2>: oem_std5_*.npkg from BIN/G45
```

The offline test checks, on the CEEV.CAN 250818 apks: every image goes in (78 popup, 15 navi), the output is the
same on every run, only listed entries change (names and order identical), a second run exits 10, a wrong apk
exits 10, a group with one changed stock entry is left stock while the rest goes in, and a truncated apk is a tool
error. For the map skin, on synthetic packs (`test/mkpack.py`, no firmware needed): UI chrome is recoloured and a
sign is not, the output is the same on every run, keys, layouts and stretch data are unchanged, and a pack with no UI
art, a bad zlib stream, a truncated pack or a non-pack exit 10 with nothing written; with `CCNC_NAVI_BIN`, both
250807 packs are skinned, checked and deterministic. `test/navimap-test.sh` runs the service on a fake root with
shims: build while the navigation runs, mount before it starts, no double mount, the crash guard, navigation-first,
safe mode, the off switch, a map update, a changed copy, a ccNC update and an unsupported pack. The synthetic pack
also checks that a plain 9-patch button is redrawn (shadow cleared, slate fill, same stretch data) and a button with a
glyph is not.

## On the car (to do before a release)

The loading screen shows the first time the map opens after a restart; a route question (a new destination while
guiding) shows the popup card and buttons. Guidance must run as before, `logcat -s NaviPopupService` must show no
resource errors, and the developer menu must list both steps as Active.

Map skin: after the install, "Navigation Map Skin" goes Preparing, then Ready (a few minutes); after a restart it
must be Active, with the map buttons, menus, search, lists and keyboard in ccNC colours and everything else as before.
Not yet known on the car: the time the build takes, whether the service starts before the navigation on every
boot (if not, the row shows "navigation was first"), and whether a map update through the stock updater runs with
the copy mounted (turn the skin off with `/data/ccnc/naviskin/off` and restart before a map update until that is
checked).
