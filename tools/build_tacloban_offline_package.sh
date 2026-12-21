#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK_ROOT="${RUNNER_TEMP:-/tmp}/tacresq-offline-map-build"
DATA_DIR="$WORK_ROOT/data"
DIST_DIR="$WORK_ROOT/dist"
MAP_DIR="$WORK_ROOT/map-package"
BASEMAPS_DIR="$WORK_ROOT/basemaps"
ASSETS_DIR="$WORK_ROOT/basemaps-assets"
STYLE_DIR="$WORK_ROOT/style"

PACKAGE_VERSION="${PACKAGE_VERSION:-$(date -u +'%Y.%m.%d').${GITHUB_RUN_NUMBER:-1}}"
OSM_SNAPSHOT="${OSM_SNAPSHOT:-$(date -u +'%Y-%m-%dT%H:%M:%SZ')}"
GEOFABRIK_URL="https://download.geofabrik.de/asia/philippines-latest.osm.pbf"
VALHALLA_IMAGE="ghcr.io/valhalla/valhalla:3.9.2"
PROTOMAPS_BASEMAPS_COMMIT="42ffaaa4a85a41bfcb23e43cc0f5b492a5eca123"
PROTOMAPS_ASSETS_COMMIT="028c18f713baecad011301ff7a69acc39bcc2ae7"
PROTOMAPS_STYLE_VERSION="5.7.2"
PMTILES_VERSION="1.31.2"
REGION_BOUNDS="124.8,11.1,125.2,11.4"

for command in curl git osmium docker mvn npm node zip pmtiles python3 jq; do
  command -v "$command" >/dev/null 2>&1 || {
    echo "Required build command is missing: $command" >&2
    exit 1
  }
done

rm -rf "$WORK_ROOT"
mkdir -p "$DATA_DIR" "$DIST_DIR" "$MAP_DIR" "$STYLE_DIR"

echo "Downloading the current Geofabrik Philippines OSM extract..."
# Prefer the current country extract; use the current Eastern Visayas admin extract if Geofabrik is unreachable.
OSM_PBF_PATH="$DATA_DIR/philippines-latest.osm.pbf"
OSM_DOWNLOAD_HEADERS="$DATA_DIR/osm-source.headers"
OSM_SOURCE_NAME="Geofabrik Philippines"
OSM_SOURCE_URL="$GEOFABRIK_URL"
if ! curl -fL --retry 5 --retry-all-errors --retry-delay 10 --retry-max-time 300 \
  --connect-timeout 60 --max-time 1800 -D "$OSM_DOWNLOAD_HEADERS" \
  "$GEOFABRIK_URL" -o "$OSM_PBF_PATH.part"; then
  rm -f "$OSM_PBF_PATH.part" "$OSM_DOWNLOAD_HEADERS"
  OSM_SOURCE_URL="https://osm.download.movisda.io/admin/PH-08-latest.osm.pbf"
  OSM_SOURCE_NAME="Movisda Eastern Visayas (PH-08)"
  echo "Geofabrik is unavailable; retrying with the Eastern Visayas OSM extract."
  curl -fL --retry 5 --retry-all-errors --retry-delay 10 --retry-max-time 300 \
    --connect-timeout 60 --max-time 1800 -D "$OSM_DOWNLOAD_HEADERS" \
    "$OSM_SOURCE_URL" -o "$OSM_PBF_PATH.part"
fi
mv "$OSM_PBF_PATH.part" "$OSM_PBF_PATH"

# Prefer the replication timestamp embedded in the PBF, then its HTTP Last-Modified header.
OSM_SOURCE_SNAPSHOT="$(osmium fileinfo -g header.option.osmosis_replication_timestamp "$OSM_PBF_PATH" 2>/dev/null || true)"
if [[ -z "$OSM_SOURCE_SNAPSHOT" ]]; then
  OSM_LAST_MODIFIED="$(grep -i '^Last-Modified:' "$OSM_DOWNLOAD_HEADERS" | tail -n 1 | cut -d: -f2- | sed 's/^[[:space:]]*//' | tr -d '\r')"
  if [[ -n "$OSM_LAST_MODIFIED" ]]; then
    OSM_SOURCE_SNAPSHOT="$(date -u -d "$OSM_LAST_MODIFIED" '+%Y-%m-%dT%H:%M:%SZ' 2>/dev/null || true)"
  fi
