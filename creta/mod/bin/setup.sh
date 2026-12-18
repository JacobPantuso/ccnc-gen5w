#!/system/bin/sh
# ccNC for Gen5W as an HMG-API mod (Creta build): run as root by ccNC's root service each time it starts (cwd = the mod's folder).
# HMG-API installs the apps and turns on Home's notification listener (patches.json); this does the rest of what the
# NEMESIS package's post.sh does. Runs again after every restart of the service, so every step is safe to repeat.
# mksh + toolbox only (no sed, head, tr, ...).
umask 022
# hmgapid runs services in their own folder; RootServer starts this in the mod's folder, and this makes sure of it.
[ -n "$HMGAPI_MOD_DIR" ] && cd "$HMGAPI_MOD_DIR"
D=/data/ccnc
log() { echo "ccNC setup: $1"; }

# The mark the apps go by (dev.ccnc.common.Backend): no LivePatch steps, root through this mod's service.
mkdir -p "$D" && chmod 755 "$D"
echo hmgapi > "$D/backend" && chmod 644 "$D/backend"
v=; read v 2>/dev/null < ./bin/VERSION
[ -n "$v" ] && echo "$v" > "$D/version" && chmod 644 "$D/version"
# Left by the NEMESIS package, if it was here before: its step records (Home would trust consent.md5), its switches'
# pending-restart list, and an unfinished uninstall (Home would remove Climate and itself, now the mod's apps).
rm -rf "$D/livepatch" "$D/lp-off/.restart" "$D/uninstall-pending" "$D/hmgapi-stock"
# The developer menu's tools (verify.sh; nemesis-d when NEMESIS is on the unit).
sh ./scripts/devtools.sh
# The start-up video the welcome hook plays (com.mobis.welcome reads it: world-readable, in a root-owned folder).
mkdir -p "$D/video" && chmod 755 "$D/video"
for v in welcome_hyundai.mp4 welcome_kia.mp4; do
    if [ -s "./files/$v" ]; then
        cmp -s "./files/$v" "$D/video/$v" 2>/dev/null || { cp "./files/$v" "$D/video/$v.tmp" && mv "$D/video/$v.tmp" "$D/video/$v"; }
        chmod 644 "$D/video/$v"
    else
        rm -f "$D/video/$v"
    fi
done

# HMG-API installs the apps once Android is up: wait for Home (up to 5 min).
n=0
while ! pm path dev.ccnc.home 2>/dev/null | grep -q "^package:"; do
    n=$((n + 1)); [ $n -gt 60 ] && { log "ccNC Home isn't installed; nothing more to do"; exit 0; }
    sleep 5
done

# First start after the mod (its ccNC Home) was installed: clear any default home left from before (an "Always" on the
# stock home), so the Home key asks and ccNC Home can be chosen (as the NEMESIS package's pre.sh does on a new
# install). Keyed to Home's install time, so a removal and a later install counts as new again.
inst=; while read l; do inst=$l; break; done <<EOF
$(dumpsys package dev.ccnc.home 2>/dev/null | grep firstInstallTime)
EOF
[ -n "$inst" ] || inst=unknown
done_for=; read done_for 2>/dev/null < "$D/hmgapi-setup"
if [ "$done_for" != "$inst" ]; then
    a=$(pm path dev.ccnc.home 2>/dev/null); a=${a#package:}
    b=$BOOTCLASSPATH
    [ -n "$b" ] || while read x y z; do [ "$x" = export ] && [ "$y" = BOOTCLASSPATH ] && b=$z; done < /init.environ.rc
    r=$(BOOTCLASSPATH=$b ANDROID_ROOT=/system ANDROID_DATA=/data CLASSPATH=$a app_process /system/bin dev.ccnc.common.HomeChoice clear 2>&1)
    log "default home: $r"
    echo "$inst" > "$D/hmgapi-setup" && chmod 644 "$D/hmgapi-setup"
    am broadcast -a com.hkmc.intent.action.TOAST -e com.hkmc.intent.extra.TOAST_MESSAGE \
        "ccNC installed. Press Home and choose ccNC Home." --ez com.hkmc.intent.extra.TOAST_POPUPSHOWING true >/dev/null 2>&1
fi
# The seat key reaches ccNC Climate as a broadcast, which a never-opened ("stopped") app doesn't get: wake it.
am broadcast -f 32 -n dev.ccnc.climate/.SeatKeyReceiver -a dev.ccnc.climate.WAKE >/dev/null 2>&1
log "done"
exit 0
