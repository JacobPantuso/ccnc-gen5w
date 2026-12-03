#!/bin/bash
# Builds build/navibridge.jar (classes.dex with dev.ccnc.navibridge.Bridge, run on the unit by bin/navibridge.sh).
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
./test/rows-test.sh
rm -rf build && mkdir -p build/classes
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$PLATFORM" -d build/classes \
    src/dev/ccnc/navibridge/Bridge.java ../ccnc-common/java/dev/ccnc/common/NaviRows.java
"$BT/d8" --min-api 19 --release --lib "$PLATFORM" --output build $(find build/classes -name '*.class')
(cd build && zip -q -X navibridge.jar classes.dex && rm classes.dex)
ls -l build/navibridge.jar
