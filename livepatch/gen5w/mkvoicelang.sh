#!/bin/bash
# Builds a ccNC Voice language pack (ccnc.voice.<lang>): files only, read by ccNC Voice (VoiceFiles) when the head unit's
# language is set to it; English is built into Voice. Its own version, like ccnc.voice.
#   VOICE_LANG=fr V=1.0.0 ./mkvoicelang.sh   -> dist/ccnc.voice.fr-<V>-nemesis-package.zip (Package Store), .sha256
#   VOICE_LANG=es V=1.0.0 ./mkvoicelang.sh   -> the Spanish pack, ccnc.voice.es
# Needs ccnc-voice/fetch-vosk.sh <lang> and ccnc-voice/tts/fetch-tts.sh <lang> first (the model; Kokoro's voice and the
# build-time phonemizer). ccnc.voice.<lang> depends on ccnc.voice@>=VOICE_MIN: the first Voice that reads language packs.
# No file over 24 MB: NEMESIS holds each file of a package in memory while it installs it.
set -euo pipefail
L=${VOICE_LANG:?set the language, e.g. VOICE_LANG=fr V=1.0.0 ./mkvoicelang.sh}
V=${V:?set the pack version, e.g. V=1.0.0}
case $V in *[!0-9.]*|.*|*.) echo "V must be dotted numbers, got '$V'"; exit 1;; esac
VOICE_MIN=${VOICE_MIN:-1.0.0}
NEMESIS_MIN=${VOICE_NEMESIS_MIN:-1.17.4}   # the storage feature, as ccnc.voice
H=$(cd "$(dirname "$0")" && pwd); R=$(cd "$H/../.." && pwd)
fail() { echo "mkvoicelang: $*"; exit 1; }
case $L in
  fr) NAME="ccNC Voice: Français"
      SHORT="Voix ccNC en français : comprend et répond en français."
      DETAILED="Le français pour ccNC Voice. Voice parle français quand la langue de l'unité est le français, et anglais sinon. Tout se fait sur l'unité; rien n'est envoyé. Nécessite ccNC Voice." ;;
  es) NAME="ccNC Voice: Español"
      SHORT="ccNC Voice en español: entiende y responde en español."
      DETAILED="El español para ccNC Voice (latinoamericano). Voice habla español cuando el idioma de la unidad es el español, e inglés si no. Todo se hace en la unidad; no se envía nada. Requiere ccNC Voice." ;;
  *) fail "no $L pack yet" ;;
esac

# 1. the files
echo "building the $L files"
"$R/ccnc-voice/lang/build.sh" "$L" >/dev/null
F="$R/ccnc-voice/lang/$L/build"
for f in vosk/am/final.mdl vosk/grammar.json brain/brain.bin tts/bank.idx tts/bank.0.dat NOTICE.txt; do
  [ -s "$F/$f" ] || fail "no $f"
done

# 2. assemble
W=$(mktemp -d); P=$W/ccnc.voice.$L; trap 'rm -rf "$W"' EXIT
mkdir -p "$P/files/voice"
cp -R "$H/voicelang/scripts" "$P/"
cp "$H/voice/icon.png" "$P/icon.png"   # ccNC Voice's tile
cp -R "$F/vosk" "$F/brain" "$F/tts" "$P/files/voice/"
cp "$F/NOTICE.txt" "$P/files/NOTICE.txt"
SIZE_MB=$(du -sk "$P/files" | awk '{print int($1 / 1024)}')
sed -e "s/@VERSION@/$V/g" -e "s/@LANG@/$L/g" -e "s/@NEMESIS_MIN@/$NEMESIS_MIN/g" -e "s/@VOICE_MIN@/$VOICE_MIN/g" \
    -e "s/@SIZE_MB@/$SIZE_MB/g" -e "s|@NAME@|$NAME|g" -e "s|@SHORT@|$SHORT|g" -e "s|@DETAILED@|$DETAILED|g" \
    "$H/voicelang/NEMESIS.data.in" > "$P/NEMESIS.data"
for f in "$P"/scripts/*.sh; do   # the scripts know their pack: no sed/du on the unit (mksh + toolbox)
  sed -i '' -e "s/@LANG@/$L/g" -e "s/@SIZE_MB@/$SIZE_MB/g" "$f"
done
chmod 755 "$P"/scripts/*.sh

# 3. package checks
python3 - "$P/NEMESIS.data" "$L" <<'PY'
import re, sys
s, lang = open(sys.argv[1], encoding="utf-8").read(), sys.argv[2]
d = re.search(r'detailed-desc="(.*?)"', s, re.S).group(1)
assert len(d) <= 256, "detailed-desc is %d chars (max 256)" % len(d)
body = re.sub(r'(?m)^;.*$', '', s)
assert not re.search(r'@[A-Z_]+@', body), "unreplaced @placeholder@ in NEMESIS.data"
assert re.search(r'(?m)^id=ccnc\.voice\.%s$' % lang, body), "wrong id"
dep = re.search(r'(?m)^depends=(.*)$', body).group(1).split(",")
assert any(re.fullmatch(r'ccnc\.voice@>=[0-9.]+', x) for x in dep), "the pack must depend on ccnc.voice"
n = [x for x in dep if x.startswith("usb-handler@>=")]
assert n and tuple(map(int, n[0].split(">=")[1].split("."))) >= (1, 17, 4), "needs NEMESIS 1.17.4 at least (storage)"
assert not re.search(r'(?m)^\[(app|service|patch)\.', body), "a language pack is files only"
PY
grep -rl 'DRAFT\|UNTESTED' "$P/NEMESIS.data" "$P/scripts" && fail "DRAFT/UNTESTED text in the package"
grep -l '@[A-Z_]*@' "$P"/scripts/*.sh && fail "unreplaced @placeholder@ in the scripts"
grep -nE '(^|[|;&(] *)(sed|head|cut|du|awk|tail) ' "$P"/scripts/*.sh && fail "a command the unit's toolbox may not have"
for f in "$P"/scripts/*.sh; do sh -n "$f" || fail "syntax: $f"; done
find "$P" -name '*.apk' -o -name '*.so' -o -name '*.jar' | grep -q . && fail "a language pack carries no code"
big=$(find "$P" -type f -size +24M); [ -z "$big" ] || fail "files over 24 MB in the package: $big"

# 4. zip + checksum
mkdir -p "$H/dist"
OUT=$H/dist/ccnc.voice.$L-$V-nemesis-package.zip; rm -f "$OUT"
(cd "$P" && zip -qrX "$OUT" .)
(cd "$H/dist" && shasum -a 256 "${OUT##*/}" > "ccnc.voice.$L-$V.sha256")
rm -rf "$H/dist/tree-voice-$L"; cp -R "$P" "$H/dist/tree-voice-$L"   # for the NEMESIS checker / inspection
ls -l "$OUT" "$H/dist/ccnc.voice.$L-$V.sha256"
