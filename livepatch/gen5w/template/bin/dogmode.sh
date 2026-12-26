#!/system/bin/sh
# ccNC Dog Mode (ccnc-dog): keeps the climate on while the car is off and locked. The app's Start button runs it as root
# in the background:
#   dogmode.sh <code> <temperature>    code = half degrees above 14 C, as the car takes it: 14 21.0
# The app only shows screens. This writes $D/status ("<boot id> <uptime> <screen> <arguments>"); the app answers with
# "cancel" in its files/cmd, which counts only until the climate starts.
# Car off, doors closed -> countdown -> lock -> IG3 on -> remote climate start, the calls the stock Bluelink app makes.
# It ends when the car is unlocked, opened or switched on. There is no time limit, and once the climate runs nothing else
# ends it: a reading that fails or a low battery must not leave an animal without climate. The same goes from the moment
# the doors are locked: a climate that doesn't start is shown in red and tried again, like one that stops.
# mksh and toolbox only (no sed, cut or head on the unit). ccnc-dog/test/dogmode-test.sh runs it against a made-up car.
if [ -n "$DOG_TEST" ]; then . "$DOG_TEST"; else export PATH=/sbin:/vendor/bin:/system/sbin:/system/bin:/system/xbin; fi
umask 022
D=${DOG_DIR:-/data/ccnc/dog}; APP=${DOG_APP:-/data/data/dev.ccnc.dog/files}; PROC=${DOG_PROC:-/proc}; QUEUE=${DOG_QUEUE:-/data/nemesis/queue}
JSON=${D%/*}/dogmode.json   # read by the Numen package
CODE=$1; TEMP=$2
case $CODE in ''|*[!0-9]*) exit 2 ;; esac
[ $CODE -ge 6 ] && [ $CODE -le 26 ] || exit 2
case $TEMP in [12][0-9].[05]) ;; *) exit 2 ;; esac
mkdir -p $D || exit 1
P=; [ -f $D/pid ] && read P < $D/pid
[ -n "$P" ] && kill -0 $P 2>/dev/null && grep -q dogmode $PROC/$P/cmdline 2>/dev/null && exit 3
echo $$ > $D/pid
MINSOC=40        # 20 %: the battery comes in half percents
# The car cut IG3, and the climate with it, 15 minutes after IG3 came on (2026-12-23). Both are asked for again before that.
RENEW=${DOG_RENEW:-840}
CHECK=25         # seconds without power use before the screen stops saying the climate runs: normal pauses last up to 12
BOOT=; read BOOT < $PROC/sys/kernel/random/boot_id
RUNID=; read RUNID < $PROC/sys/kernel/random/uuid
RUNNING=0 IGSENT=0 LCD=0 IG3=x FAN=x SOC=x LIVE=0 POW= OUT=0 IGN1= LPID= WPID= K=0 BK=0 GN=0 ACC= ACC0= F0= BYEAT=0 BYEOUT=0 MISS=0 OFFS=0 QUIET=0 RAN=0 WHY= LAST= SAID=0 END=

now() { read u r < $PROC/uptime; echo ${u%.*}; }
say() { echo "$(date +%H:%M:%S) $*" >> $D/log; }
put() { echo "$BOOT $(now) $*" > $D/status.new && mv $D/status.new $D/status; }
json() { # off|armed
    echo "{\"v\":1,\"state\":\"$1\",\"setTempC\":$TEMP,\"id\":\"$RUNID\",\"at\":$(now)000,\"boot\":\"$BOOT\"}" > $JSON.new && mv $JSON.new $JSON; }
cancelled() { CMD=; [ -f $APP/cmd ] && read CMD < $APP/cmd; [ "$CMD" = cancel ]; }
# An install running or a restart waiting for its answer: NEMESIS would restart the head unit under Dog Mode. The same
# signs as ccNC Home's Intro.busy(); a NEMESIS run directly (adb, its own update) has no job file.
updating() {
    [ -f $QUEUE/reboot.req ] || [ -f ${D%/*}/install-unfinished ] && return 0
    B=; [ -f ${D%/*}/busy ] && read B < ${D%/*}/busy; [ -n "$BOOT" ] && [ "$B" = "boot $BOOT" ] && return 0
    for j in $QUEUE/*.job; do [ -f $j ] && grep -qE "^state=(queued|running)" $j && return 0; done
    for j in $(grep -l nemesis $PROC/[0-9]*/cmdline 2>/dev/null); do
        case $(cat $j 2>/dev/null) in nemesisinstall*|nemesisuninstall*|nemesisupdate*|nemesiswipe*|*/nemesisinstall*|*/nemesisuninstall*|*/nemesisupdate*|*/nemesiswipe*) return 0 ;; esac
    done
    return 1
}
UPD="Software is being installed. Try again later."
send() { n=$1; shift; say "$n: $(service call "$@" 2>&1)"; }

