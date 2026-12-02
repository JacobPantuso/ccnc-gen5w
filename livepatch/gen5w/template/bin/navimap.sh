#!/system/bin/sh
# NEMESIS service (mode=background, started at every boot): ccNC colours for the stock map's own UI (map buttons,
# menus, search, lists, keyboard), which the MnSoft engine draws from an image pack on the map storage,
# /storage/navi2/navi/BIN/G4x/oem_std5_*.npkg. That storage is not /system, so LivePatch can't take it; this does the
# same job by hand, with the same rules:
#   - The stock pack is never written. ccNC's copy is built on the unit from the unit's own pack (files/naviskin.jar,
#     dev.ccnc.naviskin.Npkg: only images are recoloured, every table, size and 9-patch is checked against stock) into
#     /data/ccnc/naviskin, and bind-mounted over the stock path.
#   - It is mounted only at boot, before the navigation has started, only when the stock pack is the one the copy
#     was built from (ls -l line: size and time) by this ccNC version, and never in NEMESIS safe mode. A running engine never sees the
#     file change under it. A map update changes the stock pack, so the copy is left out and rebuilt.
#   - If the navigation dies twice within three minutes of a mount, the copy is unmounted while no navigation
#     process exists, and the skin stays off ("crashed") until the record is cleared.
#   - Off switch: /data/ccnc/naviskin/off (any content). Delete it to turn the skin back on.
# Toolbox + mksh only. Record for the developer menu: /data/ccnc/livepatch/navimap = active | ready | building | late | off | crashed |
# unsupported | error. Log: NEMESIS's service log (/data/nemesis/logs/ccnc.gen5w/navimap.log).
R=${CCNC_NAVIMAP_ROOT:-}   # offline tests only (ccnc-naviskin/offline-test.sh): a fake root, with shims on PATH
[ -n "$R" ] || export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
umask 022
cd "${0%/*}/.." 2>/dev/null || exit 0
D=$R/data/ccnc/naviskin
REC=$R/data/ccnc/livepatch/navimap
BIN=$R/storage/navi2/navi/BIN
NAVI=com.mnsoft.navi

log() { echo "$(date +%H:%M:%S) navimap: $1"; }
mark() {
    mkdir -p "${REC%/*}" 2>/dev/null && chmod 755 "${REC%/*/*}" "${REC%/*}" 2>/dev/null
    echo "$1" > "$REC" 2>/dev/null && chmod 644 "$REC" 2>/dev/null
}
navi_pid() { ps | while read u p rest; do case "$rest" in *" $NAVI") echo "$p"; break ;; esac; done; }
mounted() { grep -q " $1 " "$R/proc/mounts"; }
stamp() { ls -l "$1" 2>/dev/null; }
# free space on /data in MB, from toolbox df ("/data 5.8G 2.1G 3.7G 4096"); empty when it can't tell
free_mb() {
    df /data 2>/dev/null | while read fs sz used fr rest; do
        [ "$fs" = /data ] || continue
        u=${fr#${fr%?}}; v=${fr%?}; i=${v%%.*}; f=0
        case $v in *.*) f=${v#*.}; f=${f%${f#?}} ;; esac
        case $fr in
            *G) echo $(( i * 1024 + f * 102 )) ;;
            *M) echo "$i" ;;
            *K) echo 0 ;;
        esac
    done
}
# the ccNC copy of a stock pack: /data/ccnc/naviskin/<G4x>_<name>
copy_of() { f=${1#$BIN/}; echo "$D/${f%%/*}_${f##*/}"; }

mkdir -p "$D" && chmod 755 "$D"
set -- $(md5 files/naviskin.jar 2>/dev/null); TOOL=$1   # a copy made by another ccNC version is rebuilt
# one at a time (NEMESIS starts it at boot, the install script after an install)
o=$(cat "$D/pid" 2>/dev/null)
if [ -n "$o" ] && [ "$o" != $$ ] && [ -d "/proc/$o" ] && grep -q navimap "/proc/$o/cmdline" 2>/dev/null; then exit 0; fi
echo $$ > "$D/pid"
if [ -e "$D/off" ]; then mark off; log "turned off ($D/off)"; exit 0; fi
if [ "$(cat "$REC" 2>/dev/null)" = crashed ]; then log "off after a navigation crash; delete $REC to try again"; exit 0; fi
case "$(nemesis livepatch status 2>/dev/null)" in *safe=1*) log "NEMESIS safe mode: stock"; exit 0 ;; esac

# ---- 1. at boot, before the navigation starts: mount the copies that still match their stock pack
n=0
while [ ! -d "$BIN" ] && [ $n -lt 60 ]; do sleep 1; n=$((n + 1)); done
did=""
if [ -z "$(navi_pid)" ]; then
    for c in "$D"/G4*_oem_std5_*.npkg; do
        [ -s "$c" ] || continue
        b=${c##*/}; s="$BIN/${b%%_*}/${b#*_}"
        [ -f "$s" ] || continue
        mounted "$s" && continue
        [ "$(stamp "$s")" = "$(cat "$c.stock" 2>/dev/null)" ] || { log "$s changed since the copy was built; left stock"; rm -f "$c" "$c.stock"; continue; }
        [ "$(stamp "$c")" = "$(cat "$c.ours" 2>/dev/null)" ] || { log "$c isn't the copy that was checked; left stock"; rm -f "$c" "$c.stock" "$c.ours"; continue; }
        [ "$(cat "$c.tool" 2>/dev/null)" = "$TOOL" ] || { log "$c was made by another ccNC version; stock this time, rebuilt for the next restart"; rm -f "$c" "$c.stock" "$c.ours" "$c.tool"; continue; }
        [ -n "$(navi_pid)" ] && { log "the navigation started first; left stock this time"; break; }
        set -- $(ls -Z "$s" 2>/dev/null)
        case "$4" in u:object_r:*) chcon "$4" "$c" 2>/dev/null ;; esac
        chmod 644 "$c"
        if mount -o bind "$c" "$s" 2>/dev/null; then did="$did $s"; log "mounted ccNC's copy over $s"
        else log "mount over $s failed; left stock"; fi
    done
else
    log "the navigation was already running; nothing mounted this time"
fi
if [ -n "$did" ]; then mark active; else
    case "$(cat "$REC" 2>/dev/null)" in active|ready) ls "$D"/G4*_oem_std5_*.npkg >/dev/null 2>&1 && mark late ;; esac
