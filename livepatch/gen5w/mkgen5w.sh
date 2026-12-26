#!/bin/bash
# Builds the ccNC for Gen5W release package. Always from a clean car build, so a stale or emulator APK can't slip in.
#   V=2.0.3 VV=1.0.0 ./mkgen5w.sh   -> dist/ccnc.gen5w-<V>-nemesis-package.zip (Package Store), -nemesis.zip (USB
#                             stick: ccNC and ccNC Voice <VV>), ccnc.gen5w-<V>.sha256
# ccNC Voice is its own package with its own version (ccnc.voice, mkvoice.sh), which depends on ccNC. VV names the one
# the stick carries: dist/ccnc.voice-<VV>-nemesis-package.zip, built by mkvoice.sh first if it isn't there.
# NO_VOICE=1 instead: a stick with ccNC alone.
# Needs the release key keys/ccnc-apps.keystore (private; the same key every ccNC release since 1.0 is signed with,
# so updates install over the apps already on a car). CCNC_KEYSTORE / _PASS / _ALIAS override it.
# Checks every APK (car build: targetSdk 19, not debuggable, signed with that key), the descriptor and the scripts
# before zipping, and runs the patch tool's offline tests when the stock files are available.
set -euo pipefail
unset CCNC_HMG_BUILD  # standalone builds always use the NEMESIS source sets
V=${V:?set the package version, e.g. V=2.0.3 ./mkgen5w.sh}
case $V in *[!0-9.]*|.*|*.) echo "V must be dotted numbers, got '$V'"; exit 1;; esac
if [ -z "${NO_VOICE:-}" ]; then
    VV=${VV:?set the ccNC Voice version for the stick, e.g. VV=1.0.0 (or NO_VOICE=1)}
    case $VV in *[!0-9.]*|.*|*.) echo "VV must be dotted numbers, got '$VV'"; exit 1;; esac
