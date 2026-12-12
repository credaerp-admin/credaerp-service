#!/usr/bin/env bash
set -euo pipefail

pepper_file="${CREDAERP_PEPPER_FILE:-${HOME}/CredaERP/keystore}"
if [[ -e "$pepper_file" ]]; then
  echo "ERROR: pepper file already exists; refusing to overwrite: $pepper_file" >&2
  exit 1
fi
if ! command -v openssl >/dev/null 2>&1; then
  echo "ERROR: openssl is required to generate the pepper." >&2
  exit 1
fi

directory="$(dirname "$pepper_file")"
mkdir -p "$directory"
chmod 700 "$directory"
umask 077
temporary_file="$(mktemp "$directory/.keystore.XXXXXX")"
trap 'rm -f "$temporary_file"' EXIT
openssl rand -base64 48 > "$temporary_file"
chmod 600 "$temporary_file"
mv "$temporary_file" "$pepper_file"
trap - EXIT

echo "Created owner-only CredaERP secret pepper: $pepper_file"
