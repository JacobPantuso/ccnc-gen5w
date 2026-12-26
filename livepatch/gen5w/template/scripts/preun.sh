#!/system/bin/sh
# Uninstall. LivePatch keeps the patched files mounted until the restart, and while it does, the car's climate and
# seat buttons open ccNC Climate and the stock volume strip is off (ccNC Home shows its own). So ccNC Climate and
# ccNC Home stay until then: Home removes both and /data/ccnc at the next boot (UninstallCleanup, uninstall-pending).
# Everything else goes now: the other apps, the listener, the developer-menu check and our HMG-API stock copies.
# On an update (NEMESIS stages the new version first) nothing is removed, so the new install keeps the owner's
# layout and theme.
. ./scripts/common.sh
# Dog Mode keeps the climate on for an animal in the car, and the restart after an update or uninstall would end it
# unnoticed. Refused here, NEMESIS stops with everything still in place; refused in pre.sh it would remove the patches and
# ask for that same restart. (nemesis uninstall --force goes on.)
p=; [ -f "$CCNC_DIR/dog/pid" ] && p=$(cat "$CCNC_DIR/dog/pid")
if [ -n "$p" ] && grep -q dogmode "/proc/$p/cmdline" 2>/dev/null; then
    log "FAIL: Dog Mode is on. Nothing was changed."
    toast "Dog Mode is on. Turn it off first, then try again."
    exit 1
fi
STAGE=/data/local/tmp/nemesis/stage/$ID
caller=$(cat /proc/$PPID/cmdline 2>/dev/null)
case $caller in
    *uninstall*) ;;
    *) if grep -q "^id=$ID\$" "$STAGE/NEMESIS.data" 2>/dev/null; then log "update: keeping the apps"; exit 0; fi ;;
esac
# The charging screen's script gives the display back before its app goes.
p=; [ -f "$CCNC_DIR/charge/pid" ] && p=$(cat "$CCNC_DIR/charge/pid")
if [ -n "$p" ] && grep -q chargescreen "/proc/$p/cmdline" 2>/dev/null; then
    kill "$p"; n=0; while kill -0 "$p" 2>/dev/null && [ $n -lt 15 ]; do n=$((n + 1)); sleep 1; done
    log "charging screen stopped"
fi
# The green ambient light while charging: the owner's own comes back before its app goes.
glow=/data/data/dev.ccnc.charge/shared_prefs/glow.xml
if grep -q colour "$glow" 2>/dev/null; then
    am startservice -n dev.ccnc.charge/.GlowService --ez on false >/dev/null 2>&1
    n=0; while grep -q colour "$glow" 2>/dev/null && [ $n -lt 25 ]; do n=$((n + 1)); sleep 1; done
    if grep -q colour "$glow" 2>/dev/null; then log "WARNING: the ambient light was not given back"; else log "ambient light given back"; fi
fi
listener_off
# The default home screen goes too, whichever home it was (ccNC Home's would only go with Home after the restart, and
# the stock home's would stay and stop the Home key from ever offering ccNC Home after a reinstall).
r=$(home_choice clear); log "default home: $r"
# A star button set to a ccNC app goes back to None: Home asks the car's mode service, which holds the choice in memory.
# The service's saved copies of it (one per driver profile) go too, or a change of driver would bring it back.
star_ours() { case "$(getprop persist.sys.key.custom) $(getprop persist.sys.key.swrccustom)" in *dev.ccnc.star.*) return 0 ;; esac; return 1; }
if star_ours; then
    am broadcast -n dev.ccnc.home/.StarKeyReceiver -a dev.ccnc.star.RESET >/dev/null 2>&1
    n=0; while star_ours && [ $n -lt 5 ]; do n=$((n + 1)); sleep 1; done
    case "$(getprop persist.sys.key.custom)" in dev.ccnc.star.*) setprop persist.sys.key.custom com.mobis.intent.action.CUSTOM_SHORTCUT ;; esac
    case "$(getprop persist.sys.key.swrccustom)" in dev.ccnc.star.*) setprop persist.sys.key.swrccustom com.mobis.intent.action.SWRC_CUSTOM_SHORTCUT ;; esac
    log "star buttons: ccNC apps set back to None"
fi
# Automatic daylight saving is off again after a reinstall. The car's own switch stays as it is.
settings put system ccnc_dst_auto 0
for f in /oem_data/mode/*persist.sys.key.custom /oem_data/mode/*persist.sys.key.swrccustom; do
    [ -f "$f" ] && grep -q "dev.ccnc.star." "$f" 2>/dev/null && rm -f "$f"
done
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
