#!/bin/bash
# Copies the ccNC artwork of the call screen (CallOverlay) out of the ccNC image dump into src/main/assets/call
# (git-ignored; build.sh bundles it). Without it the call screen draws plain buttons. CCNC_DUMP as in build-assets.sh.
set -euo pipefail
cd "$(dirname "$0")"
A="${CCNC_DUMP:-apps/share/images-2/ccnc}/hyundai/normal/default/assembled"
[ -d "$A" ] || { echo "no ccNC dump at $A (set CCNC_DUMP)"; exit 1; }
OUT=src/main/assets/call
rm -rf "$OUT"; mkdir -p "$OUT"
cp "$A/popup/bg/pop_bg.9.png" "$OUT/"
for b in accept reject end call 3tab; do cp "$A/bt_phone/btn/bt_btn_bg_${b}_n.9.png" "$A/bt_phone/btn/bt_btn_bg_${b}_p.9.png" "$OUT/"; done
for i in bt_ic_call_connecting_n bt_ic_call_end_n bt_ic_call_incoming_n bt_ic_call_calling_n bt_ic_end_n bt_ic_useprivate_n \
  bt_ic_handsfree_n bt_ic_tab_dial_3tab_n bt_ic_thumbnail_bg_120 bt_ic_thumbnail_default_120 bt_ic_thumbnail_bg_220 \
  bt_ic_thumbnail_default_220; do cp "$A/bt_phone/icon/$i.png" "$OUT/"; done
ls "$OUT" | wc -l
