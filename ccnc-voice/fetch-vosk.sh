#!/bin/bash
# Downloads Vosk (Apache 2.0, alphacephei.com) into vosk/ for build.sh: the small US English model (41 MB) and the
# Android library (13 MB, only its native libvosk.so is used). Checked against known SHA-256 sums.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p vosk
MODEL=vosk-model-small-en-us-0.15
AAR=vosk-android-0.3.75.aar
get() {   # url file sha256
  if [ ! -f "vosk/$2" ]; then curl -fL --progress-bar -o "vosk/$2.part" "$1" && mv "vosk/$2.part" "vosk/$2"; fi
  echo "$3  vosk/$2" | shasum -a 256 -c -
}
get "https://repo1.maven.org/maven2/com/alphacephei/vosk-android/0.3.75/$AAR" "$AAR" \
  ab2f8b91ac8051561aa325546b35fed9a68b36b8121bac5c6fb927525c4adfad
if [ ! -d "vosk/$MODEL" ]; then
  get "https://alphacephei.com/vosk/models/$MODEL.zip" "$MODEL.zip" \
    30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498
  (cd vosk && unzip -q "$MODEL.zip" && rm "$MODEL.zip")
fi
ls vosk
