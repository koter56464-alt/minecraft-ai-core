#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
url='https://github.com/cabaletta/baritone/releases/download/v1.20.0/baritone-api-fabric-1.20.0.jar'
file='baritone-api-fabric-1.20.0.jar'
tmp="$(mktemp "${file}.part.XXXXXX")"
trap 'rm -f "$tmp"' EXIT
curl -fL --retry 3 --connect-timeout 15 --output "$tmp" "$url"
printf '%s  %s\n' '49adfc063cfbfd0b6f08e9d814359807baa2d1768c0d39d6c5968268547cbca6' "$tmp" | sha256sum --check
mv -f "$tmp" "$file"
