#!/bin/bash
# Off-car test of dev.ccnc.common.Qr: encodes links of every length class, writes PNGs to a temp folder and, on
# macOS, reads them back with Core Image's QR detector. Elsewhere only the encoder runs.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -d "$T" ../ccnc-common/java/dev/ccnc/common/Qr.java test/QrTest.java 2>&1 | { grep -v "^Note:" || true; }
long=$(printf 'https://github.com/JacobPantuso/ccnc-gen5w/releases/tag/v2.0.9?%0150d' 0)
java -Djava.awt.headless=true -cp "$T" dev.ccnc.common.QrTest "$T" \
  "A" "https://github.com/JacobPantuso/ccnc-gen5w" \
  "https://github.com/JacobPantuso/ccnc-gen5w/releases" \
  "https://github.com/JacobPantuso/ccnc-gen5w/releases/tag/v2.1.2" "https://buymeacoffee.com/jacobpantuso" \
  "https://github.com/JacobPantuso/ccnc-gen5w/releases/tag/v2.0.9" \
  "https://github.com/JacobPantuso/ccnc-gen5w/releases/tag/v2.0.10.12-beta" \
  "https://github.com/JacobPantuso/ccnc-gen5w/blob/main/BUILDING.md#building-ccnc-for-the-head-unit-x" \
  "${long:0:150}" "${long:0:213}" "ü ccNC ✓"
if command -v swift >/dev/null && [ "$(uname)" = Darwin ]; then
  swift test/qr-decode.swift "$T/list.tsv"
else
  echo "no Core Image here: encoded only, not read back"
fi
