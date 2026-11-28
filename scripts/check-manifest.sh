#!/bin/sh
# Fails if any merged manifest (debug or release) asks for the INTERNET permission
# (PRD 2.2: fully offline). Libraries can add permissions through manifest merging,
# so the check reads the merged result, not the source manifest.
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$DIR")"
cd "$ROOT"
# Start from nothing, so a manifest left by an earlier build cannot stand in for one
# this build did not produce.
rm -rf app/build/intermediates/merged_manifest/debug app/build/intermediates/merged_manifest/release
./gw -q :app:processDebugMainManifest :app:processReleaseMainManifest

checked=0
for variant in debug release; do
  before=$checked
  for manifest in $(find "app/build/intermediates/merged_manifest/$variant" -name AndroidManifest.xml 2>/dev/null); do
    checked=$((checked + 1))
    # Read the permission elements themselves (a comment may mention the name).
    if ! python3 - "$manifest" <<'PY'
import sys
import xml.etree.ElementTree as ET

NAME = "{http://schemas.android.com/apk/res/android}name"
root = ET.parse(sys.argv[1]).getroot()
asked = [e.get(NAME) for e in root.iter() if e.tag.startswith("uses-permission")]
sys.exit(1 if "android.permission.INTERNET" in asked else 0)
PY
    then
      echo "check-manifest: FAILED: $manifest requests android.permission.INTERNET" >&2
      exit 1
    fi
  done
  if [ "$checked" -eq "$before" ]; then
    echo "check-manifest: FAILED: no merged manifest was produced for the $variant variant" >&2
    exit 1
  fi
done
echo "check-manifest: OK ($checked merged manifests, no INTERNET permission)"
