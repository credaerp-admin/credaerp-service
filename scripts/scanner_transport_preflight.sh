#!/usr/bin/env bash
set -euo pipefail

# Deployment-only scanner transport and mobile artifact gate.
# Defaults to fail-closed: plaintext ws:// requires an explicit trusted-LAN acknowledgement.

TLS_ENABLED="${SCANNER_TLS_ENABLED:-false}"
KEYSTORE="${SCANNER_TLS_KEYSTORE:-}"
KEYSTORE_PASSWORD="${SCANNER_TLS_KEYSTORE_PASSWORD:-}"
KEYSTORE_TYPE="${SCANNER_TLS_KEYSTORE_TYPE:-PKCS12}"
MOBILE_APK="${MOBILE_APK:-}"
TRUSTED_LAN_ACK="${SCANNER_TRUSTED_LAN_ACK:-}"

case "$TLS_ENABLED" in
  true|false) ;;
  *) echo "ERROR: SCANNER_TLS_ENABLED must be true or false." >&2; exit 1 ;;
esac

if [[ "$TLS_ENABLED" == "true" ]]; then
  command -v keytool >/dev/null 2>&1 || {
    echo "ERROR: keytool is required for WSS keystore validation." >&2
    exit 1
  }
  [[ -n "$KEYSTORE" && -f "$KEYSTORE" ]] || {
    echo "ERROR: SCANNER_TLS_KEYSTORE must point to an existing keystore." >&2
    exit 1
  }
  [[ -n "$KEYSTORE_PASSWORD" ]] || {
    echo "ERROR: SCANNER_TLS_KEYSTORE_PASSWORD is required for WSS validation." >&2
    exit 1
  }
  keytool -list -keystore "$KEYSTORE" -storetype "$KEYSTORE_TYPE" \
    -storepass "$KEYSTORE_PASSWORD" >/dev/null
  echo "scanner_transport=wss:PASS"
else
  if [[ "$TRUSTED_LAN_ACK" != "I_UNDERSTAND_TRUSTED_LAN" ]]; then
    echo "ERROR: plaintext ws:// requires SCANNER_TRUSTED_LAN_ACK=I_UNDERSTAND_TRUSTED_LAN." >&2
    exit 1
  fi
  echo "scanner_transport=trusted-ws-lan:PASS"
fi

if [[ -n "$MOBILE_APK" ]]; then
  [[ -s "$MOBILE_APK" ]] || {
    echo "ERROR: MOBILE_APK is missing or empty: $MOBILE_APK" >&2
    exit 1
  }
  apksigner=""
  if command -v apksigner >/dev/null 2>&1; then
    apksigner="$(command -v apksigner)"
  elif [[ -n "${ANDROID_HOME:-}" ]]; then
    apksigner="$(find "$ANDROID_HOME/build-tools" -name apksigner -type f -perm -111 2>/dev/null | sort -V | tail -n 1)"
  fi
  [[ -n "$apksigner" && -x "$apksigner" ]] || {
    echo "ERROR: Android apksigner is required for MOBILE_APK verification." >&2
    exit 1
  }
  "$apksigner" verify --verbose "$MOBILE_APK"
  echo "mobile_apk_signature=PASS"
fi

echo "scanner_transport_preflight=PASS"
