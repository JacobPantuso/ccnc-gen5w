#!/system/bin/sh
# Shared by the ccNC for Gen5W scripts (full root, cwd = the package dir). mksh + toolbox only.
export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
umask 022
ID=ccnc.gen5w
# file:package, Home last (it's the one people open first)
APPS="settings:dev.ccnc.settings climate:dev.ccnc.climate media:dev.ccnc.media weather:dev.ccnc.weather phone:dev.ccnc.phone radio:dev.ccnc.radio voicememo:dev.ccnc.voicememo profile:dev.ccnc.profile ev:dev.ccnc.ev phev:dev.ccnc.phev navi:dev.ccnc.navi storage:dev.ccnc.storage camera:dev.ccnc.camera automation:dev.ccnc.automation dog:dev.ccnc.dog charge:dev.ccnc.charge home:dev.ccnc.home"
LISTENER=dev.ccnc.home/dev.ccnc.home.MediaNotificationBlocker
# Files LivePatch changes that HMG-API's hook map checks by md5: HMG-API takes /data/hmgapi/stock/<path> as the
# stock file, so its hooks stay on. Our copies are recorded in $HS_MARKS (md5 per file) so uninstall removes only ours.
HMG_FILES="/system/framework/automotive-service.odex /system/app/RightScreenHome.odex"
HS_MARKS=/data/ccnc/hmgapi-stock

log() { echo "ccNC: $1"; }
# To NEMESIS's log (stdout) and logcat: for a background step, whose stdout goes nowhere.
say() { log "$1"; /system/bin/log -t ccNC "$1" >/dev/null 2>&1; }

toast() {
    [ "$(getprop sys.boot_completed)" = 1 ] || return 0
    am broadcast -a com.hkmc.intent.action.TOAST -e com.hkmc.intent.extra.TOAST_MESSAGE "$1" \
        --ez com.hkmc.intent.extra.TOAST_POPUPSHOWING true >/dev/null 2>&1
}

wait_android() {
    n=0
    while [ "$(getprop sys.boot_completed)" != 1 ]; do
        n=$((n + 1)); [ $n -gt 90 ] && return 1; sleep 2
    done
    return 0
}

md5_of() { set -- $(md5 "$1" 2>/dev/null); echo "$1"; }

# This unit's package manager only accepts OEM-allowlisted signers while sys.boot_completed=1: drop it to 0 once
# around all the pm installs (as NEMESIS does) and always put it back, even if the script is cut off.
pm_begin() { trap 'setprop sys.boot_completed 1' EXIT; setprop sys.boot_completed 0; }
pm_end() { setprop sys.boot_completed 1; trap - EXIT; }
pm_install() {
    # A copy cut short (no space left) would stay behind and take more of the space that's missing.
    cp "files/apks/$1.apk" "/data/local/tmp/ccnc-$1.apk" || { rm -f "/data/local/tmp/ccnc-$1.apk"; nospace=1; log "$1: couldn't copy the apk"; return 1; }
    chmod 644 "/data/local/tmp/ccnc-$1.apk"
    r=$(pm install -r "/data/local/tmp/ccnc-$1.apk" 2>&1)
    rm -f "/data/local/tmp/ccnc-$1.apk"
    echo "$r"
    case $r in *Success*) return 0 ;; esac
    case $r in *INSUFFICIENT_STORAGE*) nospace=1 ;; esac
    case $r in *INCONSISTENT_CERTIFICATES*) log "$1: the installed copy is signed with another key (a build from another machine?)";; esac
    return 1
}
installed() { pm path "$1" 2>/dev/null | grep -q "^package:"; }

# Files of ours in /data/ccnc: tool results (livepatch/), the HMG-API stock-copy records (hmgapi-stock/), the
# developer-menu tools (verify.sh, nemesis-d) and, between an uninstall and the restart, uninstall-pending.
CCNC_DIR=/data/ccnc
PENDING=$CCNC_DIR/uninstall-pending
# Written by pre.sh once the apps are in, removed by post.sh: still there once NEMESIS's install process has ended means
# NEMESIS stopped after pre.sh (pre.sh's watcher then removes the apps that install added). Line 1 fresh|update,
# line 2 the packages that install added.
INSTALLING=$CCNC_DIR/install-unfinished
# While pre.sh / post.sh run ("boot <id>"): ccNC Home shows none of its screens (dev.ccnc.home.Intro).
BUSY=$CCNC_DIR/busy
busy_on() { mkdir -p "$CCNC_DIR" && chmod 755 "$CCNC_DIR" && echo "boot $(cat /proc/sys/kernel/random/boot_id 2>/dev/null)" > "$BUSY" && chmod 644 "$BUSY"; }

