#!/usr/bin/env bash
# Creates your personal release signing key and keystore.properties.
# Keep release.jks and the passwords safe: you need the SAME key to publish updates.
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -f release.jks ]; then
  echo "release.jks already exists, not overwriting." >&2
  exit 1
fi

read -r -p "Your name (shown in the certificate): " NAME
read -r -s -p "Choose a keystore password (min 6 chars): " PASS; echo

keytool -genkeypair -v \
  -keystore release.jks -storetype PKCS12 \
  -alias metadata-stripper -keyalg RSA -keysize 4096 -validity 10000 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=$NAME"

cat > keystore.properties <<PROPS
storeFile=release.jks
storePassword=$PASS
keyAlias=metadata-stripper
keyPassword=$PASS
PROPS

echo
echo "Done. Now run:  ./gradlew assembleRelease"
echo "Signed APK:     app/build/outputs/apk/release/app-release.apk"
