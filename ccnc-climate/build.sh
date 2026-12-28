#!/bin/bash
# Builds ccnc-climate.apk with the plain SDK tools. Output: build/ccnc-climate.apk
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
KS="${KEYSTORE:-$HOME/.android/debug.keystore}"
KS_PASS="${KEYSTORE_PASS:-android}"
KS_ALIAS="${KEYSTORE_ALIAS:-androiddebugkey}"
COMMON="$(cd ../ccnc-common && pwd)"

rm -rf build && mkdir -p build/res build/gen build/classes build/assets/fonts
cp -R "$COMMON/fonts/." build/assets/fonts/
cp -R "$COMMON/assets/." build/assets/
[ -d assets ] && cp -R assets/. build/assets/

"$BT/aapt2" compile --dir src/main/res -o build/res/
"$BT/aapt2" link -o build/unsigned.apk -I "$PLATFORM" \
  --manifest src/main/AndroidManifest.xml \
  -A build/assets \
  --min-sdk-version 19 --target-sdk-version "${TARGET_SDK:-19}" ${DEBUGGABLE:+--debug-mode} \
  --java build/gen build/res/*.flat

voice="$COMMON/voice/standalone"
if [ "${CCNC_HMG_BUILD:-0}" = 1 ]; then
  voice="$COMMON/voice/hmgapi"
  client=$(realpath "$HMGAPI_SDK/lib/hmgapi-client.jar")
  (cd build/classes && jar xf "$client" hmgapi/client)
fi
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
  -bootclasspath "$PLATFORM" -classpath "$PLATFORM:build/classes" \
  -d build/classes $(find src/main/java "$COMMON/java" "$voice" build/gen -name '*.java')

"$BT/d8" --min-api 19 --release --lib "$PLATFORM" --output build $(find build/classes -name '*.class')

(cd build && zip -q -j unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out build/ccnc-climate.apk build/aligned.apk
"$BT/apksigner" verify build/ccnc-climate.apk
ls -l build/ccnc-climate.apk
