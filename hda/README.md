# ccnc.hda: HDA road profile (experimental)

A separate, optional NEMESIS package. It lets Highway Driving Assist (HDA) offer itself on regional roads and in city
traffic by changing the **road class** the stock navigation reports to the car. It installs in **watch-only** mode:
until you turn it on, it only logs what the navigation sends.

> **Read [Safety](#safety) before turning it on.** HDA was designed and validated for controlled-access highways.

## How HDA decides it's on a highway

HDA doesn't look at the road itself to decide whether it may switch on. The navigation (`com.mnsoft.navi`,
`HKMC_Navi_ExSL`) streams ADASIS v2 map data to the car's driver-assistance controller through the cluster service
(`com.hkmc.cluster.NavigationCluster`). Each **segment** message describes the road ahead, including:

| Field | Values (ADASIS v2) |
|---|---|
| functional road class | 0 unknown, 1 most important (motorway) ... 5 least important |
| form of way | 0 unknown, 1 motorway / controlled access, 2 multiple carriageway, 3 single carriageway, 4 roundabout, 6 slip road, ... |

The navigation sends these through one of three paths, depending on the car's variant:

| Path | Where in the navigation | Frames |
|---|---|---|
| standard ADASIS | `message.a.e([BI)V` fnCode `0x6e` (SEG) and `0x7b` (SEG with speed < 5) | 8-byte CAN frames, decoded in `message.a.p/q` |
| ADASIS 2.0 | `message.a.a(I[I[D[String)V` type `0x17d5` (SEG) and `0x17d8` (SEG SUB) | decoded ints |
| ADASIS v2.3 | `message.a.e([BI)V` fnCode `0x32` (SEG) and `0x38` (SEG SUB) | raw bytes, passed through |

NSCC cars also get `SCC_HU_Navi_P` (`NativeCall.updateSCCData`), which has its own `curRoadClass` and `curLinkClass`.

The car also answers the head unit about HDA (`HDA_VCRM_RX`: `VCRM_HDA`, `VCRM_NAVI_STATUS`, ...), which the stock
navigation already logs as `onHandleHDALVCRMResp()` under the `Java_Layer` tag.

## What the patch changes

Three one-line hooks in the stock navigation, each calling `ccnc.hda.Hda` ([src/Hda.java](src/Hda.java)) just before
the data leaves for the cluster service:

| Hook | Changes in mode `on` |
|---|---|
| top of `message.a.e([BI)V` | standard segment frames: road class and form of way bits. v2.3 frames only with `persist.ccnc.hda.v23=1` (their layout is assumed to be the same, so it stays off until the logs confirm it) |
| top of `message.a.a(I[I[D[String)V` | ADAS 2.0 segment ints `[5]` road class and `[7]` form of way |
| `NativeCall.updateSCCData` | `curRoadClass` / `curLinkClass`, only when `scc_road` / `scc_link` are set |

Only segment messages of type 2 are touched, and only those two fields. **Not changed:** speed limits, curvature and
slope profiles, lane counts, tunnels and bridges, stubs (side roads), position, and everything the car decides for
itself: hands-on-wheel detection, driver attention warning, camera and radar checks, and HDA's own on/off rules.

Every hook catches everything it could throw, so a problem in the patch can't take the navigation down.
[test/HdaTest.java](test/HdaTest.java) checks that only those bits change, on 10,000 random frames.

## Settings

System properties, re-read every 2 seconds, so they apply without a restart (`setprop` over adb, or a NEMESIS script):

| Property | Default | Meaning |
|---|---|---|
| `persist.ccnc.hda.mode` | `log` | `log` watch only, `on` rewrite, `off` do nothing (not even log) |
| `persist.ccnc.hda.frc` | `1` | functional road class to send in `on` |
| `persist.ccnc.hda.fow` | `1` | form of way to send in `on` |
| `persist.ccnc.hda.v23` | `0` | `1`: also rewrite v2.3 segment frames |
| `persist.ccnc.hda.scc_road` | `-1` | `SCC_HU_Navi_P` curRoadClass in `on` (`-1` leave as is) |
| `persist.ccnc.hda.scc_link` | `-1` | `SCC_HU_Navi_P` curLinkClass in `on` (`-1` leave as is) |