fi
if [[ -n "$OSM_SOURCE_SNAPSHOT" ]]; then
  OSM_SNAPSHOT="$OSM_SOURCE_SNAPSHOT"
fi
echo "OSM source: $OSM_SOURCE_NAME"
echo "OSM snapshot: $OSM_SNAPSHOT"
OSM_PBF_SHA256="$(sha256sum "$OSM_PBF_PATH" | awk '{print $1}')"
echo "Extracting the initial TACRU offline coverage rectangle: $REGION_BOUNDS"
osmium extract \
  --bbox="$REGION_BOUNDS" \
  --strategy=complete_ways \
  --output="$DATA_DIR/tacloban.osm.pbf" \
  "$DATA_DIR/philippines-latest.osm.pbf"

echo "Building the Protomaps vector basemap from the same OSM extract..."
git clone --filter=blob:none https://github.com/protomaps/basemaps.git "$BASEMAPS_DIR"
git -C "$BASEMAPS_DIR" checkout "$PROTOMAPS_BASEMAPS_COMMIT"
mkdir -p "$BASEMAPS_DIR/tiles/data/sources"
cp "$DATA_DIR/tacloban.osm.pbf" "$BASEMAPS_DIR/tiles/data/sources/tacloban.osm.pbf"
# Maven Central can return sustained HTTP 429 responses on hosted runners.
# Use Google's synchronized Central mirror for this build without changing the
# pinned upstream Protomaps source or its dependency versions.
MAVEN_SETTINGS="$WORK_ROOT/maven-settings.xml"
cat > "$MAVEN_SETTINGS" <<'SETTINGS'
<settings xmlns="http://maven.apache.org/SETTINGS/1.2.0"
          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
          xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.2.0 https://maven.apache.org/xsd/settings-1.2.0.xsd">
  <mirrors>
    <mirror>
      <id>google-maven-central-apac</id>
      <name>Google Cloud Storage Maven Central mirror (Asia Pacific)</name>
      <url>https://maven-central-asia.storage-download.googleapis.com/maven2/</url>
      <mirrorOf>central</mirrorOf>
    </mirror>
  </mirrors>
</settings>
SETTINGS

(
  cd "$BASEMAPS_DIR/tiles"
  maven_attempt=1
  until mvn --settings "$MAVEN_SETTINGS" -q -DskipTests -Dmaven.wagon.http.retryHandler.count=5 clean package; do
    if [[ "$maven_attempt" -ge 5 ]]; then
      echo "Pinned Protomaps Maven build failed after five bounded attempts." >&2
      exit 1
    fi
    retry_delay=$((maven_attempt * 15))
    echo "Maven dependency resolution failed; retrying in ${retry_delay}s (attempt $((maven_attempt + 1))/5)."
    sleep "$retry_delay"
    maven_attempt=$((maven_attempt + 1))
  done
  JAR="$(find target -maxdepth 1 -type f -name '*-with-deps.jar' -print -quit)"
  if [[ -z "$JAR" ]]; then
    echo "Pinned Protomaps basemap build did not produce its executable JAR." >&2
    exit 1
  fi
  java -Xmx4g -jar "$JAR" \
    --clip="$ROOT/tools/regions/tacloban.geojson" \
    --area=tacloban \
    --download \
    --output="$DIST_DIR/tacloban.pmtiles" \
    --minzoom=3 \
    --maxzoom=15
  # The clipped Tacloban extract starts at z3; keep its header and packaged style aligned.
  # The package builder reads the same range from the style; PMTiles verify checks the archive header.
)

echo "Verifying the PMTiles archive..."
pmtiles verify "$DIST_DIR/tacloban.pmtiles"

