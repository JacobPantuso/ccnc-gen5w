#!/system/bin/sh
# ccNC HDA: launching the package cycles persist.ccnc.hda.mode on -> off -> log -> on (unset = on).
# The navigation re-reads it within 2 seconds; no restart needed.
case "$(getprop persist.ccnc.hda.mode)" in
    off) next=log ;;
    log) next=on ;;
    *) next=off ;;
esac
setprop persist.ccnc.hda.mode "$next"
log -t ccncHDA "mode set to $next from NEMESIS Manager"
echo "ccNC HDA mode: $next"
