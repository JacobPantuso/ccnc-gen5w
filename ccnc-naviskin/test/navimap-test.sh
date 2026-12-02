#!/bin/bash
# Offline checks of the map-skin boot service (livepatch/gen5w/template/bin/navimap.sh) on a fake root: the unit's
# commands (ps, mount, umount, df, nemesis, dalvikvm, ...) are shims, the pack is a synthetic one (test/mkpack.py),
# and dalvikvm runs dev.ccnc.naviskin.Npkg on the host JVM. Usage: navimap-test.sh <host classes dir>
set -uo pipefail
H=$(cd "$(dirname "$0")" && pwd); G=$(cd "$H/../.." && pwd)
C=$(cd "${1:?classes dir}" && pwd)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
ok() { echo "PASS navimap: $1"; }
bad() { echo "FAIL navimap: $1"; fail=1; }
R=$T/root; S=$T/shim; P=$T/pkg
BIN=$R/storage/navi2/navi/BIN; PACK=$BIN/G45/oem_std5_eco_hmc.npkg; COPY=$R/data/ccnc/naviskin/G45_oem_std5_eco_hmc.npkg
REC=$R/data/ccnc/livepatch/navimap
mkdir -p "$BIN/G45" "$R/proc/1139/fd" "$R/proc/1200/fd" "$R/system/bin" "$R/data" "$S" "$P/bin" "$P/files"
python3 -I "$H/mkpack.py" "$PACK"
: > "$R/proc/mounts"
echo "    export BOOTCLASSPATH /system/framework/core.jar" > "$R/init.environ.rc"
ln -s "$PACK" "$R/proc/1139/fd/41"; ln -s "$PACK" "$R/proc/1200/fd/41"
cp "$G/livepatch/gen5w/template/bin/navimap.sh" "$P/bin/"; echo dex > "$P/files/naviskin.jar"
# ps: each call takes the next line of $T/ps.seq (the last one stays): a pid = the navigation is running, - = not
cat > "$S/ps" <<SH
#!/bin/bash
f=$T/ps.seq; p=\$(head -1 "\$f"); [ "\$(wc -l < "\$f")" -gt 1 ] && { sed 1d "\$f" > "\$f.n"; mv "\$f.n" "\$f"; }
echo "USER PID PPID VSIZE RSS WCHAN PC NAME"
echo "system 1189 160 0 0 0 0 S com.mnsoft.navipopupservice"
[ "\$p" = - ] || echo "u0_a19 \$p 160 0 0 0 0 S com.mnsoft.navi"
SH
cat > "$S/mount" <<SH
#!/bin/bash
[ "\$1 \$2" = "-o bind" ] && echo "\$3 \$4 ext4 rw 0 0" >> "$R/proc/mounts"
SH
cat > "$S/umount" <<SH
#!/bin/bash
grep -v " \$1 " "$R/proc/mounts" > "$T/m"; cp "$T/m" "$R/proc/mounts"
SH
printf '#!/bin/bash\necho "wrapper=1 safe=${SAFE:-0}"\n' > "$S/nemesis"
printf '#!/bin/bash\necho "Filesystem Size Used Free Blksize"; echo "/data 5.8G 1.0G 4.8G 4096"\n' > "$S/df"
printf '#!/bin/bash\nset -- $(md5sum "$1" 2>/dev/null) && echo "$1  x"\n' > "$S/md5"
printf '#!/bin/bash\nexit 0\n' > "$S/sleep"; cp "$S/sleep" "$S/renice"; cp "$S/sleep" "$S/chcon"
cat > "$R/system/bin/dalvikvm" <<SH
#!/bin/bash
a=("\$@"); n=\${#a[@]}
exec java -cp "$C" dev.ccnc.naviskin.Npkg "\${a[n-3]}" "\${a[n-2]}" "\${a[n-1]}" 2>/dev/null
SH
chmod 755 "$S"/* "$R/system/bin/dalvikvm"
run() { printf '%s\n' "$@" > "$T/ps.seq"; CCNC_NAVIMAP_ROOT=$R PATH=$S:$PATH bash "$P/bin/navimap.sh" > "$T/log" 2>&1; }
rec() { cat "$REC" 2>/dev/null; }
ism() { grep -q " $PACK " "$R/proc/mounts"; }

# 1. installed while the navigation runs: nothing mounted, the copy is built from the pack it has open
run 1139
[ "$(rec)" = ready ] && [ -s "$COPY" ] && [ -s "$COPY.stock" ] && ! ism && ok "first run builds the copy, mounts nothing" || bad "build: $(rec) $(cat "$T/log")"
cp "$COPY" "$T/copy1"
# 2. next boot, the navigation not started yet: mounted, record active, the guard sees no crash
run - - 1139
ism && [ "$(rec)" = active ] && ok "boot: mounted before the navigation starts" || bad "mount: $(rec) $(cat "$T/log")"
# 3. a second boot with the copy already mounted (service restarted): not mounted twice, nothing rebuilt
run - - 1139
[ "$(grep -c " $PACK " "$R/proc/mounts")" = 1 ] && cmp -s "$COPY" "$T/copy1" && ok "already mounted: left as it is" || bad "remount: $(cat "$T/log")"
: > "$R/proc/mounts"
# 4. the navigation restarts once (down for a few seconds): one death, the skin stays
run - - 1139 - - - 1200
ism && [ "$(rec)" = active ] && ok "one navigation restart: still active" || bad "one restart: $(rec) $(cat "$T/log")"
: > "$R/proc/mounts"
# the navigation dies twice after the mount: unmounted while it's down, off from then on
run - - 1139 - - 1200 1300 -
! ism && [ "$(rec)" = crashed ] && ok "crash guard unmounts and turns the skin off" || bad "crash: $(rec) $(cat "$T/log")"
run - - 1139
! ism && [ "$(rec)" = crashed ] && ok "stays off after a crash" || bad "after crash: $(cat "$T/log")"
echo ready > "$REC"
# 5. the navigation started first: nothing mounted this boot, record late
run 1139
! ism && [ "$(rec)" = late ] && ok "navigation first: stock this boot" || bad "late: $(rec) $(cat "$T/log")"
# 6. NEMESIS safe mode and the off switch: nothing mounted
SAFE=1 run - - 1139; ! ism && grep -q "safe mode" "$T/log" && ok "safe mode: stock" || bad "safe: $(cat "$T/log")"
touch "$R/data/ccnc/naviskin/off"; run - - 1139
! ism && [ "$(rec)" = off ] && ok "off switch: stock" || bad "off: $(rec) $(cat "$T/log")"
rm "$R/data/ccnc/naviskin/off"
# 7. the stock pack changed (map update): the old copy is dropped, stock this boot, a new copy is built
touch -t 202001020304 "$PACK"
run - - - 1139
! ism && grep -q "changed since the copy was built" "$T/log" && [ "$(rec)" = ready ] && [ "$(cat "$COPY.stock")" = "$(ls -l "$PACK")" ] && ok "map update: stock, then rebuilt" || bad "update: $(rec) $(cat "$T/log")"
# 8. a copy that isn't the one that was checked is never mounted
echo x >> "$COPY"; run - - 1139
! ism && grep -q "isn't the copy that was checked" "$T/log" && [ "$(rec)" = ready ] && ok "changed copy: never mounted, rebuilt" || bad "tampered: $(cat "$T/log")"
# 9. a ccNC update (another naviskin.jar): the old copy isn't mounted, a new one is built
: > "$R/proc/mounts"; run - - 1139; ism || bad "setup for the update case: $(cat "$T/log")"
: > "$R/proc/mounts"; echo dex2 > "$P/files/naviskin.jar"; run - - - 1139
! ism && grep -q "another ccNC version" "$T/log" && [ "$(rec)" = ready ] && [ "$(cat "$COPY.tool")" = "$(md5sum "$P/files/naviskin.jar" | cut -d' ' -f1)" ] && ok "ccNC update: rebuilt, stock until then" || bad "tool change: $(rec) $(cat "$T/log")"
# 10. a pack Npkg doesn't support: stock, record unsupported
: > "$R/proc/mounts"; python3 -I "$H/mkpack.py" "$PACK" nochrome; run 1139
! ism && [ "$(rec)" = unsupported ] && [ ! -e "$COPY" ] && ok "pack without UI art: unsupported" || bad "unsupported: $(rec) $(cat "$T/log")"
exit $fail
