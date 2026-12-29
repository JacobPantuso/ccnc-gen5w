#!/bin/bash
# Off-car tests of the two-column cards: page layout and the phone map's rules. Output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
S=src/main/java/dev/ccnc/home
javac -source 8 -target 8 -Xlint:-options -d "$T" $S/Slots.java $S/MapLink.java test/SlotsTest.java test/MapLinkTest.java
java -cp "$T" dev.ccnc.home.SlotsTest
java -cp "$T" dev.ccnc.home.MapLinkTest
