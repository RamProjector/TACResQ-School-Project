#!/usr/bin/env bash
set -Eeuo pipefail
umask 077

readonly EXPECTED_PROJECT_REF="kttguamhznoflzagfutr"
readonly EXPECTED_SUPABASE_CLI="3.3.0"
readonly WORK_ROOT="${RUNNER_TEMP:-/tmp}"
readonly WORK_DIR="$(mktemp -d "${WORK_ROOT%/}/tacresq-postgres-backup.XXXXXX")"
readonly LOG_DIR="$WORK_DIR/logs"
mkdir -p "$LOG_DIR"
cleanup() { rm -rf -- "$WORK_DIR"; }
trap cleanup EXIT HUP INT TERM

fail() {
  printf 'ERROR: %s\n' "$1" >&2
  exit 1
}

: "${SUPABASE_DB_URL:?SUPABASE_DB_URL secret is required}"
: "${BACKUP_AGE_RECIPIENT:?BACKUP_AGE_RECIPIENT secret is required}"
: "${S3_ENDPOINT_URL:?S3_ENDPOINT_URL variable is required}"
: "${S3_BUCKET:?S3_BUCKET variable is required}"
: "${S3_ACCESS_KEY_ID:?S3_ACCESS_KEY_ID secret is required}"
: "${S3_SECRET_ACCESS_KEY:?S3_SECRET_ACCESS_KEY secret is required}"
: "${S3_REGION:?S3_REGION variable is required}"

command -v supabase >/dev/null 2>&1 || fail "Supabase CLI is not installed."
command -v age >/dev/null 2>&1 || fail "age encryption utility is not installed."
command -v aws >/dev/null 2>&1 || fail "AWS CLI is not installed."
command -v python3 >/dev/null 2>&1 || fail "Python 3 is not installed."
command -v tar >/dev/null 2>&1 || fail "tar is not installed."
command -v docker >/dev/null 2>&1 || fail "Docker is required by Supabase CLI db dump but is not installed."
command -v sha256sum >/dev/null 2>&1 || fail "sha256sum is not installed."

docker info >"$LOG_DIR/docker.log" 2>&1 || fail "Docker daemon is unavailable; Supabase CLI database export requires Docker."

cli_version="$(supabase --version 2>/dev/null || true)"
[[ "$cli_version" == *"$EXPECTED_SUPABASE_CLI"* ]] || fail "Expected Supabase CLI $EXPECTED_SUPABASE_CLI; got an unexpected CLI version."

export SUPABASE_DB_URL
export BACKUP_AGE_RECIPIENT
export S3_ENDPOINT_URL
export S3_BUCKET
export S3_ACCESS_KEY_ID
export S3_SECRET_ACCESS_KEY
export S3_REGION
export AWS_ACCESS_KEY_ID="$S3_ACCESS_KEY_ID"
export AWS_SECRET_ACCESS_KEY="$S3_SECRET_ACCESS_KEY"
export AWS_DEFAULT_REGION="$S3_REGION"
export AWS_EC2_METADATA_DISABLED=true
export AWS_PAGER=""

# Supabase CLI v3 defaults database commands to the local stack. Every dump
# below passes the validated project-specific session-pooler URL explicitly
# with --remote, so no CLI output parsing or linked-project fallback is used.

python3 - <<'PY'
import os
import re
from urllib.parse import parse_qs, urlsplit

db = urlsplit(os.environ["SUPABASE_DB_URL"])
expected_user = "postgres.kttguamhznoflzagfutr"
ssl_modes = parse_qs(db.query).get("sslmode", [])
if (db.scheme not in ("postgres", "postgresql")
    or db.username != expected_user
    or not db.password
    or not db.hostname
    or not db.hostname.endswith(".pooler.supabase.com")
    or db.port != 5432
    or db.path != "/postgres"
    or len(ssl_modes) != 1
    or ssl_modes[0].lower() not in ("require", "verify-ca", "verify-full")):
    raise SystemExit("SUPABASE_DB_URL must be the TACResQ Session pooler URL for project kttguamhznoflzagfutr on port 5432 with sslmode=require (or stronger).")