echo "Generating a local-only Protomaps style and packaging licensed assets..."
npm install --prefix "$STYLE_DIR" --no-audit --no-fund "@protomaps/basemaps@$PROTOMAPS_STYLE_VERSION"
(
  cd "$STYLE_DIR"
  node --input-type=module - "$MAP_DIR/style.json" <<'NODE'
import { writeFileSync } from "node:fs";
import { layers, namedFlavor } from "@protomaps/basemaps";

const style = {
  version: 8,
  glyphs: "file://__TACRESQ_PACKAGE_DIR__/fonts/{fontstack}/{range}.pbf",
  sprite: "file://__TACRESQ_PACKAGE_DIR__/sprites/v4/light",
  sources: {
    protomaps: {
      type: "vector",
      url: "pmtiles://file://__TACRESQ_PMTILES_FILE__",
      attribution: "© OpenStreetMap contributors · ODbL 1.0",
      minzoom: 3,
      maxzoom: 15
    }
  },
  layers: layers("protomaps", namedFlavor("light"), { lang: "en" })
};
writeFileSync(process.argv[2], JSON.stringify(style, null, 2) + "\n");
NODE
)

git clone --filter=blob:none https://github.com/protomaps/basemaps-assets.git "$ASSETS_DIR"
git -C "$ASSETS_DIR" checkout "$PROTOMAPS_ASSETS_COMMIT"
mkdir -p "$MAP_DIR/fonts" "$MAP_DIR/sprites/v4" "$MAP_DIR/LICENSES"
cp -a "$ASSETS_DIR/fonts/." "$MAP_DIR/fonts/"
cp "$ASSETS_DIR/sprites/v4/light.json" "$MAP_DIR/sprites/v4/"
cp "$ASSETS_DIR/sprites/v4/light.png" "$MAP_DIR/sprites/v4/"
cp "$ASSETS_DIR/sprites/v4/light@2x.json" "$MAP_DIR/sprites/v4/"
cp "$ASSETS_DIR/sprites/v4/light@2x.png" "$MAP_DIR/sprites/v4/"
cp "$ASSETS_DIR/fonts/OFL.txt" "$MAP_DIR/LICENSES/OFL.txt"
cp "$ASSETS_DIR/scripts/LICENSE.md" "$MAP_DIR/LICENSES/Protomaps-Basemaps-Assets.md"
cat > "$MAP_DIR/LICENSES/ODbL.txt" <<'LICENSE'
OpenStreetMap data © OpenStreetMap contributors.
The data is licensed under the Open Database License (ODbL) 1.0.
Full license text: https://opendatacommons.org/licenses/odbl/1-0/
Attribution and share-alike obligations apply to this derived database.
LICENSE
cp "$DIST_DIR/tacloban.pmtiles" "$MAP_DIR/tacloban.pmtiles"

echo "Building the Valhalla 3.9.2 graph to match TACResQ's Valhalla Mobile 0.6.6 runtime..."
docker pull "$VALHALLA_IMAGE"
mkdir -p "$WORK_ROOT/valhalla_tiles"
docker run --rm \
  -v "$WORK_ROOT:/work" \
  -w /work \
  --entrypoint /bin/bash \
  "$VALHALLA_IMAGE" \
  -lc '
    set -euo pipefail
    mkdir -p /work/valhalla_tiles
    valhalla_build_config \
      --mjolnir-tile-dir /work/valhalla_tiles \
      --mjolnir-tile-extract /work/dist/valhalla_tiles.tar \
      --mjolnir-timezone /work/valhalla_tiles/timezones.sqlite \
      --mjolnir-admin /work/valhalla_tiles/admins.sqlite \
      > /work/valhalla.json
    valhalla_build_timezones > /work/valhalla_tiles/timezones.sqlite
    valhalla_build_admins -c /work/valhalla.json /work/data/philippines-latest.osm.pbf
    valhalla_build_tiles -c /work/valhalla.json /work/data/tacloban.osm.pbf
    valhalla_build_extract -c /work/valhalla.json -v
  '

# Valhalla runs as root in its container and may leave mounted graph/output files
# owned by root. Restore runner ownership before host-side packaging and validation.
sudo chown -R "$(id -u):$(id -g)" "$WORK_ROOT/valhalla_tiles"
sudo chown "$(id -u):$(id -g)" "$DIST_DIR" "$DIST_DIR/valhalla_tiles.tar"

