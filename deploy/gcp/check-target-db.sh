#!/usr/bin/env bash
set -euo pipefail

for name in GCP_PROJECT_ID CLOUD_SQL_INSTANCE DB_NAME DB_USER DB_PASSWORD_SECRET; do
  if [[ -z "${!name:-}" ]]; then
    echo "Missing required environment variable: $name" >&2
    exit 1
  fi
done

GCLOUD_BIN=${GCLOUD_BIN:-gcloud}
CLOUD_SQL_PROXY_BIN=${CLOUD_SQL_PROXY_BIN:-cloud-sql-proxy}
PSQL_BIN=${PSQL_BIN:-psql}
for binary in "$GCLOUD_BIN" "$CLOUD_SQL_PROXY_BIN" "$PSQL_BIN"; do
  if ! command -v "$binary" >/dev/null 2>&1; then
    echo "Required command not found: $binary" >&2
    exit 1
  fi
done

if ! "$GCLOUD_BIN" auth application-default print-access-token >/dev/null 2>&1; then
  echo "Local ADC is missing. Run: gcloud auth application-default login" >&2
  exit 1
fi

umask 077
socket_dir=$(mktemp -d /tmp/nacho-sql-check.XXXXXX)
proxy_pid=
cleanup() {
  if [[ -n "$proxy_pid" ]]; then
    kill "$proxy_pid" >/dev/null 2>&1 || true
    wait "$proxy_pid" >/dev/null 2>&1 || true
  fi
  if [[ -d "$socket_dir" && "${socket_dir##*/}" == nacho-sql-check.* ]]; then
    rm -r -- "$socket_dir"
  fi
}
trap cleanup EXIT

"$CLOUD_SQL_PROXY_BIN" --unix-socket "$socket_dir" "$CLOUD_SQL_INSTANCE" \
  >"$socket_dir/proxy.log" 2>&1 &
proxy_pid=$!
socket_path="$socket_dir/$CLOUD_SQL_INSTANCE/.s.PGSQL.5432"
for _ in {1..30}; do
  if [[ -S "$socket_path" ]]; then
    break
  fi
  if ! kill -0 "$proxy_pid" >/dev/null 2>&1; then
    echo "Cloud SQL Auth Proxy exited before opening a socket." >&2
    sed -n '1,20p' "$socket_dir/proxy.log" >&2
    exit 1
  fi
  sleep 1
done
if [[ ! -S "$socket_path" ]]; then
  echo "Timed out waiting for Cloud SQL Auth Proxy." >&2
  sed -n '1,20p' "$socket_dir/proxy.log" >&2
  exit 1
fi

# The password is kept in this process and passed only to psql; never print it.
db_password=$("$GCLOUD_BIN" secrets versions access latest \
  --secret="$DB_PASSWORD_SECRET" --project="$GCP_PROJECT_ID")
result=$(PGPASSWORD="$db_password" PGOPTIONS='-c default_transaction_read_only=on' \
  "$PSQL_BIN" -X -v ON_ERROR_STOP=1 -A -t -F '|' \
  -h "$socket_dir/$CLOUD_SQL_INSTANCE" -p 5432 -U "$DB_USER" -d "$DB_NAME" \
  -c "SELECT (SELECT count(*)
             FROM pg_class c
             JOIN pg_namespace n ON n.oid = c.relnamespace
             WHERE n.nspname = 'public'
               AND c.relkind IN ('r', 'p', 'v', 'm', 'S', 'f')),
             has_schema_privilege(current_user, 'public', 'CREATE'),
             pg_get_userbyid(d.datdba)
      FROM pg_database d
      WHERE d.datname = current_database();")
unset db_password

IFS='|' read -r relation_count can_create db_owner <<< "$result"
printf 'PUBLIC_RELATIONS=%s\nDB_USER_CAN_CREATE_IN_PUBLIC=%s\nDATABASE_OWNER=%s\n' \
  "$relation_count" "$can_create" "$db_owner"
if [[ "$relation_count" != 0 || "$can_create" != t ]]; then
  echo "Target database is not ready for a one-time import." >&2
  exit 1
fi

echo "TARGET_DB_READY_FOR_IMPORT_PRECHECK"
