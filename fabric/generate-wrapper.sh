#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if ! command -v gradle >/dev/null 2>&1; then
  echo 'Cannot generate official wrapper: system Gradle 9.x not installed.' >&2
  exit 3
fi
if ! gradle --version | grep -Eq '^Gradle 9\.'; then
  echo 'Cannot generate official wrapper: need Gradle 9.x.' >&2
  exit 3
fi
# A temporary empty Gradle project avoids resolving Fabric Loom just to
# generate the official wrapper jar, scripts and properties.
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
printf 'rootProject.name = "bootstrap-wrapper"\n' > "$tmp/settings.gradle"
: > "$tmp/build.gradle"
(cd "$tmp" && gradle --no-daemon wrapper --gradle-version 9.8.1 --distribution-type bin --gradle-distribution-sha256-sum dce76f55f8e251a3a1f130eb120f30b3d271de2b76c9b0729d316b5a1b6dc01f --no-validate-url)
cp "$tmp/gradlew" "$tmp/gradlew.bat" .
mkdir -p gradle/wrapper
cp "$tmp/gradle/wrapper/gradle-wrapper.jar" "$tmp/gradle/wrapper/gradle-wrapper.properties" gradle/wrapper/
chmod +x gradlew
sha256sum gradle/wrapper/gradle-wrapper.jar
printf 'Official Gradle wrapper generated for 9.8.1. Run bash build-locally.sh\n'
