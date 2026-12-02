#!/system/bin/sh
# Clear ccNC HDA's settings. The patched navigation stays mounted until the restart, so go back to watch-only now.
for k in mode frc fow v23 scc_road scc_link; do
    setprop "persist.ccnc.hda.$k" ""
done
rm -f /data/property/persist.ccnc.hda.*
exit 0
