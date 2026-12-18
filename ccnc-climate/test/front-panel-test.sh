#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
jar=$(ls "$sdk"/platforms/android-*/android.jar | tail -1)
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
src=src/main/java/dev/ccnc/climate
common=../ccnc-common/java/dev/ccnc/common
javac --release 8 -Xlint:-options -cp "$jar" -d "$temp" "$common/TempRange.java" "$common/Drive.java" \
    "$src/Climate.java" "$src/FrontPanel.java" test/FrontPanelTest.java
java -ea -cp "$temp:$jar" dev.ccnc.climate.FrontPanelTest
