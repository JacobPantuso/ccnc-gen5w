#!/system/bin/sh
# ccNC theme pack scripts (shared by every pack; full root, cwd = the package dir). The pack itself is files only.
export PATH=/data/nemesis/bin:/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin
umask 022
ID=$(cat files/PACK_ID)
APP=/data/data/dev.ccnc.home
DEST=$APP/files/themes/$ID

log() { echo "ccNC theme $ID: $1"; }

# ccNC Home's Linux user id (owner of the pack files, so Home can serve them to the other ccNC apps).
# Head unit: mksh + toolbox only. No cut, sed, awk, head, tail, tr or printf, so this reads Android's own package list.
home_uid() {
    while read -r name uid rest; do
        [ "$name" = dev.ccnc.home ] && { echo "$uid"; return 0; }
    done < /data/system/packages.list
}

# A failure the owner can read: NEMESIS shows it with the failed install.
fail() { log "FAIL: $1"; nemesis ui error "$1" >/dev/null 2>&1; exit 1; }
