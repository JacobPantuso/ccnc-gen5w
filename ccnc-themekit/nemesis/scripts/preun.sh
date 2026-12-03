#!/system/bin/sh
# Removes the pack; if it was the theme in use, ccNC goes back to its default (ccNC Nebula).
. ./scripts/common.sh
rm -rf "$DEST"
now=$(content query --uri content://dev.ccnc.home.theme/theme 2>/dev/null)   # Row: 0 theme=.., accent=.., font=..
case "$now" in *"theme=pack.$ID,"*) content update --uri content://dev.ccnc.home.theme/theme --bind theme:s:nebula >/dev/null 2>&1 ;; esac
case "$now" in *"font=$ID") content update --uri content://dev.ccnc.home.theme/theme --bind font:s: >/dev/null 2>&1 ;; esac   # its font: back to ccNC's
# Its start-up video, if that's the one in use (ccNC Home's record): the generated package goes too, as the next job in the
# same NEMESIS queue, so there is one restart countdown. Root may do this; ccNC Home's own call only takes ccNC-signed apps.
# Not on an update, which runs this script too: the new version is unpacked in NEMESIS's stage folder then.
V=$APP/shared_prefs/theme_video.xml
if [ -d /data/nemesis/apps/ccnc.theme.video ] && [ -f "$V" ] && [ ! -d "/data/local/tmp/nemesis/stage/${PWD##*/}" ]; then
    while IFS= read -r l; do
        case "$l" in *"name=\"id\">$ID</string>"*)
            nemesis queue uninstall ccnc.theme.video >/dev/null 2>&1 && log "its start-up video is removed next" ;;
        esac
    done < "$V"
fi
log "removed"
exit 0
