#!/bin/sh
# Fails if any merged manifest (debug or release) asks for the INTERNET permission
# (PRD 2.2: fully offline). Libraries can add permissions through manifest merging,
# so the check reads the merged result, not the source manifest.
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$DIR")"
cd "$ROOT"
./gw -q :app:processDebugMainManifest :app:processReleaseMainManifest

checked=0
for variant in debug release; do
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
done
if [ "$checked" -lt 2 ]; then
  echo "check-manifest: FAILED: expected a debug and a release merged manifest, found $checked" >&2
  exit 1
fi
echo "check-manifest: OK ($checked merged manifests, no INTERNET permission)"
