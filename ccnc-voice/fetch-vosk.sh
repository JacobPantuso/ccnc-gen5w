#!/bin/bash
# Downloads Vosk (Apache 2.0, alphacephei.com) into vosk/ for build.sh: the small US English model (41 MB) and the
# Android library (13 MB, only its native libvosk.so is used). Checked against known SHA-256 sums.
#   ./fetch-vosk.sh fr   also the small French model (vosk-model-small-fr-0.22, Apache 2.0, 41 MB) for the French
#                        pack (livepatch/gen5w/mkvoicelang.sh VOICE_LANG=fr); its notice is lang/fr/NOTICE
#   ./fetch-vosk.sh es   also the small Spanish model (vosk-model-small-es-0.42, Apache 2.0, 40 MB) for the Spanish
#                        pack (VOICE_LANG=es); its notice is lang/es/NOTICE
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
if [ "${1:-}" = fr ] && [ ! -d vosk/vosk-model-small-fr-0.22 ]; then
  get "https://alphacephei.com/vosk/models/vosk-model-small-fr-0.22.zip" vosk-model-small-fr-0.22.zip \
    cabf6180e177eb9b3a9a9d43a437bd5e549f3a7d09525e5d69a3fed787be12ad
  (cd vosk && unzip -q vosk-model-small-fr-0.22.zip && rm vosk-model-small-fr-0.22.zip)
fi
if [ "${1:-}" = es ] && [ ! -d vosk/vosk-model-small-es-0.42 ]; then
  get "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip" vosk-model-small-es-0.42.zip \
    09b239888f633ef2f0b4e09736e3d9936acfd810bc65d53fad45261762c6511f
  (cd vosk && unzip -q vosk-model-small-es-0.42.zip && rm vosk-model-small-es-0.42.zip)
fi
ls vosk
