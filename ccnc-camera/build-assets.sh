#!/bin/bash
# Copies ccNC's own camera artwork from a ccNC firmware dump into assets/ccnc/ui/cam (not in the repository: see
# BUILDING.md). Set CCNC_DUMP to the dump's share/images-2/ccnc folder. The Ioniq 6 is a sedan: Sedan view icons.
set -euo pipefail
cd "$(dirname "$0")"
DUMP="${CCNC_DUMP:-../ccnc-home/apps/share/images-2/ccnc}"
SRC="$DUMP/hyundai/normal/default/assembled/camera"
[ -d "$SRC" ] || { echo "no ccNC camera art at $SRC (set CCNC_DUMP)"; exit 1; }
OUT=assets/ccnc/ui/cam
rm -rf "$OUT" && mkdir -p "$OUT"
for s in n p s; do
  cp "$SRC/btn/cam_btn_close_bg_$s.png" "$SRC/btn/cam_btn_open_bg_$s.png" "$OUT/"
done
for s in n p d; do cp "$SRC/btn/cam_btn_plus_$s.png" "$SRC/btn/cam_btn_minus_$s.png" "$OUT/"; done
for s in n p s; do cp "$SRC/icon/cam_ic_back_$s.png" "$OUT/"; done
for s in n s; do cp "$SRC/icon/cam_ic_setting_$s.png" "$OUT/"; done
for v in rear_01 rear_02 rear_03 front_01 front_02 front_03 3d_view; do
  for s in n s; do cp "$SRC/icon/Sedan/cam_ic_${v}_$s.png" "$OUT/"; done
done
cp "$SRC/icon/cam_ic_arrow_01_n.png" "$SRC/icon/cam_ic_arrow_02_n.png" "$SRC/icon/cam_ic_error.png" \
   "$SRC/icon/cam_ic_slider_divider_n.png" "$SRC/bg/cam_bg_img_setting.png" \
   "$SRC/bg/cam_bg_open_btn.9.png" "$SRC/bg/cam_bg_slider_bar_n.9.png" "$SRC/bg/cam_bg_slider_bg_bar_n.9.png" "$OUT/"
echo "$(ls "$OUT" | wc -l | tr -d ' ') files in $OUT"
