#!/bin/bash
# Runs livepatch/gen5w/template/bin/chargescreen.sh against the made-up car in car.sh, on a clock of its own. Needs mksh,
# the unit's shell. Every scenario runs at the same time; ONLY="dc ac" runs just those. Then ChargeTest (plain Java).
set -uo pipefail
cd "$(dirname "$0")"
H=$PWD; S=$H/../../livepatch/gen5w/template/bin/chargescreen.sh
SH=$(command -v mksh) || { echo "charge-test: no mksh, skipped"; exit 0; }
T=$(mktemp -d); trap 'pkill -f "tail -n .1 -f $T/"; pkill -f "$T/dogsleep"; [ -n "${KEEP:-}" ] && echo "kept $T" || rm -rf "$T"' EXIT
LIT='power 10 i32 1' DARK='power 10 i32 0' IG3='hev 39 i32 1' IG3OFF='hev 39 i32 0' BYE='am force-stop com.mobis.welcome'
want() { [ -z "${ONLY:-}" ] && return; case " $ONLY " in *" $1 "*) return 0 ;; esac; return 1; }
run() { # name, end time, scenario (the body of tick), what (watch)
    want "$1" || return 0
    local c=$T/$1; mkdir -p "$c/ccnc/charge" "$c/ccnc/dog" "$c/files" "$c/proc/sys/kernel/random"
    echo boot-1 > "$c/proc/sys/kernel/random/boot_id"; echo "0.00 0" > "$c/proc/uptime"
    for f in events calls screen; do : > "$c/$f"; done
    for v in ign=true acc=0 door=0 soc=152 left=18 fast=0 flag=0 ac=0 l1=0 vcms=1 va=auto cs=auto acon=null awake=1 ig3on=0 ig3works=1 ig3car=0 broken=0 covered=0 onend=0; do echo "${v#*=}" > "$c/${v%%=*}"; done
    # Switching the car on at the end makes the script end by itself.
    printf 'tick() {\n%s\n[ $U = %s ] && set_ ign true\n}\n' "$3" "$2" > "$c/scenario"
    ( CHARGE_TEST=$H/car.sh CHARGE_CAR=$c CHARGE_DIR=$c/ccnc/charge CHARGE_APP=$c/files CHARGE_PROC=$c/proc "$SH" "$S" "${4:-watch}" > "$c/out" 2>&1 &
      p=$!; mkdir -p "$c/proc/$p"; echo chargescreen > "$c/proc/$p/cmdline"; ( exec >/dev/null 2>&1; sleep 240; kill -9 $p ) & k=$!; wait $p; echo $? > "$c/exit"; kill $k 2>/dev/null ) 2>/dev/null &
}
fail=0 n=0 C=
c() { C=$1; D=$T/$1; }
ok() { want "$C" || return 0; n=$((n + 1)); eval "$2" || { echo "FAIL $C: $1"; fail=1; }; }
calls() { grep -c -- "$1" "$D/calls"; }
at() { grep -m1 -- "$1" "$D/calls" | cut -d' ' -f1; }
last() { grep -- "$1" "$D/calls" | tail -1 | cut -d' ' -f1; }
first() { grep -m1 " show$" "$D/screen" | cut -d' ' -f1; }     # shown from .. to
until_() { grep " show$" "$D/screen" | tail -1 | cut -d' ' -f1; }
between() { [ -n "$1" ] && [ "$1" -ge "$2" ] && [ "$1" -le "$3" ]; }
never() { ! grep -q " show$" "$D/screen" && [ "$(calls "$LIT")" = 0 ]; }
over() { grep -q "over: $1\$" "$D/ccnc/charge/log"; }
ended() { [ "$(cat "$D/exit")" = 0 ] && [ ! -f "$D/ccnc/charge/pid" ] && grep -q "off$" "$D/ccnc/charge/status"; }

