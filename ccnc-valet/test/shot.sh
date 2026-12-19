#!/bin/bash
# Emulator check of the patched valet screens (needs a running emulator, API 30+, and ./build.sh run first with the
# stock app present): patches the stock app, renders the screens day and night with test/shot, pulls the PNGs into
# build/shot. Installs and then removes the test app dev.ccnc.valetshot; touches nothing else on the emulator.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
ADB="adb ${ANDROID_SERIAL:+-s $ANDROID_SERIAL}"
APK=""
for d in "${CCNC_STOCK:-}" "$HOME/Library/Mobile Documents/com~apple~CloudDocs/Gen5W/offline/unit/system/app/app"; do
    [ -n "$d" ] && [ -f "$d/HKMC_TAppVRM.apk" ] && { APK="$d/HKMC_TAppVRM.apk"; break; }
done
[ -n "$APK" ] || { echo "no stock HKMC_TAppVRM.apk (set CCNC_STOCK)"; exit 1; }
S=build/shot; rm -rf $S && mkdir -p $S/classes $S/out
java -cp build/host dev.ccnc.valet.Patch build/valet/valet.list "$APK" $S/vrm.apk
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$PLATFORM" -d $S/classes test/shot/src/dev/ccnc/valetshot/Shot.java
"$BT/d8" --min-api 30 --release --lib "$PLATFORM" --output $S $(find $S/classes -name '*.class')
"$BT/aapt2" link -o $S/u.apk -I "$PLATFORM" --manifest test/shot/AndroidManifest.xml
(cd $S && zip -q u.apk classes.dex)
"$BT/zipalign" -f 4 $S/u.apk $S/a.apk
"$BT/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android --out $S/shot.apk $S/a.apk
P=dev.ccnc.valetshot
$ADB install -r $S/shot.apk >/dev/null
F=/sdcard/Android/data/$P/files
$ADB shell mkdir -p $F
$ADB push $S/vrm.apk $F/vrm.apk >/dev/null
$ADB shell rm -f $F/result.txt
$ADB shell am start -W -n $P/.Shot >/dev/null
for i in $(seq 30); do $ADB shell test -e $F/result.txt && break; sleep 1; done
$ADB pull $F/. $S/out >/dev/null
$ADB uninstall $P >/dev/null
cat $S/out/result.txt 2>/dev/null || { echo "no result"; exit 1; }
! grep -q FAIL $S/out/result.txt
