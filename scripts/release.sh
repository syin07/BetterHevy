#!/bin/sh
# Builds the signed release APK with one command (PRD M6):
#
#   scripts/release.sh
#
# The result is copied to ~/setlist-release/Setlist-<version>.apk. The release key is
# created on the first run (scripts/make-keystore.sh) and reused ever after.
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$DIR")"
. "$DIR/env.sh"
cd "$ROOT"

RELEASE_DIR="${SETLIST_RELEASE_DIR:-$HOME/setlist-release}"
"$DIR/make-keystore.sh"
"$DIR/check-manifest.sh"
# Android only installs an update whose version code is not lower than the installed
# one. The number of commits only ever grows, so it is used as the version code.
VERSION_CODE="$(git rev-list --count HEAD)"
./gw :app:assembleRelease "-Psetlist.versionCode=$VERSION_CODE" "$@"

APK="app/build/outputs/apk/release/app-release.apk"
[ -f "$APK" ] || { echo "release: FAILED: $APK was not built" >&2; exit 1; }

BUILD_TOOLS="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
# The APK must carry the release key's signature and must not ask for the internet.
"$BUILD_TOOLS/apksigner" verify "$APK" || { echo "release: FAILED: the APK is not signed" >&2; exit 1; }
if "$BUILD_TOOLS/aapt2" dump permissions "$APK" | grep -q 'android\.permission\.INTERNET'; then
  echo "release: FAILED: the APK requests the INTERNET permission" >&2
  exit 1
fi

VERSION="$("$BUILD_TOOLS/aapt2" dump badging "$APK" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | head -1)"
OUT="$RELEASE_DIR/Setlist-$VERSION.apk"
cp "$APK" "$OUT"
echo "release: OK (version $VERSION, version code $VERSION_CODE)"
echo "Signed app file: $OUT"
