#!/bin/bash
# Builds ccnc-automation.apk with the plain SDK tools (no Gradle). Output: build/ccnc-automation.apk
#   ./build.sh                               car build (Android 4.4 / API 19), signed with the SDK debug key
#   TARGET_SDK=30 DEBUGGABLE=1 ./build.sh    a copy for a modern emulator (1920 x 720 AVD); never ship it
#   KEYSTORE=... KEYSTORE_PASS=... KEYSTORE_ALIAS=... ./build.sh    sign with your own key
set -euo pipefail
cd "$(dirname "$0")"
APP=ccnc-automation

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

MANIFEST=src/main/AndroidManifest.xml
if [ "${CCNC_HMG_BUILD:-0}" = 1 ]; then
  python3 ../creta/manifest.py "$MANIFEST" build/AndroidManifest.xml
  MANIFEST=build/AndroidManifest.xml
fi
"$BT/aapt2" compile --dir src/main/res -o build/res/
"$BT/aapt2" link -o build/unsigned.apk -I "$PLATFORM" \
  --manifest "$MANIFEST" \
  -A build/assets \
  --min-sdk-version 19 --target-sdk-version "${TARGET_SDK:-19}" ${DEBUGGABLE:+--debug-mode} \
  --java build/gen build/res/*.flat

# Only the standalone backend ships the direct BCM implementation.
backend=src/standalone
windows=src/main/java/dev/ccnc/automation/Windows.java
if [ "${CCNC_HMG_BUILD:-0}" = 1 ]; then
  backend=src/hmgapi
  windows=src/hmgapi/Windows.java
fi
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
  -bootclasspath "$PLATFORM" -classpath "$PLATFORM:build/classes" \
  -d build/classes "$windows" "$backend/AutomationPolicy.java" \
  $(find src/main/java "$COMMON/java" build/gen -name '*.java' ! -path src/main/java/dev/ccnc/automation/Windows.java)

"$BT/d8" --min-api 19 --release --lib "$PLATFORM" --output build $(find build/classes -name '*.class')

(cd build && zip -q -j unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "build/$APP.apk" build/aligned.apk
"$BT/apksigner" verify "build/$APP.apk"
ls -l "build/$APP.apk"
