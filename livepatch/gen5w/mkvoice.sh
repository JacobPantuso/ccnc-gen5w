#!/bin/bash
# Builds the ccNC Voice package (ccnc.voice), with its own version: Voice's screens and training ship without a ccNC
# release. Always from a clean car build.
#   V=1.0.0 ./mkvoice.sh   -> dist/ccnc.voice-<V>-nemesis-package.zip (Package Store), ccnc.voice-<V>.sha256
# The ccNC USB stick carries one (mkgen5w.sh VV=...). ccnc.voice depends on ccnc.gen5w@>=GEN5W_MIN: the first ccNC whose
# Home and Setup know the separate Voice package (VoiceKey's notice, Setup's ccNC Voice switch). Raise it when Voice
# needs something newer from ccNC.
# Needs the release key, as mkgen5w.sh (CCNC_KEYSTORE / _PASS / _ALIAS override it). The app is a car build signed with
# it; the speech model and the replies are package files (build.sh VOICE_FILES=1), none over 24 MB: NEMESIS holds each
# file of a package in memory while it installs it.
set -euo pipefail
V=${V:?set the ccNC Voice package version, e.g. V=1.0.0 ./mkvoice.sh}
case $V in *[!0-9.]*|.*|*.) echo "V must be dotted numbers, got '$V'"; exit 1;; esac
GEN5W_MIN=${GEN5W_MIN:-2.1.1}
# 1.17.4: the first NEMESIS that keeps package files on /oem_data (its storage feature); scripts/pre.sh also refuses a
# unit without the storage mount.
NEMESIS_MIN=${VOICE_NEMESIS_MIN:-1.17.4}   # not mkgen5w's NEMESIS_MIN
H=$(cd "$(dirname "$0")" && pwd); R=$(cd "$H/../.." && pwd)
KEYSTORE=${CCNC_KEYSTORE:-$R/keys/ccnc-apps.keystore}
KEYSTORE_PASS=${CCNC_KEYSTORE_PASS:-android}
KEYSTORE_ALIAS=${CCNC_KEYSTORE_ALIAS:-androiddebugkey}
CERT_SHA256=${CCNC_CERT_SHA256:-66b4aeed24b4dca6c0e15b87078049be8d206ec6ca507c6f5f1146407c227848}
[ -f "$KEYSTORE" ] || { echo "no release key at $KEYSTORE (see BUILDING.md)"; exit 1; }
[ ! -e "$R/ccnc-common/assets/.ccnc-stub" ] || { echo "ci/stub-assets.sh ran in this tree: blank stand-ins for the artwork, never package it"; exit 1; }
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
AAPT=$(ls "$SDK"/build-tools/*/aapt 2>/dev/null | sort -V | tail -1)
fail() { echo "mkvoice: $*"; exit 1; }

# 1. clean car build, the model and the replies as package files
echo "building ccnc-voice"
(cd "$R/ccnc-voice" && env -u TARGET_SDK -u DEBUGGABLE -u PREVIEW -u ABI VOICE_FILES=1 \
    KEYSTORE="$KEYSTORE" KEYSTORE_PASS="$KEYSTORE_PASS" KEYSTORE_ALIAS="$KEYSTORE_ALIAS" ./build.sh >/dev/null)
A="$R/ccnc-voice/build/ccnc-voice.apk"; F="$R/ccnc-voice/build/voice-files"
# the voice button's patch tool (ccNC's DexPatch, voicekey mode; also runs its offline tests when the stock files are
# there, GOLD_VK among them)
echo "building the patch tool"
"$R/livepatch/tool/build.sh" >/dev/null
J="$R/livepatch/tool/out/ccnc-lp.jar"; [ -s "$J" ] || fail "no ccnc-lp.jar"

# 2. checks: a car build signed with the release key, without the model in it, and the package files there
b=$("$AAPT" dump badging "$A")
case $b in *"targetSdkVersion:'19'"*) ;; *) fail "not a car build (targetSdk 19)";; esac
case $b in *application-debuggable*) fail "debuggable";; esac
c=$("$BT/apksigner" verify --print-certs "$A" | grep -i 'SHA-256 digest' | head -1 | tr -d ' :' | tr 'A-F' 'a-f')
case $c in *"$CERT_SHA256"*) ;; *) fail "not signed with the release key ($c)";; esac
v=$(unzip -l "$A")
case $v in *lib/armeabi-v7a/libvosk.so*) ;; *) fail "no 32-bit Vosk in the app (vosk/ missing?)";; esac
case $v in *assets/vosk/*|*assets/tts/bank.*) fail "the app carries the model or the replies";; esac
for f in vosk/am/final.mdl vosk/grammar.json tts/bank.idx tts/bank.0.dat; do [ -s "$F/$f" ] || fail "no $f"; done

# 3. assemble
W=$(mktemp -d); P=$W/ccnc.voice; trap 'rm -rf "$W"' EXIT
mkdir -p "$P/files"
cp -R "$H/voice/scripts" "$H/voice/bin" "$P/"
cp "$J" "$P/files/ccnc-lp.jar"
cp "$H/voice/icon.png" "$P/icon.png"   # ccNC tile with a microphone
sed -e "s/@VERSION@/$V/g" -e "s/@NEMESIS_MIN@/$NEMESIS_MIN/g" -e "s/@GEN5W_MIN@/$GEN5W_MIN/g" \
    "$H/voice/NEMESIS.data.in" > "$P/NEMESIS.data"
cp "$A" "$P/files/voice.apk"
mkdir -p "$P/files/voice" && cp -R "$F/." "$P/files/voice/"
chmod 755 "$P"/scripts/*.sh "$P"/bin/*

# 4. package checks
python3 - "$P/NEMESIS.data" <<'PY'
import re, sys
s = open(sys.argv[1]).read()
d = re.search(r'detailed-desc="(.*?)"', s, re.S).group(1)
assert len(d) <= 256, "detailed-desc is %d chars (max 256)" % len(d)
body = re.sub(r'(?m)^;.*$', '', s)
assert not re.search(r'@[A-Z_]+@', body), "unreplaced @placeholder@ in NEMESIS.data"
assert re.search(r'(?m)^depends=.*[=,]ccnc\.gen5w@>=[0-9.]+(,|$)', body), "ccnc.voice must depend on ccnc.gen5w"
assert re.search(r'(?m)^target=/system/app/HKMC_VoiceHandler\.odex$', body), "no voice button patch step"
PY
grep -rl 'DRAFT\|UNTESTED' "$P/NEMESIS.data" "$P/scripts" "$P/bin" && fail "DRAFT/UNTESTED text in the package"
for f in "$P"/scripts/*.sh "$P"/bin/*; do sh -n "$f" || fail "syntax: $f"; done
big=$(find "$P" -type f -size +24M); [ -z "$big" ] || fail "files over 24 MB in the package: $big"

# 5. zip + checksum
mkdir -p "$H/dist"
OUT=$H/dist/ccnc.voice-$V-nemesis-package.zip; rm -f "$OUT"
(cd "$P" && zip -qrX "$OUT" .)
(cd "$H/dist" && shasum -a 256 "${OUT##*/}" > "ccnc.voice-$V.sha256")
rm -rf "$H/dist/tree-voice"; cp -R "$P" "$H/dist/tree-voice"   # for the NEMESIS checker / inspection
ls -l "$OUT" "$H/dist/ccnc.voice-$V.sha256"
