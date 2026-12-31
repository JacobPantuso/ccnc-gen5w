#!/bin/bash
# Offline checks of the patch tool (DexPatch) and its LivePatch wrapper (lp-ccnc). Host only; changes nothing.
# Needs the CEEV.CAN 250818 stock files, which aren't in the public repository (firmware belongs to Hyundai): put them
# under $CCNC_STOCK (default: this tree's ccnc-volume/files, ccnc-sideosd/files, ccnc-climatebtn/files); without them
# the file tests are skipped. $CCNC_UNIT (default ../offline/unit, next to this repository) adds a scan of every app and framework odex.
set -uo pipefail
cd "$(dirname "$0")"
G=$(cd ../.. && pwd)
VOL=${CCNC_STOCK:-$G/ccnc-volume/files}/automotive-service.stock.odex
RSH=${CCNC_STOCK:-$G/ccnc-sideosd/files}/RightScreenHome.stock.odex
CLI=${CCNC_STOCK:-$G/ccnc-climatebtn/files}/HKMC_Climate.stock.odex
UNIT=${CCNC_UNIT:-$G/../offline/unit/system}   # a unit image kept next to this repository
# Outputs on 250818: volume and climate have run on the car (ccnc.gen5w 2.0.2); sideosd adds the right-screen AV off view skip (2.0.3)
# and the CarPlay / Android Auto AV off popup skip (2.1.2.1). Those bytes (aa5a9707b0a9045ffdcff874c474fbee) ran on a car on 2026-12-27; the drive mode popup hand-over (2.1.2.2) hasn't yet; 2.0.3 - 2.1.2.1 test builds ran 3d2a5482c8beda0f39af8f0f1065d237.
GOLD_VOL=601edc082cfe33c541e6f1dac452cef3 GOLD_RSH=56180d40a7613c77389b6b5640c386fe GOLD_CLI=ceb68dcc555cfe2aa7c8e0bc32870e90   # climate with the seat key as a broadcast: not on a car yet
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
J="java -cp ${CCNC_LP_CLASSES:-out/classes} ccnc.lp.DexPatch"   # CCNC_LP_CLASSES: classes compiled elsewhere (checks without a build)
fail=0
ok() { echo "PASS $1"; }
bad() { echo "FAIL $1"; fail=1; }
skip() { echo "SKIP $1"; }
run() { $J "$@" >"$T/log" 2>&1; echo $?; }
md5f() { python3 -c "import hashlib,sys;print(hashlib.md5(open(sys.argv[1],'rb').read()).hexdigest())" "$1" 2>/dev/null; }

if [ -f "$VOL" ] && [ -f "$RSH" ] && [ -f "$CLI" ]; then
  # 1. each mode on its stock file: the exact bytes that run on the car; a second run exits 10 and writes nothing
  for m in "volume $VOL $GOLD_VOL" "sideosd $RSH $GOLD_RSH" "climate $CLI $GOLD_CLI"; do
    set -- $m
    [ "$(run $1 $2 $T/$1.odex)" = 0 ] && [ "$(md5f $T/$1.odex)" = $3 ] && ok "$1 output = on-car bytes" || bad "$1 output"
    [ "$(run $1 $T/$1.odex $T/$1.2)" = 10 ] && [ ! -e $T/$1.2 ] && ok "$1 re-run exits 10" || bad "$1 re-run"
  done
  [ "$(run climate $CLI $T/c.odex)" = 0 ] && [ "$(grep -c -- '-> implicit' $T/log)" = 2 ] && grep -q "seat key -> broadcast" $T/log && ok "climate rewrites both launch sites" || bad "climate sites"
  # 1a. sideosd on the file 2.0.3 left on cars (the same patch without the CarPlay popup call, rebuilt here from the new
  # output by putting that one call back): upgraded to the same bytes
  python3 - "$RSH" $T/sideosd.odex $T/rsh203.odex <<'PY'
import sys, struct, zlib, hashlib
a, b = [bytearray(open(f, 'rb').read()) for f in sys.argv[1:3]]
i = 0x7a08c
# and the drive mode popup's log line, 86 units, back as in stock
j = next(k for k in range(0, len(a) - 172, 2) if a[k:k+172] != b[k:k+172] and a[k:k+2] == b'\x1a\x00' and b[k:k+2] == b'\xf2\x60')
b[j:j+172] = a[j:j+172]
assert a[i-4:i] == b'\x13\x00\xb8\x0b' and b[i:i+6] == bytes(6)   # const/16 v0, 3000; then the call
b[i:i+6] = a[i:i+6]
o, n = struct.unpack('<II', b[8:16])
b[o+8:o+12] = struct.pack('<I', zlib.adler32(bytes(b[o+12:o+n])) & 0xffffffff)
open(sys.argv[3], 'wb').write(b)
PY
  [ "$(md5f $T/rsh203.odex)" = 3d2a5482c8beda0f39af8f0f1065d237 ] && [ "$(run sideosd $T/rsh203.odex $T/rshup.odex)" = 0 ] && [ "$(md5f $T/rshup.odex)" = $GOLD_RSH ] \
    && ok "sideosd upgrades 2.0.3's output to the same bytes" || bad "sideosd upgrade from 2.0.3 ($(cat $T/log))"
  # 1a1. the drive mode popup's hand-over ends the method: its goto leads to iput, goto/16, return-void (never back up to itself)
  python3 - "$RSH" $T/sideosd.odex <<'PY' && ok "sideosd drive mode hand-over returns" || bad "sideosd drive mode hand-over doesn't return"
import sys, struct
a, b = [open(f, 'rb').read() for f in sys.argv[1:3]]
j = next(k for k in range(0, len(a) - 172, 2) if a[k:k+172] != b[k:k+172] and a[k:k+2] == b'\x1a\x00' and b[k:k+2] == b'\xf2\x60')
u = lambda i: struct.unpack_from('<H', b, j + 2 * i)[0]
s = lambda i: struct.unpack_from('<h', b, j + 2 * i)[0]
g = next(i for i in range(30, 86) if u(i) & 0xff == 0x28 and u(i - 3) == 0x206e)   # the goto after sendBroadcast
t = g + (u(g) >> 8)
sys.exit(not (t > 86 and u(t) == 0x62f5 and u(t + 2) == 0x0029 and u(t + 2 + s(t + 3)) == 0x000e))
PY
  # 1a2. the same from 2.1.2.1's output (everything but the drive mode popup)
  python3 - "$RSH" $T/sideosd.odex $T/rsh2121.odex <<'PY'
