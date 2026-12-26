#!/bin/bash
# Builds ccnc-camera.apk (ccNC Camera; in the ccNC package since 2.1.1, or over adb for testing) with the plain SDK tools (no Gradle). Output: build/ccnc-camera.apk
#   ./build.sh                               car build (Android 4.4 / API 19), signed with the SDK debug key
#   TARGET_SDK=30 DEBUGGABLE=1 ./build.sh    a copy for a modern emulator (1920 x 720 AVD); never ship it
#   KEYSTORE=... KEYSTORE_PASS=... KEYSTORE_ALIAS=... ./build.sh    sign with your own key
# Copy this folder to start a new app: rename the folder, APP below, the package in AndroidManifest.xml and the
# Java package folder.
set -euo pipefail
cd "$(dirname "$0")"
APP=ccnc-camera

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
KS="${KEYSTORE:-$HOME/.android/debug.keystore}"
KS_PASS="${KEYSTORE_PASS:-android}"
KS_ALIAS="${KEYSTORE_ALIAS:-androiddebugkey}"
COMMON="$(cd ../ccnc-common && pwd)"

rm -rf build && mkdir -p build/res build/gen build/classes build/assets/fonts
# ccNC fonts and artwork aren't in the repository (see BUILDING.md). Without them the app still builds and runs:
# text falls back to the system font and missing pictures are simply not drawn.
[ -d "$COMMON/fonts" ] && cp -R "$COMMON/fonts/." build/assets/fonts/
[ -d "$COMMON/assets" ] && cp -R "$COMMON/assets/." build/assets/
[ -d assets ] && cp -R assets/. build/assets/

"$BT/aapt2" compile --dir src/main/res -o build/res/
"$BT/aapt2" link -o build/unsigned.apk -I "$PLATFORM" \
  --manifest src/main/AndroidManifest.xml \
  -A build/assets \
  --min-sdk-version 19 --target-sdk-version "${TARGET_SDK:-19}" ${DEBUGGABLE:+--debug-mode} \
  --java build/gen build/res/*.flat

# stubs/: compile-only stand-ins for the car's com.hkmc.pgs and com.hkmc.micom listener classes (framework automotive.jar, on the car's
# boot class path). Compiled on their own and never put in the APK: the car's classes are used at run time.
mkdir -p build/stubs
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
  -bootclasspath "$PLATFORM" -classpath "$PLATFORM" -d build/stubs $(find stubs -name '*.java')

javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
  -bootclasspath "$PLATFORM" -classpath "$PLATFORM:build/stubs" \
  -d build/classes $(find src/main/java "$COMMON/java" build/gen -name '*.java')

"$BT/d8" --min-api 19 --release --lib "$PLATFORM" --classpath build/stubs --output build $(find build/classes -name '*.class')

(cd build && zip -q -j unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "build/$APP.apk" build/aligned.apk
"$BT/apksigner" verify "build/$APP.apk"
ls -l "build/$APP.apk"
