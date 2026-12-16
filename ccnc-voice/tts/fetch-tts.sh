#!/bin/bash
# Downloads what ccNC Voice's spoken replies are made with into tts/dl/ for build.sh, checked against known SHA-256
# sums. All of it stays on this computer: build.sh makes the replies (tts/prerender.py) and only the sound ships.
#   - Kokoro v1.0 (hexgrad/Kokoro-82M, Apache 2.0) as 8-bit ONNX (thewh1teagle/kokoro-onnx, MIT; 92 MB) and its voices,
#     of which "af_heart" is kept (0.5 MB)
#   - misaki's US English dictionaries (hexgrad/misaki, Apache 2.0): how words are said, in Kokoro's phonemes
#   - CMUdict (BSD, Carnegie Mellon): words misaki doesn't have
# Also makes tts/dl/venv (numpy, onnxruntime), which build.sh uses to make the replies (tts/prerender.py).
#
#   ./fetch-tts.sh fr   also what the French pack's replies are made with (livepatch/gen5w/mkvoicelang.sh VOICE_LANG=fr): Kokoro's
#                       French voice "ff_siwis" (tts/dl/voice-fr.style), and in tts/dl/venv-fr espeak-ng (GPL-3, through
#                       espeakng-loader) and phonemizer (GPL-3), which write a French sentence as Kokoro's phonemes. They
#                       run on this computer only, at build time (tts/ipa_fr.py): nothing of them ships, only the sound.
#   ./fetch-tts.sh es   the same for the Spanish pack: Kokoro's Spanish voice "ef_dora" (tts/dl/voice-es.style) and
#                       tts/dl/venv-es (tts/ipa_es.py).
set -euo pipefail
cd "$(dirname "$0")"
DL=dl
mkdir -p "$DL"
KO=https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0
HF=https://huggingface.co/hexgrad/Kokoro-82M/resolve/f3ff3571791e39611d31c381e3a41a3af07b4987
MI=https://raw.githubusercontent.com/hexgrad/misaki/fba1236595f2d2bf21d414ba6e57d25256afada3/misaki/data
CMU=https://raw.githubusercontent.com/cmusphinx/cmudict/74790861f652b15e4ac49015a90074ad62a27690
get() {   # url file sha256
  if [ ! -f "$DL/$2" ]; then curl -fL --progress-bar -o "$DL/$2.part" "$1" && mv "$DL/$2.part" "$DL/$2"; fi
  echo "$3  $DL/$2" | shasum -a 256 -c - || { rm -f "$DL/$2"; echo "$2: wrong download, removed; run again" >&2; exit 1; }
}
get "$KO/kokoro-v1.0.int8.onnx" kokoro-v1.0.int8.onnx 6e742170d309016e5891a994e1ce1559c702a2ccd0075e67ef7157974f6406cb
get "$KO/voices-v1.0.bin" voices-v1.0.bin bca610b8308e8d99f32e6fe4197e7ec01679264efed0cac9140fe9c29f1fbf7d
get "$HF/config.json" kokoro-config.json 5abb01e2403b072bf03d04fde160443e209d7a0dad49a423be15196b9b43c17f
get "$MI/us_gold.json" us_gold.json dc414872a49a28ae6c141463d502fd945f3b2fde040484fdc47d00cc4612686f
get "$MI/us_silver.json" us_silver.json de8f67be911bb6c659187b4a65fd966b6a30e56350e0f790d763210b053ac475
get "$CMU/cmudict.dict" cmudict.dict 81917843c7f44ce2b094ac63873c2c7a4cf802040792c455ba3ca406891c3d22
# the licence text shipped with the app: Apache 2.0 in full (Kokoro, whose replies it says)
get https://raw.githubusercontent.com/hexgrad/misaki/fba1236595f2d2bf21d414ba6e57d25256afada3/LICENSE apache-2.0.txt \
  c71d239df91726fc519c6eb72d318ec65820627232b2f796219e87dcf35d0ab4

if [ ! -f "$DL/venv/.ready" ] || [ ! -f "$DL/venv/.onnx" ]; then
  rm -rf "$DL/venv"
  python3 -m venv "$DL/venv"
  "$DL/venv/bin/pip" -q install "numpy==2.5.5" "onnxruntime==1.32.0" "onnx==1.23.2"
  touch "$DL/venv/.ready" "$DL/venv/.onnx"
fi
# what tts/prerender.py reads: Heart's style rows (510 x 256 floats), the phoneme -> token table
"$DL/venv/bin/python" -I - "$DL" <<'EOF'
import json, sys, numpy as np
dl = sys.argv[1]
v = np.load(dl + "/voices-v1.0.bin")["af_heart"].astype("<f4").reshape(-1, 256)
v.tofile(dl + "/voice.style")
json.dump(json.load(open(dl + "/kokoro-config.json"))["vocab"], open(dl + "/vocab.json", "w"), ensure_ascii=False)
EOF
if [ "${1:-}" = fr ] || [ "${1:-}" = es ]; then
  # a pack's language: the voice's style rows, and the phonemizer in its own venv (GPL, build-time only, kept apart from venv)
  L=$1
  VOICE=$([ "$L" = fr ] && echo ff_siwis || echo ef_dora)
  "$DL/venv/bin/python" -I -c 'import sys, numpy as np; np.load(sys.argv[1] + "/voices-v1.0.bin")[sys.argv[2]].astype("<f4").reshape(-1, 256).tofile(sys.argv[1] + "/voice-" + sys.argv[3] + ".style")' "$DL" "$VOICE" "$L"
  if [ ! -f "$DL/venv-$L/.ready" ]; then
    rm -rf "$DL/venv-$L"
    python3 -m venv "$DL/venv-$L"
    "$DL/venv-$L/bin/pip" -q install "espeakng-loader==0.2.4" "phonemizer-fork==3.3.2"
    touch "$DL/venv-$L/.ready"
  fi
  ls -l "$DL/voice-$L.style"
fi
# the model the replies are made with: small constants in aligned fields (tts/align.py; it once ran on the car, whose
# kernel kills unaligned loads, and the made replies are kept by this file's bytes, so it stays)
if [ ! -f "$DL/voice.onnx" ] || [ -L "$DL/voice.onnx" ] || [ "$DL/kokoro-v1.0.int8.onnx" -nt "$DL/voice.onnx" ] \
    || [ align.py -nt "$DL/voice.onnx" ] || [ "$DL/venv/.onnx" -nt "$DL/voice.onnx" ]; then
  rm -f "$DL/voice.onnx"
  "$DL/venv/bin/python" -I align.py "$DL/kokoro-v1.0.int8.onnx" "$DL/voice.onnx.part"
  mv "$DL/voice.onnx.part" "$DL/voice.onnx"
fi
ls -lL "$DL/voice.onnx" "$DL/voice.style" "$DL/vocab.json" "$DL/us_gold.json"
