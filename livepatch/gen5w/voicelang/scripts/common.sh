#!/system/bin/sh
# Shared by a ccNC Voice language pack's scripts (full root, cwd = the package dir). mksh + toolbox only.
export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
umask 022
ID=ccnc.voice.@LANG@   # mkvoicelang.sh fills in the language
PKG=dev.ccnc.voice
log() { echo "$ID: $1"; }
toast() {
    [ "$(getprop sys.boot_completed)" = 1 ] || return 0
    am broadcast -a com.hkmc.intent.action.TOAST -e com.hkmc.intent.extra.TOAST_MESSAGE "$1" \
        --ez com.hkmc.intent.extra.TOAST_POPUPSHOWING true >/dev/null 2>&1
}
# KB free on a mount (toolbox df: "/oem_data 991.9M 660.2M 331.7M 4096"), nothing when df's answer isn't understood
free_kb() {
    set -- $(/system/bin/df "$1" 2>/dev/null | grep "^$1 ")
    [ $# -ge 4 ] || return 1
    v=$4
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
