#!/bin/bash
# Off-car test of the daylight saving rules (Dst). Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$T" ../ccnc-common/java/dev/ccnc/common/Dst.java test/DstTest.java
java -cp "$T" dev.ccnc.automation.DstTest
