#!/system/bin/sh
# Installed: ccNC Voice takes the language at its next start (it starts again on the next button press).
. ./scripts/common.sh
for f in files/voice/vosk/am/final.mdl files/voice/vosk/grammar.json files/voice/brain/brain.bin files/voice/tts/bank.idx; do
    [ -s "$f" ] || { log "FAIL: no $f in the pack"; exit 1; }
done
am force-stop "$PKG" >/dev/null 2>&1
log "installed: ccNC Voice speaks this language when the head unit is set to it"
exit 0
