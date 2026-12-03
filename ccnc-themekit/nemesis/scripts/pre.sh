#!/system/bin/sh
. ./scripts/common.sh
case "$ID" in ""|*[!a-z0-9_-]*) fail "This theme package is damaged." ;; esac
[ -n "$(home_uid)" ] && [ -d "$APP" ] || fail "Install ccNC first."
exit 0
