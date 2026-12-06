#!/usr/bin/env bash
# Builds the API image with Cloud Build and deploys it to Cloud Run (Singapore), sleeping when idle.
# Needs: setup-secrets.sh done, and DB_URL / DB_DIRECT_URL / DB_USERNAME / SUPER_ADMIN_PHONES /
# TEXTLK_SENDER_ID / CORS_ALLOWED_ORIGINS in the environment (see docs/deploy/CLOUD-RUN.md).
set -euo pipefail
cd "$(dirname "$0")"; source ./env.sh
: "${DB_URL:?Neon direct JDBC URL (no -pooler)}" "${DB_USERNAME:?}"
: "${DB_DIRECT_URL:=$DB_URL}"
case "$DB_URL" in *-pooler*) echo "DB_URL must be Neon's direct host, not -pooler (see docs/deploy/CLOUD-RUN.md)"; exit 1;; esac
: "${SUPER_ADMIN_PHONES:?}" "${CORS_ALLOWED_ORIGINS:=}"
# An approved Text.lk sender ID (max 11 characters); the server will not start without one.
: "${TEXTLK_SENDER_ID:?approved Text.lk sender ID, e.g. RupeeMate once approved}"

TAG=$(git -C ../.. rev-parse --short HEAD)$(git -C ../.. diff --quiet || echo "-dirty")
gc artifacts repositories describe "$REPO" --location="$REGION" >/dev/null 2>&1 ||
  gc artifacts repositories create "$REPO" --repository-format=docker --location="$REGION"
gc iam service-accounts describe "$RUN_SA" >/dev/null 2>&1 ||
  gc iam service-accounts create rupeemate-api --display-name="RupeeMate API"
for s in BI_JWT_SECRET DEVICE_HASH_SALT DB_PASSWORD TEXTLK_API_TOKEN OTP_TEST_CODE; do
  gc secrets describe "$s" >/dev/null 2>&1 &&
    gc secrets add-iam-policy-binding "$s" --member="serviceAccount:$RUN_SA" \
      --role=roles/secretmanager.secretAccessor >/dev/null
done

gc builds submit ../.. --tag "$IMAGE:$TAG"

URL=$(gc run services describe "$SERVICE" --region="$REGION" --format='value(status.url)' 2>/dev/null || true)
# Sign-in codes go out by Text.lk only: the server refuses to print codes to its log outside the
# local and test profiles (AuthDevModeGuard), so it will not start without the token.
gc secrets describe TEXTLK_API_TOKEN >/dev/null 2>&1 ||
  { echo "TEXTLK_API_TOKEN secret missing: run setup-secrets.sh with the Text.lk token first."; exit 1; }
SECRETS="BI_JWT_SECRET=BI_JWT_SECRET:latest,DEVICE_HASH_SALT=DEVICE_HASH_SALT:latest,DB_PASSWORD=DB_PASSWORD:latest,TEXTLK_API_TOKEN=TEXTLK_API_TOKEN:latest"
SMS=textlk
# Test numbers (test server only): set OTP_TEST_NUMBERS and OTP_TEST_EXPIRES to switch on, leave
# OTP_TEST_NUMBERS empty to switch off. The code itself stays in Secret Manager (OTP_TEST_CODE).
TEST_ENV="#OTP_TEST_ENABLED=false#OTP_TEST_NUMBERS=#OTP_TEST_EXPIRES="
if [ -n "${OTP_TEST_NUMBERS:-}" ]; then
  : "${OTP_TEST_EXPIRES:?e.g. 2026-11-30T23:59+05:30}"
  gc secrets describe OTP_TEST_CODE >/dev/null 2>&1 || { echo "OTP_TEST_CODE secret missing: run setup-secrets.sh"; exit 1; }
  TEST_ENV="#OTP_TEST_ENABLED=true#OTP_TEST_NUMBERS=$OTP_TEST_NUMBERS#OTP_TEST_EXPIRES=$OTP_TEST_EXPIRES"
  SECRETS="$SECRETS,OTP_TEST_CODE=OTP_TEST_CODE:latest"
fi
# Admin privacy threshold for shop names (uncategorised + "Suggested by customers"): 5 by default.
# Test server only: ADMIN_MERCHANT_MIN_CUSTOMERS=1 lets a few testers see their own shops.
ADMIN_ENV="#MONEYRESERVE_INSIGHTS_ADMIN_MERCHANTMINCUSTOMERS=${ADMIN_MERCHANT_MIN_CUSTOMERS:-5}"
if [ "${ADMIN_MERCHANT_MIN_CUSTOMERS:-5}" -lt 5 ]; then
  ADMIN_ENV="$ADMIN_ENV#MONEYRESERVE_INSIGHTS_ADMIN_LOWMERCHANTTHRESHOLDALLOWED=true"
else
  ADMIN_ENV="$ADMIN_ENV#MONEYRESERVE_INSIGHTS_ADMIN_LOWMERCHANTTHRESHOLDALLOWED=false"
fi
# Bank SMS formats the app can't read yet (QA BUG-040): Phase 1 sends daily *counts* per sender
# (no message text), so admins see which banks need a new format. On by default; Phase 2 (shapes)
# stays off until its consent wording is approved. FORMAT_DISCOVERY=false turns Phase 1 off.
ADMIN_ENV="$ADMIN_ENV#MONEYRESERVE_INSIGHTS_FORMATDISCOVERY_ENABLED=${FORMAT_DISCOVERY:-true}"
# Premium "What changed?" (QA BUG-036) is a switch in Admin › Insights settings, not an env var.
gc run deploy "$SERVICE" --image="$IMAGE:$TAG" --region="$REGION" \
  --service-account="$RUN_SA" --allow-unauthenticated \
  --min-instances=0 --max-instances=2 --cpu=1 --memory=1Gi --cpu-boost --concurrency=40 \
  --timeout=300 \
  --set-env-vars="^#^SPRING_PROFILES_ACTIVE=cloudrun#DB_URL=$DB_URL#DB_DIRECT_URL=$DB_DIRECT_URL#DB_USERNAME=$DB_USERNAME#SUPER_ADMIN_PHONES=$SUPER_ADMIN_PHONES#SMS_PROVIDER=$SMS#TEXTLK_SENDER_ID=$TEXTLK_SENDER_ID#CORS_ALLOWED_ORIGINS=$CORS_ALLOWED_ORIGINS#JOBS_AUDIENCE=${URL:-pending}/internal/jobs#JOBS_SERVICE_ACCOUNT=$SCHEDULER_SA$TEST_ENV$ADMIN_ENV" \
  --set-secrets="$SECRETS"
URL=$(gc run services describe "$SERVICE" --region="$REGION" --format='value(status.url)')
echo "Deployed: $URL  (health: $URL/actuator/health)"
