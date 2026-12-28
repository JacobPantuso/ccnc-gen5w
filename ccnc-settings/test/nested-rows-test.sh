#!/bin/bash
# Off-car test of the switches under a multiple-choice car setting (VehicleSectionUsm.nested). Temp folder only.
# Optional argument: a car's own settings table, "key<TAB>parent<TAB>name" per line.
set -euo pipefail
F="${1:+$(cd "$(dirname "$1")" && pwd)/$(basename "$1")}"
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
P="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
[ -d src/stubs ] && mkdir "$T/stubs" && javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$P" -d "$T/stubs" $(find src/stubs -name '*.java')
mkdir "$T/c"
javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8 -bootclasspath "$P" -classpath "$P:$T/stubs" -d "$T/c" \
  $(find src/main/java src/standalone ../ccnc-common/java build/gen -name '*.java')
javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8 -classpath "$T/c:$P" -d "$T/c" test/NestedRowsTest.java
# android.jar's own classes only throw: the one the class needs while loading
mkdir -p "$T/uri/android/net" "$T/run"
echo 'package android.net; public class Uri { public static Uri parse(String s) { return null; } }' > "$T/uri/android/net/Uri.java"
javac -nowarn -source 8 -target 8 -Xlint:-options -d "$T/run" "$T/uri/android/net/Uri.java"
java -cp "$T/run:$T/c:$P" dev.ccnc.settings.sections.NestedRowsTest ${F:+"$F"}
