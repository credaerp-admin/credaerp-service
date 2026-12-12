#!/usr/bin/env bash
set -euo pipefail

# Store and device identity come from verified Firebase Auth claims at
# runtime. These public client defines must point to CredaERP's one project.
required=(FIREBASE_API_KEY FIREBASE_AUTH_DOMAIN FIREBASE_PROJECT_ID FIREBASE_STORAGE_BUCKET FIREBASE_MESSAGING_SENDER_ID FIREBASE_APP_ID)
missing=()
for name in "${required[@]}"; do
  if [[ -z "${!name:-}" ]]; then missing+=("$name"); fi
done
if (( ${#missing[@]} > 0 )); then
  echo "Missing required Firebase release variables: ${missing[*]}" >&2
  exit 2
fi
if [[ "${APP_CHECK_DEBUG:-false}" == "true" ]]; then
  echo "APP_CHECK_DEBUG must not be enabled for production packaging." >&2
  exit 2
fi

target="${1:-apk}"
version_args=()
if [[ -n "${APP_VERSION:-}" ]]; then
  version_args+=(--build-name="$APP_VERSION")
fi
if [[ -n "${BUILD_NUMBER:-}" ]]; then
  version_args+=(--build-number="$BUILD_NUMBER")
fi
case "$target" in
  apk) build_command=(flutter build apk --release) ;;
  appbundle) build_command=(flutter build appbundle --release) ;;
  ipa) build_command=(flutter build ipa --release) ;;
  *) echo "Usage: $0 {apk|appbundle|ipa}" >&2; exit 2 ;;
esac

dart run \
  -DFIREBASE_API_KEY="$FIREBASE_API_KEY" \
  -DFIREBASE_AUTH_DOMAIN="$FIREBASE_AUTH_DOMAIN" \
  -DFIREBASE_PROJECT_ID="$FIREBASE_PROJECT_ID" \
  -DFIREBASE_STORAGE_BUCKET="$FIREBASE_STORAGE_BUCKET" \
  -DFIREBASE_MESSAGING_SENDER_ID="$FIREBASE_MESSAGING_SENDER_ID" \
  -DFIREBASE_APP_ID="$FIREBASE_APP_ID" \
  -DAPP_CHECK_DEBUG=false \
  -Ddart.vm.product=true \
  tool/release_preflight.dart

"${build_command[@]}" "${version_args[@]}" \
  --dart-define="FIREBASE_API_KEY=$FIREBASE_API_KEY" \
  --dart-define="FIREBASE_AUTH_DOMAIN=$FIREBASE_AUTH_DOMAIN" \
  --dart-define="FIREBASE_PROJECT_ID=$FIREBASE_PROJECT_ID" \
  --dart-define="FIREBASE_STORAGE_BUCKET=$FIREBASE_STORAGE_BUCKET" \
  --dart-define="FIREBASE_MESSAGING_SENDER_ID=$FIREBASE_MESSAGING_SENDER_ID" \
  --dart-define="FIREBASE_APP_ID=$FIREBASE_APP_ID" \
  --dart-define="APP_CHECK_DEBUG=false"
