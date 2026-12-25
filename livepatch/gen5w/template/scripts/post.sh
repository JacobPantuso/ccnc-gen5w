#!/system/bin/sh
# After NEMESIS has committed the install (the apps went in at preinstall): Home's notification listener, the
# developer-menu tools, the developer menu's step records, and HMG-API's stock copies. Problems here are reported
# but don't fail the install: everything that matters is already in place. LivePatch mounts the patched files at
# the next restart.
. ./scripts/common.sh
busy_on   # before $INSTALLING goes: Home stays quiet until the restart request below is in
rm -f "$INSTALLING" "$INSTALLING.pid"   # NEMESIS finished: pre.sh's watcher keeps the apps
rm -f "$PENDING"      # installed again before the restart that would finish an uninstall: keep Climate and Home
listener_on && log "notification listener on"
[ -f ./scripts/devtools.sh ] && sh ./scripts/devtools.sh

# The package version for the developer menu (its footer and Status page show this, not an app's version).
mkdir -p "$CCNC_DIR" && chmod 755 "$CCNC_DIR"
v=; while IFS= read -r l; do case $l in package-version=*) v=${l#package-version=}; break ;; esac; done < ./NEMESIS.data
[ -n "$v" ] && echo "$v" > "$CCNC_DIR/version" && chmod 644 "$CCNC_DIR/version" && log "package version $v"
# Every install and update ends with a restart, needed or not. The second line names this boot: until the unit has
# restarted, ccNC Home asks for it (dev.ccnc.home.Intro); after it, Home shows What's New (or the welcome tour).
{ echo "${v:-?}"; echo "boot $(cat /proc/sys/kernel/random/boot_id 2>/dev/null)"; } > "$CCNC_DIR/updated" && chmod 644 "$CCNC_DIR/updated"

# The voice button's step is ccNC Voice's since 2.1.1 (its own package): an older ccNC's record of it goes when Voice
# isn't installed (this update takes that ccNC's patch out at the restart), so ccNC Home leaves the button alone.
[ -d /data/nemesis/apps/ccnc.voice ] || rm -f "$CCNC_DIR/livepatch/voicekey"

# Step records for the developer menu: a step's tool writes its own, but when NEMESIS reuses a cached result the
# tool doesn't run. Fill in a missing one: a step turned off in ccNC Setup is off, else from LivePatch's table
# (/data/nemesis/livepatch/table, one row per target: target output stock-md5 out-md5). A copy that differs from stock
# was changed = applied; one equal to stock (every step passed it through) or no row = unsupported. NEMESIS's status
# can't tell these apart: a passed-through copy is listed and mounted too.
mkdir -p "$CCNC_DIR/livepatch" && chmod 755 "$CCNC_DIR" "$CCNC_DIR/livepatch"
for s in $STEPS; do
    n=${s%%:*}; t=${s#*:}
    [ -f "$CCNC_DIR/livepatch/$n" ] && continue
    [ -e "$LP_OFF/$n" ] && { echo off > "$CCNC_DIR/livepatch/$n"; chmod 644 "$CCNC_DIR/livepatch/$n"; continue; }
    r=unsupported
    while read -r tt to ts tm; do
        [ "$tt" = "$t" ] && [ -n "$tm" ] && [ "$tm" != "$ts" ] && r=applied
    done < /data/nemesis/livepatch/table 2>/dev/null
    echo $r > "$CCNC_DIR/livepatch/$n"
    chmod 644 "$CCNC_DIR/livepatch/$n"
done

# ccNC Camera (since 2.1.1.2): no camview patch; the camera screen is ccNC Camera's own window over the stock one,
# on unless switched off in ccNC Setup (lp-off/camview, read by ccNC Camera at once, no rebuild; a new install
# starts with it off since 2.1.1.3, see pre.sh). Always rewritten: an older install's "applied" or "off" record would
# bring back the activity path or keep the window off for good.
echo window > "$CCNC_DIR/livepatch/camview"
chmod 644 "$CCNC_DIR/livepatch/camview"

# The start-up screen step's md5 record (livepatch/consent.md5): ccNC only shows its start-up chooser while the mounted
# SystemUI.odex has that md5. bin/lp-ccnc writes it, but not when NEMESIS reused a cached result: then run the tool
# again on the stock file (same input, same output) just for the record. No record = the car's own screen, as stock.
if [ "$(cat "$CCNC_DIR/livepatch/consent" 2>/dev/null)" = applied ] && [ ! -s "$CCNC_DIR/livepatch/consent.md5" ]; then
    tmp=/data/local/tmp/ccnc-consent.$$
    rm -f "$tmp" "$tmp.out"
    nemesis livepatch stock "$CONSENT_FILE" "$tmp" >/dev/null 2>&1 || { ! grep -q " $CONSENT_FILE " /proc/mounts && cp "$CONSENT_FILE" "$tmp"; }
    [ -s "$tmp" ] && sh ./bin/lp-ccnc consent "$tmp" "$tmp.out" >/dev/null 2>&1
    rm -f "$tmp" "$tmp.out"
    [ -s "$CCNC_DIR/livepatch/consent.md5" ] && log "start-up screen: md5 record written" || log "start-up screen: no md5 record; the car's own screen stays"
fi

# HMG-API reads these files by path, so it sees LivePatch's patched copies and would turn hooks off (all of them for
# the framework file, wireless CarPlay with it) unless the stock file is at /data/hmgapi/stock/<path>. The stock bytes
# come from `nemesis livepatch stock` (also while a patched copy is mounted), else from the file if nothing is mounted
# over it. A copy we placed (recorded in $HS_MARKS) is refreshed when the stock file changed (a firmware update); an
# identical unrecorded copy (2.0.0/2.0.1 didn't record theirs) is adopted unless HMG-API itself owns that file; any
# other copy is HMG-API's and left alone.
if [ -d /data/hmgapi ]; then
    mkdir -p "$HS_MARKS"
    hmg=$HMG_FILES
    for j in /data/hmgapi/state/files.json /data/hmgapi/maps/*/*/*/*/car.json; do
        [ -f "$j" ] && grep -q "\"$CONSENT_FILE\"" "$j" 2>/dev/null && { hmg="$hmg $CONSENT_FILE"; log "HMG-API's map lists $CONSENT_FILE"; break; }
    done
    for f in $hmg; do
        hs=/data/hmgapi/stock$f; m=$HS_MARKS/${f##*/}.md5; tmp=/data/local/tmp/ccnc-stock.$$
        rm -f "$tmp"
        nemesis livepatch stock "$f" "$tmp" >/dev/null 2>&1 || { ! grep -q " $f " /proc/mounts && cp "$f" "$tmp"; }
        want=$(md5_of "$tmp")
        if [ -z "$want" ]; then log "WARNING: no stock copy of $f for HMG-API"; rm -f "$tmp"; continue; fi
        if [ ! -f "$hs" ]; then
            mkdir -p "${hs%/*}" && chmod 644 "$tmp" && mv "$tmp" "$hs" && echo "$want" > "$m" && log "HMG-API stock copy: $f"
        elif [ "$(md5_of "$hs")" = "$want" ]; then
            if [ ! -f "$m" ] && ! grep -q "\"$f\"" /data/hmgapi/state/files.json 2>/dev/null; then echo "$want" > "$m"; log "HMG-API stock copy adopted: $f"; fi
        elif [ -f "$m" ]; then
            chmod 644 "$tmp" && mv "$tmp" "$hs" && echo "$want" > "$m" && log "HMG-API stock copy refreshed (stock changed): $f"
        else
            log "HMG-API keeps its own copy of $f; left as it is"
        fi
        rm -f "$tmp"
    done
fi
toast "ccNC installed. Restart the head unit to finish, then press Home and choose ccNC Home."
# The seat key reaches ccNC Climate as a broadcast, which a never-opened ("stopped") app doesn't get: wake it (flag 32 = include stopped).
am broadcast -f 32 -n dev.ccnc.climate/.SeatKeyReceiver -a dev.ccnc.climate.WAKE >/dev/null 2>&1
# The same for ccNC Camera: the camera button in P reaches it only as stock's REVERSE_ON broadcast (CamView ignores WAKE).
am broadcast -f 32 -n dev.ccnc.camera/.CamView -a dev.ccnc.camera.WAKE >/dev/null 2>&1
# And the charging screen: it starts from the switch-off broadcast and has no icon to open it with (after WAKE only the light is seen to).
am broadcast -f 32 -n dev.ccnc.charge/.Wake -a dev.ccnc.charge.WAKE >/dev/null 2>&1
# The restart: inside a NEMESIS job (1.17+: a queue job or a direct `nemesis install`) `nemesis reboot` only asks, and
# once the job and the queue are done NEMESIS counts down (Restart Now / Later). Run by hand, outside NEMESIS, it would
# restart at once, so then only Home asks. Home waits while the request is there (/data/nemesis/queue/reboot.req) and
# asks once NEMESIS's Later has dropped it.
if [ -n "$NEMESIS_JOB" ]; then
    nemesis reboot >/dev/null 2>&1 && log "restart requested" || log "WARNING: restart request failed; ccNC Home asks for it"
else
    log "not run by NEMESIS: no restart requested; ccNC Home asks for it"
fi
rm -f "$BUSY"
exit 0