import sys, struct, zlib
a, b = [bytearray(open(f, 'rb').read()) for f in sys.argv[1:3]]
j = next(k for k in range(0, len(a) - 172, 2) if a[k:k+172] != b[k:k+172] and a[k:k+2] == b'\x1a\x00' and b[k:k+2] == b'\xf2\x60')
b[j:j+172] = a[j:j+172]
o, n = struct.unpack('<II', b[8:16])
b[o+8:o+12] = struct.pack('<I', zlib.adler32(bytes(b[o+12:o+n])) & 0xffffffff)
open(sys.argv[3], 'wb').write(b)
PY
  [ "$(md5f $T/rsh2121.odex)" = aa5a9707b0a9045ffdcff874c474fbee ] && [ "$(run sideosd $T/rsh2121.odex $T/rshup.odex)" = 0 ] && [ "$(md5f $T/rshup.odex)" = $GOLD_RSH ] \
    && ok "sideosd upgrades 2.1.2.1's output to the same bytes" || bad "sideosd upgrade from 2.1.2.1 ($(cat $T/log))"
  # 2. wrong file for the mode: exit 1 (doesn't fit), nothing written
  [ "$(run volume $RSH $T/x)" = 1 ] && [ ! -e $T/x ] && ok "volume refuses RightScreenHome (1)" || bad "volume wrong file"
  [ "$(run climate $VOL $T/x)" = 1 ] && [ ! -e $T/x ] && ok "climate refuses automotive-service (1)" || bad "climate wrong file"
  [ "$(run sideosd $CLI $T/x)" = 1 ] && [ ! -e $T/x ] && ok "sideosd refuses HKMC_Climate (1)" || bad "sideosd wrong file"
  # 3. a truncated file is a tool error (3), not "doesn't fit"
  python3 -c "import sys;d=open(sys.argv[1],'rb').read();open(sys.argv[2],'wb').write(d[:len(d)//2])" "$VOL" $T/trunc.odex
  [ "$(run volume $T/trunc.odex $T/x)" = 3 ] && [ ! -e $T/x ] && ok "truncated input exits 3" || bad "truncated input ($(cat $T/log))"
  # 1b. avoff (the volume step turned off in Setup, side popups on): only handleAvOff's call goes, the strip stays;
  # volume on top of it gives exactly the on-car volume bytes
  [ "$(run avoff $VOL $T/avoff.odex)" = 0 ] && [ "$(run avoff $T/avoff.odex $T/x)" = 10 ] && [ ! -e $T/x ] && ok "avoff output, re-run exits 10" || bad "avoff ($(cat $T/log))"
  [ "$(run check volume $T/avoff.odex)" = 0 ] && ok "avoff leaves the volume strip stock" || bad "avoff touched the strip"
  [ "$(run volume $T/avoff.odex $T/av-vol.odex)" = 0 ] && [ "$(md5f $T/av-vol.odex)" = $GOLD_VOL ] && ok "volume on avoff's output = on-car bytes" || bad "volume after avoff"
  [ "$(run avoff $RSH $T/x)" = 1 ] && [ ! -e $T/x ] && ok "avoff refuses RightScreenHome (1)" || bad "avoff wrong file"
else
  skip "stock odex files not found (set CCNC_STOCK): file tests"
fi

# 3a. usbfiles (the USB Music app's "No supported files" dialog), on CEEV.CAN 250818's file. GOLD_USB has NOT run on a car yet.
USB=$UNIT/app/app/HKMC_USBMusic.odex STOCK_USB=50ec95c501653d54376b024d5c4b1220 GOLD_USB=a161675a79d8e71bdf5712d92e1895ca
if [ -f "$USB" ] && [ "$(md5f "$USB")" = $STOCK_USB ]; then
  [ "$(run usbfiles "$USB" $T/usb.odex)" = 0 ] && [ "$(md5f $T/usb.odex)" = $GOLD_USB ] && ok "usbfiles output = expected bytes" || bad "usbfiles output ($(cat $T/log))"
  [ "$(run usbfiles $T/usb.odex $T/usb.2)" = 10 ] && [ ! -e $T/usb.2 ] && ok "usbfiles re-run exits 10" || bad "usbfiles re-run"
else
  skip "HKMC_USBMusic.odex of 250818 not found: usbfiles tests"
fi

# 3a5. sideosd's drive mode hand-over on other firmware ($CCNC_RSH_VARIANTS = their RightScreenHome.odex): it fits, and its
# goto leads over the popup's flag writes (one to V014, two from V015) to return-void
for f in ${CCNC_RSH_VARIANTS:-}; do
  n=$(basename "$(dirname "$f")")
  [ "$(run check handover "$f")" = 0 ] && [ "$(run sideosd "$f" $T/rv.odex)" = 0 ] && [ "$(run check handover $T/rv.odex)" = 10 ] && [ "$(run sideosd $T/rv.odex $T/rv.2)" = 10 ] \
    && python3 - "$f" $T/rv.odex <<'PY' && ok "drive mode hand-over fits $n and returns" || bad "drive mode hand-over on $n ($(tail -1 $T/log))"
import sys, struct
a, b = [open(f, 'rb').read() for f in sys.argv[1:3]]
j = next(k for k in range(0, len(a) - 172, 2) if a[k:k+172] != b[k:k+172] and a[k:k+2] == b'\x1a\x00' and b[k:k+2] == b'\xf2\x60')
u = lambda i: struct.unpack_from('<H', b, j + 2 * i)[0]
s = lambda i: struct.unpack_from('<h', b, j + 2 * i)[0]
g = next(i for i in range(30, 86) if u(i) & 0xff == 0x28 and u(i - 3) == 0x206e)
t = g + (u(g) >> 8); k = t
while u(k) == 0x62f5: k += 2
sys.exit(not (t == 95 and k > t and u(91) == 10 + k - t and u(k) == 0x0029 and u(k + s(k + 1)) == 0x000e))
PY
  rm -f $T/rv.odex $T/rv.2
done

# 3a4. drivemode (the vehicle settings app's drive mode popup on every screen), on CEEV.CAN 250818's HKMC_VehicleSetting.odex:
# two code units plus the dex checksum. GOLD_DM has NOT run on a car yet. $CCNC_VSET_VARIANTS = the file from other builds.
VS=${CCNC_VSET:-$HOME/Documents/GEN5W/nemesis-dev/inputs/offline-unit/system/app/app/HKMC_VehicleSetting.odex}
STOCK_DM=a78b11b09dd1c770729b0992c44befca GOLD_DM=14f899ed174726711bfa10f009978e35 GOLD_DA=124ebebe937a442e9bb5326026f749db
if [ -f "$VS" ] && [ "$(md5f "$VS")" = $STOCK_DM ]; then
  [ "$(run drivemode "$VS" $T/dm.odex)" = 0 ] && [ "$(md5f $T/dm.odex)" = $GOLD_DM ] && ok "drivemode output = expected bytes" || bad "drivemode output ($(cat $T/log))"
  [ "$(run drivemode $T/dm.odex $T/dm.2)" = 10 ] && [ ! -e $T/dm.2 ] && ok "drivemode re-run exits 10" || bad "drivemode re-run"
  python3 - "$VS" $T/dm.odex <<'PY' && ok "drivemode changes two instructions and the checksum" || bad "drivemode diff"
