#!/bin/bash
# Off-car test of dev.ccnc.common.Extensions. Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
P="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
mkdir -p "$T/stub/android/util"
# android.jar's Log only throws outside a unit
cat > "$T/stub/android/util/Log.java" <<'J'
package android.util;
public final class Log { public static int w(String t, String m) { return 0; } public static int w(String t, String m, Throwable e) { return 0; } public static int i(String t, String m) { return 0; } }
J
javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8 -classpath "$T/stub:$P" -d "$T" \
  "$T/stub/android/util/Log.java" java/dev/ccnc/common/Extensions.java test/ExtensionsTest.java
java -cp "$T:$P" dev.ccnc.common.ExtensionsTest
