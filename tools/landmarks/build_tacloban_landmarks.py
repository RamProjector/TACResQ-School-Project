#!/usr/bin/env python3
"""Fetch and normalize OSM landmark candidates for Tacloban City.

Uses only the Python standard library. Results are candidates, not proof that a
facility is open, operational, officially designated, or emergency-capable.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter, defaultdict
from datetime import datetime, timezone
from pathlib import Path

DEFAULT_ENDPOINTS = [
    "https://lz4.overpass-api.de/api/interpreter",
    "https://z.overpass-api.de/api/interpreter",
    "https://ovp.dresel.systems/api-as/interpreter",
    "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
    "https://overpass-api.de/api/interpreter",
]
ATTRIBUTION = "© OpenStreetMap contributors"
LICENSE = "Open Database License (ODbL) 1.0"


def category(tags: dict) -> str:
    amenity = tags.get("amenity", "")
    healthcare = tags.get("healthcare", "")
    emergency = tags.get("emergency", "")
    tourism = tags.get("tourism", "")
    historic = tags.get("historic", "")
    leisure = tags.get("leisure", "")
    office = tags.get("office", "")
    building = tags.get("building", "")
    public_transport = tags.get("public_transport", "")

    evacuation_center = tags.get("evacuation_center", "").strip().casefold()
    social_facility_for = re.split(
        r"[;,]\s*", tags.get("social_facility:for", "").casefold()
    )
    if (
        tags.get("emergency:social_facility") == "shelter"
        or any(value in ("displaced", "displaced_people") for value in social_facility_for)
        or evacuation_center not in ("", "no", "false", "0")
    ):
        return "evacuation_shelter_candidate"
    if tags.get("social_facility") == "shelter":
        return "shelter_candidate"
    if tags.get("government") == "emergency":
        return "emergency_response_office"
    bridge_name = tags.get("bridge:name", "")
    display_name = bridge_name or tags.get("name", "") or tags.get("name:en", "") or tags.get("official_name", "")
    if tags.get("man_made") == "bridge" or bridge_name or (
        "bridge" in tags and re.search(r"\b(bridge|viaduct|flyover)\b", display_name, re.IGNORECASE)
    ):
        return "bridge"

    mapping = {
        "hospital": "hospital", "clinic": "clinic", "doctors": "clinic",
        "dentist": "clinic", "pharmacy": "pharmacy",
        "police": "police_station", "fire_station": "fire_station",
        "school": "school", "college": "school", "university": "school",
        "townhall": "government_office", "community_centre": "community_facility",
        "place_of_worship": "place_of_worship", "marketplace": "market",
        "bus_station": "transport_terminal", "ferry_terminal": "transport_terminal",
    }
    if amenity in mapping:
        return mapping[amenity]
    if emergency == "disaster_response":
        return "emergency_response_station"
    if tags.get("highway") == "emergency_access_point" or emergency in (
        "ambulance_station", "fire_service", "assembly_point",
        "disaster_help_point", "access_point",
    ):
        return "emergency_facility"
    if healthcare:
        return "health_facility"
    if emergency:
        return "emergency_facility"
    if public_transport == "platform" or tags.get("highway") == "bus_stop":
        return "transport_stop"
    if public_transport == "station":
        return "transport_terminal"
    if tourism:
        return "tourist_attraction"
    if historic:
        return "historic_landmark"
    if leisure:
        return "park_or_recreation"
    if office in ("government", "administrative") or building in ("civic", "government", "public"):
        return "government_office"
    return "other_public_place"


def feature_for(element: dict) -> dict | None:
    tags = element.get("tags") or {}
    name = tags.get("bridge:name") or tags.get("name") or tags.get("name:en") or tags.get("official_name")
    if not name:
        return None
    if element.get("type") == "node":
        lat, lon = element.get("lat"), element.get("lon")
    else:
        center = element.get("center") or {}
        lat, lon = center.get("lat"), center.get("lon")
    if (
        isinstance(lat, bool)
        or isinstance(lon, bool)
        or not isinstance(lat, (int, float))
        or not isinstance(lon, (int, float))
        or not math.isfinite(lat)
        or not math.isfinite(lon)
        or not -90 <= lat <= 90
        or not -180 <= lon <= 180
    ):
        return None
    osm_type, osm_id = element.get("type"), element.get("id")
    if osm_type not in ("node", "way", "relation") or not isinstance(osm_id, int):
        return None
    aliases = sorted({
        value.strip()
        for key, value in tags.items()
        if key in ("alt_name", "short_name", "loc_name", "old_name")
        for value in re.split(r"\s*;\s*", value)
        if value.strip()
    })
    address_keys = (
        "addr:housenumber", "addr:street", "addr:suburb",
        "addr:city_district", "addr:city", "addr:postcode",
    )
    address = {key.removeprefix("addr:"): tags[key] for key in address_keys if tags.get(key)}
    properties = {
        "source": "OpenStreetMap",
        "source_id": f"{osm_type}/{osm_id}",
        "map_role": "gps_map_reference",
        "name": name.strip(),
        "aliases": aliases,
        "category": category(tags),
        "verification_status": "unverified",
        "operational_status": "unknown",
        "review_required": True,
        "osm_type": osm_type,
        "osm_id": osm_id,
        "tags": tags,
        "attribution": ATTRIBUTION,
        "license": LICENSE,
    }
    if address:
        properties["address_candidate"] = address
    if properties["category"] == "evacuation_shelter_candidate":
        properties["official_designation_status"] = "unknown"
    return {
        "type": "Feature",
        "id": f"osm:{osm_type}/{osm_id}",
        "geometry": {"type": "Point", "coordinates": [lon, lat]},
        "properties": properties,
    }


def fetch(endpoints: list[str], query: str, timeout: int, attempts: int) -> tuple[dict, str]:
    body = urllib.parse.urlencode({"data": query}).encode()
    errors = []
    for endpoint in endpoints:
        request = urllib.request.Request(
            endpoint, data=body,
            headers={
                "User-Agent": "TACResQ-LandmarkDataset/1.0 (https://github.com/RamProjector/TACResQ-School-Project)",
                "Accept": "application/json",
            },
            method="POST",
        )
        for attempt in range(attempts):
            try:
                with urllib.request.urlopen(request, timeout=timeout) as response:
                    payload = response.read()
                try:
                    parsed = json.loads(payload)
                except json.JSONDecodeError as exc:
                    preview = payload[:200].decode("utf-8", errors="replace")
                    raise ValueError(f"non-JSON response ({exc}): {preview!r}") from exc
                if "elements" not in parsed:
                    raise ValueError("Overpass response has no elements array")
                return parsed, endpoint
            except urllib.error.HTTPError as exc:
                detail = exc.read(300).decode("utf-8", errors="replace")
                errors.append(
                    f"{endpoint} attempt {attempt + 1}/{attempts}: HTTP {exc.code} {exc.reason}: {detail}"
                )
                if attempt + 1 < attempts:
                    time.sleep(2 ** attempt)
            except (urllib.error.URLError, TimeoutError, ValueError) as exc:
                errors.append(f"{endpoint} attempt {attempt + 1}/{attempts}: {exc}")
                if attempt + 1 < attempts:
                    time.sleep(2 ** attempt)
    detail = "; ".join(errors[-6:])
    raise RuntimeError(f"All Overpass endpoints failed: {detail}")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--query", type=Path, default=Path(__file__).with_name("tacloban_landmarks.overpassql"))
    parser.add_argument("--output-dir", type=Path, default=Path(__file__).with_name("generated"))
    parser.add_argument("--endpoint", action="append", help="Overpass endpoint; repeat to set fallback order (defaults to public mirrors)")
    parser.add_argument("--timeout", type=int, default=180)
    parser.add_argument("--attempts", type=int, default=3)
    args = parser.parse_args()

    query = args.query.read_text(encoding="utf-8")
    endpoints = args.endpoint or DEFAULT_ENDPOINTS
    response, used_endpoint = fetch(endpoints, query, args.timeout, args.attempts)
    elements = response["elements"]
    features = []
    skipped = Counter()
    seen = set()
    duplicate_names = defaultdict(list)

    for element in elements:
        feature = feature_for(element)
        if feature is None:
            skipped["missing_name_or_point_geometry"] += 1
            continue
        key = feature["id"]
        if key in seen:
            skipped["duplicate_osm_element"] += 1
            continue
        seen.add(key)
        features.append(feature)
        props = feature["properties"]
        norm = re.sub(r"[^a-z0-9]+", " ", props["name"].casefold()).strip()
        duplicate_names[norm].append({
            "id": feature["id"],
            "name": props["name"],
            "coordinates": feature["geometry"]["coordinates"],
            "category": props["category"],
        })

    features.sort(key=lambda f: (f["properties"]["category"], f["properties"]["name"].casefold(), f["id"]))
    args.output_dir.mkdir(parents=True, exist_ok=True)
    collection = {
        "type": "FeatureCollection",
        "name": "TACResQ Tacloban City landmark candidates",
        "attribution": ATTRIBUTION,
        "license": LICENSE,
        "features": features,
    }
    (args.output_dir / "tacloban_landmarks.geojson").write_text(
        json.dumps(collection, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    (args.output_dir / "overpass_raw.json").write_text(
        json.dumps(response, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    duplicate_report = {
        name: records for name, records in duplicate_names.items()
        if name and len(records) > 1
    }
    (args.output_dir / "possible_name_duplicates.json").write_text(
        json.dumps(duplicate_report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )

    counts = Counter(f["properties"]["category"] for f in features)
    manifest = {
        "dataset": "TACResQ Tacloban City landmark candidates",
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "source": "OpenStreetMap contributors",
        "source_area": {"name": "Tacloban City", "osm_area_id": 3605154028, "osm_relation_id": 5154028},
        "endpoint": used_endpoint,
        "endpoints_configured": endpoints,
        "osm_base_timestamp": (response.get("osm3s") or {}).get("timestamp_osm_base"),
        "query_file": args.query.name,
        "query_sha256": hashlib.sha256(query.encode()).hexdigest(),
        "license": LICENSE,
        "attribution": ATTRIBUTION,
        "raw_element_count": len(elements),
        "feature_count": len(features),
        "category_counts": dict(sorted(counts.items())),
        "skipped": dict(skipped),
        "possible_duplicate_name_groups": len(duplicate_report),
        "verification_policy": "All imported records start unverified; verify against authoritative records before treating as operational facilities.",
        "evacuation_shelter_policy": "Shelter tags are candidate evidence only; verify official LGU designation and current availability separately.",
    }
    (args.output_dir / "dataset_manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(json.dumps(manifest, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
