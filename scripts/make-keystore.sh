#!/bin/sh
# Creates the release signing key, once: ~/setlist-release/setlist.jks and
# ~/setlist-release/keystore.properties (PRD M6). Both stay outside the repo and are
# never committed. If the key already exists this does nothing: a new key could not
# update an app signed with the old one.
set -eu
DIR="$(cd "$(dirname "$0")" && pwd)"
. "$DIR/env.sh"

RELEASE_DIR="${SETLIST_RELEASE_DIR:-$HOME/setlist-release}"
STORE="$RELEASE_DIR/setlist.jks"
PROPS="$RELEASE_DIR/keystore.properties"
# The public fingerprint of the one release key, committed once a release exists.
PINNED="$DIR/release-cert.sha256"

if [ -f "$STORE" ] && [ -f "$PROPS" ]; then
  echo "Release key already exists in $RELEASE_DIR (left untouched)."
  exit 0
fi
if [ -f "$STORE" ] || [ -f "$PROPS" ]; then
  echo "Only one of setlist.jks and keystore.properties exists in $RELEASE_DIR." >&2
  echo "Restore the missing file from your copy of that folder; do not create a new key." >&2
  exit 1
fi
if [ -f "$PINNED" ]; then
  echo "The release key is missing from $RELEASE_DIR, but releases were already signed with it" >&2
  echo "(its fingerprint is recorded in scripts/release-cert.sha256)." >&2
  echo "Restore the folder from your copy. A new key cannot update the installed app." >&2
  echo "If the key is lost for good: on the phone use Settings, Export backup; then delete" >&2
  echo "scripts/release-cert.sha256, run this again, uninstall the app, install the new" >&2
  echo "build and use Import backup." >&2
  exit 1
fi

umask 077
mkdir -p "$RELEASE_DIR"
chmod 700 "$RELEASE_DIR"
# Both files are written under temporary names and renamed only when both exist, so
# an interrupted run never leaves a keystore whose password is lost.
TMP_STORE="$RELEASE_DIR/.setlist.jks.tmp"
TMP_PROPS="$RELEASE_DIR/.keystore.properties.tmp"
trap 'rm -f "$TMP_STORE" "$TMP_PROPS"' EXIT
rm -f "$TMP_STORE" "$TMP_PROPS"

PASSWORD="$(LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom | head -c 32)"
[ "${#PASSWORD}" -eq 32 ] || { echo "Could not generate a password." >&2; exit 1; }

# The password goes to keytool through the environment, not the command line.
SETLIST_STORE_PASSWORD="$PASSWORD" "$JAVA_HOME/bin/keytool" -genkeypair \
  -keystore "$TMP_STORE" -storetype PKCS12 \
  -alias setlist -keyalg RSA -keysize 4096 -validity 36500 \
  -dname "CN=Setlist" \
  -storepass:env SETLIST_STORE_PASSWORD -keypass:env SETLIST_STORE_PASSWORD >/dev/null

cat > "$TMP_PROPS" <<PROPS_END
storeFile=setlist.jks
storePassword=$PASSWORD
keyAlias=setlist
keyPassword=$PASSWORD
PROPS_END
chmod 600 "$TMP_STORE" "$TMP_PROPS"
mv "$TMP_STORE" "$STORE"
mv "$TMP_PROPS" "$PROPS"

echo "Created the release key in $RELEASE_DIR."
echo "Copy that folder to a safe place: without it, future versions cannot update the installed app."
