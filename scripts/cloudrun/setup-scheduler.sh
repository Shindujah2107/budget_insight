#!/usr/bin/env bash
# Creates the 3 Cloud Scheduler jobs (Asia/Colombo times) that call /internal/jobs with a Google
# identity token for the scheduler's own service account. Run after the first deploy.
set -euo pipefail
cd "$(dirname "$0")"; source ./env.sh
URL=$(gc run services describe "$SERVICE" --region="$REGION" --format='value(status.url)')
gc iam service-accounts describe "$SCHEDULER_SA" >/dev/null 2>&1 ||
  gc iam service-accounts create rupeemate-scheduler --display-name="RupeeMate scheduler"
# The API checks the token's audience; make sure it knows its own URL.
gc run services update "$SERVICE" --region="$REGION" \
  --update-env-vars="JOBS_AUDIENCE=$URL/internal/jobs,JOBS_SERVICE_ACCOUNT=$SCHEDULER_SA"

job() { # name, cron
  local args=(--location="$REGION" --schedule="$2" --time-zone="Asia/Colombo"
    --uri="$URL/internal/jobs/$1" --http-method=POST
    --oidc-service-account-email="$SCHEDULER_SA" --oidc-token-audience="$URL/internal/jobs"
    --attempt-deadline=600s)
  if gc scheduler jobs describe "rupeemate-$1" --location="$REGION" >/dev/null 2>&1; then
    gc scheduler jobs update http "rupeemate-$1" "${args[@]}"
  else
    gc scheduler jobs create http "rupeemate-$1" "${args[@]}"
  fi
}
job retention "15 2 * * *"
job aggregate-refresh "45 2 * * *"
job bills "15 7,8,9 * * *"
gc scheduler jobs list --location="$REGION"
