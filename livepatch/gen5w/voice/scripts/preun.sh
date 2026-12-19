#!/system/bin/sh
# Uninstall (from NEMESIS's My Packages, or ccNC Setup's ccNC Voice switch): the app goes; NEMESIS then removes the
# package folder, speech files included, and takes the voice button's patch out (at the restart it asks for): the
# button goes back to the car. The step's record goes, so after that restart ccNC Home leaves the button alone. On an
# update (NEMESIS stages the new version first) nothing is removed: the new post.sh installs over the app.
. ./scripts/common.sh
STAGE=/data/local/tmp/nemesis/stage/$ID
caller=$(cat /proc/$PPID/cmdline 2>/dev/null)
case $caller in
    *uninstall*) ;;
    *) if grep -q "^id=$ID\$" "$STAGE/NEMESIS.data" 2>/dev/null; then log "update: keeping the app"; exit 0; fi ;;
esac
am force-stop "$PKG" >/dev/null 2>&1
pm uninstall "$PKG" >/dev/null 2>&1 && log "app removed"
rm -f "$VK_RECORD" && log "voice button: back to the car after the restart"
exit 0