import sys
a, b = [open(f, 'rb').read() for f in sys.argv[1:3]]
d = [i for i in range(len(a)) if a[i] != b[i] and not 48 <= i < 52]
u = sorted(set(i & ~1 for i in d))
sys.exit(not (len(a) == len(b) and len(u) == 2 and all(a[i] == 0x0a and b[i] == 0x12 and b[i+1] == a[i+1] | 0x10 for i in u)))
PY
  [ -f "$RSH" ] && { [ "$(run drivemode "$RSH" $T/x)" = 1 ] && [ ! -e $T/x ] && ok "drivemode refuses RightScreenHome (1)" || bad "drivemode wrong file"; }
  for f in ${CCNC_VSET_VARIANTS:-$HOME/Documents/GEN5W/car-data/stock-firmware/*/app/HKMC_VehicleSetting.odex}; do
    [ -f "$f" ] || continue
    [ "$(run drivemode "$f" $T/dmv)" = 0 ] && [ "$(run check drivemode $T/dmv)" = 10 ] && ok "drivemode fits $(basename "$(dirname "$(dirname "$f")")")" || bad "drivemode on $f ($(tail -1 $T/log))"
    rm -f $T/dmv
    [ "$(run drivealert "$f" $T/dmv)" = 0 ] && grep -q "whatever the car's own" $T/log && [ "$(run check drivealert $T/dmv)" = 10 ] && ok "drivealert fits $(basename "$(dirname "$(dirname "$f")")")" || bad "drivealert on $f ($(tail -1 $T/log))"
    rm -f $T/dmv
  done
  # drivealert: drivemode and one jump more; on drivemode's output it adds the jump
  [ "$(run drivealert "$VS" $T/da.odex)" = 0 ] && [ "$(md5f $T/da.odex)" = $GOLD_DA ] && ok "drivealert output = expected bytes" || bad "drivealert output ($(cat $T/log))"
  [ "$(run drivealert $T/da.odex $T/da.2)" = 10 ] && [ ! -e $T/da.2 ] && ok "drivealert re-run exits 10" || bad "drivealert re-run"
  [ "$(run drivealert $T/dm.odex $T/da.2)" = 0 ] && [ "$(md5f $T/da.2)" = $GOLD_DA ] && ok "drivealert on drivemode's output = the same bytes" || bad "drivealert upgrade"
else
  skip "HKMC_VehicleSetting.odex of 250818 not found: drivemode tests"
fi

# 3a2. callpopup (the stock incoming-call popup under ccNC's call screen: window type 2008 -> 2002), on CEEV.CAN 250818's
# HKMC_BtPhoneContacts.odex: one byte of code plus the dex checksum. GOLD_CP has NOT run on a car yet.
# $CCNC_BTPHONE_VARIANTS = more of these files from other Gen5W builds (not in the repository: Hyundai firmware).
BT=${CCNC_BTPHONE:-$HOME/Documents/GEN5W/car-data/sessions/2026-12-06-call/pull/HKMC_BtPhoneContacts.odex}
STOCK_CP=986e4cbee2657391119a10f7909a1659 GOLD_CP=a16a67b3f21db2c028c437e5163de0ad
if [ -f "$BT" ] && [ "$(md5f "$BT")" = $STOCK_CP ]; then
  [ "$(run callpopup "$BT" $T/cp.odex)" = 0 ] && [ "$(md5f $T/cp.odex)" = $GOLD_CP ] && ok "callpopup output = expected bytes" || bad "callpopup output ($(cat $T/log))"
  [ "$(run callpopup $T/cp.odex $T/cp.2)" = 10 ] && [ ! -e $T/cp.2 ] && ok "callpopup re-run exits 10" || bad "callpopup re-run"
  [ "$(cmp -l "$BT" $T/cp.odex | wc -l | tr -d ' ')" -le 5 ] && ok "callpopup changes one byte and the checksum" || bad "callpopup diff size"
  [ -f "$USB" ] && { [ "$(run callpopup "$USB" $T/x)" = 1 ] && [ ! -e $T/x ] && ok "callpopup refuses HKMC_USBMusic (1)" || bad "callpopup wrong file"; }
  for f in ${CCNC_BTPHONE_VARIANTS:-$HOME/Documents/GEN5W/car-data/stock-firmware/*/app/HKMC_BtPhoneContacts.odex}; do
    [ -f "$f" ] || continue
    [ "$(run callpopup "$f" $T/cpv)" = 0 ] && [ "$(run check callpopup $T/cpv)" = 10 ] && [ "$(cmp -l "$f" $T/cpv | wc -l | tr -d ' ')" -le 5 ] \
      && ok "callpopup fits $(basename "$(dirname "$(dirname "$f")")")" || bad "callpopup on $f ($(tail -1 $T/log))"
    rm -f $T/cpv
  done
else
  skip "HKMC_BtPhoneContacts.odex of 250818 not found: callpopup tests"
fi

