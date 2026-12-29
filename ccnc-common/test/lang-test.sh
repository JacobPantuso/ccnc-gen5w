#!/bin/bash
# Off-car test of dev.ccnc.common.Lang and its word lists. Plain python3/javac/java, output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 -I lang/gen.py --check
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -nowarn -source 8 -target 8 -Xlint:-options -encoding UTF-8 -d "$T" \
  java/dev/ccnc/common/Lang.java java/dev/ccnc/common/LangEs.java java/dev/ccnc/common/LangFr.java test/LangTest.java
java -Dfile.encoding=UTF-8 -cp "$T" dev.ccnc.common.LangTest
