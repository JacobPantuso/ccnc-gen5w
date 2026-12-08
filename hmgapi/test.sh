#!/bin/sh
# Off-car test of the HMG-API mod: HMG-API's own engine (from HMGAPI_SRC, on this machine) plans and applies the mod
# built by mkhmgapi.sh (dist/tree) on a fake head unit, then turns it off and on.
#   HMGAPI_SRC=<HMG-API checkout> ./test.sh
# Checks: the mod loads with no problems, its 12 apps and the root service are listed for hmgapid, Home's notification
# listener is added to the stock list and goes when the mod is off, and the mod's scripts pass HMG-API's command check.
set -e
HMGAPI_SRC=${HMGAPI_SRC:?set HMGAPI_SRC to an HMG-API checkout}
HMGAPI_SRC=$(cd "$HMGAPI_SRC" && pwd)
H=$(cd "$(dirname "$0")" && pwd)
M=$H/dist/tree
[ -f "$M/mod.json" ] || { echo "no $M: run mkhmgapi.sh first"; exit 1; }
CP=$(mktemp -d); T=$(mktemp -d); trap 'rm -rf "$CP" "$T"' EXIT
javac --release 8 -Xlint:-options -nowarn -d "$CP" "$HMGAPI_SRC"/core/runtime/java/hmgapi/engine/*.java 2>/dev/null
R=$T/root
fail=0
check() { if [ "$2" = "$3" ]; then echo "ok    $1"; else echo "FAIL  $1: wanted [$2], got [$3]"; fail=1; fi; }
has() { case "$3" in *"$2"*) echo "ok    $1" ;; *) echo "FAIL  $1: wanted [$2] in [$3]"; fail=1 ;; esac; }
hasnt() { case "$3" in *"$2"*) echo "FAIL  $1: [$2] in [$3]"; fail=1 ;; *) echo "ok    $1" ;; esac; }
eng() { set +e; out=$(HMGAPI_ROOT=$R HMGAPI_HOST=1 HMGAPI_TEST_ANY_CAR=1 HMGAPI_PRODUCT=CEEV.CAN.0000.V014 HMGAPI_ONEBIN=ceev_ca \
        java -cp "$CP" hmgapi.engine.Engine "$@" 2>&1); rc=$?; set -e; }

# a fake head unit with one stock listener, and the mod as HMG-API keeps an installed one
mkdir -p $R/system/app $R/data/hmgapi/mods $R/data/hmgapi/settings
printf 'ro.build.product=CEEV.CAN.0000.V014\n' > $R/system/build.prop
STOCK=com.hkmc.stock/.Listener
echo "secure/enabled_notification_listeners=$STOCK" > $R/settings.txt
cp -r "$M" $R/data/hmgapi/mods/ccnc-gen5w

eng plan
check "plan: exit 0" 0 $rc
hasnt "plan: no problem with the mod" "ccnc-gen5w: " "$(echo "$out" | grep -i 'problem\|error\|invalid\|unknown' || true)"
eng apply
check "apply: exit 0" 0 $rc
L="dev.ccnc.home/dev.ccnc.home.MediaNotificationBlocker"
check "listener added after the stock one" "secure/enabled_notification_listeners=$STOCK:$L" "$(grep enabled_notification $R/settings.txt)"
apps=$(cat $R/data/hmgapi/state/apps.txt 2>/dev/null || true)
check "12 apps for HMG-API to install" 12 "$(echo "$apps" | grep -c 'dev\.ccnc\.' || true)"
has "Home is one of them" "dev.ccnc.home" "$apps"
svc=$(cat $R/data/hmgapi/state/services.txt 2>/dev/null || true)
has "root service listed" "ccnc-gen5w" "$svc"
has "... runs RootServer" "dev.ccnc.common.RootServer" "$svc"
has "... as root" "root" "$svc"
# hmgapid runs a service in /data/hmgapi/run/<mod>/<name> with HMGAPI_MOD_DIR = the mod's folder: the jar and the
# --setup script are paths in the mod's folder.
line=$(echo "$svc" | grep "^ccnc-gen5w root " || true)
jar=$(echo "$line" | grep -o "jar [^ ]*" | cut -d' ' -f2); setup=$(echo "$line" | grep -o "\-\-setup [^ ]*" | cut -d' ' -f2)
check "service jar is in the mod" yes "$([ -n "$jar" ] && [ -f "$M/$jar" ] && echo yes || echo "no: $jar")"
check "setup script is in the mod" yes "$([ -n "$setup" ] && [ -f "$M/$setup" ] && echo yes || echo "no: $setup")"
has "RootServer takes --setup from HMGAPI_MOD_DIR" "HMGAPI_MOD_DIR" "$(unzip -p "$M/$jar" classes.dex | strings)"

touch $R/data/hmgapi/mods/ccnc-gen5w/.disabled
eng apply
check "off: apply exit 0" 0 $rc
check "off: the stock listener list back" "secure/enabled_notification_listeners=$STOCK" "$(grep enabled_notification $R/settings.txt)"
hasnt "off: no root service" "RootServer" "$(cat $R/data/hmgapi/state/services.txt 2>/dev/null || true)"
rm $R/data/hmgapi/mods/ccnc-gen5w/.disabled
eng apply
check "on again: listener back" "secure/enabled_notification_listeners=$STOCK:$L" "$(grep enabled_notification $R/settings.txt)"

sh "$HMGAPI_SRC/tools/check-scripts.sh" "$M" >/dev/null && echo "ok    scripts: only commands the unit has" || { echo "FAIL  scripts: HMG-API's command check"; fail=1; }
[ $fail = 0 ] && echo "all passed" || echo "FAILED"
exit $fail