# 3a3. navimap (the stock navigation's widget map with ccNC Home in front), on CEEV.CAN 250818's HKMC_Navi_ExSL.odex: seven
# code units plus the dex checksum. GOLD_NM has NOT run on a car yet. $CCNC_NAVI_VARIANTS = the file from other builds.
NAV=${CCNC_NAVI:-$HOME/Documents/GEN5W/nemesis-dev/inputs/offline-unit/system/app/app/HKMC_Navi_ExSL.odex}
STOCK_NM=fe8bc4d3f88f450f5fd1b52a60a602bc GOLD_NM=c3e4c971608a4e110beb6cd56c81fd45
if [ -f "$NAV" ] && [ "$(md5f "$NAV")" = $STOCK_NM ]; then
  [ "$(run navimap "$NAV" $T/nm.odex)" = 0 ] && [ "$(md5f $T/nm.odex)" = $GOLD_NM ] && ok "navimap output = expected bytes" || bad "navimap output ($(cat $T/log))"
  [ "$(run navimap $T/nm.odex $T/nm.2)" = 10 ] && [ ! -e $T/nm.2 ] && ok "navimap re-run exits 10" || bad "navimap re-run"
  for f in ${CCNC_NAVI_VARIANTS:-$HOME/Documents/GEN5W/car-data/stock-firmware/*/app/HKMC_Navi_ExSL.odex}; do
    [ -f "$f" ] || continue
    [ "$(run navimap "$f" $T/nmv)" = 0 ] && [ "$(run check navimap $T/nmv)" = 10 ] && [ "$(cmp -l "$f" $T/nmv | wc -l | tr -d ' ')" -le 20 ] \
      && ok "navimap fits $(basename "$(dirname "$(dirname "$f")")")" || bad "navimap on $f ($(tail -1 $T/log))"
    rm -f $T/nmv
  done
else
  skip "HKMC_Navi_ExSL.odex of 250818 not found: navimap tests"
fi

# 3b. voicekey (the stock voice app stops answering the steering wheel voice button), on CEEV.CAN 250818's
# HKMC_VoiceHandler.odex: only the key handler's sparse-switch payload changes (0x108 out, 0x7fff0108 last, same target),
# plus the dex checksum. GOLD_VK has NOT run on a car yet.
VH=$UNIT/app/app/HKMC_VoiceHandler.odex STOCK_VK=d72d368135041892e55c5b0bb8b951d3 GOLD_VK=cd52f036fd1fbe31cffcd39e05aba625
if [ -f "$VH" ] && [ "$(md5f "$VH")" = $STOCK_VK ]; then
  [ "$(run voicekey "$VH" $T/vk.odex)" = 0 ] && [ "$(md5f $T/vk.odex)" = $GOLD_VK ] && ok "voicekey output = expected bytes" || bad "voicekey output ($(cat $T/log))"
  [ "$(run voicekey $T/vk.odex $T/vk.2)" = 10 ] && [ ! -e $T/vk.2 ] && ok "voicekey re-run exits 10" || bad "voicekey re-run"
  [ "$(run check voicekey "$VH")" = 0 ] && ok "voicekey: stock voice app is patchable" || bad "voicekey check"
  [ -f "$USB" ] && { [ "$(run voicekey "$USB" $T/x)" = 1 ] && [ ! -e $T/x ] && ok "voicekey refuses HKMC_USBMusic (1)" || bad "voicekey wrong file"; }
  [ "$(cmp -l "$VH" $T/vk.odex | wc -l | tr -d ' ')" -le 24 ] && ok "voicekey changes only a few bytes" || bad "voicekey diff size"
else
  skip "HKMC_VoiceHandler.odex of 250818 not found: voicekey tests"
fi

# 3b2. camview (the stock surround-view screen handed to ccNC Camera: P, and R / D while it is in front), on CEEV.CAN
# 250818's HKMC_RearCamera.odex: AvmMode.aI, its UI handler's case 36 and x.onGearPStatus change; since revision 17 also
# RearMode (rear-camera-only cars): du(), its UI handler's cases 0 and 44 and case 13's mView check; plus the dex checksum.
# GOLD_CV (revision 17) has NOT run on a car yet. GOLD_CV_AVM: the same with RearMode left stock (revision 17's AvmMode
# part alone: case 36 tolerates a short cover). $CCNC_CAMVIEW_REV16: optional, revision 16's output of this file (the
# bytes on the owner's car, md5 REV16_CV), to prove the upgrade from it.
RC=$UNIT/app/app/HKMC_RearCamera.odex STOCK_CV=aeb0294492f0920f8b9221236a76e7bc GOLD_CV=1b52f2c331b68a9d861e2124cd36cf95
GOLD_CV_AVM=fe07d69e7a7b1905a0ee07865134838b REV16_CV=c6e0ec0c32dc30df574a8fd61bfe7c3a
runrm0() { java -Dccnc.lp.camview.rearmode=false -cp ${CCNC_LP_CLASSES:-out/classes} ccnc.lp.DexPatch "$@" >"$T/log" 2>&1; echo $?; }
if [ -f "$RC" ] && [ "$(md5f "$RC")" = $STOCK_CV ]; then
  [ "$(run camview "$RC" $T/cv.odex)" = 0 ] && [ "$(md5f $T/cv.odex)" = $GOLD_CV ] && ok "camview output = expected bytes" || bad "camview output ($(cat $T/log))"
  [ "$(run camview $T/cv.odex $T/cv.2)" = 10 ] && [ ! -e $T/cv.2 ] && ok "camview re-run exits 10" || bad "camview re-run"
  [ "$(run check camview "$RC")" = 0 ] && ok "camview: stock camera app is patchable" || bad "camview check"
  [ -f "$VH" ] && { [ "$(run camview "$VH" $T/x)" = 1 ] && [ ! -e $T/x ] && ok "camview refuses HKMC_VoiceHandler (1)" || bad "camview wrong file"; }
  [ "$(cmp -l "$RC" $T/cv.odex | wc -l | tr -d ' ')" -le 640 ] && ok "camview changes only the seven places" || bad "camview diff size"
  [ "$(runrm0 camview "$RC" $T/cva.odex)" = 0 ] && [ "$(md5f $T/cva.odex)" = $GOLD_CV_AVM ] && ok "camview, RearMode off: AvmMode part alone, expected bytes" || bad "camview RearMode off ($(cat $T/log))"
  [ "$(run camview $T/cva.odex $T/cvu.odex)" = 0 ] && [ "$(md5f $T/cvu.odex)" = $GOLD_CV ] && ok "camview adds RearMode to its RearMode-off output: the same bytes" || bad "camview RearMode-off upgrade ($(cat $T/log))"
  R16=${CCNC_CAMVIEW_REV16:-}
  if [ -n "$R16" ] && [ -f "$R16" ] && [ "$(md5f "$R16")" = $REV16_CV ]; then
    [ "$(run camview "$R16" $T/cv16.odex)" = 0 ] && [ "$(md5f $T/cv16.odex)" = $GOLD_CV ] && grep -q "revision 16 found" $T/log \
      && ok "camview upgrades revision 16's output (the owner's car) to the same bytes" || bad "camview upgrade from 16 ($(cat $T/log))"
  else skip "CCNC_CAMVIEW_REV16 not set: upgrade from revision 16"; fi
else
  skip "HKMC_RearCamera.odex of 250818 not found: camview tests"
fi

# 3b3. camview on other firmware: $CCNC_CAMVIEW_VARIANTS = a folder of HKMC_RearCamera.odex files from other Gen5W builds
# (not in the repository: Hyundai firmware). Each must fit by name, and write output that re-reads as done and touches
# only the places camview changes (RearMode may be left stock: counted).
if [ -n "${CCNC_CAMVIEW_VARIANTS:-}" ] && [ -d "$CCNC_CAMVIEW_VARIANTS" ]; then
  n=0; nb=0; nr=0
  for f in "$CCNC_CAMVIEW_VARIANTS"/*.odex; do
    [ -f "$f" ] || continue
    r1=$(run camview "$f" $T/cvv.odex); cp $T/log $T/log1
    if [ "$r1" = 0 ] && [ "$(run check camview $T/cvv.odex)" = 10 ] \
        && [ "$(cmp -l "$f" $T/cvv.odex | wc -l | tr -d ' ')" -le 640 ]; then n=$((n+1))
      grep -q "RearMode left stock" $T/log1 && nr=$((nr+1))
    else bad "camview on $(basename "$f") ($(tail -1 $T/log))"; nb=$((nb+1)); fi
    rm -f $T/cvv.odex
  done
  [ $n -gt 0 ] && [ $nb = 0 ] && ok "camview fits $n other-firmware files by name (RearMode left stock on $nr)"
else
  skip "CCNC_CAMVIEW_VARIANTS not set: camview on other firmware"
fi

# 3b4. camview on a rear-camera-only car's firmware: Kia USA V016.010.260903 (the 2023 Forte GT the RearMode part is
# written for). Not in the repository (Kia firmware): $CCNC_CAMVIEW_KIA, default the owner's local car-data copy.
# GOLD_CV_KIA has NOT run on a car yet.
KIA=${CCNC_CAMVIEW_KIA:-$HOME/Documents/GEN5W/car-data/kia-v016-rearcam/HKMC_RearCamera.odex}
STOCK_CV_KIA=71b90c40436879e40ea93d506a379500 GOLD_CV_KIA=13fe6b03d366dee5987e3041f102c123
if [ -f "$KIA" ] && [ "$(md5f "$KIA")" = $STOCK_CV_KIA ]; then
  [ "$(run camview "$KIA" $T/ck.odex)" = 0 ] && [ "$(md5f $T/ck.odex)" = $GOLD_CV_KIA ] && ! grep -q "RearMode left stock" $T/log \
    && ok "camview on Kia 260903: RearMode handed over, expected bytes" || bad "camview on Kia ($(cat $T/log))"
  [ "$(run camview $T/ck.odex $T/ck.2)" = 10 ] && [ ! -e $T/ck.2 ] && ok "camview on Kia: re-run exits 10" || bad "camview on Kia re-run"
  [ "$(runrm0 camview "$KIA" $T/cka.odex)" = 0 ] && [ "$(run camview $T/cka.odex $T/cku.odex)" = 0 ] && [ "$(md5f $T/cku.odex)" = $GOLD_CV_KIA ] \
    && ok "camview on Kia: RearMode added to the RearMode-off output = the same bytes" || bad "camview on Kia upgrade ($(cat $T/log))"
else
  skip "Kia 260903 HKMC_RearCamera.odex not found: camview RearMode tests"
fi

# 3c. lowbattery (the EV app's low-battery popup), on CEEV.CAN 250818's HKMC_TAppEV3.apk (a plain dex inside the APK), from
# the unit image or $CCNC_STOCK/HKMC_TAppEV3.stock.apk. GOLD_LB is the host's output (the unit's zlib may deflate
# classes.dex to other bytes; the checks below don't depend on that). It has NOT run on a car yet.
EV3=$UNIT/app/app/HKMC_TAppEV3.apk
[ -f "$EV3" ] || EV3=${CCNC_STOCK:-$G/private/ev3}/HKMC_TAppEV3.stock.apk
STOCK_LB=d28a9b9a7329a980de2e925c20ec3123 GOLD_LB=5cd83e0bb66518aa74e1dfbdd91c843c
if [ -f "$EV3" ] && [ "$(md5f "$EV3")" = $STOCK_LB ]; then
  [ "$(run check lowbattery "$EV3")" = 0 ] && ok "lowbattery: stock EV app is patchable" || bad "lowbattery check ($(cat $T/log))"
  [ "$(J="java -Xmx40m -cp ${CCNC_LP_CLASSES:-out/classes} ccnc.lp.DexPatch" run lowbattery "$EV3" $T/lb.apk)" = 0 ] && [ "$(md5f $T/lb.apk)" = $GOLD_LB ] && ok "lowbattery output = expected bytes, in a 40 MB heap" || bad "lowbattery output ($(cat $T/log))"
  [ "$(run lowbattery $T/lb.apk $T/lb.2)" = 10 ] && [ ! -e $T/lb.2 ] && ok "lowbattery re-run exits 10" || bad "lowbattery re-run"
  # every other entry byte-for-byte (local header and data); in classes.dex only the checksum and the three edits
  python3 - "$EV3" $T/lb.apk <<'PY2' && ok "lowbattery changes only classes.dex: checksum, the launch site and the CarPlay call" || bad "lowbattery apk diff"
import sys, zipfile, struct
fa = open(sys.argv[1], 'rb').read(); fb = open(sys.argv[2], 'rb').read()
A = zipfile.ZipFile(sys.argv[1]).infolist(); B = zipfile.ZipFile(sys.argv[2]).infolist()
assert [x.filename for x in A] == [x.filename for x in B]
def raw(f, i):
    o = i.header_offset; nl, xl = struct.unpack_from('<HH', f, o + 26); return f[o:o + 30 + nl + xl + i.compress_size]
for x, y in zip(A, B):
    if x.filename != 'classes.dex': assert raw(fa, x) == raw(fb, y), x.filename
    else: assert (x.compress_type, x.file_size, x.date_time) == (y.compress_type, y.file_size, y.date_time)
da = zipfile.ZipFile(sys.argv[1]).read('classes.dex'); db = zipfile.ZipFile(sys.argv[2]).read('classes.dex')
d = [i for i in range(len(da)) if da[i] != db[i]]
assert all(8 <= i < 12 for i in d if i < 112) and da[12:32] == db[12:32], d[:6]    # header: only adler32 redone, SHA-1 kept
body = [i for i in d if i >= 112]
assert 3 <= len(body) <= 18, [hex(i) for i in body]                               # the launch site and the CarPlay call
PY2
  if [ -f "$VOL" ]; then
    [ "$(run lowbattery "$VOL" $T/x)" = 1 ] && [ ! -e $T/x ] && ok "lowbattery refuses automotive-service (1)" || bad "lowbattery wrong file"
  fi
  python3 -c "import sys;d=open(sys.argv[1],'rb').read();open(sys.argv[2],'wb').write(d[:len(d)//2])" "$EV3" $T/trunc.apk
  [ "$(run lowbattery $T/trunc.apk $T/x)" = 3 ] && [ ! -e $T/x ] && ok "lowbattery: truncated apk exits 3" || bad "lowbattery truncated ($(cat $T/log))"
else
  skip "HKMC_TAppEV3.apk of 250818 not found: lowbattery tests"
fi

# 3c2. lowbattery on the stock app, whose code is in the .odex (invoke-virtual-quick). GOLD_LBO has NOT run on a car yet.
# $CCNC_EV3_ODEX_VARIANTS = the file from other builds.
EV3O=${CCNC_EV3_ODEX:-$G/private/ev3/HKMC_TAppEV3.stock.odex}
[ -f "$EV3O" ] || EV3O=$UNIT/app/app/HKMC_TAppEV3.odex
STOCK_LBO=53e013ff8a0d36631b35e1d9eb3c7e1c GOLD_LBO=c69a751a71556ad8a35b0c53e787a78c
if [ -f "$EV3O" ] && [ "$(md5f "$EV3O")" = $STOCK_LBO ]; then
  [ "$(run lowbattery "$EV3O" $T/lbo.odex)" = 0 ] && [ "$(md5f $T/lbo.odex)" = $GOLD_LBO ] && ok "lowbattery on the stock odex = expected bytes" || bad "lowbattery odex ($(cat $T/log))"
  [ "$(run lowbattery $T/lbo.odex $T/lbo.2)" = 10 ] && [ ! -e $T/lbo.2 ] && ok "lowbattery odex re-run exits 10" || bad "lowbattery odex re-run"
else
  skip "HKMC_TAppEV3.odex of 250818 not found: lowbattery odex tests"
fi
for f in ${CCNC_EV3_ODEX_VARIANTS:-$HOME/Documents/GEN5W/car-data/stock-firmware/*/app/HKMC_TAppEV3.odex}; do
  [ -f "$f" ] || continue
  [ "$(run lowbattery "$f" $T/lbv)" = 0 ] && [ "$(run check lowbattery $T/lbv)" = 10 ] && ok "lowbattery fits $(basename "$(dirname "$(dirname "$f")")")" || bad "lowbattery on $f ($(tail -1 $T/log))"
  rm -f $T/lbv
