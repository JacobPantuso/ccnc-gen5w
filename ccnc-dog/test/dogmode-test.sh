#!/bin/bash
# Runs livepatch/gen5w/template/bin/dogmode.sh against the made-up car in car.sh, on a clock of its own (a quarter
# of an hour takes under a minute). Needs mksh, the unit's shell. Every scenario runs at the same time;
# ONLY="long caron" runs just those.
set -uo pipefail
cd "$(dirname "$0")"
H=$PWD; S=$H/../../livepatch/gen5w/template/bin/dogmode.sh
SH=$(command -v mksh) || { echo "dogmode-test: no mksh, skipped"; exit 0; }
T=$(mktemp -d); trap 'pkill -f "tail -n .1 -f $T/"; rm -rf "$T"' EXIT
START='70 i32 1 i32 0' STOP='70 i32 1 i32 1' LOCK='bcm 5 i32 1' IG3='hev 39 i32 1' IG3OFF='hev 39 i32 0' DARK='power 10 i32 0' BYE='am force-stop com.mobis.welcome'

want() { [ -z "${ONLY:-}" ] && return; case " $ONLY " in *" $1 "*) return 0 ;; esac; return 1; }
run() { # name, scenario (the body of tick), start code
    want "$1" || return 0
    local c=$T/$1; mkdir -p "$c/ccnc/dog" "$c/files" "$c/proc/sys/kernel/random"
    echo boot-1 > "$c/proc/sys/kernel/random/boot_id"; echo run-1 > "$c/proc/sys/kernel/random/uuid"
    echo "0.00 0" > "$c/proc/uptime"; : > "$c/events"; : > "$c/files/none"; : > "$c/calls"; : > "$c/last"; : > "$c/status.log"
    for v in ign=true door=0 lock=1 soc=177 power=0 ig3on=0 locks=1 ig3works=1 climateworks=1 ig3off=1 fanreport=1 broken=0 covered=0 quick=0 ig3at=0 cut=0 renews=1 renew=840; do echo "${v#*=}" > "$c/${v%%=*}"; done
    printf 'tick() {\n%s\n}\n' "$2" > "$c/scenario"
    ( DOG_TEST=$H/car.sh DOG_CAR=$c DOG_DIR=$c/ccnc/dog DOG_APP=$c/files DOG_PROC=$c/proc DOG_QUEUE=$c/queue DOG_AFTER=1 "$SH" "$S" "${3:-14}" 21.0 > "$c/out" 2>&1 &
      p=$!; echo $p > "$c/shpid"; ( exec >/dev/null 2>&1; sleep 170; kill -9 $p ) & k=$!; wait $p; echo $? > "$c/exit"; kill $k 2>/dev/null ) 2>/dev/null &
}
fail=0 n=0
ok() { want "$C" || return 0; n=$((n + 1)); if ! eval "$2"; then echo "FAIL $C: $1"; fail=1; fi; }
C=
c() { C=$1; D=$T/$1; }
calls() { grep -c -- "$1" "$D/calls"; }
at() { grep -m1 -- "$1" "$D/calls" | cut -d' ' -f1; }
seen() { grep -qE -- " $1" "$D/status.log"; }
last() { cut -d' ' -f3- "$D/ccnc/dog/status"; }


