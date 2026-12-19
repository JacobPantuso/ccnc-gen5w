#!/bin/bash
# Builds everything that builds without private inputs, as car builds, and checks the APKs. For CI (after
# ci/stub-assets.sh) or locally. Signs with KEYSTORE (default: a throwaway key made here), never the release key:
# these builds are checks, not releases (the release package is built locally with livepatch/gen5w/mkgen5w.sh).
#   - every app (each ccnc-*/build.sh with src/main/AndroidManifest.xml): targetSdk 19, not debuggable, signature verifies
#   - the patchers: ccnc-welcome/build-patch.sh, ccnc-rearcam/build.sh, ccnc-valet/build.sh, livepatch/tool/build.sh,
#     with the offline tests that don't need firmware (the firmware tests print SKIP)
#   - every app mkgen5w.sh packages has a build here
set -euo pipefail
cd "$(dirname "$0")/.."
R=$PWD
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
AAPT="$BT/aapt"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
bad() { echo "::error::$*"; fail=1; }

if [ -z "${KEYSTORE:-}" ]; then
    KEYSTORE=$T/ci.keystore KEYSTORE_PASS=ci-only KEYSTORE_ALIAS=ci
    keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KEYSTORE_PASS" -keypass "$KEYSTORE_PASS" -alias "$KEYSTORE_ALIAS" \
        -keyalg RSA -keysize 2048 -validity 1 -dname "CN=ccNC CI build (not for release)" >/dev/null
fi
export KEYSTORE KEYSTORE_PASS KEYSTORE_ALIAS

apps=()
for b in ccnc-*/build.sh; do
    d=${b%/build.sh}
    [ -f "$d/src/main/AndroidManifest.xml" ] && apps+=("$d")
done
for d in "${apps[@]}"; do
    echo "::group::$d"
    if (cd "$d" && env -u TARGET_SDK -u DEBUGGABLE -u PREVIEW -u ABI -u VOICE_FILES ./build.sh); then
        f=$d/build/$d.apk
        b=$("$AAPT" dump badging "$f" 2>&1) || bad "$d: aapt can't read $f"
        case $b in *"targetSdkVersion:'19'"*) ;; *) bad "$d: not a car build (targetSdk 19)";; esac
        case $b in *"sdkVersion:'19'"*) ;; *) bad "$d: minSdk isn't 19";; esac
        case $b in *application-debuggable*) bad "$d: debuggable";; esac
        "$BT/apksigner" verify "$f" || bad "$d: signature doesn't verify"
    else
        bad "$d: build failed"
    fi
    echo "::endgroup::"
done

for s in ccnc-welcome/build-patch.sh ccnc-rearcam/build.sh ccnc-valet/build.sh livepatch/tool/build.sh; do
    echo "::group::$s"
    "$R/$s" || bad "$s failed"
    echo "::endgroup::"
done

# mkgen5w.sh's app list must all be built above
for a in $(sed -n 's/^APPS="\(.*\)"$/\1/p' livepatch/gen5w/mkgen5w.sh); do
    [ -f "ccnc-$a/build/ccnc-$a.apk" ] || bad "mkgen5w.sh packages ccnc-$a, which wasn't built"
done
[ -f ccnc-voice/build/ccnc-voice.apk ] || bad "mkvoice.sh packages ccnc-voice, which wasn't built"
[ $fail = 0 ] && echo "build-all: ${#apps[@]} apps and 4 patchers built and checked" || echo "build-all: FAILED"
exit $fail
