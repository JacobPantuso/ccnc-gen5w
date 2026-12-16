#!/system/bin/sh
# Uninstall: ccNC Voice lets go of the model before NEMESIS removes the files, and is back in English at its next start.
. ./scripts/common.sh
am force-stop "$PKG" >/dev/null 2>&1
exit 0
