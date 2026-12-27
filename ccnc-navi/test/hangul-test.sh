#!/bin/bash
# Off-car test of the Korean syllable composer and search (Hangul). Plain javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 -d "$T" src/main/java/dev/ccnc/navi/Hangul.java test/HangulTest.java
java -cp "$T" dev.ccnc.navi.HangulTest
