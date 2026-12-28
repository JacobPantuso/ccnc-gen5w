#!/bin/bash
# Off-car test for the app-page packing and hit testing.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/home/CardLayout.java test/CardLayoutTest.java
java -cp "$T" dev.ccnc.home.CardLayoutTest
