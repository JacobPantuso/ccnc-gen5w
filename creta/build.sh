#!/bin/bash
# Creta fork, HMG-API 2.0: every ccNC app (car build, API 19) signed with our own key, the hooks (creta/mod/src) built
# with our HMG-API 2.0 mod SDK, the mod signed with our author key, then the host tests and the plan tests on the
# Creta Electric's map with the car's real product id (alone, and with the mods on the car).
#   creta/build.sh    ->  dist/ccnc-creta-<V>.zip (+ .sha256, .plan.txt)
#   V=2.1.2-creta.1 by default
#   BASE=2.1.2.1, the upstream release the apps are (for their versionCode)
# PRIVATE package: ccNC's fonts, artwork and start-up video are not MIT (creta/private-assets.sh puts them in
# git-ignored folders). Never publish the zip or the build folders.
# Environment: HMGAPI_SDK (the unpacked mod SDK of the HMG-API the car runs),
# ANDROID_HOME, MOD_KEY (HMG-API author key, <key>.pub beside it), MOD_UUID (that key's id), SIGN_KS (PKCS12),
# SIGN_PASS_FILE, SIGN_ALIAS (the APKs' key), PRODUCT (ro.build.product), CAR_MAP (its map folder), STOCK (the car's
# stock /system, private: read only to prove no file of it is in the package).
# Keys stay where they are: nothing of them is copied into the repo or the package.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
V=${V:-2.1.2-creta.1}
BASE=${BASE:-2.1.2.1}
# The SDK may also be present in standalone developer environments.
export CCNC_HMG_BUILD=1
export HMGAPI_SDK=${HMGAPI_SDK:?Set HMGAPI_SDK as described in creta/README.md}
export ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}
MOD_KEY=${MOD_KEY:?Set MOD_KEY as described in creta/README.md}
MOD_UUID=${MOD_UUID:?Set MOD_UUID as described in creta/README.md}
SIGN_KS=${SIGN_KS:?Set SIGN_KS as described in creta/README.md}
SIGN_PASS_FILE=${SIGN_PASS_FILE:?Set SIGN_PASS_FILE as described in creta/README.md}
SIGN_ALIAS=${SIGN_ALIAS:-hmgapi}
PRODUCT=${PRODUCT:-SU2IEV.IND.0000.V103.001.260902}
CAR_MAP=${CAR_MAP:-hyundai/su2iev/ind/260902}
STOCK=${STOCK:?Set STOCK as described in creta/README.md}
[ -s "$STOCK/framework/framework.odex" ] && [ -f "$STOCK/framework/framework.odex" ] \
    || { echo "STOCK must point to a stock system tree containing framework/framework.odex"; exit 1; }

case $V in [0-9]*.[0-9]*.[0-9]*-creta.[0-9]*) ;; *) echo "V must look like 2.0.8-creta.1, got '$V'"; exit 1;; esac
case $BASE in [0-9]*.[0-9]*.[0-9]*.[0-9]*) ;; *) echo "BASE must look like 2.0.8.2, got '$BASE'"; exit 1;; esac
case $BASE in "${V%-creta.*}".*) ;; *) echo "BASE $BASE isn't a release of $V"; exit 1;; esac
[ -f "$HMGAPI_SDK/bin/mkmodpkg.sh" ] || { echo "no HMG-API mod SDK at $HMGAPI_SDK"; exit 1; }
[ -f "$MOD_KEY" ] && [ -f "$MOD_KEY.pub" ] || { echo "no mod key $MOD_KEY (and .pub)"; exit 1; }
[ -f "$SIGN_KS" ] && [ -f "$SIGN_PASS_FILE" ] || { echo "no APK key $SIGN_KS"; exit 1; }
[ -f "$ROOT/ccnc-common/fonts/hyundai/sans_regular.ttf" ] || { echo "no private assets: run creta/private-assets.sh first"; exit 1; }
VIDEO=$ROOT/ccnc-welcome/video/welcome_hyundai_avnt.mp4
[ -s "$VIDEO" ] || { echo "no $VIDEO: run creta/private-assets.sh first"; exit 1; }
BT="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | sort -V | tail -1)"
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
ID=ccnc-creta
# file:package, Home last
# Use the HMG-API Automation source set. Never package the standalone window actuator.
APPS="settings:dev.ccnc.settings climate:dev.ccnc.climate media:dev.ccnc.media weather:dev.ccnc.weather phone:dev.ccnc.phone radio:dev.ccnc.radio voicememo:dev.ccnc.voicememo profile:dev.ccnc.profile ev:dev.ccnc.ev phev:dev.ccnc.phev navi:dev.ccnc.navi storage:dev.ccnc.storage automation:dev.ccnc.automation home:dev.ccnc.home"

