#!/bin/bash
# Off-car test of the drive mode popup's mode names and car bodies. Output in a temp folder only.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$T" src/main/java/dev/ccnc/home/DriveKind.java src/main/java/dev/ccnc/home/DriveBody.java test/DriveKindTest.java
java -cp "$T" dev.ccnc.home.DriveKindTest
