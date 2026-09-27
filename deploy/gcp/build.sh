#!/bin/sh
set -eu

: "${GCP_PROJECT_ID:?Set GCP_PROJECT_ID from deploy/gcp/env.local}"
: "${IMAGE_TAG:?Set a unique IMAGE_TAG before building}"

GCP_REGION=${GCP_REGION:-asia-northeast3}
ARTIFACT_REPOSITORY=${ARTIFACT_REPOSITORY:-nacho}
BUILD_SERVICE_ACCOUNT=${BUILD_SERVICE_ACCOUNT:-nacho-build@${GCP_PROJECT_ID}.iam.gserviceaccount.com}
BUILD_SOURCE_BUCKET=${BUILD_SOURCE_BUCKET:-${GCP_PROJECT_ID}-nacho-build-source}
GCLOUD_BIN=${GCLOUD_BIN:-gcloud}
ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT_DIR"

case "$IMAGE_TAG" in
  replace-with-git-sha|PENDING|*[!a-zA-Z0-9_.-]*|[!a-zA-Z0-9_]*)
    echo "IMAGE_TAG must be a real Docker tag (not the template value)." >&2
    exit 1
    ;;
esac

if ! command -v "$GCLOUD_BIN" >/dev/null 2>&1; then
  echo "gcloud CLI not found. Set GCLOUD_BIN or add gcloud to PATH." >&2
  exit 1
fi

# This source archive is uploaded to Cloud Build: fail closed if local data leaks in.
if "$GCLOUD_BIN" meta list-files-for-upload | awk '
  /(^|\/)(env\.local$|migration-output\/|question_images\/|\.local\/)/ { unsafe=1 }
  /(^|\/)\.env($|\.)/ && !/\.example$/ { unsafe=1 }
  END { exit unsafe ? 0 : 1 }
'; then
  echo "Build source contains local configuration or data. Fix .gcloudignore first." >&2
  exit 1
fi

"$GCLOUD_BIN" builds submit . \
  --project="$GCP_PROJECT_ID" \
  --region="$GCP_REGION" \
  --config=deploy/gcp/cloudbuild.yaml \
  --gcs-source-staging-dir="gs://$BUILD_SOURCE_BUCKET/source" \
  --service-account="projects/$GCP_PROJECT_ID/serviceAccounts/$BUILD_SERVICE_ACCOUNT" \
  --substitutions="_REGION=$GCP_REGION,_REPOSITORY=$ARTIFACT_REPOSITORY,_TAG=$IMAGE_TAG"

echo "Built frontend and backend with IMAGE_TAG=$IMAGE_TAG"