# IG3 and the fan as the car reports them. The services' dumps are stale while the car is off; their log lines aren't.
watch() {
    logcat -v time -s SystemService:D DATCService:D 2>/dev/null | while read -r l; do
        case $l in
            *"SYS_IGN3_STATUS_M: 0"*) echo 0 > $D/ig3 ;;
            *"SYS_IGN3_STATUS_M: 1"*) echo 1 > $D/ig3 ;;
            *"DATC_MainBlowerDisp, data = 00"*) echo 0 > $D/fan ;;
            *"DATC_MainBlowerDisp, data = "*) echo 1 > $D/fan ;;
        esac
    done &
    WPID=$!
}
signals() {
    kill -0 $WPID 2>/dev/null || { say "log reader restarted"; watch; }
    V=; read V < $D/ig3; [ -n "$V" ] && IG3=$V
    V=; read V < $D/fan; [ -n "$V" ] && FAN=$V
}
# doors, lock and ignition; OK=1 when all nine were read
state() {
    OK=0
    set -- $(dumpsys com.hkmc.micom.bcm | grep -E "mDrvOpenedState|mPasOpenedState|mRLOpenedState|mRROpenedState|mTrunkOpenedState|mLockState|mACCStatus|mIgnition1|mIgnition2")
    [ $# = 18 ] || return
    [ "$1$3$5$7$9${11}${13}${15}${17}" = "mDrvOpenedState:mPasOpenedState:mRLOpenedState:mRROpenedState:mTrunkOpenedState:mLockState:mACCStatus:mIgnition1:mIgnition2:" ] || return
    DOORS=$2$4$6$8${10} LOCK=${12} ACC=${14} IGN1=${16} IGN2=${18}; OK=1
    # The driver got out: their door was open with the car off.
    case $IGN1$DOORS in false1*) OUT=1 ;; esac
}
show() { # to the log when something changed, and every 10 s
    X="$1 doors=$DOORS lock=$LOCK acc=$ACC ign=$IGN1/$IGN2 read=$OK ig3=$IG3 fan=$FAN soc=$SOC"
    [ "$X" = "$LAST" ] && [ $(($(now)-SAID)) -lt 10 ] && return
    LAST=$X; SAID=$(now); say "$X power=$POW"
}
# switched on: two readings in a row
ison() { [ $OK = 1 ] || return 1; [ $IGN1 = true ] || { GN=0; return 1; }; GN=$((GN+1)); [ $GN -ge 2 ]; }
closed() { [ $OK = 1 ] && [ $DOORS = 00000 ] && [ $IGN1 = false ] && [ $IGN2 = false ]; }
# Battery in half percents (255 while the car is off: SOC keeps the last real reading, x until there is one) and the
# climate's power use (POW, empty when it can't be read). LIVE=1: the car is reporting, so POW isn't an old value.
hev() {
    POW=; LIVE=0
    set -- $(dumpsys com.hkmc.micom.hev | grep -E "mDisplaySoc:|CLMTPWRCNSMPTN")
    while [ $# -ge 2 ]; do
        case $2 in ''|*[!0-9]*) ;; *)
            case $1 in
                mDisplaySoc:) [ $2 -le 200 ] && { SOC=$2; LIVE=1; } ;;
                *CLMTPWRCNSMPTN*) POW=$2 ;;
            esac ;;
        esac
        shift
    done
}
charged() { [ "$SOC" != x ] && [ $SOC -ge $MINSOC ]; }

