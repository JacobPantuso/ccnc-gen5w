#!/bin/bash
# Off-car test of when the radio bar opens: once per station, not for each new text. Output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/home/StationSeen.java test/StationSeenTest.java
java -cp "$T" dev.ccnc.home.StationSeenTest