echo "Smoke-testing a synthetic Tacloban-to-Palo route against the built graph..."
docker run --rm \
  -v "$WORK_ROOT:/work" \
  -w /work \
  --entrypoint /bin/bash \
  "$VALHALLA_IMAGE" \
  -lc '
    set -euo pipefail
    valhalla_service /work/valhalla.json route \
      '\''{"locations":[{"lat":11.2443,"lon":125.0030,"type":"break"},{"lat":11.1575,"lon":124.9925,"type":"break"}],"costing":"auto","units":"kilometers"}'\'' \
      > /work/dist/route-smoke.json 2> /work/dist/route-smoke.log
  '

# Validate the response on the GitHub runner, not inside the minimal Valhalla image.
python3 - "$WORK_ROOT/dist/route-smoke.json" <<'PY'
import json
import sys
from pathlib import Path

route = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
trip = route.get("trip") or {}
legs = trip.get("legs") or []
if trip.get("status") != 0 or not legs:
    raise SystemExit("Valhalla route smoke test returned no successful route")
PY

# Package the map after the Valhalla containers have finished using the shared
# WORK_ROOT bind mount. This keeps the validated map ZIP from being affected by
# container-side filesystem operations in the build workspace.
(
  cd "$MAP_DIR"
  zip -qr -9 "$DIST_DIR/tacloban-map.zip" .
)
test -s "$DIST_DIR/tacloban-map.zip"
unzip -tq "$DIST_DIR/tacloban-map.zip"

mkdir -p "$WORK_ROOT/support"
cp "$WORK_ROOT/valhalla_tiles/admins.sqlite" "$WORK_ROOT/support/admin.sqlite"
cp "$WORK_ROOT/valhalla_tiles/timezones.sqlite" "$WORK_ROOT/support/tz_world.sqlite"
(
  cd "$WORK_ROOT/support"
  zip -q -9 "$DIST_DIR/valhalla-support.zip" admin.sqlite tz_world.sqlite
)

python3 - "$DIST_DIR/build-metadata.json" "$OSM_PBF_SHA256" "$OSM_SOURCE_NAME" "$OSM_SOURCE_URL" "$OSM_SNAPSHOT" <<'PY'
import json
import sys
from pathlib import Path

output = Path(sys.argv[1])
pbf_sha, source_name, source_url, source_snapshot = sys.argv[2:]
metadata = {
    "valhalla_engine": "3.9.2",
    "valhalla_mobile": "0.6.6",
    "protomaps_basemaps_commit": "42ffaaa4a85a41bfcb23e43cc0f5b492a5eca123",
    "protomaps_assets_commit": "028c18f713baecad011301ff7a69acc39bcc2ae7",
    "protomaps_style_package": "5.7.2",
    "pmtiles_cli": "1.31.2",
    "osm_source_name": source_name,
    "osm_source_url": source_url,
    "osm_source_pbf_sha256": pbf_sha,
    "osm_source_snapshot": source_snapshot,
    "region_bounds": "124.8,11.1,125.2,11.4",
}
output.write_text(json.dumps(metadata, indent=2, sort_keys=True) + "\n", encoding="utf-8")
PY

python3 "$ROOT/tools/build_offline_map_package.py" \
  --dist-dir "$DIST_DIR" \
  --version "$PACKAGE_VERSION" \
  --osm-snapshot "$OSM_SNAPSHOT" \
  --region-geojson "$ROOT/tools/regions/tacloban.geojson" \
  --build-metadata "$DIST_DIR/build-metadata.json"

mkdir -p "$ROOT/dist/tacresq-offline-map"
cp "$DIST_DIR/tacloban-map.zip" "$ROOT/dist/tacresq-offline-map/"
cp "$DIST_DIR/valhalla_tiles.tar" "$ROOT/dist/tacresq-offline-map/"
cp "$DIST_DIR/valhalla-support.zip" "$ROOT/dist/tacresq-offline-map/"
cp "$DIST_DIR"/valhalla-support.zip.part* "$ROOT/dist/tacresq-offline-map/"
cp "$DIST_DIR/manifest.json" "$ROOT/dist/tacresq-offline-map/"
cp "$DIST_DIR/build-metadata.json" "$ROOT/dist/tacresq-offline-map/"

echo "Tacloban offline map and Valhalla package built and validated."
