#!/bin/bash
# Off-car test of the navigation migration popups and the USB message. Output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
P="$SDK/platforms/$(ls "$SDK/platforms" | sort -V | tail -1)/android.jar"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -source 8 -target 8 -Xlint:-options -cp "$P" -sourcepath ../ccnc-common/java -d "$T" src/main/java/dev/ccnc/home/NaviMigration.java src/main/java/dev/ccnc/home/UsbKind.java src/main/java/dev/ccnc/home/StoreNews.java test/NoticesTest.java 2>&1 | grep -v "^Note:" || true
java -cp "$T:$P" dev.ccnc.home.NoticesTest