fi
NEMESIS_MIN=${NEMESIS_MIN:-1.17.1}
H=$(cd "$(dirname "$0")" && pwd); R=$(cd "$H/../.." && pwd)
APPS="settings climate media weather phone radio voicememo profile ev phev navi storage camera automation dog charge home"
KEYSTORE=${CCNC_KEYSTORE:-$R/keys/ccnc-apps.keystore}
KEYSTORE_PASS=${CCNC_KEYSTORE_PASS:-android}
KEYSTORE_ALIAS=${CCNC_KEYSTORE_ALIAS:-androiddebugkey}
CERT_SHA256=${CCNC_CERT_SHA256:-66b4aeed24b4dca6c0e15b87078049be8d206ec6ca507c6f5f1146407c227848}
[ -f "$KEYSTORE" ] || { echo "no release key at $KEYSTORE (see BUILDING.md)"; exit 1; }
[ ! -e "$R/ccnc-common/assets/.ccnc-stub" ] || { echo "ci/stub-assets.sh ran in this tree: blank stand-ins for the artwork, never package it"; exit 1; }
# ci/stub-assets.sh's blank 1x1 images (67 bytes) in place of ccNC Home's OSD images
[ -z "$(find "$R"/ccnc-*/src/main/res/raw -name '*.png' -size -100c 2>/dev/null || true)" ] \
    || { echo "blank stand-in images in res/raw (ci/stub-assets.sh): put the real ones back"; exit 1; }
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
AAPT=$(ls "$SDK"/build-tools/*/aapt 2>/dev/null | sort -V | tail -1)
fail() { echo "mkgen5w: $*"; exit 1; }

# 1. clean car builds of every app and both on-unit tools (no emulator/debug/preview settings from the environment)
#    Fast mode for in-car iteration: FAST="home camera" rebuilds only the apps named (FAST=" " none) and reuses the
#    others' last car builds, which step 2 still checks. The patch tools below are always rebuilt.
for a in $APPS; do
    if [ -n "${FAST+x}" ]; then
        case " $FAST " in *" $a "*) ;; *)
            [ -f "$R/ccnc-$a/build/ccnc-$a.apk" ] || fail "FAST: no earlier build of ccnc-$a (rebuild it: FAST=\"... $a\")"
            echo "reusing ccnc-$a"; continue;;
        esac
    fi
    echo "building ccnc-$a"
    (cd "$R/ccnc-$a" && env -u TARGET_SDK -u DEBUGGABLE -u PREVIEW -u ABI \
        KEYSTORE="$KEYSTORE" KEYSTORE_PASS="$KEYSTORE_PASS" KEYSTORE_ALIAS="$KEYSTORE_ALIAS" ./build.sh >/dev/null)
done
if [ -n "${FAST+x}" ]; then
    # fast mode: rebuild the patch tool without its (slow) offline suite, reuse the other patch builds as they are
    SKIP_TEST=1 "$R/livepatch/tool/build.sh" >/dev/null
    for f in "$R/ccnc-welcome/build/patch.jar" "$R/ccnc-rearcam/build/rearcam.jar" "$R/ccnc-valet/build/valet.jar"; do
        [ -f "$f" ] || fail "FAST: no earlier build of $f"
    done
else
"$R/livepatch/tool/build.sh" >/dev/null          # also runs the offline tests when the stock files are there
"$R/ccnc-welcome/build-patch.sh" >/dev/null
"$R/ccnc-rearcam/build.sh" >/dev/null             # also runs its offline tests when the stock app is there
"$R/ccnc-valet/build.sh" >/dev/null               # also runs its offline tests when the stock app is there
fi

# 2. every APK must be a car build signed with the release key
for a in $APPS; do
    f="$R/ccnc-$a/build/ccnc-$a.apk"
    b=$("$AAPT" dump badging "$f")
    case $b in *"targetSdkVersion:'19'"*) ;; *) fail "$a is not a car build (targetSdk 19)";; esac
    case $b in *application-debuggable*) fail "$a is debuggable";; esac
    c=$("$BT/apksigner" verify --print-certs "$f" | grep -i 'SHA-256 digest' | head -1 | tr -d ' :' | tr 'A-F' 'a-f')
    case $c in *"$CERT_SHA256"*) ;; *) fail "$a isn't signed with the release key ($c)";; esac
done

# the call screen's artwork is git-ignored (ccnc-home/build-callart.sh): without it that screen is bare
unzip -l "$R/ccnc-home/build/ccnc-home.apk" | grep 'assets/call/bt_ic_end_n.png' >/dev/null \
    || fail "ccnc-home has no call artwork (src/main/assets/call: run build-callart.sh or link it, then rebuild home)"

# 3. assemble
W=$(mktemp -d); P=$W/ccnc.gen5w; trap 'rm -rf "$W"' EXIT
mkdir -p "$P/files/apks"
cp -R "$H/template/scripts" "$H/template/bin" "$P/"
cp "$H/template/icon.png" "$P/icon.png"   # favicon: the Store / My Packages icon (ccNC Home's launcher icon, 144 px)
cp "$R/ccnc-common/verify/verify.sh" "$R/ccnc-common/verify/devtools.sh" "$P/scripts/"
sed -e "s/@VERSION@/$V/g" -e "s/@NEMESIS_MIN@/$NEMESIS_MIN/g" "$H/template/NEMESIS.data.in" > "$P/NEMESIS.data"
for f in "$P"/scripts/*.sh; do sed "s/@NEMESIS_MIN@/$NEMESIS_MIN/g" "$f" > "$f.tmp" && mv "$f.tmp" "$f"; done
for a in $APPS; do cp "$R/ccnc-$a/build/ccnc-$a.apk" "$P/files/apks/$a.apk"; done
cp "$R/livepatch/tool/out/ccnc-lp.jar" "$R/ccnc-welcome/build/patch.jar" "$R/ccnc-rearcam/build/rearcam.jar" "$P/files/"
mkdir -p "$P/files/rearcam" && cp -R "$R/ccnc-rearcam/build/art/." "$P/files/rearcam/"
cp "$R/ccnc-valet/build/valet.jar" "$P/files/"
mkdir -p "$P/files/valet" && cp -R "$R/ccnc-valet/build/valet/." "$P/files/valet/"
cp "$R/ccnc-welcome/video/welcome_hyundai_avnt.mp4" "$P/files/welcome_hyundai.mp4"
cp "$R/ccnc-welcome/video/welcome_kia_avnt.mp4" "$P/files/welcome_kia.mp4"
chmod 755 "$P"/bin/* "$P"/scripts/*.sh

# 4. package checks
python3 - "$P/NEMESIS.data" <<'PY'
import re, sys
s = open(sys.argv[1]).read()
d = re.search(r'detailed-desc="(.*?)"', s, re.S).group(1)
assert len(d) <= 256, "detailed-desc is %d chars (max 256)" % len(d)
assert '@' not in re.sub(r'(?m)^;.*$', '', s).replace('usb-handler@', ''), "unreplaced @placeholder@ in NEMESIS.data"
# ccNC Voice depends on ccNC, never the other way round (NEMESIS would then refuse to uninstall either)
assert not re.search(r'(?m)^depends=.*ccnc\.voice', s), "ccnc.gen5w must not depend on ccnc.voice"
PY
grep -rl 'DRAFT\|UNTESTED' "$P/NEMESIS.data" "$P/scripts" "$P/bin" && fail "DRAFT/UNTESTED text in the package"
for f in "$P"/scripts/*.sh "$P"/bin/*; do sh -n "$f" || fail "syntax: $f"; done

# 5. zips + checksums
mkdir -p "$H/dist"
OUT=$H/dist/ccnc.gen5w-$V-nemesis-package.zip; rm -f "$OUT"
(cd "$P" && zip -qrX "$OUT" .)
S=$W/stick; mkdir -p "$S/packages"; cp "$OUT" "$S/packages/ccnc.gen5w.zip"
OUTV=
if [ -z "${NO_VOICE:-}" ]; then
    OUTV=$H/dist/ccnc.voice-$VV-nemesis-package.zip
    [ -f "$OUTV" ] || env -u NEMESIS_MIN -u GEN5W_MIN V=$VV "$H/mkvoice.sh" || fail "mkvoice.sh failed"
    # the Voice on the stick must accept this ccNC (an older zip in dist may ask for a newer one)
    vmin=$(unzip -p "$OUTV" NEMESIS.data | sed -n 's/^depends=.*ccnc\.gen5w@>=\([0-9.]*\).*/\1/p')
    [ -n "$vmin" ] || fail "${OUTV##*/}: no ccnc.gen5w minimum in its NEMESIS.data"
    [ "$(printf '%s\n%s\n' "$vmin" "$V" | sort -V | tail -1)" = "$V" ] \
        || fail "${OUTV##*/} needs ccNC $vmin or later, this is $V"
    cp "$OUTV" "$S/packages/ccnc.voice.zip"
fi
cat > "$S/NEMESIS.data" <<EOS
[nemesis]
version=1.1
type=list

[package.0]
path=packages/ccnc.gen5w.zip
name=ccNC for Gen5W
short-desc=ccNC-style home screen and apps for Gen5W, all in one.
published=$(date -u +%F)
EOS
[ -z "$OUTV" ] || cat >> "$S/NEMESIS.data" <<EOS

[package.1]
path=packages/ccnc.voice.zip
name=ccNC Voice: English
short-desc=Offline voice control: climate, media, windows and more.
published=$(date -u +%F)
EOS
STICK=$H/dist/ccnc.gen5w-$V-nemesis.zip; rm -f "$STICK"
(cd "$S" && zip -qrX "$STICK" .)
(cd "$H/dist" && shasum -a 256 "${OUT##*/}" ${OUTV:+"${OUTV##*/}"} "${STICK##*/}" > "ccnc.gen5w-$V.sha256")
rm -rf "$H/dist/tree"; cp -R "$P" "$H/dist/tree"   # for the NEMESIS checker / inspection
ls -l "$OUT" "$STICK" "$H/dist/ccnc.gen5w-$V.sha256"
