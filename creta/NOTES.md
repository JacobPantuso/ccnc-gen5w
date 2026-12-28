# What we found on the Creta (notes behind this fork)

Measured on a Hyundai Creta Electric India (`SU2IEV.IND`, firmware 260430, right-hand drive), November
and December 2026, with [ccNC](https://github.com/JacobPantuso/ccnc-gen5w) 2.0.0 to 2.0.6. The changes
themselves are listed in [README.md](README.md); this page is the evidence, for upstream and for anyone
porting ccNC to another Gen5W car. The wider Creta work (wireless projection, cluster turn-by-turn, EV
routing) is in [sirishant/HMG-API docs/creta](https://github.com/sirishant/HMG-API/tree/creta-su2iev/docs/creta).

**Proven** = seen in the car's logs (each stock service logs its own writes) or in its framework's
interfaces. **Guess** = not proven.

## Binder transaction numbers differ between cars

Calls hard-coded by number for the Ioniq 6 land on other methods on the Creta: 15 of the 17 USM numbers
checked are different methods here. For example `0xd4` ("driver seat" on the Ioniq 6) is
`setSWRC_SteeringwheelWarmerSet` on the Creta, and `0xd3` ("wheel") is
`setAssistance_BlindSpotSafetyWarningSound`. Resolving each call from the car's own
`Stub.TRANSACTION_<name>` with the exact signature (as upstream does from 2.0.5) avoids this; a host
test against stubs generated from the Creta's framework caught the Ioniq 6 numbers as wrong.

## Climate (proven from a parked read test on the stock climate screen)

All through `IDATCService.setFrontClimateControl(flag, value)` (transaction `0x41` on this firmware);
DATCService logs each as `setFrontClimateControl ---> flag: F, set1: V`.

| Control | Flag | Values seen on the Creta |
|---|---|---|
| Sync | 22 (`0x16`) | 2 on, 1 off (upstream before 2.0.6 sent 1 for "on", which turns Sync off here) |
| Driver temperature | 50 (`0x32`) | 1 up, 2 down, one 0.5 °C step per press |
| Passenger temperature | 49 (`0x31`) | 1 up, 2 down; the car drops Sync itself, no Sync press needed |
| Fan | 4 (`BLOWER_UP_DN`) | 1 up, 2 down, one step per press (the stock screen never sends an absolute level) |
| A/C | 9 | 1 on, 0 off |
| Air-flow mode | 6 | 1 and 2 seen (the only modes the stock screen offered) |
| Driver Only | 24 (`0x18`) | 1 |
| Climate screen open/closed | 32 | 1 / 0 (the stock screen's own bookkeeping) |
| Passenger temperature, absolute | 29 | values 6, 25, 14 seen; encoding unknown |

- Not on this car's climate screen, never seen: AUTO (8), defog (10), recirculation (11), OFF (51).
- **Recirculation:** no stock app on this car sends flag 11; the state reads back as
  `DATC_IntakeDisp` (01 = recirculation, from the stock right-screen icon). The fresh-air value is
  unknown, so it is not sent.
- `supportFrontClimateControl()` answers true in every drive log.
- **Right-hand drive:** the DatcStatus parcel's handle-type field stays 0 (left-hand drive) on the
  Creta: it's filled from a status frame this car doesn't send. DATCService sets
  `persist.sys.climate.rhd` (and the stock right-screen climate reads it), so that is the reliable
  source. Reading the parcel swapped the driver and passenger columns in 2.0.0.1.
- **Listener callbacks** (`onTemperatureInformation`, `onDatcStatus`) come on a binder thread; drawing
  from there was refused by the view, so values only caught up on the next main-thread poll. Decode on
  the binder thread, draw on the main thread.

## Seats, wheel, rear

- USM answers −1 for every front-seat value and for the wheel. The body controller reports seat option
  4 on both front seats and states up to 5 (`VENT_HIGH`): **the front seats are ventilated only**
  (guess for "option 4 = 3-step ventilation", consistent with the India spec).
- No head-unit write precedes a seat change: the seats are set with the physical buttons, and this
  car's screen has no seat control. The voice path (`IVRService.set_FLSeatHeatVRcmd_Cmd_AVN`) exists
  but its values are unknown. Nothing is sent.
- Steering-wheel heat and rear seats: not fitted (options 0 / 250).

## Projection tiles

A plain `startActivity` of GPM's or DiPO's activity did nothing. The stock launcher hands an explicit
MAIN/LAUNCHER intent (flags `0x10020000`, extras `widget_update=true`, `activityEntryPoint=0`,
`EXTRA_TAB_VALUE=-1`) to `com.hkmc.mode.ModeManager.launchActivity(Intent)`, which also switches the
unit's mode. Doing the same works (upstream from 2.0.3).

## EV

- **Range:** `HEVManager.getHEVStatus` for `ELECTRIC_DTE` (`0x9`) reads 0 and `TOTAL_DTE` (`0xb`)
  65535 on the Creta, and the car never sets either, so ccNC showed 0 km. The Creta's own EV app reads
  `ADDED_DIST_DATC_OFF` (`0x26`): bits 8-23 = the range in km, bits 0-7 = the extra km with the climate
  off; "---" while `DISPLAY_DTE_OFF` (`0x27`) is 1. Checked against 32 logged EV-app lines and against
  the telematics service's `ableDriveDistance` at the same charge.
- **Electricity Use:** the Creta reports CAN DB generation 0, and the trip-sum flags ccNC read stay 0.
  The stock EV app uses `getDrivingHistory` / `getCO2Rdc` here instead.
- **Instant power:** upstream has none. The Creta sends HEV flags `0x24`, `0x25` and `0x2a` often (the
  ones the stock EV app's power figures use); their units are not checked against the cluster.
- **AC charge limit:** the stock EV app writes it as
  `HEVManager.setTargetSOCext(2 × %, 255, 255, 255)` (255 = unchanged). The EV app's SCONTROL handler
  ignores the limit keys, so a SCONTROL write does nothing here.

## Settings

- Vehicle › Cluster › Welcome sound: `USMManager.setCluster_WelcomeSound` → USM cluster content 6,
  **1 off, 2 on** (MICOM `ff 92 11 01 11 0c 00 03 06 <v> <check>`). The stock screen calls USM
  directly, not SCONTROL. The other cluster display items use the same message (content 2, 3, 4).
- General › 12/24 h and media notifications: GeneralSettings' helpers are obfuscated, and the names
  differ from the Ioniq 6 (`dx.H/dx.j` here, `dv.H/dv.i` there): find them by signature.
- Daylight saving is hidden by the stock check for India.
- Display: with this car's light sensor the stock screen always uses `setUserBrightness` and
  `user_bright`, not `setManualBrightness`.

## Start-up chooser and ACC

In 20 logged opens, the chooser worked 5 times. At a door wake the car is at ACC state 6, and the stock
start-up screen only continues at 0, so the chooser timed out and the stock screen stayed. At switch-off
(7, then 255) it opened again for nothing. Following the ACC state fixes both (fork change 12).

## LivePatch targets on the Creta's files

Checked offline against the car's own files: the volume panel step (`automotive-service.odex`), the
side pop-up step (`RightScreenHome.odex`), the climate-button step (`HKMC_Climate.odex`), the welcome
video (`WelcomeGoodbye.apk`, Hyundai 1280/1920 videos) and the start-up consent step (`SystemUI.odex`)
all fit, re-check as done and pass a second run unchanged. The car opened its climate screen through a
path the climate-button step doesn't patch, so only the climate/seat key paths change (guess: which
physical keys reach them here).

## Living with HMG-API on the same car

- HMG-API checks the framework files in its map by md5 and turns its hooks off on a mismatch. The
  volume step changes `automotive-service.odex`, so HMG-API needs the stock bytes in
  `/data/hmgapi/stock/` (upstream's install places them from 2.0.3).
- HMG-API's `climate-creta` mod reads ccNC Climate's `owner_press` marker, so a Sync press in ccNC
  isn't undone as "the car settling". Its `projection-extras` treats ccNC Home as the home screen when
  bringing Android Auto back at car-on.
- The rear camera's slow return seen with ccNC installed is in the stock camera HAL, not ccNC (see the
  HMG-API fork's known issues).

## Licence

ccNC's code is MIT. Its fonts, artwork, raw resources and start-up videos are not, and are not in this
repository; `creta/private-assets.sh` takes them from your own copy of upstream's release.
