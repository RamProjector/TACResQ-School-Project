#!/usr/bin/env python3
"""Fetch OSM-native barangay boundary candidates for Tacloban.

This intentionally keeps boundary records separate from the PSGC registry and
from the landmark candidate database until each relation/ref is validated.
"""
from __future__ import annotations

import argparse
import json
import sys
from collections import Counter
from pathlib import Path

from build_tacloban_landmarks import DEFAULT_ENDPOINTS, fetch


def summarize(response: dict) -> dict:
    elements = response.get("elements") or []
    by_type = Counter(element.get("type", "unknown") for element in elements)
    relations = [element for element in elements if element.get("type") == "relation"]
    named_relations = []
    for element in relations:
        members = element.get("members") or []
        member_types = Counter(member.get("type", "unknown") for member in members)
        named_relations.append({
            "osm_relation_id": element.get("id"),
            "name": (element.get("tags") or {}).get("name"),
            "ref": (element.get("tags") or {}).get("ref"),
            "admin_level": (element.get("tags") or {}).get("admin_level"),
            "admin_type_PH": (element.get("tags") or {}).get("admin_type:PH"),
            "boundary": (element.get("tags") or {}).get("boundary"),
            "member_count": len(members),
            "member_type_counts": dict(sorted(member_types.items())),
            "geometry_member_count": sum(bool(member.get("geometry")) for member in members),
            "outer_way_member_count": sum(
                member.get("type") == "way" and member.get("role") == "outer"
                for member in members
            ),
            "inner_way_member_count": sum(
                member.get("type") == "way" and member.get("role") == "inner"
                for member in members
            ),
        })
    return {
        "raw_element_count": len(elements),
        "element_type_counts": dict(sorted(by_type.items())),
        "relation_count": len(relations),
        "named_relation_count": sum(bool(item["name"]) for item in named_relations),
        "relations": sorted(named_relations, key=lambda item: (item["name"] or "").casefold()),
        "boundary_vintage": (response.get("osm3s") or {}).get("timestamp_osm_base"),
        "warning": "OSM boundary candidates are contributor-mapped and are not proof of official or complete barangay boundaries.",
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--query",
        type=Path,
        default=Path(__file__).with_name("tacloban_barangay_boundaries.overpassql"),
    )
    parser.add_argument(
        "--output-dir",
        type=Path,
        default=Path(__file__).with_name("generated"),
    )
    parser.add_argument("--timeout", type=int, default=180)
    parser.add_argument("--attempts", type=int, default=1)
    args = parser.parse_args()

    query = args.query.read_text(encoding="utf-8")
    args.output_dir.mkdir(parents=True, exist_ok=True)
    manifest_path = args.output_dir / "dataset_manifest.json"
    endpoints = list(DEFAULT_ENDPOINTS)
    if manifest_path.exists():
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        successful_endpoint = manifest.get("endpoint")
        if successful_endpoint:
            endpoints = [successful_endpoint] + [
                endpoint for endpoint in endpoints if endpoint != successful_endpoint
            ]

    response, used_endpoint = fetch(endpoints, query, args.timeout, args.attempts)
    summary = summarize(response)
    summary.update({
        "source": "OpenStreetMap contributors",
        "source_area": {"name": "Tacloban City", "osm_area_id": 3605154028, "osm_relation_id": 5154028},
        "endpoint": used_endpoint,
        "license": "Open Database License (ODbL) 1.0",
        "attribution": "© OpenStreetMap contributors",
    })
    (args.output_dir / "osm_barangay_boundaries_raw.json").write_text(
        json.dumps(response, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    (args.output_dir / "osm_barangay_boundary_summary.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
