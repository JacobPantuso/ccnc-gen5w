#!/bin/bash
# Builds ccNC for Gen5W as an HMG-API mod (id ccnc-gen5w), next to the NEMESIS package.
#   V=2.0.8 HMGAPI_SRC=<HMG-API checkout> ./mkhmgapi.sh   -> dist/ccnc-gen5w-<V>.zip, ccnc-gen5w-<V>.sha256
# The apps come from the NEMESIS package's build (livepatch/gen5w/mkgen5w.sh, run first with the same V: car builds
# signed with the release key, all checked there), so both packages carry the same APKs. SKIP_BUILD=1 reuses its last
# tree (livepatch/gen5w/dist/tree) when that is version V.
# Signed with ccNC's HMG-API author key (HMGAPI_KEY, default keys/hmgapi-author.key, private): every version must
# be signed with the same key, or HMG-API treats it as another mod. A new key:
#   java -cp <HMG-API checkout>/out/engine-host hmgapi.engine.Signing keygen keys/hmgapi-author.key
# (out/engine-host appears after the first tools/mkmodpkg.sh or tools/check-scripts.sh run there).
#
# What the mod has: the 12 apps, a launcher tile for ccNC Home, Home's notification listener (patches.json) and ccNC's
# root service (dev.ccnc.common.RootServer, which also runs bin/setup.sh). Not yet: the NEMESIS package's LivePatch
# steps (volume strip, side popups, climate buttons, start-up screen, USB messages, start-up video). They wait for
# HMG-API hook points (livepatch/hmgapi-alt); until then the apps show them as not available (Backend.hmgapi()).
set -euo pipefail
V=${V:?set the mod version, e.g. V=2.0.8 ./mkhmgapi.sh}
case $V in *[!0-9.]*|.*|*.) echo "V must be dotted numbers, got '$V'"; exit 1;; esac
HMGAPI_SRC=${HMGAPI_SRC:?set HMGAPI_SRC to an HMG-API checkout (github.com/Open-HMG/HMG-API, 1.1.0 or later)}
HMGAPI_SRC=$(cd "$HMGAPI_SRC" && pwd)
H=$(cd "$(dirname "$0")" && pwd); R=$(cd "$H/.." && pwd)
KEY=${HMGAPI_KEY:-$R/keys/hmgapi-author.key}
G=$R/livepatch/gen5w
fail() { echo "mkhmgapi: $*"; exit 1; }
[ -f "$HMGAPI_SRC/tools/mkmodpkg.sh" ] || fail "$HMGAPI_SRC isn't an HMG-API checkout (no tools/mkmodpkg.sh)"
[ -f "$KEY" ] || fail "no HMG-API author key at $KEY (see the top of this script)"
# file:package, Home last (as scripts/common.sh APPS)
APPS="settings:dev.ccnc.settings climate:dev.ccnc.climate media:dev.ccnc.media weather:dev.ccnc.weather phone:dev.ccnc.phone radio:dev.ccnc.radio voicememo:dev.ccnc.voicememo profile:dev.ccnc.profile ev:dev.ccnc.ev phev:dev.ccnc.phev navi:dev.ccnc.navi home:dev.ccnc.home"

# 1. the apps, from the NEMESIS package's build of the same version
[ "${SKIP_BUILD:-}" = 1 ] || V=$V "$G/mkgen5w.sh"
T=$G/dist/tree
[ -f "$T/NEMESIS.data" ] || fail "no $T: run livepatch/gen5w/mkgen5w.sh first"
grep -q "^package-version=$V\$" "$T/NEMESIS.data" || fail "$T is another version than $V: run without SKIP_BUILD"

# 2. assemble
W=$(mktemp -d); M=$W/ccnc-gen5w; trap 'rm -rf "$W"' EXIT
mkdir -p "$M/apps" "$M/bin" "$M/scripts"
list=""
for a in $APPS; do
    f=${a%%:*}; p=${a#*:}
    cp "$T/files/apks/$f.apk" "$M/apps/$f.apk" || fail "no $f.apk in $T"
    list="$list${list:+,
}    { \"apk\": \"apps/$f.apk\", \"package\": \"$p\" }"
done
python3 - "$H/template/mod.json.in" "$M/mod.json" "$V" "$list" <<'PY'
import json, sys
src, out, v, apps = sys.argv[1:]
s = open(src).read().replace("@VERSION@", v).replace("@APPS@", apps)
m = json.loads(s)                      # must be valid JSON
assert m["version"] == v and len(m["apps"]) == 12, "mod.json: version or apps"
assert m["apps"][-1]["package"] == "dev.ccnc.home", "Home must be the last app"
assert not [k for k in s.split('"') if k.startswith("@") and k.endswith("@")], "unreplaced @placeholder@"
open(out, "w").write(s)
PY
python3 -c 'import json,sys; json.load(open(sys.argv[1]))' "$H/template/patches.json" || fail "patches.json isn't valid JSON"
cp "$H/template/patches.json" "$M/"
cp "$H/template/bin/setup.sh" "$M/bin/"
echo "$V" > "$M/bin/VERSION"
cp "$T/scripts/verify.sh" "$T/scripts/devtools.sh" "$M/scripts/"
chmod 755 "$M"/bin/*.sh "$M"/scripts/*.sh

# 3. checks: shell syntax, only commands the head unit has (HMG-API's own check), no draft text
for f in "$M"/bin/*.sh "$M"/scripts/*.sh; do sh -n "$f" || fail "syntax: $f"; done
grep -rl 'DRAFT\|UNTESTED' "$M/mod.json" "$M/bin" "$M/scripts" && fail "DRAFT/UNTESTED text in the mod"
sh "$HMGAPI_SRC/tools/check-scripts.sh" "$M" || fail "HMG-API's script check failed"

# 4. sign and zip (HMG-API's packager; it refuses a folder holding a key)
Z=$(sh "$HMGAPI_SRC/tools/mkmodpkg.sh" "$M" "$KEY" | tail -1)
[ -f "$Z" ] || fail "mkmodpkg.sh made no package"
mkdir -p "$H/dist"
cp "$Z" "$H/dist/ccnc-gen5w-$V.zip"
(cd "$H/dist" && shasum -a 256 "ccnc-gen5w-$V.zip" > "ccnc-gen5w-$V.sha256")
rm -rf "$H/dist/tree"; cp -R "$M" "$H/dist/tree"   # for inspection and the engine test
ls -l "$H/dist/ccnc-gen5w-$V.zip" "$H/dist/ccnc-gen5w-$V.sha256"
