#!/usr/bin/env python3
"""Safety contracts for operator-bounded OSM extract preparation."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
script = (ROOT / "backend/routing/prepare-area-extract.sh").read_text()
gitignore = (ROOT / "backend/routing/.gitignore").read_text()

required = {
    "requires both source PBF and operator-approved boundary": 'SOURCE_PBF="${1:-}"' in script and 'AREA_POLYGON="${2:-}"' in script,
    "accepts only explicit polygon file formats": all(ext in script for ext in ("*.geojson", "*.json", "*.poly", "*.osm")),
    "uses complete ways for road graph reference integrity": "--strategy complete_ways" in script,
    "never embeds guessed TACRU bounds": "polygon is supplied by the operator" in script and "--polygon \"$AREA_POLYGON\"" in script,
    "sets extract bounds metadata": "--set-bounds" in script,
    "validates the produced PBF": 'osmium fileinfo --extended "$STAGED_PBF"' in script and '[[ ! -s "$STAGED_PBF" ]]' in script,
    "records source, boundary, extract checksums": all(token in script for token in ("source_sha256=", "boundary_sha256=", "extract_sha256=")),
    "records source URL and approval reference when supplied": all(token in script for token in ("OSM_SOURCE_URL", "OSM_AREA_APPROVAL_REF")),
    "rejects multiline manifest metadata": "must be single-line metadata values" in script,
    "refuses to overwrite an existing extract": '[[ -e "$OUTPUT_PBF" || -e "$MANIFEST" ]]' in script,
    "keeps raw extracts and generated graphs out of Git": "*.osm.pbf" in gitignore and "*.osrm*" in gitignore,
    "does not download or publish private/user location data": "curl " not in script and "latitude" not in script and "longitude" not in script,
}
for label, passed in required.items():
    assert passed, f"Missing bounded OSM extract safety contract: {label}"
print(f"PASS: bounded OSM extract preparation satisfies {len(required)} safety contracts.")
