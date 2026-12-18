#!/bin/sh
# Host tests of ccNC's HMG-API hooks (creta/mod/src: Logic) and the root service's command policy, plus source checks
# that the start-up chooser's host mode stays within its rules. Plain JDK; android.jar only to load RootServer.
set -e
R=$(cd "$(dirname "$0")/../.." && pwd)
ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}
JAR="$ANDROID_HOME/platforms/$(ls "$ANDROID_HOME/platforms" | sort -V | tail -1)/android.jar"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac --release 8 -Xlint:-options -nowarn -d "$T" -cp "$JAR" "$R/creta/mod/src/dev/ccnc/hmgapi/Logic.java" \
    "$R/ccnc-common/java/dev/ccnc/common/RootServer.java" "$R/ccnc-common/java/dev/ccnc/common/HomeChoice.java" \
    "$R/creta/test/HooksTest.java" "$R/creta/test/ContrastTest.java" "$R/creta/test/ChooserFramesTest.java" -sourcepath "$R/ccnc-common/java" 2>&1 | grep -v '^Note:' || true
fail=0
java -cp "$T:$JAR" HooksTest || fail=1
java -cp "$T:$JAR" ContrastTest || fail=1
java -ea -cp "$T:$JAR" dev.ccnc.common.ChooserFramesTest || fail=1
ok() { if eval "$2"; then echo "ok    $1"; else echo "FAIL  $1"; fail=1; fi; }
H=$R/creta/mod/src/dev/ccnc/hmgapi/CcncHooks.java
C=$R/ccnc-common/java/dev/ccnc/common/StartupChooser.java
code() { grep -v '^[[:space:]]*\(\*\|//\|/\*\)' "$@"; }   # without comment lines
ok "hooks: never HIDE_CONSENT_SCREEN or CLOSE_CONSENTSCREEN_FORCE" "! code '$H' | grep -q 'HIDE_CONSENT\|CLOSE_CONSENTSCREEN'"
ok "hooks: leave the observe-only windowParams factory alone" "! grep -q 'ConsentScreen.windowParams' '$H'"
gpu=$(sed -n '/static void requestHardware(/,/^        }/p' "$H")
if [ "$(printf '%s\n' "$gpu" | grep -E 'lp\.[^=]*=' | sed 's/^ *//')" = 'lp.flags |= WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;' ] &&
   printf '%s\n' "$gpu" | grep -q 'Logic.chooserWindow(Points.get(cl, ROOT, owner)' &&
   printf '%s\n' "$gpu" | grep -q '!on(sys, "consent") || !ours(sys, HOME)' &&
   printf '%s\n' "$gpu" | grep -q 'Logic.crashedWithChooser(read(m), me)'; then
    echo "ok    chooser: only the acceleration bit after the root, switch, signer and crash checks"
else
    echo "FAIL  chooser acceleration guard"; fail=1
fi
ok "chooser: measure the first drawing canvas" "grep -q 'canvasHardware=.*c.isHardwareAccelerated()' '$C'"
ok "hooks: confirm() only through ConsentOps (canClose first)" "[ \$(grep -c 'Points.call(scl, CONFIRM' '$H') = 1 ] && grep -q 'if (!screen.canClose()) {' '$R/creta/mod/src/dev/ccnc/hmgapi/Logic.java' && [ \$(grep -c 'screen.confirm()' '$R/creta/mod/src/dev/ccnc/hmgapi/Logic.java') = 1 ]"
ok "hooks: no gear, ACC or reverse reading" "! code '$H' '$R/creta/mod/src/dev/ccnc/hmgapi/Logic.java' | grep -qi 'gear\|ACC_STATUS\|reverse\|vehicle'"
ok "chooser: host mode continues only through the hook" "grep -q 'if (hostOps != null) {' '$C' && grep -q 'op(OP_CONTINUE)' '$C'"
ok "chooser: reads no gear or ACC anywhere" "! code '$C' | grep -qi 'gear\|StartupScreen.acc\|ACC_STATUS'"
ok "chooser: host mode never quits the host's main looper" "grep -q 'if (hostParent != null) return;   // the host' '$C'"
ok "chooser: host mode doesn't install ccNC's crash handler in the host" "grep -q 'if (hostParent == null) Themes.apply(ctx);' '$C'"
ok "Home: no default-profile broadcast of its own under HMG-API" "grep -q 'Backend.hmgapi()) return;   // the HMG-API mod' '$R/ccnc-home/src/main/java/dev/ccnc/home/StartupProfile.java'"
ok "popup hook: a new start-up screen clears the last chooser's state" "grep -q 'beforeHookedMethod(Param p) { ops = null; screen = null; root = null;' '$H'"
ok "popup hook: elapsedRealtime only (counts while the unit sleeps)" "! code '$H' | grep -q 'uptimeMillis'"
ok "popup hook: only the loading dialog (id/loading_icon)" "grep -q 'isLoadingDialog(p.args\[0\])' '$H' && grep -q '\"loading_icon\", \"id\"' '$H'"
ok "volume: the hook only reads the gate (no binder call on the volume path)" "grep -q 'if (gate.skip(both, android.os.SystemClock.elapsedRealtime())) p.setResult(null);' '$H' && [ \$(grep -c 'barRunning(' '$H') = 2 ] && grep -q 'return barRunning(c);' '$H'"
ok "volume: the property only when both hooks are in" "grep -q 'if (a && b)' '$H'"
ok "root service: callers' signer checked" "grep -q 'signedLikeUs(' '$R/ccnc-common/java/dev/ccnc/common/RootServer.java'"
ok "export: raw logs not world-readable" "! grep -q 'chmod 777\\|chmod 666' '$R/ccnc-common/java/dev/ccnc/common/DevMenu.java'"
[ $fail = 0 ] && echo "all host checks passed" || { echo "FAILED"; exit 1; }
