#!/bin/bash
# Off-car test of the wheel heater following the car (WheelFollow). Compiled against android.jar (nothing of it runs).
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
JAR=$(ls "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -cp "$JAR" -d "$T" src/main/java/dev/ccnc/climate/WheelFollow.java src/main/java/dev/ccnc/climate/RearDefog.java test/WheelFollowTest.java
java -cp "$T:$JAR" dev.ccnc.climate.WheelFollowTest