done

# 3b. consent (SystemUI's start-up profile screen): /system/priv-app/SystemUI.odex of CEEV.CAN 250818, from the unit
# image ($CCNC_UNIT) or $CCNC_STOCK/SystemUI.stock.odex. GOLD_CON is the tool's output on that file; it has NOT run on
# a car yet (private/systemui/DESIGN.txt has the on-car test plan). OLD_CON is the first version's output (2.0.7 test
# build): on the car it crashed SystemUI 12 s after start-up when the screen had already closed. PREV_CON is the 2.1
# version's output (what cars have now): its reveal showed the stock screen over the rear camera picture in R.
SUI=$UNIT/priv-app/priv-app/SystemUI.odex
[ -f "$SUI" ] || SUI=${CCNC_STOCK:-$G/private/systemui}/SystemUI.stock.odex
STOCK_CON=942ff036a190a058980fde2829a9e11c GOLD_CON=fa3cac9e06cf24a48ddfaa136311ba87 OLD_CON=786254847b9322f77fa4352297d4c6c4 PREV_CON=e536f115767bb979100295ce4863a5ac
if [ -f "$SUI" ] && [ "$(md5f "$SUI")" = $STOCK_CON ]; then
  [ "$(run check consent "$SUI")" = 0 ] && ok "consent: stock SystemUI is patchable" || bad "consent check ($(cat $T/log))"
  [ "$(run consent "$SUI" $T/con.odex)" = 0 ] && [ "$(md5f $T/con.odex)" = $GOLD_CON ] && ok "consent output = expected bytes" || bad "consent output ($(cat $T/log))"
  [ "$(run consent $T/con.odex $T/con.2)" = 10 ] && [ ! -e $T/con.2 ] && ok "consent re-run exits 10" || bad "consent re-run"
  # exactly these bytes change (file offsets): the dex adler32, the window type, message 1's log line -> the gate,
  # the HIDE_CONSENT_SCREEN branch, init's two log lines (root view invisible; the reveal timer), message 1's end and
  # message 2's log line -> the reveal stub, message 9's log line -> the camera wait, the switch's default, and three
  # switch targets. Everything else, the size included, is stock.
  python3 - "$SUI" $T/con.odex <<'PY' && ok "consent changes only the expected bytes" || bad "consent byte diff"
import sys
a = open(sys.argv[1], 'rb').read(); b = open(sys.argv[2], 'rb').read()
assert len(a) == len(b)
d = [i for i in range(len(a)) if a[i] != b[i]]
room = [i for i in range(0x35c12, 0x35c46) if a[i] != b[i]]        # message 9's log line (its content is checked below)
want = (list(range(0x31, 0x34)) + [0x329f0] + list(range(0x35038, 0x35045)) + list(range(0x35108, 0x35115))
        + list(range(0x35bcd, 0x35bdb)) + list(range(0x35be2, 0x35be7)) + [0x35be8] + list(range(0x35bea, 0x35bf4)) + room + [0x35e68, 0x35e6c, 0x35e74]
        + list(range(0x37a6e, 0x37a75)) + [0x37a76, 0x37a77])
assert d == want, [hex(x) for x in d]
u = lambda o: b[o] | b[o + 1] << 8
assert u(0x329f0) == 2003                                                        # const/16 v5, TYPE_SYSTEM_ALERT
assert [u(0x35bce + 2 * i) for i in range(7)] == [0x1070, 0x09ff, 0x0009, 0x000a, 0x0038, 0xfff1, 0x0012]   # gate
assert [u(0x35bdc + 2 * i) for i in range(3)] == [0x1070, 0x09ef, 0x0009]        # confirm(), untouched
assert [u(0x37a6e + 2 * i) for i in range(5)] == [0x4112, 0x2071, 0x0a1b, 0x0010, 0x000e]   # const/4 v1,4; e(E,I); return-void
# init: iget-object-quick v0, this, root; const/4 v1, 4 (INVISIBLE); invoke-virtual {v0, v1}, View.setVisibility; nop
assert [u(0x35038 + 2 * i) for i in range(7)] == [0x60f4, 0x00bc, 0x4112, 0x206e, 0x0661, 0x0010, 0x0000]
# init: const/4 v3, -1; const-wide/16 v1, 12000; invoke-direct {this, v3, v1, v2}, a(IJ)V; nop
assert [u(0x35108 + 2 * i) for i in range(7)] == [0xf312, 0x0116, 12000, 0x4070, 0x09cb, 0x2136, 0x0000]
# handleMessage: default -> goto +0x24 (the camera wait); message 1's end: goto +0x0c (message 2's move + goto); stub:
# iget-object-quick v2, this, root; if-eqz v2, <return v0>; invoke-virtual {v2, v0}, View.setVisibility; goto <return v0>
assert u(0x35bcc) == 0x2428
assert [u(0x35be2 + 2 * i) for i in range(9)] == [0x0c28, 0x92f4, 0x00bc, 0x0238, 0xffe8, 0x206e, 0x0661, 0x0002, 0xe328]
assert [u(0x35bfa + 2 * i) for i in range(2)] == [0x1001, 0xde28]                # message 2's move v0, v1; goto <return v0>, untouched
assert [u(0x35bf4 + 2 * i) for i in range(3)] == [0x10f8, 0x000f, 0x0009]        # message 2: enable, untouched
# message 9's log line: goto +26 (message 9 goes on as before); the camera wait: iget-object-quick v2, this, root;
# if-eqz v2, <return v0>; iget-quick v2, this, mIsEarlyCamOn; if-nez v2, :again; iget-quick v2, this, mIsReverseOn;
# if-eqz v2, <the stub>; :again const/4 v2, -1; const-wide/16 v3, 1000; invoke-direct {this, v2, v3, v4}, a(IJ)V;
# goto <return v0>; 6 nops
assert [u(0x35c12 + 2 * i) for i in range(26)] == [0x1a28, 0x92f4, 0x00bc, 0x0238, 0xffd0, 0x92f2, 0x00d0, 0x0239, 0x0006,
        0x92f2, 0x0140, 0x0238, 0xffde, 0xf212, 0x0316, 1000, 0x4070, 0x09cb, 0x4329, 0xc028] + [0] * 6
