#!/bin/bash
# Builds ccnc-voice.apk (ccNC Voice) with the plain SDK tools and the NDK (no Gradle). Output: build/ccnc-voice.apk
#   ./build.sh                               car build (Android 4.4 / API 19, 32-bit ARM), signed with the SDK debug key
#   TARGET_SDK=28 DEBUGGABLE=1 ./build.sh    a copy for a modern arm64 emulator (1920 x 720 AVD); never ship it
#   VOICE_FILES=1 ./build.sh                 for the ccNC Voice package (livepatch/gen5w/mkvoice.sh): the speech model
#                                            and the replies go to build/voice-files/ (the package's files/voice/,
#                                            which Voice reads on the unit) instead of the app. Without it they're in
#                                            the app, for testing over adb.
#   KEYSTORE=... KEYSTORE_PASS=... KEYSTORE_ALIAS=... ./build.sh    sign with your own key
set -euo pipefail
cd "$(dirname "$0")"
APP=ccnc-voice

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

# Speech recognition: Vosk's small English model and its Android library, fetched into vosk/ by fetch-vosk.sh (not in
# the repository). Without them the app builds and says speech recognition isn't installed. The car (Android 4.4) is
# 32-bit ARM; ABI=arm64-v8a for the emulator.
ABI="${ABI:-$([ -n "${TARGET_SDK:-}" ] && echo arm64-v8a || echo armeabi-v7a)}"
VOSK_MODEL=vosk/vosk-model-small-en-us-0.15
VOSK_AAR=vosk/vosk-android-0.3.75.aar
if [ -d "$VOSK_MODEL" ] && [ -f "$VOSK_AAR" ]; then
  NDK="$SDK/ndk/$(ls "$SDK/ndk" | sort -V | tail -1)"
  CC="$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)/clang"
  case "$ABI" in
    armeabi-v7a) TRIPLE=armv7a-linux-androideabi21 ;;
    arm64-v8a) TRIPLE=aarch64-linux-android21 ;;
    *) echo "ABI must be armeabi-v7a or arm64-v8a" >&2; exit 1 ;;
  esac
  LIB="build/lib/$ABI"
  mkdir -p "$LIB" build/assets/vosk
  unzip -q -o -j "$VOSK_AAR" "jni/$ABI/libvosk.so" -d "$LIB"
  python3 -I jni/needed.py "$LIB/libvosk.so" liblog.so libvc.so
  # DT_HASH as well as GNU_HASH: Android 4.4's linker only reads DT_HASH
  LDFLAGS="-shared -fPIC -O2 -Wall -Werror -Wl,--hash-style=both -Wl,-z,noexecstack"
  "$CC" --target=$TRIPLE $LDFLAGS -fvisibility=hidden -Wl,-soname,libvc.so -o "$LIB/libvc.so" jni/vc.c -llog
  "$CC" --target=$TRIPLE $LDFLAGS -Wl,-soname,libccncvosk.so -o "$LIB/libccncvosk.so" jni/ccncvosk.c -L"$LIB" -lvosk
  cp -R "$VOSK_MODEL/." build/assets/vosk/
  python3 -I model/grammar.py build/assets/vosk/grammar.json
else
  echo "note: $VOSK_MODEL or $VOSK_AAR missing (run ./fetch-vosk.sh): building without speech recognition"
fi

# Spoken replies: Kokoro ("Heart"), with misaki's dictionaries and CMUdict for how words are said, fetched into tts/dl/
# by tts/fetch-tts.sh (not in the repository). Only what it says ships: the replies known ahead of time, and the pieces
# replies are built from, are made here (tts/prerender.py, kept in tts/dl/bank between builds; needs tts/dl/venv and
# macOS's afconvert) and the unit plays them; the model and the dictionaries stay on this computer. A sentence that
# isn't ready-made is shown but not said. Without tts/dl the replies go to the unit's own text-to-speech engine, if
# it has one (the car hasn't).
TTS_FILES="tts/dl/voice.onnx tts/dl/voice.style tts/dl/vocab.json tts/dl/us_gold.json tts/dl/us_silver.json tts/dl/cmudict.dict
  tts/dl/apache-2.0.txt"
if ls $TTS_FILES >/dev/null 2>&1; then
  mkdir -p build/assets/tts build/ttsbuild build/ttsclasses
  python3 -I tts/earcon.py build/assets/tts   # the listening sounds
  if [ -x tts/dl/venv/bin/python ] && command -v afconvert >/dev/null; then
    # the dictionary, for the build only: the phonemes Kokoro reads to make each sentence
    python3 -I tts/lexicon.py tts/dl/us_gold.json tts/dl/us_silver.json tts/dl/cmudict.dict build/ttsbuild/lexicon.bin
    cat tts/NOTICE tts/dl/apache-2.0.txt > build/assets/tts/NOTICE.txt
    javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -d build/ttsclasses \
      src/main/java/dev/ccnc/voice/Phonemes.java tts/Ipa.java
    tts/dl/venv/bin/python -I tts/prerender.py build/ttsclasses build/ttsbuild/lexicon.bin tts/dl/voice.onnx \
      tts/dl/voice.style tts/dl/vocab.json tts/dl/bank build/assets/tts
  else
    echo "note: no tts/dl/venv or afconvert: building without spoken replies"
  fi
else
  echo "note: tts/dl missing (run ./tts/fetch-tts.sh): building without ccNC Voice's own voice"
fi

# The package's files: NEMESIS holds each file of a package in memory while it installs it, so none may be big.
if [ -n "${VOICE_FILES:-}" ]; then
  mkdir -p build/voice-files/tts
  [ -d build/assets/vosk ] && mv build/assets/vosk build/voice-files/vosk
  for f in build/assets/tts/bank.*; do [ -e "$f" ] && mv "$f" build/voice-files/tts/; done
  big=$(find build/voice-files -type f -size +24M)
  [ -z "$big" ] || { echo "error: package files over 24 MB: $big"; exit 1; }
  du -sk build/voice-files | awk '{printf "voice files for the package: %d MB\n", $1/1024}'
fi

"$BT/aapt2" compile --dir src/main/res -o build/res/
"$BT/aapt2" link -o build/unsigned.apk -I "$PLATFORM" \
  --manifest src/main/AndroidManifest.xml \
  -A build/assets -0 dat \
  --min-sdk-version 19 --target-sdk-version "${TARGET_SDK:-19}" ${DEBUGGABLE:+--debug-mode} \
  --java build/gen build/res/*.flat

javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
  -bootclasspath "$PLATFORM" -classpath "$PLATFORM" \
  -d build/classes $(find src/main/java "$COMMON/java" build/gen -name '*.java')

"$BT/d8" --min-api 19 --release --lib "$PLATFORM" --output build $(find build/classes -name '*.class')

(cd build && zip -q -j unsigned.apk classes.dex)
[ -d build/lib ] && (cd build && zip -q -r unsigned.apk lib)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "build/$APP.apk" build/aligned.apk
"$BT/apksigner" verify "build/$APP.apk"
ls -l "build/$APP.apk"
