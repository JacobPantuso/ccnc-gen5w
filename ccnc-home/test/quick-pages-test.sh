#!/bin/bash
# Off-car test of Quick Control's saved pages. Output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/home/QuickPages.java test/QuickPagesTest.java
java -cp "$T" dev.ccnc.home.QuickPagesTest
