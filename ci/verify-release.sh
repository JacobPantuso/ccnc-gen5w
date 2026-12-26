#!/bin/bash
# Checks a published ccNC release's files, without building or uploading anything:
#   ci/verify-release.sh <tag> <folder with the release's downloaded files>
# - SHA256SUMS lists every zip and every sum matches
# - each *-nemesis-package.zip: NEMESIS.data's id and package-version match the file name; ccnc.gen5w's version is the
#   tag's; no @placeholder@ left; every APK in it is a car build (targetSdk 19, not debuggable) signed with the release key
# - each USB stick zip (*-nemesis.zip): a NEMESIS list whose ccnc.gen5w.zip is the release's attached package zip byte for byte
# CERT_SHA256 is the release key's certificate digest (public; the same as mkgen5w.sh's).
set -euo pipefail
TAG=${1:?tag, e.g. v2.1.1}; D=$(cd "${2:?folder with the release files}" && pwd)
V=${TAG#v}
CERT_SHA256=${CCNC_CERT_SHA256:-66b4aeed24b4dca6c0e15b87078049be8d206ec6ca507c6f5f1146407c227848}
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
bad() { echo "::error::$*"; fail=1; }
ok() { echo "ok   $*"; }
sha() { if command -v sha256sum >/dev/null; then sha256sum "$@"; else shasum -a 256 "$@"; fi; }
field() { { unzip -p "$1" NEMESIS.data || true; } | tr -d '\r' | sed -n "s/^$2=//p" | head -1; }

case $V in ''|*[!0-9.]*|.*|*.) echo "::error::tag $TAG is not v<dotted version>"; exit 1;; esac
cd "$D"
[ -f SHA256SUMS ] || { echo "::error::no SHA256SUMS in the release"; exit 1; }
ls ./*.zip >/dev/null 2>&1 || { echo "::error::no zips in the release"; exit 1; }

# 1. checksums
if (sha -c SHA256SUMS); then ok "SHA256SUMS: every sum matches"; else bad "SHA256SUMS: a sum doesn't match"; fi
for z in *.zip; do
    grep -qE "^[0-9a-f]{64} [ *]?$z\$" SHA256SUMS && ok "$z is in SHA256SUMS" || bad "$z is not in SHA256SUMS"
done

# 2. packages
pkgs=0 gen5w=
for z in *-nemesis-package.zip; do
    [ -f "$z" ] || continue
    pkgs=$((pkgs + 1))
    id=$(field "$z" id); pv=$(field "$z" package-version)
    [ "$z" = "$id-$pv-nemesis-package.zip" ] && ok "$z: id $id, version $pv" || bad "$z: NEMESIS.data says $id $pv"
    case $pv in ''|*[!0-9.]*|.*|*.) bad "$z: package-version '$pv' is not dotted numbers";; esac
    if [ "$id" = ccnc.gen5w ]; then
        gen5w=$z
        [ "$pv" = "$V" ] && ok "$z: version = tag" || bad "$z: version $pv, tag is $TAG"
    fi
    unzip -p "$z" NEMESIS.data | sed 's/^;.*//' | sed 's/usb-handler@//g' | grep -qE '@[A-Z0-9_]+@' \
        && bad "$z: unreplaced @placeholder@ in NEMESIS.data" || true
    rm -rf "$T/x"; mkdir -p "$T/x"; unzip -q "$z" '*.apk' -d "$T/x" 2>/dev/null || true
    n=0
    while IFS= read -r a; do
        n=$((n + 1)); name=${a#"$T/x/"}
        b=$("$BT/aapt" dump badging "$a" 2>&1) || { bad "$z: aapt can't read $name"; continue; }
        case $b in *"targetSdkVersion:'19'"*) ;; *) bad "$z: $name is not a car build (targetSdk 19)";; esac
        case $b in *application-debuggable*) bad "$z: $name is debuggable";; esac
        c=$({ "$BT/apksigner" verify --print-certs "$a" 2>&1 || true; } | { grep -i 'SHA-256 digest' || true; } | head -1 | tr -d ' :' | tr 'A-F' 'a-f')
        case $c in *"$CERT_SHA256"*) ;; *) bad "$z: $name isn't signed with the release key";; esac
    done < <(find "$T/x" -name '*.apk' | sort)
    case $id in
        ccnc.gen5w|ccnc.voice) [ $n -gt 0 ] || bad "$z: no APKs in it" ;;
        ccnc.voice.*) [ $n = 0 ] || bad "$z: a language pack with APKs in it" ;;
    esac
    ok "$z: $n APKs checked"
done
[ $pkgs -gt 0 ] || bad "no *-nemesis-package.zip in the release"
[ -n "$gen5w" ] || bad "no ccnc.gen5w package zip in the release"

# 3. USB sticks: each listed package is the release's own package zip
for z in *-nemesis.zip; do
    [ -f "$z" ] || continue
    [ "$(field "$z" type)" = list ] || { bad "$z: not a NEMESIS list (type=list)"; continue; }
    paths=$(unzip -p "$z" NEMESIS.data | tr -d '\r' | sed -n 's/^path=//p')
    [ -n "$paths" ] || bad "$z: lists no packages"
    for p in $paths; do
        unzip -p "$z" "$p" > "$T/inner.zip" 2>/dev/null || { bad "$z: lists $p, which isn't in it"; continue; }
        s=$(sha "$T/inner.zip" | cut -d' ' -f1)
        m=
        for a in *-nemesis-package.zip; do [ "$(sha "$a" | cut -d' ' -f1)" = "$s" ] && m=$a; done
        if [ -n "$m" ]; then ok "$z: $p = $m"
        elif [ "$p" = packages/ccnc.gen5w.zip ]; then bad "$z: $p isn't the release's ccnc.gen5w package zip"
        else echo "note $z: $p isn't attached on its own (its version was released before)"; fi
    done
done

[ $fail = 0 ] && echo "verify-release: $TAG ok" || echo "verify-release: $TAG FAILED"
exit $fail
