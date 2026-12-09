#!/usr/bin/env python3
"""Assign OSM landmark points to OSM-native Tacloban barangay relations.

Only OSM-derived boundaries and OSM refs are used here, keeping this output
within the ODbL component. Assignments are provisional and near-boundary,
duplicate-ref, or ambiguous cases require review.
"""
from __future__ import annotations

import argparse
import json
import math
import re
import sys
from collections import Counter
from pathlib import Path

JOIN_TOLERANCE = 1e-7


def same_point(a: tuple[float, float], b: tuple[float, float]) -> bool:
    return abs(a[0] - b[0]) <= JOIN_TOLERANCE and abs(a[1] - b[1]) <= JOIN_TOLERANCE


def stitch_rings(members: list[dict]) -> tuple[list[dict], int]:
    """Join ordered/reversed OSM way-member segments into closed rings."""
    segments = []
    incomplete = 0
    for member in members:
        role = member.get("role", "")
        if role not in ("outer", "inner"):
            continue
        if member.get("type") != "way":
            incomplete += 1
            continue
        geometry = member.get("geometry") or []
        coords = [(float(point["lon"]), float(point["lat"])) for point in geometry]
        if len(coords) < 2:
            incomplete += 1
            continue
        segments.append({"role": role, "coords": coords})

    rings = []
    while segments:
        first = segments.pop(0)
        role = first["role"]
        ring = list(first["coords"])
        guard = 0
        while not same_point(ring[0], ring[-1]) and segments:
            guard += 1
            if guard > 10000:
                incomplete += 1
                break
            end = ring[-1]
            match_index = None
            append_coords = None
            for index, segment in enumerate(segments):
                if segment["role"] != role:
                    continue
                coords = segment["coords"]
                if same_point(end, coords[0]):
                    match_index = index
                    append_coords = coords[1:]
                    break
                if same_point(end, coords[-1]):
                    match_index = index
                    append_coords = list(reversed(coords[:-1]))
                    break
            if match_index is None:
                incomplete += 1
                break
            ring.extend(append_coords)
            segments.pop(match_index)

        if same_point(ring[0], ring[-1]) and len(ring) >= 4:
            ring[-1] = ring[0]
            rings.append({"role": role, "coords": ring})
        else:
            incomplete += 1
    return rings, incomplete


def point_in_ring(lon: float, lat: float, ring: list[tuple[float, float]]) -> bool:
    inside = False
    for index in range(len(ring) - 1):
        x1, y1 = ring[index]
        x2, y2 = ring[index + 1]
        if (y1 > lat) != (y2 > lat):
            cross_lon = (x2 - x1) * (lat - y1) / (y2 - y1) + x1
            if lon < cross_lon:
                inside = not inside
    return inside


def point_segment_distance_m(
    lon: float,
    lat: float,
    a: tuple[float, float],
    b: tuple[float, float],
) -> float:
    lat_scale = 111_320.0
    lon_scale = 111_320.0 * math.cos(math.radians(lat))
    ax, ay = (a[0] - lon) * lon_scale, (a[1] - lat) * lat_scale
    bx, by = (b[0] - lon) * lon_scale, (b[1] - lat) * lat_scale
    dx, dy = bx - ax, by - ay
    denom = dx * dx + dy * dy
    if denom == 0:
        return math.hypot(ax, ay)
    t = max(0.0, min(1.0, -(ax * dx + ay * dy) / denom))
    return math.hypot(ax + t * dx, ay + t * dy)


def ring_distance_m(lon: float, lat: float, ring: list[tuple[float, float]]) -> float:
    return min(
        point_segment_distance_m(lon, lat, ring[index], ring[index + 1])
        for index in range(len(ring) - 1)
    )


