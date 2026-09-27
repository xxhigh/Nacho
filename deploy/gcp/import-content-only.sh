#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
  echo "Usage: $0 migration-output/content-UTC_TIMESTAMP" >&2
  exit 1
fi
SNAPSHOT_DIR=$(CDPATH= cd -- "$1" && pwd)
MEDIA_DIR="$SNAPSHOT_DIR/media"
ARCHIVE="$SNAPSHOT_DIR/content.dump"
for name in GCP_PROJECT_ID CLOUD_SQL_INSTANCE DB_NAME DB_USER DB_PASSWORD_SECRET GCS_BUCKET; do
  if [[ -z "${!name:-}" ]]; then
    echo "Missing required environment variable: $name" >&2
    exit 1
  fi
done
GCLOUD_BIN=${GCLOUD_BIN:-gcloud}
CLOUD_SQL_PROXY_BIN=${CLOUD_SQL_PROXY_BIN:-cloud-sql-proxy}
PSQL_BIN=${PSQL_BIN:-psql}
PG_RESTORE_BIN=${PG_RESTORE_BIN:-pg_restore}
GCS_OBJECT_PREFIX=${GCS_OBJECT_PREFIX:-media}
if [[ ! "$GCS_OBJECT_PREFIX" =~ ^[a-zA-Z0-9_-]+(/[a-zA-Z0-9_-]+)*$ ]]; then
  echo "Invalid GCS_OBJECT_PREFIX" >&2
  exit 1
fi
for binary in "$GCLOUD_BIN" "$CLOUD_SQL_PROXY_BIN" "$PSQL_BIN" "$PG_RESTORE_BIN" shasum; do
  command -v "$binary" >/dev/null 2>&1 || { echo "Missing command: $binary" >&2; exit 1; }
done

if [[ ! -f "$ARCHIVE" || ! -d "$MEDIA_DIR" ]]; then
  echo "Content snapshot is incomplete." >&2
  exit 1
fi
(
  cd "$SNAPSHOT_DIR"
  shasum -a 256 -c checksums.sha256
  shasum -a 256 -c media-checksums.sha256 >/dev/null
)
if find "$MEDIA_DIR" -type l | grep -q .; then
  echo "Media snapshot contains a symlink." >&2
  exit 1
fi
find "$MEDIA_DIR" -type f -print | sed 's@.*/@@' | LC_ALL=C sort \
  | cmp -s - "$SNAPSHOT_DIR/media-keys.txt" || {
    echo "Media snapshot filenames do not match the manifest." >&2
    exit 1
  }

archive_tables=$("$PG_RESTORE_BIN" --list "$ARCHIVE" | awk '/ TABLE DATA public / {print $7}' | LC_ALL=C sort)
if [[ "$archive_tables" != $'exams\nmedia\nquestions' ]]; then
  echo "Archive contains unexpected table data; refusing to import." >&2
  exit 1
fi

expected_exams=$(sed -n 's/^exams=//p' "$SNAPSHOT_DIR/counts.txt")
expected_questions=$(sed -n 's/^questions=//p' "$SNAPSHOT_DIR/counts.txt")
expected_media=$(sed -n 's/^media=//p' "$SNAPSHOT_DIR/counts.txt")
for count in "$expected_exams" "$expected_questions" "$expected_media"; do
  [[ "$count" =~ ^[1-9][0-9]*$ ]] || { echo "Invalid expected row count." >&2; exit 1; }
done

umask 077
proxy_dir=$(mktemp -d /tmp/nacho-content-import.XXXXXX)
proxy_pid=
cleanup() {
  if [[ -n "$proxy_pid" ]]; then
    kill "$proxy_pid" >/dev/null 2>&1 || true
    wait "$proxy_pid" >/dev/null 2>&1 || true
  fi
  if [[ -d "$proxy_dir" && "$proxy_dir" == /tmp/nacho-content-import.* ]]; then
    rm -r -- "$proxy_dir"
  fi
}
trap cleanup EXIT