# the car is on; switched off at 5 s, the driver's door opens at 8 and closes at 15
LEAVE='[ $U = 5 ] && set_ ign false; [ $U = 8 ] && set_ door 1; [ $U = 15 ] && set_ door 0;'
run long "$LEAVE [ \$U = 900 ] && set_ lock 1"
run lowbattery "$LEAVE [ \$U = 300 ] && set_ soc 38; [ \$U = 500 ] && set_ lock 1"
run under20 '[ $U = 0 ]; set_ soc 39'
run at20 "set_ soc 40; $LEAVE [ \$U = 200 ] && set_ lock 1"
run noreading 'set_ soc 255'
run dropped "$LEAVE [ \$U = 16 ] && set_ soc 38; [ \$U = 200 ] && set_ lock 1"
run cancel '[ $U = 4 ] && echo cancel > $DOG_APP/cmd'
run stays ':'
run reopened "$LEAVE [ \$U = 18 ] && set_ door 1; [ \$U = 40 ] && set_ door 0; [ \$U = 200 ] && set_ lock 1"
run nolock "set_ locks 0; $LEAVE [ \$U = 100 ] && set_ door 1"
run noig3 "set_ ig3works 0; $LEAVE [ \$U = 450 ] && set_ lock 1"
run lateig3 "[ \$U = 0 ] && set_ ig3works 0; $LEAVE [ \$U = 200 ] && set_ ig3works 1; [ \$U = 550 ] && set_ lock 1"
run installing '[ $U = 0 ] && { mkdir -p $DOG_QUEUE; echo state=running > $DOG_QUEUE/00000001.job; }'
run installed '[ $U = 0 ] && { mkdir -p $DOG_QUEUE; echo state=done > $DOG_QUEUE/00000001.job; }; [ $U = 4 ] && echo cancel > $DOG_APP/cmd'
run restartdue "$LEAVE [ \$U = 9 ] && { mkdir -p \$DOG_QUEUE; echo reboot > \$DOG_QUEUE/reboot.req; }; [ \$U = 100 ] && set_ door 1"
run direct "$LEAVE [ \$U = 9 ] && { mkdir -p \$DC/proc/77; echo '/data/nemesis/bin/nemesisinstall/x.zip' > \$DC/proc/77/cmdline; }; [ \$U = 60 ] && set_ door 1"
run ajar '[ $U = 5 ] && set_ ign false; [ $U = 8 ] && set_ door 1; [ $U = 900 ] && set_ door 0; [ $U = 950 ] && set_ door 1'
run ignblip "$LEAVE [ \$U = 17 ] && set_ ign true; [ \$U = 18 ] && set_ ign false; [ \$U = 200 ] && set_ lock 1"
run unreadable "$LEAVE [ \$U = 200 ] && set_ broken 1; [ \$U = 500 ] && set_ broken 0; [ \$U = 650 ] && set_ lock 1"
run glitch "$LEAVE [ \$U = 200 ] && set_ lock 1; [ \$U = 201 ] && set_ lock 0; [ \$U = 600 ] && set_ lock 1"
run stopsonce "$LEAVE [ \$U = 200 ] && { set_ power 0; fan 0; }; [ \$U = 600 ] && set_ lock 1"
run stopsforgood "$LEAVE [ \$U = 200 ] && { set_ climateworks 0; set_ power 0; fan 0; }; [ \$U = 1150 ] && set_ lock 1"
run ig3drops "$LEAVE [ \$U = 200 ] && { set_ power 0; ig3 0; }; [ \$U = 600 ] && set_ lock 1"
run nofanreport "set_ fanreport 0; $LEAVE [ \$((U % 30)) = 0 ] && [ \$(val power) = 40 ] && set_ power 0; [ \$((U % 30)) = 8 ] && [ \$(val ig3on) = 1 ] && [ \$U -gt 40 ] && set_ power 40; [ \$U = 600 ] && set_ lock 1"
run nosign "set_ fanreport 0; set_ climateworks 0; $LEAVE [ \$U = 900 ] && set_ lock 1"
run silentstop "$LEAVE [ \$U = 200 ] && { set_ climateworks 0; set_ power 0; }; [ \$U = 600 ] && set_ lock 1"
run stayed '[ $U = 5 ] && set_ ign false; [ $U = 40 ] && set_ door 1; [ $U = 50 ] && set_ door 0; [ $U = 200 ] && set_ lock 1'
run ignglitch "$LEAVE [ \$U = 200 ] && set_ ign true; [ \$U = 201 ] && set_ ign false; [ \$U = 400 ] && set_ lock 1"
run ig3stays "set_ ig3off 0; $LEAVE [ \$U = 200 ] && set_ lock 1"
run caron "$LEAVE [ \$U = 300 ] && { set_ lock 1; set_ ign true; }"
run touched "$LEAVE [ \$U = 300 ] && echo cancel > \$DOG_APP/cmd; [ \$U = 600 ] && set_ lock 1"
run killed "$LEAVE [ \$U = 300 ] && { read x < \$DC/ccnc/dog/pid; kill -TERM \$x; }"
run covered "$LEAVE [ \$U = 100 ] && set_ covered 1; [ \$U = 200 ] && set_ lock 1"
run quietend "$LEAVE [ \$U = 200 ] && set_ power 0; [ \$U = 330 ] && set_ lock 1"
run quickexit '[ $U = 0 ] && set_ quick 1; [ $U = 20 ] && set_ door 0; [ $U = 200 ] && set_ lock 1'
run cutoff "$LEAVE [ \$U = 0 ] && { set_ cut 300; set_ renew 240; }; [ \$U = 900 ] && set_ lock 1"
run norenew "$LEAVE [ \$U = 0 ] && { set_ cut 300; set_ renews 0; set_ renew 240; }; [ \$U = 1000 ] && set_ lock 1"
run pause "$LEAVE [ \$U = 200 ] && set_ power 0; [ \$U = 212 ] && set_ power 30; [ \$U = 300 ] && set_ power 0; [ \$U = 350 ] && set_ power 30; [ \$U = 500 ] && set_ lock 1"
run stale "$LEAVE [ \$U = 200 ] && set_ ig3on 0; [ \$U = 700 ] && set_ lock 1"
run lastmoment "$LEAVE [ \$U = 300 ] && { set_ power 0; fan 0; ig3 0; }; [ \$U = 303 ] && set_ lock 1"
run lonely "$LEAVE [ \$U = 200 ] && set_ lock 1; [ \$U = 201 ] && { set_ lock 0; set_ broken 1; }; [ \$U = 400 ] && set_ broken 0; [ \$U = 500 ] && set_ lock 1"
run badcode ':' 40
wait

