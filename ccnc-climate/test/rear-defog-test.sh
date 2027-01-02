#!/bin/bash
# Off-car test of what the rear defogger's button shows (RearDefog). Compiled against android.jar (nothing of it runs).
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
JAR=$(ls "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -cp "$JAR" -d "$T" src/main/java/dev/ccnc/climate/RearDefog.java test/RearDefogTest.java
java -cp "$T:$JAR" dev.ccnc.climate.RearDefogTest
