#!/system/bin/sh
# Installs the ccNC apps (pm; /system untouched). Runs from the unpacked package before NEMESIS commits anything:
# if an app can't be installed, this fails, NEMESIS stops, and no LivePatch change is applied (the car stays stock
# instead of having its buttons point at an app that isn't there). NEMESIS's depends= already requires
# @NEMESIS_MIN@+ and no 1.x ccNC packages.
. ./scripts/common.sh
wait_android || { log "FAIL: Android isn't up yet; install again once the home screen shows. Nothing was changed."; exit 1; }
rm -f "$CCNC_DIR/backend"   # left by the HMG-API mod (ccnc-gen5w): this is the NEMESIS package now
rm -f /data/local/tmp/ccnc-*.apk   # left by an install that ran out of space before this version

# An install NEMESIS didn't finish (see the end of this script): first let a watcher still removing its apps finish,
# then, if its mark is still here (the unit restarted before the watcher was done), remove those apps now.
unfinished() {
    kind=; pkgs=
    { read -r kind; read -r pkgs; } < "$INSTALLING" 2>/dev/null
    for p in $pkgs; do pm uninstall "$p" >/dev/null 2>&1 && say "$1: removed $p"; done
    [ "$kind" = fresh ] && rm -rf "$CCNC_DIR/livepatch"
    rm -f "$INSTALLING" "$BUSY"
}
if [ -f "$INSTALLING.pid" ]; then
    w=$(cat "$INSTALLING.pid" 2>/dev/null); n=0
    [ "$w" = "$$" ] && w=   # a number left from before a restart, now this script's own
    while [ -n "$w" ] && [ $n -lt 90 ]; do
        case $(cat /proc/$w/cmdline 2>/dev/null) in *pre.sh*) ;; *) break ;; esac
        n=$((n + 1)); sleep 2
    done
    [ $n -ge 90 ] && say "the earlier clean-up is still running after 3 minutes; going on"
    rm -f "$INSTALLING.pid"
fi
[ -f "$INSTALLING" ] && unfinished "earlier unfinished install"

