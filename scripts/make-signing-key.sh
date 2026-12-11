#!/usr/bin/env bash
# Makes a fixed signing key for Gundil Life Tracking and prints the 4 GitHub secrets.
# Needs: keytool (comes with any JDK). Keep the .jks file and passwords safe.
# Losing the key means one uninstall when you switch to a new key.
set -euo pipefail
OUT="${1:-gundil-signing.jks}"
ALIAS="gundil"
PASS="$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 32 || true)"

keytool -genkeypair -keystore "$OUT" -storetype PKCS12 -alias "$ALIAS" \
  -keyalg RSA -keysize 4096 -validity 36500 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=Gundil Life Tracking, O=Personal" >/dev/null 2>&1

cat <<MSG
Key file: $OUT  (back it up; do not commit it)

Add these repository secrets on GitHub:
  Settings > Secrets and variables > Actions > New repository secret

SIGNING_KEY_ALIAS      = $ALIAS
SIGNING_STORE_PASSWORD = $PASS
SIGNING_KEY_PASSWORD   = $PASS
SIGNING_KEYSTORE_BASE64 = (the line below)
$(base64 -w0 "$OUT" 2>/dev/null || base64 -i "$OUT")
MSG
