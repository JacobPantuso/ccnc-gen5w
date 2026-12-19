#!/bin/bash
# Stands in for ccNC's private inputs (Hyundai / Kia fonts, artwork and videos, never in this repository) so every app
# compiles on a clean checkout, e.g. in GitHub Actions. Creates only what is missing, never overwrites a real file:
#   - each folder an app's build.sh copies with `cp -R <dir>/.` (fonts and artwork are read at run time, so an empty
#     folder is enough to compile; the app then falls back to the system font and draws no picture)
#   - a blank 1x1 PNG for each R.raw.<name> the code uses whose file isn't there (ccnc-home's OSD images)
# The builds are for checking only: never ship one. It writes ccnc-common/assets/.ccnc-stub, and mkgen5w.sh / mkvoice.sh
# refuse to package while that marker is there. Runs only in CI (CI=true) or with CCNC_STUBS=1.
set -euo pipefail
cd "$(dirname "$0")/.."
[ "${CI:-}" = true ] || [ "${CCNC_STUBS:-}" = 1 ] || {
    echo "stub-assets: for CI only (CI=true or CCNC_STUBS=1). It puts blank stand-ins where artwork is missing."; exit 1; }

n=0
for b in ccnc-*/build.sh; do
    d=${b%/build.sh}
    # cp -R "<dir>/." ...: $COMMON is ../ccnc-common; Vosk's model and the build's own folders aren't private inputs
    { grep -oE 'cp -R "?[^ "]+/\.' "$b" || true; } | sed -E 's/^cp -R "?//; s#/\.$##' | while read -r src; do
        case $src in
            \$COMMON/*) dir=ccnc-common/${src#\$COMMON/} ;;
            \$*|build/*|/*|*..*) continue ;;
            *) dir=$d/$src ;;
        esac
        [ -d "$dir" ] || { mkdir -p "$dir"; echo "stub folder $dir"; }
    done
done

for d in ccnc-*/; do
    d=${d%/}
    [ -d "$d/src/main/res" ] || continue
    for r in $(grep -rhoE '\bR\.raw\.[a-z0-9_]+' "$d/src" 2>/dev/null | sed 's/^R\.raw\.//' | sort -u); do
        ls "$d/src/main/res/raw/$r".* >/dev/null 2>&1 && continue
        mkdir -p "$d/src/main/res/raw"
        # 1x1 transparent PNG
        printf '\x89PNG\r\n\x1a\n\0\0\0\rIHDR\0\0\0\x01\0\0\0\x01\x08\x06\0\0\0\x1f\x15\xc4\x89\0\0\0\x0bIDATx\x9cc`\0\x02\0\0\x05\0\x01z^\xab?\0\0\0\0IEND\xaeB`\x82' \
            > "$d/src/main/res/raw/$r.png"
        n=$((n + 1))
    done
done
mkdir -p ccnc-common/assets && echo "stand-in assets from ci/stub-assets.sh: never package this tree" > ccnc-common/assets/.ccnc-stub
echo "stub-assets: $n placeholder images"
