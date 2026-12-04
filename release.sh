#!/bin/bash
set -e

if [ -z "$1" ]; then
  echo "Usage: $0 \"v[0-9].[0-9].[0-9]\""
  exit 1
fi

VERSION_STRING="$1"
if [[ ! $VERSION_STRING =~ ^v[0-9]+\.[0-9]+(\.[0-9]+)?$ ]]; then
  echo "Invalid version string format. Must be in the format 'v1.1' or 'v1.2.3'"
  exit 1
fi

if [ -n "$(git status --porcelain)" ]; then
  echo "You have uncommitted changes. Commit or stash them first."
  exit 1
fi

echo "Releasing $VERSION_STRING in 4s... (Ctrl+C to cancel)"
sleep 4

git push
git tag "$VERSION_STRING"
git push origin "$VERSION_STRING"
echo "Done. Watch the build at: https://github.com/syedtahseen/GeoHook/actions"
