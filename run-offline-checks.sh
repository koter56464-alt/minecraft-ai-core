#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build/offline-checks
# Explicitly exclude fabric/, which requires Java 25 and real Minecraft dependencies.
find src/main/java src/test/java checks -name '*.java' ! -path '*/fabric/*' -print > build/offline-sources.txt
if grep -q '/fabric/' build/offline-sources.txt; then echo 'fabric source leaked into Java 21 offline run' >&2; exit 2; fi
javac --release 21 -d build/offline-checks @build/offline-sources.txt
java -cp build/offline-checks dev.mcaicore.OfflineCheckRunner "$@"
