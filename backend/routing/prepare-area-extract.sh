#!/usr/bin/env bash
set -euo pipefail
umask 077

SOURCE_PBF="${1:-}"
AREA_POLYGON="${2:-}"
OUTPUT_DIR="${3:-$(cd "$(dirname "$0")" && pwd)/area}"
OUTPUT_NAME="${OSM_AREA_EXTRACT_NAME:-tacresq-area.osm.pbf}"

if [[ -z "$SOURCE_PBF" || -z "$AREA_POLYGON" || ! -f "$SOURCE_PBF" || ! -f "$AREA_POLYGON" ]]; then
  echo "Usage: $0 /path/to/source.osm.pbf /path/to/approved-area.geojson-or-poly [output-dir]" >&2
  exit 2
fi
case "$AREA_POLYGON" in
  *.geojson|*.json|*.poly|*.osm) ;;
  *)
    echo "Area boundary must be an approved GeoJSON, .poly, or OSM polygon file." >&2
    exit 2
    ;;
esac
if [[ "$OUTPUT_NAME" != *.osm.pbf || "$OUTPUT_NAME" == */* ]]; then
  echo "OSM_AREA_EXTRACT_NAME must be a plain filename ending in .osm.pbf." >&2
  exit 2
fi
for command_name in osmium sha256sum; do
  if ! command -v "$command_name" >/dev/null 2>&1; then
    echo "$command_name is required to create a bounded OSM extract." >&2
    exit 1
  fi
done

SOURCE_PBF="$(realpath "$SOURCE_PBF")"
AREA_POLYGON="$(realpath "$AREA_POLYGON")"
OUTPUT_DIR="$(realpath -m "$OUTPUT_DIR")"
mkdir -p "$OUTPUT_DIR"
OUTPUT_PBF="$OUTPUT_DIR/$OUTPUT_NAME"
MANIFEST="$OUTPUT_PBF.manifest.txt"
if [[ -e "$OUTPUT_PBF" || -e "$MANIFEST" ]]; then
  echo "Refusing to overwrite an existing extract or manifest: $OUTPUT_PBF" >&2
  exit 1
fi

BUILD_DIR="$(mktemp -d "$OUTPUT_DIR/.area-extract.XXXXXX")"
cleanup() { rm -rf "$BUILD_DIR"; }
trap cleanup EXIT
STAGED_PBF="$BUILD_DIR/$OUTPUT_NAME"

# complete_ways keeps road ways reference-complete at the polygon boundary.
# The polygon is supplied by the operator; this script never guesses service bounds.
osmium extract \
  --polygon "$AREA_POLYGON" \
  --strategy complete_ways \
  --set-bounds \
  --output "$STAGED_PBF" \
  "$SOURCE_PBF"

if [[ ! -s "$STAGED_PBF" ]]; then
  echo "OSmium did not produce a non-empty bounded extract." >&2
  exit 1
fi
osmium fileinfo --extended "$STAGED_PBF" >/dev/null

SOURCE_SHA="$(sha256sum "$SOURCE_PBF" | awk '{print $1}')"
POLYGON_SHA="$(sha256sum "$AREA_POLYGON" | awk '{print $1}')"
EXTRACT_SHA="$(sha256sum "$STAGED_PBF" | awk '{print $1}')"
CREATED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
SOURCE_URL="${OSM_SOURCE_URL:-not-recorded}"
AREA_APPROVAL="${OSM_AREA_APPROVAL_REF:-not-recorded}"
if [[ "$SOURCE_URL" == *cat > "$MANIFEST" <<EOF
format=tacresq-osm-area-extract-v1
created_at_utc=$CREATED_AT
source_file=$(basename "$SOURCE_PBF")
source_url=$SOURCE_URL
source_sha256=$SOURCE_SHA
boundary_file=$(basename "$AREA_POLYGON")
boundary_sha256=$POLYGON_SHA
area_approval_reference=$AREA_APPROVAL
extract_file=$OUTPUT_NAME
extract_sha256=$EXTRACT_SHA
strategy=complete_ways
license=Open Database License (ODbL); preserve attribution
EOF

echo "Created bounded OSM extract: $OUTPUT_PBF"
echo "Recorded source, boundary, approval reference, and checksums: $MANIFEST"
echo "Next: run ./prepare-graph.sh '$OUTPUT_PBF' with the pinned OSRM image."
\\n'* || "$SOURCE_URL" == *cat > "$MANIFEST" <<EOF
format=tacresq-osm-area-extract-v1
created_at_utc=$CREATED_AT
source_file=$(basename "$SOURCE_PBF")
source_url=$SOURCE_URL
source_sha256=$SOURCE_SHA
boundary_file=$(basename "$AREA_POLYGON")
boundary_sha256=$POLYGON_SHA
area_approval_reference=$AREA_APPROVAL
extract_file=$OUTPUT_NAME
extract_sha256=$EXTRACT_SHA
strategy=complete_ways
license=Open Database License (ODbL); preserve attribution
EOF

echo "Created bounded OSM extract: $OUTPUT_PBF"
echo "Recorded source, boundary, approval reference, and checksums: $MANIFEST"
echo "Next: run ./prepare-graph.sh '$OUTPUT_PBF' with the pinned OSRM image."
\\r'* ||
      "$AREA_APPROVAL" == *cat > "$MANIFEST" <<EOF
format=tacresq-osm-area-extract-v1
created_at_utc=$CREATED_AT
source_file=$(basename "$SOURCE_PBF")
source_url=$SOURCE_URL
source_sha256=$SOURCE_SHA
boundary_file=$(basename "$AREA_POLYGON")
boundary_sha256=$POLYGON_SHA
area_approval_reference=$AREA_APPROVAL
extract_file=$OUTPUT_NAME
extract_sha256=$EXTRACT_SHA
strategy=complete_ways
license=Open Database License (ODbL); preserve attribution
EOF

echo "Created bounded OSM extract: $OUTPUT_PBF"
echo "Recorded source, boundary, approval reference, and checksums: $MANIFEST"
echo "Next: run ./prepare-graph.sh '$OUTPUT_PBF' with the pinned OSRM image."
\\n'* || "$AREA_APPROVAL" == *cat > "$MANIFEST" <<EOF
format=tacresq-osm-area-extract-v1
created_at_utc=$CREATED_AT
source_file=$(basename "$SOURCE_PBF")
source_url=$SOURCE_URL
source_sha256=$SOURCE_SHA
boundary_file=$(basename "$AREA_POLYGON")
boundary_sha256=$POLYGON_SHA
area_approval_reference=$AREA_APPROVAL
extract_file=$OUTPUT_NAME
extract_sha256=$EXTRACT_SHA
strategy=complete_ways
license=Open Database License (ODbL); preserve attribution
EOF

echo "Created bounded OSM extract: $OUTPUT_PBF"
echo "Recorded source, boundary, approval reference, and checksums: $MANIFEST"
echo "Next: run ./prepare-graph.sh '$OUTPUT_PBF' with the pinned OSRM image."
\\r'* ]]; then
  echo "Source URL and approval reference must be single-line metadata values." >&2
  exit 2
fi

mv -- "$STAGED_PBF" "$OUTPUT_PBF"
cat > "$MANIFEST" <<EOF
format=tacresq-osm-area-extract-v1
created_at_utc=$CREATED_AT
source_file=$(basename "$SOURCE_PBF")
source_url=$SOURCE_URL
source_sha256=$SOURCE_SHA
boundary_file=$(basename "$AREA_POLYGON")
boundary_sha256=$POLYGON_SHA
area_approval_reference=$AREA_APPROVAL
extract_file=$OUTPUT_NAME
extract_sha256=$EXTRACT_SHA
strategy=complete_ways
license=Open Database License (ODbL); preserve attribution
EOF

echo "Created bounded OSM extract: $OUTPUT_PBF"
echo "Recorded source, boundary, approval reference, and checksums: $MANIFEST"
echo "Next: run ./prepare-graph.sh '$OUTPUT_PBF' with the pinned OSRM image."
