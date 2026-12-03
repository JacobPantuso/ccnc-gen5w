#!/bin/bash
# Off-car test of the stock navigation's rows as ccNC places. Needs android.jar's org.json at compile time only.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
PLATFORM="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -cp "$PLATFORM" -d "$T" src/main/java/dev/ccnc/navi/Place.java src/main/java/dev/ccnc/navi/EngineRows.java test/EngineRowsTest.java
java -cp "$T:$PLATFORM" dev.ccnc.navi.EngineRowsTest
