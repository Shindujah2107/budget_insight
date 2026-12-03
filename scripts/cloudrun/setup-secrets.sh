#!/usr/bin/env bash
# Creates the generated secrets in Secret Manager (once). Values are generated here and piped
# straight in; nothing is printed or written to disk. Existing secrets are left alone.
set -euo pipefail
cd "$(dirname "$0")"; source ./env.sh

make_secret() { # name, generator command
  if gc secrets describe "$1" >/dev/null 2>&1; then echo "exists: $1"; return; fi
  eval "$2" | gc secrets create "$1" --replication-policy=automatic --data-file=- >/dev/null
  echo "created: $1"
}
make_secret BI_JWT_SECRET "openssl rand -base64 48 | tr -d '\n'"
make_secret DEVICE_HASH_SALT "openssl rand -base64 32 | tr -d '\n'"
# Test-number sign-in code (6 digits), only used while OTP_TEST_NUMBERS is set at deploy.
make_secret OTP_TEST_CODE "python3 -c 'import secrets; print(f\"{secrets.randbelow(10**6):06d}\", end=\"\")'"

# Pasted, not generated (read without echo, never printed):
paste_secret() { # name, prompt
  if gc secrets describe "$1" >/dev/null 2>&1; then echo "exists: $1"; return; fi
  read -r -s -p "$2: " value; echo
  [ -n "$value" ] || { echo "skipped: $1"; return; }
  printf '%s' "$value" | gc secrets create "$1" --replication-policy=automatic --data-file=- >/dev/null
  unset value; echo "created: $1"
}
paste_secret DB_PASSWORD "Neon database password"
paste_secret TEXTLK_API_TOKEN "Text.lk API token (Enter to skip for now)"
