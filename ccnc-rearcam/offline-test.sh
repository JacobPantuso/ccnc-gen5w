#!/bin/bash
# Offline checks of the camera-screen skin. Host only; changes nothing. Needs the stock HKMC_RearCamera.apk of
# CEEV.CAN 250818, which isn't in the public repository (firmware belongs to Hyundai): $CCNC_STOCK/HKMC_RearCamera.apk,
# else the unit image next to this repository ($CCNC_UNIT, default ../offline/unit/system, then the iCloud copy).
# Without it the tests are skipped. dwebp (libwebp) is used, when installed, to read every WebP we write.
set -uo pipefail
cd "$(dirname "$0")"
G=$(cd .. && pwd)
C=${CCNC_REARCAM_CLASSES:-build/host}
APK=""
for d in "${CCNC_STOCK:-}" "${CCNC_UNIT:-$G/../offline/unit/system}/app/app" \
         "$HOME/Library/Mobile Documents/com~apple~CloudDocs/Gen5W/offline/unit/system/app/app"; do
    [ -n "$d" ] && [ -f "$d/HKMC_RearCamera.apk" ] && { APK="$d/HKMC_RearCamera.apk"; break; }
done
[ -n "$APK" ] || { echo "SKIP no stock HKMC_RearCamera.apk (set CCNC_STOCK)"; exit 0; }
[ -s build/art/rearcam.list ] || { echo "FAIL no build/art/rearcam.list (run build.sh)"; exit 1; }
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
cp "$APK" "$T/stock.apk"

# 1. the codecs: every stock image decodes exactly as libwebp / ImageIO read it, and round-trips through our encoders
mkdir -p "$T/res" "$T/ref" "$T/rt"
(cd "$T/res" && unzip -q ../stock.apk 'res/drawable*')
if command -v dwebp >/dev/null; then
    for d in "$T"/res/res/drawable*; do
        b=$(basename "$d"); mkdir -p "$T/ref/$b"
        for f in "$d"/*.webp; do [ -f "$f" ] && dwebp -quiet "$f" -o "$T/ref/$b/$(basename "${f%.webp}").png" 2>/dev/null; done
        cp "$d"/*.png "$T/ref/$b/" 2>/dev/null
    done
    java -cp "$C" dev.ccnc.rearcam.CodecTest "$T/res/res" "$T/ref" "$T/rt" > "$T/codec.log" 2>&1 \
        && echo "PASS codecs: $(tail -1 "$T/codec.log")" || { echo "FAIL codecs"; tail -5 "$T/codec.log"; fail=1; }
    for f in "$T"/rt/*.webp; do dwebp -quiet "$f" -o "${f%.webp}.png" 2>/dev/null; done
    java -cp "$C" dev.ccnc.rearcam.CodecTest verify "$T/rt" > "$T/verify.log" 2>&1 \
        && echo "PASS $(tail -1 "$T/verify.log")" || { echo "FAIL encoder vs libwebp"; tail -3 "$T/verify.log"; fail=1; }
else
    echo "SKIP codec reference checks (no dwebp)"
fi

# 2. the patcher on the stock app
java -Xmx96m -cp "$C" dev.ccnc.rearcam.SkinTest "$T/stock.apk" build/art/rearcam.list "$T/skin" > "$T/skin.log" 2>&1
r=$?
sed 's/^/     /' "$T/skin.log" | grep -v '^     ok' ; grep -c '^ok' "$T/skin.log" | sed 's/^/PASS patcher checks: /'
[ $r -eq 0 ] || { echo "FAIL patcher"; fail=1; }
if command -v dwebp >/dev/null; then
    n=0; for f in "$T"/skin/webp/*.webp; do [ -f "$f" ] || continue; dwebp -quiet "$f" -o "$f.png" 2>/dev/null || { echo "FAIL libwebp can't read $(basename "$f")"; fail=1; }; n=$((n + 1)); done
    echo "PASS libwebp reads all $n WebP images we write into the app"
fi

[ $fail -eq 0 ] && echo "all offline checks passed" || echo "SOME CHECKS FAILED"
exit $fail
