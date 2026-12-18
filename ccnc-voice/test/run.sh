#!/bin/bash
# Runs ccNC Voice's understanding (Brain.java, FollowUp.java and the trained brain.bin) on this computer, over the
# example conversations in test/<lang>.txt, and prints what each sentence would do. Exits 1 if any expectation fails.
#   test/run.sh            English (assets/brain.bin)
#   test/run.sh fr|es      a language pack (lang/<lang>/brain.bin)
# Needs the Android SDK's android.jar to compile against (nothing of Android runs: the car's side is read as left-hand
# drive). Train first (model/train.py) after changing phrases.
set -euo pipefail
cd "$(dirname "$0")/.."
L=${1:-en}
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
B=assets/brain.bin; [ "$L" = en ] || B=lang/$L/brain.bin
O=build/test-classes
rm -rf "$O" && mkdir -p "$O"
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -nowarn -cp "$PLATFORM" -d "$O" test/Run.java \
  $(ls src/main/java/dev/ccnc/voice/*.java | grep -v -e VoiceView -e VoiceOverlay -e VoiceActivity -e KeepWarm -e Hearing \
    -e Speaker -e Kokoro -e Earcon -e Vosk) $(find ../ccnc-common/java -name '*.java') 2>&1 | grep -v '^Note:' || true
java -cp "$O:$PLATFORM" dev.ccnc.voice.Run "$B" "$L" "test/$L.txt"
