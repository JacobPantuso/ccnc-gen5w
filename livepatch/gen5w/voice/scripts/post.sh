#!/system/bin/sh
# After NEMESIS has committed the install: the speech files are in place (files/voice), so the app goes in now and
# never starts without them.
. ./scripts/common.sh

# This unit's package manager only accepts OEM-allowlisted signers while sys.boot_completed=1: 0 around the install
# (as NEMESIS does), always put back.
trap 'setprop sys.boot_completed 1' EXIT
setprop sys.boot_completed 0
t=/data/local/tmp/ccnc-voice.apk
r=
if cp "$APK" "$t"; then chmod 644 "$t"; r=$(pm install -r "$t" 2>&1); else r=INSUFFICIENT_STORAGE; fi
rm -f "$t"
setprop sys.boot_completed 1
case $r in
    *Success*) log "app installed" ;;
    *INSUFFICIENT_STORAGE*) log "FAIL: not enough space on /data for the app"; toast "Not enough storage for ccNC Voice. Free some space and install again."; exit 1 ;;
    *INCONSISTENT_CERTIFICATES*) log "FAIL: the installed copy is signed with another key; uninstall it and install again"
        toast "ccNC Voice didn't install. Install it again."; exit 1 ;;
    *) log "FAIL: the app didn't install: $r"; toast "ccNC Voice didn't install. Install it again."; exit 1 ;;
esac

# The voice button step's record: bin/lp-voicekey writes it, but not when NEMESIS reused a cached result (then it may be
# missing, or an older ccNC's "unsupported"). Then from LivePatch's table (one row per target: target output stock-md5
# out-md5): a copy that differs from stock = applied.
if [ "$(cat "$VK_RECORD" 2>/dev/null)" != applied ]; then
    t=/system/app/HKMC_VoiceHandler.odex r=unsupported
    while read -r tt to ts tm; do
        [ "$tt" = "$t" ] && [ -n "$tm" ] && [ "$tm" != "$ts" ] && r=applied
    done < /data/nemesis/livepatch/table 2>/dev/null
    mkdir -p "${VK_RECORD%/*}" && chmod 755 "${VK_RECORD%/*}" && echo $r > "$VK_RECORD" && chmod 644 "$VK_RECORD"
fi
log "voice button: $(cat "$VK_RECORD" 2>/dev/null) (opens ccNC Voice after the restart)"
exit 0
