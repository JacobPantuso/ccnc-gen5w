#!/system/bin/sh
# ccNC HDA uninstall or update. The patched navigation stays mounted until the restart, and an unset mode means
# "on", so switch it off explicitly (never clear it). The other settings go back to their defaults.
for k in frc fow v23 scc_road scc_link; do
    setprop "persist.ccnc.hda.$k" ""
done
setprop persist.ccnc.hda.mode off
exit 0