OFF='[ $U = 5 ] && { set_ ign false; set_ acc 2; }; [ $U = 8 ] && set_ door 1; [ $U = 15 ] && set_ door 0; [ $U = 7 ] && set_ acc 6;'
# the level climbs a step every 20 s
UP='[ $((U % 20)) = 0 ] && set_ soc $(($(val soc) + 1));'
DOGON='command sleep 60 & echo $! > $DC/dogpid; mkdir -p $DC/proc/$!; echo dogmode > $DC/proc/$!/cmdline; echo $! > $DC/ccnc/dog/pid;'
DOGOFF='read dp < $DC/dogpid; kill $dp; rm -f $DC/ccnc/dog/pid $DC/proc/$dp/cmdline;'
run before 400 "$UP $OFF [ \$U = 2 ] && set_ fast 1; [ \$U = 300 ] && set_ fast 0"
run after 400 "$UP $OFF [ \$U = 100 ] && set_ fast 1; [ \$U = 300 ] && set_ fast 0"
run ac 400 "$UP $OFF [ \$U = 50 ] && set_ ac 1"
ACON='[ $U = 1 ] && set_ acon 1;'
run acon 400 "$ACON $UP $OFF [ \$U = 50 ] && set_ ac 1; [ \$U = 300 ] && set_ ac 0"
run l1on 400 "$ACON $UP $OFF [ \$U = 50 ] && set_ l1 1; [ \$U = 300 ] && set_ l1 0"
run l1off 300 "$UP $OFF [ \$U = 50 ] && set_ l1 1"
run acslow 1700 "$ACON $OFF [ \$U = 40 ] && set_ l1 1; [ \$U = 1400 ] && set_ soc 153; [ \$U = 1600 ] && set_ l1 0"
run aclate 400 "$ACON $UP $OFF [ \$U = 50 ] && set_ ac 1; [ \$U = 100 ] && set_ ign true; [ \$U = 102 ] && set_ ign false; [ \$U = 200 ] && { set_ ac 0; set_ fast 1; }; [ \$U = 300 ] && set_ fast 0"
run acold 300 "$ACON $OFF [ \$U = 2 ] && set_ ac 1; [ \$U = 6 ] && { set_ awake 0; set_ ig3works 0; }"
run acturned 400 "$UP [ \$U = 1 ] && set_ ac 1; [ \$U = 5 ] && set_ ign false; [ \$U = 60 ] && { set_ ign true; set_ acon 1; }; [ \$U = 72 ] && set_ ign false; [ \$U = 200 ] && set_ ac 0"
OLDCAR='[ $U = 1 ] && set_ vcms 0;'
run acoldcar 400 "$OLDCAR $ACON $UP $OFF [ \$U = 50 ] && set_ ac 1; [ \$U = 300 ] && set_ ac 0"
run acwait 500 "$ACON $OFF [ \$U = 1 ] && { set_ va 3; set_ cs 1; }; [ \$U = 50 ] && set_ ac 1; [ \$U = 300 ] && set_ va 8; [ \$U = 400 ] && set_ ac 0"
run acwaitold 500 "$OLDCAR $ACON $OFF [ \$U = 1 ] && { set_ cs 0; set_ va 7; }; [ \$U = 50 ] && set_ l1 1; [ \$U = 300 ] && set_ cs 1; [ \$U = 400 ] && set_ l1 0"
run acdone 500 "$ACON $UP $OFF [ \$U = 50 ] && set_ ac 1; [ \$U = 200 ] && set_ va 9"
run acdoneold 500 "$OLDCAR $ACON $UP $OFF [ \$U = 50 ] && set_ ac 1; [ \$U = 200 ] && set_ cs 0"
run acnone 300 "$ACON $OFF [ \$U = 1 ] && set_ va 255; [ \$U = 50 ] && set_ ac 1"
run nocharge 200 "$OFF"
run caron 150 "$UP $OFF [ \$U = 50 ] && set_ fast 1"
run carig3 300 "$UP $OFF [ \$U = 40 ] && { set_ fast 1; set_ ig3car 1; ig3 1; }; [ \$U = 200 ] && set_ fast 0"
run noig3 400 "$UP $OFF set_ ig3works 0; [ \$U = 40 ] && set_ fast 1; [ \$U = 350 ] && set_ fast 0"
run long 2200 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 1 ] && set_ soc 40; [ \$U = 1000 ] && ig3 0; [ \$U = 2100 ] && set_ fast 0"
run stale 400 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && { set_ awake 0; set_ ig3works 0; ig3 0; }"
run staleback 400 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && { set_ awake 0; set_ ig3works 0; ig3 0; }; [ \$U = 200 ] && set_ awake 1; [ \$U = 300 ] && set_ fast 0"
run frozen 1600 "$OFF [ \$U = 40 ] && set_ fast 1"
run oldflag 300 "$OFF [ \$U = 2 ] && set_ fast 1; [ \$U = 6 ] && { set_ fast 0; set_ awake 0; }"
run silent 300 "$UP $OFF [ \$U = 2 ] && set_ fast 1; [ \$U = 6 ] && set_ awake 0; [ \$U = 200 ] && set_ fast 0"
run mute 300 "$OFF [ \$U = 2 ] && set_ fast 1; [ \$U = 6 ] && { set_ awake 0; set_ ig3works 0; }"
run hide 400 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && echo hide > \$DC/files/cmd; [ \$U = 200 ] && set_ fast 0; [ \$U = 250 ] && set_ fast 1; [ \$U = 300 ] && set_ fast 0"
run blip 300 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && set_ fast 0; [ \$U = 103 ] && set_ fast 1; [ \$U = 200 ] && set_ fast 0"
run ignblip 300 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && set_ ign true; [ \$U = 102 ] && set_ ign false; [ \$U = 200 ] && set_ fast 0"
run unreadable 300 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && set_ broken 1; [ \$U = 150 ] && set_ broken 0; [ \$U = 200 ] && set_ fast 0"
run dogfirst 300 "$UP $OFF [ \$U = 3 ] && { $DOGON }; [ \$U = 40 ] && set_ fast 1; [ \$U = 150 ] && { $DOGOFF }; [ \$U = 200 ] && set_ fast 0"
run doglater 300 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && { $DOGON }"
run covered 200 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 60 ] && set_ covered 1"
run killed 300 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && kill -TERM \$\$"
run crashed 300 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && kill -9 \$\$"
run doorlate 200 "$UP [ \$U = 5 ] && { set_ ign false; set_ fast 1; }; [ \$U = 12 ] && set_ door 1"
run onatend 200 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && { set_ fast 0; set_ onend 1; }"
run blindend 300 "$UP $OFF [ \$U = 40 ] && set_ fast 1; [ \$U = 100 ] && { set_ broken 1; set_ fast 0; }; [ \$U = 150 ] && set_ broken 0"
run doorquick 60 "$UP [ \$U = 5 ] && { set_ ign false; set_ fast 1; }; [ \$U = 8 ] && set_ door 1; [ \$U = 14 ] && set_ ign true"
run badarg 10 ':' nonsense
wait
# "release" after the one that crashed: same car, same boot
if want crashed; then
    c crashed; : > "$D/calls"
    CHARGE_TEST=$H/car.sh CHARGE_CAR=$D CHARGE_DIR=$D/ccnc/charge CHARGE_APP=$D/files CHARGE_PROC=$D/proc "$SH" "$S" release > "$D/out" 2>&1; echo $? > "$D/exit"
