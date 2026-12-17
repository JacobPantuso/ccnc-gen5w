#!/bin/bash
# Script lint, no build: shellcheck (errors only) on every tracked shell script, a syntax check of the head-unit
# scripts as the unit's mksh reads them (with mksh when installed, else sh), and Python syntax.
# The package templates' @PLACEHOLDER@s are filled with 1 first, as the build would.
set -uo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
fail=0
bad() { echo "::error::$*"; fail=1; }

# head-unit scripts: the package templates' scripts/ and bin/ (no extension in bin/)
# and every other tracked script whose first line is #!/system/bin/sh (ccnc-common/verify, the theme video tool)
unit=$( { git ls-files 'livepatch/gen5w/*/scripts/*' 'livepatch/gen5w/*/bin/*'
          git ls-files | while read -r f; do [ -f "$f" ] && head -c 20 "$f" | grep -q '^#!/system/bin/sh' && echo "$f"; done; } | sort -u)
host=$(git ls-files '*.sh' | grep -vxF "$unit")
SH=$(command -v mksh || echo sh)
n=0
for f in $unit; do
    head -1 "$f" | grep -q '^#!.*sh' || [ "${f##*.}" = sh ] || continue
    mkdir -p "$T/$(dirname "$f")"
    sed -E 's/@[A-Z0-9_]+@/1/g' "$f" > "$T/$f"
    "$SH" -n "$T/$f" || bad "$f: syntax ($SH)"
    shellcheck -S error -s sh "$T/$f" || bad "$f: shellcheck"
    n=$((n + 1))
done
for f in $host; do
    bash -n "$f" || bad "$f: syntax (bash)"
    n=$((n + 1))
done
# the host scripts, errors only
# shellcheck disable=SC2086
shellcheck -S error $host || bad "shellcheck found errors in the host scripts"

py=$(git ls-files '*.py')
for f in $py; do python3 -c 'import ast,sys; ast.parse(open(sys.argv[1], encoding="utf-8").read(), sys.argv[1])' "$f" || bad "$f: Python syntax"; done

[ $fail = 0 ] && echo "lint: $n shell scripts ($SH for the unit's), $(echo "$py" | grep -c .) Python files: ok" || echo "lint: FAILED"
exit $fail
