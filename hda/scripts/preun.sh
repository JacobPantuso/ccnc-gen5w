#!/system/bin/sh
# Clear ccNC HDA's settings. The patched navigation stays mounted until the restart, so turn it off now.
setprop persist.ccnc.hda.mode off
for k in mode frc fow v23 scc_road scc_link; do
    setprop "persist.ccnc.hda.$k" ""
done
rm -f /data/property/persist.ccnc.hda.*
exit 0
