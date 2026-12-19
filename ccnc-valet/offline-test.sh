#!/bin/bash
# Offline checks of the valet look. Host only; changes nothing. Needs the stock HKMC_TAppVRM.apk of CEEV.CAN 250818,
# which isn't in the public repository (firmware belongs to Hyundai): $CCNC_STOCK/HKMC_TAppVRM.apk, else the unit image
# next to this repository ($CCNC_UNIT, default ../offline/unit/system), then the iCloud copy. Without it the tests
# are skipped.
set -uo pipefail
cd "$(dirname "$0")"
G=$(cd .. && pwd)
C=${CCNC_VALET_CLASSES:-build/host}
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
AAPT2="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)/aapt2"
APK=""
for d in "${CCNC_STOCK:-}" "${CCNC_UNIT:-$G/../offline/unit/system}/app/app" \
         "$HOME/Library/Mobile Documents/com~apple~CloudDocs/Gen5W/offline/unit/system/app/app"; do
    [ -n "$d" ] && [ -f "$d/HKMC_TAppVRM.apk" ] && { APK="$d/HKMC_TAppVRM.apk"; break; }
done
[ -n "$APK" ] || { echo "SKIP no stock HKMC_TAppVRM.apk (set CCNC_STOCK)"; exit 0; }
[ -s build/valet/valet.list ] || { echo "FAIL no build/valet/valet.list (run build.sh)"; exit 1; }
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
ok() { echo "PASS $1"; }
bad() { echo "FAIL $1"; fail=1; }
cp "$APK" "$T/stock.apk"
crcs() { python3 -I -c 'import sys,zipfile
for i in zipfile.ZipFile(sys.argv[1]).infolist(): print(i.filename, "%08x" % i.CRC)' "$1"; }

# 1. the ids the layouts were compiled against are the stock app's
"$AAPT2" dump resources "$T/stock.apk" > "$T/res.txt" 2>/dev/null
n=0; miss=""
while read -r tn id; do
    case $tn in \#*) continue ;; esac
    n=$((n + 1))
    grep -qE "resource $id $tn( |\$)" "$T/res.txt" || miss="$miss $tn=$id"
done < stock-ids.txt
[ -z "$miss" ] && ok "all $n stock ids match the stock app" || bad "ids not in the stock app:$miss"

# 2. the stock CRCs the layouts group requires
crcs "$T/stock.apk" > "$T/crc.txt"
miss=""
while read -r e c; do
    case $e in \#*) continue ;; esac
    grep -qx "$e $c" "$T/crc.txt" || miss="$miss $e"
done < stock-crc.txt
[ -z "$miss" ] && ok "stock CRCs match" || bad "stock CRCs differ:$miss"

# 3. the patcher on the stock app: every group goes in
java -Xmx96m -cp "$C" dev.ccnc.valet.Patch build/valet/valet.list "$T/stock.apk" "$T/out.apk" > "$T/p.log" 2>&1
r=$?
[ $r -eq 0 ] && ! grep -q "left stock" "$T/p.log" && ok "patcher: $(tail -1 "$T/p.log")" || { bad "patcher rc $r"; cat "$T/p.log"; }

# 4. only the listed entries changed; same entries, same order
crcs "$T/out.apk" > "$T/crc2.txt"
[ "$(awk '{print $1}' "$T/crc.txt")" = "$(awk '{print $1}' "$T/crc2.txt")" ] && ok "same entries in the same order" || bad "entry list differs"
changed=$(diff "$T/crc.txt" "$T/crc2.txt" | awk '/^>/{print $2}' | sort)
listed=$( (grep -v '^#' build/valet/valet.list | awk '$3!="-"{print $2}'; echo resources.arsc) | sort -u)
[ "$changed" = "$listed" ] && ok "$(echo "$changed" | wc -l | tr -d ' ') entries changed, all listed" || { bad "changed entries differ from the list"; diff <(echo "$changed") <(echo "$listed"); }
for e in META-INF/MANIFEST.MF META-INF/CERT.SF META-INF/CERT.RSA AndroidManifest.xml classes.dex; do
    a=$(grep "^$e " "$T/crc.txt"); b=$(grep "^$e " "$T/crc2.txt")
    [ "$a" = "$b" ] || bad "$e changed"
done
python3 -I - "$T/out.apk" <<'EOF' && ok "stored entries 4-byte aligned" || bad "a stored entry isn't aligned"
import sys, zipfile, struct
f = open(sys.argv[1], 'rb'); z = zipfile.ZipFile(f)
for i in z.infolist():
    if i.compress_type != 0: continue
    f.seek(i.header_offset); h = f.read(30)
    n, x = struct.unpack('<HH', h[26:30])
    if (i.header_offset + 30 + n + x) % 4: sys.exit(1)
EOF

# 5. the text: only valet_mode_on_text_line2 changed, to "owner", in the default and en-GB tables
"$AAPT2" dump resources "$T/out.apk" > "$T/res2.txt" 2>/dev/null
d=$(diff "$T/res.txt" "$T/res2.txt" | grep '^[<>]')
nd=$(echo "$d" | grep -c .)
if [ "$nd" -eq 4 ] && [ "$(echo "$d" | grep '^>' | grep -c 'provided to the owner via')" -eq 2 ] \
   && [ "$(echo "$d" | grep '^<' | grep -c 'provided to the subscriber via')" -eq 2 ]; then
    ok "resource table: only the two guide strings changed"
else
    bad "resource table diff:"; echo "$d" | head -20
fi
cmp -s <(unzip -p "$T/stock.apk" resources.arsc | wc -c) <(unzip -p "$T/out.apk" resources.arsc | wc -c) && ok "resources.arsc keeps its size" || bad "resources.arsc size changed"

# 6. the layouts parse, and keep every id and view class the stock code looks up
for f in valet_mode_management_new valet_mode_screen_lock valet_mode_digital_key_screen_lock; do
    for dir in layout layout-hdpi layout-w1280dp; do
        "$AAPT2" dump xmltree --file "res/$dir/$f.xml" "$T/out.apk" > "$T/x.txt" 2>&1 || { bad "res/$dir/$f.xml doesn't parse"; continue; }
    done
done
java -cp "$C" dev.ccnc.valet.LayoutTest "$AAPT2" "$T/out.apk" > "$T/lt.log" 2>&1 && ok "layouts: $(tail -1 "$T/lt.log")" || { bad "layout check"; cat "$T/lt.log"; }

# 7. run again on its own output: nothing to do
java -cp "$C" dev.ccnc.valet.Patch build/valet/valet.list "$T/out.apk" "$T/again.apk" > "$T/a.log" 2>&1
r=$?
[ $r -eq 10 ] && [ ! -e "$T/again.apk" ] && grep -q "already" "$T/a.log" && ok "second run: $(tail -1 "$T/a.log")" || { bad "second run rc $r"; cat "$T/a.log"; }

# 8. another build (a different arsc CRC) leaves the layouts stock, the rest still goes in
sed 's/^layouts resources.arsc - .*/layouts resources.arsc - 00000001/' build/valet/valet.list > build/valet/other.list
java -cp "$C" dev.ccnc.valet.Patch build/valet/other.list "$T/stock.apk" "$T/other.apk" > "$T/o.log" 2>&1
r=$?
rm -f build/valet/other.list
[ $r -eq 0 ] && grep -q "left stock: layouts" "$T/o.log" && [ "$(unzip -p "$T/other.apk" res/layout/valet_mode_screen_lock.xml | cksum)" = "$(unzip -p "$T/stock.apk" res/layout/valet_mode_screen_lock.xml | cksum)" ] \
    && ok "another build: layouts left stock" || { bad "another build rc $r"; cat "$T/o.log"; }

[ $fail -eq 0 ] && echo "all offline checks passed" || echo "SOME CHECKS FAILED"
exit $fail