endpoint = urlsplit(os.environ["S3_ENDPOINT_URL"])
if (endpoint.scheme != "https" or not endpoint.hostname
    or endpoint.username or endpoint.password or endpoint.query or endpoint.fragment
    or endpoint.path not in ("", "/")):
    raise SystemExit("S3_ENDPOINT_URL must be a plain HTTPS endpoint without embedded credentials, path, query, or fragment.")
bucket = os.environ["S3_BUCKET"]
if not re.fullmatch(r"[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]", bucket):
    raise SystemExit("S3_BUCKET is not a valid DNS-style bucket name.")
recipient = os.environ["BACKUP_AGE_RECIPIENT"]
if not re.fullmatch(r"age1[0-9a-z]{58}", recipient):
    raise SystemExit("BACKUP_AGE_RECIPIENT must be an age public recipient (age1...).")
region = os.environ["S3_REGION"]
if not re.fullmatch(r"[A-Za-z0-9-]{2,32}", region):
    raise SystemExit("S3_REGION contains invalid characters.")
PY

prefix="${S3_PREFIX:-tacresq/postgres}"
prefix="${prefix#/}"
prefix="${prefix%/}"
[[ -n "$prefix" ]] || fail "S3_PREFIX must not be empty."
[[ "$prefix" =~ ^[A-Za-z0-9][A-Za-z0-9._/-]{0,127}$ ]] || fail "S3_PREFIX contains unsupported characters or is too long."
[[ "$prefix" != */ && "$prefix" != *//* ]] || fail "S3_PREFIX contains an empty path segment."
IFS='/' read -r -a prefix_segments <<< "$prefix"
for segment in "${prefix_segments[@]}"; do
  [[ -n "$segment" && "$segment" != "." && "$segment" != ".." ]] || fail "S3_PREFIX contains an unsafe path segment."
done
run_id="${GITHUB_RUN_ID:-manual}"
run_attempt="${GITHUB_RUN_ATTEMPT:-1}"
[[ "$run_id" =~ ^[A-Za-z0-9_-]{1,64}$ ]] || fail "GITHUB_RUN_ID contains unsupported characters."
[[ "$run_attempt" =~ ^[A-Za-z0-9_-]{1,16}$ ]] || fail "GITHUB_RUN_ATTEMPT contains unsupported characters."
[[ "$prefix" =~ ^[A-Za-z0-9][A-Za-z0-9._/-]{0,127}$ ]] || fail "S3_PREFIX contains unsupported characters or is too long."
[[ "$prefix" != */ && "$prefix" != *//* ]] || fail "S3_PREFIX contains an empty path segment."
IFS='/' read -r -a prefix_segments <<< "$prefix"
for segment in "${prefix_segments[@]}"; do
  [[ -n "$segment" && "$segment" != "." && "$segment" != ".." ]] || fail "S3_PREFIX contains an unsafe path segment."
done
[[ "$run_id" =~ ^[A-Za-z0-9_-]{1,64}$ ]] || fail "GITHUB_RUN_ID contains unsupported characters."
[[ "$run_attempt" =~ ^[A-Za-z0-9_-]{1,16}$ ]] || fail "GITHUB_RUN_ATTEMPT contains unsupported characters."
mkdir -p "$WORK_DIR/dumps"
# Supabase CLI v3 is local-by-default; --remote is mandatory. Keep all CLI
# output in private temporary logs so connection details never enter Actions logs.
if ! supabase db dump --remote="$SUPABASE_DB_URL" --role-only --file "$WORK_DIR/roles.sql" >"$LOG_DIR/roles.log" 2>&1; then
  fail "Custom database role export failed. Review the runner's restricted diagnostic context; secret-bearing CLI output was not printed."
fi
if ! supabase db dump --remote="$SUPABASE_DB_URL" --file "$WORK_DIR/schema.sql" >"$LOG_DIR/schema.log" 2>&1; then
  fail "Database schema export failed. Secret-bearing CLI output was not printed."
fi
if ! supabase db dump --remote="$SUPABASE_DB_URL" --data-only --use-copy \
  -x "storage.buckets_vectors" -x "storage.vector_indexes" \
  --file "$WORK_DIR/data.sql" >"$LOG_DIR/data.log" 2>&1; then
  fail "Database row-data export failed. Secret-bearing CLI output was not printed."
fi

python3 tools/create_database_backup_manifest.py \
  --directory "$WORK_DIR" \
  --project-ref "$EXPECTED_PROJECT_REF" \
  --commit "${GITHUB_SHA:?GITHUB_SHA is required}" \
  --output "$WORK_DIR/manifest.json" >/dev/null
if ! python3 tools/create_database_backup_manifest.py \
  --directory "$WORK_DIR" \
  --project-ref "$EXPECTED_PROJECT_REF" \
  --verify "$WORK_DIR/manifest.json" >/dev/null; then
  fail "Database dump component manifest verification failed; refusing to archive or upload."
fi

backup_timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
archive="$WORK_DIR/tacresq-postgres-$backup_timestamp.tar.gz"
encrypted="$archive.age"
tar -C "$WORK_DIR" -czf "$archive" schema.sql data.sql roles.sql manifest.json
age --encrypt --recipient "$BACKUP_AGE_RECIPIENT" --output "$encrypted" "$archive"
rm -f -- "$archive"
[[ -s "$encrypted" ]] || fail "Age encryption produced an empty backup."

cipher_sha256="$(sha256sum "$encrypted" | awk '{print $1}')"
cipher_bytes="$(wc -c < "$encrypted" | tr -d '[:space:]')"
object_key="$prefix/$(date -u +%Y/%m/%d)/tacresq-postgres-$backup_timestamp-run-$run_id-attempt-$run_attempt.tar.gz.age"
remote_uri="s3://$S3_BUCKET/$object_key"

aws --endpoint-url "$S3_ENDPOINT_URL" s3 cp "$encrypted" "$remote_uri" \
  --only-show-errors \
  --content-type "application/octet-stream" \
  --metadata "sha256=$cipher_sha256,project-ref=$EXPECTED_PROJECT_REF,backup-format=tacresq-postgres-logical-v1" \
  || fail "Encrypted database backup upload failed."

remote_bytes="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object \
  --bucket "$S3_BUCKET" --key "$object_key" --query 'ContentLength' --output text)"
[[ "$remote_bytes" == "$cipher_bytes" ]] || fail "Remote object size does not match the encrypted backup."
remote_sha256_metadata="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object \
  --bucket "$S3_BUCKET" --key "$object_key" --query 'Metadata.sha256' --output text)"
remote_project_metadata="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object \
  --bucket "$S3_BUCKET" --key "$object_key" --query 'Metadata."project-ref"' --output text)"
remote_format_metadata="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object \
  --bucket "$S3_BUCKET" --key "$object_key" --query 'Metadata."backup-format"' --output text)"
[[ "$remote_sha256_metadata" == "$cipher_sha256" \
  && "$remote_project_metadata" == "$EXPECTED_PROJECT_REF" \
  && "$remote_format_metadata" == "tacresq-postgres-logical-v1" ]] \
  || fail "Remote backup object metadata does not match the uploaded database backup."

downloaded="$WORK_DIR/remote-verification.tar.gz.age"
aws --endpoint-url "$S3_ENDPOINT_URL" s3 cp "$remote_uri" "$downloaded" --only-show-errors \
  || fail "Could not download the uploaded encrypted backup for verification."
remote_sha256="$(sha256sum "$downloaded" | awk '{print $1}')"
[[ "$remote_sha256" == "$cipher_sha256" ]] || fail "Remote encrypted backup SHA-256 does not match the local copy."

printf 'SUCCESS: encrypted PostgreSQL backup uploaded and byte-for-byte verified.\n'
printf 'Project: %s\n' "$EXPECTED_PROJECT_REF"
printf 'Object: %s\n' "$remote_uri"
printf 'Encrypted bytes: %s\n' "$cipher_bytes"
printf 'Encrypted SHA-256: %s\n' "$cipher_sha256"
printf 'Database scope: Supabase CLI-managed user schemas, row data, and custom roles; excludes Supabase-managed Auth/Storage schemas.\n'