fi

# "release" next to a watch that still runs: refused while its status is fresh, else the watch is stuck and killed
if want stuck; then
    for v in fresh stuck; do
        cp -R "$T/before" "$T/$v"; c $v; : > "$D/calls"; echo false > "$D/ign"; echo "400.00 0" > "$D/proc/uptime"
        command sleep 60 & w=$!; mkdir -p "$D/proc/$w"; echo chargescreen > "$D/proc/$w/cmdline"; echo $w > "$D/ccnc/charge/pid"
        echo "boot-1 1 1" > "$D/ccnc/charge/held"; [ $v = fresh ] && u=395 || u=300; echo "boot-1 $u show" > "$D/ccnc/charge/status"
        CHARGE_TEST=$H/car.sh CHARGE_CAR=$D CHARGE_DIR=$D/ccnc/charge CHARGE_APP=$D/files CHARGE_PROC=$D/proc "$SH" "$S" release > "$D/out" 2>&1; echo $? > "$D/exit"
        kill -0 $w 2>/dev/null; echo $? > "$D/gone"; { kill $w; wait $w; } 2>/dev/null
    done
fi

c before;   ok "shown from switch-off to the end of the charge" 'between "$(first)" 6 14 && between "$(until_)" 296 308 && over ended && ended'
            ok "screen lit again and again, then given back once" '[ "$(calls "$LIT")" -ge 30 ] && [ "$(calls "$DARK")" = 1 ] && between "$(at "$DARK")" 300 310 && [ "$(last "$LIT")" -lt "$(at "$DARK")" ]'
            ok "goodbye stopped once, 10 s after the door opened" '[ "$(calls "$BYE")" = 1 ] && between "$(at "$BYE")" 18 24'
            ok "IG3 asked for after half a minute, given back" 'between "$(at "$IG3")" 36 50 && [ "$(calls "$IG3")" = 1 ] && [ "$(calls "$IG3OFF")" = 1 ] && [ "$(cat "$D/ig3on")" = 0 ]'
            ok "the climate is never touched" '[ "$(calls "tm_hscan_service 70")" = 0 ]'
