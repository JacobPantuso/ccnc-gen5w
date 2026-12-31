#!/bin/bash
# The green ambient light on a rooted emulator, with a made-up car, light and stock settings app (settings/, com/).
#   ./glow.sh emulator-5584        about 7 minutes; ONLY=restart and ONLY=rest are its halves, for two emulators
set -uo pipefail
DEV=${1:?emulator serial}; case $DEV in emulator-*) ;; *) echo "emulators only"; exit 1 ;; esac
H=$(cd "$(dirname "$0")" && pwd); R=$(cd "$H/../../.." && pwd); SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
A="$SDK/platform-tools/adb -s $DEV"; C=/data/local/tmp/car
sh_() { $A shell "$@" | tr -d '\r'; }
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"; PF="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
mkdir "$W/ccnc-charge" "$W/s"; cp -R "$R/ccnc-charge/build.sh" "$R/ccnc-charge/src" "$W/ccnc-charge/"; ln -s "$R/ccnc-common" "$W/ccnc-common"
cp -R "$H/com" "$W/ccnc-charge/src/main/java/"
(cd "$W/ccnc-charge" && TARGET_SDK=25 DEBUGGABLE=1 ./build.sh >"$W/log" 2>&1) || { tail "$W/log"; exit 1; }
sign() { "$BT/apksigner" sign --ks ~/.android/debug.keystore --ks-pass pass:android --out "$2" "$1"; }
echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.hkmc.daudio.app.ev3"><application android:hasCode="false"/></manifest>' > "$W/ev.xml"
link() { "$BT/aapt2" link -o "$1" -I "$PF" --manifest "$2" --min-sdk-version 19 --target-sdk-version 25; }
link "$W/ev0.apk" "$W/ev.xml" && sign "$W/ev0.apk" "$W/ev.apk" && link "$W/s0.apk" "$H/settings/AndroidManifest.xml" &&
javac -source 8 -target 8 -Xlint:-options -bootclasspath "$PF" -d "$W/s" "$H"/settings/src/*.java && "$BT/d8" --min-api 19 --lib "$PF" --output "$W" $(find "$W/s" -name '*.class') &&
(cd "$W" && zip -qj s0.apk classes.dex) && sign "$W/s0.apk" "$W/s.apk" || exit 1

$A root >/dev/null; $A wait-for-device; sleep 1; [ "$(sh_ id -u)" = 0 ] || { echo "no root on $DEV"; exit 1; }
sh_ "pkill -f tmp/ca[r]/"
sh_ "setenforce 0; rm -rf $C /data/nemesis; mkdir -p $C/req; chmod 777 $C/req; grep -q ' /system/xbin ' /proc/mounts || mount -t tmpfs -o mode=755 tmpfs /system/xbin; for p in dev.ccnc.charge com.android.vehiclesettings com.hkmc.daudio.app.ev3; do pm uninstall \$p; done" >/dev/null
# root with an answer: the app's command goes to a file, a root loop runs it
cat > "$W/nemesis" <<'X'
#!/system/bin/sh
f=/data/local/tmp/car/req/$$; echo "$3" > $f.new; mv $f.new $f; while [ -f $f ]; do sleep 0.1; done; cat $f.out
X
cat > "$W/rootd.sh" <<'X'
cd /data/local/tmp/car/req
while :; do for f in *; do case $f in *.new|*.out|'*') ;; *) sh ./$f </dev/null >$f.out 2>&1; chmod 666 $f.out; rm -f $f ;; esac; done; sleep 0.2; done
X
$A push "$W/rootd.sh" $C/ >/dev/null; $A push "$W/nemesis" /system/xbin/ >/dev/null
sh_ "chmod 755 $C /system/xbin/nemesis; setsid sh $C/rootd.sh </dev/null >/dev/null 2>&1 &"
for a in ev s ccnc-charge/build/ccnc-charge; do $A install -r "$W/$a.apk" >/dev/null || { echo "install failed: $a"; exit 1; }; done

n=0 fail=0 M=0
sh_ "logcat -c"
ok() { n=$((n + 1)); if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: got '$2', want '$3'"; fail=1; fi; }
set_() { sh_ "cd $C; for i in $*; do echo \${i#*=} > \${i%%=*}; done"; }
light() { sh_ "am broadcast -f 32 -a test.LIGHT -p com.android.vehiclesettings --es what set $*" >/dev/null; }
pick() { sh_ "am broadcast -a com.mobis.intent.action.SCONTROL_SET_REQ -p com.android.vehiclesettings --ei type 678 --ei keyID 10753 --ei statusValue $1" >/dev/null; }
acc() { sh_ "am broadcast -f 32 -n dev.ccnc.charge/.Wake -a com.hkmc.intent.action.ACTION_ACC_STATUS_CHANGED --ei android.ibox.mode.EXTRA_ACC_STATUS $1" >/dev/null; }
xml() { sh_ "cat /data/data/com.android.vehiclesettings/shared_prefs/light.xml"; }
key_now() { xml | sed -n 's/.*name="key" value="\([0-9]*\)".*/\1/p'; }
bright_now() { xml | sed -n 's/.*name="bright" value="\([0-9]*\)".*/\1/p'; }
rgb_now() { xml | sed -n 's/.*name="rgb">\(.*\)<.*/\1/p'; }
now_() { echo "$(key_now) $(bright_now) $(rgb_now)"; }
key_() { local e=$((SECONDS + ${2:-15})); while [ "$(key_now)" != "$1" ] && [ $SECONDS -lt $e ]; do sleep 0.5; done; key_now; }
kept() { sh_ "grep -c colour /data/data/dev.ccnc.charge/shared_prefs/glow.xml 2>/dev/null"; }
back() { local e=$((SECONDS + 15)); while [ "$(kept)" = 1 ] && [ $SECONDS -lt $e ]; do sleep 0.5; done; now_; }   # given back
# logcat -c leaves recent lines behind on some images: a mark, and only what comes after it
mark() { M=$((M + 1)); sh_ "log -t FakeLight mark-$M"; }
log_() { sh_ "logcat -d -v epoch -s FakeLight" | awk -v m="mark-$M\$" 'on; $0 ~ m {on=1}'; }
sent() { log_ | grep -v owner | grep -c 'colour\|bright'; }
start() { # a car that's on, the owner's light as given, nothing charging, a new service; EXTRA: what's odd about it
    echo "== $1"; shift; acc 6; sleep 1; set_ fast=0 ac=0 soc=100 awake=1 ign=true left=30 ig3=1
    sh_ "am force-stop dev.ccnc.charge; rm -f /data/data/dev.ccnc.charge/shared_prefs/glow.xml; settings delete system ccnc_charge_light" >/dev/null
    light "$@" --ez mute false --ez refuse false --ez asleep false --ez empty false --ez losetop false; [ -n "$EXTRA" ] && light "$EXTRA"; EXTRA=; sleep 1; mark; acc 1
}
EXTRA= RED="--ei key 20769 --ei bright 9 --es rgb e9,3e,3e" OWN="20769 9 0,0,21"

