#!/bin/bash
# Creta fork, private builds only. ccNC's fonts, artwork and startup videos are not in this repository and are not
# MIT: they come from a ccNC firmware dump (BUILDING.md). For a build that stays on our own car we take the copies
# inside upstream's own release package instead (unzip only: nothing from it is run), into the git-ignored asset
# folders each app's build.sh reads. Never commit or publish what this writes.
#   creta/private-assets.sh <unzipped upstream package folder, e.g. ext/ccnc-gen5w-release-2.0.8.2/extracted>
set -euo pipefail
REL=${1:?usage: private-assets.sh <unzipped upstream release package folder>}
R=$(cd "$(dirname "$0")/.." && pwd)
A=$REL/files/apks
[ -f "$A/navi.apk" ] || { echo "no $A/navi.apk"; exit 1; }
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
ex() { rm -rf "$W/$1"; mkdir -p "$W/$1"; unzip -q -o "$A/$1.apk" 'assets/*' -d "$W/$1"; }
# Navigation bundles only the shared set (ccnc-common fonts + assets): that is the common part of every app.
ex navi
rm -rf "$R/ccnc-common/fonts" "$R/ccnc-common/assets" "$R/ccnc-common/assets-da"
mkdir -p "$R/ccnc-common/fonts" "$R/ccnc-common/assets" "$R/ccnc-common/assets-da"
cp -R "$W/navi/assets/fonts/." "$R/ccnc-common/fonts/"
(cd "$W/navi/assets" && find . -type f ! -path './fonts/*' | while read -r f; do mkdir -p "$R/ccnc-common/assets/$(dirname "$f")"; cp "$f" "$R/ccnc-common/assets/$f"; done)
# Each app: what its APK has beyond the shared set goes to the folder its build.sh copies from.
dest() { case $1 in
    storage) echo ccnc-storage/assets ;;
    radio) echo ccnc-radio/src/assets ;; profile) echo ccnc-profile/assets-local ;;
    ev|phev|home|settings) echo "ccnc-$1/src/main/assets" ;; *) echo "ccnc-$1/assets" ;; esac; }
for a in settings climate media weather phone radio voicememo profile ev phev storage home; do
    [ -f "$A/$a.apk" ] || { echo "  $a: not in this release (skipped)"; continue; }
    ex "$a"; d=$R/$(dest "$a"); n=0
    mkdir -p "$d"
    while read -r f; do
        [ -f "$W/navi/assets/$f" ] && continue
        to=$d/$f
        case "$a:$f" in settings:./ccnc/da/*) to=$R/ccnc-common/assets-da/$f ;; esac
        git -C "$R" ls-files --error-unmatch "${to#$R/}" >/dev/null 2>&1 && continue   # tracked (e.g. store-roots.pem)
        mkdir -p "$(dirname "$to")"; cp "$W/$a/assets/$f" "$to"; n=$((n + 1))
    done < <(cd "$W/$a/assets" && find . -type f)
    echo "  $a: $n app-specific asset files -> ${d#$R/}"
done
# Home's volume pop-up artwork is a raw resource (res/raw/osd_*.png, stored as is in the APK).
rm -rf "$R/ccnc-home/src/main/res/raw"; mkdir -p "$R/ccnc-home/src/main/res/raw"
unzip -q -o -j "$A/home.apk" 'res/raw/*' -d "$R/ccnc-home/src/main/res/raw"
echo "  home: $(ls "$R/ccnc-home/src/main/res/raw" | wc -l) raw resources -> ccnc-home/src/main/res/raw"
mkdir -p "$R/ccnc-welcome/video"
cp "$REL/files/welcome_hyundai.mp4" "$R/ccnc-welcome/video/welcome_hyundai_avnt.mp4"
cp "$REL/files/welcome_kia.mp4" "$R/ccnc-welcome/video/welcome_kia_avnt.mp4"
echo "private assets in place (git-ignored; never commit them)"
