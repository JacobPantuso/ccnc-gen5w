#!/system/bin/sh
# Shared by the ccNC Voice package scripts (full root, cwd = the package dir). mksh + toolbox only.
export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
umask 022
ID=ccnc.voice
PKG=dev.ccnc.voice
APK=files/voice.apk
# The voice button step's record (bin/lp-voicekey writes it; ccNC Home's VoiceKey reads it)
VK_RECORD=/data/ccnc/livepatch/voicekey
log() { echo "ccNC Voice: $1"; }
toast() {
    [ "$(getprop sys.boot_completed)" = 1 ] || return 0
    am broadcast -a com.hkmc.intent.action.TOAST -e com.hkmc.intent.extra.TOAST_MESSAGE "$1" \
        --ez com.hkmc.intent.extra.TOAST_POPUPSHOWING true >/dev/null 2>&1
}
# Voice isn't installed as far as NEMESIS knows (a failed update has already taken the old version out of its list): the
# app goes too, as an uninstall (scripts/preun.sh) does.
gone() {
    [ -d /data/nemesis/apps/$ID ] && return 0
    pm path "$PKG" 2>/dev/null | grep -q package: || return 0
    am force-stop "$PKG" >/dev/null 2>&1
    pm uninstall "$PKG" >/dev/null 2>&1 && log "app removed: the package isn't installed"
}
size_of() { set -- $(/system/bin/ls -l "$1" 2>/dev/null); case $4 in ''|*[!0-9]*) echo 0 ;; *) echo "$4" ;; esac; }
# KB free (free_kb) or in all (size_kb) on a mount ($1, default /data; toolbox df: "/data 991.9M 660.2M 331.7M 4096"),
# nothing when df's answer isn't understood.
free_kb() { df_kb "${1:-/data}" 4; }
size_kb() { df_kb "${1:-/data}" 2; }
df_kb() {
    m=$1; c=$2
    set -- $(/system/bin/df "$m" 2>/dev/null | grep "^$m ")
    [ $# -ge 4 ] || return 1
    eval v=\${$c}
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
