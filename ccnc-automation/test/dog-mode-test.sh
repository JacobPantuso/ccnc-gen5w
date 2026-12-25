#!/bin/bash
# Off-car test of when routines hold back for Dog Mode (DogMode.state). Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
# Stands in for the one Android call in DogMode; state(status, boot, uptime) doesn't use it.
mkdir -p "$T/src/android/os" "$T/out"
echo 'package android.os; public class SystemClock { public static long elapsedRealtime() { return 0; } }' > "$T/src/android/os/SystemClock.java"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$T/out" "$T/src/android/os/SystemClock.java" \
  src/main/java/dev/ccnc/automation/DogMode.java test/DogModeTest.java
java -cp "$T/out" dev.ccnc.automation.DogModeTest
