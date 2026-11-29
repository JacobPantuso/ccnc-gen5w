# Stock PHEV app (HKMC_TAppPHEV): research notes

Source: `HKMC_TAppPHEV.apk` + `.odex` (package `com.hkmc.daudio.app.phev2`, label resource `HKMC_TAppEV`,
title "Plug-in Hybrid", targetSdk 17, `android:persistent="true"`). Deodexed with
`baksmali x -a 17 -d offline/unit/system/framework -b $(cat offline/unit/BOOTCLASSPATH.txt)`; the framework side
(`com.hkmc.hev.*`) from `offline/unit/system/framework/automotive.odex`. The code is obfuscated; class names
below are the obfuscated ones (`@` = `com/hkmc/daudio/app/phev2/`).

## What the stock app is

* `MainActivity`: one screen with a 60 px title bar and switchable views (no tab bar, the views are opened from
  the home widgets and the option menu).
* `service/CANInformationAppService`: a persistent service that holds all car state in static fields of
  `@b/a`, listens to `HEVListener` (`@a/d` -> `service/k`), polls the fuel economy graph every second
  (`service/e`) and pushes a summary to the split-screen widget (`SplitPhevManager.updateSplitPhev`,
  `PhevSplitStatus`: range, battery, charging, IGN).
* `receiver/PHEV_Receiver`: boot, `com.hkmc.intent.action.SAVE_ODOMETER` / `ev.action.ADD_HISTORY` (driving
  history), data backup/restore, `SET_DEFAULT_SETTING_VALUES`, valet/emergency, VR shortcuts.
