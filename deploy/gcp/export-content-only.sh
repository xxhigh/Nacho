#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
OUTPUT_ROOT=${MIGRATION_OUTPUT_DIR:-"$ROOT_DIR/migration-output"}
STAMP=$(date -u +%Y%m%dT%H%M%SZ)
SNAPSHOT_DIR="$OUTPUT_ROOT/content-$STAMP"
MEDIA_DIR="$SNAPSHOT_DIR/media"
ARCHIVE="$SNAPSHOT_DIR/content.dump"
LOCAL_DB_NAME=${LOCAL_DB_NAME:-skct}
LOCAL_DB_USER=${LOCAL_DB_USER:-skct}

running_services=$(docker compose -f "$ROOT_DIR/compose.yaml" ps --status running --services)
if printf '%s\n' "$running_services" | grep -Eq '^(backend|frontend)$'; then
  echo "Stop the local frontend and backend before taking a content snapshot." >&2
  exit 1
fi
if ! printf '%s\n' "$running_services" | grep -qx postgres; then
  echo "The local postgres service must be running." >&2
  exit 1
fi

umask 077
mkdir -p "$MEDIA_DIR"
chmod 700 "$SNAPSHOT_DIR"

query() {
  docker compose -f "$ROOT_DIR/compose.yaml" exec -T postgres \
    psql -X -v ON_ERROR_STOP=1 -A -t -U "$LOCAL_DB_USER" -d "$LOCAL_DB_NAME" -c "$1"
}

query "SELECT 'exams=' || count(*) FROM exams
       UNION ALL SELECT 'questions=' || count(*) FROM questions
       UNION ALL SELECT 'ready_questions=' || count(*) FROM questions WHERE ready
       UNION ALL SELECT 'media=' || count(*) FROM media
       UNION ALL SELECT 'excluded_users=' || count(*) FROM users
       UNION ALL SELECT 'excluded_attempts=' || count(*) FROM attempts;" > "$SNAPSHOT_DIR/counts.txt"

invalid_exams=$(query "SELECT count(*) FROM (
  SELECT exam_id FROM questions GROUP BY exam_id
  HAVING count(*) <> 100 OR min(question_number) <> 1 OR max(question_number) <> 100
) incomplete;")
unmatched_exams=$(query "SELECT count(*) FROM exams e
  WHERE NOT EXISTS (SELECT 1 FROM questions q WHERE q.exam_id = e.id);")
invalid_keys=$(query "SELECT count(*) FROM media
  WHERE storage_key !~ '^[a-f0-9]{64}[.](jpg|png|gif|webp)$';")
if [[ "$invalid_exams" != 0 || "$unmatched_exams" != 0 || "$invalid_keys" != 0 ]]; then
  echo "Content precheck failed: incomplete exams=$invalid_exams, empty exams=$unmatched_exams, invalid media keys=$invalid_keys" >&2
  exit 1
fi

echo "Exporting only exams, questions, and media rows..."
docker compose -f "$ROOT_DIR/compose.yaml" exec -T postgres \
  pg_dump -U "$LOCAL_DB_USER" -d "$LOCAL_DB_NAME" --format=custom \
    --data-only --no-owner --no-privileges \
    --table=public.exams --table=public.media --table=public.questions > "$ARCHIVE"

docker compose -f "$ROOT_DIR/compose.yaml" cp backend:/data/media/. "$MEDIA_DIR"
if find "$MEDIA_DIR" -type l | grep -q .; then
  echo "Media snapshot contains a symlink; refusing to continue." >&2
  exit 1
fi

query "COPY (SELECT storage_key FROM media ORDER BY storage_key) TO STDOUT;" \
  > "$SNAPSHOT_DIR/media-keys.txt"
find "$MEDIA_DIR" -type f -print | sed 's@.*/@@' | LC_ALL=C sort \
  > "$SNAPSHOT_DIR/file-keys.txt"
if ! cmp -s "$SNAPSHOT_DIR/media-keys.txt" "$SNAPSHOT_DIR/file-keys.txt"; then
  echo "Media DB keys and snapshot filenames do not match." >&2
  exit 1
fi

: > "$SNAPSHOT_DIR/media-checksums.sha256"
while IFS= read -r name; do
  file="$MEDIA_DIR/$name"
  digest=$(shasum -a 256 "$file" | awk '{print $1}')
  if [[ "$digest" != "${name%.*}" ]]; then
    echo "Media content does not match its hash key: $name" >&2
    exit 1
  fi
  printf '%s  media/%s\n' "$digest" "$name" >> "$SNAPSHOT_DIR/media-checksums.sha256"
done < "$SNAPSHOT_DIR/media-keys.txt"

(
  cd "$SNAPSHOT_DIR"
  shasum -a 256 content.dump counts.txt media-keys.txt media-checksums.sha256 \
    > checksums.sha256
)

echo "Content snapshot: $SNAPSHOT_DIR"
echo "Local users and attempts were excluded; local data was not deleted."
cat "$SNAPSHOT_DIR/counts.txt"
