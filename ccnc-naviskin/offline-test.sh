#!/bin/bash
# Offline checks of the navigation skin: dev.ccnc.naviskin.Skin on the stock apks, dev.ccnc.naviskin.Npkg on synthetic
# image packs (and the unit's own with CCNC_NAVI_BIN), and the map-skin boot service. Host only; changes nothing.
# Needs HKMC_NaviPopupService.apk and HKMC_Navi_ExSL.apk of a unit (not in the public repository: firmware belongs to
# Hyundai) in $CCNC_STOCK (default: ../offline/unit/system/app/app next to this repository); without them it skips.
set -uo pipefail
cd "$(dirname "$0")"
G=$(cd .. && pwd)
STOCK=${CCNC_STOCK:-$G/../offline/unit/system/app/app}
C=${CCNC_NAVISKIN_CLASSES:-build/host}
ART=build/art
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
ok() { echo "PASS naviskin: $1"; }
bad() { echo "FAIL naviskin: $1"; fail=1; }
skin() { java -cp "$C" dev.ccnc.naviskin.Skin "$@" >"$T/log" 2>&1; echo $?; }
md5f() { python3 -c "import hashlib,sys;print(hashlib.md5(open(sys.argv[1],'rb').read()).hexdigest())" "$1"; }
[ -f "$ART/popup.list" ] || { echo "naviskin: no $ART (run build.sh)"; exit 1; }
for t in popup:HKMC_NaviPopupService navi:HKMC_Navi_ExSL; do
    k=${t%%:*}; a=$STOCK/${t#*:}.apk
    [ -f "$a" ] || { echo "SKIP naviskin: $a not found (set CCNC_STOCK)"; continue; }
    want=$(grep -vc '^#' "$ART/$k.list")
    # 1. stock in: every group fits (250818), all images replaced
    [ "$(skin "$ART/$k.list" "$a" "$T/$k.apk")" = 0 ] && grep -q "^$want images" "$T/log" && ok "$k: $want images" || bad "$k: $(cat "$T/log")"
    # 2. same input, same bytes (LivePatch caches by content)
    skin "$ART/$k.list" "$a" "$T/$k.2" >/dev/null
    [ "$(md5f "$T/$k.apk")" = "$(md5f "$T/$k.2")" ] && ok "$k: deterministic" || bad "$k: output differs between runs"
    # 3. manifest, resources.arsc, META-INF and classes untouched; only listed entries changed
    python3 - "$a" "$T/$k.apk" "$ART/$k.list" >"$T/cmp" 2>&1 <<'PY' && ok "$k: only listed entries changed" || bad "$k: $(cat "$T/cmp")"
import sys, zipfile
s, o = zipfile.ZipFile(sys.argv[1]), zipfile.ZipFile(sys.argv[2])
listed = {l.split()[1] for l in open(sys.argv[3]) if l.strip() and not l.startswith('#')}
assert s.namelist() == o.namelist(), "entry list differs"
for n in s.namelist():
    same = s.read(n) == o.read(n)
    assert same != (n in listed), n + (" unchanged" if same else " changed")
PY
    # 4. our output again: already ccNC's (10), nothing written
    [ "$(skin "$ART/$k.list" "$T/$k.apk" "$T/$k.3")" = 10 ] && [ ! -e "$T/$k.3" ] && ok "$k: re-run exits 10" || bad "$k: re-run"
done
# 5. wrong apk: no group fits (10), nothing written
a=$STOCK/HKMC_Navi_ExSL.apk
if [ -f "$a" ]; then
    [ "$(skin "$ART/popup.list" "$a" "$T/x")" = 10 ] && [ ! -e "$T/x" ] && ok "popup art refuses the navi apk (10)" || bad "wrong apk"
    # 6. a group with one changed stock entry is left stock, the others still go in
    python3 - "$STOCK/HKMC_NaviPopupService.apk" "$T/mod.apk" <<'PY'
import sys, zipfile
s = zipfile.ZipFile(sys.argv[1]); o = zipfile.ZipFile(sys.argv[2], 'w')
for i in s.infolist():
    d = s.read(i.filename)
    if i.filename == 'res/drawable/co_pop_btn_push.9.png': d = s.read('res/drawable/co_pop_icon_q.png')
    o.writestr(i, d)
o.close()
PY
    [ "$(skin "$ART/popup.list" "$T/mod.apk" "$T/m.apk")" = 0 ] && grep -q "left stock: buttons" "$T/log" && ok "a changed group is left stock" || bad "partial: $(cat "$T/log")"
    # 7. a truncated apk is a tool error (2)
    python3 -c "import sys;d=open(sys.argv[1],'rb').read();open(sys.argv[2],'wb').write(d[:len(d)//2])" "$a" "$T/trunc.apk"
    [ "$(skin "$ART/navi.list" "$T/trunc.apk" "$T/x")" = 2 ] && [ ! -e "$T/x" ] && ok "truncated input exits 2" || bad "truncated: $(cat "$T/log")"
fi
# ---- the map skin (dev.ccnc.naviskin.Npkg) on synthetic packs (test/mkpack.py), and on the unit's packs when
# $CCNC_NAVI_BIN holds oem_std5_*.npkg copies (map storage, BIN/G45; not in the repository either)
npkg() { java -cp "$C" dev.ccnc.naviskin.Npkg "$@" >"$T/log" 2>/dev/null; echo $?; }
python3 -I test/mkpack.py "$T/p.npkg"
[ "$(npkg skin "$T/p.npkg" "$T/p.out")" = 0 ] && grep -q "^3 of 4 images" "$T/log" && [ ! -e "$T/p.out.tmp" ] && ok "npkg: button redrawn, chrome recoloured, sign and glyph button kept" || bad "npkg: $(cat "$T/log")"
npkg skin "$T/p.npkg" "$T/p.2" >/dev/null
cmp -s "$T/p.out" "$T/p.2" && ok "npkg: deterministic" || bad "npkg: output differs between runs"
python3 -I - "$T/p.npkg" "$T/p.out" >"$T/cmp" 2>&1 <<'PY' && ok "npkg: tables, scenes, stretch data and the sign unchanged; shapes as designed" || bad "npkg: $(cat "$T/cmp")"
import struct, sys
a, b = open(sys.argv[1], 'rb').read(), open(sys.argv[2], 'rb').read()
le = lambda d, o: struct.unpack_from('<I', d, o)[0]
n = le(a, 56 + 28)
assert a[:32] == b[:32] and le(a, 32) == le(b, 32), "header"
assert a[56:56 + 32 + 24 * n] == b[56:56 + 32 + 24 * n], "keys"
ra, rb = le(a, 40), le(b, 40)
assert a[56 + ra:] == b[56 + rb:], "scenes"
assert le(b, 48) == 56 + rb and len(b) == 56 + rb + le(b, 52), "block offsets"
rec = lambda d, k: (le(d, 56 + 32 + 24 * n + 12 * k + 4), le(d, 56 + 32 + 24 * n + 12 * k + 8))
img = lambda d, k: d[56 + rec(d, k)[0]: 56 + sum(rec(d, k))]
assert img(a, 1) == img(b, 1), "sign changed"
assert img(a, 0)[:8] == img(b, 0)[:8] and img(a, 0)[12:28] == img(b, 0)[12:28], "button header / stretch data"
assert img(a, 0) != img(b, 0) and img(a, 2) != img(b, 2), "chrome not recoloured"
import zlib
px = lambda d, k: zlib.decompress(img(d, k)[len(img(d, k)) - struct.unpack_from('<I', img(d, k), 8)[0]:])
p0, q0 = px(a, 0), px(b, 0)
assert q0[3] == 0 and p0[3] == 0x30, "button shadow not cleared"                # corner: stock shadow, ccNC none
m = (10 * 40 + 20) * 4
assert q0[m:m + 3] != p0[m:m + 3] and q0[m + 2] > q0[m], "button not on the ccNC slate"
p3, q3 = px(a, 3), px(b, 3)
assert q3[3] == 0x30, "a button with a glyph was redrawn"                       # only recoloured: shape kept
PY
[ "$(npkg check "$T/p.out")" = 0 ] && ok "npkg: output checks" || bad "npkg check: $(cat "$T/log")"
for k in nochrome badzlib; do
    python3 -I test/mkpack.py "$T/$k.npkg" $k
    [ "$(npkg skin "$T/$k.npkg" "$T/$k.out")" = 10 ] && [ ! -e "$T/$k.out" ] && [ ! -e "$T/$k.out.tmp" ] && ok "npkg: $k exits 10, nothing written" || bad "npkg $k: $(cat "$T/log")"
done
python3 -c "import sys;d=open(sys.argv[1],'rb').read();open(sys.argv[2],'wb').write(d[:len(d)-9])" "$T/p.npkg" "$T/short.npkg"
[ "$(npkg skin "$T/short.npkg" "$T/s.out")" = 10 ] && [ ! -e "$T/s.out" ] && ok "npkg: truncated pack exits 10" || bad "npkg truncated: $(cat "$T/log")"
[ "$(npkg skin test/mkpack.py "$T/s.out")" = 10 ] && [ ! -e "$T/s.out" ] && ok "npkg: not a pack exits 10" || bad "npkg not a pack: $(cat "$T/log")"
for f in "${CCNC_NAVI_BIN:-/nonexistent}"/oem_std5_*.npkg; do
    [ -f "$f" ] || { echo "SKIP naviskin: no unit packs (set CCNC_NAVI_BIN)"; break; }
    b=${f##*/}
    [ "$(npkg skin "$f" "$T/u.npkg")" = 0 ] && [ "$(npkg check "$T/u.npkg")" = 0 ] && ok "npkg: $b ($(head -c 40 "$T/log"))" || bad "npkg $b: $(cat "$T/log")"
    npkg skin "$f" "$T/u.2" >/dev/null; cmp -s "$T/u.npkg" "$T/u.2" && ok "npkg: $b deterministic" || bad "npkg $b: differs between runs"
    rm -f "$T/u.npkg" "$T/u.2"
done
# ---- the boot service that builds and mounts it (fake root, shims)
test/navimap-test.sh "$C" || fail=1
exit $fail
