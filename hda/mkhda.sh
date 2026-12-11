#!/bin/bash
# Builds the ccnc.hda NEMESIS package.
#
#   V=0.1.0 ./mkhda.sh  -> dist/ccnc.hda-<V>-nemesis-package.zip
#
# Inputs (environment):
#   STOCK      stock HKMC_Navi_ExSL_smali tree in the car's text (nemesis-dev/cs/stock/HKMC_Navi_ExSL_smali)
#   APK        stock HKMC_Navi_ExSL.apk (offline/unit/system/app/app/HKMC_Navi_ExSL.apk), read for resource ids
#   JAVA_LIBS  the Debian smali/baksmali jars porter is built with (nemesis-dev/lib/javalibs-deb)
#   JCOMMANDER jcommander.jar for the baksmali command line (default $JAVA_LIBS/jcommander.jar;
#              nemesis-dev/lib/javalibs/jcommander.jar on the Mac)
#   NEMESIS    the NEMESIS Source folder (porter source, its guava, make_nemesis_package.py)
#   R8         r8.jar (d8), to turn Hda.java into smali
#   UNIT       optional: an offline unit tree (offline/unit/system). When set, the pack is ported onto its
#              HKMC_Navi_ExSL.odex exactly as LivePatch will on the car, and the build fails on any conflict.
set -euo pipefail
H=$(cd "$(dirname "$0")" && pwd)
V=${V:?set V=<version>}
NEMESIS_MIN=${NEMESIS_MIN:-1.17.2}
: "${STOCK:?}" "${APK:?}" "${JAVA_LIBS:?}" "${NEMESIS:?}" "${R8:?}"
fail() { echo "mkhda: $*" >&2; exit 1; }
J=$JAVA_LIBS; G=$NEMESIS/porter/lib
CP="$J/smali.jar:$J/baksmali.jar:$J/dexlib2.jar:$J/smali-util.jar:$G/guava-27.1-android.jar:$G/failureaccess-1.0.1.jar:$J/antlr3-runtime.jar:$J/stringtemplate.jar"
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT

# 1. Hda.java -> smali (API 17), after its tests pass on the JVM
mkdir -p "$W/stub/android/util" "$W/cls" "$W/tcls" "$W/dex"
echo 'package android.util; public final class Log { public static int i(String t, String m) { return 0; } }' \
    > "$W/stub/android/util/Log.java"
javac -source 8 -target 8 -nowarn -Xlint:-options -d "$W/tcls" "$W/stub/android/util/Log.java" "$H/src/Hda.java" "$H/test/HdaTest.java"
java -cp "$W/tcls" ccnc.hda.HdaTest | grep -qx ok || fail "HdaTest failed"
javac -source 8 -target 8 -nowarn -Xlint:-options -cp "$W/stub" -d "$W/cls" "$H/src/Hda.java"
java -cp "$R8" com.android.tools.r8.D8 --min-api 17 --release --output "$W/dex" "$W/cls/ccnc/hda/Hda.class"
java -cp "$CP:${JCOMMANDER:-$J/jcommander.jar}" org.jf.baksmali.Main d --api 17 -o "$W/hda" "$W/dex/classes.dex"

# 2. porter source tree: stock + the same tree with the hooks and the class
U=$W/src/ref; mkdir -p "$U/stock" "$U/patched"
cp -R "$STOCK" "$U/stock/HKMC_Navi_ExSL_smali"
cp -R "$STOCK" "$U/patched/HKMC_Navi_ExSL_smali"
python3 -I "$H/src/hooks.py" "$U/patched/HKMC_Navi_ExSL_smali"
mkdir -p "$U/patched/HKMC_Navi_ExSL_smali/ccnc/hda"
cp "$W/hda/ccnc/hda/Hda.smali" "$U/patched/HKMC_Navi_ExSL_smali/ccnc/hda/"

# 3. porter (host build) and the fingerprint pack
mkdir -p "$W/pcls" "$W/apk"
javac --release 8 -Xlint:-options -nowarn -d "$W/pcls" -cp "$CP" "$NEMESIS"/porter/src/porter/*.java
cp "$APK" "$W/apk/HKMC_Navi_ExSL.apk"
P=$W/pkg; mkdir -p "$P/files"
java -cp "$W/pcls:$CP" porter.Main pack --fp "$W/src" "$P/files/porter" "$W/apk" HKMC_Navi_ExSL

# 4. optional: port onto a real unit's odex, as LivePatch does
if [ -n "${UNIT:-}" ]; then
    java -Xmx2g -cp "$W/pcls:$CP" porter.Main device "$P/files/porter" HKMC_Navi_ExSL \
        "$UNIT/app/app/HKMC_Navi_ExSL.odex" "$UNIT/app/app/HKMC_Navi_ExSL.apk" "$W/out.dz" "$W/report.json" \
        "$UNIT/framework" || { cat "$W/report.json"; fail "port onto $UNIT failed"; }
    grep -q '"conflicts": \[\]' "$W/report.json" || { cat "$W/report.json"; fail "port conflicts"; }
fi

# 5. package
sed -e "s/@VERSION@/$V/g" -e "s/@NEMESIS_MIN@/$NEMESIS_MIN/g" "$H/NEMESIS.data.in" > "$P/NEMESIS.data"
cp -R "$H/bin" "$H/scripts" "$P/"
mkdir -p "$H/dist"; OUT=$H/dist/ccnc.hda-$V-nemesis-package.zip
python3 -I "$NEMESIS/tools/make_nemesis_package.py" "$P" -o "$OUT"
# USB stick: extract this zip to the root of a FAT32 stick (NEMESIS.data at the top, the package under packages/)
S=$W/stick; mkdir -p "$S/packages"; cp "$OUT" "$S/packages/ccnc.hda.zip"
cat > "$S/NEMESIS.data" <<EOS
[nemesis]
version=1.1
type=list

[package.0]
path=packages/ccnc.hda.zip
name=ccNC HDA road profile (experimental)
short-desc=Experimental: HDA on regional roads and in city traffic.
published=$(date -u +%F)
EOS
STICK=$H/dist/ccnc.hda-$V-nemesis.zip; rm -f "$STICK"
(cd "$S" && zip -qrX "$STICK" .)
echo "Wrote $STICK"
( cd "$H/dist" && shasum -a 256 "$(basename "$OUT")" > "$(basename "$OUT").sha256" 2>/dev/null \
    || sha256sum "$(basename "$OUT")" > "$(basename "$OUT").sha256" )
echo "Wrote $OUT"
