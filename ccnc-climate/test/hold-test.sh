#!/bin/bash
# Off-car test of how long a tap waits for the car (Climate.Hold), with a clock of its own. Output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
JAR=$(ls "$SDK"/platforms/android-*/android.jar | sort -V | tail -1)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mkdir -p "$T/s/android/os" "$T/c"
echo 'package android.os; public final class SystemClock { public static long now; public static long uptimeMillis() { return now; } }' > "$T/s/android/os/SystemClock.java"
javac -encoding UTF-8 -source 8 -target 8 -nowarn -Xlint:-options -cp "$JAR" -sourcepath "$T/s:src/main/java:../ccnc-common/java" -d "$T/c" "$T/s/android/os/SystemClock.java" test/HoldTest.java 2>&1 | grep -v '^Note' || true
java -cp "$T/c:$JAR" dev.ccnc.climate.HoldTest