echo "== host tests"
sh "$ROOT/creta/test/hooks-test.sh" > "$W/host.txt" 2>&1 || { cat "$W/host.txt"; exit 1; }
grep -c '^ok' "$W/host.txt" | sed 's/^/  hooks, chooser and root service: /; s/$/ checks ok/'

# versionCode for every app from BASE and V's build number (2.0.8.2, creta.1 -> 200080201): above every earlier Creta
# build (2.0.6.x: 2000601).
# Upstream's build scripts stay as they are: they run against a stand-in SDK folder whose aapt2 adds
# the version code and an HMG build marker beside the generated R classes.
VC=$(echo "$BASE" "${V##*-creta.}" | awk '{split($1, a, "."); printf "%d", (a[1]*1000000 + a[2]*10000 + a[3]*100 + a[4]) * 100 + $2}')
SDKV=$W/sdk
mkdir -p "$SDKV/build-tools/$(basename "$BT")"
ln -s "$ANDROID_HOME/platforms" "$SDKV/platforms"
for t in "$BT"/*; do ln -s "$t" "$SDKV/build-tools/$(basename "$BT")/"; done
rm "$SDKV/build-tools/$(basename "$BT")/aapt2"
cat > "$SDKV/build-tools/$(basename "$BT")/aapt2" <<EOS
#!/bin/sh
if [ "\$1" = link ]; then
    shift
    echo 'package dev.ccnc.common; final class HmgMod {}' > build/gen/HmgMod.java || exit 1
    exec "$BT/aapt2" link --version-code $VC --replace-version "\$@"
fi
exec "$BT/aapt2" "\$@"
EOS
chmod +x "$SDKV/build-tools/$(basename "$BT")/aapt2"

echo "== apps (versionCode $VC)"
B=$W/build
mkdir -p "$B/apps"
list=""
for a in $APPS; do
    f=${a%%:*}; p=${a#*:}
    (cd "$ROOT/ccnc-$f" && env -u TARGET_SDK -u DEBUGGABLE -u PREVIEW ANDROID_HOME="$SDKV" ./build.sh > "$W/build-$f.log" 2>&1) \
        || { echo "ccnc-$f: build failed"; tail -30 "$W/build-$f.log"; exit 1; }
    "$BT/apksigner" sign --ks "$SIGN_KS" --ks-type PKCS12 --ks-pass "file:$SIGN_PASS_FILE" --ks-key-alias "$SIGN_ALIAS" \
        --v1-signing-enabled true --v2-signing-enabled true --out "$B/apps/$f.apk" "$ROOT/ccnc-$f/build/ccnc-$f.apk" 2>/dev/null
    "$BT/apksigner" verify "$B/apps/$f.apk" > /dev/null 2>&1 || { echo "$f.apk: signature doesn't verify"; exit 1; }
    pk=$("$BT/aapt2" dump badging "$B/apps/$f.apk" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
    [ "$pk" = "$p" ] || { echo "$f.apk is $pk, wanted $p"; exit 1; }
    echo "  $f.apk $(md5sum < "$B/apps/$f.apk" | cut -c1-8) $("$BT/aapt2" dump badging "$B/apps/$f.apk" | grep -o "versionCode='[0-9]*'")"
    list="$list${list:+,
}    { \"apk\": \"apps/$f.apk\", \"package\": \"$p\" }"
done
CERT=$("$BT/apksigner" verify --print-certs "$B/apps/home.apk" 2>/dev/null | grep -m1 'SHA-256 digest' | awk '{print $NF}')
for a in $APPS; do
    c=$("$BT/apksigner" verify --print-certs "$B/apps/${a%%:*}.apk" 2>/dev/null | grep -m1 'SHA-256 digest' | awk '{print $NF}')
    [ "$c" = "$CERT" ] || { echo "${a%%:*}.apk has another signer"; exit 1; }
done
echo "  signer $CERT"

echo "== mod ($ID $V)"
M=$W/$ID
mkdir -p "$M"
cp -R "$ROOT/creta/mod/." "$M/"
rm -f "$M/mod.json.in"
# points the hooks read or call by name (Points.get / Points.call), besides the declared ones
PLAN_POINTS="framework.HkmcLoader.classLoader systemui.ConsentScreen systemui.ConsentScreen.container systemui.ConsentScreen.canClose usbmusic.AlertPopupView.type usbmusic.AlertPopupView.dismissListener"
python3 -B - "$ROOT/creta" "$HMGAPI_SDK/maps" "$PLAN_POINTS" "$ROOT/creta/mod/mod.json.in" "$M/mod.json" "$V" "$list" <<'PY'
import json, sys
folder, maps, points, src, out, v, apps = sys.argv[1:]
sys.path.insert(0, folder)
from targets import targets
s = open(src).read().replace("@VERSION@", v).replace("@APPS@", apps)
m = json.loads(s.replace("@SYSTEM@", "[]"))
m["system"] = targets(maps, set(m["hooks"]["points"]).union(points.split()))
s = json.dumps(m, indent=2) + "\n"
assert m["version"] == v and len(m["apps"]) == 14, "mod.json: version or apps"
packages = {app["package"] for app in m["apps"]}
assert len(packages) == 14 and {"dev.ccnc.automation", "dev.ccnc.phev"} <= packages and "dev.ccnc.camera" not in packages, "unexpected Creta apps"
assert m["apps"][-1]["package"] == "dev.ccnc.home", "Home must be the last app"
assert not [k for k in s.split('"') if k.startswith("@") and k.endswith("@")], "unreplaced @placeholder@"
open(out, "w").write(s)
PY
# the hooks load ccNC Home's code into SystemUI only when it carries this signer
cat > "$M/src/dev/ccnc/hmgapi/AppCert.java" <<EOJ
package dev.ccnc.hmgapi;

/** The SHA-256 of the certificate ccNC's apps in this package are signed with (written by creta/build.sh). */
final class AppCert {
    private AppCert() {}
    static final String SHA256 = "$CERT";
}
EOJ
sh "$HMGAPI_SDK/bin/build-mod.sh" "$M" "$B" "$W/work" > "$W/build-mod.log" 2>&1 || { cat "$W/build-mod.log"; exit 1; }
unzip -l "$B/hooks.jar" | grep -q classes.dex || { echo "no hooks.jar"; exit 1; }
mkdir -p "$B/bin" "$B/scripts" "$B/files"
echo "$CERT" > "$B/bin/app-signer"   # the root service serves only apps with this signer (RootServer.signedLikeUs)
echo "$BASE-${V##*-}" > "$B/bin/VERSION"   # shown in the developer menu, e.g. 2.0.8.2-creta.1
cp "$ROOT/ccnc-common/verify/verify.sh" "$ROOT/ccnc-common/verify/devtools.sh" "$B/scripts/"
cp "$VIDEO" "$B/files/welcome_hyundai.mp4"
chmod 755 "$B"/bin/*.sh "$B"/scripts/*.sh 2>/dev/null || true
cp -R "$B/bin/." "$M/bin/"; cp -R "$B/scripts" "$M/"
for f in "$M"/bin/*.sh "$M"/scripts/*.sh; do sh -n "$f" || { echo "syntax: $f"; exit 1; }; done

echo "== checks (SDK)"
# JVM startup notices go to stderr. Check the SDK exit status and its actual results.
sh "$HMGAPI_SDK/bin/check-scripts.sh" "$M" > "$W/scripts.txt" || { cat "$W/scripts.txt"; exit 1; }
if grep -v '^ok' "$W/scripts.txt"; then echo "script check failed"; exit 1; fi
echo "  scripts: $(grep -c '^ok' "$W/scripts.txt") ok"
python3 "$HMGAPI_SDK/bin/check-points.py" "$M" | sed 's/^/  /'

echo "== package"
Z=$(cd "$W" && OUT="$W/out" HMGAPI_MOD_BUILD=$B sh "$HMGAPI_SDK/bin/mkmodpkg.sh" "$ID" "$MOD_KEY" | tail -n 1)
case "$Z" in /*) ;; *) Z=$W/$Z;; esac
[ "$(basename "$Z")" = "$ID-$V.zip" ] || { echo "wanted $ID-$V.zip, got $Z"; exit 1; }
mkdir -p "$W/v"; unzip -q "$Z" -d "$W/v"
java -cp "$HMGAPI_SDK/lib/hmgapi-engine.jar" hmgapi.engine.Signing verify "$W/v" "$MOD_UUID" | sed 's/^/  /'
if unzip -l "$Z" | grep -qiE '\.(key|p12|jks|pem|pfx|keystore|pass|java)$|build\.sh|mod\.json\.in'; then echo "a key, a source or a build file in the package"; exit 1; fi
for a in $APPS; do [ -f "$W/v/apps/${a%%:*}.apk" ] || { echo "no apps/${a%%:*}.apk in the package"; exit 1; }; done
[ -f "$W/v/hooks.jar" ] && [ -s "$W/v/files/welcome_hyundai.mp4" ] && [ -f "$W/v/bin/setup.sh" ] || { echo "package incomplete"; exit 1; }
python3 - "$W/v" "$ROOT/ccnc-automation/build/classes" <<'PY_CHECK'
import json, sys, zipfile
from pathlib import Path
root = Path(sys.argv[1])
for app in (root/"apps").glob("*.apk"):
    with zipfile.ZipFile(app) as apk:
        if b"Ldev/ccnc/common/HmgMod;" not in apk.read("classes.dex"):
            raise SystemExit(f"{app.name} missing HMG build marker")
with zipfile.ZipFile(root/"apps/automation.apk") as apk:
    dex = b"".join(apk.read(n) for n in apk.namelist() if n.endswith(".dex"))
    # Signals reads the ignition state from the same service. Check the compiled
    # users before D8 pools their strings, then verify the stub in the signed APK.
    classes = Path(sys.argv[2])
    users = {p.relative_to(classes).as_posix() for p in classes.rglob("*.class")
             if b"IBCMService" in p.read_bytes()}
    assert users <= {"dev/ccnc/automation/Signals.class"}, f"unexpected BCM users: {users}"
    windows = (classes/"dev/ccnc/automation/Windows.class").read_bytes()
    assert b"Window control unavailable" in windows and b"transact" not in windows
    assert b"requestWindowAndIMSCmd" not in dex and b"T_COMMAND" not in dex
    assert b"Ldev/ccnc/automation/AutomationPolicy;" in dex and b"Window control unavailable" in dex and b"isRearViewOn" in dex
declared = {app['apk'] for app in json.loads((root/'mod.json').read_text())['apps']}
assert {str(p.relative_to(root)) for p in root.rglob('*.apk')} == declared, "unexpected packaged APK"
PY_CHECK
# none of the car's files in the package or inside its APKs and jar (only our own code and ccNC's assets)
{
    find "$STOCK" -type f -size +0 -exec md5sum {} + | cut -c1-32 | sort -u > "$W/stock.md5"
    [ -s "$W/stock.md5" ] || { echo "No stock files found in $STOCK"; exit 1; }
    rm -rf "$W/x"; mkdir -p "$W/x"
    for a in $(cd "$W/v" && find . -type f \( -name '*.apk' -o -name '*.jar' \)); do
        mkdir -p "$W/x/$a.d"; unzip -q "$W/v/$a" -d "$W/x/$a.d"
    done
    n=$(find "$W/x" -type f | wc -l)
    [ "$n" -gt 1000 ] || { echo "only $n files unpacked from the package's archives"; exit 1; }
    (find "$W/v" "$W/x" -type f -size +0 -exec md5sum {} + | cut -c1-32 | sort -u) > "$W/pkg.md5"
    common=$(comm -12 "$W/stock.md5" "$W/pkg.md5")
    [ -z "$common" ] || { echo "the package holds a file the car has: $common"; exit 1; }
    echo "  no file of the car's in the package, its apps or its jar ($n files unpacked)"
}

echo "== plan ($PRODUCT, $(cat "$HMGAPI_SDK/VERSION") $(cut -c1-8 "$HMGAPI_SDK/BUILD"))"
fail=0
set +u   # lib.sh's own variables
. "$HMGAPI_SDK/test/lib.sh"
plan_test "$W/v" > "$W/plan-all.txt"
grep -c '^ok' "$W/plan-all.txt" | sed 's/^/  every map its "system" names: /; s/$/ checks ok/'
grep -E '^(FAIL|skip)' "$W/plan-all.txt" | sed 's/^/  /' || true
grep -q '^FAIL' "$W/plan-all.txt" && fail=1
R=$W/unit
if plan_unit "$CAR_MAP" "$PRODUCT" "$W/v"; then
    check "$PRODUCT: no problems in the plan" "" "$(plan_problems)"
    check "$PRODUCT: $ID's \"system\" takes this unit" "" "$(plan_system "$W/v" || true)"
    check "$PRODUCT: HMG-API uses the car's map" "" "$(printf '%s\n' "$out" | grep '^hooks are off' || true)"
    check "$PRODUCT: every point the hooks use is mapped" "" "$(plan_unmapped "$W/v" $PLAN_POINTS)"
    check "$PRODUCT: $ID's hooks load" "" "$(printf '%s\n' "$out" | grep "^hooks *$ID won't load" || true)"
    check "$PRODUCT: no optional point skipped on this car" "" "$(printf '%s\n' "$out" | grep -i "skipped\|not on this car" | grep "$ID" || true)"
    # The SDK prints command descriptions as "vehicle  may". Their documentation
    # mentions refusal conditions even in a successful plan. Keep real errors visible.
    check "$PRODUCT: no safety refusal" "" "$(printf '%s\n' "$out" | grep -i "protected\|safety point\|refus" | grep -v -E '^(safety |vehicle  may conditioning [(]refused unless READY|vehicle  may conditioning_setting [(](in P on verified builds only[.]|the owner.s Battery Conditioning setting in the EV settings, sent as that screen sends it ))' || true)"
    check "$PRODUCT: the root service runs as root" "1" "$(printf '%s\n' "$out" | grep -c "^service  $ID/root as root," || true)"
    check "$PRODUCT: no change to /system" "" "$(printf '%s\n' "$out" | grep "^change   /system" || true)"
fi
printf '%s\n' "$out" > "$W/plan-creta.txt"
[ "$fail" = 0 ] || { echo "plan test failed"; cat "$W/plan-creta.txt"; exit 1; }

if [ -n "${CAR_MODS:-}" ]; then
echo "== with the mods on the car"
sh "$ROOT/creta/test/coexist.sh" "$W/v" > "$W/coexist.txt" 2>&1 || { cat "$W/coexist.txt"; echo "coexistence plan failed"; exit 1; }
grep -c '^ok' "$W/coexist.txt" | sed 's/^/  /; s/$/ checks ok/'
grep '^info' "$W/coexist.txt" | sed 's/^/  /' || true
else
    echo "No CAR_MODS supplied. Coexistence not tested." > "$W/coexist.txt"
fi
set -u

mkdir -p "$ROOT/dist"
cp "$Z" "$ROOT/dist/"
{ cat "$W/plan-creta.txt"; echo; echo "== with the mods on the car"; cat "$W/coexist.txt"; } > "$ROOT/dist/$ID-$V.plan.txt"
(cd "$ROOT/dist" && sha256sum "$ID-$V.zip" > "$ID-$V.sha256")
echo "== dist/$ID-$V.zip (PRIVATE: carries ccNC's non-MIT fonts, artwork and video)"
echo "  sha256 $(cut -d' ' -f1 "$ROOT/dist/$ID-$V.sha256")"