ended() { last | grep -qE "^over back [0-9]+ [0-9]+ [0-9]+ [0-9]+ ([0-9]+:[0-9]+)?$" && [ "$(calls "$STOP")" -ge 1 ] && [ "$(calls "$IG3OFF")" -ge 1 ] && grep -q '"state":"off"' "$D/ccnc/dogmode.json"; }
none() { [ "$(calls "$START")" = 0 ] && [ "$(calls "$IG3")" = 0 ]; }
c long;       ok "ends when unlocked, not before" 'ended && [ "$(at "$STOP")" -ge 900 ]'
              ok "locks, then IG3, then climate" '[ "$(at "$LOCK")" -gt 15 ] && [ "$(at "$LOCK")" -le "$(at "$IG3")" ] && [ "$(at "$IG3")" -le "$(at "$START")" ]'
              ok "one climate start, one renewal after 14 minutes" '[ "$(calls "$START")" = 2 ] && [ "$(grep -- "$START" "$D/calls" | tail -1 | cut -d" " -f1)" -ge 855 ]'
              ok "keeps the screen lit" '[ "$(calls "power 10 i32 1")" -ge 150 ]'
              ok "says how long it ran" 'last | grep -qE "^over back 8[0-9][0-9] 0 0 0 $"'
              ok "ran past 10 minutes" 'seen "run 8[0-9][0-9] -"'
              ok "never says running once unlocked" '[ "$(grep -nE " run " "$D/status.log" | tail -1 | cut -d: -f1)" -lt "$(grep -nE " check " "$D/status.log" | tail -1 | cut -d: -f1)" ] && [ "$(grep -c " check " "$D/status.log")" -le 2 ]'
              ok "the script ends" '[ "$(cat "$D/exit")" = 0 ] && [ ! -f "$D/ccnc/dog/pid" ]'
              ok "goodbye window stopped while the car is on" '[ "$(calls "$BYE")" = 1 ] && [ "$(at "$BYE")" -lt 5 ]'
              ok "no 40 s hazards, no horn" '[ "$(calls "bcm 6 ")" = 0 ]'
