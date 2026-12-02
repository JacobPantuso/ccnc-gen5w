#!/bin/bash
# Offline checks of the navigation skin (dev.ccnc.naviskin.Skin) on the stock apks. Host only; changes nothing.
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
exit $fail
