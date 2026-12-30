#!/bin/bash
# Off-car test of how Setup finds the stock clock, language and media checks on different firmware. Temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
P="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
J="javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8"
mkdir "$T/stubs" "$T/c" "$T/log"
$J -bootclasspath "$P" -d "$T/stubs" $(find src/stubs -name '*.java')
$J -bootclasspath "$P" -classpath "$P:$T/stubs" -d "$T/c" $(find src/main/java ../ccnc-common/java build/gen -name '*.java')
$J -classpath "$T/c:$P" -d "$T/c" test/ClockNamesTest.java
# android.jar's Log only throws
mkdir -p "$T/log/src/android/util"
echo 'package android.util; public class Log { public static int w(String t, String m) { return 0; } public static int w(String t, String m, Throwable e) { return 0; } public static int i(String t, String m) { return 0; } }' > "$T/log/src/android/util/Log.java"
$J -d "$T/log" "$T/log/src/android/util/Log.java"

# folder, util.ag's checks, util.Utils' checks, the media class, its setter
stock() {
  local d="$T/$1" p=com/android/generalsettings n
  mkdir -p "$d/src/$p/util"
  { echo "package com.android.generalsettings.util; public class ag { public ag() {} public static int yc() { return 0; } public boolean ya() { return true; } public static boolean yb(int i) { return true; }"
    for n in $2; do echo "public static boolean $n() { return true; }"; done; echo "}"; } > "$d/src/$p/util/ag.java"
  { echo "package com.android.generalsettings.util; public class Utils {"
    for n in $3; do echo "public static boolean $n() { return true; }"; done; echo "}"; } > "$d/src/$p/util/Utils.java"
  echo "package com.android.generalsettings; import android.content.Context; public class $4 { public static int H(Context c) { return 1; } public static int t(int i, Context c) { return 1; } public static void $5(Context c, int v) { } }" > "$d/src/$p/$4.java"
  # what V016 has under the name dv
  [ "$4" = dv ] || echo "package com.android.generalsettings; import android.content.Context; public class dv { public static String m(Context c, int v) { return null; } }" > "$d/src/$p/dv.java"
  $J -bootclasspath "$P" -d "$d" $(find "$d/src" -name '*.java')
}
stock us11 "yd ye yf yg yh yi" "wA wB wC wh" dv i
stock v016 "yf yg yh yi yj yk" "wA wB wC wD wE wj" dx j
stock kor39 "ye yf yg yh yi yj" "wA wB wC wD wi" dx j
stock later "zb zc zd ze zf zg" "wA wC wE" dx j   # dx could be another setting there
stock other "yd yf yg yh yi yj" "wA wC" dz k
java -cp "$T/log:$T/c:$P" dev.ccnc.settings.sections.ClockNamesTest "$T/us11" "$T/v016" "$T/kor39" "$T/later" "$T/other"