c lowbattery; ok "warns and keeps running" 'ended && seen "run [0-9]+ 19" && [ "$(at "$STOP")" -ge 500 ] && [ "$(calls "$START")" = 1 ]'
c under20;    ok "refused" 'none && [ "$(calls "$LOCK")" = 0 ] && [ "$(last)" = "over Battery is below 20%." ]'
c at20;       ok "20% starts" 'ended && [ "$(calls "$START")" = 1 ]'
c noreading;  ok "refused" 'none && last | grep -q "^over Battery level"'
c dropped;    ok "locked already: starts and warns" 'ended && [ "$(calls "$START")" = 1 ] && seen "run [0-9]+ 19"'
c cancel;     ok "cancelled" 'none && [ "$(last)" = "over Cancelled." ] && grep -q off "$D/ccnc/dogmode.json"'
c stays;      ok "gives up" 'none && last | grep -q "^over The vehicle wasn"'
c reopened;   ok "an open door restarts the countdown" 'ended && [ "$(at "$LOCK")" -ge 45 ]'
c nolock;     ok "no climate unless locked" 'none && [ "$(calls "bcm 6 ")" = 0 ] && [ "$(calls "$LOCK")" = 3 ] && seen "failed The doors couldn" && [ "$(at "$DARK")" -ge 100 ]'
c noig3;      ok "red screen, never dark, keeps trying" 'ended && seen "stopped" && ! seen "run " && [ "$(calls "$START")" -ge 4 ] && [ "$(grep -m1 stopped "$D/status.log" | cut -d" " -f2)" -le 60 ] && [ "$(at "$DARK")" -ge 450 ]'
c lateig3;    ok "recovers by itself" 'ended && seen "stopped" && seen "run [0-9]+ -" && [ "$(at "$STOP")" -ge 550 ]'
c installing; ok "refused" 'none && [ "$(calls "$LOCK")" = 0 ] && [ "$(last)" = "over Software is being installed. Try again later." ]'
c installed;  ok "a finished install doesn't matter" '[ "$(last)" = "over Cancelled." ]'
c restartdue; ok "not locked, screen stays on" 'none && [ "$(calls "$LOCK")" = 0 ] && seen "failed Software" && [ "$(at "$DARK")" -ge 100 ]'
c direct;     ok "an install without a job file counts" 'none && [ "$(calls "$LOCK")" = 0 ] && seen "failed Software"'
c ajar;       ok "a door left open keeps the red screen" 'none && seen "failed You didn" && [ "$(at "$DARK")" -ge 950 ]'
c ignblip;    ok "one odd ignition reading doesn't end it" 'ended && [ "$(calls "$START")" = 1 ]'
c unreadable; ok "keeps running" 'ended && [ "$(at "$STOP")" -ge 650 ]'
c glitch;     ok "one odd reading doesn't end it" 'ended && [ "$(at "$STOP")" -ge 600 ]'
c stopsonce;  ok "started again" 'ended && [ "$(calls "$START")" = 2 ] && seen "stopped" && [ "$(at "$STOP")" -ge 600 ] && seen "check" && last | grep -qE "^over back [0-9]+ 0 [0-9]+ 1 [0-9]+:[0-9]+$"'
c stopsforgood; ok "keeps trying, says stopped" 'ended && [ "$(calls "$START")" -ge 5 ] && [ "$(calls "$START")" -le 8 ] && [ "$(at "$STOP")" -ge 1150 ] && grep -q "stopped" "$D/status.log"'
c ig3drops;   ok "IG3 and climate again" 'ended && [ "$(calls "$START")" = 2 ]'
c nofanreport; ok "power use counts as running" 'ended && [ "$(calls "$START")" = 1 ] && seen "run 5[0-9][0-9]"'
c nosign;     ok "red screen within a minute, keeps trying" 'ended && last | grep -q "^over back 0 " && seen "stopped" && ! seen "run " && [ "$(calls "$START")" -ge 4 ] && [ "$(grep -m1 stopped "$D/status.log" | cut -d" " -f2)" -le 60 ]'
c silentstop; ok "no power for minutes counts as stopped" 'ended && seen "stopped" && [ "$(calls "$START")" -ge 3 ]'
c stayed;     ok "waits for the driver to get out" 'ended && [ "$(at "$LOCK")" -ge 55 ] && [ "$(at "$STOP")" -ge 200 ]'
c ignglitch;  ok "one odd ignition reading doesn't end it" 'ended && [ "$(at "$STOP")" -ge 400 ]'
c ig3stays;   ok "says so" '[ "$(last)" = stuck ] && seen "ending back" && ! seen "over" && [ "$(grep -c "ending back" "$D/status.log")" -ge 10 ]'
c caron;      ok "ends when switched on" 'last | grep -q "^over back "'
c touched;    ok "the screen can't end it" 'ended && [ "$(at "$STOP")" -ge 600 ]'
c killed;     ok "climate left running" '[ "$(calls "$STOP")" = 0 ] && [ "$(calls "$IG3OFF")" = 0 ] && [ "$(cat "$D/exit")" = 1 ]'
c covered;    ok "logs what is in front, once" 'ended && [ "$(grep -c "in front:.*Welcome" "$D/ccnc/dog/log")" = 1 ]'
c quietend;   ok "a silent stop just before the return is told" 'ended && [ "$(last | cut -d" " -f5)" -ge 60 ]'
c quickexit;  ok "a goodbye that may be playing ends first" 'ended && [ "$(calls "$BYE")" = 1 ] && [ "$(at "$BYE")" -ge 10 ] && [ "$(at "$BYE")" -le 20 ]'
c cutoff;     ok "renewed in time: the car's limit never hits" 'ended && ! seen "stopped" && [ "$(calls "$START")" = 4 ] && last | grep -qE "^over back 8[0-9][0-9] 0 0 0 $"'
c norenew;    ok "renewing doesn't help: started again each time, every stop told" 'ended && [ "$(grep -c "the climate stopped" "$D/ccnc/dog/log")" = 3 ] && [ "$(grep -c "renewing after" "$D/ccnc/dog/log")" -ge 3 ] && [ "$(calls "$START")" = $((4 + $(grep -c "renewing after" "$D/ccnc/dog/log"))) ] && last | grep -qE "^over back 9[0-9][0-9] 0 [0-9]+ 3 "'
c pause;      ok "a normal pause stays quiet, a long one is checked, not a stop" 'ended && [ "$(calls "$START")" = 1 ] && seen "check" && [ "$(grep -c "no power use for" "$D/ccnc/dog/log")" = 1 ] && ! seen "stopped" && last | grep -qE " 0 $"'
c stale;      ok "an old power reading isn't running" 'ended && seen "stopped" && [ "$(calls "$START")" = 2 ] && last | grep -qE " 1 [0-9]+:[0-9]+$"'
c lastmoment; ok "a stop just before the return is told" 'ended && last | grep -qE " 1 [0-9]+:[0-9]+$"'
c lonely;     ok "one odd reading before unreadable ones is forgotten" 'ended && [ "$(at "$STOP")" -ge 500 ] && [ "$(grep -c " check " "$D/status.log")" -le 10 ]'
c badcode;    ok "refused" '[ "$(cat "$D/exit")" = 2 ] && none'
for d in "$T"/*/; do [ "$(grep -v 'Terminated' "$d/out")" = "" ] || { echo "output from ${d##*/T}: "; head -5 "$d/out"; fail=1; }; done
[ $fail = 0 ] && echo "dogmode-test: $n checks passed" || { echo "dogmode-test: FAILED"; [ -z "${KEEP:-}" ] || { trap - EXIT; pkill -f "tail -n .1 -f $T/"; echo "kept $T"; }; }
exit $fail