def build_boundary(relation: dict) -> dict:
    tags = relation.get("tags") or {}
    members = relation.get("members") or []
    rings, incomplete = stitch_rings(members)
    outers = [ring["coords"] for ring in rings if ring["role"] == "outer"]
    inners = [ring["coords"] for ring in rings if ring["role"] == "inner"]
    polygons = []
    unassigned_holes = 0
    for outer in outers:
        holes = [hole for hole in inners if point_in_ring(hole[0][0], hole[0][1], outer)]
        polygons.append({"outer": outer, "holes": holes})
    for hole in inners:
        if not any(point_in_ring(hole[0][0], hole[0][1], outer) for outer in outers):
            unassigned_holes += 1
    incomplete += unassigned_holes
    return {
        "osm_relation_id": relation.get("id"),
        "name": tags.get("name"),
        "ref": tags.get("ref"),
        "admin_level": tags.get("admin_level"),
        "polygons": polygons,
        "incomplete_member_count": incomplete,
        "usable": bool(polygons) and incomplete == 0,
    }


def point_in_boundary(lon: float, lat: float, boundary: dict) -> tuple[bool, float]:
    """Return polygon membership and nearest relevant boundary distance in metres."""
    nearest = math.inf
    for polygon in boundary["polygons"]:
        outer = polygon["outer"]
        outer_distance = ring_distance_m(lon, lat, outer)
        nearest = min(nearest, outer_distance)
        inside_outer = outer_distance <= 0.5 or point_in_ring(lon, lat, outer)
        if not inside_outer:
            continue

        inside_hole = False
        for hole in polygon["holes"]:
            hole_distance = ring_distance_m(lon, lat, hole)
            nearest = min(nearest, hole_distance)
            if hole_distance <= 0.5 or point_in_ring(lon, lat, hole):
                inside_hole = True
                break
        if not inside_hole:
            return True, nearest
    return False, nearest


def normalize_ref(value: str | None) -> str | None:
    raw = str(value or "").strip()
    # Barangay refs are numeric PSGC-style identifiers. Do not silently turn
    # alphanumeric or overlong OSM refs into a different, apparently valid code.
    if not raw or not raw.isascii() or not raw.isdigit() or len(raw) > 10:
        return None
    return raw.zfill(10)


