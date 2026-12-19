#!/system/bin/sh
# Uninstall. LivePatch keeps the patched files mounted until the restart, and while it does, the car's climate and
# seat buttons open ccNC Climate and the stock volume strip is off (ccNC Home shows its own). So ccNC Climate and
# ccNC Home stay until then: Home removes both and /data/ccnc at the next boot (UninstallCleanup, uninstall-pending).
# Everything else goes now: the other apps, the listener, the developer-menu check and our HMG-API stock copies.
# On an update (NEMESIS stages the new version first) nothing is removed, so the new install keeps the owner's
# layout and theme.
. ./scripts/common.sh
STAGE=/data/local/tmp/nemesis/stage/$ID
caller=$(cat /proc/$PPID/cmdline 2>/dev/null)
case $caller in
    *uninstall*) ;;
    *) if grep -q "^id=$ID\$" "$STAGE/NEMESIS.data" 2>/dev/null; then log "update: keeping the apps"; exit 0; fi ;;
esac
listener_off
# The default home screen goes too, whichever home it was (ccNC Home's would only go with Home after the restart, and
# the stock home's would stay and stop the Home key from ever offering ccNC Home after a reinstall).
r=$(home_choice clear); log "default home: $r"
for a in $APPS; do
    case ${a#*:} in dev.ccnc.climate|dev.ccnc.home) ;; *) pm uninstall "${a#*:}" >/dev/null 2>&1 ;; esac
done
for f in $HMG_FILES $CONSENT_FILE; do
    m=$HS_MARKS/${f##*/}.md5; hs=/data/hmgapi/stock$f
    [ -f "$m" ] || continue
    [ "$(md5_of "$hs")" = "$(cat "$m")" ] && rm -f "$hs"
    rm -f "$m"
done
rm -rf "$CCNC_DIR/livepatch" "$LP_OFF" "$CCNC_DIR/rearcam" "$HS_MARKS" "$CCNC_DIR/verify.sh" "$CCNC_DIR/updated"   # updated: Home's restart screen says "installed"
# nemesis-d stays: Home uses it to finish the job after the restart, then deletes /data/ccnc.
# Second line: this boot's id. Home finishes the job once the id differs (the unit has restarted), even when another
# package still patches one of the same files (issue 31: Climate and Home were then never removed).
mkdir -p "$CCNC_DIR" && { echo "dev.ccnc.climate dev.ccnc.home"; echo "boot $(cat /proc/sys/kernel/random/boot_id 2>/dev/null)"; } > "$PENDING" && chmod 644 "$PENDING"
if ! installed dev.ccnc.home; then rm -rf "$CCNC_DIR"; fi
log "removed; restart the head unit: the stock files come back and ccNC Climate and Home are removed then"
toast "ccNC removed. Restart the head unit now to finish (the climate buttons need the restart)."
exit 0
