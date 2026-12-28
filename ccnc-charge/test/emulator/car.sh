# shellcheck shell=ksh
# The made-up car on the emulator (run.sh): sourced by the real chargescreen.sh in place of the unit's PATH. The car's own
# services answer from files in $CAR; the display, windows, apps and the log are the emulator's.
CAR=/data/local/tmp/car
export PATH=/system/bin:/system/xbin
v() { read x < $CAR/$1; echo $x; }
dumpsys() {
    case $1 in
        com.hkmc.micom.bcm) i=$(v ign); echo " mDrvOpenedState: $(v door)"; echo " mACCStatus: $(v acc)"; echo " mIgnition1: $i"; echo " mIgnition2: $i" ;;
        com.hkmc.micom.hev) l=255; [ $(v awake) = 1 ] && l=$(v soc)
            echo " mChargingIntegratedRemTime: $(v left)"; echo " mDisplaySoc: $l"; echo " mStdCha120V: $(v l1)"; echo " mStdCha: $(v ac)"; echo " fastCharging: $(v fast)"; c=0; { [ "$(v ac)" = 1 ] || [ "$(v l1)" = 1 ]; } && c=7; echo " VCMS_RDY: 1"; echo " VCMS_CHGALARM_STA: $c" ;;
        window) /system/bin/dumpsys window displays ;;   # where a newer Android lists the window in front
        *) /system/bin/dumpsys "$@" ;;
    esac
}
service() {
    shift; echo "$(date +%s) $*" >> $CAR/calls
    case "$*" in
        "com.hkmc.micom.power 10 i32 1 "*) input keyevent 224 ;;
        "com.hkmc.micom.power 10 i32 0 "*) input keyevent 223 ;;
        "com.hkmc.micom.hev 39 i32 1") echo 1 > $CAR/ig3; log -p d -t SystemService "SYS_IGN3_STATUS_M: 1" ;;
        "com.hkmc.micom.hev 39 i32 0") echo 0 > $CAR/ig3; log -p d -t SystemService "SYS_IGN3_STATUS_M: 0" ;;
    esac
    echo "Result: Parcel(00000000 00000000)"
}
