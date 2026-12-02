#!/bin/bash
# Usage: ./release.sh v1.2.3
# Tags the current commit and pushes the tag. GitHub Actions then builds the signed APKs
# (full + foss), takes the version from the tag and publishes the GitHub Release.

set -e

if [ -z "$1" ]; then
  echo "Usage: $0 \"v[0-9].[0-9].[0-9]\""
  exit 1
fi

VERSION_STRING="$1"
if [[ ! $VERSION_STRING =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Invalid version string format. Must be in the format 'v*.*.*' (e.g., v1.2.3)"
  exit 1
fi

if [ -n "$(git status --porcelain)" ]; then
  echo "You have uncommitted changes. Commit or stash them first."
  exit 1
fi

echo "Releasing $VERSION in 4s... (Ctrl+C to cancel)"
sleep 4

git push
git tag "$VERSION"
git push origin "$VERSION"
echo "Done. Watch the build at: https://github.com/syedtahseen/GeoHook/actions"