c after;    ok "shown when plugged in later" 'between "$(first)" 101 108 && between "$(until_)" 296 308 && ended'
c ac;       ok "not for AC unless switched on, asked once" 'never && [ "$(calls "")" = 0 ] && [ "$(grep -c . "$D/asked")" = 1 ] && ended'
c acon;     ok "AC, switched on: shown to the end of the charge" 'between "$(first)" 51 58 && between "$(until_)" 296 308 && over ended && [ "$(calls "$DARK")" = 1 ] && [ "$(cat "$D/ig3on")" = 0 ] && ended'
c l1on;     ok "a household socket's own flag counts too" 'between "$(first)" 51 58 && between "$(until_)" 296 308 && over ended && ended'
c l1off;    ok "and stays dark when switched off" 'never && [ "$(calls "")" = 0 ] && ended'
c acslow;   ok "a slow charge isn't taken for frozen, IG3 renewed" 'between "$(first)" 41 48 && between "$(until_)" 1596 1608 && [ "$(calls "$DARK")" = 1 ] && [ "$(calls "$IG3")" -ge 2 ] && ended'
c aclate;   ok "stays through an odd ignition reading and a change to DC" 'between "$(until_)" 296 308 && [ "$(calls "$DARK")" = 1 ] && over ended && ended'
c acold;    ok "an old AC flag without readings: never shown" 'never && [ "$(calls "$IG3")" = 1 ] && ended'
c acturned; ok "switched on while the car is on: counts at the next switch-off" 'between "$(first)" 73 82 && between "$(until_)" 196 208 && ended'
c acoldcar; ok "a car without a VCMS: by CHG_STS" 'between "$(first)" 51 58 && between "$(until_)" 296 308 && over ended && ended'
c acwait;   ok "plugged in, waiting for off-peak hours: dark, IG3 left alone, shown once it charges" 'between "$(first)" 301 308 && between "$(until_)" 396 408 && { [ -z "$(at "$IG3")" ] || [ "$(at "$IG3")" -ge 300 ]; } && ended'
c acwaitold; ok "the same on a car without a VCMS" 'between "$(first)" 301 308 && between "$(until_)" 396 408 && { [ -z "$(at "$IG3")" ] || [ "$(at "$IG3")" -ge 300 ]; } && ended'
c acdone;   ok "charge done, still plugged in: gone, IG3 given back" 'between "$(first)" 51 58 && between "$(until_)" 196 208 && over ended && [ "$(calls "$DARK")" = 1 ] && [ "$(cat "$D/ig3on")" = 0 ] && ended'
c acdoneold; ok "the same on a car without a VCMS" 'between "$(until_)" 196 208 && over ended && [ "$(cat "$D/ig3on")" = 0 ] && ended'
c acnone;   ok "status not reported: not shown" 'never && [ "$(calls "$IG3")" = 0 ] && ended'
c nocharge; ok "nothing without a charge" 'never && [ "$(calls "")" = 0 ] && ended'
c caron;    ok "the goodbye app is left alone once the car is on" '[ "$(calls "$BYE")" = 1 ]'
            ok "gone when the car is on, its screen left alone" 'between "$(until_)" 148 156 && over on && [ "$(calls "$DARK")" = 0 ] && ended'
c carig3;   ok "IG3 left alone when the car has it on" 'between "$(first)" 41 48 && [ "$(calls "$IG3")" = 0 ] && [ "$(calls "$IG3OFF")" = 0 ] && ended'
c noig3;    ok "goes on without IG3, five tries" 'between "$(until_)" 346 358 && [ "$(calls "$IG3")" = 5 ] && ended'
c long;     ok "IG3 renewed, and asked for again when the car cut it" 'between "$(until_)" 2096 2108 && [ "$(calls "$DARK")" = 1 ] && [ "$(calls "$IG3")" = 4 ] && grep -qE "^10[0-6][0-9] .*$IG3" "$D/calls" && ended'
c stale;    ok "gone half a minute after the last reading, for good" 'between "$(until_)" 126 140 && over stale && [ "$(calls "$DARK")" = 1 ] && ended'
c staleback; ok "back when the readings are" 'over stale && over ended && [ "$(calls "$DARK")" = 2 ] && ended'
c frozen;   ok "gone after 20 minutes without a change, once" 'between "$(until_)" 1230 1262 && over frozen && [ "$(calls "$DARK")" = 1 ] && ended'
c oldflag;  ok "an old charging flag never shows the screen" 'never && [ "$(calls "$IG3")" = 1 ] && [ "$(calls "$IG3OFF")" -ge 1 ] && ended'
c silent;   ok "a silent car is asked once, then shown" 'between "$(first)" 12 30 && between "$(until_)" 196 208 && ended && [ "$(cat "$D/ig3on")" = 0 ]'
c mute;     ok "no readings at all: asked once, never shown" 'never && [ "$(calls "$IG3")" = 1 ] && [ "$(calls "$IG3OFF")" -ge 1 ] && ended'
c hide;     ok "a tap hides this charge, not the next" 'over hide && [ "$(calls "$DARK")" = 2 ] && ! grep -qE "^1[2-9][0-9] show" "$D/screen" && grep -qE "^2[67][0-9] show" "$D/screen" && ended'
c blip;     ok "one odd reading doesn't end it" '[ "$(calls "$DARK")" = 1 ] && between "$(until_)" 196 208'
c ignblip;  ok "and doesn't stop the goodbye app again at once" '[ "$(grep -c "^10[0-9] $BYE" "$D/calls")" = 0 ]'
            ok "one odd ignition reading doesn't end it" '[ "$(calls "$DARK")" = 1 ] && between "$(until_)" 196 208'
