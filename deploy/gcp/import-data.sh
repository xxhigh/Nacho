#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 1 ]; then
  echo "Usage: $0 migration-output/TIMESTAMP" >&2
  exit 1
fi

SNAPSHOT_DIR=$(CDPATH= cd -- "$1" && pwd)
DUMP_FILE="$SNAPSHOT_DIR/database.sql.gz"
MEDIA_DIR="$SNAPSHOT_DIR/media"

sha256_check() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 -c "$1"
  else
    sha256sum -c "$1"
  fi
}

required="GCP_PROJECT_ID CLOUD_SQL_INSTANCE DB_NAME DB_USER GCS_BUCKET MIGRATION_BUCKET"
for name in $required; do
  value=${!name:-}
  if [ -z "$value" ]; then
    echo "Missing required environment variable: $name" >&2
    exit 1
  fi
done

if [ "${CONFIRM_EMPTY_CLOUD_SQL:-}" != "yes" ]; then
  echo "Refusing to import without CONFIRM_EMPTY_CLOUD_SQL=yes." >&2
  echo "The target database must be newly created and empty." >&2
  exit 1
fi
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
"$SCRIPT_DIR/check-target-db.sh"
if [ ! -f "$DUMP_FILE" ] || [ ! -d "$MEDIA_DIR" ]; then
  echo "Snapshot is missing database.sql.gz or media/." >&2
  exit 1
fi

(
  cd "$SNAPSHOT_DIR"
  sha256_check checksums.sha256
  sha256_check media-checksums.sha256
)

GCS_OBJECT_PREFIX=${GCS_OBJECT_PREFIX:-media}
CLOUD_SQL_INSTANCE_ID=${CLOUD_SQL_INSTANCE##*:}
SNAPSHOT_NAME=${SNAPSHOT_DIR##*/}
IMPORT_OBJECT="nacho-imports/$SNAPSHOT_NAME/database.sql.gz"
IMPORT_URI="gs://$MIGRATION_BUCKET/$IMPORT_OBJECT"

echo "Uploading media without deleting or overwriting remote objects..."
gcloud storage rsync "$MEDIA_DIR" "gs://$GCS_BUCKET/$GCS_OBJECT_PREFIX" \
  --recursive --no-clobber --project "$GCP_PROJECT_ID"

echo "Uploading the private database dump..."
gcloud storage cp "$DUMP_FILE" "$IMPORT_URI" --no-clobber --project "$GCP_PROJECT_ID"

echo "Importing into Cloud SQL instance $CLOUD_SQL_INSTANCE_ID..."
gcloud sql import sql "$CLOUD_SQL_INSTANCE_ID" "$IMPORT_URI" \
  --project "$GCP_PROJECT_ID" --database "$DB_NAME" --user "$DB_USER" --quiet

local_media_count=$(cat "$SNAPSHOT_DIR/media-file-count.txt")
remote_media_count=$(gcloud storage ls --recursive "gs://$GCS_BUCKET/$GCS_OBJECT_PREFIX/" \
  --project "$GCP_PROJECT_ID" | wc -l | tr -d ' ')

echo "Migration command completed."
echo "Local media files:  $local_media_count"
echo "Remote media files: $remote_media_count"
echo "Verify the database row counts in: $SNAPSHOT_DIR/database-counts.txt"
echo "Keep $IMPORT_URI private and remove it after verification."
