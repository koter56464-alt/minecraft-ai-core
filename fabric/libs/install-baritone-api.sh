#!/usr/bin/env bash
set -euo pipefail

# Accept the upstream CI archive or the same JAR reproduced from its pinned source.
here="$(cd "$(dirname "$0")" && pwd)"
file='baritone-api-fabric-1.20.0-3-g5bb372ef.jar'
tmp="$(mktemp -d "$here/.baritone.XXXXXX")"
trap 'rm -rf "$tmp"' EXIT
if (( $# == 1 )); then
  case "$1" in
    *.jar)
      cp -- "$1" "$tmp/$file"
      ;;
    *)
      printf '%s  %s\n' 'a5917a7e74b712c7d0bf9d22f010a1df9e592676d73fb03659a5fe266b33c980' "$1" | sha256sum --check
      unzip -p "$1" "$file" > "$tmp/$file"
      ;;
  esac
elif (( $# == 0 )); then
  gh run download 45052731239 --repo cabaletta/baritone --name Artifacts --dir "$tmp"
else
  echo 'Usage: install-baritone-api.sh [Artifacts.zip | baritone-api-fabric.jar]' >&2
  exit 2
fi
(cd "$tmp" && sha256sum --check "$here/baritone-api.sha256")
mv -f "$tmp/$file" "$here/$file"