c unreadable; ok "stays through unreadable doors and ignition" '[ "$(calls "$DARK")" = 1 ] && between "$(until_)" 196 208'
c dogfirst; ok "waits for Dog Mode to end" 'between "$(first)" 150 160 && [ "$(at "$LIT")" -ge 150 ] && between "$(until_)" 196 208 && ended'
c doglater; ok "leaves the screen and IG3 to Dog Mode" 'over dog && between "$(until_)" 98 106 && [ "$(calls "$DARK")" = 0 ] && [ "$(calls "$IG3OFF")" = 0 ]'
c covered;  ok "comes back in front, logs what was there once" '[ "$(calls "am start")" -ge 10 ] && [ "$(grep -c "in front:.*Welcome" "$D/ccnc/charge/log")" = 1 ]'
c killed;   ok "gives everything back" '[ "$(calls "$DARK")" = 1 ] && [ "$(calls "$IG3OFF")" -ge 1 ] && [ "$(cat "$D/exit")" = 1 ] && grep -q "off$" "$D/ccnc/charge/status"'
c crashed;  ok "release gives everything back" '[ "$(calls "$DARK")" = 1 ] && [ "$(calls "$IG3OFF")" -ge 1 ] && [ "$(calls "$LIT")" = 0 ] && ended'
c doorlate; ok "the goodbye wait starts when the door opens" 'between "$(at "$BYE")" 22 27'
c onatend;  ok "switched on just as the charge ends: the screen stays on" 'over ended && [ "$(calls "$DARK")" = 0 ] && ended'
c blindend; ok "ignition unreadable at the end: the screen is left to the car" 'over ended && [ "$(calls "$DARK")" = 0 ] && grep -q "left to the car" "$D/ccnc/charge/log" && ended'
c doorquick; ok "back on within 10 s: the goodbye app is never stopped" '[ "$(calls "$BYE")" = 0 ] && over on && ended'
if want stuck; then
    n=$((n + 2))
    D=$T/fresh; [ "$(cat "$D/exit")" = 3 ] && [ "$(cat "$D/gone")" = 0 ] && [ "$(calls "")" = 0 ] || { echo "FAIL release next to a live watch: refused"; fail=1; }
    D=$T/stuck; [ "$(cat "$D/gone")" = 1 ] && [ "$(calls "$DARK")" = 1 ] && [ "$(calls "$IG3OFF")" -ge 1 ] && ended || { echo "FAIL release next to a stuck watch: gives everything back"; fail=1; }
fi
c badarg;   ok "refused" '[ "$(cat "$D/exit")" = 2 ] && never'
for d in "$T"/*/; do [ "$(grep -vE 'Terminated|Killed' "$d/out")" = "" ] || { echo "output from ${d##*/T}: "; head -5 "$d/out"; fail=1; }; done
J=$(mktemp -d); javac -d "$J" ../../ccnc-common/java/dev/ccnc/common/Charge.java ../../ccnc-common/java/dev/ccnc/common/ChargeLog.java ../src/main/java/dev/ccnc/charge/Glow.java ChargeTest.java GlowTest.java && java -cp "$J" dev.ccnc.charge.ChargeTest && java -cp "$J" dev.ccnc.charge.GlowTest || fail=1; rm -rf "$J"
[ $fail = 0 ] && echo "charge-test: $n checks passed" || echo "charge-test: FAILED"
exit $fail