"$CLOUD_SQL_PROXY_BIN" --unix-socket "$proxy_dir" "$CLOUD_SQL_INSTANCE" \
  > "$proxy_dir/proxy.log" 2>&1 &
proxy_pid=$!
socket_path="$proxy_dir/$CLOUD_SQL_INSTANCE/.s.PGSQL.5432"
for _ in {1..30}; do
  [[ -S "$socket_path" ]] && break
  if ! kill -0 "$proxy_pid" >/dev/null 2>&1; then
    echo "Cloud SQL Auth Proxy exited before opening a socket." >&2
    exit 1
  fi
  sleep 1
done
[[ -S "$socket_path" ]] || { echo "Cloud SQL Auth Proxy timed out." >&2; exit 1; }

db_password=$("$GCLOUD_BIN" secrets versions access latest \
  --secret="$DB_PASSWORD_SECRET" --project="$GCP_PROJECT_ID")
export PGPASSWORD="$db_password"
unset db_password
db_host="$proxy_dir/$CLOUD_SQL_INSTANCE"
read_counts() {
  PGOPTIONS='-c default_transaction_read_only=on' "$PSQL_BIN" -X -v ON_ERROR_STOP=1 \
    -A -t -F '|' -h "$db_host" -U "$DB_USER" -d "$DB_NAME" \
    -c "SELECT (SELECT count(*) FROM exams), (SELECT count(*) FROM questions),
               (SELECT count(*) FROM media), (SELECT count(*) FROM users),
               (SELECT count(*) FROM attempts),
               (SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1);"
}
before=$(read_counts)
IFS='|' read -r exams questions media users attempts schema_version <<< "$before"
if [[ "$exams" != 0 || "$questions" != 0 || "$media" != 0 || "$attempts" != 0 || "$schema_version" != 5 ]]; then
  echo "Cloud SQL content tables are not empty, attempts exist, or schema is not V5: $before" >&2
  exit 1
fi

echo "Uploading verified media to a private GCS prefix (without overwriting objects)..."
"$GCLOUD_BIN" storage rsync "$MEDIA_DIR" "gs://$GCS_BUCKET/$GCS_OBJECT_PREFIX" \
  --recursive --no-clobber --project "$GCP_PROJECT_ID" \
  > "$SNAPSHOT_DIR/upload.log" 2>&1 || {
    tail -n 20 "$SNAPSHOT_DIR/upload.log" >&2
    exit 1
  }

"$GCLOUD_BIN" storage ls --recursive "gs://$GCS_BUCKET/$GCS_OBJECT_PREFIX/" \
  --project "$GCP_PROJECT_ID" \
  | sed '/:$/d; s@.*/@@' | LC_ALL=C sort > "$proxy_dir/remote-keys.txt"
if ! cmp -s "$SNAPSHOT_DIR/media-keys.txt" "$proxy_dir/remote-keys.txt"; then
  echo "Uploaded GCS object names do not match the media manifest." >&2
  exit 1
fi

echo "Restoring only content rows in one PostgreSQL transaction..."
"$PG_RESTORE_BIN" --data-only --no-owner --no-privileges --single-transaction \
  -h "$db_host" -U "$DB_USER" -d "$DB_NAME" "$ARCHIVE"

after=$(read_counts)
IFS='|' read -r exams questions media after_users attempts schema_version <<< "$after"
if [[ "$exams" != "$expected_exams" || "$questions" != "$expected_questions" || \
      "$media" != "$expected_media" || "$after_users" -lt "$users" || \
      "$attempts" != 0 || "$schema_version" != 5 ]]; then
  echo "Post-import row counts need investigation: $after" >&2
  exit 1
fi
echo "Content import complete: exams=$exams questions=$questions media=$media; cloud users preserved=$after_users."
