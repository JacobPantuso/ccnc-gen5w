#!/bin/bash
# The whole charging screen on a rooted emulator (a google_apis image, 1920 x 720), with a made-up car: the switch-off
# broadcast wakes the app, the app starts the real chargescreen.sh as root, and that lights, shows and gives back.
#   ./run.sh emulator-5572 [out dir for pictures]      about 5 minutes: the script's own waiting times are real
set -uo pipefail
DEV=${1:?emulator serial}; OUT=${2:-$(mktemp -d)}; mkdir -p "$OUT"
case $DEV in emulator-*) ;; *) echo "emulators only"; exit 1 ;; esac
H=$(cd "$(dirname "$0")" && pwd); R=$(cd "$H/../../.." && pwd); SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
A="$SDK/platform-tools/adb -s $DEV"; C=/data/local/tmp/car
sh_() { $A shell "$@" | tr -d '\r'; }

# The app as a test build with the made-up HEVManager (in a copy: the car build stays as it is), and a stand-in for the
# stock EV app, whose presence tells the app this is an EV.
mkdir "$W/ccnc-charge"; cp -R "$R/ccnc-charge/build.sh" "$R/ccnc-charge/src" "$W/ccnc-charge/"; ln -s "$R/ccnc-common" "$W/ccnc-common"
cp -R "$H/com" "$W/ccnc-charge/src/main/java/"
(cd "$W/ccnc-charge" && TARGET_SDK=25 DEBUGGABLE=1 ./build.sh >"$W/log" 2>&1) || { tail "$W/log"; exit 1; }
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"; PF="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.hkmc.daudio.app.ev3"><application android:hasCode="false"/></manifest>' > "$W/ev.xml"
"$BT/aapt2" link -o "$W/ev0.apk" -I "$PF" --manifest "$W/ev.xml" --min-sdk-version 19 --target-sdk-version 25 &&
"$BT/apksigner" sign --ks ~/.android/debug.keystore --ks-pass pass:android --out "$W/ev.apk" "$W/ev0.apk" || exit 1

$A root >/dev/null; $A wait-for-device; sleep 1; [ "$(sh_ id -u)" = 0 ] || { echo "no root on $DEV"; exit 1; }
sh_ "pkill -f chargescree[n]"; sh_ "pkill -f tmp/ca[r]/"   # on their own: pkill would find the rest of the line too
sh_ "setenforce 0; rm -rf $C /data/ccnc /data/nemesis; mkdir -p $C/req /data/ccnc /data/nemesis/apps/ccnc.gen5w/bin; chmod 777 $C/req; grep -q " /system/xbin " /proc/mounts || mount -t tmpfs -o mode=755 tmpfs /system/xbin
settings put global stay_on_while_plugged_in 0; settings put system screen_off_timeout 1800000; cmd overlay enable com.android.internal.systemui.navbar.gestural; locksettings set-disabled true; pm uninstall dev.ccnc.charge" >/dev/null
cat > "$W/nemesis" <<'X'
#!/system/bin/sh
f=/data/local/tmp/car/req/$$; echo "$3" > $f.new; mv $f.new $f; while [ -f $f ]; do sleep 0.1; done
X
cat > "$W/rootd.sh" <<'X'
export CHARGE_TEST=/data/local/tmp/car/car.sh
cd /data/local/tmp/car/req
while :; do for f in *; do case $f in *.new|'*') ;; *) sh ./$f </dev/null >/dev/null 2>&1; rm -f $f ;; esac; done; sleep 0.2; done
X
echo 'echo $$ > /data/ccnc/dog/pid; while :; do sleep 1; done' > "$W/dogmode.sh"
echo 'cd /data/local/tmp/car; while [ -f climb ]; do sleep $1; read s < soc; echo $((s+1)) > soc; done' > "$W/climb.sh"
$A push "$H/car.sh" "$W/rootd.sh" "$W/dogmode.sh" "$W/climb.sh" $C/ >/dev/null; $A push "$W/nemesis" /system/xbin/ >/dev/null
$A push "$R/livepatch/gen5w/template/bin/chargescreen.sh" /data/nemesis/apps/ccnc.gen5w/bin/ >/dev/null
sh_ "chmod 755 /data/ccnc /data/nemesis /data/nemesis/* /data/nemesis/apps/* /data/nemesis/apps/*/bin /system/xbin/nemesis; chmod 755 $C; setsid sh $C/rootd.sh </dev/null >/dev/null 2>&1 &"
$A install -r "$W/ev.apk" >/dev/null && $A install -r "$W/ccnc-charge/build/ccnc-charge.apk" >/dev/null || { echo "install failed"; exit 1; }
[ "$(sh_ "ls $C/car.sh /system/xbin/nemesis /data/nemesis/apps/ccnc.gen5w/bin/chargescreen.sh 2>/dev/null | wc -l")" = 3 ] || { echo "setup failed"; exit 1; }
sh_ "logcat -c"