**Launching the package** in NEMESIS Manager cycles the mode: `log` -> `on` -> `off` -> `log`. Uninstalling it clears
these properties; the stock navigation is back after the restart.

## Install

Extract `ccnc.hda-<V>-nemesis.zip` to the root of a FAT32 USB stick (`NEMESIS.data` at the top, `packages/ccnc.hda.zip`
under it), insert it, and install from NEMESIS Manager's Package Store. NEMESIS restarts the unit once to mount the
patched navigation.

## Testing on the car

1. **Watch first.** Install, restart, leave the mode at `log`. Drive a highway stretch where HDA lights up, then a
   regional road and some city traffic. Capture the log:
   ```sh
   adb logcat -v time -s ccncHDA Java_Layer | grep -E "ccncHDA|HDA"
   ```
   Each line is logged when a channel's values change, for example
   `std seg fn=0x6e type=2 frc=1 fow=1 builtUp=1 divided=2 raw=...`. This shows which path the car uses and the exact
   values it sees on the highway. If the highway values aren't `frc=1 fow=1`, set `persist.ccnc.hda.frc` / `fow` to
   them. If only `v2.3` lines show up, check the raw bytes decode the same way before setting `persist.ccnc.hda.v23=1`.
2. **Then on, parked.** `setprop persist.ccnc.hda.mode on` and check the log now shows `-> frc=1 fow=1`.
3. **Then a short, quiet test** on a regional road you know: does the HDA icon become available, and does it behave?
   Turn it off with `setprop persist.ccnc.hda.mode off` (or launch the package) as soon as anything is off.

If HDA still won't come on with the highway values, the controller is using something else as well (for example the
`SCC_HU_Navi_P` classes, or a check on lanes or divided road). The `log` output from step 1 is what's needed to find
it.

## Safety

- **HDA isn't built for these roads.** It doesn't see or stop for traffic lights, stop signs, crossing or turning
  traffic, pedestrians or cyclists, and it can lose the lane where markings end at intersections. You are steering
  and braking the whole time.
- **What actually changes.** On this car, Lane Following Assist and Smart Cruise Control with stop-and-go already work
  on regional roads and in city traffic. What HDA adds is highway behaviour: set speed following the map's speed
  limit, highway curve and speed-zone slowdowns, and on HDA 2 trims, lane change assist. Those are the parts that
  would now run off the highway. Expect set-speed changes at speed-limit signs.
- **Lane change assist on two-lane roads.** On an undivided road the "next lane" may be oncoming traffic. Don't use
  the turn-signal lane change with this on.
- **The driver checks stay.** Hands-on-wheel detection and driver attention warnings are the car's own and aren't
  touched.
- **Turn it off** with `setprop persist.ccnc.hda.mode off`, by launching the package, or by uninstalling it.
- Local law and your insurer may see a modified driver-assistance setup differently. Use at your own risk.

## Build

```sh
V=0.1.0 STOCK=.../nemesis-dev/cs/stock/HKMC_Navi_ExSL_smali \
  APK=.../offline/unit/system/app/app/HKMC_Navi_ExSL.apk \
  JAVA_LIBS=.../nemesis-dev/lib/javalibs-deb JCOMMANDER=.../nemesis-dev/lib/javalibs/jcommander.jar \
  NEMESIS=".../hmg_nemesis/NEMESIS Source" R8=.../r8-8.5.35.jar \
  UNIT=.../offline/unit/system ./mkhda.sh
```

`UNIT` ports the pack onto that unit's `HKMC_Navi_ExSL.odex` the way LivePatch will, and fails the build on any
conflict. On CEEV CAN 250818: 3 methods merged, 1 class added, 0 conflicts. `enhanced.projection` patches other
navigation methods (`b`, `d`, `f`, `postMessage`, `sendClusterParser`), so the two stack.
