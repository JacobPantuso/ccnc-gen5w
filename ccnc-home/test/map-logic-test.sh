#!/bin/bash
# Off-car test of when ccNC's map bar shows (MapLogic). Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/home/MapLogic.java test/MapLogicTest.java
java -cp "$T" dev.ccnc.home.MapLogicTest