assert [u(0x35c46 + 2 * i) for i in range(10)] == [0x90f2, 0x00cc, 0x0039, 0x0005, 0x10f8, 0x000f, 0x0009, 0x1001, 0xb128, 0x001a]   # message 9 goes on, untouched
PY
  # a file with only some of the six edits is refused (1) and nothing is written
  python3 - "$SUI" $T/con.odex $T <<'PY'
import sys
a = bytearray(open(sys.argv[1], 'rb').read()); b = open(sys.argv[2], 'rb').read()
parts = {'type': [(0x329f0, 0x329f2)], 'gate': [(0x35bce, 0x35bdc), (0x35e68, 0x35e6a), (0x35e74, 0x35e78)],
         'hide': [(0x37a6e, 0x37a78)], 'invisible': [(0x35038, 0x35046)], 'timer': [(0x35108, 0x35116)],
         'reveal': [(0x35bcc, 0x35bce), (0x35be2, 0x35bf4), (0x35e6c, 0x35e70), (0x35c12, 0x35c46)]}
for name, spans in parts.items():
    c = bytearray(a)
    for s, e in spans: c[s:e] = b[s:e]
    open(sys.argv[3] + '/part-' + name + '.odex', 'wb').write(c)      # stock + this edit only
    c = bytearray(b)
    for s, e in spans: c[s:e] = a[s:e]
    open(sys.argv[3] + '/miss-' + name + '.odex', 'wb').write(c)      # patched, this edit missing
w = lambda name, c: open(sys.argv[3] + '/' + name + '.odex', 'wb').write(c)
p2 = lambda c, o, v: c.__setitem__(slice(o, o + 2), v.to_bytes(2, 'little'))
c = bytearray(b); c[0x35be2:0x35be4] = a[0x35be2:0x35be4]; w('miss-end', c)              # reveal without message 1's new end
c = bytearray(b); p2(c, 0x35bea, 0xffe9); w('bad-branch', c)                              # the null check goes elsewhere
c = bytearray(a); p2(c, 0x35bae, 0x1012); w('bad-zero', c)                                # v0 isn't 0 at the switch
c = bytearray(a); c[0x35e70:0x35e74] = a[0x35e6c:0x35e70]; w('bad-case', c)               # another message shares message 2's log line
c = bytearray(b); c[0x35c12:0x35c46] = a[0x35c12:0x35c46]; w('miss-wait', c)             # default -> message 9's (stock) log line
c = bytearray(b); p2(c, 0x35bcc, 0x0c28); w('wait-unused', c)                             # the camera wait there, the default -> the stub
c = bytearray(b); p2(c, 0x35c30, 2000); w('bad-wait', c)                                  # a camera wait that isn't ours (2 s)
c = bytearray(b); p2(c, 0x35c1e, 0x0140); w('bad-flag', c)                                 # reads reverse twice, early camera never
c = bytearray(a); p2(c, 0x35c54, 0x2001); w('bad-tail', c)                                 # message 9 reads v2 after its log line
c = bytearray(a); p2(c, 0x35e88, 0x37 - 0xf); w('bad-case9', c)                            # message 9's case jumps into its log line (stock)
import zlib
def fix(c):
    base = int.from_bytes(c[8:12], 'little'); size = int.from_bytes(c[base + 32:base + 36], 'little')
    c[base + 8:base + 12] = (zlib.adler32(bytes(c[base + 12:base + size])) & 0xffffffff).to_bytes(4, 'little')
    return c
# the 2.1 version's output (on cars now), rebuilt from this one: message 9's log line stock, the default -> the stub
c = bytearray(b); c[0x35c12:0x35c46] = a[0x35c12:0x35c46]; p2(c, 0x35bcc, 0x0c28); w('prev', fix(c))
c = bytearray(c); c[0x37a6e:0x37a78] = a[0x37a6e:0x37a78]; w('prev-nohide', c)           # 2.1 version, another edit missing
# the first version's output, rebuilt from this one: its stub at message 2's log line, message 1's end stock
c = bytearray(b); c[0x35c12:0x35c46] = a[0x35c12:0x35c46]
c[0x35be2:0x35be6] = a[0x35be2:0x35be6]; p2(c, 0x35bcc, 0x0d28)
for i, v in enumerate([0x0012, 0x92f4, 0x00bc, 0x206e, 0x0661, 0x0002, 0xe328]): p2(c, 0x35be6 + 2 * i, v)
w('old', fix(c))
c = bytearray(c); c[0x37a6e:0x37a78] = a[0x37a6e:0x37a78]; w('old-nohide', c)             # first version, another edit missing
PY
  [ "$(md5f $T/old.odex)" = $OLD_CON ] && ok "consent: first version's output rebuilt byte for byte" || bad "consent: rebuilt first version is $(md5f $T/old.odex)"
  [ "$(run check consent $T/old.odex)" = 0 ] && [ "$(run consent $T/old.odex $T/fixed.odex)" = 0 ] && [ "$(md5f $T/fixed.odex)" = $GOLD_CON ] && ok "consent: first version isn't 'done', repaired to the expected bytes" || bad "consent: first version ($(cat $T/log))"
  [ "$(md5f $T/prev.odex)" = $PREV_CON ] && ok "consent: 2.1 version's output rebuilt byte for byte" || bad "consent: rebuilt 2.1 version is $(md5f $T/prev.odex)"
  [ "$(run check consent $T/prev.odex)" = 0 ] && [ "$(run consent $T/prev.odex $T/fixed2.odex)" = 0 ] && [ "$(md5f $T/fixed2.odex)" = $GOLD_CON ] && ok "consent: 2.1 version isn't 'done', upgraded to the expected bytes" || bad "consent: 2.1 version ($(cat $T/log))"
  python3 consent-run.py "$SUI" $T/con.odex $T/old.odex $T/prev.odex && ok "consent: handleMessage run: -1 with and without a root view, early camera / reverse on and off; 1-10 as before" || bad "consent: handleMessage behaviour"
  for p in part-type part-gate part-hide part-invisible part-timer part-reveal miss-type miss-gate miss-hide miss-invisible miss-timer miss-reveal miss-end bad-branch bad-zero bad-case miss-wait wait-unused bad-wait bad-flag bad-tail bad-case9 old-nohide prev-nohide; do
    [ "$(run consent $T/$p.odex $T/x)" = 1 ] && [ ! -e $T/x ] && ok "consent refuses a half-patched or different file ($p)" || bad "consent $p ($(cat $T/log))"
  done
  python3 -c "import sys;d=open(sys.argv[1],'rb').read();open(sys.argv[2],'wb').write(d[:len(d)//2])" "$SUI" $T/trunc2.odex
  [ "$(run consent $T/trunc2.odex $T/x)" = 3 ] && [ ! -e $T/x ] && ok "consent: truncated input exits 3" || bad "consent truncated ($(cat $T/log))"
  if [ -f "$VOL" ]; then
    [ "$(run consent "$VOL" $T/x)" = 1 ] && [ ! -e $T/x ] && ok "consent refuses automotive-service (1)" || bad "consent wrong file"
  fi