# Enough space on /data for the whole install, checked before anything is installed. NEMESIS's own check comes only
# after this script (LivePatch: 100 MB free plus a copy of each file it changes); Android's package manager refuses an
# app that would leave less than 10% of /data free (at most 500 MB). Needed: the larger of those floors and 20 MB to
# spare, the files LivePatch changes, and per app its apk, its compiled code (about a quarter of the apk) and NEMESIS's
# copy of the package, less the copy it replaces; while an app is replaced, both copies are there.
before=""
need=0; big=0
# Installing again before the restart that finishes an uninstall: Climate and Home are still there, but for the owner
# this is a new install (the restart removes those two, as the uninstall said).
again=; [ -f "$PENDING" ] && again=1
# One call for all of them (each pm start takes about a second on the unit): "package:<apk>=<name>" per app. If the
# list can't be read, each app is asked for on its own, so an update is never taken for a new install.
pmlist=$(pm list packages -f 2>/dev/null)
case $pmlist in package:*=*) ;; *) pmlist= ;; esac
apk_of() {   # apk_of <package>: its apk in $o, empty when it isn't installed
    o=
    if [ -z "$pmlist" ]; then o=$(pm path "$1" 2>/dev/null); o=${o#package:}; return; fi
    for l in $pmlist; do
        case $l in package:*"=$1") o=${l#package:}; o=${o%"=$1"}; return ;; esac
    done
}
for a in $APPS; do
    p=${a#*:}
    apk_of "$p"
    old=0
    if [ -n "$o" ]; then before="$before $p"; old=$(($(size_of "$o") / 1024)); fi
    k=$(($(size_of "files/apks/${a%%:*}.apk") / 1024))
    need=$((need + k + k / 4 + k - old - old / 4))
    [ $k -gt $big ] && big=$k
done
for s in $STEPS; do need=$((need + $(size_of "${s#*:}") / 1024)); done
floor=$((100 * 1024))
if size=$(data_kb 2) && [ -n "$size" ]; then
    a=$((size / 10)); [ $a -gt $((500 * 1024)) ] && a=$((500 * 1024)); [ $a -gt $floor ] && floor=$a
fi
need=$((need + floor + 20 * 1024 + big + big / 4))
if free=$(data_kb 4) && [ -n "$free" ]; then
    log "space: $((free / 1024)) MB free on /data, $((need / 1024)) MB needed"
    if [ "$free" -lt "$need" ]; then
        mb=$(((need - free) / 1024 + 1))
        if [ -z "$before" ] || [ -n "$again" ]; then
            log "FAIL: not enough space on /data; free $mb MB and install again. Nothing was changed."
            toast "Not enough storage for ccNC. Free $mb MB and install again."
        else
            # NEMESIS has already taken the old version off its list: installing again is the way back.
            log "FAIL: not enough space on /data; free $mb MB and install again. The apps are unchanged."
            toast "Not enough storage to update ccNC. Free $mb MB and install it again."
        fi
        exit 1
    fi
else
    log "space: couldn't read the free space on /data; going on"
fi

busy_on   # Home is reinstalled and restarted below: it stays quiet until post.sh is done
pm_begin
bad=""; added=""; nospace=""
for a in $APPS; do
    f=${a%%:*}; p=${a#*:}
    if pm_install "$f"; then
        log "installed $f"
        case " $before " in *" $p "*) ;; *) added="$added $p" ;; esac
    else
        log "FAIL: $f"; bad=$f; break
    fi
done
pm_end
if [ -n "$bad" ]; then
    # Undo only what this run added: on an update the apps that were there stay (NEMESIS has already taken the old
    # version off its list, so installing again is the way back).
    for p in $added; do pm uninstall "$p" >/dev/null 2>&1 && log "removed $p again"; done
    # This attempt's tool results (nothing was committed).
    [ -z "$before" ] && rm -rf "$CCNC_DIR/livepatch"
    if [ -n "$nospace" ]; then toast "Not enough storage for ccNC. Free some space and install again."
    else toast "ccNC couldn't install $bad, so nothing was changed (see NEMESIS's log)."; fi
    rm -f "$BUSY"
    exit 1
fi
# A new install (not an update): clear any default home left from before, such as an "Always" on the stock home
# tapped by mistake, so the Home key asks again and ccNC Home can be chosen. An update keeps the owner's choice
# (Setup > Theme > Home Screen changes it).
if [ -z "$before" ]; then
    r=$(home_choice clear); log "default home: $r"
fi
# ccNC Camera (its window over the stock camera screen) is opt-in since 2.1.1.3: a new install starts with it off, as
# switched off in ccNC Setup (the stock camera app keeps ccNC's restyle). An update keeps the owner's choice.
if [ -z "$before" ] || [ -n "$again" ]; then
    mkdir -p "$LP_OFF" && chmod 755 "$LP_OFF" && echo off > "$LP_OFF/camview" && chmod 644 "$LP_OFF/camview" \
        && log "ccNC Camera: off on a new install (opt-in in ccNC Setup)" \
        || log "WARNING: couldn't switch ccNC Camera off on this new install; it starts on"
fi

# NEMESIS still has steps to do after this script (LivePatch's space check, its copy of the package, the patches). If
# one fails it stops without removing the apps installed here, and preun.sh never runs. post.sh removes $INSTALLING;
# if NEMESIS's install process (this script's parent) ends while it's still there, a watcher removes what this
# install added, as above when an app fails. On an update the apps that were there stay: NEMESIS has taken the old
# version off its list by then, and installing again is the way back. The next install waits for the watcher.
mkdir -p "$CCNC_DIR" && chmod 755 "$CCNC_DIR"
{ [ -z "$before" ] || [ -n "$again" ] && echo fresh || echo update; echo $added; } > "$INSTALLING"
nem=$PPID; caller=$(cat /proc/$nem/cmdline 2>/dev/null)
case $caller in
    *nemesis*install*)
        (
            trap '' HUP
            trap 'rm -f "$INSTALLING.pid"' EXIT
            cd /
            while [ -d /proc/$nem ] && [ "$(cat /proc/$nem/cmdline 2>/dev/null)" = "$caller" ]; do sleep 2; done
            [ -f "$INSTALLING" ] || exit 0
            read -r kind < "$INSTALLING"
            unfinished "unfinished install"
            if [ "$kind" = fresh ]; then toast "ccNC couldn't finish installing, so nothing was changed (see NEMESIS's log)."
            else toast "ccNC couldn't finish updating. Install it again (see NEMESIS's log)."; fi
        ) </dev/null >/dev/null 2>&1 &
        echo $! > "$INSTALLING.pid"
        ;;
    *) log "not run by NEMESIS's installer ($caller): no clean-up if the install stops" ;;
esac
exit 0
