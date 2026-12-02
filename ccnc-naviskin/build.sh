#!/bin/bash
# Builds ccNC's navigation skin: build/art (the PNGs and the per-target lists, drawn by dev.ccnc.naviskin.Art with
# the JDK) and build/naviskin.jar (classes.dex with dev.ccnc.naviskin.Skin, run on the unit by bin/lp-naviskin, and
# dev.ccnc.naviskin.Npkg, the map skin, run on the unit by bin/navimap.sh).
# Runs offline-test.sh afterwards when the stock apks are available (CCNC_STOCK).
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
rm -rf build && mkdir -p build/host build/classes
# the art: host JVM, headless AWT
javac -source 8 -target 8 -Xlint:-options -d build/host src/dev/ccnc/naviskin/*.java
java -Djava.awt.headless=true -cp build/host dev.ccnc.naviskin.Art build/art
# the on-unit patcher: java.util.zip only
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$PLATFORM" -d build/classes src/dev/ccnc/naviskin/Skin.java src/dev/ccnc/naviskin/Npkg.java src/dev/ccnc/naviskin/Restyle.java
"$BT/d8" --min-api 19 --release --lib "$PLATFORM" --output build $(find build/classes -name '*.class')
(cd build && zip -q -X naviskin.jar classes.dex && rm classes.dex)
ls -l build/naviskin.jar; echo "art: $(grep -vc '^#' build/art/popup.list) popup + $(grep -vc '^#' build/art/navi.list) navi images"
CCNC_NAVISKIN_CLASSES=build/host ./offline-test.sh
