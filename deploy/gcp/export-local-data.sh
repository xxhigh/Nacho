#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
OUTPUT_ROOT=${MIGRATION_OUTPUT_DIR:-"$ROOT_DIR/migration-output"}
LOCAL_DB_NAME=${LOCAL_DB_NAME:-skct}
LOCAL_DB_USER=${LOCAL_DB_USER:-skct}
STAMP=$(date -u +%Y%m%dT%H%M%SZ)
SNAPSHOT_DIR="$OUTPUT_ROOT/$STAMP"
MEDIA_DIR="$SNAPSHOT_DIR/media"
DUMP_FILE="$SNAPSHOT_DIR/database.sql.gz"

sha256_file() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$@"
  else
    sha256sum "$@"
  fi
}

running_services=$(docker compose -f "$ROOT_DIR/compose.yaml" ps --status running --services)
if printf '%s\n' "$running_services" | grep -Eq '^(backend|frontend)$'; then
  echo "Stop frontend and backend before exporting to prevent writes:" >&2
  echo "  docker compose stop frontend backend" >&2
  exit 1
fi
if ! printf '%s\n' "$running_services" | grep -qx postgres; then
  echo "The local postgres service must be running." >&2
  exit 1
fi

umask 077
mkdir -p "$MEDIA_DIR"
chmod 700 "$SNAPSHOT_DIR"

echo "Exporting PostgreSQL snapshot..."
docker compose -f "$ROOT_DIR/compose.yaml" exec -T postgres \
  pg_dump --username "$LOCAL_DB_USER" --dbname "$LOCAL_DB_NAME" \
  --format=plain --encoding=UTF8 --no-owner --no-privileges \
  --exclude-table-data=public.spring_session \
  --exclude-table-data=public.spring_session_attributes \
  | gzip -9 > "$DUMP_FILE"

echo "Recording source row counts..."
docker compose -f "$ROOT_DIR/compose.yaml" exec -T postgres \
  psql --username "$LOCAL_DB_USER" --dbname "$LOCAL_DB_NAME" --tuples-only --no-align \
  --command "SELECT 'exams=' || count(*) FROM exams
             UNION ALL SELECT 'media=' || count(*) FROM media
             UNION ALL SELECT 'questions=' || count(*) FROM questions
             UNION ALL SELECT 'attempts=' || count(*) FROM attempts
             UNION ALL SELECT 'attempt_questions=' || count(*) FROM attempt_questions
             UNION ALL SELECT 'users=' || count(*) FROM users;" \
  > "$SNAPSHOT_DIR/database-counts.txt"

echo "Copying media snapshot..."
if [ -n "${LOCAL_MEDIA_DIR:-}" ]; then
  cp -R "$LOCAL_MEDIA_DIR/." "$MEDIA_DIR/"
else
  if ! docker compose -f "$ROOT_DIR/compose.yaml" cp backend:/data/media/. "$MEDIA_DIR"; then
    echo "Could not copy the backend media volume. Set LOCAL_MEDIA_DIR to a local media directory." >&2
    exit 1
  fi
fi

if find "$MEDIA_DIR" -type l | grep -q .; then
  echo "Media snapshot contains symbolic links; refusing to continue." >&2
  exit 1
fi

: > "$SNAPSHOT_DIR/media-checksums.sha256"
while IFS= read -r -d '' file; do
  name=${file##*/}
  if [[ ! "$name" =~ ^[a-f0-9]{64}\.(jpg|png|gif|webp)$ ]]; then
    echo "Unexpected media filename: $file" >&2
    exit 1
  fi
  digest=$(sha256_file "$file" | awk '{print $1}')
  if [ "$digest" != "${name%.*}" ]; then
    echo "Media content does not match its hash key: $file" >&2
    exit 1
  fi
  printf '%s  media/%s\n' "$digest" "$name" >> "$SNAPSHOT_DIR/media-checksums.sha256"
done < <(find "$MEDIA_DIR" -type f -print0)
sort -o "$SNAPSHOT_DIR/media-checksums.sha256" "$SNAPSHOT_DIR/media-checksums.sha256"

find "$MEDIA_DIR" -type f | wc -l | tr -d ' ' > "$SNAPSHOT_DIR/media-file-count.txt"
(
  cd "$SNAPSHOT_DIR"
  sha256_file database.sql.gz database-counts.txt media-file-count.txt media-checksums.sha256 > checksums.sha256
)

cat > "$SNAPSHOT_DIR/README.txt" <<EOF
Created: $STAMP
Database: $LOCAL_DB_NAME
Database user: $LOCAL_DB_USER
Spring Session row data: excluded

This directory can contain user email addresses and exam history.
Do not commit or share it. Remove it after the Cloud SQL and GCS migration is verified.
EOF

echo "Snapshot created: $SNAPSHOT_DIR"
echo "Restart local services when appropriate: docker compose start backend frontend"
