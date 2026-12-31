#!/bin/bash
# Off-car test of the favourite the steering wheel button goes to. Output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/radio/WheelPick.java test/WheelPickTest.java
java -cp "$T" dev.ccnc.radio.WheelPickTest
