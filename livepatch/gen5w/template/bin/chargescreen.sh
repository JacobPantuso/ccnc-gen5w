#!/system/bin/sh
# ccNC's charging screen (ccnc-charge): on the head unit while the car is off and fast charging (DC), and on AC
# (Level 1 and 2) too if the owner switched that on: ccnc_charge_screen_ac, ccNC Setup > EV > Charging.
#   chargescreen.sh watch     waits for a charge while the car is off, ends once the car is on. The app's Wake starts it
#                             as root at every switch-off and when the head unit starts.
#   chargescreen.sh release   gives back what a killed one left on (the app asks for it when the script goes silent).
# The app only draws. This writes $D/status ("<boot id> <uptime> show|off"); a tap on the screen writes "hide" to the
# app's files/cmd. The screen goes when the charge ends, the car is switched on, its data goes stale or on a tap.
# Dog Mode wins: while it runs this touches neither the screen nor IG3. The climate is never started.
# mksh and toolbox only (no sed, cut or head on the unit). ccnc-charge/test/charge-test.sh runs it against a made-up car.
if [ -n "$CHARGE_TEST" ]; then . "$CHARGE_TEST"; else export PATH=/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin; fi
umask 022
D=${CHARGE_DIR:-/data/ccnc/charge}; APP=${CHARGE_APP:-/data/data/dev.ccnc.charge/files}; PROC=${CHARGE_PROC:-/proc}; DOG=${D%/*}/dog
case $1 in watch|release) ;; *) exit 2 ;; esac
mkdir -p $D || exit 1
BOOT=; read BOOT < $PROC/sys/kernel/random/boot_id
now() { read u r < $PROC/uptime; echo ${u%.*}; }
say() { echo "$(date '+%m-%d %H:%M:%S') $*" >> $D/log; }
alive() { [ -n "$1" ] && [ "$1" != $$ ] && kill -0 $1 2>/dev/null && grep -q chargescreen $PROC/$1/cmdline 2>/dev/null; }
silent() { B= T=x V=; [ -f $D/status ] && read B T V < $D/status; [ "$B" = "$BOOT" ] && [ "$V" = show ] && [ $(($(now)-T)) -gt 20 ]; }
P=; [ -f $D/pid ] && read P < $D/pid
if alive "$P"; then
    # Stuck in a call to the car with the screen on, it can't give anything back. Asked twice: after a sleep of the head
    # unit the status is old for a moment.
    [ $1 = release ] && silent && sleep 6 && silent && alive "$P" || exit 3
    say "stuck: killing $P"; kill -9 $P
fi
echo $$ > $D/pid; sleep 1; P=; read P < $D/pid; [ "$P" = $$ ] || exit 3   # two started at once: the last one stays
STALE=30         # seconds without a battery level: the car stopped reporting (it then says 255)
FROZEN=1200      # seconds without any change in level or time left: at 5 kW half a percent takes about 5 minutes
FROZENAC=7200    # the same on AC: a household socket takes half an hour for half a percent of a big battery
HOLD=30          # seconds the car gets to put IG3 on by itself before it's asked for
RENEW=840        # the car cut IG3 15 minutes after Dog Mode asked for it (2026-12-23)
LCD=0 IGSENT=0 IG3=x IGAT=0 IGTRY=0 OK=0 IGN1= IGN2= DOOR= DOOR0= ACC= ACC0= FAST=x STD=x SOC=x REM=x RAW= GN=0 K=0 CHG=x AC=0 ACOK=
OFFAT=0 DOORAT=0 BYED=0 DOGPID= WPID= LAST= F0= WHY=

put() { echo "$BOOT $(now) $*" > $D/status.new && mv $D/status.new $D/status; }
held() { echo "$BOOT $LCD $IGSENT" > $D/held; }
send() { n=$1; shift; say "$n: $(service call "$@" 2>&1)"; }
hidden() { CMD=; [ -f $APP/cmd ] && read CMD < $APP/cmd; [ "$CMD" = hide ]; }

# Dog Mode removes its pid file before its last screen, so its process is what counts.
dog() {
    V=; [ -f $DOG/pid ] && read V < $DOG/pid; [ -n "$V" ] && DOGPID=$V
    [ -n "$DOGPID" ] && kill -0 $DOGPID 2>/dev/null && grep -q dogmode $PROC/$DOGPID/cmdline 2>/dev/null && return 0
    DOGPID=; return 1
}
# IG3 from the car's log line: the services' dumps are stale while the car is off.
watch() {
    logcat -v time -s SystemService:D 2>/dev/null | while read -r l; do
        case $l in
            *"SYS_IGN3_STATUS_M: 0"*) echo 0 > $D/ig3 ;;
            *"SYS_IGN3_STATUS_M: 1"*) echo 1 > $D/ig3 ;;
        esac
    done &
    WPID=$!
}
# The driver's door and the ignition. OK=1 when all were read.
state() {
    OK=0
    kill -0 $WPID 2>/dev/null || watch
    V=; read V < $D/ig3; [ -n "$V" ] && IG3=$V
    set -- $(dumpsys com.hkmc.micom.bcm | grep -E "mDrvOpenedState|mACCStatus|mIgnition1|mIgnition2")
    [ $# = 8 ] && [ "$1$3$5$7" = "mDrvOpenedState:mACCStatus:mIgnition1:mIgnition2:" ] || return
    DOOR=$2 ACC=$4 IGN1=$6 IGN2=$8; OK=1
    if [ $IGN1 = true ]; then OFFAT=0 DOORAT=0 BYED=0; GN=$((GN+1)); [ $GN -ge 2 ] && ACOK=   # the switch may be changed now
    else
        GN=0; [ $OFFAT = 0 ] && OFFAT=$(now)
        [ $DOOR = 1 ] && [ "$DOOR0" != 1 ] && [ $DOORAT = 0 ] && DOORAT=$(now)
    fi
    DOOR0=$DOOR
}
ison() { [ $OK = 1 ] && [ $GN -ge 2 ]; }
off() { [ $OK = 1 ] && [ $IGN1 = false ] && [ $IGN2 = false ]; }
# The owner's switch for AC, read once per charge: "settings" is slow. Not set = off.
acok() {
    [ -n "$ACOK" ] || { off && ACOK=$(settings get system ccnc_charge_screen_ac 2>/dev/null); }
    [ "$ACOK" = 1 ]
}
# The charge: CHG 1 = one to show, x = not known; AC=1 when it isn't DC. A household socket (120V) has a flag of its own.
# On AC those flags only say plugged in, also while the car waits for off-peak hours or is done. ST says if it charges, as
# the stock navigation reads it: VCMS_CHGALARM_STA 7, 8 or 10 on a car with a VCMS (E-GMP), where CHG_STS doesn't count;
# else CHG_STS 1.
# SOC in half percents, x while the car doesn't report it: the charging flag has no such sign and may be old.
hev() {
    FAST=x STD=x SOC=x REM=x RAW= ST=x VR=x VA=x CS=x
    set -- $(dumpsys com.hkmc.micom.hev | grep -E "mChargeState:|mElectricDTE:|mChargingIntegratedRemTime:|mDisplaySoc:|mStdCha|mChgSts:|targetSoc_quick:|fastCharging:|OBC_ACPWRDIS:|VCMS_RDY:|VCMS_CHGALARM_STA:|VCRM_QCKCHRGPWR_CUSTOM:|VCMS_PWRDIS:")
    while [ $# -ge 2 ]; do
        case $1 in
            fastCharging:) FAST=$2 ;;
            mStdCha:) [ $STD = 1 ] || STD=$2 ;;
            mStdCha120V:) RAW="$RAW $1$2"; [ $2 = 1 ] && STD=1 ;;
            VCMS_RDY:) VR=$2 ;;
            VCMS_CHGALARM_STA:) VA=$2 ;;
            mChgSts:) CS=$2 ;;
            mDisplaySoc:) case $2 in ''|*[!0-9]*) ;; *) [ $2 -le 200 ] && SOC=$2 ;; esac ;;
            mChargingIntegratedRemTime:) REM=$2 ;;
            *) RAW="$RAW $1$2" ;;
        esac
        shift 2
    done
    if [ $VR = 1 ]; then case $VA in 7|8|10) ST=1 ;; x|255) ;; *) ST=0 ;; esac
    else case $CS in x|255) ;; 1) ST=1 ;; *) ST=0 ;; esac; fi
    RAW="$RAW VCMS_RDY:$VR VCMS_CHGALARM_STA:$VA mChgSts:$CS"
    CHG=$FAST AC=0
    [ $FAST = x ] && [ $STD != x ] && CHG=0
    if [ $STD != 1 ]; then ACOK=; elif [ $FAST != 1 ] && acok; then CHG=$ST AC=1; fi
}
note() { # to the log when something changed; $2 = with every value (for finding the car's power reading)
    X="$1 fast=$FAST ac=$STD charging=$ST show=$CHG soc=$SOC left=$REM ign=$IGN1/$IGN2 acc=$ACC door=$DOOR ig3=$IG3"
    [ -z "$2" ] && [ "$X" = "$LAST" ] && return
    LAST=$X; say "$X$RAW"
}

# IG3 keeps the head unit up and the range coming, as in Dog Mode; no climate.
ig3on() {
    IGSENT=1; IGAT=$(now); held
    send ig3-relay tm_hscan_service 96 i32 3; send ig3-drive tm_hscan_service 152 i32 1; send ig3-on com.hkmc.micom.hev 39 i32 1
}
ig3off() { # until the car says it's off; not when Dog Mode has it now, and only once when the car is on (it's the car's then)
    [ $IGSENT = 1 ] || return
    T=0
    while [ $T -lt 3 ]; do
        dog && break
        send ig3-off com.hkmc.micom.hev 39 i32 0; sleep 1
        send ig3-relay-off tm_hscan_service 96 i32 0; send ig3-drive-off tm_hscan_service 152 i32 0
        T=$((T+1)); W=0
        while [ $W -lt 8 ]; do
            sleep 1; state; W=$((W+1))
            [ "$IG3" = 0 ] || ison && break 2
        done
    done
    [ "$IG3" = 0 ] || say "IG3 is still on: the car's own"
    IGSENT=0; held
}
# The car turns its screen off when it's switched off, and again after its goodbye animation: see dogmode.sh lcdon.
lit() { LCD=1; held; service call com.hkmc.micom.power 10 i32 1 i32 0 i32 0 i32 1 >/dev/null 2>&1; }
dark() {
    [ $LCD = 1 ] || return
    # Someone may just have switched the car on: only on a reading of now, and lit again if it came in between.
    T=0; while state; [ $OK = 0 ] && [ $T -lt 5 ]; do T=$((T+1)); sleep 1; done
    if [ $OK = 0 ]; then say "the ignition can't be read: the screen is left to the car"
    elif [ $IGN1 = false ] && ! dog; then
        send screen-off com.hkmc.micom.power 10 i32 0 i32 0 i32 0 i32 0; state
        [ $OK = 1 ] && [ $IGN1 = true ] && send screen-on com.hkmc.micom.power 10 i32 1 i32 0 i32 0 i32 1
    fi
    LCD=0; held
}
focus() {
    F=$(dumpsys window windows | grep mCurrentFocus)
    case $F in *dev.ccnc.charge/*) F0= ;; *)
        [ "$F" = "$F0" ] || say "in front:$F"
        F0=$F; am start -n dev.ccnc.charge/.MainActivity >/dev/null 2>&1 ;;
    esac
}
# The car's goodbye animation leaves a black window above every app (dogmode.sh nogoodbye). It starts when the driver's
# door opens and takes about 6 s; stopped halfway it would leave the car's keys and sound blocked.
goodbye() {
    [ $BYED = 0 ] && [ $OFFAT != 0 ] || return   # OFFAT 0: the car is on
    A=$OFFAT; [ $DOORAT -gt $A ] && A=$DOORAT
    [ $(($(now)-A)) -ge 10 ] || return
    BYED=1; am force-stop com.mobis.welcome >/dev/null 2>&1; say "goodbye animation stopped"
}
back() { put off; dark; ig3off; }
bye() { [ -n "$WPID" ] && kill $WPID 2>/dev/null; P=; [ -f $D/pid ] && read P < $D/pid; [ "$P" = $$ ] && rm -f $D/pid; exit $1; }
trap 'say "stopped"; trap : INT TERM HUP; back; bye 1' INT TERM HUP

# A log from many drives stays small: a new one after 200 KB.
set -- $1 $(ls -l $D/log 2>/dev/null)
case $5 in ''|*[!0-9]*) ;; *) [ $5 -gt 200000 ] && mv $D/log $D/log.old ;; esac
echo x > $D/ig3; watch
# What one killed in this boot left on.
B= L=0 I=0; [ -f $D/held ] && read B L I < $D/held
if [ "$B" = "$BOOT" ] && [ "$L$I" != 00 ]; then
    say "an earlier one was killed: screen=$L ig3=$I"
    T=0; while [ $T -lt 5 ]; do state; [ $OK = 1 ] && break; T=$((T+1)); sleep 1; done
    LCD=$L IGSENT=$I; back
fi
put off
[ $1 = release ] && bye 0
say "watching"

# The screen, until WHY it ends.
screen() {
    rm -f $APP/cmd; WHY=; K=0 GN=0 GONE=0 IGTRY=0 F0= ACC0=$ACC; S0=$(now); LIVEAT=$S0 NEWAT=$S0 SAID=$S0 SIG=
    note show all; put show; lit; focus
    while [ -z "$WHY" ]; do
        sleep 2; state; hev; R=$(now)
        if dog; then WHY=dog; break; fi
        ison && { WHY=on; break; }
        hidden && { WHY=hide; break; }
        case $CHG in 1) GONE=0 ;; x) ;; *) GONE=$((GONE+1)); [ $GONE -ge 3 ] && { WHY=ended; break; } ;; esac
        [ $SOC = x ] || LIVEAT=$R
        [ $((R-LIVEAT)) -ge $STALE ] && { WHY=stale; break; }
        [ $SOC = x ] || [ "$SOC $REM" = "$SIG" ] || { SIG="$SOC $REM"; NEWAT=$R; }
        L=$FROZEN; [ $AC = 1 ] && L=$FROZENAC
        [ $((R-NEWAT)) -ge $L ] && { WHY=frozen; break; }
        put show
        # IG3 only when the car doesn't have it on by itself
        if [ "$IG3" = 1 ]; then IGTRY=0; [ $IGSENT = 1 ] && [ $((R-IGAT)) -ge $RENEW ] && { say "renewing IG3"; ig3on; }
        elif [ $((R-S0)) -ge $HOLD ] && [ $IGTRY -lt 5 ] && [ $((R-IGAT)) -ge 60 -o $IGSENT = 0 ]; then IGTRY=$((IGTRY+1)); ig3on; fi
        if [ $((R-SAID)) -ge 30 ]; then SAID=$R; note show all; else note show; fi
        goodbye
        K=$((K+1)); if [ $((K%3)) = 0 ] || [ "$ACC" != "$ACC0" ]; then ACC0=$ACC; [ "$IGN1" = false ] && { lit; focus; }; fi
    done
    say "over: $WHY"
    # Dog Mode has the screen and IG3 now.
    if [ $WHY = dog ]; then LCD=0 IGSENT=0; held; fi
    back
}

# SKIP: this charge was hidden (hide), or its data was old (stale, frozen at SIG): not shown again until that changes.
N=0 Z=0 ONAT=0 SKIP= OLD=0 LOST=0
while :; do
    state; hev; R=$(now); note watch
    if [ $OK = 1 ]; then LOST=0; else LOST=$((LOST+1)); [ $LOST -ge 450 ] && { say "the car can't be read"; bye 1; }; fi
    # The switch-off broadcast comes before the ignition reads off, so "on" only counts after a while.
    if [ "$IGN1" = true ]; then [ $ONAT = 0 ] && ONAT=$R; [ $((R-ONAT)) -ge 20 ] && { say "the car is on"; bye 0; }; else ONAT=0; fi
    case $CHG in 1) Z=0 ;; x) ;; *) OLD=0; Z=$((Z+1)); [ $Z -ge 3 ] && SKIP= ;; esac
    case $SKIP in stale) [ $SOC = x ] || SKIP= ;; frozen) [ $SOC = x ] || [ "$SOC $REM" = "$SIG" ] || SKIP= ;; esac
    if [ $CHG != 1 ] || [ -n "$SKIP" ] || ! off || dog; then N=0
    elif [ $SOC != x ]; then
        N=$((N+1))
        if [ $N -ge 2 ]; then
            N=0; screen
            case $WHY in hide|stale|frozen) SKIP=$WHY ;; esac
        fi
    else
        # Charging by the flag, but the car is silent: that may be old. IG3 brings the readings; asked for once a charge.
        N=0
        case $OLD in
            0) OLD=$R ;;
            done) ;;
            *) if [ $IGSENT = 0 ]; then [ $((R-OLD)) -ge 6 ] && [ "$IG3" != 1 ] && { say "asking for fresh readings"; ig3on; OLD=$R; }
               elif [ $((R-OLD)) -ge 20 ]; then say "no readings"; ig3off; OLD=done; fi ;;
        esac
    fi
    # The readings came and it wasn't charging, or the car was switched on meanwhile
    [ $IGSENT = 1 ] && { [ $CHG != 1 ] || [ "$IGN1" = true ]; } && { ig3off; OLD=0; }
    sleep 2
done
