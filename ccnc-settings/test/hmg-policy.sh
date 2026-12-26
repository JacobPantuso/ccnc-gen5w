#!/bin/sh
# Optional argument is an HMG build/classes folder for source selection checks.
set -eu
classes=${1:-}
if [ -n "$classes" ]; then
    settings=$classes/dev/ccnc/settings
    for name in VoiceReceiver VehicleSection EvSection; do
        test -f "$settings/sections/$name.class" || { echo "Missing $name" >&2; exit 1; }
    done
    for name in EvConditioning ConditioningService CustomAmbient HudPosition VehicleSectionUsm SmartControl DemoData; do
        if find "$settings" -name "$name.class" | grep -q .; then
            echo "Unexpected standalone class $name" >&2; exit 1
        fi
    done
fi
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cat >"$tmp/Test.java" <<'JAVA'
package dev.ccnc.settings.api;
public class Test {
    public static void main(String[] args) {
        boolean standalone = args[0].equals("standalone");
        for (int type = 0; type <= 20; type++)
            assert SettingsPolicy.allowed("com.android.vehiclesettings", type, 0x27d8) == standalone;
        assert SettingsPolicy.allowed("com.hkmc.daudio.app.ev3", 16, 0) == standalone;
        for (int key : new int[]{0x2b5c, 0x2a80, 0x4ba, -1})
            assert SettingsPolicy.allowed("com.android.soundsettings", 10, key) == standalone;
        assert SettingsPolicy.allowed("com.android.themesettings", 15, 12056) == standalone;
        assert SettingsPolicy.allowed("com.android.themesettings", 15, 12050);
        assert SettingsPolicy.allowed("com.android.btsettings", 2, 0);
        assert SettingsPolicy.allowed("com.android.soundsettings", 10, 0x27d8);
    }
}
JAVA
for variant in hmgapi standalone; do
    javac --release 8 -d "$tmp" "src/$variant/SettingsPolicy.java" "$tmp/Test.java"
    java -ea -cp "$tmp" dev.ccnc.settings.api.Test "$variant"
done
echo "Settings policy passed for HMG-API and standalone"