# The head unit restarts in a car that's on and charging: "system ready" (5), then on (0), then BOOT_COMPLETED.
up() { sh_ "am broadcast -f 32 -n dev.ccnc.charge/.Wake -a android.intent.action.BOOT_COMPLETED" >/dev/null; }
restart() { echo "== $1"; acc 6; sleep 1; set_ fast=1 ac=0 soc=100 awake=1 ign=true left=30 ig3=1
    sh_ "am force-stop dev.ccnc.charge; rm -f /data/data/dev.ccnc.charge/shared_prefs/glow.xml; settings delete system ccnc_charge_light" >/dev/null
    light $RED --ez mute false --ez refuse false --ez asleep false --ez empty false; sleep 1; mark; }
if [ "${ONLY:-}" != rest ]; then
restart "a restart, all signals"; acc 5; acc 0; up; ok "green" "$(key_ 20767 20)" 20767
restart "a restart, only system ready heard"; acc 5; ok "green" "$(key_ 20767 20)" 20767
restart "a restart, only BOOT_COMPLETED heard"; up; ok "green" "$(key_ 20767 20)" 20767
for gap in 0 0.2 0.5 1; do restart "a restart, on $gap s after system ready"; acc 5; sleep $gap; acc 0; ok "green" "$(key_ 20767 12)" 20767; done
restart "off and on again at once"; acc 0; key_ 20767 >/dev/null; acc 6; acc 0; sleep 6; ok "green" "$(key_ 20767)" 20767
restart "a restart while it pulses, the stock app slow to answer"; acc 0; key_ 20767 >/dev/null; sleep 5
light --ez asleep true --ei key 20769; sh_ 'kill -9 $(pidof dev.ccnc.charge)'; acc 5; acc 0; up; sleep 22; light --ez asleep false --ez empty false
ok "green after all" "$(key_ 20767 30)" 20767; sleep 4; set_ fast=0; ok "and the owner's light again" "$(back)" "$OWN"
restart "a restart while it pulses, the charge over, the settings table not ready"; acc 0; key_ 20767 >/dev/null; sleep 5
light --ez empty true; set_ fast=0; sh_ 'kill -9 $(pidof dev.ccnc.charge)'; sleep 1; acc 0; sleep 9
ok "the owner's light isn't forgotten" "$(kept)" 1; light --ez empty false; ok "and comes back" "$(back)" "$OWN"
restart "ccNC updated while it pulses"; acc 0; key_ 20767 >/dev/null; sleep 5; set_ fast=0; $A install -r "$W/ccnc-charge/build/ccnc-charge.apk" >/dev/null
sh_ "am broadcast -f 32 -n dev.ccnc.charge/.Wake -a dev.ccnc.charge.WAKE" >/dev/null; ok "the owner's light" "$(back)" "$OWN"
fi
[ "${ONLY:-}" = restart ] && { [ $fail = 0 ] && echo "glow restart: $n checks passed" || echo "glow restart: FAILED"; exit $fail; }