ig3on() {
    IGSENT=1
    send ig3-relay tm_hscan_service 96 i32 3; send ig3-drive tm_hscan_service 152 i32 1; send ig3-on com.hkmc.micom.hev 39 i32 1
}
ig3off() {
    send ig3-off com.hkmc.micom.hev 39 i32 0; sleep 1
    send ig3-relay-off tm_hscan_service 96 i32 0; send ig3-drive-off tm_hscan_service 152 i32 0
}
climate() { send "climate $1" tm_hscan_service 70 i32 1 i32 $1 i32 $CODE i32 0; }   # 0 start, 1 stop
# The car turns its screen off when it's switched off or the driver's door opens, and again when its goodbye animation
# ends: turnOnByForce brings it back, all zeros gives it back. It can cut the backlight without its black screen, which
# nothing reports, so this is repeated; with the screen on it only sends the backlight command again.
lcdon() { LCD=1; send screen-on com.hkmc.micom.power 10 i32 1 i32 0 i32 0 i32 1; }
focus() {
    F=$(dumpsys window windows | grep mCurrentFocus)
    case $F in *dev.ccnc.dog/*) F0= ;; *)
        [ "$F" = "$F0" ] || say "in front:$F"
        F0=$F; am start -n dev.ccnc.dog/.MainActivity >/dev/null 2>&1 ;;
    esac
}
# The car's goodbye animation leaves a full-screen black window above every app until the car is switched on again. It has
# no way to turn that off, so its service is stopped while the car is still on and the window isn't there. The car starts
# it again with the head unit. Not started again here: it would put the window up at once, maybe over a car being driven.
# With the driver's door already open the animation may be playing: stopped halfway it would leave the car's keys and sound
# blocked, so that waits until it has ended (it takes about 6 s).
nogoodbye() {
    state
    if [ "$IGN1" = true ]; then byebye; else BYEOUT=$OUT; BYEAT=$(($(now)+10)); say "the goodbye animation may be playing"; fi
}
byedue() { # it starts when the driver's door opens, so the wait starts again there
    [ $BYEAT = 0 ] && return
    [ $OUT = 1 ] && [ $BYEOUT = 0 ] && { BYEOUT=1; BYEAT=$(($(now)+10)); }
    [ $(now) -lt $BYEAT ] || byebye
}
byebye() {
    BYEAT=0; am force-stop com.mobis.welcome >/dev/null 2>&1
    case "$(ps | grep com.mobis.welcome)" in '') say "goodbye animation stopped" ;; *) say "the goodbye animation is still there" ;; esac
}
lit() {
    [ "$IGN1" = false ] || return
    case "$(service call com.hkmc.micom.blackscreen 5)" in *"00000000 00000001"*) say "the car had covered the screen" ;; esac
    LCD=1; service call com.hkmc.micom.power 10 i32 1 i32 0 i32 0 i32 1 >/dev/null 2>&1
}
lcdoff() { [ $LCD = 1 ] || return; LCD=0; [ "$IGN1" = false ] && send screen-off com.hkmc.micom.power 10 i32 0 i32 0 i32 0 i32 0; }
front() { # every 5th round and when the car's power state changes: the screen on and Dog Mode in front
    byedue
    K=$((K+1)); [ $((K%5)) = 0 ] || [ "$ACC" != "$ACC0" ] || return
    ACC0=$ACC
    lit; focus
}

# climate and IG3 off, checked: 0 once IG3 is off (or the car is on and it belongs to the car)
stop() {
    [ $IGSENT = 1 ] || return 0
    climate 1; sleep 1; climate 1
    T=0; ON=0
    while [ $T -lt 3 ]; do
        ig3off; T=$((T+1)); W=0; Q=0
        while [ $W -lt 10 ]; do
            sleep 1; state; signals; put ending "$END"; front; W=$((W+1))
            if [ $OK = 1 ] && [ $IGN1 = true ]; then ON=$((ON+1)); [ $ON -ge 2 ] && return 0; fi
            if [ "$IG3" = 0 ]; then Q=$((Q+1)); [ $Q -ge 3 ] && return 0; else Q=0; fi
        done
    done
    return 1
}
readers_off() { [ -n "$LPID" ] && kill $LPID; [ -n "$WPID" ] && kill $WPID; } 2>/dev/null
over() { # the last screen: "over", or "failed" when the driver got out and may have walked away
    E=over; [ $LCD = 1 ] && [ $OUT = 1 ] && case $1 in back*|Cancelled.|*"switched on.") ;; *) E=failed ;; esac
    END=$1
    trap : INT TERM HUP   # not '': the log reader would inherit it and couldn't be stopped
    say "over: $1"; json off; [ $IGSENT = 1 ] && put ending "$1"
    if stop; then put $E "$1"
    else say "IG3 is still on"; put stuck; am start -n dev.ccnc.dog/.MainActivity >/dev/null 2>&1; fi
    readers_off; rm -f $D/pid; say end
    # The screen stays on a moment, after a failure until the owner is back (at most half an hour, for the 12 V battery).
    # Not when Dog Mode was started again meanwhile.
    [ $LCD = 1 ] || exit 0
    if [ $E = failed ]; then
        # A door left open since before doesn't mean the owner is back: it counts once it was closed.
        A=$(now); D0=$DOORS
        while [ $(($(now)-A)) -lt 1800 ] && [ ! -f $D/pid ]; do
            state; ison && break
            if [ $OK = 1 ]; then case $DOORS in 00000) D0=00000 ;; $D0) ;; *) break ;; esac; fi
            byedue; lit; focus; sleep 5
        done
    fi
    A=$(now); while [ $(($(now)-A)) -lt ${DOG_AFTER:-20} ] && [ ! -f $D/pid ]; do state; byedue; lit; sleep 5; done
    [ -f $D/pid ] || { state; lcdoff; }
    exit 0
}
# Killed while the climate runs (the head unit is going down): leave it running, the car stops it at the next switch-off.
trap 'if [ $RUNNING = 1 ]; then say "killed while running"; readers_off; exit 1; else over "Dog Mode was stopped."; fi' INT TERM HUP
# The owner is back: two readings in a row say switched on, unlocked or open. A lone one is forgotten after a while.
back() {
    [ $OK = 1 ] || { MISS=$((MISS+1)); [ $MISS -ge 5 ] && BK=0; return 1; }
    MISS=0
    if [ "$LOCK" = 0 ] && [ $DOORS = 00000 ] && [ $IGN1 = false ]; then BK=0; return 1; fi
    BK=$((BK+1)); WHY="lock=$LOCK doors=$DOORS ign=$IGN1"; [ $BK -ge 2 ]
}

mv $D/log $D/log.old 2>/dev/null; rm -f $D/logcat.txt* $APP/cmd; echo x > $D/ig3; echo x > $D/fan
say "start: $TEMP C (code $CODE)"
watch
# -r2048 in one word: the unit's logcat takes "-r 2048" as a filter and quits
logcat -v time -f $D/logcat.txt -r2048 -n 3 -s WelcomeService:V VideoSetupService:V SystemService:V MicomPowerService:V BlackScreenService:V LcdControl:V BCMService:V HEVService:V DATCService:V MicomD:D TAS_Power:V TAS_BODY:V AndroidRuntime:E &
LPID=$!
put leave; hev
[ "$SOC" = x ] && over "Battery level isn’t available."
charged || over "Battery is below 20%."
updating && over "$UPD"
json armed   # while the car is still on: Numen's link ends when it's switched off
nogoodbye

# 1. the car is switched off
A=$(now)
while :; do
    put leave; state; hev; signals; show leave
    cancelled && over "Cancelled."
    charged || over "Battery is below 20%."
    [ $OK = 1 ] && [ $IGN1 = false ] && [ $IGN2 = false ] && break
    [ $(($(now)-A)) -gt 900 ] && over "The vehicle wasn’t switched off."
    sleep 1
done
sleep 1; state; sleep 1; lcdon

# 2. the driver out, doors closed: a countdown an open door resets, then lock and check it
A=$(now); LOCKED=0
while [ $LOCKED = 0 ]; do
    CD=5
    while :; do
        state; signals; show locking
        ison && over "The vehicle was switched on."
        cancelled && over "Cancelled."
        [ $(($(now)-A)) -gt 600 ] && over "You didn’t leave in time."
        if closed && [ $OUT = 1 ]; then [ $CD -le 0 ] && break; put locking $CD; CD=$((CD-1)); else put leave; CD=5; fi
        front; sleep 1
    done
    updating && over "$UPD"
    T=0; OPEN=0
    while [ $T -lt 3 ] && [ $LOCKED = 0 ] && [ $OPEN = 0 ]; do
        T=$((T+1)); W=0; send lock com.hkmc.micom.bcm 5 i32 1
        while [ $W -lt 5 ]; do
            put locking 0; sleep 1; state; front; W=$((W+1))
            [ $OK = 1 ] || continue
            ison && over "The vehicle was switched on."
            cancelled && over "Cancelled."
            closed || { OPEN=1; break; }
            [ "$LOCK" = 0 ] && { LOCKED=1; break; }
        done
    done
    [ $LOCKED = 0 ] && [ $OPEN = 0 ] && over "The doors couldn’t be locked."
done
say locked

# 3. IG3, then the climate. 0 = sent, 1 = sent without IG3 reported on, 2 = the owner is back. $1: the screen meanwhile.
begin() {
    I=0; TICK=$SOC; SOC=x
    while [ $I -lt 20 ]; do
        case $I in 0|3|6) ig3on ;; esac
        sleep 1; state; signals; show begin; put $1; front; back && { [ "$SOC" = x ] && SOC=$TICK; return 2; }
        [ "$IG3" = 1 ] && break
        I=$((I+1))
    done
    # the battery level comes back about half a second after IG3
    I=0; while [ "$IG3" = 1 ] && [ "$SOC" = x ] && [ $I -lt 5 ]; do hev; I=$((I+1)); [ "$SOC" = x ] && sleep 1; done
    [ "$SOC" = x ] && SOC=$TICK
    echo x > $D/fan; FAN=x; climate 0; SENTAT=$(now); BAD=0
    [ "$IG3" = 1 ]
}
stopped() { STOPS=$((STOPS+1)); SINCE=${1:-$(date +%H:%M)}; [ -n "$STOP1" ] || STOP1=$SINCE; }
RUNNING=1; T0=$(now); TRY=0; NEXT=0; SINCE=; BAD=0; BADAT=0; POWAT=0; STOPS=0; STOP1=; HUSH=0; ZERO=
begin wait; R=$?
[ $R = 2 ] && { RUNNING=0; over "back 0 0 0"; }
SOC0=$SOC; R0=$(now); ONAT=$R0
[ $R = 1 ] && { BAD=5; OFFS=$((R0-T0)); stopped; say "IG3 didn't come on"; }

# 4. until the owner is back. A climate that stops is started again: twice at once, then every 5 minutes.
while :; do
    state; signals; hev; R=$(now)
    [ -n "$SINCE" ] && OFFS=$((OFFS+R-R0)); R0=$R
    back && break
    LOW=-; charged || LOW=$((SOC/2))
    # The last sign of the climate. Its power use drops to 0 for some seconds now and then; where it can't be read the
    # fan alone counts. An old value, from before the car went quiet (LIVE=0), is no sign. ZERO: since when there's none.
    if [ $((R-SENTAT)) -gt 3 ] && [ "$IG3$LIVE" != x0 ]; then
        case $POW in '') [ "$FAN" = 1 ] && POWAT=$R ;; 0) ;; *) [ $LIVE = 1 ] && POWAT=$R ;; esac
    fi
    if [ $POWAT = $R ]; then ZERO=; elif [ -z "$ZERO" ]; then ZERO=$(date +%H:%M); fi
    if [ $POWAT -gt $SENTAT ]; then QUIET=$((R-POWAT)) LIMIT=60; else QUIET=$((R-SENTAT)) LIMIT=20; fi
    [ "$FAN" = 1 ] && LIMIT=180
    if [ "$IG3" = 0 ] || [ "$FAN" = 0 ]; then
        [ $BAD = 0 ] && BADAT=$R; BAD=$((BAD+1)); S=bad
        [ $BAD = 5 ] && [ -z "$SINCE" ] && OFFS=$((OFFS+R-BADAT))
    elif [ $QUIET -ge $LIMIT ]; then BAD=5; S=bad; [ -n "$SINCE" ] || OFFS=$((OFFS+QUIET))   # it stopped back then
    elif [ $POWAT -le $SENTAT ] && [ "$FAN" != 1 ]; then BAD=0; S=wait
    else BAD=0; S=run; SINCE=; TRY=0; NEXT=0; RAN=1; fi
    if [ $S = run ] && [ $QUIET -ge $CHECK ]; then
        [ $HUSH = 1 ] || say "no power use for $QUIET s, fan=$FAN"; HUSH=1
    else [ $HUSH = 0 ] || say "power use again or stopped"; HUSH=0; fi
    if [ $S = run ] && [ $BK = 0 ] && [ $((R-ONAT)) -ge $RENEW ]; then
        say "renewing after $((R-ONAT)) s"; ONAT=$R; ig3on; climate 0
    fi
    if [ $BAD -ge 5 ]; then
        [ -n "$SINCE" ] || { if [ $QUIET -ge $LIMIT ]; then stopped $ZERO; else stopped; fi; say "the climate stopped (ig3=$IG3 fan=$FAN quiet=$QUIET), $((R-ONAT)) s after it was last asked for"; }
        if [ $R -ge $NEXT ]; then
            TRY=$((TRY+1)); [ $TRY -ge 2 ] && NEXT=$((R+300))
            say "starting it again, try $TRY"
            begin "stopped $SINCE"; [ $? = 2 ] && break
            ONAT=$(now)
            [ "$IG3" = 1 ] || BAD=5
        fi
    fi
    if [ -n "$SINCE" ]; then put stopped $SINCE
    elif [ $S = wait ]; then put wait
    # "running" only while everything says so: not at the first sign of the owner, a stop or a long pause
    elif [ $S = bad ] || [ $BK != 0 ] || [ $HUSH = 1 ]; then put check $((R-T0)) $LOW
    else put run $((R-T0)) $LOW; fi
    show $S; front; sleep 1
done
# for the last screen: seconds the climate ran, battery used in percent, seconds it had stopped, how often, first when
# (one that never showed a sign of running didn't run; one without a sign for longer than a normal pause had stopped)
R=$(now)
if [ $RAN = 0 ]; then OFFS=$((R-T0))
elif [ -n "$SINCE" ]; then OFFS=$((OFFS+R-R0))
# (with the fan reported on, a pause as long as that may still be one; a single bad round can be the unlocking itself)
elif [ $QUIET -ge 60 ] || { [ $QUIET -ge $CHECK ] && [ "$FAN" != 1 ]; }; then OFFS=$((OFFS+QUIET)); stopped $ZERO
elif [ $BAD -ge 2 ]; then OFFS=$((OFFS+R-BADAT)); stopped; fi
[ $OFFS -gt $((R-T0)) ] && OFFS=$((R-T0))
say "ran $((R-T0-OFFS)) s, stopped $OFFS s in $STOPS stops: $WHY; ig3=$IG3 fan=$FAN power=$POW"
USED=0; [ "$SOC0" != x ] && [ "$SOC" != x ] && [ $SOC0 -gt $SOC ] && USED=$(((SOC0-SOC)/2))
RUNNING=0
over "back $((R-T0-OFFS)) $USED $OFFS $STOPS $STOP1"
