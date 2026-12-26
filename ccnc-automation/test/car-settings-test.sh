#!/bin/bash
# Off-car test of the "time" condition and the kept list of car settings. Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
P="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$P" -d "$T" \
  $(find src/main/java src/standalone ../ccnc-common/java build/gen -name '*.java' 2>/dev/null)
javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8 -classpath "$T:$P" -d "$T" test/CarSettingsTest.java
java -cp "$T:$P" dev.ccnc.automation.CarSettingsTest
