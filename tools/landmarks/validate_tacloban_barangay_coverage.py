#!/usr/bin/env python3
"""Compare OSM barangay relation refs with the separate PSGC registry.

This emits a coverage report only. It deliberately does not join OSM landmarks
to CC BY 3.0 IGO boundary polygons or assign barangay codes to point features.
"""
from __future__ import annotations

import argparse
import csv
import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path


def normalize_code(value: str | None) -> str | None:
    raw = str(value or "").strip()
    # PSGC identifiers are numeric. Reject malformed values instead of
    # stripping letters/punctuation and accidentally matching another code.
    if not raw or not raw.isascii() or not raw.isdigit() or len(raw) > 10:
        return None
    return raw.zfill(10)


def normalize_name(value: str | None) -> str:
    text = (value or "").casefold().strip()
    text = re.sub(r"^(barangay|brgy\.?)\s+", "", text)
    text = re.sub(r"\bsto\.?(?=\s|$)", "santo", text)
    text = re.sub(r"\bsta\.?(?=\s|$)", "santa", text)
    return re.sub(r"[^a-z0-9]+", " ", text).strip()


def _single_name_compatible(candidate_name: str | None, osm_name: str | None) -> bool:
    candidate_text = (candidate_name or "").casefold().strip()
    osm_text = (osm_name or "").casefold().strip()
    candidate_text = re.sub(r"^(barangay|brgy\.?)\s+", "", candidate_text)
    osm_text = re.sub(r"^(barangay|brgy\.?)\s+", "", osm_text)
    number_pattern = r"^(\d+(?:-[a-z])?)(?:\s|$)"
    candidate_number = re.match(number_pattern, candidate_text)
    if candidate_number:
        osm_number = re.match(number_pattern, osm_text)
        return bool(osm_number and osm_number.group(1) == candidate_number.group(1))

    candidate_tokens = normalize_name(candidate_name).split()
    osm_tokens = normalize_name(osm_name).split()
    if not candidate_tokens or not osm_tokens:
        return False
    return any(
        osm_tokens[index:index + len(candidate_tokens)] == candidate_tokens
        for index in range(len(osm_tokens) - len(candidate_tokens) + 1)
    )


def names_compatible(
    registry_name: str | None,
    osm_name: str | None,
    aliases: list[str] | None = None,
) -> bool:
    """Compare the official name and sourced aliases without fuzzy guessing."""
    return any(
        _single_name_compatible(candidate, osm_name)
        for candidate in [registry_name, *(aliases or [])]
    )


def validate_coverage(
    registry_rows: list[dict],
    boundary_summary: dict,
    alias_rows: list[dict] | None = None,
) -> dict:
    registry_by_code = {
        normalize_code(row.get("psgc_code")): row
        for row in registry_rows
        if normalize_code(row.get("psgc_code"))
    }
    relations = boundary_summary.get("relations") or []
    relation_codes = [
        normalize_code(relation.get("ref"))
        for relation in relations
    ]
    valid_codes = [code for code in relation_codes if code]
    code_counts = Counter(valid_codes)
    boundary_codes = set(valid_codes)
    registry_codes = set(registry_by_code)
    aliases_by_code: dict[str, list[str]] = defaultdict(list)
    for row in alias_rows or []:
        code = normalize_code(row.get("psgc_code"))
        alias = (row.get("alias") or "").strip()
        if code and alias:
            aliases_by_code[code].append(alias)
    name_mismatches = []
    for relation in relations:
        code = normalize_code(relation.get("ref"))
        if not code or code not in registry_by_code:
            continue
        registry_name = registry_by_code[code].get("barangay_name", "")
        osm_name = relation.get("name", "")
        if not names_compatible(registry_name, osm_name, aliases_by_code.get(code)):
            name_mismatches.append({
                "psgc_code": code,
                "registry_name": registry_name,
                "osm_name": osm_name,
                "osm_relation_id": relation.get("osm_relation_id"),
            })
    name_comparison_count = sum(
        bool(normalize_code(relation.get("ref")))
        and normalize_code(relation.get("ref")) in registry_by_code
        for relation in relations
    )
    name_mismatch_count = len(name_mismatches)
    complete_code_coverage = (
        len(registry_codes) == len(boundary_codes)
        and not (registry_codes - boundary_codes)
        and not (boundary_codes - registry_codes)
        and not any(count > 1 for count in code_counts.values())
        and not any(not code for code in relation_codes)
    )
    return {
        "registry_barangay_count": len(registry_codes),
        "osm_boundary_relation_count": len(relations),
        "relations_with_ref_count": len(valid_codes),
        "unique_osm_ref_count": len(boundary_codes),
        "matched_psgc_code_count": len(registry_codes & boundary_codes),
        "missing_registry_codes": sorted(registry_codes - boundary_codes),
        "unexpected_osm_ref_codes": sorted(boundary_codes - registry_codes),
        "duplicate_osm_ref_codes": sorted(code for code, count in code_counts.items() if count > 1),
        "relations_missing_ref": [
            {
                "osm_relation_id": relation.get("osm_relation_id"),
                "osm_name": relation.get("name"),
            }
            for relation, code in zip(relations, relation_codes)
            if not code
        ],
        "name_match_count": name_comparison_count - name_mismatch_count,
        "name_mismatch_count": name_mismatch_count,
        "name_mismatches": name_mismatches,
        "complete_code_coverage": complete_code_coverage,
        "complete_identity_coverage": complete_code_coverage and name_mismatch_count == 0,
        "warning": (
            "This is an OSM relation-ref coverage check, not proof that boundaries "
            "are legally authoritative or that point-to-barangay assignments are safe."
        ),
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--registry",
        type=Path,
        default=Path(__file__).with_name("tacloban_barangays.csv"),
    )
    parser.add_argument(
        "--aliases",
        type=Path,
        default=Path(__file__).with_name("tacloban_barangay_aliases.csv"),
    )
    parser.add_argument(
        "--boundary-summary",
        type=Path,
        default=Path(__file__).with_name("generated") / "osm_barangay_boundary_summary.json",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=Path(__file__).with_name("generated") / "osm_barangay_boundary_coverage.json",
    )
    args = parser.parse_args()

    with args.registry.open(encoding="utf-8", newline="") as handle:
        registry_rows = list(csv.DictReader(handle))
    with args.aliases.open(encoding="utf-8", newline="") as handle:
        alias_rows = list(csv.DictReader(handle))
    boundary_summary = json.loads(args.boundary_summary.read_text(encoding="utf-8"))
    report = validate_coverage(registry_rows, boundary_summary, alias_rows)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(1)
