#!/usr/bin/env bash
set -Eeuo pipefail
umask 077
readonly EXPECTED_PROJECT_REF="kttguamhznoflzagfutr"
readonly EXPECTED_BUCKET="incident-chat-attachments"
readonly EXPECTED_SUPABASE_CLI="3.3.0"
readonly WORK_ROOT="${RUNNER_TEMP:-/tmp}"
readonly WORK_DIR="$(mktemp -d "${WORK_ROOT%/}/tacresq-storage-backup.XXXXXX")"
readonly LOG_DIR="$WORK_DIR/logs"
mkdir -p "$LOG_DIR"
cleanup() { rm -rf -- "$WORK_DIR"; }
trap cleanup EXIT HUP INT TERM
fail() { printf 'ERROR: %s\n' "$1" >&2; exit 1; }

: "${SUPABASE_ACCESS_TOKEN:?SUPABASE_ACCESS_TOKEN secret is required}"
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
command -v sha256sum >/dev/null 2>&1 || fail "sha256sum is not installed."
cli_version="$(supabase --version 2>/dev/null || true)"
[[ "$cli_version" == *"$EXPECTED_SUPABASE_CLI"* ]] || fail "Expected Supabase CLI $EXPECTED_SUPABASE_CLI; got an unexpected CLI version."

export SUPABASE_ACCESS_TOKEN BACKUP_AGE_RECIPIENT S3_ENDPOINT_URL S3_BUCKET S3_ACCESS_KEY_ID S3_SECRET_ACCESS_KEY S3_REGION
export AWS_ACCESS_KEY_ID="$S3_ACCESS_KEY_ID" AWS_SECRET_ACCESS_KEY="$S3_SECRET_ACCESS_KEY"
export AWS_DEFAULT_REGION="$S3_REGION" AWS_EC2_METADATA_DISABLED=true AWS_PAGER=""
python3 - <<'PY'
import os, re
from urllib.parse import urlsplit
endpoint = urlsplit(os.environ["S3_ENDPOINT_URL"])
if (endpoint.scheme != "https" or not endpoint.hostname or endpoint.username or endpoint.password
    or endpoint.query or endpoint.fragment or endpoint.path not in ("", "/")):
    raise SystemExit("S3_ENDPOINT_URL must be a plain HTTPS endpoint without embedded credentials, path, query, or fragment.")
if not re.fullmatch(r"[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]", os.environ["S3_BUCKET"]):
    raise SystemExit("S3_BUCKET is not a valid DNS-style bucket name.")
if not re.fullmatch(r"age1[0-9a-z]{58}", os.environ["BACKUP_AGE_RECIPIENT"]):
    raise SystemExit("BACKUP_AGE_RECIPIENT must be an age public recipient (age1...).")
if not re.fullmatch(r"[A-Za-z0-9-]{2,32}", os.environ["S3_REGION"]):
    raise SystemExit("S3_REGION contains invalid characters.")
PY

prefix="${S3_PREFIX:-tacresq/storage}"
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
mkdir -p "$WORK_DIR/objects"
# Storage copy is experimental in the pinned CLI. Always specify the remote project.
if ! supabase storage cp "ss:///$EXPECTED_BUCKET" "$WORK_DIR/objects" \
  --recursive --experimental --remote="$EXPECTED_PROJECT_REF" \
  >"$LOG_DIR/storage-copy.log" 2>&1; then
  fail "Private Storage object download failed. Secret-bearing CLI output was not printed."
fi
python3 tools/create_storage_backup_manifest.py --directory "$WORK_DIR/objects" \
  --bucket "$EXPECTED_BUCKET" --output "$WORK_DIR/manifest.json" >/dev/null
if ! python3 tools/create_storage_backup_manifest.py --directory "$WORK_DIR/objects" \
  --bucket "$EXPECTED_BUCKET" --verify "$WORK_DIR/manifest.json" >/dev/null; then
  fail "Storage object manifest verification failed; refusing to archive or upload."
fi

backup_timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
archive="$WORK_DIR/tacresq-storage-$backup_timestamp.tar.gz"
encrypted="$archive.age"
tar -C "$WORK_DIR" -czf "$archive" objects manifest.json
age --encrypt --recipient "$BACKUP_AGE_RECIPIENT" --output "$encrypted" "$archive"
rm -f -- "$archive"
[[ -s "$encrypted" ]] || fail "Age encryption produced an empty Storage backup."
cipher_sha256="$(sha256sum "$encrypted" | awk '{print $1}')"
cipher_bytes="$(wc -c < "$encrypted" | tr -d '[:space:]')"
object_key="$prefix/$(date -u +%Y/%m/%d)/tacresq-storage-$backup_timestamp-run-$run_id-attempt-$run_attempt.tar.gz.age"
remote_uri="s3://$S3_BUCKET/$object_key"
aws --endpoint-url "$S3_ENDPOINT_URL" s3 cp "$encrypted" "$remote_uri" --only-show-errors \
  --content-type "application/octet-stream" \
  --metadata "sha256=$cipher_sha256,project-ref=$EXPECTED_PROJECT_REF,bucket=$EXPECTED_BUCKET,backup-format=tacresq-storage-logical-v1" \
  || fail "Encrypted Storage backup upload failed."
remote_bytes="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object --bucket "$S3_BUCKET" --key "$object_key" --query 'ContentLength' --output text)"
[[ "$remote_bytes" == "$cipher_bytes" ]] || fail "Remote object size does not match the encrypted Storage backup."
remote_sha256_metadata="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object --bucket "$S3_BUCKET" --key "$object_key" --query 'Metadata.sha256' --output text)"
remote_project_metadata="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object --bucket "$S3_BUCKET" --key "$object_key" --query 'Metadata."project-ref"' --output text)"
remote_bucket_metadata="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object --bucket "$S3_BUCKET" --key "$object_key" --query 'Metadata.bucket' --output text)"
remote_format_metadata="$(aws --endpoint-url "$S3_ENDPOINT_URL" s3api head-object --bucket "$S3_BUCKET" --key "$object_key" --query 'Metadata."backup-format"' --output text)"
[[ "$remote_sha256_metadata" == "$cipher_sha256" && "$remote_project_metadata" == "$EXPECTED_PROJECT_REF" \
  && "$remote_bucket_metadata" == "$EXPECTED_BUCKET" && "$remote_format_metadata" == "tacresq-storage-logical-v1" ]] \
  || fail "Remote Storage backup object metadata does not match the uploaded backup."
downloaded="$WORK_DIR/remote-verification.tar.gz.age"
aws --endpoint-url "$S3_ENDPOINT_URL" s3 cp "$remote_uri" "$downloaded" --only-show-errors \
  || fail "Could not download the uploaded encrypted Storage backup for verification."
remote_sha256="$(sha256sum "$downloaded" | awk '{print $1}')"
[[ "$remote_sha256" == "$cipher_sha256" ]] || fail "Remote encrypted Storage backup SHA-256 does not match the local copy."
printf 'SUCCESS: encrypted Supabase Storage backup uploaded and byte-for-byte verified.\n'
printf 'Project: %s\nBucket: %s\nObject: %s\nEncrypted bytes: %s\nEncrypted SHA-256: %s\n' \
  "$EXPECTED_PROJECT_REF" "$EXPECTED_BUCKET" "$remote_uri" "$cipher_bytes" "$cipher_sha256"
printf 'Object manifest is embedded in the encrypted archive; Auth, bucket policies, and database metadata are not included.\n'
