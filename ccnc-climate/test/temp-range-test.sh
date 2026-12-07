#!/bin/bash
# Off-car test of the temperature range and stepping (TempRange). Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/climate/TempRange.java test/TempRangeTest.java
java -cp "$T" dev.ccnc.climate.TempRangeTest
