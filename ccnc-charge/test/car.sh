# shellcheck shell=ksh
# A made-up car for chargescreen.sh (sourced through CHARGE_TEST; see charge-test.sh). sleep moves its clock, tick() is
# the scenario: called once per second of that clock with the time in $U. Readings live in files: calls run in subshells.
DC=$CHARGE_CAR
val() { read x < $DC/$1; echo $x; }
set_() { echo "$2" > $DC/$1; }
ig3() { set_ ig3on $1; echo "12-24 09:00:00.000 D/SystemService( 1119): SYS_IGN3_STATUS_M: $1" >> $DC/events; }
. $DC/scenario
read U x < $DC/proc/uptime; U=${U%.*}; [ $U = 0 ] && tick
sleep() {
    s=0
    while [ $s -lt $1 ]; do s=$((s+1)); read U x < $DC/proc/uptime; U=$((${U%.*}+1)); echo "$U.00 0" > $DC/proc/uptime; tick; done
    cc=; [ -f $CHARGE_DIR/status ] && read cc < $CHARGE_DIR/status; echo "$U ${cc##* }" >> $DC/screen
    [ $U -lt 3000 ] || exit 9
    command sleep 0.012
}
# cs / va as set, or with "auto" what a charging car says: while plugged in and not on a car with the other one
sts() { v=$(val $1); [ "$v" = auto ] || { echo $v; return; }
    if [ $(val ac) = 1 ] || [ $(val l1) = 1 ]; then [ $1$(val vcms) = va1 ] && echo 7 || { [ $1$(val vcms) = cs0 ] && echo 1 || echo 0; }; else echo 0; fi; }
dumpsys() {
    case $1 in
        com.hkmc.micom.bcm)
            [ $(val broken) = 1 ] && return
            [ $(val onend) = 1 ] && grep -q 'over: ended' $CHARGE_DIR/log && set_ ign true   # switched on right then
            i=$(val ign); echo " mDrvOpenedState: $(val door)"; echo " mLockState: 1"; echo " mACCStatus: $(val acc)"; echo " mIgnition1: $i"; echo " mIgnition2: $i" ;;
        com.hkmc.micom.hev)
            l=255; { [ $(val awake) = 1 ] || [ $(val ign) = true ] || [ $(val ig3on) = 1 ]; } && { l=$(val soc); set_ flag $(val fast); }
            echo "  mElectricMotorUsage:255"; echo "  mChargeState: 0"; echo "  mElectricDTE: 200"; echo "  mChargingIntegratedRemTime: $(val left)"; echo "  mDisplaySoc: $l"
            echo "  mStdCha120V: $(val l1)"; echo "  mStdCha: $(val ac)"; echo "  targetSoc_quick: 160"; echo "  fastCharging: $(val flag)"; echo "  mChgSts: $(sts cs)"; echo "  VCMS_RDY: $(val vcms)"; echo "  VCMS_CHGALARM_STA: $(sts va)"; echo "  VCMS_PWRDIS: 32767" ;;
        window) if [ $(val covered) = 1 ]; then echo "  mCurrentFocus=Window{2 u0 Welcome}"; else echo "  mCurrentFocus=Window{1 u0 dev.ccnc.charge/dev.ccnc.charge.MainActivity}"; fi ;;
    esac
}
service() {
    shift; read U x < $DC/proc/uptime; U=${U%.*}; echo "$U $*" >> $DC/calls
    case "$*" in
        "com.hkmc.micom.hev 39 i32 1") [ $(val ig3works) = 1 ] && ig3 1 ;;
        "com.hkmc.micom.hev 39 i32 0") [ $(val ig3car) = 1 ] || ig3 0 ;;
    esac
    echo "Result: Parcel(00000000 00000000)"
}
settings() { echo "$*" >> $DC/asked; [ "$3" = ccnc_charge_screen_ac ] && val acon; }
am() { read U x < $DC/proc/uptime; echo "${U%.*} am $*" >> $DC/calls; }
logcat() { exec tail -n +1 -f $DC/events; }
