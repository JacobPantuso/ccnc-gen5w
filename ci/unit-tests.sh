#!/bin/bash
# Runs every off-car unit test: ccnc-*/test/*-test.sh (plain javac/java; the QR read-back only runs on macOS).
set -uo pipefail
cd "$(dirname "$0")/.."
fail=0 n=0
for t in ccnc-*/test/*-test.sh; do
    echo "::group::$t"
    if bash "$t"; then n=$((n + 1)); else echo "::error::$t failed"; fail=1; fi
    echo "::endgroup::"
done
[ $fail = 0 ] && echo "unit-tests: $n passed" || echo "unit-tests: FAILED"
exit $fail
