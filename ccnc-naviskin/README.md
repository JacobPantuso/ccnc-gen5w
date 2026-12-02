# ccnc-naviskin: ccNC look for the stock navigation

The stock navigation (`com.mnsoft.navi`) draws its map, menus, search screens, result lists and keyboard in the
native ExSL engine (GL, `libExSLNavi.so`, unpacked from the map storage at every map update). That part can't be
restyled with any reasonable risk: a mistake there stops guidance. ccNC Navigation (`ccnc-navi`) already replaces
the way in (search, saved places, home/work, categories, charger) and hands the route to the engine.

What is left on the Android side is themed here, as PNG-only LivePatch steps:

| Step | File | What changes |
|---|---|---|
| `navipopup` (patch.6) | `/system/app/HKMC_NaviPopupService.apk` | The navigation's popups (route questions, alternative route, three-button, loading): ccNC card (24 px radius, `0xFA17212C`, 1 px light border, no title band), ccNC soft-pill buttons with the accent for pressed / jog-selected, line icons, accent arc spinners (generic, Hyundai, Kia; Genesis and eco keep theirs) |
| `naviscreen` (patch.7) | `/system/app/HKMC_Navi_ExSL.apk` | The start-up loading screen (`res/raw/loading_800x480.png`, and the home-widget one) on the ccNC Home background with the ccNC ring and arrow, the searching spinner, and the OSD strip (kept light: its text colour is dark in the binary layout) |

Not changed: `resources.arsc`, layouts, the manifest, META-INF, the odex files, and anything with text in it
(Korean loading screen, border-crossing digits, traffic icons).

## How

- `src/dev/ccnc/naviskin/Art.java` (build machine, JDK headless AWT) draws every image from the ccNC palette, at the
  stock entry's pixel size. A compiled 9-patch gets the stock stretch divs and padding (written in `Art`) and colour
  hints recomputed from our pixels. Output: `build/art/<popup|navi>/…` and `build/art/<popup|navi>.list`.
- `src/dev/ccnc/naviskin/Skin.java` (unit, `dalvikvm`, `java.util.zip` only), run by
  `livepatch/gen5w/template/bin/lp-naviskin`: a group of images goes in only when every stock entry in it exists
  with the same size and 9-patch layout; otherwise that group stays stock. Everything else is copied byte for
  byte; the result is re-read and checked before exit 0. Exit 10 when nothing fits or the art is already there.
- KitKat takes a system app's certificates from `AndroidManifest.xml` only, so changed resource entries don't
  disturb the signature check; the same holds for the startup-video step (`lp-welcome`), which works the same way.
  Neither apk is in HMG-API's car map.

## Build and test

```
./build.sh                       # build/art, build/naviskin.jar, then offline-test.sh
CCNC_STOCK=<dir> ./offline-test.sh   # <dir> holds the stock HKMC_NaviPopupService.apk and HKMC_Navi_ExSL.apk
```

The offline test checks, on the CEEV.CAN 250818 apks: every image goes in (78 popup, 15 navi), the output is the
same on every run, only listed entries change (names and order identical), a second run exits 10, a wrong apk
exits 10, a group with one changed stock entry is left stock while the rest goes in, and a truncated apk is a tool
error.

## On the car (to do before a release)

The loading screen shows the first time the map opens after a restart; a route question (a new destination while
guiding) shows the popup card and buttons. Guidance must run as before, `logcat -s NaviPopupService` must show no
resource errors, and the developer menu must list both steps as Active.
