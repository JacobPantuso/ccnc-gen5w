#!/bin/bash
# Builds ccnc-settings.apk with the plain SDK tools (no Gradle).
# Pulls the shared ccNC widget toolkit from ../ccnc-common/java and the subsetted
# font bundles from ../ccnc-common/fonts into assets. Output: build/ccnc-settings.apk
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
KS="${KEYSTORE:-$HOME/.android/debug.keystore}"
KS_PASS="${KEYSTORE_PASS:-android}"
KS_ALIAS="${KEYSTORE_ALIAS:-androiddebugkey}"
COMMON="$(cd ../ccnc-common && pwd)"

rm -rf build && mkdir -p build/res build/gen build/classes build/stubs build/assets/fonts
cp -R "$COMMON/fonts/." build/assets/fonts/
cp -R "$COMMON/assets/." build/assets/
cp -R "$COMMON/assets-da/." build/assets/
[ -d src/main/assets ] && cp -R src/main/assets/. build/assets/ || true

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

# Compile-only stubs of car framework classes (automotive.jar is on the car's boot class path): never dexed.
[ -d src/stubs ] && javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$PLATFORM" -d build/stubs $(find src/stubs -name '*.java')
# Keep the standalone build independent of the HMG-API SDK.
bridge=src/standalone
exclude=()
if [ "${CCNC_HMG_BUILD:-0}" = 1 ]; then
  bridge=src/hmgapi
  # Do not ship standalone vehicle writers in the HMG build, even for other products.
  for name in VehicleSection VehicleSectionUsm EvSection EvConditioning ConditioningService VoiceReceiver \
              AutoSettings CameraSettings HudPosition SmartControl DemoData CustomAmbient; do
    exclude+=( '!' -path "src/main/java/*/$name.java" )
  done
  client=$(realpath "$HMGAPI_SDK/lib/hmgapi-client.jar")
  (cd build/classes && jar xf "$client" hmgapi/client)
fi
javac --release 8 -Xlint:-options -encoding UTF-8 \
  -classpath "$PLATFORM:build/classes:build/stubs" \
  -d build/classes $(find src/main/java "$bridge" "$COMMON/java" build/gen -name '*.java' "${exclude[@]}")

"$BT/d8" --min-api 19 --release --lib "$PLATFORM" --classpath build/stubs --output build $(find build/classes -name '*.class')

(cd build && zip -q -j unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out build/ccnc-settings.apk build/aligned.apk
"$BT/apksigner" verify build/ccnc-settings.apk
ls -l build/ccnc-settings.apk
