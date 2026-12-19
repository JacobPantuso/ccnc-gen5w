#!/bin/bash
# Builds ccNC's camera-screen skin: build/art (the control images and rearcam.list, drawn by dev.ccnc.rearcam.Art
# with the JDK) and build/rearcam.jar (classes.dex with dev.ccnc.rearcam.Skin and its codecs, run on the unit by
# livepatch/gen5w/template/bin/lp-rearcam). Runs offline-test.sh afterwards (it skips when the stock app isn't there).
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
rm -rf build && mkdir -p build/host build/classes
# host classes: the art generator (headless AWT) and the tests
javac -source 8 -target 8 -Xlint:-options -d build/host src/dev/ccnc/rearcam/*.java test/*.java
java -Djava.awt.headless=true -cp build/host dev.ccnc.rearcam.Art build/art
# the on-unit patcher: java.util.zip only (Art stays off the unit)
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$PLATFORM" -d build/classes \
    src/dev/ccnc/rearcam/Skin.java src/dev/ccnc/rearcam/Vp8l.java src/dev/ccnc/rearcam/Png.java src/dev/ccnc/rearcam/Paint.java
"$BT/d8" --min-api 19 --release --lib "$PLATFORM" --output build $(find build/classes -name '*.class')
(cd build && zip -q -X rearcam.jar classes.dex && rm classes.dex)
ls -l build/rearcam.jar; echo "art: $(grep -vc '^#' build/art/rearcam.list) control images"
CCNC_REARCAM_CLASSES=build/host ./offline-test.sh
