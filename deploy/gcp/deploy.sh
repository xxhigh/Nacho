#!/bin/sh
set -eu

required="GCP_PROJECT_ID CLOUD_SQL_INSTANCE CLOUD_RUN_SERVICE_ACCOUNT DB_USER GCS_BUCKET"
for name in $required; do
  eval "value=\${$name:-}"
  if [ -z "$value" ]; then
    echo "Missing required environment variable: $name" >&2
    exit 1
  fi
done

GCP_REGION=${GCP_REGION:-asia-northeast3}
ARTIFACT_REPOSITORY=${ARTIFACT_REPOSITORY:-nacho}
IMAGE_TAG=${IMAGE_TAG:-latest}
CLOUD_RUN_SERVICE=${CLOUD_RUN_SERVICE:-nacho}
CLOUD_RUN_MIN_INSTANCES=${CLOUD_RUN_MIN_INSTANCES:-0}
CLOUD_RUN_MAX_INSTANCES=${CLOUD_RUN_MAX_INSTANCES:-5}
DB_NAME=${DB_NAME:-skct}
DB_PASSWORD_SECRET=${DB_PASSWORD_SECRET:-nacho-db-password}
GOOGLE_CLIENT_ID_SECRET=${GOOGLE_CLIENT_ID_SECRET:-nacho-google-client-id}
GOOGLE_CLIENT_SECRET_SECRET=${GOOGLE_CLIENT_SECRET_SECRET:-nacho-google-client-secret}
ADMIN_TOKEN_SECRET=${ADMIN_TOKEN_SECRET:-nacho-admin-token}
FRONTEND_IMAGE="${GCP_REGION}-docker.pkg.dev/${GCP_PROJECT_ID}/${ARTIFACT_REPOSITORY}/frontend:${IMAGE_TAG}"
BACKEND_IMAGE="${GCP_REGION}-docker.pkg.dev/${GCP_PROJECT_ID}/${ARTIFACT_REPOSITORY}/backend:${IMAGE_TAG}"
TEMPLATE_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
RENDERED=$(mktemp "${TMPDIR:-/tmp}/nacho-cloud-run.XXXXXX.yaml")
trap 'rm -f "$RENDERED"' EXIT

export GCP_PROJECT_ID GCP_REGION CLOUD_RUN_SERVICE CLOUD_RUN_MIN_INSTANCES CLOUD_RUN_MAX_INSTANCES IMAGE_TAG
export CLOUD_RUN_SERVICE_ACCOUNT DB_NAME DB_USER CLOUD_SQL_INSTANCE GCS_BUCKET
export DB_PASSWORD_SECRET GOOGLE_CLIENT_ID_SECRET GOOGLE_CLIENT_SECRET_SECRET
export ADMIN_TOKEN_SECRET
export FRONTEND_IMAGE BACKEND_IMAGE

render() {
  envsubst '$GCP_PROJECT_ID $GCP_REGION $CLOUD_RUN_SERVICE $CLOUD_RUN_MIN_INSTANCES $CLOUD_RUN_MAX_INSTANCES $CLOUD_RUN_SERVICE_ACCOUNT $DB_NAME $DB_USER $CLOUD_SQL_INSTANCE $GCS_BUCKET $DB_PASSWORD_SECRET $GOOGLE_CLIENT_ID_SECRET $GOOGLE_CLIENT_SECRET_SECRET $ADMIN_TOKEN_SECRET $FRONTEND_IMAGE $BACKEND_IMAGE $IMAGE_TAG $APP_BASE_URL' \
    < "$TEMPLATE_DIR/cloud-run-service.yaml.template" > "$RENDERED"
}

if ! command -v envsubst >/dev/null 2>&1; then
  echo "envsubst is required (macOS: brew install gettext)." >&2
  exit 1
fi

APP_BASE_URL=${APP_BASE_URL:-https://bootstrap.invalid}
APP_BASE_URL=${APP_BASE_URL%/}
export APP_BASE_URL
render
gcloud run services replace "$RENDERED" --project "$GCP_PROJECT_ID" --region "$GCP_REGION"

SERVICE_URL=$(gcloud run services describe "$CLOUD_RUN_SERVICE" \
  --project "$GCP_PROJECT_ID" --region "$GCP_REGION" --format='value(status.url)')

if [ "$APP_BASE_URL" = "https://bootstrap.invalid" ]; then
  APP_BASE_URL=$SERVICE_URL
  export APP_BASE_URL
  render
  gcloud run services replace "$RENDERED" --project "$GCP_PROJECT_ID" --region "$GCP_REGION"
fi

echo "Deployed publicly: $SERVICE_URL"
echo "Cloud Run Invoker IAM check is disabled by the service template."
echo "Add this Google OAuth redirect URI: $APP_BASE_URL/login/oauth2/code/google"