* `ChargingFaultPopupActivity` (charging stopped pop-ups), `IgnCheckActivity` ("Vehicle power must be On to use
  this feature."), `EvWebManualActivity` (QR code to the web manual, zxing), `PhevEngeneeringModeActivity`.
* `db/DrivingHistoryDBProvider` (`content://com.hkmc.daudio.app.phev2.db/history`, `History.db`, table
  `history(_id, driving_date, driving_distance, average_energy_consumption)`, last 30). Not exported
  (targetSdk 17, no `exported`), so other apps can't read it.

## Screens (layouts) and what they show

| Stock view | Layout | Content |
|---|---|---|
| Main | `phev_mainview` | Four widgets: **EV Range** (ELECTRIC_DTE + "Nearby Stations" from SXM/navigation), **Energy Information** (battery %, gauge, bolt while charging), **Charge Management** (Scheduled Charging On/Off, Next Departure, or Expected Charging while charging), **ECO Driving**; and the large **Energy Flow** (engine / motor / battery / wheels animation + mode text) |
| Energy Information | `energy_information_view` | Battery %, Total Range, Electric, Gasoline; not charging: expected charging time for "AC Charger 240V" / "AC Charger 120V" (non-US: "AC (Station)" / "AC (Portable)"); charging: "Charging..." and "Charging will be completed in %s." |
| Energy Flow | `energy_flow_view` | The flow animation full-size |
| Charge Management | `charge_management_view` + `_charging_settings` + `_charging_current(_2)` | Scheduled Charging (Next Departure 1/2 with weekdays, Off-peak Hours, "Prioritize Off-peak Charging" / "Charge ONLY during Off-peak", Expected Charging Time window), Charging Current (Maximum / Reduced / Minimum, or 100 / 90 / 60 %) |
| Next Departure settings | `start_driving_settings_view`, `popup_start_driving_settings` | Departure 1/2: hour, minute (10-min steps), days, on/off |
| Off-peak settings | `popup_off_peak_time_settings` | Start / End time, mode |
| ECO Driving | `layout_main_eco_driving`, `eco_driving_fuel_economy_view`, `eco_driving_history_*` | Fuel Economy: Average, two 26-bar graphs (Hybrid Fuel Economy, Electric Motor Use in kW) over 60 min, Reset; History: date, distance, fuel economy of the last 30 drives, Delete / Mark All |
| Engineering mode | `layout_phev_eng_mode*` | getHEVInfo(2/3/4) dumps, scheduled-charging debug |

## Car interface

Everything goes through `com.hkmc.hev.HEVManager` (framework, `automotive.odex`), wrapped by `@a/f`
(`new HEVManager(ctx)`, `addListener(@a/d)`). HEVManager talks to `IHEVService` (`com.hkmc.hev.IHEVService`) at
ServiceManager name `com.hkmc.Service.HEV_SERVICE` = `MICOM_BASE_NAME + ".hev"` = **`com.hkmc.micom.hev`** (same
base as DATC's `com.hkmc.micom.datc`).

IHEVService transaction codes used by ccNC's raw-binder fallback (`IHEVService$Stub`): getHEVStatus 0x3,
resetFuelEconomyGraph 0x7, getOBCRdyStatus 0x8, getLastOBCCurrentInfo 0xb, getLastEconomicChargeTime 0xf,
getLastDepartTime 0x11, getRealSchedInfo 0x2d. (Writers, not used: setDepartTime 0x1f, setEconomicChargeTime
0x1e, setOBCCurrent 0x21.)

### getHEVStatus(flag) reads (`CANInformationAppService.co()` at start, then `service/k.onHEVStatusChanged`)

Flag ids are `HEVManager$HEVFlag` static fields (note: the enum-ordinal table in its `<clinit>` is off by one; the
field values are the ones passed).

| Flag | Name | Stock use / encoding (evidence) | Sure? |
|---|---|---|---|
| 0x1 | AVG_FCU | fuel economy unit 0..3: 0 km/L, 1 L/100km, 2 US MPG, 3 UK MPG (`ui/ecodrving/fueleconomy/j.a(FI)` packed-switch); graph scale 30 (km/L, L/100km) or 75 (MPG); a change resets the graph (`CANInformationAppService.ad` -> `cn`) | high |
| 0x2 | AVG_FCI | average fuel economy 0..999, x0.1 unless AVG_FCL_DIGIT == 1; 0x3ff = none (`CANInformationAppService.ac`) | high |
| 0x3 | TERM_AVG_SYNC | 0..3, a change = one graph step (`service/e.handleMessage`) | high |
| 0x4 | TERM_AVG_FCI | graph bar value 0..999, x0.1 unless DRIVE_INFO_DIGIT == 1; 0x3ff = none (`service/k` sswitch 0x4) | high |
| 0x5 | ELECTRIC_MOTOR_USAGE | 0..35 ("motGenPwr"), averaged per term into the Electric Motor Use bar (scale 15, "kW") | medium (unit) |
| 0x6 | HEV_SYSTEM_MODE | energy-flow mode 0..11 (`ae()`), see table below | high |
| 0x7 | CHARGE_STATE | 0..8 = battery segments of the flow art `hev_flow_battery_{default,activation}_00..08` (`af()`, `ui/d/a.k`) | high |
| 0x9 / 0xa / 0xb | ELECTRIC_DTE / GAS_DTE / TOTAL_DTE | ranges; valid electric 1..510 (0x1fe), total 1..2046 (0x7fe, 1022 on some variants) (`ui/c/b` ctor + `b(II)`); **Gasoline shown = Total - Electric** (`ui/c/c.bh`), GAS_DTE only logged | high |
| 0xc | TRIP_UNIT | 1 km, 2 mi, 0 unknown (`ui/c/b.g/h`) | high |
| 0x10 / 0x11 / 0x12 | NOT_CHAR_ICCB_REM_TIME_US / DOM / EURO | expected time on the portable (ICCB, 120 V) charger, minutes, by region (`ui/c/c.ad`, region from `Build.PRODUCT` suffix in `utils/i`) | high |
| 0x14 | NOT_CHAR_EVSE_REM_TIME_PHEV | expected time on the station (EVSE, 240 V) charger, minutes | high |
| 0x15 | CHARGING_INTEGRATED_REM_TIME | remaining time while charging, minutes; all times capped at 5999 (`ui/c/d.b`) | high |
| 0x16 | AVG_FCL_DRIVE_INFO | drive average for the history, 0..998 (>= 999 -> 999, else 1023 = none) (`ab()`, `utils/g.bO`); saved x0.1, x10 first when AVG_FCI_DIGIT (0x2f) is 1 (`PHEV_Receiver`) | medium (scale) |
| 0x17 | AVG_FCL_DRIVE_INFO_RESET | 1 -> broadcast `ev.action.ADD_HISTORY` (add a history row) (`@a/a.run`) | medium |
| 0x19 | DISPLAY_SOC | battery %, value / 2 (0.5 % steps); 255 = invalid (`co()`) | high |
| 0x1a | HEV_RDY | "EV_RDY", car ready; the graph only advances while 1 | high |
| 0x1b | STD_CHA_120V | 1 = charging on 120 V | high |
| 0x1c / 0x1d | STD_CHA / CHG_STS | charging = CHG_STS 1 and STD_CHA 1 (and IGN, `@a/g.cI`) (`ui/c/c.bx`) | high |
| 0x1e | OBC_CHG_FINISHED | logged | low |
| 0x2e / 0x30 | AVG_FCL_DIGIT / DRIVE_INFO_DIGIT | 1 = value already in units (no x0.1) | high |
| 0x37 | CF_HCU_RDY | "VCU_RDY" | medium |
| 0x3b | CF_LDC_12VCHARGE | 1 -> ISystemService.setLdcBatteryDischargingState(true) | medium |
| 0x52 | UNIFICATION_CHARGING_CURRENT | 1 = one charging current for both chargers (`@b/b/g.A` sets both) | medium |

### Energy flow table (`@ui/define/b.iY`, used by `@ui/d/a.j/k`)

Columns: [0] engine<->wheels (2 engine->wheels, 3 wheels->engine), [1] wheels<->motor (2 wheels->motor,
3 motor->wheels), [2] engine->motor (2), [3] motor<->battery (2 motor->battery, 3 battery->motor),
[4] engine art (2 orange, 1 white), [5] motor art (2 orange, 1 "activation"), [6] battery art (1 activation).
Value 1 in [0..3] = "ready" line art (mode 0).

| Mode | Row | Label (`array_energy_flow_mode`) |
|---|---|---|
| 0 | 1 1 1 1 0 0 0 | Idle Mode (ready) |
| 1 | 0 0 0 0 0 0 0 | Idle Mode |
| 2 | 0 3 0 3 0 2 0 | Electric Mode |
| 3 | 2 3 0 3 2 2 0 | Hybrid Mode |
| 4 | 2 0 0 0 2 0 0 | Engine Mode |
| 5 | 0 0 2 2 2 1 1 | Charging |
| 6 | 0 2 0 2 0 1 1 | Charging (regeneration) |
| 7 | 3 0 0 0 1 0 0 | Engine Braking |
| 8 | 2 0 2 2 2 1 1 | Charging |
| 9 | 0 3 2 2 2 2 1 | Charging |
| 10 | 0 2 2 2 2 1 1 | Charging |
| 11 | 3 2 0 2 1 1 1 | Charging |

### Array getters

* `getLastDepartTime()` (20 ints; parse `@b/b.bA`, build `@b/f.h`): departure i at i*10: [0] hour, [1] minute/10
  (displays multiply by 10, e.g. `@ui/a/a`), [2..8] Sun..Sat flags, [9] set. Same layout as EV3's first 20 ints,
  without climate.
* `getLastEconomicChargeTime()` (12 ints, `@b/e.dk`, `@b/c`): [0] start hour, [1] start min/10, [2] end hour,
  [3] end min/10, [8] mode; start 31:7 = not set (`@b/c.de`). Mode **2 = Prioritize Off-peak Charging,
  3 = Charge ONLY during Off-peak** (`@ui/a/a.J`; engineering mode names 0/1 "Disable", 2 "OFF Peak First",
  3 "OFF Peak Only"). Differs from the EV (1/2).
* `getLastOBCCurrentInfo()` (2 ints, read only when `getOBCRdyStatus()`; `ck()`): [0] AC 120 V / portable,
  [1] AC 240 V / station; 0 Maximum, 1 Reduced, 2 Minimum (`@ui/a/g.z`); valid 0..2 (`aa()`).
* `getRealSchedInfo()` (9 ints, `co()`): scheduled charging window shown as Expected Charging Time:
  [0] start day, [1] start hour, **[5] start minute**, [3] end day, [4] end hour, **[2] end minute** (index order
  as in the code; minutes printed `%02d` raw), day index into `expected_charging_time_day` (Sun..Sat, 7 = blank).
  The engineering screen names days MON..SUN instead: the day base is uncertain.
* `getLastDriveModeInfo()[13]`, `getMyDrivingMode()[5]` (drive mode, synced to the user profile `d(1, v)`),
  `getCanDBGenerationInfo()`, `getIGN3Status()`: stored or logged, no screen in ccNC.

### Writes in the stock app (evidence; ccNC implements only the first)

* `HEVManager.resetFuelEconomyGraph()`: Reset button after "Reset the Fuel Economy Graph?"
  (`ui/ecodrving/fueleconomy/j.aK`), also on a fuel unit change (`CANInformationAppService.cn`). **ccNC: on the
  ECO Driving Reset button, after a Yes/No pop-up.**
* `setDepartTime(int[20])`: departure settings save (`CANInformationAppService.a(ArrayList,ZZ)`), and at start when
  the car's departures are invalid it re-sends the app's saved ones (`cl()`). Not in ccNC.
* `setEconomicChargeTime(int[])`: off-peak save, also re-sent at start (`cm()`). Not in ccNC.
* `setOBCCurrent(a, b)`: charging current (`@b/b/g.A`: 1 -> (0,0), 2 -> (1,1), 3 -> (2,2) with the unified flag). Not in ccNC.
* `setTmuRdy(0/1)`, `setEVReset()`: telematics handshake on IGN changes / resets. Not in ccNC.
* `ISystemService.setLdcBatteryDischargingState` / `setBmsBatteryDischargingState`. Not in ccNC.

ccNC's Charge Management only shows these settings; "Change in Stock App" opens
`com.hkmc.daudio.app.phev2/.MainActivity`.

### Other services / broadcasts

`VehicleInfoManager.getService(DATC_SERVICE)` (climate-on-while-charging notice), `BCMManager` seat-heater and
secure listeners, `MicomPowerManager` (power / AV state), `ModeManager` (foreground, rear camera),
`RegulationActivityManager` (driving regulation), `UserProfileManager` (profile sync of settings),
`UsageLoggingManager` (big data), `TM_HSCANAdapter.getReserveChargeFlag`, `SplitScreenManager` /
`SplitPhevManager`. Broadcasts in: see `PHEV_Receiver` filter list in the manifest.

## What ccNC PHEV does (dev.ccnc.phev)

* Reads by `HEVManager` reflection (falls back to raw binder on `com.hkmc.micom.hev`), on a worker thread, every
  1 s while visible, 5 s in the background. No listener registration.
* Fuel economy graph: same rule as stock `service/e` but only while ccNC PHEV runs; kept in preferences.
* History: ccNC's own (stock History.db isn't readable): a drive is recorded when HEV_RDY goes 1 -> 0 while ccNC
  PHEV runs, distance = ODOMETER (0x1f) difference, fuel = AVG_FCL_DRIVE_INFO (as stock). Last 30.
  (Stock takes the distance from `SAVE_ODOMETER` broadcasts instead; their extras are not decoded here.)
* Not replicated: nearby stations (SXM/navigation), split-screen widget, charging-fault and low-battery pop-ups
  (the stock app keeps showing those: it's persistent), web manual QR, engineering mode, profile sync.

## Unknown: needs a log from a PHEV car

Run `adb logcat -s ccncPhev` with ccNC PHEV open (it logs every raw value every 5 s, plus graph steps, saved
trips and the reset). Compare with the stock app's own log (`adb logcat | grep -E "PHEV_client|EV_Client|CANInformationAppService|============>"`).

1. Is `getHEVStatus` answered at all on this firmware for a PHEV (non-PHEV cars: expect -1 / 0)?
2. DISPLAY_SOC /2 vs the cluster; CHARGE_STATE 0..8 vs the cluster gauge.
3. HEV_SYSTEM_MODE values while driving (EV, hybrid, regen, engine braking) against the stock Energy Flow.
4. TRIP_UNIT on a Canadian car (1 = km expected); the 510 / 2046 range limits.
5. getRealSchedInfo: day base (Sun or Mon = 0) and the [5]/[2] minute positions, against the stock Expected
   Charging Time.
6. Off-peak mode values 2/3 against the stock radio buttons.
7. getLastOBCCurrentInfo order ([0] portable, [1] station) against the stock Charging Current screen.
8. ELECTRIC_MOTOR_USAGE scale/unit; how often TERM_AVG_SYNC changes (stock x axis is 60 min for 26 bars).
9. ODOMETER (0x1f) on a PHEV (unit, 0.1 steps?) for the history distance.
10. That resetFuelEconomyGraph works with AUTOMOTIVE_CONTROL permission held (it's declared).
