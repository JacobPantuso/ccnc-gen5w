#!/bin/bash
# Off-car test of the stock navigation import's reader (CarRows). Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/navi/CarRows.java test/CarRowsTest.java
java -cp "$T" dev.ccnc.navi.CarRowsTest
