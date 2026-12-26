#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
jar=$(ls "$sdk"/platforms/android-*/android.jar | tail -1)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
javac --release 8 -cp "$jar" -d "$tmp" src/main/java/dev/ccnc/ev/EvData.java src/main/java/dev/ccnc/ev/TripEnergy.java test/RegenTest.java
java -ea -cp "$tmp:$jar" dev.ccnc.ev.RegenTest
echo "Regen checks passed"