n=0 fail=0
ok() { n=$((n + 1)); if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: got '$2', want '$3'"; fail=1; fi; }
set_() { sh_ "cd $C; for i in $*; do echo \${i#*=} > \${i%%=*}; done"; }
lit() { case "$(sh_ dumpsys power | grep mWakefulness=)" in *Awake*) echo on ;; *) echo off ;; esac; }
front() { case "$(sh_ dumpsys activity activities | grep -m1 mResumedActivity)" in *dev.ccnc.charge*) echo charge ;; *) echo other ;; esac; }
now_() { echo "$(front) $(lit)"; }
# The limits are generous: on a busy Mac the emulator takes many seconds for one round of the script.
until_() { local e=$((SECONDS + $2)); while [ "$(now_)" != "$1" ] && [ $SECONDS -lt $e ]; do sleep 1; done; now_; }
acc() { sh_ "am broadcast -a com.hkmc.intent.action.ACTION_ACC_STATUS_CHANGED --ei android.ibox.mode.EXTRA_ACC_STATUS $1" >/dev/null; }
shot() { $A exec-out screencap -p > "$OUT/$1.png"; }
climb() { sh_ "setsid sh $C/climb.sh $1 </dev/null >/dev/null 2>&1 &"; }   # setsid: else adb waits for it
start() { # a fresh car, switched off with the display dark; $*: what differs
    echo "== $1"; shift
    set_ ign=true acc=0 door=0 awake=1 ig3=0 soc=152 left=18 fast=0 ac=0 l1=0 climb=1; sh_ "rm -f $C/calls"
    sh_ "input keyevent 224; am start -a android.intent.action.MAIN -c android.intent.category.HOME" >/dev/null
    set_ "$@"; acc 6; sleep 2; set_ ign=false acc=6; sh_ "input keyevent 223"
}
gone() { set_ ign=true; sh_ "rm -f $C/climb"; local e=$((SECONDS + 120)); while [ "$(sh_ "[ -f /data/ccnc/charge/pid ] && echo y")" = y ] && [ $SECONDS -lt $e ]; do sleep 1; done
    ok "the script ends once the car is on" "$(sh_ "[ -f /data/ccnc/charge/pid ] && echo y")" ""; }
calls() { sh_ "grep -c '$1' $C/calls 2>/dev/null" | head -1; }

# The installer's wake-up (post.sh): a never-opened app gets no broadcasts before it.
sh_ "am broadcast -f 32 -n dev.ccnc.charge/.Wake -a dev.ccnc.charge.WAKE" >/dev/null

