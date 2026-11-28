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

if [ -f "$STORE" ] && [ -f "$PROPS" ]; then
  echo "Release key already exists in $RELEASE_DIR (left untouched)."
  exit 0
fi
if [ -f "$STORE" ] || [ -f "$PROPS" ]; then
  echo "Only one of setlist.jks and keystore.properties exists in $RELEASE_DIR." >&2
  echo "Restore the missing file from your copy; do not create a new key." >&2
  exit 1
fi

umask 077
mkdir -p "$RELEASE_DIR"
PASSWORD="$(LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom | head -c 32)"

# The password goes to keytool through the environment, not the command line.
SETLIST_STORE_PASSWORD="$PASSWORD" "$JAVA_HOME/bin/keytool" -genkeypair \
  -keystore "$STORE" -storetype PKCS12 \
  -alias setlist -keyalg RSA -keysize 4096 -validity 36500 \
  -dname "CN=Setlist" \
  -storepass:env SETLIST_STORE_PASSWORD -keypass:env SETLIST_STORE_PASSWORD >/dev/null

cat > "$PROPS" <<PROPS_END
storeFile=setlist.jks
storePassword=$PASSWORD
keyAlias=setlist
keyPassword=$PASSWORD
PROPS_END
chmod 700 "$RELEASE_DIR"
chmod 600 "$STORE" "$PROPS"

echo "Created the release key in $RELEASE_DIR."
echo "Copy that folder to a safe place: without it, future versions cannot update the installed app."
