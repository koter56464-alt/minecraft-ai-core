#!/usr/bin/env bash
set -Eeuo pipefail
cd "$(dirname "$0")"
mkdir -p ../checks
LOG=../checks/fabric-gradle-local.log
# Log *all* outcomes, including missing prerequisites. A preflight-only log
# must never be mistaken for a successful compile.
exec > >(tee "$LOG") 2>&1
trap 'rc=$?; echo "MCAICORE_BUILD_EXIT=$rc"; if (( rc != 0 )); then echo "MCAICORE_BUILD_STATUS=BLOCKED_OR_FAILED"; fi' EXIT

echo "MCAICORE_BUILD_STATUS=STARTED"
echo "PROJECT=MC26.3 FABRIC_LOADER=0.20.1 LOOM=1.19-SNAPSHOT BARITONE=1.20.0-3-g5bb372ef"
if [[ -n "${JAVA_HOME:-}" ]]; then
  JAVA="$JAVA_HOME/bin/java"
  JAVAC="$JAVA_HOME/bin/javac"
else
  JAVA="$(command -v java || true)"
  JAVAC="$(command -v javac || true)"
fi
if [[ ! -x "$JAVA" || ! -x "$JAVAC" ]]; then
  echo 'BLOCKED: both JDK 25 java and javac are required; set JAVA_HOME.'
  exit 3
fi
"$JAVA" -version
"$JAVAC" -version
java_version="$($JAVA -version 2>&1 | head -n 1)"
javac_version="$($JAVAC -version 2>&1 | head -n 1)"
if [[ ! "$java_version" =~ \"25([.\"+]) || ! "$javac_version" =~ ^javac\ 25([.\ +]|$) ]]; then
  echo 'BLOCKED: Java 25 runtime AND compiler are required (Java 21 alone is not sufficient).'
  exit 3
fi

if [[ -x ./gradlew ]]; then
  GRADLE=(./gradlew)
elif command -v gradle >/dev/null 2>&1; then
  GRADLE=(gradle)
else
  echo 'BLOCKED: Gradle 9.x absent. Install it or provide a real Gradle 9 wrapper.'
  exit 3
fi
"${GRADLE[@]}" --version
gradle_version="$("${GRADLE[@]}" --version | sed -n 's/^Gradle \([0-9][0-9]*\).*/\1/p' | head -n1)"
if [[ "$gradle_version" != 9 ]]; then
  echo "BLOCKED: Gradle 9.x required; observed major=${gradle_version:-unknown}."
  exit 3
fi

jar='libs/baritone-api-fabric-1.20.0-3-g5bb372ef.jar'
if [[ ! -f "$jar" ]]; then
  bash libs/install-baritone-api.sh
fi
printf '%s  %s\n' 'aaae5211eb31a45752ddc6da8208c05b701b3f3af280161c37871f74d2d6a5b7' "$jar" | sha256sum --check

"${GRADLE[@]}" --no-daemon --stacktrace clean compileJava compileClientJava build
echo 'MCAICORE_BUILD_STATUS=SUCCESS_REAL_GRADLE'