start "DC, plugged in before switch-off, then unplugged" fast=1; climb 9
ok "shown and lit" "$(until_ "charge on" 120)" "charge on"; sleep 2; shot 1-start
sleep 5; $A shell screenrecord --time-limit 10 --bit-rate 8000000 /sdcard/v.mp4; $A pull /sdcard/v.mp4 "$OUT/charging-1920.mp4" >/dev/null
sleep 25; for i in 1 2 3; do shot 2-range-$i; done; ok "IG3 was asked for" "$(calls "hev 39 i32 1")" 1
sleep 45; for i in 1 2 3 4 5; do shot 3-power-$i; done
sh_ "wm size 1280x720"; sleep 4; for i in 1 2 3 4 5; do shot 4-1280-$i; done; sh_ "rm -f $C/climb"; sleep 10; set_ soc=200; sleep 5; shot 5-1280-100; sh_ "wm size reset"; sleep 2
ok "still shown and lit" "$(now_)" "charge on"
set_ fast=0; ok "unplugged: gone and dark" "$(until_ "other off" 120)" "other off"
e=$((SECONDS + 60)); while [ "$(sh_ cat $C/ig3)" != 0 ] && [ $SECONDS -lt $e ]; do sleep 1; done; ok "IG3 given back" "$(sh_ cat $C/ig3)" 0
set_ fast=1 climb=1; ok "plugged in again: back" "$(until_ "charge on" 120)" "charge on"
sh_ "input tap 900 300"; ok "a tap: gone and dark" "$(until_ "other off" 120)" "other off"
sleep 10; ok "and stays so for this charge" "$(now_)" "other off"; gone

sh_ "settings delete system ccnc_charge_screen_ac" >/dev/null
start "AC" ac=1; sleep 20; ok "stays dark" "$(now_)" "other off"
ok "nothing was sent to the car" "$(calls .)" ""; set_ ac=0 fast=1
ok "DC later on" "$(until_ "charge on" 120)" "charge on"
set_ ign=true acc=1; until_ "other on" 120 >/dev/null; sleep 5; ok "switched on: gone, the display stays on" "$(now_)" "other on"; gone

sh_ "settings put system ccnc_charge_screen_ac 1"
start "AC, switched on in Setup" ac=1 left=560; ok "shown and lit" "$(until_ "charge on" 120)" "charge on"; sleep 40; shot 6-ac
ok "still there" "$(now_)" "charge on"; set_ ac=0; ok "unplugged: gone and dark" "$(until_ "other off" 120)" "other off"
set_ l1=1; ok "a household socket" "$(until_ "charge on" 120)" "charge on"; set_ l1=0; ok "gone and dark" "$(until_ "other off" 120)" "other off"; gone
sh_ "settings delete system ccnc_charge_screen_ac" >/dev/null

start "Dog Mode comes up during a charge" fast=1; ok "shown" "$(until_ "charge on" 120)" "charge on"
sh_ "mkdir -p /data/ccnc/dog; setsid sh $C/dogmode.sh </dev/null >/dev/null 2>&1 &"
until_ "other on" 120 >/dev/null; sleep 5; ok "gone, the display is Dog Mode's" "$(now_) $(calls "power 10 i32 0")" "other on 0"
sh_ "kill \$(cat /data/ccnc/dog/pid); rm /data/ccnc/dog/pid"; ok "back after it" "$(until_ "charge on" 120)" "charge on"
set_ awake=0; ok "the car stops reporting: gone and dark" "$(until_ "other off" 120)" "other off"; gone

start "the script is killed" fast=1; ok "shown" "$(until_ "charge on" 120)" "charge on"
sh_ "kill -9 \$(cat /data/ccnc/charge/pid)"; ok "the app gives the display back" "$(until_ "other off" 120)" "other off"
set_ ign=true

ok "no crash" "$(sh_ "logcat -d | grep -A2 'FATAL EXC' | grep -c ccnc")" 0
sh_ cat /data/ccnc/charge/log > "$OUT/charge.log"
[ $fail = 0 ] && echo "emulator: $n checks passed, pictures in $OUT" || echo "emulator: FAILED, pictures in $OUT"
exit $fail
