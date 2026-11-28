#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build/offline-checks
# Explicitly exclude fabric/, which requires Java 25 and real Minecraft dependencies.
find src/main/java checks -name '*.java' -print > build/offline-sources.txt
# OfflineCheckRunner loads these domain tests by name. Let javac resolve their
# supporting test classes through the source path without pulling in full JUnit.
grep -oE 'dev[.]mcaicore[.][A-Za-z0-9_]+Test' checks/dev/mcaicore/OfflineCheckRunner.java |
    sed -e 's|[.]|/|g' -e 's|^|src/test/java/|' -e 's|$|.java|' >> build/offline-sources.txt
if grep -q '/fabric/' build/offline-sources.txt; then echo 'fabric source leaked into Java 21 offline run' >&2; exit 2; fi
javac --release 21 -sourcepath src/test/java -d build/offline-checks @build/offline-sources.txt
java -cp build/offline-checks dev.mcaicore.OfflineCheckRunner "$@"
