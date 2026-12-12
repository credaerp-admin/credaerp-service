#!/usr/bin/env bash
set -euo pipefail

# This wrapper is intentionally explicit. It prevents a release operator from
# deploying the shared CredaERP backend to a customer's or personal project.
cd "$(dirname "$0")/.."
project_id="${FIREBASE_PROJECT_ID:-}"
expected_project_id="${CREDAERP_FIREBASE_PROJECT_ID:-}"

if [[ -z "$project_id" || ! "$project_id" =~ ^[a-z0-9][a-z0-9-]{4,62}[a-z0-9]$ ]]; then
  echo "Set FIREBASE_PROJECT_ID to the real CredaERP Firebase project ID." >&2
  exit 2
fi
if [[ "$project_id" == "YOUR-CREDAERP-FIREBASE-PROJECT-ID" ]]; then
  echo "The Firebase project is still the repository placeholder." >&2
  exit 2
fi
if [[ -z "$expected_project_id" || "$expected_project_id" != "$project_id" ]]; then
  echo "Set CREDAERP_FIREBASE_PROJECT_ID to the same approved project ID as FIREBASE_PROJECT_ID." >&2
  exit 2
fi
if [[ ! -f .firebaserc ]]; then
  echo "Missing firebase/.firebaserc. Copy .firebaserc.example and review it first." >&2
  exit 2
fi
if ! command -v firebase >/dev/null 2>&1; then
  echo "Firebase CLI is required. Authenticate with your CredaERP account before deployment." >&2
  exit 2
fi

# The retail queue is intentionally Spark-compatible. Do not deploy the
# optional Functions prototype because it requires Blaze billing and uses a
# different authorization contract from the production direct-Firestore path.
firebase deploy --project "$project_id" --only firestore
