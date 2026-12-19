#!/system/bin/sh
# Checks, before NEMESIS commits anything: the pack's files must land on /oem_data, where NEMESIS's storage feature keeps
# installed packages (NEMESIS 1.17.4, which the pack requires; this checks the mount and the link too); without it they'd
# go on /data, three times over while installing.
. ./scripts/common.sh
case "$(/system/bin/ls -ld /data/nemesis/apps 2>/dev/null)" in *" -> /data/nemesis/storage/"*) ok=1 ;; *) ok= ;; esac
if [ -z "$ok" ] || ! grep -q " /data/nemesis/storage " /proc/mounts; then
    log "FAIL: NEMESIS doesn't keep packages on /oem_data (no /data/nemesis/storage mount, or apps isn't linked to it; NEMESIS 1.17.4, then a restart)."
    toast "ccNC Voice needs NEMESIS's extra storage. Restart, then update NEMESIS if this repeats."
    exit 1
fi
# NEMESIS copies this folder (the stage, already there) into its installed packages: the files again (their size in
# MB, from mkvoicelang.sh), plus 20 MB.
if free=$(free_kb /oem_data) && [ -n "$free" ]; then
    need=$(((@SIZE_MB@ + 20) * 1024))
    log "space: $((free / 1024)) MB free on /oem_data, $((need / 1024)) MB needed"
    if [ "$free" -lt "$need" ]; then
        log "FAIL: not enough space on /oem_data; free $(((need - free) / 1024 + 1)) MB and install again."
        toast "Not enough storage for this ccNC Voice language. Free some space and install again."
        exit 1
    fi
fi
# An update replaces the files under a running Voice: stop it (it starts again on the next button press).
am force-stop "$PKG" >/dev/null 2>&1
exit 0
