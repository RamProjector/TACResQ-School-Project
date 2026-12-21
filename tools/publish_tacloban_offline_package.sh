#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST_DIR="$ROOT/dist/tacresq-offline-map"
MANIFEST="$DIST_DIR/manifest.json"
BUCKET="tacresq-map-packages"
: "${SUPABASE_URL:?SUPABASE_URL secret is required}"
SUPABASE_URL="${SUPABASE_URL%/}"
: "${SUPABASE_SECRET_KEY:?SUPABASE_SECRET_KEY secret is required}"

for command in curl jq sha256sum cmp; do
  command -v "$command" >/dev/null 2>&1 || {
    echo "Required publish command is missing: $command" >&2
    exit 1
  }
done

test -s "$MANIFEST" || { echo "Validated package manifest is missing." >&2; exit 1; }
test -s "$DIST_DIR/tacloban-map.zip"
test -s "$DIST_DIR/valhalla_tiles.tar"
test -s "$DIST_DIR/valhalla-support.zip.part000"

AUTH_HEADER="Authorization: Bearer $SUPABASE_SECRET_KEY"
APIKEY_HEADER="apikey: $SUPABASE_SECRET_KEY"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "Checking the private Supabase package bucket before uploading..."
bucket_status="$(curl -sS -o "$TMP/bucket.json" -w '%{http_code}' \
  -H "$AUTH_HEADER" -H "$APIKEY_HEADER" \
  "$SUPABASE_URL/storage/v1/bucket/$BUCKET")"
if [[ "$bucket_status" != "200" ]]; then
  echo "Supabase bucket '$BUCKET' is unavailable (HTTP $bucket_status). Apply the reviewed offline-package storage migration before publishing." >&2
  exit 1
fi
jq -e --arg id "$BUCKET" '.id == $id and .public == false and (.file_size_limit >= 52428800)' \
  "$TMP/bucket.json" >/dev/null || {
  echo "The package bucket must be private and allow at least 50 MiB per object." >&2
  exit 1
}

VERSION="$(jq -er '.package_version' "$MANIFEST")"
MAP_PATH="$(jq -er '.package_path' "$MANIFEST")"
GRAPH_PATH="$(jq -er '.valhalla_graph_path' "$MANIFEST")"
SUPPORT_PATH="$(jq -er '.valhalla_support_path' "$MANIFEST")"
[[ "$MAP_PATH" == "tacloban/$VERSION/tacloban-map.zip" ]]
[[ "$GRAPH_PATH" == "tacloban/$VERSION/valhalla_tiles.tar" ]]
[[ "$SUPPORT_PATH" == "tacloban/$VERSION/valhalla-support.zip" ]]

upload_immutable() {
  local object_path="$1"
  local file_path="$2"
  local content_type="$3"
  local url="$SUPABASE_URL/storage/v1/object/$BUCKET/$object_path"
  local status existing_sha local_sha

  status="$(curl -sS -o "$TMP/existing-object" -w '%{http_code}' \
    -H "$AUTH_HEADER" -H "$APIKEY_HEADER" "$url")"
  if [[ "$status" == "200" ]]; then
    existing_sha="$(sha256sum "$TMP/existing-object" | awk '{print $1}')"
    local_sha="$(sha256sum "$file_path" | awk '{print $1}')"
    if [[ "$existing_sha" != "$local_sha" ]]; then
      echo "Refusing to overwrite immutable package object with different bytes: $object_path" >&2
      return 1
    fi
    echo "Verified existing immutable object: $object_path"
    return 0
  fi
  if [[ "$status" != "404" ]]; then
    echo "Could not inspect package object $object_path (HTTP $status)." >&2
    return 1
  fi

  echo "Uploading immutable package object: $object_path"
  curl -fsS --retry 3 --retry-all-errors \
    -X POST "$url" \
    -H "$AUTH_HEADER" \
    -H "$APIKEY_HEADER" \
    -H "Content-Type: $content_type" \
    -H "x-upsert: false" \
    --data-binary "@$file_path" >/dev/null
}

upload_immutable "$MAP_PATH" "$DIST_DIR/tacloban-map.zip" "application/zip"
upload_immutable "$GRAPH_PATH" "$DIST_DIR/valhalla_tiles.tar" "application/x-tar"
while IFS= read -r chunk; do
  chunk_path="$(jq -er '.path' <<<"$chunk")"
  chunk_size="$(jq -er '.size_bytes' <<<"$chunk")"
  chunk_sha="$(jq -er '.sha256' <<<"$chunk")"
  [[ "$chunk_path" == "tacloban/$VERSION/valhalla-support.zip.part"* ]]
  [[ "$chunk_size" -gt 0 && "$chunk_size" -le 47185920 ]]
  chunk_file="$DIST_DIR/$(basename "$chunk_path")"
  test -s "$chunk_file"
  [[ "$(wc -c < "$chunk_file" | tr -d ' ')" == "$chunk_size" ]]
  [[ "$(sha256sum "$chunk_file" | awk '{print $1}')" == "$chunk_sha" ]]
  upload_immutable "$chunk_path" "$chunk_file" "application/octet-stream"
done < <(jq -c '.valhalla_support_chunks[]' "$MANIFEST")

echo "All versioned artifacts are present. Publishing the manifest last..."
curl -fsS --retry 3 --retry-all-errors \
  -X POST "$SUPABASE_URL/storage/v1/object/$BUCKET/tacloban/manifest.json" \
  -H "$AUTH_HEADER" \
  -H "$APIKEY_HEADER" \
  -H "Content-Type: application/json" \
  -H "x-upsert: true" \
  --data-binary "@$MANIFEST" >/dev/null

curl -fsS \
  -H "$AUTH_HEADER" \
  -H "$APIKEY_HEADER" \
  "$SUPABASE_URL/storage/v1/object/$BUCKET/tacloban/manifest.json" \
  -o "$TMP/manifest.json"
cmp "$MANIFEST" "$TMP/manifest.json"

echo "Published and verified Tacloban offline map package $VERSION."