else
  skip "stock SystemUI.odex (250818) not found: consent file tests"
fi

# 4. lp-ccnc's exit mapping and records, with a stand-in for the unit's dalvikvm
LP=../gen5w/template/bin/lp-ccnc
mkdir -p $T/pkg/files && echo jar > $T/pkg/files/ccnc-lp.jar && echo x > $T/in
for c in "0:0:applied" "10:10:applied" "1:10:unsupported" "3:1:error" "137:1:error"; do
  rc=${c%%:*}; rest=${c#*:}; want=${rest%%:*}; mark=${rest#*:}
  printf '#!/bin/sh\nfor a; do o=$a; done\n[ %s = 0 ] && echo out > "$o"\nexit %s\n' $rc $rc > $T/dvm; chmod +x $T/dvm
  rm -rf $T/lp
  got=$(cd $T/pkg && BOOTCLASSPATH=x DALVIKVM=$T/dvm CCNC_LP_DIR=$T/lp sh "$OLDPWD/$LP" volume $T/in $T/out >/dev/null 2>&1; echo $?)
  [ "$got" = $want ] && [ "$(cat $T/lp/volume 2>/dev/null)" = $mark ] && ok "lp-ccnc: tool exit $rc -> $want ($mark)" || bad "lp-ccnc: tool exit $rc gave $got ($(cat $T/lp/volume 2>/dev/null))"
done

# 4a. off switches (ccNC Setup: /data/ccnc/lp-off/<step>): the file passes through (10) with an "off" record and the
# patcher doesn't run; the volume step off with side popups on runs only avoff; consent off removes its md5 record
printf '#!/bin/sh\necho "$5" > "%s/dvm-mode"\nfor a; do o=$a; done\necho out > "$o"\nexit 0\n' $T > $T/dvm; chmod +x $T/dvm
lpoff() { # <off steps> <mode> -> exit code
  rm -rf $T/lp $T/off $T/dvm-mode; mkdir -p $T/lp $T/off; echo stale > $T/lp/consent.md5
  for s in $1; do echo off > $T/off/$s; done
  (cd $T/pkg && BOOTCLASSPATH=x DALVIKVM=$T/dvm CCNC_LP_DIR=$T/lp CCNC_LP_OFF=$T/off sh "$OLDPWD/$LP" $2 $T/in $T/out >/dev/null 2>&1; echo $?)
}
for m in sideosd climate usbfiles lowbattery consent; do
  [ "$(lpoff $m $m)" = 10 ] && [ "$(cat $T/lp/$m)" = off ] && [ ! -e $T/dvm-mode ] && ok "lp-ccnc: $m off -> 10, record off, patcher not run" || bad "lp-ccnc: $m off"
done
[ ! -e $T/lp/consent.md5 ] && ok "lp-ccnc: consent off removes its md5 record" || bad "lp-ccnc: consent off kept consent.md5"
[ "$(lpoff "volume sideosd" volume)" = 10 ] && [ "$(cat $T/lp/volume)" = off ] && [ ! -e $T/dvm-mode ] && ok "lp-ccnc: volume and sideosd off -> 10, record off" || bad "lp-ccnc: volume+sideosd off"
[ "$(lpoff volume volume)" = 0 ] && [ "$(cat $T/dvm-mode)" = avoff ] && [ "$(cat $T/lp/volume)" = off ] && ok "lp-ccnc: volume off, sideosd on -> avoff, record off" || bad "lp-ccnc: volume off alone ($(cat $T/dvm-mode 2>/dev/null))"
[ "$(lpoff sideosd volume)" = 0 ] && [ "$(cat $T/dvm-mode)" = volume ] && [ "$(cat $T/lp/volume)" = applied ] && ok "lp-ccnc: another step off leaves volume on" || bad "lp-ccnc: volume with sideosd off"
# drivemode asks first whether RightScreenHome hands the popup over: no (1) or unreadable (3) leaves the settings app stock
printf '#!/bin/sh\ncase "$*" in *"check handover"*) exit $(cat %s/hand) ;; esac\necho "$5" > "%s/dvm-mode"\nfor a; do o=$a; done\necho out > "$o"\nexit 0\n' $T $T > $T/dvm
for c in 0:0:applied 10:0:applied 1:10:unsupported 3:10:unsupported; do
  r=${c#*:}; echo ${c%%:*} > $T/hand
  [ "$(lpoff "" drivemode)" = ${r%%:*} ] && [ "$(cat $T/lp/drivemode)" = ${r#*:} ] && ok "lp-ccnc: drivemode, hand-over check ${c%%:*} -> ${r%%:*} (${r#*:})" || bad "lp-ccnc: drivemode with hand-over check ${c%%:*}"
done
echo 0 > $T/hand
[ "$(lpoff sideosd drivemode)" = 10 ] && [ "$(cat $T/lp/drivemode)" = off ] && [ ! -e $T/dvm-mode ] && ok "lp-ccnc: drivemode goes off with sideosd" || bad "lp-ccnc: drivemode with sideosd off"
[ "$(lpoff volume drivemode)" = 0 ] && [ "$(cat $T/dvm-mode)" = drivemode ] && [ "$(cat $T/lp/drivemode)" = applied ] && ok "lp-ccnc: drivemode applied with sideosd on" || bad "lp-ccnc: drivemode with sideosd on"
# the car's own alert setting is taken out only on cars that send the popup to the right screen
for c in 95:left_right:drivealert 25:left_right:drivealert 24:left_right:drivemode 95:disable:drivemode 95::drivemode ::drivemode x:left_right:drivemode; do
  r=${c#*:}; printf '#!/bin/sh\ncase $1 in *stepofspec) echo "%s" ;; *splitscreen) echo "%s" ;; esac\n' "${c%%:*}" "${r%%:*}" > $T/getprop; chmod +x $T/getprop
  [ "$(GETPROP=$T/getprop lpoff "" drivemode)" = 0 ] && [ "$(cat $T/dvm-mode)" = ${r#*:} ] && [ "$(cat $T/lp/drivemode)" = applied ] && ok "lp-ccnc: drivemode, spec '${c%%:*}' split '${r%%:*}' -> ${r#*:}" || bad "lp-ccnc: drivemode with spec/split $c ($(cat $T/dvm-mode))"
done
# lowbattery in the .apk only where the .odex is gone
echo x > $T/ev3.odex
[ "$(CCNC_LP_EV3=$T/ev3.odex lpoff "" lowbatteryapk)" = 10 ] && [ ! -e $T/dvm-mode ] && [ ! -e $T/lp/lowbattery ] && ok "lp-ccnc: lowbatteryapk leaves a car with the .odex alone" || bad "lp-ccnc: lowbatteryapk with the .odex"
[ "$(CCNC_LP_EV3=$T/none lpoff "" lowbatteryapk)" = 0 ] && [ "$(cat $T/dvm-mode)" = lowbattery ] && [ "$(cat $T/lp/lowbattery)" = applied ] && ok "lp-ccnc: lowbatteryapk without the .odex -> lowbattery" || bad "lp-ccnc: lowbatteryapk without the .odex"
[ "$(CCNC_LP_EV3=$T/none lpoff lowbattery lowbatteryapk)" = 10 ] && [ "$(cat $T/lp/lowbattery)" = off ] && ok "lp-ccnc: lowbatteryapk goes off with the switch" || bad "lp-ccnc: lowbatteryapk off"
# navimap only where the stock home screen is Launcher_WP3
mkdir -p $T/apps
navi() { rm -f $T/dvm-mode $T/lp/navimap; CCNC_LP_APPS=$T/apps lpoff "" navimap; }
[ "$(navi)" = 10 ] && [ "$(cat $T/lp/navimap)" = unsupported ] && [ ! -e $T/dvm-mode ] && ok "lp-ccnc: navimap with another home screen -> 10, unsupported, patcher not run" || bad "lp-ccnc: navimap without Launcher_WP3"
echo x > $T/apps/Launcher_WP3.apk
[ "$(navi)" = 0 ] && [ "$(cat $T/lp/navimap)" = applied ] && [ "$(cat $T/dvm-mode)" = navimap ] && ok "lp-ccnc: navimap with Launcher_WP3 -> applied" || bad "lp-ccnc: navimap with Launcher_WP3"
for t in lp-welcome:; do
  tool=${t%%:*}; arg=${t#*:}
  grep -q 'CCNC_LP_OFF:-/data/ccnc/lp-off' ../gen5w/template/bin/$tool && ok "$tool honours the off switch" || bad "$tool has no off switch"
done

# 4b. consent's md5 record (what ccNC compares the mounted SystemUI.odex with): written with the output's md5 on 0,
# the input's on 10, removed on "doesn't fit" and on errors. The unit's md5 prints "<hash> <file>": stand-in below.
mkdir -p $T/bin && printf '#!/bin/sh\npython3 -c "import hashlib,sys;print(hashlib.md5(open(sys.argv[1],chr(114)+chr(98)).read()).hexdigest(), sys.argv[1])" "$1"\n' > $T/bin/md5 && chmod +x $T/bin/md5
for c in "0:0:out" "10:10:in" "1:10:none" "3:1:none"; do
  rc=${c%%:*}; rest=${c#*:}; want=${rest%%:*}; rec=${rest#*:}
  printf '#!/bin/sh\nfor a; do o=$a; done\n[ %s = 0 ] && echo out > "$o"\nexit %s\n' $rc $rc > $T/dvm; chmod +x $T/dvm
  rm -rf $T/lp; mkdir -p $T/lp; echo stale > $T/lp/consent.md5
  got=$(cd $T/pkg && PATH=$T/bin:$PATH BOOTCLASSPATH=x DALVIKVM=$T/dvm CCNC_LP_DIR=$T/lp sh "$OLDPWD/$LP" consent $T/in $T/out >/dev/null 2>&1; echo $?)
  case $rec in
    out)  exp=$(printf 'out\n' | python3 -c "import hashlib,sys;print(hashlib.md5(sys.stdin.buffer.read()).hexdigest())") ;;
    in)   exp=$(md5f $T/in) ;;
    none) exp= ;;
  esac
  [ "$got" = $want ] && [ "$(cat $T/lp/consent.md5 2>/dev/null)" = "$exp" ] && ok "lp-ccnc consent: tool exit $rc -> $want, md5 record ${rec}" || bad "lp-ccnc consent: tool exit $rc gave $got, record '$(cat $T/lp/consent.md5 2>/dev/null)'"
done

# 4c. ccNC Voice's lp-voicekey (the voice button step, in its own package since 2.1.1): the same exit mapping and
# record, DexPatch run in voicekey mode, and ccNC's off switches don't apply to it
LV=../gen5w/voice/bin/lp-voicekey
for c in "0:0:applied" "10:10:applied" "1:10:unsupported" "3:1:error"; do
  rc=${c%%:*}; rest=${c#*:}; want=${rest%%:*}; mark=${rest#*:}
  printf '#!/bin/sh\necho "$*" > %s/dvm-args\nfor a; do o=$a; done\n[ %s = 0 ] && echo out > "$o"\nexit %s\n' $T $rc $rc > $T/dvm; chmod +x $T/dvm
  rm -rf $T/lp $T/off; mkdir -p $T/off; echo off > $T/off/voicekey
  got=$(cd $T/pkg && BOOTCLASSPATH=x DALVIKVM=$T/dvm CCNC_LP_DIR=$T/lp CCNC_LP_OFF=$T/off sh "$OLDPWD/$LV" $T/in $T/out >/dev/null 2>&1; echo $?)
  case "$(cat $T/dvm-args 2>/dev/null)" in *"ccnc.lp.DexPatch voicekey $T/in $T/out") m=1 ;; *) m= ;; esac
  [ "$got" = $want ] && [ "$(cat $T/lp/voicekey 2>/dev/null)" = $mark ] && [ -n "$m" ] && ok "lp-voicekey: tool exit $rc -> $want ($mark)" || bad "lp-voicekey: tool exit $rc gave $got ($(cat $T/lp/voicekey 2>/dev/null); $(cat $T/dvm-args 2>/dev/null))"
done
rm -f $T/pkg/files/ccnc-lp.jar
got=$(cd $T/pkg && BOOTCLASSPATH=x DALVIKVM=$T/dvm CCNC_LP_DIR=$T/lp sh "$OLDPWD/$LV" $T/in $T/out >/dev/null 2>&1; echo $?)
[ "$got" = 1 ] && ok "lp-voicekey: no ccnc-lp.jar stops the install" || bad "lp-voicekey without the jar gave $got"
echo jar > $T/pkg/files/ccnc-lp.jar

# 5. every other app/framework odex of the unit: no mode may match anything it shouldn't
if [ -d "$UNIT" ]; then
  n=0
  for f in "$UNIT"/app/app/*.odex "$UNIT"/priv-app/priv-app/*.odex; do
    [ -f "$f" ] || continue
    b=$(basename "$f" .odex)
    for m in volume sideosd climate consent usbfiles lowbattery callpopup navimap drivemode camview; do
      r=$(run $m "$f" $T/y); rm -f $T/y
      case "$m:$b:$r" in camview:HKMC_RearCamera:0|camview:*:1|lowbattery:HKMC_TAppEV3:0|lowbattery:*:1|callpopup:HKMC_BtPhoneContacts:0|callpopup:*:1|navimap:HKMC_Navi_ExSL:0|navimap:*:1|drivemode:HKMC_VehicleSetting:0|drivemode:*:1|usbfiles:HKMC_USBMusic:0|usbfiles:*:1|consent:SystemUI:0|consent:*:1|volume:*:1|sideosd:RightScreenHome:0|sideosd:RightScreenHome:10|sideosd:*:1|climate:HKMC_Climate:0|climate:HKMC_Climate:10|climate:*:1) ;; *) bad "$m on $b gave $r";; esac
    done
    n=$((n+1))
  done
  ok "scanned $n app odex files for false matches"
  n=0
  for f in "$UNIT"/app/app/*.apk "$UNIT"/priv-app/priv-app/*.apk; do   # lowbattery reads APKs: only the EV app fits
    [ -f "$f" ] || continue
    b=$(basename "$f" .apk); r=$(run lowbattery "$f" $T/y); rm -f $T/y
    case "$b:$r" in HKMC_TAppEV3:0|*:1) ;; *) bad "lowbattery on $b.apk gave $r";; esac
    n=$((n+1))
  done
  ok "scanned $n APKs: lowbattery fits the EV app only"
  for f in "$UNIT"/framework/*.odex; do
    [ -f "$f" ] || continue
    b=$(basename "$f" .odex); r=$(run volume "$f" $T/y); rm -f $T/y
    case "$b:$r" in automotive-service:0|automotive-service:10|*:1) ;; *) bad "volume on framework $b gave $r";; esac
  done
  ok "framework odex: volume fits automotive-service only"
  for f in "$UNIT"/framework/*.odex; do
    [ -f "$f" ] || continue
    b=$(basename "$f" .odex); r=$(run consent "$f" $T/y); rm -f $T/y
    [ "$r" = 1 ] || bad "consent on framework $b gave $r"
  done
  ok "framework odex: consent fits none"
else
  skip "no unit image at $UNIT: false-match scan"
fi
exit $fail
