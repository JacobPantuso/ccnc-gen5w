# shellcheck shell=ksh
# A made-up car for dogmode.sh (sourced through DOG_TEST; see dogmode-test.sh). sleep moves its clock, tick() is the
# scenario: called once per second of that clock with the time in $U. Readings live in files: calls run in subshells.
DC=$DOG_CAR
val() { read x < $DC/$1; echo $x; }
set_() { echo "$2" > $DC/$1; }
event() { echo "12-23 13:00:00.000 D/$1( 1119): $2" >> $DC/events; }
fan() { event DATCService "[DATC] onEvent::key = DATC_MainBlowerDisp, data = 0$1"; }
ig3() { [ $1 = 1 ] && { [ $(val ig3on) = 0 ] || [ $(val renews) = 1 ]; } && set_ ig3at $U; set_ ig3on $1; event SystemService "SYS_IGN3_STATUS_M: $1"; }
. $DC/scenario
# the car's own limit: IG3 and the climate go off this long after IG3 came on (or was asked for again, renews=1)
limit() { [ $(val cut) = 0 ] || [ $(val ig3on) = 0 ] || [ $((U-$(val ig3at))) -lt $(val cut) ] || { set_ power 0; fan 0; ig3 0; }; }
U=0; tick
DOG_RENEW=$(val renew)
sleep() {
    s=0
    while [ $s -lt $1 ]; do s=$((s+1)); read U x < $DC/proc/uptime; U=$((${U%.*}+1)); echo "$U.00 0" > $DC/proc/uptime; tick; limit; done
    [ -s $DC/status.log ] && read ll < $DC/last; read cc < $DOG_DIR/status 2>/dev/null
    [ "$cc" = "$ll" ] || { echo "$cc" >> $DC/status.log; echo "$cc" > $DC/last; }
    command sleep 0.012
}
dumpsys() {
    case $1 in
        com.hkmc.micom.bcm)
            [ $(val broken) = 1 ] && return
            i=$(val ign); for d in Drv Pas RL RR; do echo " m${d}OpenedState: $(val door)"; done
            echo " mTrunkOpenedState: 0"; echo " mLockState: $(val lock)"; echo " mACCStatus: 2"; echo " mIgnition1: $i"; echo " mIgnition2: $i" ;;
        com.hkmc.micom.hev)
            if [ $(val ign) = true ] || [ $(val ig3on) = 1 ]; then echo " mDisplaySoc: $(val soc)"; else echo " mDisplaySoc: 255"; fi
            echo " DATC_CLMTPWRSUM_W: 0"; echo " DATC_CLMTPWRCNSMPTN_W: $(val power)"
            [ $(val quick) = 1 ] && { set_ quick 0; set_ ign false; set_ door 1; } ;;   # off and out at once
        window) if [ $(val covered) = 1 ]; then echo "  mCurrentFocus=Window{2 u0 Welcome}"; else echo "  mCurrentFocus=Window{1 u0 dev.ccnc.dog/dev.ccnc.dog.MainActivity}"; fi ;;
    esac
}
service() {
    shift; read U x < $DC/proc/uptime; U=${U%.*}; echo "$U $*" >> $DC/calls
    case "$*" in
        "com.hkmc.micom.bcm 5 i32 1") [ $(val locks) = 1 ] && set_ lock 0 ;;
        "com.hkmc.micom.hev 39 i32 1") [ $(val ig3works) = 1 ] && ig3 1 ;;
        "com.hkmc.micom.hev 39 i32 0") [ $(val ig3off) = 1 ] && ig3 0 ;;
        "tm_hscan_service 70 i32 1 i32 0 "*) [ $(val ig3on) = 1 ] && [ $(val climateworks) = 1 ] && { [ $(val fanreport) = 1 ] && fan 1; set_ power 40; } ;;
        "tm_hscan_service 70 i32 1 i32 1 "*) set_ power 0; [ $(val fanreport) = 1 ] && fan 0 ;;
    esac
    echo "Result: Parcel(00000000 00000000)"
}
ps() { :; }
am() { read U x < $DC/proc/uptime; echo "${U%.*} am $*" >> $DC/calls; }
logcat() { case "$*" in *" -f "*) exec tail -n +1 -f $DC/files/none 2>/dev/null ;; *) exec tail -n +1 -f $DC/events ;; esac; }