# Bytes in a file, 0 when unknown (toolbox ls -l: mode owner group size date time name).
size_of() { set -- $(/system/bin/ls -l "$1" 2>/dev/null); case $4 in ''|*[!0-9]*) echo 0 ;; *) echo "$4" ;; esac; }
# Column $1 of toolbox df for /data in KB (2 size, 4 free), nothing when df's answer isn't understood
# ("/data 991.9M 660.2M 331.7M 4096"). /system/bin's df and ls: another package's busybox in /data/nemesis/bin prints
# other columns.
data_kb() {
    c=$1
    set -- $(/system/bin/df /data 2>/dev/null | grep "^/data ")
    [ $# -ge "$c" ] || return 1
    shift $((c - 1)); v=$1
    case $v in *[KMG]) u=${v#"${v%?}"}; n=${v%?} ;; *) return 1 ;; esac
    i=${n%%.*}; f=0
    case $n in *.*) f=${n#*.}; f=${f%"${f#?}"} ;; esac
    case "$i$f" in ''|*[!0-9]*) return 1 ;; esac
    case $u in
        K) echo "$i" ;;
        M) echo $((i * 1024 + f * 1024 / 10)) ;;
        G) echo $((i * 1048576 + f * 1048576 / 10)) ;;
    esac
}
# Steps turned off in ccNC Setup (General > ccNC System Changes): one file per step name. The step tools leave that
# file stock; kept over updates, removed with the rest of /data/ccnc on uninstall.
LP_OFF=$CCNC_DIR/lp-off
# step:target, for the developer menu's records
STEPS="volume:/system/framework/automotive-service.odex sideosd:/system/app/RightScreenHome.odex climate:/system/app/HKMC_Climate.odex usbfiles:/system/app/HKMC_USBMusic.odex lowbattery:/system/app/HKMC_TAppEV3.odex callpopup:/system/app/HKMC_BtPhoneContacts.odex navimap:/system/app/HKMC_Navi_ExSL.odex drivemode:/system/app/HKMC_VehicleSetting.odex consent:/system/priv-app/SystemUI.odex welcome:/system/app/WelcomeGoodbye.apk rearcam:/system/app/HKMC_RearCamera.apk valet:/system/app/HKMC_TAppVRM.apk"
# The start-up screen step. HMG-API's maps don't list SystemUI.odex (hmgapi-src, CEEV.CAN 250818); should a map on
# this unit list it, post.sh keeps a stock copy for it like for $HMG_FILES.
CONSENT_FILE=/system/priv-app/SystemUI.odex

# Home's notification listener (removes the Gen5W media popups and the boot "Media off" notice).
listener_on() {
    cur=$(settings get secure enabled_notification_listeners 2>/dev/null)
    [ "$cur" = "null" ] && cur=""
    case ":$cur:" in *":$LISTENER:"*) return 0;; esac
    if [ -z "$cur" ]; then new=$LISTENER; else new="$cur:$LISTENER"; fi
    settings put secure enabled_notification_listeners "$new"
}
listener_off() {
    cur=$(settings get secure enabled_notification_listeners 2>/dev/null)
    case ":$cur:" in *":$LISTENER:"*) ;; *) return 0;; esac
    new=""; old_ifs=$IFS; IFS=:
    for l in $cur; do [ -n "$l" ] && [ "$l" != "$LISTENER" ] && new="${new:+$new:}$l"; done
    IFS=$old_ifs
    settings put secure enabled_notification_listeners "$new"
}

# The default home screen (the "Always" answer in Android's Home chooser). Android keeps it with the set of home apps
# it was chosen from, and an uninstall only drops the removed app's own: an "Always" on the stock home survived
# uninstalling and reinstalling ccNC, and the Gen5W setup has no screen to clear it. dev.ccnc.common.HomeChoice (in
# every ccNC apk) clears it as root through the package service: home_choice status|clear, using ccNC Home's apk.
home_choice() {
    a=$(pm path dev.ccnc.home 2>/dev/null); a=${a#package:}
    [ -n "$a" ] || { echo "ccNC Home isn't installed"; return 1; }
    b=$BOOTCLASSPATH
    [ -n "$b" ] || while read x y z; do [ "$x" = export ] && [ "$y" = BOOTCLASSPATH ] && b=$z; done < /init.environ.rc
    BOOTCLASSPATH=$b ANDROID_ROOT=/system ANDROID_DATA=/data CLASSPATH=$a app_process /system/bin dev.ccnc.common.HomeChoice "$1" 2>&1
}
