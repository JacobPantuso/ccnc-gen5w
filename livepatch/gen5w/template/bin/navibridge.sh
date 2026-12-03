#!/system/bin/sh
# NEMESIS service (mode=background, started at every boot): the read-only bridge that lets ccNC Navigation show the stock
# navigation's search results, recent destinations, favorites, Home and Work (files/navibridge.jar, dev.ccnc.navibridge.Bridge).
#   - OFF unless /data/ccnc/navibridge/on exists. Delete that file to turn it off again.
#   - Queries a fixed list of tables, answers ccNC Navigation only, writes nothing, and never starts the navigation.
#   - Not in NEMESIS safe mode. If the navigation restarts twice within three minutes of the bridge's start, the bridge is
#     stopped and stays off ("crashed") until the record is deleted.
# Record: /data/ccnc/livepatch/navibridge = active | off | crashed | error. Toolbox + mksh only.
export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
umask 022
cd "${0%/*}/.." 2>/dev/null || exit 0
D=/data/ccnc/navibridge
REC=/data/ccnc/livepatch/navibridge
NAVI=com.mnsoft.navi
log() { echo "$(date +%H:%M:%S) navibridge: $1"; }
mark() { mkdir -p "${REC%/*}" 2>/dev/null; echo "$1" > "$REC" 2>/dev/null && chmod 644 "$REC" 2>/dev/null; }
navi_pid() { ps | while read u p rest; do case "$rest" in *" $NAVI") echo "$p"; break ;; esac; done; }

if [ ! -e "$D/on" ]; then mark off; exit 0; fi
if [ "$(cat "$REC" 2>/dev/null)" = crashed ]; then log "off after a navigation crash; delete $REC to try again"; exit 0; fi
case "$(nemesis livepatch status 2>/dev/null)" in *safe=1*) log "NEMESIS safe mode"; exit 0 ;; esac
[ -s files/navibridge.jar ] || { mark error; log "missing files/navibridge.jar"; exit 0; }
# one at a time
o=$(cat "$D/pid" 2>/dev/null)
if [ -n "$o" ] && [ "$o" != $$ ] && grep -q navibridge "/proc/$o/cmdline" 2>/dev/null; then exit 0; fi
echo $$ > "$D/pid"
# after the navigation is up, so the bridge can't affect its start
n=0
while [ -z "$(navi_pid)" ] && [ $n -lt 120 ]; do sleep 5; n=$((n + 1)); done
sleep 20
if [ -z "$BOOTCLASSPATH" ]; then
    while read a b c; do [ "$a" = export ] && [ "$b" = BOOTCLASSPATH ] && BOOTCLASSPATH="$c"; done < /init.environ.rc
fi
export BOOTCLASSPATH ANDROID_ROOT=/system
mkdir -p "$D/dalvik/dalvik-cache"
CLASSPATH=$PWD/files/navibridge.jar ANDROID_DATA=$D/dalvik app_process /system/bin dev.ccnc.navibridge.Bridge &
B=$!
echo $B > "$D/bridge.pid"
mark active
log "started"
last=$(navi_pid); deaths=0; t=0
while [ $t -lt 180 ]; do
    [ -d "/proc/$B" ] || { if [ -e "$D/on" ]; then mark error; else mark off; fi; log "the bridge stopped"; exit 0; }
    p=$(navi_pid)
    if [ "$p" != "$last" ]; then [ -n "$last" ] && deaths=$((deaths + 1)); last=$p; fi
    if [ $deaths -ge 2 ]; then kill $B; mark crashed; log "the navigation restarted twice; the bridge is off"; exit 0; fi
    sleep 1; t=$((t + 1))
done
wait $B
if [ -e "$D/on" ]; then mark error; log "the bridge stopped"; else mark off; log "turned off"; fi
exit 0
