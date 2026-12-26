#!/bin/bash
# Builds a ccNC Voice language pack's files (no app: the pack is files only, read by ccNC Voice from
# /data/nemesis/apps/ccnc.voice.<lang>/files/voice/). Output: lang/<lang>/build/{vosk,brain,tts,NOTICE.txt}
#   lang/build.sh fr     the French pack: Vosk's small French model with ccNC's grammar, the French brain
#                        (lang/fr/brain.bin, model/train.py --lang fr) and the French replies (tts/phrases_fr.py)
#   lang/build.sh es     the Spanish pack, the same way (Latin American replies, tts/phrases_es.py)
# Needs ./fetch-vosk.sh <lang> and ./tts/fetch-tts.sh <lang> first. Packaged by livepatch/gen5w/mkvoicelang.sh.
set -euo pipefail
cd "$(dirname "$0")/.."
L=${1:?which language, e.g. fr}
case $L in
  fr) MODEL=vosk/vosk-model-small-fr-0.22 ;;
  es) MODEL=vosk/vosk-model-small-es-0.42 ;;
  *) echo "no $L pack yet"; exit 1 ;;
esac
O=lang/$L/build
[ -d "$MODEL" ] || { echo "no $MODEL (./fetch-vosk.sh $L)"; exit 1; }
[ -s lang/$L/brain.bin ] || { echo "no lang/$L/brain.bin (model/train.py --lang $L)"; exit 1; }
for f in tts/dl/voice.onnx tts/dl/voice-$L.style tts/dl/vocab.json tts/dl/venv/bin/python tts/dl/venv-$L/bin/python; do
  [ -e "$f" ] || { echo "no $f (./tts/fetch-tts.sh $L)"; exit 1; }
done
command -v afconvert >/dev/null || { echo "no afconvert (macOS)"; exit 1; }

rm -rf "$O" && mkdir -p "$O/vosk" "$O/brain" "$O/tts" lang/$L/build-classes
cp -R "$MODEL/." "$O/vosk/"
# every word of the grammar must be one the model knows (Vosk skips the others)
python3 -I model/grammar.py --lang $L "$O/vosk/grammar.json" --check "$MODEL"
cp lang/$L/brain.bin "$O/brain/brain.bin"
# the replies: Phonemes.java cuts them into pieces as Voice does, ipa_<lang>.py writes them as phonemes (espeak-ng,
# this computer only), Kokoro says them
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -d lang/$L/build-classes \
  src/main/java/dev/ccnc/voice/Phonemes.java tts/Ipa.java
tts/dl/venv/bin/python -I tts/prerender.py --lang $L lang/$L/build-classes "$PWD/tts/dl/venv-$L/bin/python" \
  tts/dl/voice.onnx tts/dl/voice-$L.style tts/dl/vocab.json tts/dl/bank-$L "$O/tts"
cat lang/$L/NOTICE tts/dl/apache-2.0.txt > "$O/NOTICE.txt"
rm -rf lang/$L/build-classes
big=$(find "$O" -type f -size +24M)
[ -z "$big" ] || { echo "error: pack files over 24 MB: $big"; exit 1; }
du -sk "$O" | awk -v l=$L '{printf "%s pack files: %d MB\n", l, $1/1024}'