fi

# ---- 2. crash guard: the navigation dying twice within three minutes of a mount -> unmount while it's down, stay off
if [ -n "$did" ]; then
    last=""; deaths=0; t=0
    while [ $t -lt 180 ]; do
        p=$(navi_pid)
        # one death per exit: a live pid that disappears, or is replaced without a gap we saw
        if [ -n "$p" ]; then
            case $last in ""|gone) ;; *) [ "$p" != "$last" ] && deaths=$((deaths + 1)) ;; esac
            last=$p
        elif [ -n "$last" ] && [ "$last" != gone ]; then
            deaths=$((deaths + 1)); last=gone
        fi
        if [ $deaths -ge 2 ]; then
            mark crashed
            log "the navigation restarted twice since the mount; turning the map skin off"
            n=0
            while [ -n "$(navi_pid)" ] && [ $n -lt 60 ]; do sleep 1; n=$((n + 1)); done
            for s in $did; do
                [ -z "$(navi_pid)" ] && umount "$s" 2>/dev/null && log "unmounted $s"
            done
            for s in $did; do mounted "$s" && log "$s still mounted (the navigation never stopped); stock at the next restart"; done
            exit 0
        fi
        sleep 1; t=$((t + 1))
    done
    exit 0
fi

# ---- 3. build: once the navigation has opened its pack, make ccNC's copy of it for the next boot
n=0; packs=""
while [ $n -lt 240 ]; do
    p=$(navi_pid)
    [ -n "$p" ] && packs=$(ls -l "$R/proc/$p/fd" 2>/dev/null | while read l; do
        case "$l" in (*"-> $BIN/G4"*/oem_std5_*.npkg) echo "${l##*-> }" ;; esac; done)
    [ -n "$packs" ] && break
    sleep 5; n=$((n + 1))
done
[ -n "$packs" ] || { log "the navigation didn't open an oem_std5 pack within 20 minutes; nothing to build"; exit 0; }
[ -s files/naviskin.jar ] || { mark error; log "missing files/naviskin.jar"; exit 0; }
if [ -z "$BOOTCLASSPATH" ]; then
    while read a b c; do [ "$a" = export ] && [ "$b" = BOOTCLASSPATH ] && BOOTCLASSPATH="$c"; done < "$R/init.environ.rc"
fi
export BOOTCLASSPATH ANDROID_ROOT=/system
built=""; new=""; state=""
renice 19 $$ >/dev/null 2>&1                     # the build is background work; children inherit this
seen=" "
for s in $packs; do
    case "$seen" in *" $s "*) continue ;; esac
    seen="$seen$s "
    c=$(copy_of "$s")
    mounted "$s" && continue                       # a copy is in use; its stock pack hasn't changed
    [ -s "$c" ] && [ "$(stamp "$s")" = "$(cat "$c.stock" 2>/dev/null)" ] && { built=1; continue; }
    rm -f "$c" "$c.stock" "$c.ours" "$c.tool"
    set -- $(stamp "$s"); size=$4
    free=$(free_mb)
    if [ -z "$free" ] || [ "$free" -lt $((size / 1048576 + 128)) ]; then log "not enough space on /data for $s (${free:-?} MB free)"; state=${state:-error}; continue; fi
    mark building
    log "building ccNC's copy of $s"
    V=$D/dalvik; rm -rf "$V"; mkdir -p "$V/dalvik-cache"
    before=$(stamp "$s")
    ANDROID_DATA=$V "$R/system/bin/dalvikvm" -Xmx64m -cp files/naviskin.jar dev.ccnc.naviskin.Npkg skin "$s" "$c" > "$V.log" 2>&1
    rc=$?
    msg=""; while read l; do msg="$l"; done < "$V.log"
    rm -rf "$V" "$V.log"
    log "Npkg: $msg (exit $rc)"
    if [ $rc = 0 ] && [ -s "$c" ] && [ "$(stamp "$s")" = "$before" ]; then
        chmod 644 "$c"; echo "$before" > "$c.stock"; stamp "$c" > "$c.ours"; echo "$TOOL" > "$c.tool"; built=1; new=1
    else
        rm -f "$c" "$c.tmp"
        case $rc in 10) state=${state:-unsupported} ;; *) state=error ;; esac
    fi
done
if [ -n "$new" ]; then mark ready; log "ready: mounted at the next restart"
elif [ -n "$built" ]; then [ "$(cat "$REC" 2>/dev/null)" = late ] || mark ready
elif [ -n "$state" ]; then mark "$state"; fi
exit 0
