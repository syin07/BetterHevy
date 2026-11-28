#!/bin/sh
# Builds the signed release APK with one command (PRD M6):
#
#   scripts/release.sh
#
# The result is copied to ~/setlist-release/Setlist-<version>.apk. The release key is
# created on the first run (scripts/make-keystore.sh) and reused ever after; its
# public fingerprint is pinned in scripts/release-cert.sha256, and a build signed
# with any other key is refused.
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$DIR")"
. "$DIR/env.sh"
cd "$ROOT"

fail() { echo "release: FAILED: $1" >&2; exit 1; }

RELEASE_DIR="${SETLIST_RELEASE_DIR:-$HOME/setlist-release}"
PINNED="$DIR/release-cert.sha256"

# A release is built from committed code on main, so that its version code (the
# number of commits) is higher than every earlier release's. Android refuses an
# update with a lower version code than the installed app.
[ -z "$(git status --porcelain)" ] || fail "there are uncommitted changes; commit them first"
[ "$(git rev-parse --is-shallow-repository)" = "false" ] || fail "this is a shallow clone; the version code would be too low"
BRANCH="$(git rev-parse --abbrev-ref HEAD)"
if [ "$BRANCH" != "main" ] && [ "${SETLIST_RELEASE_ANY_BRANCH:-}" != "1" ]; then
  fail "releases are built from main (this is $BRANCH)"
fi
VERSION_CODE="$(git rev-list --count HEAD)"

"$DIR/make-keystore.sh"
"$DIR/check-manifest.sh"
./gw :app:assembleRelease "-Psetlist.versionCode=$VERSION_CODE"

APK="app/build/outputs/apk/release/app-release.apk"
[ -f "$APK" ] || fail "$APK was not built"

BUILD_TOOLS="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"

# The APK must be signed, and with the one release key.
CERTS="$("$BUILD_TOOLS/apksigner" verify --print-certs "$APK")" || fail "the APK is not signed"
FINGERPRINT="$(printf '%s\n' "$CERTS" | sed -n 's/^.*[Ss]igner.*certificate SHA-256 digest: //p' | head -1)"
[ -n "$FINGERPRINT" ] || fail "could not read the signing certificate of the APK"
if [ -f "$PINNED" ]; then
  [ "$FINGERPRINT" = "$(tr -d '[:space:]' < "$PINNED")" ] || fail "the APK is signed with a different key than earlier releases (see scripts/release-cert.sha256). Restore ~/setlist-release from your copy."
else
  printf '%s\n' "$FINGERPRINT" > "$PINNED"
  echo "release: recorded the release key's public fingerprint in scripts/release-cert.sha256; commit that file."
fi

# The APK must not ask for the internet (PRD 2.2).
PERMISSIONS="$("$BUILD_TOOLS/aapt2" dump permissions "$APK")" || fail "could not read the APK's permissions"
if printf '%s\n' "$PERMISSIONS" | grep -q 'android\.permission\.INTERNET'; then
  fail "the APK requests the INTERNET permission"
fi

BADGING="$("$BUILD_TOOLS/aapt2" dump badging "$APK")" || fail "could not read the APK's version"
VERSION="$(printf '%s\n' "$BADGING" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | head -1)"
[ -n "$VERSION" ] || fail "the APK has no version name"

OUT="$RELEASE_DIR/Setlist-$VERSION.apk"
cp "$APK" "$OUT"
echo "release: OK (version $VERSION)"
echo "Signed app file: $OUT"
