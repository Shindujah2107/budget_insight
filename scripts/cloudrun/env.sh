# Shared settings for the RupeeMate test server scripts. Every gcloud call goes to the separate
# "rupeemate" gcloud profile and the rupeemate-test project, never to the default profile.
export CLOUDSDK_ACTIVE_CONFIG_NAME=rupeemate
PROJECT=rupeemate-test
REGION=asia-southeast1
SERVICE=rupeemate-api
REPO=rupeemate
IMAGE="$REGION-docker.pkg.dev/$PROJECT/$REPO/api"
SCHEDULER_SA="rupeemate-scheduler@$PROJECT.iam.gserviceaccount.com"
RUN_SA="rupeemate-api@$PROJECT.iam.gserviceaccount.com"
JOBS="retention aggregate-refresh bills"
gc() { gcloud --project="$PROJECT" "$@"; }
