#!/bin/bash
# Off-car test of when the seatbelt triggers fire (Belt). Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/automation/Belt.java test/BeltTest.java
java -cp "$T" dev.ccnc.automation.BeltTest