def assign_features(
    feature_collection: dict,
    boundary_response: dict,
    near_boundary_m: float = 30.0,
) -> tuple[dict, dict]:
    relations = [
        element for element in boundary_response.get("elements", [])
        if element.get("type") == "relation"
    ]
    boundaries = [build_boundary(relation) for relation in relations]
    usable = [boundary for boundary in boundaries if boundary["usable"]]
    ref_counts = Counter(
        normalize_ref(boundary.get("ref"))
        for boundary in boundaries
        if normalize_ref(boundary.get("ref"))
    )
    status_counts = Counter()
    reason_counts = Counter()
    assignments = Counter()
    output = json.loads(json.dumps(feature_collection))

    for feature in output.get("features", []):
        properties = feature.setdefault("properties", {})
        coordinates = (feature.get("geometry") or {}).get("coordinates")
        if (
            (feature.get("geometry") or {}).get("type") != "Point"
            or not isinstance(coordinates, list)
            or len(coordinates) < 2
        ):
            status, reason = "unassigned", "missing_point_geometry"
            properties.update({
                "osm_barangay_relation_id": None,
                "osm_barangay_name": None,
                "osm_barangay_ref": None,
                "osm_barangay_ref_candidate": None,
                "barangay_assignment_method": None,
                "barangay_assignment_status": status,
                "barangay_assignment_reason": reason,
                "barangay_boundary_distance_m": None,
            })
            status_counts[status] += 1
            reason_counts[reason] += 1
            continue

        lon, lat = float(coordinates[0]), float(coordinates[1])
        matches = []
        nearby_boundaries = []
        for boundary in usable:
            inside, boundary_distance = point_in_boundary(lon, lat, boundary)
            if inside:
                matches.append((boundary, boundary_distance))
            elif boundary_distance <= near_boundary_m:
                nearby_boundaries.append((boundary, boundary_distance))

        relation_id = None
        relation_name = None
        relation_ref = None
        assigned_ref = None
        distance = None
        method = "osm_relation_point_in_polygon"

        if len(matches) > 1:
            status, reason = "needs_review", "multiple_boundary_matches"
        elif len(matches) == 1:
            boundary, distance = matches[0]
            relation_id = boundary["osm_relation_id"]
            relation_name = boundary["name"]
            relation_ref = boundary["ref"]
            normalized_ref = normalize_ref(relation_ref)
            if not normalized_ref:
                status, reason = "needs_review", "missing_or_invalid_osm_ref"
            elif ref_counts[normalized_ref] > 1:
                status, reason = "needs_review", "duplicate_osm_ref"
            elif distance <= near_boundary_m:
                status, reason = "needs_review", "near_barangay_boundary"
            else:
                assigned_ref = normalized_ref
                status, reason = "provisional", "unique_osm_boundary_ref"
        elif nearby_boundaries:
            nearby_boundaries.sort(key=lambda item: item[1])
            boundary, distance = nearby_boundaries[0]
            relation_id = boundary["osm_relation_id"]
            relation_name = boundary["name"]
            relation_ref = boundary["ref"]
            method = "osm_relation_boundary_proximity"
            status = "needs_review"
            reason = (
                "multiple_nearby_boundaries"
                if len(nearby_boundaries) > 1
                else "near_barangay_boundary_outside"
            )
        else:
            status, reason = "unassigned", "no_complete_matching_osm_boundary"
            method = None

        properties.update({
            "osm_barangay_relation_id": relation_id,
            "osm_barangay_name": relation_name,
            "osm_barangay_ref": relation_ref,
            "osm_barangay_ref_candidate": assigned_ref,
            "barangay_assignment_method": method,
            "barangay_assignment_status": status,
            "barangay_assignment_reason": reason,
            "barangay_boundary_distance_m": round(distance, 1) if distance is not None else None,
        })
        status_counts[status] += 1
        reason_counts[reason] += 1
        if assigned_ref:
            assignments[assigned_ref] += 1

    report = {
        "candidate_feature_count": len(output.get("features", [])),
        "boundary_relation_count": len(relations),
        "usable_boundary_count": len(usable),
        "incomplete_boundary_count": len(boundaries) - len(usable),
        "duplicate_osm_ref_codes": sorted(
            code for code, count in ref_counts.items() if count > 1
        ),
        "assignment_status_counts": dict(sorted(status_counts.items())),
        "assignment_reason_counts": dict(sorted(reason_counts.items())),
        "provisional_assignments_by_osm_ref": dict(sorted(assignments.items())),
        "near_boundary_threshold_m": near_boundary_m,
        "license": "Open Database License (ODbL) 1.0",
        "attribution": "© OpenStreetMap contributors",
        "warning": (
            "Barangay assignments are provisional OSM-derived candidates. "
            "Near-boundary, duplicate-ref, ambiguous, or unassigned points require review."
        ),
    }
    return output, report


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--landmarks",
        type=Path,
        default=Path(__file__).with_name("generated") / "tacloban_landmarks.geojson",
    )
    parser.add_argument(
        "--boundaries",
        type=Path,
        default=Path(__file__).with_name("generated") / "osm_barangay_boundaries_raw.json",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=Path(__file__).with_name("generated") / "tacloban_landmarks_with_osm_barangay_candidates.geojson",
    )
    parser.add_argument(
        "--summary",
        type=Path,
        default=Path(__file__).with_name("generated") / "osm_barangay_assignment_summary.json",
    )
    parser.add_argument("--near-boundary-m", type=float, default=30.0)
    args = parser.parse_args()

    landmarks = json.loads(args.landmarks.read_text(encoding="utf-8"))
    boundaries = json.loads(args.boundaries.read_text(encoding="utf-8"))
    output, report = assign_features(landmarks, boundaries, args.near_boundary_m)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.summary.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False) + "\n", encoding="utf-8")
    args.summary.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
