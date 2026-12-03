#!/bin/bash
# Off-car test of how font files on a USB stick become fonts (FontFiles). Output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -d "$T" ../ccnc-common/java/dev/ccnc/common/FontFiles.java test/FontFilesTest.java
java -cp "$T" FontFilesTest