start "DC with the car on" $RED; sleep 5
ok "not charging: untouched" "$(sent)" 0
set_ fast=1; ok "green" "$(key_ 20767)" 20767; sleep 17
log_ | sed -n 's/^ *\([0-9.]*\).*FakeLight: bright \([0-9]*\).*/\1 \2/p' > "$W/b"
ok "only the owner's 9 and off" "$(cut -d' ' -f2 "$W/b" | sort -nu | tr '\n' ' ')" "1 9 "
ok "by turns" "$(awk 'NR>1 && $2==p{n++} {p=$2} END{print n+0}' "$W/b")" 0
ok "every two seconds" "$(awk 'NR==1{a=$1} {b=$1} END{r=(b-a)/(NR-1); print (r>1.8 && r<2.4) ? "yes" : r}' "$W/b")" yes
off() { local e=$((SECONDS + 8)); while [ "$(bright_now)" != 1 ] && [ $SECONDS -lt $e ]; do sleep 0.1; done; }   # stop it while it's off
off
set_ fast=0; ok "unplugged: the owner's light" "$(back)" "$OWN"; sleep 3; mark; sleep 5
ok "then nothing more is sent" "$(sent)" 0

start "AC, then the car is switched off" $RED; set_ ac=1; ok "green" "$(key_ 20767)" 20767; sleep 3; off
acc 6; ok "switched off: the owner's light" "$(back)" "$OWN"; sleep 4
ok "the service is gone" "$(sh_ dumpsys activity services dev.ccnc.charge | grep -c 'ServiceRecord.*GlowService')" 0

start "the switch in Setup" $RED; sh_ "settings put system ccnc_charge_light 0"; set_ fast=1; sleep 6; ok "off: untouched" "$(key_now)" 20769
sh_ "settings put system ccnc_charge_light 1"; ok "on: green" "$(key_ 20767)" 20767; sleep 3; off
sh_ "settings put system ccnc_charge_light 0"; ok "off again: the owner's light" "$(back)" "$OWN"

start "the owner picks a colour" $RED; set_ fast=1; key_ 20767 >/dev/null; sleep 4; off; pick 20762; sleep 1
ok "theirs stays, their brightness is back" "$(back)" "20762 9 0,0,1a"; sleep 7; ok "no green again in this charge" "$(key_now)" 20762
set_ fast=0; sleep 12; set_ fast=1; ok "but in the next one" "$(key_ 20767)" 20767

start "the owner sets the brightness" $RED; set_ fast=1; key_ 20767 >/dev/null; sleep 4; light --ei bright 2; sleep 1
ok "theirs stays, their colour is back" "$(back)" "20769 2 0,0,21"

start "killed halfway" $RED; set_ fast=1; key_ 20767 >/dev/null; sleep 4; off; set_ fast=0; sh_ 'kill -9 $(pidof dev.ccnc.charge)'; sleep 1; acc 1
ok "the next start gives the owner's light back" "$(back)" "$OWN"

start "a custom colour" --ei key 772 --ei bright 11 --es rgb ff,30,17; set_ fast=1; ok "green" "$(key_ 20767)" 20767; sleep 3; off
set_ fast=0; ok "the very same colour" "$(back)" "772 11 ff,30,17"

lower_now() { xml | sed -n 's/.*name="lower">\(.*\)<.*/\1/p'; }
start "a custom dual colour the stock app no longer knows" --ei key 779 --ei bright 9 --es rgb 1c8,13c,13c --es lower aa,bb,cc; set_ fast=1; ok "green" "$(key_ 20767)" 20767; sleep 5; off
set_ fast=0; ok "the upper zone as it was" "$(back)" "779 9 1c8,13c,13c"; ok "the lower zone too" "$(lower_now)" "aa,bb,cc"

start "a dual theme whose upper zone is missed" --ei key 20774 --ei bright 9 --es rgb 0,0,26 --es lower 7,7,7; set_ fast=1; ok "green" "$(key_ 20767)" 20767; sleep 5; off
light --ez losetop true; set_ fast=0; sleep 6; ok "the whole theme" "$(back) $(lower_now)" "20774 9 0,0,26 7,7,7"

EXTRA="--ez mute true"; start "reports only in the car's log" $RED; set_ fast=1; ok "green" "$(key_ 20767 25)" 20767; sleep 3
set_ fast=0; ok "the owner's light" "$(back)" "$OWN"

start "the owner's light is off" --ei key 20769 --ei bright 1; set_ fast=1; sleep 9; ok "left off" "$(key_now) $(bright_now)" "20769 1"

EXTRA="--ez refuse true"; start "a car that doesn't take the green" $RED; set_ fast=1; sleep 14; ok "the owner's light" "$(key_now) $(bright_now) $(kept)" "20769 9 0"
mark; sleep 5; ok "not tried over and over" "$(sent)" 0
acc 6; sh_ "pkill -f tmp/ca[r]/"
ok "no crash" "$(sh_ logcat -d -b crash | grep -c 'dev.ccnc.charge')" 0
[ $fail = 0 ] && echo "glow: $n checks passed" || echo "glow: FAILED"; exit $fail
