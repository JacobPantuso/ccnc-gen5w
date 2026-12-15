# ccnc-valet: the Valet Mode lock screen's look

LivePatch step `valet` (`livepatch/gen5w/template/bin/lp-valet`, NEMESIS `patch.9`) rewrites a copy of the stock
Bluelink app, `HKMC_TAppVRM.apk`, whose `ValetModeServiceNew` draws the valet lock over everything (window type 2032).
Only resources change; the odex (all the code) stays stock, so the window, the PIN check, the 5-try lockout and every
way to end valet (PIN, phone app, digital key) are Hyundai's. The owner can turn it off in Setup > ccNC System Changes
> ccNC Valet Screen.

- **Layouts** (`res/layout`): the three lock screens (PIN keypad, started from the phone app, started with the digital
  key). Title, an amber rule, the five figures (value over its stock label), the keypad or message in the middle, the
  guide text beside an amber strip. Compiled by aapt2 against the stock resource ids (`stock-ids.txt`) and written
  over `res/layout`, `res/layout-hdpi` and `res/layout-w1280dp`. They go in only when the stock layouts and
  `resources.arsc` have the CRCs in `stock-crc.txt` (CEEV.CAN 250818); on other firmware they stay stock.
- **Keypad art** (`Art.java`, drawn at build time): keys, PIN boxes, PIN dot and delete icon, day and night, at the stock
  sizes and 9-patch divs. Shared by all the app's keypads (Bluelink PIN, auth number, profile passkey, valet setup).
- **Text** (`strings.txt`): the guide line says "provided to the owner" instead of "the subscriber" (default English
  and en-GB), edited in place in `resources.arsc` (`Strings.java`: same length or shorter, no offsets move).

Known limit: on Genesis builds the stock code sets a keypad backdrop image (`tmu_img_bg_case_01`, sized for the stock
132 dp keys) on `ime_bg`, which would make our smaller grid stretch. Hyundai and Kia builds don't; not handled.

Colours: only stock colour resources that flip between day and night (`stroke`, `black`, `list_normal`, `ime1`...), the
literal amber, and the day/night image folders; a layout is inflated again on a day/night switch with no night copy.

## Build and test

    ./build.sh          # build/valet (list, layouts, art, strings) + build/valet.jar, then ./offline-test.sh
    test/shot.sh        # emulator (API 30+): renders the patched screens day and night into build/shot/out

`offline-test.sh` needs the stock app (`CCNC_STOCK=<dir with HKMC_TAppVRM.apk>`): stock ids and CRCs, the patcher on
the stock app (every group, only listed entries change, alignment), the resource table diff (only the two guide
strings), every stock view id and class the code looks up kept (`LayoutTest`), a second run, another firmware.

When the jar or `build/valet` changes, raise the revision in `bin/lp-valet` (NEMESIS caches by the script's md5).
