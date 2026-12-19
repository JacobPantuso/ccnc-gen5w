#!/system/bin/sh
# Checks, before NEMESIS commits anything: ccNC Voice's speech files (files/voice, about 120 MB) must land on /oem_data,
# where NEMESIS's storage feature keeps installed packages (/data/nemesis/apps -> /data/nemesis/storage = /oem_data;
# NEMESIS 1.17.4, which the package requires; this checks the mount and the link too); without it they'd go on /data,
# three times over while installing. On a refusal a Voice that NEMESIS no longer lists (an update whose old version is
# already out) goes entirely (common.sh gone), so the car matches "not installed".
# The app itself goes in at postinstall (scripts/post.sh), once the files are in place.
. ./scripts/common.sh
n=0
while [ "$(getprop sys.boot_completed)" != 1 ]; do
    n=$((n + 1)); [ $n -gt 90 ] && { log "FAIL: Android isn't up yet; install again once the home screen shows."; gone; exit 1; }
    sleep 2
done

# The storage mounted, and the installed packages' folder moved onto it (a link; a move that failed leaves it on /data
# until the next boot).
case "$(/system/bin/ls -ld /data/nemesis/apps 2>/dev/null)" in *" -> /data/nemesis/storage/"*) ok=1 ;; *) ok= ;; esac
if [ -z "$ok" ] || ! grep -q " /data/nemesis/storage " /proc/mounts; then
    log "FAIL: NEMESIS doesn't keep packages on /oem_data (no /data/nemesis/storage mount, or apps isn't linked to it; NEMESIS 1.17.4, then a restart)."
    toast "ccNC Voice needs NEMESIS's extra storage. Restart, then update NEMESIS if this repeats."
    gone
    exit 1
fi
# /oem_data: NEMESIS copies this folder (the stage, already there) into its installed packages: the speech files
# again, plus 30 MB to spare.
if free=$(free_kb /oem_data) && [ -n "$free" ]; then
    need=$((150 * 1024))
    log "space: $((free / 1024)) MB free on /oem_data, $((need / 1024)) MB needed"
    if [ "$free" -lt "$need" ]; then
        log "FAIL: not enough space on /oem_data; free $(((need - free) / 1024 + 1)) MB and install again."
        toast "Not enough storage for ccNC Voice. Free some space and install again."
        gone
        exit 1
    fi
fi
# /data: the app's copy, its install and its code (the app's size each), 20 MB to spare, and Android's own floor, which
# pm refuses to go below (10% of /data, at most 500 MB; 100 MB at least, as the ccNC package counts it).
k=$(($(size_of "$APK") / 1024))
[ $k -gt 0 ] || { log "FAIL: no $APK in the package"; gone; exit 1; }
floor=$((100 * 1024))
if size=$(size_kb /data) && [ -n "$size" ]; then
    a=$((size / 10)); [ $a -gt $((500 * 1024)) ] && a=$((500 * 1024)); [ $a -gt $floor ] && floor=$a
fi
if free=$(free_kb /data) && [ -n "$free" ]; then
    need=$((k * 3 + 20 * 1024 + floor))
    log "space: $((free / 1024)) MB free on /data, $((need / 1024)) MB needed"
    if [ "$free" -lt "$need" ]; then
        log "FAIL: not enough space on /data; free $(((need - free) / 1024 + 1)) MB and install again."
        toast "Not enough storage for ccNC Voice. Free some space and install again."
        gone
        exit 1
    fi
fi
# An update replaces the speech files under a running Voice: stop it (it starts again on the next button press).
am force-stop "$PKG" >/dev/null 2>&1
exit 0
